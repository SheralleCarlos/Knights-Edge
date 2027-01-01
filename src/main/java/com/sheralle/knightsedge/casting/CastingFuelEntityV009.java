package com.sheralle.knightsedge.casting;

import com.sheralle.knightsedge.registry.ModSounds;
import com.sheralle.knightsedge.util.ActionSoundGate;
import com.sheralle.knightsedge.util.ActionSoundGate.Action;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** H2 native owner. No module or filler stores a second process ledger. */
public final class CastingFuelEntityV009 extends BlockEntity {
    private CastingProcessV009 process = new CastingProcessV009();
    private CompoundTag quarantine, clientVisual, published;
    private UUID assembly = UUID.randomUUID(), epoch = UUID.randomUUID();
    private long revision, sequence, lastUseTick = Long.MIN_VALUE, lastAudit = Long.MIN_VALUE;
    private boolean mirrored, formed, dirty = true, detached;
    private boolean bellowsSoundLatched;
    private long firstPublishedTick=Long.MIN_VALUE;
    private boolean epochFollowup;
    private CastingStructureV009.Reason reason = CastingStructureV009.Reason.INCOMPLETE;
    private BlockState[] proof;
    private Direction watchedFront;
    private final ArrayDeque<UUID> retiredEpochs = new ArrayDeque<>();
    private double missingOpeningM2;
    private boolean missingMaterial;
    private CastingGasBindingV009.Presence gasPresence=new CastingGasBindingV009.Presence(0,false,false,false,false);
    private CastingGasBindingV009.Projection gasProjection;

    public CastingFuelEntityV009(BlockPos pos, BlockState state) { super(CastingRegistry.FUEL_ENTITY.get(), pos, state); }

    private CastingPath.FlowTrace flow = CastingPath.blocked(CastingPath.FlowStatus.INCOMPLETE);
    private long flowTick = Long.MIN_VALUE;
    private int flowMoved, flowTargetAmount, flowRateAtCommit;
    private int flowWasted, valvePresence;
    private void syncOptionalValve(){
        if(level==null || level.isClientSide)return;
        BlockPos pos=CastingValveModuleBlockV035.position(this);
        CastingValveControlV032.Motion motion=null;boolean available=level.hasChunkAt(pos);
        valvePresence=available?0:2;
        if(available && level.getBlockState(pos).is(CastingRegistry.VALVE.get())){
            valvePresence=2;available=false;
            if(level.getBlockEntity(pos) instanceof CastingValveModuleEntityV035 module && module.fuel()==this
                && module.getBlockState().getValue(CastingValveModuleBlockV035.FACING)==layout().front()
                && module.getBlockState().getValue(CastingValveModuleBlockV035.MIRRORED)==layout().mirrored()){
                motion=module.motion();valvePresence=1;available=true;
            }
        }
        process.externalControl(motion,available);
    }
    void optionalValveChanged(){
        if(level==null || level.isClientSide || level.captureBlockSnapshots || level.restoringBlockSnapshots)return;
        syncOptionalValve();changed();
    }
    private String flowContent = "";
    private double flowInsideGasMB;
    private UUID flowTargetEpoch;
    private boolean flowSourceTank;
    private void transferTick(boolean ready) {
        flowMoved = flowTargetAmount = flowRateAtCommit = flowWasted = 0;flowInsideGasMB=0;flowTargetEpoch=null;flowSourceTank=false; flowContent = ""; flowTick = Long.MIN_VALUE;
        syncOptionalValve();
        flow = ready ? CastingPath.trace(level,this) : CastingPath.blocked(CastingPath.FlowStatus.INCOMPLETE);
        // Even a closed outlet publishes the traced receiver address. Pair it with
        // its epoch before the closed-gate return, or the client rejects the whole
        // furnace snapshot (including unrelated pressure and inventory readings).
        if(flow.target()!=null){var targetVisual=flow.target().getUpdateTag();if(targetVisual.hasUUID("Epoch"))flowTargetEpoch=targetVisual.getUUID("Epoch");}
        // An opening turn starts at the previous physical pose. Never transfer through a still-sealed plate.
        if(CastingOutletGateV051.opening(process.valveMotion().step(level.getGameTime()))==0)return;
        if(flow.spill()){
            var identity=process.outputIdentity();long now=level.getGameTime();int rate=process.valveRate();
            boolean fromTank=process.tank()!=null && process.tank().amount()>0;
            int wasted=process.spill(ready,true,now);
            if(wasted>0){
                flowMoved=flowWasted=wasted;flowRateAtCommit=rate;flowSourceTank=fromTank;flowTick=now;flowContent=identity.content().toString();
                var route=CastingArtDataV009.data().route(process.height(),fromTank);double length=route.lengthUnits();
                for(var segment:flow.segments())length+=portDistance(segment.in())+portDistance(segment.out());
                flowInsideGasMB=length>0?wasted*route.insideLengthUnits()/length:0;
                if(revision<Long.MAX_VALUE)revision++;setChanged();
            }
            return;
        }
        if (!flow.valid()) return;
        var identity = process.outputIdentity(); long now = level.getGameTime(); int moved = 0, rateAtEntry=process.valveRate();
        boolean fromTank=process.tank()!=null && process.tank().amount()>0;
        if (flow.target() instanceof CastingMachineEntity table) {
            moved = table.receiveFromV009(process,now);
            flowTargetAmount = table.amount;
            if (moved > 0) { table.receiptV009(worldPosition,epoch,now,moved,process.totalAmount()); }
        } else if (flow.target() instanceof CastingCoolerEntityV009 cooler) {
            moved = cooler.receiveFrom(process,true,true,now);
            flowTargetAmount = cooler.amount();
            if (moved > 0) { cooler.receiptV009(worldPosition,epoch,now,moved,process.totalAmount()); }
        }
        if (moved > 0) {
            flowMoved = moved;flowRateAtCommit=rateAtEntry;flowSourceTank=fromTank; flowTick = now; flowContent = identity.content().toString();
            var sourceRoute=CastingArtDataV009.data().route(process.height(),fromTank);
            double routeLength=sourceRoute.lengthUnits();
            for(var segment:flow.segments())routeLength+=portDistance(segment.in())+portDistance(segment.out());
            flowInsideGasMB=moved*sourceRoute.insideLengthUnits()/routeLength;
            var adapterProof=CastingWorldContextV009.binding(level,worldPosition);
            if(fromTank || adapterProof!=null && adapterProof.adapter!=null){
                boolean pulse=fromTank && process.tank().amount()==0 && process.internalMoved()>=moved && process.internalMoveTick()==now;
                flowInsideGasMB=CastingLowAdapterV018.gasAllocation(this,flow.segments(),flow.target().getBlockPos(),flow.target() instanceof CastingMachineEntity,flowTargetAmount-moved,moved,pulse);
            }
            if (revision < Long.MAX_VALUE) revision++; setChanged();
        } else flow = new CastingPath.FlowTrace(flow.segments(),flow.outlet(),flow.target(),CastingPath.FlowStatus.TARGET_BLOCKED);
    }
    private static double portDistance(Direction face){return face==Direction.UP?16:face==Direction.DOWN?0:8;}
    private CompoundTag flowPresentation() {
        CompoundTag tag = new CompoundTag(); tag.putInt("Version",3);
        tag.putByte("Disposition",(byte)(flowMoved==0?0:flowWasted>0?2:1));tag.putInt("Delivered",flowMoved-flowWasted);tag.putInt("Wasted",flowWasted);
        if(flow.outlet()!=null)tag.putLong("Outlet",flow.outlet().asLong());
        if(flow.spill()){
            tag.putLong("Terminal",flow.terminal().asLong());
            tag.putInt("TerminalDirection",flow.segments().isEmpty()?layout().role(CastingStructureV009.Role.OUTLET).facing().get3DDataValue():flow.segments().get(flow.segments().size()-1).out().get3DDataValue());
        }
        tag.putDouble("InsideGasAllocation",flowInsideGasMB);tag.putBoolean("FromTank",flowSourceTank);
        tag.putInt("Status",flow.status().ordinal()); tag.putInt("Committed",flowMoved); tag.putLong("CommitTick",flowTick);tag.putInt("SettingAtCommit",flowRateAtCommit);
        tag.putString("Content",flowContent); tag.putInt("TargetAmount",flowTargetAmount);
        // Delivered volume aliases the receiver receipt; wasted volume aliases an irreversible debit.
        // Either stream is allocated once over the entire route, never once per segment.
        tag.putInt("StreamAllocation",flowMoved); tag.putInt("ReceiverRetainedAmount",Math.max(0,flowTargetAmount-(flowMoved-flowWasted))); tag.putInt("PipeStoredAmount",0);
        long[] positions = new long[flow.segments().size()]; int[] directions = new int[positions.length*2];
        for (int i=0;i<positions.length;i++) {
            var part=flow.segments().get(i); positions[i]=part.pos().asLong();
            directions[i*2]=part.in().get3DDataValue();directions[i*2+1]=part.out().get3DDataValue();
        }
        tag.putLongArray("Route",positions);tag.putIntArray("Directions",directions);
        if(flow.target()!=null){tag.putLong("Target",flow.target().getBlockPos().asLong());if(flowTargetEpoch!=null)tag.putUUID("TargetEpoch",flowTargetEpoch);}
        return tag;
    }
    private boolean validFlowTag(CompoundTag tag) {
        if(tag.contains("Version",3) && tag.getInt("Version")==3)return CastingFlowV035.valid(tag,worldPosition);
        if (!tag.contains("Version",3) || tag.getInt("Version")!=2 || !tag.contains("Status",3) || !tag.contains("FromTank",1)
            || !bounded(tag,"InsideGasAllocation",0,20) || tag.getDouble("InsideGasAllocation")>tag.getInt("Committed")
            || tag.getInt("Status")<0 || tag.getInt("Status")>CastingPath.FlowStatus.TARGET_BLOCKED.ordinal()
            || !tag.contains("Committed",3) || tag.getInt("Committed")<0 || tag.getInt("Committed")>20
            || !tag.contains("CommitTick",4) || !tag.contains("Content",8)
            || !tag.contains("TargetAmount",3) || tag.getInt("TargetAmount")<0 || tag.getInt("TargetAmount")>200
            || !tag.contains("StreamAllocation",3) || tag.getInt("StreamAllocation")!=tag.getInt("Committed")
            || !tag.contains("ReceiverRetainedAmount",3) || tag.getInt("ReceiverRetainedAmount")!=tag.getInt("TargetAmount")-tag.getInt("Committed")
            || tag.getInt("ReceiverRetainedAmount")<0 || tag.getInt("Committed")>0 && tag.getInt("Status")!=CastingPath.FlowStatus.VALID.ordinal()
            || !tag.contains("PipeStoredAmount",3) || tag.getInt("PipeStoredAmount")!=0
            || !tag.contains("Route",12) || !tag.contains("Directions",11))return false;
        if(tag.contains("SettingAtCommit")){
            if(!tag.contains("SettingAtCommit",3))return false;int cap=tag.getInt("SettingAtCommit");
            if(cap!=0 && cap!=5 && cap!=10 && cap!=20 || tag.getInt("Committed")>cap || (tag.getInt("Committed")==0)!=(cap==0))return false;
        }
        long[] positions=tag.getLongArray("Route");int[] dirs=tag.getIntArray("Directions");
        if(positions.length>16 || dirs.length!=positions.length*2 || tag.getInt("Committed")>0
            && (positions.length==0 || !tag.contains("Target",4) || CastingVisualState.material(tag.getString("Content"))==0))return false;
        java.util.Set<BlockPos> seen=new java.util.HashSet<>();
        for(int i=0;i<positions.length;i++){
            BlockPos pos=BlockPos.of(positions[i]);int in=dirs[i*2],out=dirs[i*2+1];
            if(Math.abs((long)pos.getX()-worldPosition.getX())>20 || Math.abs((long)pos.getY()-worldPosition.getY())>20
                || Math.abs((long)pos.getZ()-worldPosition.getZ())>20 || !seen.add(pos)
                || in<0 || in>5 || out<0 || out>5 || in==out || in==Direction.DOWN.get3DDataValue() || out==Direction.UP.get3DDataValue())return false;
            if(i>0 && (!pos.equals(BlockPos.of(positions[i-1]).relative(Direction.from3DDataValue(dirs[(i-1)*2+1])))
                || in!=Direction.from3DDataValue(dirs[(i-1)*2+1]).getOpposite().get3DDataValue()))return false;
        }
        return !tag.contains("Target",4) || tag.hasUUID("TargetEpoch") && positions.length>0
            && BlockPos.of(tag.getLong("Target")).equals(BlockPos.of(positions[positions.length-1]).below())
            && dirs[dirs.length-1]==Direction.DOWN.get3DDataValue();
    }

    private UUID installer, tankId;
    private UUID pendingBuilder;
    private boolean transactionActive, growthPending;
    private long lastGrowthTick = Long.MIN_VALUE;
    public int processHeight() {
        return level != null && level.isClientSide && clientVisual != null ? clientVisual.getInt("Height") : process.height();
    }
    public UUID tankId() { return tankId; }
    public boolean transactionActive() { return transactionActive; }
    public BlockPos tankAnchor() {
        return worldPosition.offset(CastingStructureV009.transform(new BlockPos(0,2,-1),layout().front(),layout().mirrored()));
    }
    public boolean physicalTank(){return level!=null && (level.isClientSide?clientVisual!=null && clientVisual.hasUUID("TankId") && !clientVisual.getBoolean("RetainedTank"):process.tank()!=null && tankPartsValid(layout(),process));}
    public BlockPos outputCell(){return CastingLowAdapterV018.output(worldPosition,layout(),physicalTank());}
    public CompoundTag tankPayload() { return process.tankPayload(); }
    public CompoundTag detachTank(UUID expected) {
        if (transactionActive || level == null || level.isClientSide || tankId == null || !tankId.equals(expected)) return null;
        CompoundTag paid = process.detachTank(); if (paid == null) return null;
        tankId = null; invalidateStructure(); changed(); return paid;
    }
    void installer(UUID player) { installer = player; }
    void noteBuilder(ServerPlayer player) { pendingBuilder = player.getUUID(); }
    ServerPlayer builder() {
        UUID id = pendingBuilder != null ? pendingBuilder : installer;
        return level != null && id != null && level.getPlayerByUUID(id) instanceof ServerPlayer player ? player : null;
    }
    CastingProcessV009 processCopy() { return CastingProcessV009.load(process.save()); }
    boolean mutationAvailable() { return !transactionActive && level != null && lastUseTick != level.getGameTime() && lastGrowthTick != level.getGameTime(); }
    void beginTransaction() { transactionActive = true; }
    void endTransaction() { transactionActive = false; }
    void commitTransaction(CastingProcessV009 next, UUID nextTankId, boolean growth) {
        process = next; tankId = nextTankId; proof = null; dirty = true;gasProjection=null;
        if (growth) lastGrowthTick = level.getGameTime();
        lastUseTick = level.getGameTime(); pendingBuilder = null;
        CastingStructureCacheV009.forget(this); CastingStructureCacheV009.register(this); CastingStructureCacheV009.claim(this);
        if (revision < Long.MAX_VALUE) revision++;
        setChanged();
    }
    void restoreTransaction(CompoundTag before) {
        boolean active = transactionActive;UUID builder=pendingBuilder;
        load(before); transactionActive = active;pendingBuilder=builder;
        CastingStructureCacheV009.forget(this); CastingStructureCacheV009.register(this); CastingStructureCacheV009.claim(this); setChanged();
    }
    boolean tankPartsValid(CastingStructureV009.Layout plan,CastingProcessV009 candidate) {
        int capacity = 0;
        for (var cell : plan.cells()) if (cell.tankCandidate()) {
            BlockPos pos = plan.at(worldPosition,cell);
            if (!level.hasChunkAt(pos)) return false;
            if (level.getBlockState(pos).is(CastingRegistry.TANK.get())) {
                if (tankId == null || !(level.getBlockEntity(pos) instanceof CastingTankEntityV009 tank)
                    || !tank.compatible(this,tankAnchor())) return false;
                capacity += 200;
            }
        }
        return capacity == (candidate.tank() == null ? 0 : candidate.tank().capacity());
    }
    private boolean ownStructureCell(BlockPos pos) {
        return pos.equals(worldPosition)
            || level.getBlockEntity(pos) instanceof CastingModuleEntity member && member.canBindV009(this)
            || level.getBlockEntity(pos) instanceof CastingTankEntityV009 tank && tankId != null && tank.compatible(this,tankAnchor());
    }
    public UUID assemblyId() { return assembly; }
    public long revision() { return revision; }
    public boolean formed() { return level != null && level.isClientSide ? clientVisual != null && clientVisual.getBoolean("Formed") : formed && !dirty && !growthPending; }
    public CastingStructureV009.Layout layout() {
        Direction front = getBlockState().getValue(CastingFuelBlockV009.FACING);
        return CastingStructureV009.layout(processHeight(), front, level != null && level.isClientSide && clientVisual != null ? clientVisual.getBoolean("Mirrored") : mirrored);
    }
    public record GeometryPose(double bellowsPull,boolean grilleOpen,boolean valveOpen,int valvePose) {
        public GeometryPose(double pull,boolean grate,boolean open){this(pull,grate,open,open?30:0);}
        public double valveAngle(){return valvePose*3.0;}
    }
    /** Immutable trajectory: workers evaluate only native time, never the paid process or client NBT. */
    public record GeometryMotion(long bellowsSequence,long bellowsStart,double bellowsFrom,boolean grilleOpen,boolean valveOpen,CastingValveControlV032.Motion valve,long maximumValveTick,CastingVacuumPoseV046.Signals vacuum) {
        public GeometryMotion(long sequence,long start,double from,boolean grate,boolean open,CastingValveControlV032.Motion valve,long maxTick){this(sequence,start,from,grate,open,valve,maxTick,CastingVacuumPoseV046.Signals.CLOSED);}
        public GeometryMotion(long sequence,long start,double from,boolean grate,boolean open,CastingValveControlV032.Motion valve){this(sequence,start,from,grate,open,valve,Long.MAX_VALUE);}
        public GeometryMotion(long sequence,long start,double from,boolean grate,boolean open){this(sequence,start,from,grate,open,CastingValveControlV032.legacy(open));}
        public GeometryPose at(long now) {
            double pull=0;
            if(bellowsSequence>0 && bellowsStart<=Long.MAX_VALUE-CastingBellowsV009.DURATION && now>=bellowsStart)
                pull=CastingBellowsV009.pull(now-bellowsStart,bellowsFrom);
            return new GeometryPose(pull,grilleOpen,valveOpen,valve.step(Math.min(now,maximumValveTick)));
        }
    }
    public record GeometryPublication(UUID assembly,UUID epoch,GeometryMotion motion) {}
    GeometryPublication geometryPublication() {
        if(level!=null && level.isClientSide) {
            if(clientVisual==null)return new GeometryPublication(assembly,new UUID(0,0),new GeometryMotion(0,0,0,false,false));
            return new GeometryPublication(assembly,clientVisual.getUUID("Epoch"),new GeometryMotion(clientVisual.getLong("BellowsSequence"),
                clientVisual.getLong("BellowsStart"),clientVisual.getDouble("BellowsFrom"),clientVisual.getBoolean("GrilleOpen"),clientVisual.getBoolean("ValveOpen"),visualValve(clientVisual),clientVisual.getLong("Tick"),CastingVacuumPoseV046.signals(clientVisual.getCompound("Gas").getCompound("Vacuum"))));
        }
        return new GeometryPublication(assembly,epoch,new GeometryMotion(process.bellowsSequence(),process.bellowsStart(),process.bellowsFrom(),process.grilleOpen(),process.valveOpen(),process.valveMotion(),Long.MAX_VALUE,CastingVacuumPoseV046.signals(process.vacuum().visual(process.heat.degrees))));
    }
    public GeometryPose geometryPose() {
        if(level!=null){var binding=CastingWorldContextV009.binding(level,worldPosition);if(binding!=null && binding.owner.equals(worldPosition))return binding.motion().at(level.getGameTime());}
        if(level==null || !level.isClientSide)return new GeometryPose(process.bellowsPull(level==null?0:level.getGameTime()),process.grilleOpen(),process.valveOpen(),process.valveMotion().step(level==null?0:level.getGameTime()));
        if(clientVisual==null)return new GeometryPose(0,false,false);
        long start=clientVisual.getLong("BellowsStart"),now=level.getGameTime();double pull=0;
        if(clientVisual.getLong("BellowsSequence")>0 && start<=Long.MAX_VALUE-CastingBellowsV009.DURATION && now>=start)
            pull=CastingBellowsV009.pull(now-start,clientVisual.getDouble("BellowsFrom"));
        return new GeometryPose(pull,clientVisual.getBoolean("GrilleOpen"),clientVisual.getBoolean("ValveOpen"),visualValve(clientVisual).step(Math.min(now,clientVisual.getLong("Tick"))));
    }
    private static CastingValveControlV032.Motion visualValve(CompoundTag tag){
        return tag.contains("ValveMotion",10)?CastingValveControlV032.read(tag.getCompound("ValveMotion")):CastingValveControlV032.legacy(tag.getBoolean("ValveOpen"));
    }
    /** Monotonic accepted readonly presentation identity, used to avoid per-frame NBT copies. */
    public long presentationSequence() { return clientVisual==null?-1:clientVisual.getLong("Sequence"); }
    public UUID presentationEpoch() { return clientVisual==null?new UUID(0,0):clientVisual.getUUID("Epoch"); }
    /** Includes authored vacuum hardware behind the owner and the low outlet adapter. */
    public static net.minecraft.world.phys.AABB bodyRenderBounds(BlockPos root,CastingStructureV009.Layout plan) {
        BlockPos a=root.offset(CastingStructureV009.transform(new BlockPos(-1,-1,-2),plan.front(),plan.mirrored()));
        BlockPos b=root.offset(CastingStructureV009.transform(new BlockPos(1,plan.height()-1,1),plan.front(),plan.mirrored()));
        return new net.minecraft.world.phys.AABB(a).minmax(new net.minecraft.world.phys.AABB(b)).inflate(.75);
    }
    @Override public net.minecraft.world.phys.AABB getRenderBoundingBox() {
        net.minecraft.world.phys.AABB bounds=bodyRenderBounds(worldPosition,layout());
        if(clientVisual!=null){
            var flow=clientVisual.getCompound("Flow");
            for(long packed:flow.getLongArray("Route"))bounds=bounds.minmax(new net.minecraft.world.phys.AABB(BlockPos.of(packed)).inflate(.75));
            for(String end:List.of("Target","Terminal"))if(flow.contains(end,4))bounds=bounds.minmax(new net.minecraft.world.phys.AABB(BlockPos.of(flow.getLong(end))).inflate(.75));
            if(flow.getByte("Disposition")==2 && flow.contains("Terminal",4))
                bounds=bounds.minmax(new net.minecraft.world.phys.AABB(BlockPos.of(flow.getLong("Terminal")).below(20)).inflate(.75));
        }
        return bounds;
    }
    public CompoundTag visual() {
        if(clientVisual==null)return new CompoundTag();
        CompoundTag copy=clientVisual.copy();
        if(level!=null && copy.contains("Flow",10)){
            CompoundTag flow=copy.getCompound("Flow");
            long age=level.getGameTime()-flow.getLong("CommitTick");
            if(age<0 || age>2){
                flow.putInt("Committed",0);flow.putInt("StreamAllocation",0);flow.putDouble("InsideGasAllocation",0);
                if(flow.getInt("Version")==3){flow.putByte("Disposition",(byte)0);flow.putInt("Delivered",0);flow.putInt("Wasted",0);flow.putInt("SettingAtCommit",0);}
                flow.putInt("ReceiverRetainedAmount",flow.getInt("TargetAmount"));
                flow.putLong("CommitTick",Long.MIN_VALUE);
            }
        }
        return copy;
    }
    public boolean expectedModule(BlockPos pos, CastingAssemblyLayout.Role role) {
        var mapped = CastingNativeV009.role(role); if (mapped == null) return false;
        for (int height=2;height<=4;height++) for (boolean mirror : new boolean[]{false, true}) {
            var plan = CastingStructureV009.layout(height, getBlockState().getValue(CastingFuelBlockV009.FACING), mirror);
            if (plan.at(worldPosition, plan.role(mapped)).equals(pos)) return true;
        }
        return false;
    }
    public boolean ownsAddress(CastingModuleEntity member) {
        if (!(member.getBlockState().getBlock() instanceof CastingModuleBlock block)) return false;
        var role = CastingNativeV009.role(block.role); if (role == null) return false;
        var cell = layout().role(role);
        return layout().at(worldPosition, cell).equals(member.getBlockPos())
            && member.getBlockState().getValue(CastingModuleBlock.FACING) == cell.facing();
    }
    public void invalidateStructure() { dirty = true; if(level!=null)CastingWorldContextV009.invalidate(level,worldPosition); }
    public boolean touchesChunk(ChunkPos chunk) {
        for (var cell : layout().cells()) if (new ChunkPos(layout().at(worldPosition, cell)).equals(chunk)) return true;
        return false;
    }
    public void onLoad() {
        super.onLoad();
        CastingWorldContextV009.reconcile(this);
        if (level != null && !level.isClientSide) { CastingStructureCacheV009.register(this); watchedFront = getBlockState().getValue(CastingFuelBlockV009.FACING); invalidateStructure(); }
    }
    public void setRemoved() { CastingWorldContextV009.forget(this); clientVisual = null; gasProjection=null;retiredEpochs.clear(); super.setRemoved(); }
    public void placed() {
        assembly = UUID.randomUUID(); epoch = UUID.randomUUID(); detached = false;
        invalidateStructure(); CastingStructureCacheV009.register(this); changed();
    }
    private boolean proofChanged() {
        if (proof == null || proof.length != process.height()*9) return true;
        int i = 0;
        for (var cell : layout().cells()) {
            BlockPos pos = layout().at(worldPosition, cell);
            BlockState current = level.hasChunkAt(pos) ? level.getBlockState(pos) : null;
            if (current != proof[i++]) return true;
            if (current == null) continue;
            if (formed && cell.role() != null && cell.role().module()
                && (!(level.getBlockEntity(pos) instanceof CastingModuleEntity member) || member.fuelController() != this)) return true;
        }
        return false;
    }
    private void rememberProof() {
        proof = new BlockState[process.height()*9]; int i = 0;
        missingOpeningM2=0;missingMaterial=false;
        var bounds=layout().bounds(worldPosition);
        var domain=new net.minecraft.world.phys.AABB(bounds.minX+.125,bounds.minY+.125,bounds.minZ+.125,
            bounds.maxX-.125,bounds.maxY-.0625,bounds.maxZ-.125);
        for (var cell : layout().cells()) {
            BlockPos pos = layout().at(worldPosition, cell);
            BlockState state=level.hasChunkAt(pos)?level.getBlockState(pos):null;
            proof[i++]=state;
            if(state!=null && state.isAir()){
                double x=overlap(pos.getX(),pos.getX()+1,domain.minX,domain.maxX);
                double y=overlap(pos.getY(),pos.getY()+1,domain.minY,domain.maxY);
                double z=overlap(pos.getZ(),pos.getZ()+1,domain.minZ,domain.maxZ);
                if(pos.getX()<domain.minX && pos.getX()+1>domain.minX)missingOpeningM2+=y*z;
                if(pos.getX()<domain.maxX && pos.getX()+1>domain.maxX)missingOpeningM2+=y*z;
                if(pos.getY()<domain.minY && pos.getY()+1>domain.minY)missingOpeningM2+=x*z;
                if(pos.getY()<domain.maxY && pos.getY()+1>domain.maxY)missingOpeningM2+=x*z;
                if(pos.getZ()<domain.minZ && pos.getZ()+1>domain.minZ)missingOpeningM2+=x*y;
                if(pos.getZ()<domain.maxZ && pos.getZ()+1>domain.maxZ)missingOpeningM2+=x*y;
                // These four openings are already counted in the normal aperture budget.
                if(cell.role()==CastingStructureV009.Role.FUEL)missingOpeningM2-=62.4/256;
                if(cell.role()==CastingStructureV009.Role.FLUX)missingOpeningM2-=51.84/256;
                if(cell.role()==CastingStructureV009.Role.MATERIAL){missingOpeningM2-=84.0/256;missingMaterial=true;}
                BlockPos exhaust=worldPosition.offset(CastingStructureV009.transform(new BlockPos(1,process.height()-1,-2),layout().front(),layout().mirrored()));
                if(pos.equals(exhaust))missingOpeningM2-=16.0/256;
            }
        }
    }
    private void rememberGasPresence(){
        boolean physicalTank=process.tank()!=null && tankPartsValid(layout(),process);
        boolean known=quarantine==null;
        double removed=0;
        Map<BlockPos,CastingStructureV009.Cell> byPosition=new HashMap<>();
        for(var cell:layout().cells())byPosition.put(layout().at(worldPosition,cell),cell);
        for(var entry:CastingArtDataV009.data().stationary(process.height(),physicalTank).entrySet()){
            BlockPos pos=worldPosition.offset(CastingStructureV009.transform(entry.getKey(),layout().front(),layout().mirrored()));
            if(!level.hasChunkAt(pos)){known=false;continue;}
            BlockState state=level.getBlockState(pos);
            if(state.isAir()){removed+=entry.getValue();continue;}
            var cell=byPosition.get(pos);
            if(cell.role()!=null && cell.role()!=CastingStructureV009.Role.OUTLET){
                Direction facing=state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING)
                    ?state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING)
                    :state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING)
                        ?state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING):null;
                if(!cell.role().id.equals(net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(state.getBlock()))
                    || facing!=cell.facing())known=false;
            }else if(!state.is(net.minecraft.world.level.block.Blocks.DEEPSLATE_BRICKS)
                && !(physicalTank && cell.tankCandidate() && state.is(CastingRegistry.TANK.get())))known=false;
        }
        BlockPos bellows=layout().at(worldPosition,layout().role(CastingStructureV009.Role.BELLOWS));
        BlockPos material=layout().at(worldPosition,layout().role(CastingStructureV009.Role.MATERIAL));
        BlockPos flux=layout().at(worldPosition,layout().role(CastingStructureV009.Role.FLUX));
        gasPresence=new CastingGasBindingV009.Presence(removed,level.hasChunkAt(bellows) && !level.getBlockState(bellows).isAir(),
            level.hasChunkAt(material) && !level.getBlockState(material).isAir(),level.hasChunkAt(flux) && !level.getBlockState(flux).isAir(),known);
    }
    public boolean refreshStructure(boolean force) {
        if (level == null || level.isClientSide || detached || quarantine != null || transactionActive || level.captureBlockSnapshots
            || level.restoringBlockSnapshots || level.getBlockEntity(worldPosition) != this) return false;
        Direction front = getBlockState().getValue(CastingFuelBlockV009.FACING);
        if (watchedFront != front) {
            clearMembers(); clearTankOwners(); CastingStructureCacheV009.forget(this); CastingStructureCacheV009.register(this);
            watchedFront = front; dirty = true;
        }
        var bounds = layout().bounds(worldPosition); var border = level.getWorldBorder();
        if (bounds.minY < level.getMinBuildHeight() || bounds.maxY > level.getMaxBuildHeight()
            || bounds.minX < border.getMinX() || bounds.maxX > border.getMaxX()
            || bounds.minZ < border.getMinZ() || bounds.maxZ > border.getMaxZ()) dirty = true;
        if (!force && !dirty && level.getGameTime() - lastAudit < 20 && !proofChanged()) return formed;
        lastAudit = level.getGameTime(); boolean ready = false;
        CastingStructureV009.Reason failure = CastingStructureV009.Reason.INCOMPLETE;
        for (int height = process.height(); height <= 4 && !ready; height++) for (boolean mirror : new boolean[]{mirrored, !mirrored}) {
            var plan = CastingStructureV009.layout(height, front, mirror);
            var assessment = CastingStructureV009.inspect(level, worldPosition, plan, this::ownStructureCell);
            if (assessment.reason() != CastingStructureV009.Reason.READY) { failure = assessment.reason(); continue; }
            if (!CastingStructureCacheV009.available(this, plan)) { failure = CastingStructureV009.Reason.OWNERSHIP; continue; }
            CastingProcessV009 candidate = process;
            if (height != process.height()) { candidate = processCopy(); candidate.commitHeight(height); }
            if (!tankPartsValid(plan,candidate)) { failure = CastingStructureV009.Reason.OWNERSHIP; continue; }
            if (mirrored != mirror || height != process.height()) {
                clearMembers(); CastingStructureCacheV009.forget(this); mirrored = mirror; process = candidate; CastingStructureCacheV009.register(this);
            }
            for (var cell : plan.cells()) if (cell.role() != null && cell.role().module())
                ((CastingModuleEntity)level.getBlockEntity(plan.at(worldPosition, cell))).bindV009(this);
            if (tankId != null) for (int i=0;i<height-2;i++)
                ((CastingTankEntityV009)level.getBlockEntity(tankAnchor().above(i))).bind(this,tankAnchor(),tankId);
            CastingStructureCacheV009.claim(this); ready = true; break;
        }
        boolean stateChanged = formed != ready || reason != (ready ? CastingStructureV009.Reason.READY : failure);
        formed = ready; reason = ready ? CastingStructureV009.Reason.READY : failure; dirty = false;
        rememberProof();rememberGasPresence();gasProjection=null; if (stateChanged) changed(); return ready;
    }
    public static void tick(Level level, BlockPos pos, BlockState state, CastingFuelEntityV009 fuel) {
        if (level.isClientSide || level.captureBlockSnapshots || level.restoringBlockSnapshots || fuel.detached || fuel.quarantine != null || fuel.transactionActive) return;
        boolean ready = fuel.refreshStructure(false);
        fuel.growthPending=ready && !CastingGrowthV009.manual(fuel); ready=ready && !fuel.growthPending;
        // Only the validated owned raised tank column permits internal custody transfer.
        fuel.bindVacuum(ready);
        fuel.process.tick(level, ready, level.getGameTime(), ready && fuel.tankId!=null && fuel.tankPartsValid(fuel.layout(),fuel.process), null);
        fuel.transferTick(ready);
        fuel.updateGas(level.getGameTime()); if (fuel.publish()) fuel.setChanged();
        CastingWorldContextV009.reconcile(fuel);fuel.ambient(ready);
    }
    private void ambient(boolean ready){
        if(!ready || !process.enabled())return;
        long tick=level.getGameTime(),phase=Math.floorMod(worldPosition.asLong(),120);
        boolean fire=process.burning() && !process.heat.lava && Math.floorMod(tick+phase,80)==0;
        boolean lava=process.lavaPoolFraction()>0 && Math.floorMod(tick+phase+37,120)==0;
        if(!fire && !lava || level.getNearestPlayer(worldPosition.getX()+.5,worldPosition.getY()+.5,worldPosition.getZ()+.5,12,false)==null)return;
        if(fire)level.playSound(null,worldPosition,net.minecraft.sounds.SoundEvents.FIRE_AMBIENT,net.minecraft.sounds.SoundSource.BLOCKS,.25f,1);
        if(lava)level.playSound(null,worldPosition,net.minecraft.sounds.SoundEvents.LAVA_AMBIENT,net.minecraft.sounds.SoundSource.BLOCKS,.22f,1);
    }
    public boolean directUse(ServerPlayer player, InteractionHand hand, BlockPos picked, CastingStructureV009.Role role) {
        return directUse(player,hand,picked,role,null);
    }
    boolean directUse(ServerPlayer player, InteractionHand hand, BlockPos picked, CastingStructureV009.Role role,
            net.minecraft.world.phys.BlockHitResult validatedHit) {return directUse(player,hand,picked,role,validatedHit,null);}
    boolean directUse(ServerPlayer player,InteractionHand hand,BlockPos picked,CastingStructureV009.Role role,
            net.minecraft.world.phys.BlockHitResult validatedHit,CastingWorldShapesV009.ValveProof valveProof) {
        if (level == null || level.isClientSide || player.level() != level
            || transactionActive || level.captureBlockSnapshots || level.restoringBlockSnapshots) return false;
        if (quarantine != null) { CastingNativeV009.message(player, "casting.knights_edge.msg.fuel_quarantined"); return false; }
        boolean ready = refreshStructure(true) && !growthPending;
        boolean address = role == CastingStructureV009.Role.FUEL ? picked.equals(worldPosition)
            : level.getBlockEntity(picked) instanceof CastingModuleEntity member && member.fuelController() == this;
        if(!address && role==CastingStructureV009.Role.OUTLET && player.getItemInHand(hand).isEmpty()){
            var binding=CastingWorldContextV009.binding(level,picked);
            // Native validation already proved the nearest surface/reach/permissions; do not recast a different yaw.
            address=binding!=null && binding.owner.equals(worldPosition) && binding.assembly.equals(assembly) && binding.epoch.equals(epoch)
                && validatedHit!=null && validatedHit.getType()==net.minecraft.world.phys.HitResult.Type.BLOCK
                && validatedHit.getBlockPos().equals(picked) && valveProof!=null && valveProof.binding()==binding
                && valveProof.current(level) && CastingNativeV009.sameSurface(valveProof.hit(),validatedHit);
        }
        if (!address) { CastingNativeV009.message(player, "casting.knights_edge.msg.module_unowned"); return false; }
        ItemStack held = player.getItemInHand(hand);
        ItemStack offered = held.isEmpty() ? ItemStack.EMPTY : held.copyWithCount(1);
        Action soundAction = role == CastingStructureV009.Role.BELLOWS ? Action.BELLOWS
            : role == CastingStructureV009.Role.MATERIAL ? ModSounds.materialAction(offered)
            : role == CastingStructureV009.Role.FUEL && !offered.isEmpty()
                ? offered.is(Items.LAVA_BUCKET) ? Action.LAVA : Action.SOLID_FUEL : null;
        // Key audio cooldown per (owner, role) so pouring lava or loading material never mutes bellows strokes.
        record PortLane(BlockPos pos, CastingStructureV009.Role role) { }
        Object soundTarget = soundAction == null ? null : new PortLane(worldPosition, role);
        if(soundAction!=null && !ActionSoundGate.ready(level,soundTarget,level.getGameTime())){
            if(role==CastingStructureV009.Role.FUEL)player.displayClientMessage(net.minecraft.network.chat.Component.translatable("casting.knights_edge.fuel.cooldown"),true);
            return false;
        }
        if (held.isEmpty() && !player.isShiftKeyDown() && role != CastingStructureV009.Role.FUEL && role != CastingStructureV009.Role.OUTLET && role != CastingStructureV009.Role.BELLOWS) {
            if (!ready) { CastingNativeV009.message(player, "casting.knights_edge.msg.struct_incomplete_gauge"); return false; }

            return true;
        }
        if (lastUseTick == level.getGameTime()) { CastingNativeV009.message(player, "casting.knights_edge.msg.tick_handled_no_debit"); return false; }
        if (role == CastingStructureV009.Role.BELLOWS && process.bellowsPull(level.getGameTime()) == 0) bellowsSoundLatched = false;
        if (held.isEmpty() && player.isShiftKeyDown() && role!=CastingStructureV009.Role.OUTLET) {
            ItemStack taken = role == CastingStructureV009.Role.MATERIAL ? process.takeUnpaidInput(0)
                : role == CastingStructureV009.Role.FLUX ? process.takeUnpaidInput(1)
                : role == CastingStructureV009.Role.FUEL ? process.takeQueuedFuel() : ItemStack.EMPTY;
            if (taken.isEmpty()) { CastingNativeV009.message(player, "casting.knights_edge.msg.no_unpaid_item"); return false; }
            if (!player.getInventory().add(taken)) player.drop(taken, false);
            lastUseTick = level.getGameTime(); changed(); return true;
        }
        if (!ready) { CastingNativeV009.message(player, "casting.knights_edge.msg.struct_incomplete_blocked"); return false; }
        boolean success = false; int fuelAccepted=0; CastingProcessV009.Denial denial = CastingProcessV009.Denial.NONE;
        if (role == CastingStructureV009.Role.BELLOWS) {
            success = process.blow(true, level.getGameTime(), projection().gas());
            if(!success)CastingNativeV009.message(player,"casting.knights_edge.msg.bellows_tick_handled");
        } else if (role == CastingStructureV009.Role.OUTLET && held.isEmpty()) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("casting.knights_edge.valve.optional_required"),true);
            return false;
        } else if (role == CastingStructureV009.Role.FUEL && held.isEmpty()) {
            success = process.toggleEnabled(level.getGameTime());

        } else if (role == CastingStructureV009.Role.FUEL) {
            var offer = process.insertFuel(held, player.getAbilities().instabuild, true); denial = offer.denial();
            fuelAccepted=offer.accepted();
            if (denial == CastingProcessV009.Denial.NONE && !offer.handRemainder().isEmpty()) player.setItemInHand(hand, offer.handRemainder());
            success = denial == CastingProcessV009.Denial.NONE;
        } else if (role == CastingStructureV009.Role.MATERIAL) {
            denial = process.insertMaterial(level, held, player.getAbilities().instabuild, true); success = denial == CastingProcessV009.Denial.NONE;

        } else if (role == CastingStructureV009.Role.FLUX) {
            denial = process.insertFlux(held, player.getAbilities().instabuild,level.getGameTime()); success = denial == CastingProcessV009.Denial.NONE;

        }
        if (!success && denial == CastingProcessV009.Denial.LAVA_ACTIVE) player.displayClientMessage(net.minecraft.network.chat.Component.translatable("casting.knights_edge.fuel.lava_full"),true);
        else if (!success && role == CastingStructureV009.Role.FUEL && denial == CastingProcessV009.Denial.CAPACITY)
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("casting.knights_edge.fuel.solid_full",
                process.solidFuelCount(), process.solidFuelCapacity()), true);
        else if (!success && denial != CastingProcessV009.Denial.NONE) CastingNativeV009.message(player, switch (denial) {
            case TEMPERATURE -> "casting.knights_edge.msg.temp_low_wait";
            case CAPACITY, BUSY -> "casting.knights_edge.msg.space_or_busy";
            default -> "casting.knights_edge.msg.item_mismatch";
        });
        if (success) {
            if(soundAction!=null)ActionSoundGate.succeeded(level,soundTarget,level.getGameTime(),soundAction);
            lastUseTick = level.getGameTime(); changed();
            if(role==CastingStructureV009.Role.FUEL && fuelAccepted>0)
                player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                    offered.is(Items.LAVA_BUCKET) ? "casting.knights_edge.fuel.inserted" : "casting.knights_edge.fuel.inserted_count",
                    fuelAccepted, process.solidFuelCount(), process.solidFuelCapacity()),true);
            if (role == CastingStructureV009.Role.BELLOWS) {
                // Suppress continuous refreshes until the handle fully returns; only an incomplete stroke has pull travel.
                if (!bellowsSoundLatched && process.bellowsFrom() < 2.5) {
                    ModSounds.play(level, picked, ModSounds.BELLOWS_PULL_PUSH);
                    bellowsSoundLatched = true;
                }
            }
            else if (role == CastingStructureV009.Role.MATERIAL) ModSounds.playMaterialDrop(level, picked, offered);
            else if (role == CastingStructureV009.Role.FUEL && !offered.isEmpty()) ModSounds.play(level, picked,
                    offered.is(Items.LAVA_BUCKET) ? ModSounds.FUEL_LAVA_POUR : ModSounds.FUEL_SOLID_INSERT);
        }
        return success;
    }
    private void clearMembers() {
        if (level == null || level.isClientSide) return;
        var oldPlan = watchedFront == null ? layout() : CastingStructureV009.layout(process.height(), watchedFront, mirrored);
        for (var cell : oldPlan.cells()) if (cell.role() != null && cell.role().module()) {
            BlockPos pos = oldPlan.at(worldPosition, cell);
            if (level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof CastingModuleEntity member
                && member.v009() && worldPosition.equals(member.owner) && assembly.equals(member.assembly)) member.unbind();
        }
    }
    private void clearTankOwners() {
        if (level == null || level.isClientSide || tankId == null) return;
        Direction front = watchedFront == null ? getBlockState().getValue(CastingFuelBlockV009.FACING) : watchedFront;
        BlockPos anchor = worldPosition.offset(CastingStructureV009.transform(new BlockPos(0,2,-1),front,mirrored));
        for (int i=0;i<2;i++) if (level.hasChunkAt(anchor.above(i))
            && level.getBlockEntity(anchor.above(i)) instanceof CastingTankEntityV009 tank && tankId.equals(tank.tankId())) tank.clearOwner(this);
    }
    public void detach() {
        if (detached) return;
        clearMembers(); clearTankOwners(); CastingStructureCacheV009.forget(this); detached = true; invalidateStructure();
    }
    private void changed() {
        gasProjection=null;
        if (revision < Long.MAX_VALUE) revision++;
        setChanged(); publish();
    }
    private static double overlap(double a,double b,double c,double d){return Math.max(0,Math.min(b,d)-Math.max(a,c));}
    private CastingGasBindingV009.Projection projection(){
        if(gasProjection==null){
            boolean physicalTank=level!=null && process.tank()!=null && tankPartsValid(layout(),process);
            double opening=missingOpeningM2+(missingMaterial?CastingGasBindingV009.grilleBlockingUnits(process.grilleOpen())/256:0);
            gasProjection=CastingGasBindingV009.project(process,physicalTank,opening,flowInsideGasMB,gasPresence,level==null?0:level.getGameTime());
        }
        return gasProjection;
    }
    private CastingGasBindingV009.VacuumProjection bindVacuum(boolean ready){
        calibrateMeasurement();
        boolean loaded=level!=null && quarantine==null;
        if(level!=null)for(var cell:layout().cells())if(!level.hasChunkAt(layout().at(worldPosition,cell))){loaded=false;break;}
        if(level!=null && process.tank()!=null)for(int i=0;i<process.height()-2;i++)if(!level.hasChunkAt(tankAnchor().above(i)))loaded=false;
        var projected=CastingGasBindingV009.vacuum(process,process.tank()!=null);
        process.bindVacuum(projected==null?null:projected.geometry(),loaded && ready,ready && (process.tank()==null || tankPartsValid(layout(),process)));
        return projected==null?null:CastingGasBindingV009.vacuum(process,process.tank()!=null);
    }
    private void updateGas(long tick){
        calibrateMeasurement();gasProjection=null;
        if(formed() && process.vacuum().available() && process.vacuum().sealed() && gasPresence.known() && !CastingGasBindingV009.measurementConflict(process))process.accountGas(projection().gas(),tick);
        gasProjection=null;bindVacuum(formed());
    }
    private void calibrateMeasurement(){
        var meter=CastingArtDataV009.data().presentation().manometers().get(process.height());
        if(meter!=null && gasPresence.known() && formed && process.calibrateMeasurement(meter.geometry())){gasProjection=null;setChanged();}
    }
    private CompoundTag gasPresentation(){
        calibrateMeasurement();var projection=projection();var state=process.gas(projection.gas());
        var vacuum=bindVacuum(formed());
        boolean bound=vacuum!=null && formed() && process.vacuum().available() && process.vacuum().sealed() && process.vacuum().melt().initialized() && process.vacuum().reference().initialized();
        CompoundTag gas=new CompoundTag();gas.putInt("Version",2);
        gas.put("Vacuum",process.vacuum().visual(process.heat.degrees));
        gas.putString("Domain","MELT");gas.putBoolean("Bound",bound);
        CompoundTag firebox=new CompoundTag();firebox.putDouble("Moles",state.moles());firebox.putDouble("FreeM3",state.freeVolumeM3());
        firebox.putDouble("AbsoluteKPa",state.absoluteKPa());gas.put("Firebox",firebox);
        if(bound){
            state=vacuum.melt();
            gas.putDouble("ReferenceKPa",vacuum.reference().absoluteKPa());
            gas.putDouble("ReferenceMoles",vacuum.reference().moles());gas.putDouble("ReferenceFreeM3",vacuum.reference().freeVolumeM3());
            gas.putDouble("ReferenceKelvin",vacuum.reference().kelvin());
            gas.putDouble("MeasurementWellY",vacuum.measurement().wellY());gas.putDouble("MeasurementReferenceY",vacuum.measurement().referenceY());
            gas.putInt("MeasurementRange",vacuum.measurement().range().ordinal());
            gas.putDouble("MeasurementConserved",vacuum.measurement().conservedVolume());
        }
        gas.put("MeasurementLiquid",process.measurementSnapshot());
        gas.putBoolean("MeasurementConflict",CastingGasBindingV009.measurementConflict(process));
        gas.putDouble("MeasurementWellUnits",projection.wellUnits());
        gas.putDouble("Moles",state.moles());gas.putDouble("Kelvin",state.kelvin());
        gas.putDouble("FreeM3",state.freeVolumeM3());gas.putDouble("AbsoluteKPa",state.absoluteKPa());
        gas.putDouble("OpeningM2",0);gas.putDouble("MovingUnits",projection.movingUnits());
        gas.putDouble("FuelUnits",projection.fuelUnits());gas.putDouble("LiquidUnits",projection.liquidUnits());
        gas.putDouble("RawSolidUnits",projection.rawUnits()*(1-process.progress()/100.0));
        gas.putDouble("RawMeltUnits",projection.rawUnits()*process.progress()/100.0);
        gas.putDouble("FluxUnits",projection.fluxUnits());gas.putDouble("RouteUnits",flowInsideGasMB*CastingArtDataV009.data().unitsPerMB());return gas;
    }
    private boolean validGasPresentation(CompoundTag tag){
        if(!tag.contains("Gas",10) || !tag.contains("Lava",1) || tag.getInt("VisualVersion")<7 && tag.getBoolean("Formed") && !tag.getBoolean("GasBound") && !tag.getCompound("Gas").getBoolean("MeasurementConflict")
            || !tag.contains("RawRole",3) || tag.getInt("RawRole")<0 || tag.getInt("RawRole")>3
            || !tag.contains("BellowsSequence",4) || tag.getLong("BellowsSequence")<0
            || !tag.contains("BellowsStart",4) || !bounded(tag,"BellowsFrom",0,2.5) || !bounded(tag,"BellowsPull",0,2.5)
            || !tag.contains("PaidFlux",1) || !tag.contains("Content",8)
            || !tag.getString("Content").isEmpty() && CastingVisualState.material(tag.getString("Content"))==0)return false;
        var gas=tag.getCompound("Gas");
        if(gas.contains("MeasurementConflict") && !gas.contains("MeasurementConflict",1)
            || gas.contains("MeasurementWellUnits") && !bounded(gas,"MeasurementWellUnits",0,6000))return false;
        if(gas.contains("MeasurementLiquid") && (!gas.contains("MeasurementLiquid",10)
            || !CastingProcessV009.validMeasurement(gas.getCompound("MeasurementLiquid"))))return false;
        if(gas.contains("MeasurementConflict") && gas.getBoolean("MeasurementConflict")!=CastingGasBindingV009.measurementConflict(tag.getInt("Height"),gas.getCompound("MeasurementLiquid").getDouble("VolumeUnits")))return false;
        if(!gas.contains("Version",3) || gas.getInt("Version")<1 || gas.getInt("Version")>2 || !bounded(gas,"Moles",0,1e9)
            || !bounded(gas,"Kelvin",273.15,CastingHeat.MAX_TEMPERATURE+273.15) || !bounded(gas,"FreeM3",Double.MIN_NORMAL,36)
            || !bounded(gas,"AbsoluteKPa",0,1e12) || !bounded(gas,"OpeningM2",0,66)
            || !bounded(gas,"MovingUnits",0,30) || !bounded(gas,"FuelUnits",0,1036.80000001)
            || !bounded(gas,"LiquidUnits",0,147.13836001) || !bounded(gas,"RawSolidUnits",0,24.52306001)
            || !bounded(gas,"RawMeltUnits",0,24.52306001) || !bounded(gas,"FluxUnits",0,.06400001)
            || !bounded(gas,"RouteUnits",0,4.90461201))return false;
        if(tag.getInt("VisualVersion")>=7 && !validVacuumPresentation(tag,gas))return false;
        if(Math.abs(gas.getDouble("Kelvin")-tag.getDouble("Degrees")-273.15)>1e-7)return false;
        double pressure=gas.getDouble("Moles")*CastingGasState.R*gas.getDouble("Kelvin")/gas.getDouble("FreeM3")/1000;
        if(Math.abs(pressure-gas.getDouble("AbsoluteKPa"))>1e-7*Math.max(1,pressure))return false;
        if(gas.getDouble("RawSolidUnits")+gas.getDouble("RawMeltUnits")>24.52306001
            || Math.abs(gas.getDouble("RouteUnits")-tag.getCompound("Flow").getDouble("InsideGasAllocation")*.2452306)>1e-7)return false;
        long start=tag.getLong("BellowsStart"),tick=tag.getLong("Tick");
        if(tag.getLong("BellowsSequence")==0){if(start!=Long.MIN_VALUE || tag.getDouble("BellowsPull")!=0)return false;}
        else if(start==Long.MIN_VALUE || start>tick || start>Long.MAX_VALUE-60)return false;
        for(String key:new String[]{"Raw","BurningInput"}){
            CompoundTag item=tag.getCompound(key);
            if(!item.isEmpty() && (!item.contains("id",8) || !item.contains("Count",1) || item.getByte("Count")!=1
                || net.minecraft.resources.ResourceLocation.tryParse(item.getString("id"))==null || ItemStack.of(item).isEmpty()))return false;
        }
        return true;
    }
    private static boolean validVacuumPresentation(CompoundTag tag,CompoundTag gas){
        if(gas.getInt("Version")!=2 || !gas.contains("Bound",1) || !gas.contains("Domain",8) || !gas.getString("Domain").equals("MELT")
            || gas.getBoolean("Bound")!=tag.getBoolean("GasBound") || !gas.contains("Vacuum",10) || !gas.contains("Firebox",10))return false;
        var v=gas.getCompound("Vacuum");var fire=gas.getCompound("Firebox");
        if(!v.contains("Version",3) || v.getInt("Version")<1 || v.getInt("Version")>3 || !v.contains("Bound",1) || !v.contains("Sealed",1)
            || !v.contains("OutletFromTank",1) || !v.contains("ExtractionTick",4) || !v.contains("ExtractionSequence",4)
            || v.getLong("ExtractionSequence")<0 || v.getLong("ExtractionTick")>tag.getLong("Tick") || !bounded(v,"ExtractedMoles",0,1e9)
            || !bounded(fire,"Moles",0,1e9) || !bounded(fire,"FreeM3",Double.MIN_NORMAL,36) || !bounded(fire,"AbsoluteKPa",0,1e12))return false;
        for(String key:new String[]{"MaterialPhase","FluxPhase","EntryPhase","EntryAmount","OutletAmount"})
            if(!v.contains(key,3) || v.getInt(key)<0)return false;
        if(v.getInt("MaterialPhase")>=CastingVacuumV046.LoadPhase.values().length || v.getInt("FluxPhase")>=CastingVacuumV046.LoadPhase.values().length
            || v.getInt("EntryPhase")>=CastingVacuumV046.LiquidPhase.values().length
            || v.getInt("EntryAmount")>20 || v.getInt("OutletAmount")>40
            || v.getInt("EntryAmount")>tag.getInt("CrucibleAmount")
            || v.getInt("OutletAmount")>(v.getBoolean("OutletFromTank")?tag.getInt("TankAmount"):tag.getInt("CrucibleAmount")))return false;
        if(!validEntryEvent(tag,v))return false;
        for(String prefix:List.of("Material","Flux"))if(v.contains(prefix+"Loading")){
            if(!v.contains(prefix+"Loading",10))return false;
            var loading=v.getCompound(prefix+"Loading");
            if(!CastingVacuumV046.validLoading(loading,v.getInt(prefix+"Phase"))
                || loading.getLong("PhaseStart")>tag.getLong("Tick"))return false;
        }
        if(v.contains("Tick") && (!v.contains("Tick",4) || v.getLong("Tick")>tag.getLong("Tick")))return false;
        if(v.contains("PumpSource") && (!v.contains("PumpSource",8) || !CastingVacuumV046.validPumpSource(v.getString("PumpSource"))))return false;
        if(v.getInt("Version")==1){
            if(!v.contains("OutletPhase",3) || v.getInt("OutletPhase")<0 || v.getInt("OutletPhase")>=CastingVacuumV046.LiquidPhase.values().length
                || v.getInt("OutletAmount")>20)return false;
        }else{
            if(!v.contains("OutletLanes",9))return false;
            var lanes=v.getList("OutletLanes",10);if(lanes.isEmpty() || lanes.size()>2)return false;
            java.util.Set<String> ids=new java.util.HashSet<>();int total=0,committed=0;
            for(int i=0;i<lanes.size();i++){
                var lane=lanes.getCompound(i);String id=lane.getString("Id");
                if(!lane.contains("Id",8) || !id.matches("[a-z][a-z0-9_]{0,31}") || !ids.add(id)
                    || !lane.contains("Phase",3) || lane.getInt("Phase")<0 || lane.getInt("Phase")>=CastingVacuumV046.LiquidPhase.values().length
                    || !lane.contains("Amount",3) || lane.getInt("Amount")<0 || lane.getInt("Amount")>20
                    || (lane.getInt("Amount")==0)!=(lane.getInt("Phase")==CastingVacuumV046.LiquidPhase.EVACUATING.ordinal() || lane.getInt("Phase")==CastingVacuumV046.LiquidPhase.PRIMING.ordinal())
                    || !lane.contains("GasInitialized",1) || !bounded(lane,"Moles",0,1e9)
                    || !bounded(lane,"Kelvin",273.15,1873.15) || !lane.contains("LastCommitTick",4)
                    || lane.getLong("LastCommitTick")>tag.getLong("Tick") || !lane.contains("LastCommitAmount",3)
                    || lane.getInt("LastCommitAmount")<0 || lane.getInt("LastCommitAmount")>20)return false;
                if(!lane.getBoolean("GasInitialized") && lane.getDouble("Moles")!=0)return false;
                if(v.getBoolean("Bound")){
                    if(!bounded(lane,"FreeM3",Double.MIN_NORMAL,36) || !bounded(lane,"AbsoluteKPa",0,1e12)
                        || !lane.contains("RecoveryTicksBound",3) || lane.getInt("RecoveryTicksBound")<1 || lane.getInt("RecoveryTicksBound")>1000000)return false;
                    double p=lane.getBoolean("GasInitialized")?lane.getDouble("Moles")*CastingGasState.R*lane.getDouble("Kelvin")/lane.getDouble("FreeM3")/1000:CastingGasState.ATMOSPHERIC_KPA;
                    if(Math.abs(p-lane.getDouble("AbsoluteKPa"))>1e-7*Math.max(1,p))return false;
                }
                total+=lane.getInt("Amount");if(lane.getLong("LastCommitTick")==tag.getLong("Tick"))committed+=lane.getInt("LastCommitAmount");
            }
            if(total!=v.getInt("OutletAmount") || committed>20
                || !v.getBoolean("OutletFromTank") && total+v.getInt("EntryAmount")>tag.getInt("CrucibleAmount"))return false;
        }
        if(gas.getBoolean("Bound")){
            if(!v.getBoolean("Bound") || !bounded(v,"MeltKPa",0,1e12) || !bounded(v,"TankKPa",0,1e12)
                || !bounded(v,"ReferenceKPa",0,1e12) || !bounded(gas,"ReferenceKPa",0,1e12)
                || !bounded(gas,"ReferenceMoles",0,1e9) || !bounded(gas,"ReferenceFreeM3",Double.MIN_NORMAL,36)
                || !bounded(gas,"ReferenceKelvin",273.15,1873.15)
                || !bounded(gas,"MeasurementWellY",-256,256) || !bounded(gas,"MeasurementReferenceY",-256,256)
                || !bounded(gas,"MeasurementConserved",Double.MIN_NORMAL,200000) || !gas.contains("MeasurementRange",3)
                || gas.getInt("MeasurementRange")<0 || gas.getInt("MeasurementRange")>=CastingManometerV009.Range.values().length
                || Math.abs(gas.getDouble("MeasurementConserved")-gas.getCompound("MeasurementLiquid").getDouble("VolumeUnits"))>1e-6)return false;
            double ref=gas.getDouble("ReferenceMoles")*CastingGasState.R*gas.getDouble("ReferenceKelvin")/gas.getDouble("ReferenceFreeM3")/1000;
            if(Math.abs(ref-gas.getDouble("ReferenceKPa"))>1e-7*Math.max(1,ref)
                || Math.abs(v.getDouble("MeltKPa")-gas.getDouble("AbsoluteKPa"))>1e-7*Math.max(1,gas.getDouble("AbsoluteKPa")))return false;
        }
        return true;
    }
    private static CastingVacuumV046.EntryEvent entryEvent(CompoundTag tag){
        var vacuum=tag.getCompound("Gas").getCompound("Vacuum");
        return vacuum.contains("EntryEvent",10)?CastingVacuumV046.EntryEvent.read(vacuum.getCompound("EntryEvent")):CastingVacuumV046.EntryEvent.inactive(0);
    }
    private static boolean validEntryEvent(CompoundTag tag,CompoundTag vacuum){
        if(!vacuum.contains("EntryEvent"))return true; // Older readonly snapshots had no trace.
        if(!vacuum.contains("EntryEvent",10))return false;
        try{
            var event=entryEvent(tag);if(event.amount()==0)return true;
            long now=tag.getLong("Tick");
            if(!vacuum.getBoolean("Bound") || !vacuum.getBoolean("Sealed") || !tag.hasUUID("TankId") || tag.getBoolean("RetainedTank")
                || event.phase(now)==0)return false;
            return event.tick()!=now || tag.contains("InternalCommitted",3) && tag.contains("InternalTick",4)
                && tag.getInt("InternalCommitted")==event.amount() && tag.getLong("InternalTick")==event.tick();
        }catch(IllegalArgumentException invalid){return false;}
    }
    private static boolean bounded(CompoundTag tag,String key,double min,double max){
        return tag.contains(key,6) && Double.isFinite(tag.getDouble(key)) && tag.getDouble(key)>=min && tag.getDouble(key)<=max;
    }
    private CompoundTag presentation() {
        CompoundTag tag = new CompoundTag(); tag.putInt("VisualVersion", 10);
        tag.putByte("ValvePresence",(byte)valvePresence); tag.putLong("Owner", worldPosition.asLong());
        tag.putString("Dimension",level==null?"":level.dimension().location().toString());
        tag.putUUID("Assembly", assembly); tag.putUUID("Epoch", epoch); tag.putLong("Sequence", sequence);
        tag.putLong("Tick", level == null ? 0 : level.getGameTime()); tag.putBoolean("Formed", formed());
        tag.putInt("Reason", reason.ordinal()); tag.putBoolean("Mirrored", mirrored); tag.putBoolean("Invalid", quarantine != null);
        tag.putInt("Height",process.height());tag.putBoolean("GrowthPending",growthPending);
        if(tankId!=null)tag.putUUID("TankId",tankId);
        var tank=process.tank();boolean physicalTank=tank!=null && tankPartsValid(layout(),process);
        tag.putBoolean("RetainedTank",tank!=null && !physicalTank);
        tag.putInt("CrucibleAmount",process.crucible().amount());tag.putInt("TankAmount",tank==null?0:tank.amount());
        tag.putInt("TankPhase",tank==null?0:tank.phase().ordinal());tag.putInt("TankCold",tank==null?0:tank.coldTicks());
        tag.putInt("TankRemelt",tank==null?0:tank.remeltTicks());
        tag.putBoolean("Enabled", process.enabled()); tag.putBoolean("Burning", formed() && process.burning());
        tag.putBoolean("ValveOpen", process.valveOpen()); tag.putInt("ValveStep",process.valveIndex());tag.putInt("ValveRate",process.valveRate());
        tag.put("ValveMotion",process.valveMotion().save());tag.putDouble("ValveAngle",process.valveMotion().angle(level==null?0:level.getGameTime()));
        tag.putDouble("Degrees", process.heat.degrees);
        tag.putInt("MeltThreshold", process.meltingThreshold(level)); tag.putInt("HeatCap", CastingHeat.MAX_TEMPERATURE);
        tag.putInt("Remaining", process.heat.remaining); tag.putInt("Duration", process.heat.duration); tag.putInt("Blow", process.heat.blowTicks);
        tag.putDouble("RemainingUnits", process.heat.remainingUnits());
        tag.putDouble("BurnRate", tag.getBoolean("Burning") ? process.heat.burnRate() : 0);
        tag.putLong("EstimatedBurnTicks", process.heat.estimatedBurnTicks());
        tag.putInt("Amount", process.totalAmount()); tag.putInt("Capacity", physicalTank?process.capacity():200); tag.putInt("Progress", process.progress());
        tag.putInt("Phase", process.crucible().phase().ordinal()); tag.putInt("ColdTicks", process.crucible().coldTicks());
        tag.putInt("RemeltTicks", process.crucible().remeltTicks()); tag.putInt("Flux", process.queuedFluxCount());
        tag.putInt("QueuedRaw", process.queuedRawCount()); tag.putInt("FuelSlots", process.fuelSlotCount());
        tag.putBoolean("StoredLava",process.storedLava());tag.putDouble("LavaPoolFraction",process.lavaPoolFraction());
        tag.putInt("SolidFuelCount",process.solidFuelCount());tag.putInt("SolidFuelCapacity",process.solidFuelCapacity());tag.putInt("LavaStatus",process.lavaStatus());
        tag.put("FuelDisplay",CastingFireboxVisualV052.display(process));
        ItemStack raw=process.presentationRaw();
        tag.put("Raw", CastingVisualState.displayStack(raw));
        tag.putInt("RawRole",process.rawRole());
        tag.putBoolean("PaidFlux",process.hasPaidFlux());tag.putString("Content",process.content());
        tag.put("BurningInput", CastingVisualState.displayStack(process.heat.remaining>0?process.heat.burningInput:ItemStack.EMPTY));
        tag.putBoolean("GrilleOpen",process.grilleOpen());tag.putBoolean("Lava",process.heat.lava && process.heat.remaining>0);
        tag.putLong("BellowsSequence",process.bellowsSequence());tag.putLong("BellowsStart",process.bellowsStart());
        tag.putDouble("BellowsFrom",process.bellowsFrom());tag.putDouble("BellowsPull",process.bellowsPull(level==null?0:level.getGameTime()));
        tag.put("Gas",gasPresentation());tag.putBoolean("GasBound",tag.getCompound("Gas").getBoolean("Bound") && quarantine==null && !tag.getCompound("Gas").getBoolean("MeasurementConflict"));
        tag.putInt("InternalCommitted",process.internalMoveTick()==tag.getLong("Tick")?process.internalMoved():0);tag.putLong("InternalTick",process.internalMoveTick());
        tag.put("Flow",flowPresentation()); return tag;
    }
    private boolean publish() {
        if (level == null || level.isClientSide) return false;
        CastingWorldContextV009.publishPose(this);
        if (level.captureBlockSnapshots || level.restoringBlockSnapshots) return false;
        CompoundTag next = presentation(), compare = next.copy(); compare.remove("Sequence"); compare.remove("Tick");
        boolean first=published==null;
        boolean followup=!first && epochFollowup && level.getGameTime()>firstPublishedTick;
        if (!first && published.equals(compare) && !followup) return false;
        if(first){firstPublishedTick=level.getGameTime();epochFollowup=true;}
        else if(followup)epochFollowup=false;
        published = compare; if (sequence < Long.MAX_VALUE) sequence++;
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
        return true;
    }
    public CompoundTag getUpdateTag() { return presentation(); }
    public Packet<ClientGamePacketListener> getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
    public void onDataPacket(Connection connection, ClientboundBlockEntityDataPacket packet) { if (packet.getTag() != null) handleUpdateTag(packet.getTag()); }
    public void handleUpdateTag(CompoundTag tag) {
        if (level == null || !level.isClientSide || tag.sizeInBytes() > 76000
            || !tag.contains("VisualVersion", 3) || (tag.getInt("VisualVersion") < 4 || tag.getInt("VisualVersion") > 10) || !tag.contains("Owner", 4)
            || tag.getLong("Owner") != worldPosition.asLong() || !tag.hasUUID("Epoch") || !tag.hasUUID("Assembly")
            || !tag.contains("Dimension",8) || tag.getString("Dimension").length()>256 || !tag.getString("Dimension").equals(level.dimension().location().toString())
            || !tag.contains("Sequence", 4) || tag.getLong("Sequence") < 0 || !tag.contains("Tick", 4) || tag.getLong("Tick")<0
            || !tag.contains("Degrees", 6) || !Double.isFinite(tag.getDouble("Degrees")) || tag.getDouble("Degrees") < 0 || tag.getDouble("Degrees") > CastingHeat.MAX_TEMPERATURE) return;
        if (tag.getInt("VisualVersion") >= 6 || tag.contains("MeltThreshold") || tag.contains("HeatCap")) {
            if (!tag.contains("MeltThreshold",3) || !tag.contains("HeatCap",3)
                || tag.getInt("MeltThreshold") < 0 || tag.getInt("MeltThreshold") > CastingReservoirV009.MAX_MELTING_POINT
                || tag.getInt("HeatCap") != CastingHeat.MAX_TEMPERATURE) return;
        }
        if (tag.getInt("VisualVersion") >= 6) {
            if (!bounded(tag,"RemainingUnits",0,Integer.MAX_VALUE) || !bounded(tag,"BurnRate",0,CastingBurnCurve.MAX_MULTIPLIER)
                || !tag.contains("EstimatedBurnTicks",4) || tag.getLong("EstimatedBurnTicks") < 0
                || tag.getDouble("RemainingUnits") > tag.getInt("Duration")
                || Math.ceil(tag.getDouble("RemainingUnits")) != tag.getInt("Remaining")
                || tag.getLong("EstimatedBurnTicks") < Math.ceil(tag.getDouble("RemainingUnits")/CastingBurnCurve.MAX_MULTIPLIER)
                || tag.getLong("EstimatedBurnTicks") > Math.ceil(tag.getDouble("RemainingUnits")/CastingBurnCurve.MIN_MULTIPLIER)
                || !tag.getBoolean("Burning") && tag.getDouble("BurnRate") != 0) return;
        }
        if(tag.getInt("VisualVersion")>=5 && (!tag.contains("ValvePresence",1) || tag.getByte("ValvePresence")<0 || tag.getByte("ValvePresence")>2
            || tag.getCompound("Flow").getInt("Version")!=3
            || !tag.contains("ValveMotion",10) || !tag.contains("ValveStep",3) || !tag.contains("ValveRate",3) || !tag.contains("ValveAngle",6)))return;
        if(tag.getInt("VisualVersion")==4 && tag.getCompound("Flow").getInt("Version")!=2)return;
        for (String key : new String[]{"Formed","Mirrored","Invalid","Enabled","Burning","ValveOpen","GrilleOpen","GasBound","GrowthPending","RetainedTank"}) if (!tag.contains(key,1)) return;
        for (String key : new String[]{"Reason","Remaining","Duration","Blow","Amount","Capacity","Progress","Phase","ColdTicks","RemeltTicks","Flux","QueuedRaw","FuelSlots","Height","CrucibleAmount","TankAmount","TankPhase","TankCold","TankRemelt"}) if (!tag.contains(key,3)) return;
        if (tag.getInt("Reason") < 0 || tag.getInt("Reason") >= CastingStructureV009.Reason.values().length
            || tag.getInt("Remaining") < 0 || tag.getInt("Duration") < tag.getInt("Remaining")
            || tag.getInt("Blow") < 0 || tag.getInt("Blow") > (tag.getInt("VisualVersion")>=8?CastingBellowsV009.DURATION:60) || tag.getInt("Amount") < 0 || tag.getInt("Amount") > 600
            || tag.getInt("Capacity") < 200 || tag.getInt("Capacity") > 600 || tag.getInt("Amount") > tag.getInt("Capacity") && !tag.getBoolean("RetainedTank")
            || tag.getInt("Progress") < 0 || tag.getInt("Progress") > 100 || tag.getInt("Phase") < 0 || tag.getInt("Phase") > 1
            || tag.getInt("ColdTicks") < 0 || tag.getInt("ColdTicks") > 600 || tag.getInt("RemeltTicks") < 0 || tag.getInt("RemeltTicks") > 100
            || tag.getInt("Flux") < 0 || tag.getInt("Flux") > 64 || tag.getInt("QueuedRaw") < 0 || tag.getInt("QueuedRaw") > 64
            || tag.getInt("Height")<2 || tag.getInt("Height")>4 || tag.getInt("CrucibleAmount")<0 || tag.getInt("CrucibleAmount")>200
            || tag.getInt("TankAmount")<0 || tag.getInt("TankAmount")>400 || tag.getInt("CrucibleAmount")+tag.getInt("TankAmount")!=tag.getInt("Amount")
            || tag.getInt("TankPhase")<0 || tag.getInt("TankPhase")>1 || tag.getInt("TankCold")<0 || tag.getInt("TankCold")>600
            || tag.getInt("TankRemelt")<0 || tag.getInt("TankRemelt")>100
            || tag.getInt("FuelSlots") < 0 || tag.getInt("FuelSlots") > (tag.getInt("VisualVersion")>=8?tag.getInt("Height")*8:4)
            || !tag.contains("Raw", 10) || !tag.contains("BurningInput",10)
            || tag.getCompound("Raw").sizeInBytes() > 16384 || tag.getCompound("BurningInput").sizeInBytes() > 16384) return;
        if(tag.getInt("VisualVersion")>=8 && (!tag.contains("SolidFuelCount",3)||tag.getInt("SolidFuelCount")<0
            || !tag.contains("SolidFuelCapacity",3)||tag.getInt("SolidFuelCapacity")!=tag.getInt("Height")*8
            || !tag.contains("LavaStatus",3)||tag.getInt("LavaStatus")<0||tag.getInt("LavaStatus")>2))return;
        if(tag.getInt("VisualVersion")>=10&&!CastingFireboxVisualV052.valid(tag))return;
        if(tag.getInt("VisualVersion")>=9 && (!tag.contains("StoredLava",1) || !bounded(tag,"LavaPoolFraction",0,1)
            || tag.getBoolean("StoredLava")!=(tag.getInt("LavaStatus")==1)
            || (tag.getDouble("LavaPoolFraction")>0)!=(tag.getInt("LavaStatus")>0)
            || tag.getBoolean("Lava")!=(tag.getInt("LavaStatus")==2)
            || tag.getBoolean("StoredLava") && tag.getDouble("LavaPoolFraction")!=1))return;
        if(tag.contains("InternalCommitted") && (!tag.contains("InternalCommitted",3) || tag.getInt("InternalCommitted")<0 || tag.getInt("InternalCommitted")>20
            || !tag.contains("InternalTick",4) || tag.getInt("InternalCommitted")>0 && tag.getLong("InternalTick")!=tag.getLong("Tick")))return;
        if(tag.contains("ValveMotion") || tag.contains("ValveStep") || tag.contains("ValveRate") || tag.contains("ValveAngle")){
            try{
                if(!tag.contains("ValveMotion",10) || !tag.contains("ValveStep",3) || !tag.contains("ValveRate",3) || !tag.contains("ValveAngle",6))return;
                var valve=CastingValveControlV032.read(tag.getCompound("ValveMotion"));
                if(valve.index()!=tag.getInt("ValveStep") || valve.rate()!=tag.getInt("ValveRate") || (valve.rate()>0)!=tag.getBoolean("ValveOpen")
                    || valve.turnStart()>tag.getLong("Tick") || valve.shakeStart()>tag.getLong("Tick")
                    || !Double.isFinite(tag.getDouble("ValveAngle")) || tag.getDouble("ValveAngle")!=valve.angle(tag.getLong("Tick")))return;
            }catch(IllegalArgumentException invalid){return;}
        }
        if(tag.getInt("VisualVersion")>=5 && (tag.getByte("ValvePresence")==0 && tag.getInt("ValveRate")!=20
            || tag.getByte("ValvePresence")==2 && tag.getInt("ValveRate")!=0))return;
        if (!tag.contains("Flow",10) || !validFlowTag(tag.getCompound("Flow")) || !validGasPresentation(tag)) return;
        UUID incoming = tag.getUUID("Epoch"); if (retiredEpochs.contains(incoming)) return;
        if (clientVisual != null) {
            UUID previous = clientVisual.getUUID("Epoch");
            if(tag.getLong("Tick")<clientVisual.getLong("Tick"))return;
            if (previous.equals(incoming)) {
                if (tag.getLong("Sequence") <= clientVisual.getLong("Sequence")) return;
                try{if(!entryEvent(tag).follows(entryEvent(clientVisual)))return;}catch(IllegalArgumentException invalid){return;}
            }
            else {
                if (tag.getLong("Tick") <= clientVisual.getLong("Tick")) return;
                retiredEpochs.addLast(previous); if (retiredEpochs.size() > 8) retiredEpochs.removeFirst();
            }
        }
        clientVisual = tag.copy(); assembly = tag.getUUID("Assembly");tankId=tag.hasUUID("TankId")?tag.getUUID("TankId"):null;
        CastingWorldContextV009.publishPose(this);
        CastingWorldContextV009.reconcile(this);
    }
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        if (quarantine != null) { tag.put("QuarantinedPayload", quarantine.copy()); return; }
        tag.putInt("StorageVersion",1); tag.putLong("Revision",revision); tag.putUUID("Assembly",assembly);
        if(installer!=null)tag.putUUID("Installer",installer);if(tankId!=null)tag.putUUID("TankId",tankId);tag.putLong("LastGrowthTick",lastGrowthTick);
        tag.putBoolean("Mirrored",mirrored); tag.putLong("LastUseTick",lastUseTick); tag.put("Process",process.save());
    }
    public void load(CompoundTag tag) {
        CastingWorldContextV009.forget(this);
        super.load(tag); if (level != null && level.isClientSide) return;
        flow=CastingPath.blocked(CastingPath.FlowStatus.INCOMPLETE);flowMoved=flowTargetAmount=flowRateAtCommit=flowWasted=0;valvePresence=0;flowInsideGasMB=0;flowTargetEpoch=null;flowSourceTank=false;flowTick=Long.MIN_VALUE;flowContent="";
        process = new CastingProcessV009(); quarantine = null;installer=tankId=pendingBuilder=null;growthPending=false;lastGrowthTick=Long.MIN_VALUE; formed = false; dirty = true; proof = null;
        gasProjection=null;missingOpeningM2=0;missingMaterial=false;
        gasPresence=new CastingGasBindingV009.Presence(0,false,false,false,false);
        epoch = UUID.randomUUID(); sequence = 0; published = clientVisual = null; retiredEpochs.clear();
        firstPublishedTick=Long.MIN_VALUE;epochFollowup=false;
        if (tag.contains("QuarantinedPayload",10)) { quarantine = tag.getCompound("QuarantinedPayload").copy(); return; }
        try {
            if (!tag.contains("StorageVersion",3) || tag.getInt("StorageVersion") != 1 || !tag.contains("Revision",4)
                || tag.getLong("Revision") < 0 || !tag.hasUUID("Assembly") || !tag.contains("Mirrored",1)
                || !tag.contains("LastUseTick",4) || !tag.contains("Process",10)) throw new IllegalArgumentException("Invalid fuel payload");
            CastingProcessV009 checked = CastingProcessV009.load(tag.getCompound("Process"));
            process = checked; revision = tag.getLong("Revision"); assembly = tag.getUUID("Assembly");
            if(tag.contains("Installer") && !tag.hasUUID("Installer") || tag.contains("TankId") && !tag.hasUUID("TankId")
                || tag.contains("LastGrowthTick") && !tag.contains("LastGrowthTick",4))throw new IllegalArgumentException("Invalid native ownership fields");
            installer=tag.hasUUID("Installer")?tag.getUUID("Installer"):null;
            tankId=tag.hasUUID("TankId")?tag.getUUID("TankId"):process.tank()!=null?UUID.randomUUID():null;
            lastGrowthTick=tag.contains("LastGrowthTick",4)?tag.getLong("LastGrowthTick"):Long.MIN_VALUE;
            mirrored = tag.getBoolean("Mirrored"); lastUseTick = tag.getLong("LastUseTick");
        } catch (RuntimeException invalid) { quarantine = tag.copy(); }
    }
    public ItemStack dropSnapshot() {
        ItemStack item = new ItemStack(CastingRegistry.FUEL_PORT.get()); CompoundTag paid = new CompoundTag();
        saveAdditional(paid); item.getOrCreateTag().put("CastingPayload", paid); return item;
    }
}
