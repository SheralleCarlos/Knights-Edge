package com.sheralle.knightsedge.casting;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

/** Gas-only isolation mechanics. Liquid lock allocations are subsets of the sole paid source ledger. */
public final class CastingVacuumV046 {
    public static final double TARGET_KPA=1, READY_KPA=5, REFERENCE_INITIAL_KPA=.05;
    public static final double PUMP_EFFICIENCY=.8;
    public static final int PUMP_STROKES_PER_TICK=32, EQUALIZATION_SUBSTEPS=8;
    private static final double EQUALIZATION_FRACTION=1-Math.pow(.2,EQUALIZATION_SUBSTEPS);
    public enum LoadPhase { CLOSED, OUTER, EVACUATING, INNER }
    public static final int LOAD_OUTER_TICKS=24, LOAD_EVACUATING_TICKS=8, LOAD_INNER_TICKS=8;
    public enum LiquidPhase { EVACUATING, LOADED, DESTINATION, SOURCE, PRIMING }
    public record OutletLane(String id,double freeM3) {
        public OutletLane { if(id==null || !id.matches("[a-z][a-z0-9_]{0,31}"))throw new IllegalArgumentException("Outlet lane id");positive(freeM3); }
    }
    public record Geometry(double meltM3,double tankM3,double referenceM3,double materialLockM3,
                           double fluxLockM3,double tankEntryM3,java.util.List<OutletLane> outletLanes,double pumpStrokeM3,
                           double meltLeak,double tankLeak) {
        public Geometry {
            positive(meltM3);positive(referenceM3);positive(materialLockM3);positive(fluxLockM3);positive(pumpStrokeM3);
            outletLanes=java.util.List.copyOf(outletLanes);
            if(outletLanes.isEmpty() || outletLanes.size()>2 || outletLanes.stream().map(OutletLane::id).distinct().count()!=outletLanes.size()
                || !Double.isFinite(tankM3) || tankM3<0 || tankM3>36 || !Double.isFinite(tankEntryM3)
                || tankEntryM3<0 || tankEntryM3>36 || (tankM3==0)!=(tankEntryM3==0)
                || !fraction(meltLeak) || !fraction(tankLeak))throw new IllegalArgumentException("Vacuum domain geometry");
        }
        /** Source compatibility only: this denotes ONE real lane, never an aggregate two-lane volume. */
        public Geometry(double melt,double tank,double reference,double material,double flux,double entry,double outlet,
                        double swept,double meltLeak,double tankLeak){
            this(melt,tank,reference,material,flux,entry,java.util.List.of(new OutletLane("legacy",outlet)),swept,meltLeak,tankLeak);
        }
    }
    private final CastingGasState melt=new CastingGasState(),tank=new CastingGasState(),reference=new CastingGasState();
    private final LoadingLock material=new LoadingLock(),flux=new LoadingLock();
    private final LiquidLock entry=new LiquidLock();
    private final Map<String,LiquidLock> outlets=new LinkedHashMap<>();
    public CastingVacuumV046(){outlets.put("legacy",new LiquidLock());}
    private int pumpCursor,outletCursor;
    private long lastOutletCommit=Long.MIN_VALUE,preparedOutletTick=Long.MIN_VALUE;
    private int preparedOutletAmount;
    private final List<String> preparedOutletOrder=new ArrayList<>(2);
    private Geometry geometry;
    private boolean available,sealed,outletFromTank,atmosphericMelt;
    private long lastTick=Long.MIN_VALUE, extractionTick=Long.MIN_VALUE, extractionSequence;
    private double extractedMoles,referenceDegrees,lastDegrees;
    private String pumpSource="";
    private long entrySequence;
    private EntryEvent entryEvent=EntryEvent.inactive(0);
    /** Bounded observation of real ordered gas connections, never a second liquid/gas operation.
     * Continuous commits coalesce alternating SOURCE/DESTINATION samples; sparse commits finish once.
     */
    public record EntryEvent(long sequence,long tick,int amount){
        public EntryEvent{
            if(sequence<0 || amount<0 || amount>20 || (amount==0)!=(tick==Long.MIN_VALUE) || amount>0 && sequence==0)
                throw new IllegalArgumentException("Entry observation identity");
        }
        public static EntryEvent inactive(long sequence){return new EntryEvent(sequence,Long.MIN_VALUE,0);}
        public int phase(long now){
            if(amount==0 || now<tick)return 0;
            if(now==tick)return (sequence&1)==1?1:2;
            return tick<Long.MAX_VALUE && now==tick+1 && (sequence&1)==1?2:0;
        }
        public CompoundTag snapshot(){
            CompoundTag t=new CompoundTag();t.putInt("Version",1);t.putLong("Sequence",sequence);t.putLong("Tick",tick);t.putInt("Amount",amount);return t;
        }
        public static EntryEvent read(CompoundTag t){
            if(!t.contains("Version",3)||t.getInt("Version")!=1||!t.contains("Sequence",4)||!t.contains("Tick",4)||!t.contains("Amount",3))
                throw new IllegalArgumentException("Entry observation schema");
            return new EntryEvent(t.getLong("Sequence"),t.getLong("Tick"),t.getInt("Amount"));
        }
        public boolean follows(EntryEvent previous){
            if(sequence<previous.sequence)return false;
            if(sequence!=previous.sequence)return true;
            if(previous.amount==0)return amount==0;
            return amount==0 || tick==previous.tick && amount==previous.amount;
        }
    }
    public double referenceDegrees(){return referenceDegrees;}
    public Geometry geometry(){return geometry;}
    public boolean available(){return available;}
    public boolean sealed(){return sealed;}
    public CastingGasState melt(){return melt;}
    public CastingGasState tank(){return tank;}
    public CastingGasState reference(){return reference;}
    public int entryAllocation(){return entry.amount;}
    public int outletAllocation(){return outlets.values().stream().mapToInt(lane->lane.amount).sum();}
    public boolean outletFromTank(){return outletFromTank;}
    public boolean ready(double degrees){return available && sealed && pressure(melt,degrees,geometry.meltM3())<=READY_KPA;}
    public boolean meltReady(double degrees){return available && sealed && (atmosphericMelt || ready(degrees));}
    /** An actual open material aperture exchanges gas with ambient; closed domains never reset n. */
    public void atmosphericMelt(boolean open,double degrees){
        atmosphericMelt=open;
        if(open && available && sealed)equalizeOpenGates(degrees);
    }
    public boolean canLoad(boolean isFlux){
        LoadingLock lock=isFlux?flux:material;
        return lock.phase==LoadPhase.CLOSED || lock.phase==LoadPhase.OUTER && lock.startedAt==Long.MIN_VALUE;
    }
    public void requestLoad(boolean isFlux){requestLoad(isFlux,lastTick==Long.MIN_VALUE?0:lastTick);}
    public void requestLoad(boolean isFlux,long tick){(isFlux?flux:material).request(tick);}
    public boolean loadingOuter(boolean isFlux){LoadingLock lock=isFlux?flux:material;return lock.phase==LoadPhase.OUTER && lock.startedAt!=Long.MIN_VALUE;}
    public void withdrawUnpaid(boolean isFlux){
        (isFlux?flux:material).close();
    }
    public boolean loadReady(boolean isFlux){LoadingLock lock=isFlux?flux:material;return meltReady(lastDegrees) && lock.phase==LoadPhase.INNER && elapsed(lastTick,lock.openedAt,LOAD_INNER_TICKS);}
    public void loaded(boolean isFlux,Geometry afterHandoff,double degrees){
        LoadingLock lock=isFlux?flux:material;
        // The caller qualified pressure before moving either paid payload. Do not requalify
        // midway through a same-tick raw+flux handoff after the first free-volume update.
        if(lock.phase!=LoadPhase.INNER || !elapsed(lastTick,lock.openedAt,LOAD_INNER_TICKS) || afterHandoff==null)
            throw new IllegalStateException("Unqualified cold load handoff");
        // The inner gate closes after relocation, sharing the same conserved gas at final free volumes.
        geometry=afterHandoff;equalizeOpenGates(degrees);lock.close();
    }
    public void bind(Geometry actual,boolean loaded,boolean intact){
        geometry=actual;available=actual!=null && loaded;
        if(actual!=null){
            if(outlets.size()==1 && outlets.containsKey("legacy") && !actual.outletLanes().get(0).id().equals("legacy")){
                LiquidLock legacy=outlets.remove("legacy");outlets.put(actual.outletLanes().get(0).id(),legacy);
            }
            Set<String> ids=new HashSet<>();for(OutletLane lane:actual.outletLanes())ids.add(lane.id());
            if(!ids.containsAll(outlets.keySet()))available=false;
            else for(OutletLane lane:actual.outletLanes())outlets.computeIfAbsent(lane.id(),id->new LiquidLock());
        }
        sealed=available && intact;
        if(!sealed)entryEvent=EntryEvent.inactive(entrySequence);
    }
    public void tick(double degrees,boolean pumpPowered,long tick,boolean materialWaiting,boolean fluxWaiting){
        tick(degrees,pumpPowered,tick,materialWaiting,fluxWaiting,false);
    }
    public void tick(double degrees,boolean pumpPowered,long tick,boolean materialWaiting,boolean fluxWaiting,boolean emptyMouth){
        tick(degrees,pumpPowered,tick,materialWaiting,fluxWaiting,emptyMouth,true,true);
    }
    public void tick(double degrees,boolean pumpPowered,long tick,boolean materialWaiting,boolean fluxWaiting,boolean emptyMouth,
                     boolean materialDestinationReady,boolean fluxDestinationReady){
        if(tick==lastTick)return;lastTick=tick;lastDegrees=degrees;extractedMoles=0;pumpSource="";
        if(entryEvent.phase(tick)==0)entryEvent=EntryEvent.inactive(entrySequence);
        if(!available || !sealed){
            // No proved missing-part aperture: retain n rather than invent a common-domain leak.
            extractionTick=Long.MIN_VALUE;
            return;
        }
        melt.initialize(degrees,geometry.meltM3(),CastingGasState.ATMOSPHERIC_KPA);
        if(geometry.tankM3()>0)tank.initialize(degrees,geometry.tankM3(),CastingGasState.ATMOSPHERIC_KPA);
        reference.initialize(referenceDegrees,geometry.referenceM3(),REFERENCE_INITIAL_KPA);
        melt.tick(degrees,geometry.meltM3(),0,sealed?0:geometry.meltLeak());
        if(geometry.tankM3()>0)tank.tick(degrees,geometry.tankM3(),0,sealed?0:geometry.tankLeak());
        if(!sealed)return;
        equalizeOpenGates(degrees);
        if(pumpPowered)pumpPorts(degrees);
        if(emptyMouth && !materialWaiting){
            material.close();material.phase=LoadPhase.OUTER;
            material.gas.tick(0,geometry.materialLockM3(),0,1);
        }else advance(material,geometry.materialLockM3(),materialWaiting,degrees,tick,materialDestinationReady);
        advance(flux,geometry.fluxLockM3(),fluxWaiting,degrees,tick,fluxDestinationReady);
        equalizeOpenGates(degrees);
        if(extractedMoles>0){extractionTick=tick;if(extractionSequence<Long.MAX_VALUE)extractionSequence++;}
    }
    private void advance(LoadingLock lock,double volume,boolean waiting,double degrees,long tick,boolean destinationReady){
        if(!waiting){lock.close();return;}
        if(lock.phase==LoadPhase.CLOSED)lock.request(tick);
        if(lock.phase==LoadPhase.INNER && lock.openedAt==Long.MIN_VALUE)lock.openedAt=tick;
        if(lock.phaseStart==Long.MIN_VALUE)lock.phaseStart=lock.phase==LoadPhase.INNER && lock.openedAt!=Long.MIN_VALUE?lock.openedAt:tick;
        if(lock.startedAt==Long.MIN_VALUE)lock.startedAt=lock.phaseStart;
        switch(lock.phase){
            case CLOSED -> {}
            case OUTER -> {
                lock.gas.tick(0,volume,0,EQUALIZATION_FRACTION);
                if(elapsed(tick,lock.phaseStart,LOAD_OUTER_TICKS)){lock.phase=LoadPhase.EVACUATING;lock.phaseStart=tick;}
            }
            case EVACUATING -> {
                if(elapsed(tick,lock.phaseStart,LOAD_EVACUATING_TICKS) && destinationReady && meltReady(degrees)){
                    lock.gas.connect(melt,0,volume,degrees,geometry.meltM3());lock.phase=LoadPhase.INNER;lock.openedAt=lock.phaseStart=tick;
                }
            }
            case INNER -> lock.gas.connect(melt,0,volume,degrees,geometry.meltM3());
        }
    }
    private void equalizeOpenGates(double degrees){
        List<CastingGasState.Connection> meltPorts=new ArrayList<>(),tankPorts=new ArrayList<>();
        meltPorts.add(new CastingGasState.Connection(melt,degrees,geometry.meltM3()));
        if(geometry.tankM3()>0)tankPorts.add(new CastingGasState.Connection(tank,degrees,geometry.tankM3()));
        if(material.phase==LoadPhase.INNER)meltPorts.add(new CastingGasState.Connection(material.gas,0,geometry.materialLockM3()));
        if(flux.phase==LoadPhase.INNER)meltPorts.add(new CastingGasState.Connection(flux.gas,0,geometry.fluxLockM3()));
        if(entry.phase==LiquidPhase.PRIMING)meltPorts.add(new CastingGasState.Connection(entry.gas,degrees,geometry.tankEntryM3()));
        for(OutletLane lane:geometry.outletLanes()){
            LiquidLock lock=outlets.get(lane.id());if(lock.phase!=LiquidPhase.SOURCE && lock.phase!=LiquidPhase.PRIMING)continue;
            double free=lane.freeM3()-lock.amount*CastingArtDataV009.data().unitsPerMB()/4096;
            (outletFromTank?tankPorts:meltPorts).add(new CastingGasState.Connection(lock.gas,degrees,free));
        }
        if(meltPorts.size()>1)CastingGasState.connectGroup(meltPorts);
        // The open connected component has an infinite external reservoir, not pump extraction.
        // Each owned gas volume is accounted at its actual temperature; water/paid liquid are untouched.
        if(atmosphericMelt)for(var port:meltPorts)port.gas().tick(port.degrees(),port.freeM3(),0,1);
        if(tankPorts.size()>1)CastingGasState.connectGroup(tankPorts);
    }
    private record PumpPort(String signal,CastingGasState gas,double degrees,double freeM3){}
    private void pumpPorts(double degrees){
        List<PumpPort> ports=new ArrayList<>(7);
        if(!atmosphericMelt)ports.add(new PumpPort("melt",melt,degrees,geometry.meltM3()));
        if(geometry.tankM3()>0)ports.add(new PumpPort("tank",tank,degrees,geometry.tankM3()));
        // Frozen S044 has only MELT/TANK suction selectors. Auxiliary gas reaches these
        // domains exclusively through the actual open inner/equalization gates above.
        // ONE shared accelerated piston budget, not32 strokes for each connected gas domain.
        if(ports.isEmpty())return;
        for(int stroke=0;stroke<PUMP_STROKES_PER_TICK;stroke++){
            PumpPort port=null;double greatest=TARGET_KPA;
            for(int candidate=0;candidate<ports.size();candidate++){
                PumpPort next=ports.get(Math.floorMod(pumpCursor+candidate,ports.size()));
                double p=pressure(next.gas(),next.degrees(),next.freeM3());
                if(p>greatest){greatest=p;port=next;}
            }
            pumpCursor=(pumpCursor+1)%ports.size();
            if(port==null)break; // No empty demo strokes; unused budget cannot become saved gas credit.
            double removed=port.gas().pump(port.degrees(),port.freeM3(),TARGET_KPA,geometry.pumpStrokeM3()*PUMP_EFFICIENCY);
            extractedMoles+=removed;if(removed>0)pumpSource=port.signal();
        }
    }
    /** Qualify physical lanes first; the caller performs ONE shared paid source commit. */
    public int prepare(boolean internal,boolean fromTank,int availableAmount,int limit,double degrees,double unitsPerMB,long tick){
        if(!available || !sealed || limit<=0 || limit>20 || availableAmount<=0)return 0;
        if(internal){
            if(entry.lastCommit==tick)return 0;
            return prepareOne(entry,geometry.tankEntryM3(),false,availableAmount,limit,degrees,unitsPerMB,tick,
                geometry.meltM3(),true,false);
        }
        if(tick==lastOutletCommit)return 0;
        int allocated=outletAllocation();
        if(allocated>availableAmount || allocated>0 && outletFromTank!=fromTank)
            throw new IllegalStateException("Liquid lanes lost sole source ownership");
        if(allocated==0)outletFromTank=fromTank;
        preparedOutletOrder.clear();preparedOutletAmount=0;preparedOutletTick=tick;
        for(LiquidLock lane:outlets.values())lane.prepared=0;
        List<OutletLane> lanes=geometry.outletLanes();
        for(int offset=0;offset<lanes.size();offset++){
            OutletLane actual=lanes.get((outletCursor+offset)%lanes.size());LiquidLock lane=outlets.get(actual.id());
            int newAvailable=availableAmount-outletAllocation();
            double sourceFree=(fromTank?geometry.tankM3():geometry.meltM3())+(outletAllocation()-allocated)*unitsPerMB/4096;
            boolean stageOnly=preparedOutletAmount==limit;
            if(stageOnly && lane.amount>0)continue;
            int qualified=prepareOne(lane,actual.freeM3(),fromTank,newAvailable,stageOnly?limit:limit-preparedOutletAmount,
                degrees,unitsPerMB,tick,sourceFree,false,stageOnly);
            if(qualified>0){lane.prepared=qualified;preparedOutletOrder.add(actual.id());preparedOutletAmount+=qualified;}
        }
        return preparedOutletAmount;
    }
    private int prepareOne(LiquidLock lock,double volume,boolean fromTank,int availableForNew,int limit,double degrees,
                           double unitsPerMB,long tick,double sourceFree,boolean internal,boolean stageOnly){
        if(volume<=0 || volume*4096<=20*unitsPerMB)return 0;
        if(lock.amount==0){
            if(availableForNew<=0 || lock.phase!=LiquidPhase.EVACUATING && lock.phase!=LiquidPhase.PRIMING)return 0;
            if(internal && geometry.tankM3()==0)return 0;
            CastingGasState source=fromTank?tank:melt;
            if(sourceFree<=0 || lock.phase!=LiquidPhase.PRIMING && pressure(source,degrees,sourceFree)>READY_KPA)return 0;
            // Close the atmospheric/destination gate before connecting this trapped gas to
            // its real upstream aperture. If pressure rises, leave only that inlet open while
            // the shared main-domain pump evacuates the connected component next tick.
            lock.phase=LiquidPhase.PRIMING;
            lock.gas.connect(source,degrees,volume,degrees,sourceFree);
            if(pressure(source,degrees,sourceFree)>READY_KPA || pressure(lock.gas,degrees,volume)>READY_KPA)return 0;
            int admitted=Math.min(limit,availableForNew);double displaced=admitted*unitsPerMB/4096;
            // The source gate is open during relocation; final connected volumes conserve n and V.
            lock.gas.connect(source,degrees,volume-displaced,degrees,sourceFree+displaced);
            lock.amount=admitted;lock.phase=internal?LiquidPhase.LOADED:LiquidPhase.SOURCE;lock.lastPrepared=tick;
            if(!internal)return 0; // Real inlet-open dwell; source remains paid and not yet debited.
        }
        if(stageOnly || lock.phase==LiquidPhase.SOURCE && lock.lastPrepared>=tick)return 0;
        double free=volume-lock.amount*unitsPerMB/4096;
        if(lock.phase==LiquidPhase.SOURCE){
            lock.gas.connect(fromTank?tank:melt,degrees,free,degrees,sourceFree);
            lock.phase=LiquidPhase.LOADED; // Close inlet before any atmospheric equalization.
        }
        if(internal){
            if(pressure(tank,degrees,geometry.tankM3())>READY_KPA)return 0;
            lock.gas.connect(tank,degrees,free,degrees,geometry.tankM3());
        }else{
            lock.gas.tick(degrees,free,0,EQUALIZATION_FRACTION);
            if(Math.abs(pressure(lock.gas,degrees,free)-CastingGasState.ATMOSPHERIC_KPA)>.1)return 0;
        }
        lock.phase=LiquidPhase.DESTINATION;lock.lastPrepared=tick;
        return Math.min(limit,lock.amount);
    }
    public void committed(boolean internal,int amount,double degrees,double unitsPerMB,long tick){
        if(internal){
            finish(entry,geometry.tankEntryM3(),true,amount,degrees,unitsPerMB,tick);
            if(entrySequence<Long.MAX_VALUE){entrySequence++;entryEvent=new EntryEvent(entrySequence,tick,amount);}
            else entryEvent=EntryEvent.inactive(entrySequence); // Saturation must not wrap or replay an identity.
            return;
        }
        if(amount<=0 || amount>preparedOutletAmount || preparedOutletTick!=tick || lastOutletCommit==tick)
            throw new IllegalStateException("Repeated or unqualified shared outlet commit");
        int left=amount;
        for(String id:preparedOutletOrder){
            LiquidLock lane=outlets.get(id);int delivered=Math.min(left,lane.prepared);
            if(delivered>0){
                OutletLane actual=geometry.outletLanes().stream().filter(x->x.id().equals(id)).findFirst().orElseThrow();
                finish(lane,actual.freeM3(),false,delivered,degrees,unitsPerMB,tick);left-=delivered;
                outletCursor=(geometry.outletLanes().indexOf(actual)+1)%geometry.outletLanes().size();
            }
            if(left==0)break;
        }
        if(left!=0)throw new IllegalStateException("Outlet commit distribution");
        lastOutletCommit=tick;preparedOutletAmount=0;cancelPrepared(false,tick);
    }
    private void finish(LiquidLock lock,double volume,boolean internal,int amount,double degrees,double unitsPerMB,long tick){
        if(amount<=0 || amount>lock.amount || lock.phase!=LiquidPhase.DESTINATION || lock.lastPrepared!=tick)
            throw new IllegalStateException("Unqualified liquid lock commit");
        lock.amount-=amount;
        double free=volume-lock.amount*unitsPerMB/4096;
        if(internal)lock.gas.connect(tank,degrees,free,degrees,geometry.tankM3()-amount*unitsPerMB/4096);
        else lock.gas.tick(degrees,free,0,EQUALIZATION_FRACTION);
        lock.phase=lock.amount==0?LiquidPhase.EVACUATING:LiquidPhase.LOADED;
        lock.lastCommit=tick;lock.lastCommitAmount=amount;lock.prepared=0;
    }
    public void cancelPrepared(boolean internal,long tick){
        if(internal){if(entry.lastPrepared==tick && entry.amount>0)entry.phase=LiquidPhase.LOADED;return;}
        for(LiquidLock lane:outlets.values())if(lane.phase==LiquidPhase.DESTINATION && lane.lastPrepared==tick && lane.amount>0){lane.phase=LiquidPhase.LOADED;lane.prepared=0;}
        preparedOutletAmount=0;
    }
    /** Conservative fixed-T proof for the actual shared piston model, not a real dead-volume certificate. */
    public int outletRecoveryTicks(OutletLane lane){
        int strokes=PUMP_STROKES_PER_TICK/(geometry.tankM3()>0?2:1);
        double connected=(outletFromTank?geometry.tankM3():geometry.meltM3())+lane.freeM3()
            +geometry.materialLockM3()+geometry.fluxLockM3()+geometry.tankEntryM3();
        double need=connected*Math.log((CastingGasState.ATMOSPHERIC_KPA-TARGET_KPA)/(READY_KPA-TARGET_KPA));
        return (int)Math.ceil(need/(strokes*geometry.pumpStrokeM3()*PUMP_EFFICIENCY));
    }
    /** Dismantling removes only the address allocation; all liquid remains in its paid reservoir. */
    public CompoundTag detachTankGas(){
        CompoundTag result=tank.save();tank.load(new CastingGasState().save());
        entry.amount=0;entry.phase=LiquidPhase.EVACUATING;entryEvent=EntryEvent.inactive(entrySequence);
        if(outletFromTank)for(LiquidLock lane:outlets.values()){lane.amount=0;lane.phase=LiquidPhase.EVACUATING;lane.prepared=0;}
        return result;
    }
    public void attachTankGas(CompoundTag payload){if(payload!=null)tank.load(payload);entryEvent=EntryEvent.inactive(entrySequence);}
    public CompoundTag save(){
        CompoundTag tag=new CompoundTag();tag.putInt("Version",3);
        tag.put("Melt",melt.save());tag.put("Tank",tank.save());tag.put("Reference",reference.save());tag.putDouble("ReferenceC",referenceDegrees);
        tag.put("MaterialLock",material.save());tag.put("FluxLock",flux.save());tag.put("EntryLock",entry.save());
        ListTag lanes=new ListTag();
        for(var e:outlets.entrySet()){CompoundTag lane=e.getValue().save();lane.putString("Id",e.getKey());lanes.add(lane);}
        tag.put("OutletLanes",lanes);tag.putInt("OutletCursor",outletCursor);tag.putInt("PumpCursor",pumpCursor);tag.putLong("LastOutletCommit",lastOutletCommit);
        tag.putBoolean("OutletFromTank",outletFromTank);tag.putLong("LastTick",lastTick);
        tag.putLong("EntryEventSequence",entrySequence); // No live animation or extra paid transit is saved.
        tag.putLong("ExtractionTick",extractionTick);tag.putLong("ExtractionSequence",extractionSequence);
        tag.putDouble("ExtractedMoles",extractedMoles);tag.putString("PumpSource",pumpSource);return tag;
    }
    public void load(CompoundTag tag){
        int version=tag.getInt("Version");
        if(!tag.contains("Version",3) || version<1 || version>3 || !tag.contains("OutletFromTank",1)
            || !tag.contains("LastTick",4) || !tag.contains("ExtractionTick",4) || !tag.contains("ExtractionSequence",4)
            || !tag.contains("ReferenceC",6) || !Double.isFinite(tag.getDouble("ReferenceC")) || tag.getDouble("ReferenceC")<0 || tag.getDouble("ReferenceC")>1600
            || !tag.contains("ExtractedMoles",6) || !Double.isFinite(tag.getDouble("ExtractedMoles"))
            || tag.getDouble("ExtractedMoles")<0 || tag.getDouble("ExtractedMoles")>1e9 || tag.getLong("ExtractionSequence")<0)
            throw new IllegalArgumentException("Vacuum state");
        for(String key:new String[]{"Melt","Tank","Reference","MaterialLock","FluxLock","EntryLock"})
            if(!tag.contains(key,10))throw new IllegalArgumentException("Missing vacuum domain: "+key);
        Map<String,LiquidLock> checked=new LinkedHashMap<>();
        if(version==1){
            if(!tag.contains("OutletLock",10))throw new IllegalArgumentException("Missing legacy outlet");
            LiquidLock legacy=new LiquidLock();legacy.load(tag.getCompound("OutletLock"));checked.put("legacy",legacy);
        }else{
            if(!tag.contains("OutletLanes",9) || !tag.contains("OutletCursor",3) || tag.getInt("OutletCursor")<0 || tag.getInt("OutletCursor")>1
                || !tag.contains("PumpCursor",3) || tag.getInt("PumpCursor")<0 || tag.getInt("PumpCursor")>6 || !tag.contains("LastOutletCommit",4))
                throw new IllegalArgumentException("Outlet lane lifecycle");
            ListTag lanes=tag.getList("OutletLanes",10);
            if(lanes.isEmpty() || lanes.size()>2)throw new IllegalArgumentException("Outlet lane count");
            for(int i=0;i<lanes.size();i++){
                CompoundTag raw=lanes.getCompound(i);String id=raw.getString("Id");
                if(!raw.contains("Id",8) || !id.matches("[a-z][a-z0-9_]{0,31}") || checked.containsKey(id))
                    throw new IllegalArgumentException("Outlet lane identity");
                LiquidLock lane=new LiquidLock();lane.load(raw);checked.put(id,lane);
            }
        }
        melt.load(tag.getCompound("Melt"));tank.load(tag.getCompound("Tank"));reference.load(tag.getCompound("Reference"));
        material.load(tag.getCompound("MaterialLock"));flux.load(tag.getCompound("FluxLock"));entry.load(tag.getCompound("EntryLock"));
        outlets.clear();outlets.putAll(checked);outletCursor=tag.getInt("OutletCursor");pumpCursor=tag.getInt("PumpCursor");
        lastOutletCommit=version==1?Long.MIN_VALUE:tag.getLong("LastOutletCommit");
        preparedOutletTick=Long.MIN_VALUE;preparedOutletAmount=0;preparedOutletOrder.clear();
        outletFromTank=tag.getBoolean("OutletFromTank");lastTick=tag.getLong("LastTick");
        for(boolean isFlux:List.of(false,true)){
            LoadingLock lock=isFlux?flux:material;CompoundTag saved=tag.getCompound(isFlux?"FluxLock":"MaterialLock");
            if(lock.phase!=LoadPhase.CLOSED && !saved.contains("StartedAt")){
                lock.startedAt=lock.phaseStart=lock.phase==LoadPhase.INNER && lock.openedAt!=Long.MIN_VALUE?lock.openedAt:lastTick==Long.MIN_VALUE?0:lastTick;
                if(lock.phase==LoadPhase.INNER && lock.openedAt==Long.MIN_VALUE)lock.openedAt=lock.phaseStart;
            }
        }
        if(material.openedAt>lastTick || flux.openedAt>lastTick)throw new IllegalArgumentException("Future loading gate");
        for(LoadingLock lock:List.of(material,flux))if(lock.phaseStart!=Long.MIN_VALUE && lastTick!=Long.MIN_VALUE
            && lock.phaseStart>lastTick && (lastTick==Long.MAX_VALUE || lock.phaseStart!=lastTick+1))throw new IllegalArgumentException("Future loading stage");
        extractionTick=tag.getLong("ExtractionTick");extractionSequence=tag.getLong("ExtractionSequence");
        if(tag.contains("PumpSource") && (!tag.contains("PumpSource",8) || !validPumpSource(tag.getString("PumpSource"))))
            throw new IllegalArgumentException("Pump source identity");
        if(tag.contains("EntryEventSequence") && (!tag.contains("EntryEventSequence",4) || tag.getLong("EntryEventSequence")<0))
            throw new IllegalArgumentException("Entry event counter");
        entrySequence=tag.getLong("EntryEventSequence");entryEvent=EntryEvent.inactive(entrySequence);
        extractedMoles=tag.getDouble("ExtractedMoles");referenceDegrees=tag.getDouble("ReferenceC");pumpSource=tag.getString("PumpSource");
    }
    public CompoundTag visual(double degrees){
        CompoundTag tag=new CompoundTag();tag.putInt("Version",3);tag.putLong("Tick",lastTick);tag.putBoolean("Bound",available);tag.putBoolean("Sealed",sealed);tag.putBoolean("AtmosphericMelt",atmosphericMelt);
        tag.putInt("MaterialPhase",material.phase.ordinal());tag.putInt("FluxPhase",flux.phase.ordinal());tag.putInt("EntryPhase",entry.phase.ordinal());
        tag.put("MaterialLoading",material.presentation());tag.put("FluxLoading",flux.presentation());
        tag.putInt("EntryAmount",entry.amount);tag.putInt("OutletAmount",outletAllocation());tag.putBoolean("OutletFromTank",outletFromTank);
        tag.put("EntryEvent",(available && sealed && entryEvent.phase(lastTick)>0?entryEvent:EntryEvent.inactive(entrySequence)).snapshot());
        ListTag lanes=new ListTag();
        for(var e:outlets.entrySet()){
            LiquidLock lock=e.getValue();CompoundTag lane=new CompoundTag();lane.putString("Id",e.getKey());
            lane.putInt("Phase",lock.phase.ordinal());lane.putInt("Amount",lock.amount);
            lane.putBoolean("GasInitialized",lock.gas.initialized());lane.putDouble("Moles",lock.gas.ownedMoles());
            lane.putDouble("Kelvin",degrees+273.15);lane.putLong("LastCommitTick",lock.lastCommit);lane.putInt("LastCommitAmount",lock.lastCommitAmount);
            if(available){
                OutletLane actual=geometry.outletLanes().stream().filter(x->x.id().equals(e.getKey())).findFirst().orElseThrow();
                double free=actual.freeM3()-lock.amount*CastingArtDataV009.data().unitsPerMB()/4096;
                lane.putDouble("FreeM3",free);lane.putDouble("AbsoluteKPa",pressure(lock.gas,degrees,free));
                lane.putInt("RecoveryTicksBound",outletRecoveryTicks(actual));
            }
            lanes.add(lane);
        }
        tag.put("OutletLanes",lanes);tag.putString("PumpSource",pumpSource);
        tag.putLong("ExtractionTick",extractionTick);tag.putLong("ExtractionSequence",extractionSequence);tag.putDouble("ExtractedMoles",extractedMoles);
        if(available){
            tag.putDouble("MeltKPa",pressure(melt,degrees,geometry.meltM3()));
            tag.putDouble("TankKPa",geometry.tankM3()==0?CastingGasState.ATMOSPHERIC_KPA:pressure(tank,degrees,geometry.tankM3()));
            tag.putDouble("ReferenceKPa",pressure(reference,referenceDegrees,geometry.referenceM3()));tag.putDouble("ReferenceKelvin",referenceDegrees+273.15);
            tag.putDouble("ReferenceFreeM3",geometry.referenceM3());tag.putDouble("ReferenceMoles",reference.snapshot(referenceDegrees,geometry.referenceM3()).moles());
        }return tag;
    }
    public static boolean validPumpSource(String s){
        return Set.of("","melt","tank","material","flux","entry").contains(s) || s.matches("outlet_[a-z][a-z0-9_]{0,31}");
    }
    private static final class LoadingLock{
        private final CastingGasState gas=new CastingGasState();private LoadPhase phase=LoadPhase.CLOSED;
        private long openedAt=Long.MIN_VALUE,startedAt=Long.MIN_VALUE,phaseStart=Long.MIN_VALUE;
        void request(long tick){
            if(tick<0 || phase==LoadPhase.INNER)throw new IllegalStateException("Loading inner gate open or invalid time");
            // More queued units do not rewind the unit already in the isolated lock.
            if(phase!=LoadPhase.CLOSED && startedAt!=Long.MIN_VALUE)return;
            phase=LoadPhase.OUTER;startedAt=phaseStart=tick;openedAt=Long.MIN_VALUE;
        }
        void close(){phase=LoadPhase.CLOSED;openedAt=startedAt=phaseStart=Long.MIN_VALUE;}
        CompoundTag presentation(){
            CompoundTag t=new CompoundTag();t.putInt("Version",1);t.putInt("Phase",phase.ordinal());t.putLong("StartedAt",startedAt);t.putLong("PhaseStart",phaseStart);return t;
        }
        CompoundTag save(){CompoundTag t=presentation();t.put("Gas",gas.save());t.putLong("OpenedAt",openedAt);return t;}
        void load(CompoundTag t){
            check(t,LoadPhase.values().length);
            if(t.contains("OpenedAt")&&!t.contains("OpenedAt",4))throw new IllegalArgumentException("Loading gate time");
            gas.load(t.getCompound("Gas"));phase=LoadPhase.values()[t.getInt("Phase")];openedAt=t.contains("OpenedAt",4)?t.getLong("OpenedAt"):Long.MIN_VALUE;
            startedAt=phaseStart=Long.MIN_VALUE;
            if(t.contains("StartedAt") || t.contains("PhaseStart")){
                if(!validLoading(t,phase.ordinal()))throw new IllegalArgumentException("Loading stage time");
                startedAt=t.getLong("StartedAt");phaseStart=t.getLong("PhaseStart");
            }
        }
    }
    private static boolean elapsed(long now,long start,int ticks){return start!=Long.MIN_VALUE && start<=Long.MAX_VALUE-ticks && now>=start+ticks;}
    public static boolean validLoading(CompoundTag t,int phase){
        if(!t.contains("Version",3)||t.getInt("Version")!=1 || !t.contains("Phase",3)||t.getInt("Phase")!=phase
            || phase<0||phase>=LoadPhase.values().length || !t.contains("StartedAt",4)||!t.contains("PhaseStart",4))return false;
        long start=t.getLong("StartedAt"),stage=t.getLong("PhaseStart");
        if(start==Long.MIN_VALUE)return stage==Long.MIN_VALUE && (phase==LoadPhase.CLOSED.ordinal()||phase==LoadPhase.OUTER.ordinal());
        return start>=0 && stage>=start && phase!=LoadPhase.CLOSED.ordinal();
    }
    private static final class LiquidLock{
        private final CastingGasState gas=new CastingGasState();private LiquidPhase phase=LiquidPhase.EVACUATING;
        private int amount,prepared,lastCommitAmount;private long lastPrepared=Long.MIN_VALUE,lastCommit=Long.MIN_VALUE;
        CompoundTag save(){CompoundTag t=new CompoundTag();t.putInt("Version",1);t.putInt("Phase",phase.ordinal());t.put("Gas",gas.save());t.putInt("Amount",amount);t.putLong("LastPrepared",lastPrepared);t.putLong("LastCommitTick",lastCommit);t.putInt("LastCommitAmount",lastCommitAmount);return t;}
        void load(CompoundTag t){
            check(t,LiquidPhase.values().length);
            if(!t.contains("Amount",3) || t.getInt("Amount")<0 || t.getInt("Amount")>20 || !t.contains("LastPrepared",4)
                || (t.getInt("Amount")==0)!=(t.getInt("Phase")==LiquidPhase.EVACUATING.ordinal() || t.getInt("Phase")==LiquidPhase.PRIMING.ordinal()))
                throw new IllegalArgumentException("Liquid lock allocation");
            if(t.contains("LastCommitTick") || t.contains("LastCommitAmount")){
                if(!t.contains("LastCommitTick",4) || !t.contains("LastCommitAmount",3) || t.getInt("LastCommitAmount")<0 || t.getInt("LastCommitAmount")>20)
                    throw new IllegalArgumentException("Liquid lock commit observation");
                lastCommit=t.getLong("LastCommitTick");lastCommitAmount=t.getInt("LastCommitAmount");
            }
            gas.load(t.getCompound("Gas"));phase=LiquidPhase.values()[t.getInt("Phase")];amount=t.getInt("Amount");lastPrepared=t.getLong("LastPrepared");
        }
    }
    private static void check(CompoundTag t,int count){
        if(!t.contains("Version",3) || t.getInt("Version")!=1 || !t.contains("Phase",3) || t.getInt("Phase")<0
            || t.getInt("Phase")>=count || !t.contains("Gas",10))throw new IllegalArgumentException("Interlocked gas gate");
    }
    private static double pressure(CastingGasState gas,double degrees,double volume){return gas.snapshot(degrees,volume).absoluteKPa();}
    private static boolean fraction(double n){return Double.isFinite(n) && n>=0 && n<=1;}
    private static void positive(double n){if(!Double.isFinite(n) || n<=0 || n>36)throw new IllegalArgumentException("Positive exact gas domain required");}
}
