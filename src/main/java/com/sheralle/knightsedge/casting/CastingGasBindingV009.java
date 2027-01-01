package com.sheralle.knightsedge.casting;

/** Exact gas projection. The isolated MELT domain gates qualified melt ticks, never fuel or paid charges. */
public final class CastingGasBindingV009 {
    public static final double MODEL_UNITS_PER_M3=4096;
    public static final double AMBIENT_KELVIN=273.15;
    // Explicit phenomenological ventilation:0.5m/s effective aperture speed;20 server ticks/s.
    public static final double APERTURE_SPEED_M_S=.5;
    // Display-only outgassing:0.05mol/s while actually burning, independent of registered duration.
    // This is a simulation coefficient, not a claim about the chemistry of arbitrary Mod fuels.
    public static final double COMBUSTION_MOL_PER_TICK=.05/20;
    public static final double STROKE_M3=7.7*4.7*2.5/MODEL_UNITS_PER_M3;
    public static final double BELLOWS_MOL=CastingGasState.ATMOSPHERIC_KPA*1000*STROKE_M3/(CastingGasState.R*AMBIENT_KELVIN);
    // Legacy public stroke constants above remain API-only; runtime uses the frozen actual piston.
    public record Presence(double removedStationaryUnits,boolean bellows,boolean crucible,boolean flux,boolean known) {
        public Presence {
            if(!Double.isFinite(removedStationaryUnits) || removedStationaryUnits<0 || removedStationaryUnits>12000)
                throw new IllegalArgumentException("Gas stationary loss");
        }
    }
    public record Projection(CastingProcessV009.GasGeometry gas,double movingUnits,double fuelUnits,
                             double rawUnits,double fluxUnits,double liquidUnits,double openingM2,double wellUnits) {}
    public static Projection project(CastingProcessV009 process,boolean physicalTank,double additionalOpeningM2,double streamInsideMB,Presence presence,long tick){
        var art=CastingArtDataV009.data();
        if(art.vacuum(process.height(),physicalTank)!=null)return separated(process,physicalTank,additionalOpeningM2,presence,tick);
        var cavity=art.cavity(process.height(),physicalTank);
        double pull=process.bellowsPull(tick);
        double moving=presence.bellows()?movingVolume(pull):0;
        double fuel=process.heat.duration<=0?0:art.lavaVolumeUnits()
            *process.heat.remaining/process.heat.duration;
        // Active solid fuel uses the same calibrated firebox charge envelope as the liquid charge,
        // with actual fuel identity/sprite. Queued portions are NOT admitted physical firebox material.
        double raw=!presence.crucible() || !process.hasPaidRaw()?0:100*art.unitsPerMB();
        double flux=presence.flux() && process.hasPaidFlux()?Math.pow(.4,3):0;
        if(!Double.isFinite(streamInsideMB) || streamInsideMB<0 || streamInsideMB>20)throw new IllegalArgumentException("Flow allocation");
        double liquid=((presence.crucible()?process.crucible().amount():0)+(physicalTank && process.tank()!=null?process.tank().amount():0))*art.unitsPerMB();
        double open=(process.grilleOpen()?art.openAreaM2():art.closedAreaM2())+additionalOpeningM2;
        if(!Double.isFinite(open) || open<0 || open>66)throw new IllegalArgumentException("Invalid actual opening area");
        double base=cavity.restFreeM3()+presence.removedStationaryUnits()/MODEL_UNITS_PER_M3;
        double displaced=(moving+fuel+raw+flux+liquid+streamInsideMB*art.unitsPerMB())/MODEL_UNITS_PER_M3;
        double actualStroke=art.motion().pistonArea()*art.motion().travel()/MODEL_UNITS_PER_M3;
        double blow=CastingGasState.ATMOSPHERIC_KPA*1000*actualStroke/(CastingGasState.R*AMBIENT_KELVIN);
        double water=0;var meter=art.presentation().manometers().get(process.height());
        if(meter!=null && process.measurementVolumeUnits()>0 && !measurementConflict(process)){
            double maxWater=wellVolume(meter,meter.geometry().well().maximum(),cavity.topY());
            double hi=process.gas(new CastingProcessV009.GasGeometry(base,displaced+maxWater/MODEL_UNITS_PER_M3,0,COMBUSTION_MOL_PER_TICK,blow)).absoluteKPa(),lo=0;
            // Monotone equilibrium: greater pressure lowers well water, increasing furnace free volume.
            for(int i=0;i<64;i++){
                double p=(lo+hi)/2;
                var level=CastingManometerV009.solve(meter.geometry(),p,process.measurementVolumeUnits());
                double volume=wellVolume(meter,level.wellY(),cavity.topY());
                double actual=process.gas(new CastingProcessV009.GasGeometry(base,displaced+volume/MODEL_UNITS_PER_M3,0,COMBUSTION_MOL_PER_TICK,blow)).absoluteKPa();
                if(actual>p)lo=p;else hi=p;
            }
            water=wellVolume(meter,CastingManometerV009.solve(meter.geometry(),(lo+hi)/2,process.measurementVolumeUnits()).wellY(),cavity.topY());
        }
        displaced+=water/MODEL_UNITS_PER_M3;
        double free=base-displaced,exchange=-Math.expm1(-APERTURE_SPEED_M_S*open/(20*free));
        var gas=new CastingProcessV009.GasGeometry(base,displaced,exchange,COMBUSTION_MOL_PER_TICK,blow);
        return new Projection(gas,moving,fuel,raw,flux,liquid,open,water);
    }

    private record VacuumKey(int height,boolean tank,double degrees,boolean atmosphericMelt,boolean raw,boolean flux,
                             boolean queuedRaw,boolean queuedFlux,int crucible,int tankAmount,
                             int entry,int outlet,boolean outletFromTank,double charge,
                             double meltMoles,double tankMoles,double referenceMoles,double referenceC,
                             boolean meltInitialized,boolean tankInitialized,boolean referenceInitialized) {}
    public record VacuumProjection(CastingVacuumV046.Geometry geometry,CastingGasState.Snapshot melt,
                                   CastingGasState.Snapshot reference,CastingGasState.Snapshot tank,
                                   CastingManometerV009.Reading measurement) {}
    /** Bounded scalar hydrostatics; fixed partitions are loaded once, never unioned on tick/render. */
    public static VacuumProjection vacuum(CastingProcessV009 process,boolean installedTank){
        var art=CastingArtDataV009.data();var shape=art.vacuum(process.height(),installedTank);
        var meter=art.presentation().manometers().get(process.height());
        if(shape==null || meter==null || !process.measurementSnapshot().getBoolean("Initialized")
            || measurementConflict(process))return null;
        double unit=art.unitsPerMB(),t=process.heat.degrees;
        var state=process.vacuum();
        var key=new VacuumKey(process.height(),installedTank,t,process.atmosphericMelt(),process.hasPaidRaw(),process.hasPaidFlux(),process.queuedRawCount()>0,
            process.queuedFluxCount()>0,process.crucible().amount(),process.tank()==null?0:process.tank().amount(),
            state.entryAllocation(),state.outletAllocation(),state.outletFromTank(),process.measurementVolumeUnits(),
            state.melt().ownedMoles(),state.tank().ownedMoles(),state.reference().ownedMoles(),state.referenceDegrees(),
            state.melt().initialized(),state.tank().initialized(),state.reference().initialized());
        var cached=process.cachedVacuum(key);if(cached!=null)return cached;
        double raw=process.hasPaidRaw()?100*unit:0,flux=process.hasPaidFlux()?Math.pow(.4,3):0;
        double relocated=state.entryAllocation()+(state.outletFromTank()?0:state.outletAllocation());
        double base=(shape.meltUnits()-raw-flux-(process.crucible().amount()-relocated)*unit)/MODEL_UNITS_PER_M3;
        double tankFree=(shape.tankUnits()-(installedTank && process.tank()!=null
            ?process.tank().amount()-(state.outletFromTank()?state.outletAllocation():0):0)*unit)/MODEL_UNITS_PER_M3;
        if(base<=0 || installedTank && tankFree<=0)throw new IllegalStateException("Occupied vacuum domain");
        var g=meter.geometry();double charge=process.measurementVolumeUnits();
        var limits=CastingManometerV009.solve(g,0,0,charge);
        if(limits.range()==CastingManometerV009.Range.CHARGE_INCOMPATIBLE)return null;
        double lo=limits.minimumKPa()/CastingManometerV009.GRAVITY*16,
               hi=limits.maximumKPa()/CastingManometerV009.GRAVITY*16;
        // DENSITY=1000kg/m3 cancels kPa conversion here; head is measured in model units.
        double head=0;
        for(int i=0;i<64;i++){
            head=(lo+hi)/2;
            var level=CastingManometerV009.solve(g,Math.max(0,head)*CastingManometerV009.GRAVITY/16,
                Math.max(0,-head)*CastingManometerV009.GRAVITY/16,charge);
            double mFree=base-g.well().volume(level.wellY())/MODEL_UNITS_PER_M3;
            double rFree=(shape.referenceHeadspaceUnits()+g.reference().volume(g.reference().maximum())
                -g.reference().volume(level.referenceY()))/MODEL_UNITS_PER_M3;
            if(mFree<=0 || rFree<=0)throw new IllegalStateException("Measurement gas volume");
            double p=process.atmosphericMelt()?CastingGasState.ATMOSPHERIC_KPA:state.melt().snapshot(t,mFree).absoluteKPa();
            double ref=state.reference().initialized()?state.reference().snapshot(state.referenceDegrees(),rFree).absoluteKPa():CastingVacuumV046.REFERENCE_INITIAL_KPA;
            double actual=(p-ref)*16/CastingManometerV009.GRAVITY;
            if(actual>head)lo=head;else hi=head;
        }
        var level=CastingManometerV009.solve(g,Math.max(0,head)*CastingManometerV009.GRAVITY/16,
            Math.max(0,-head)*CastingManometerV009.GRAVITY/16,charge);
        double mFree=base-g.well().volume(level.wellY())/MODEL_UNITS_PER_M3;
        double rFree=(shape.referenceHeadspaceUnits()+g.reference().volume(g.reference().maximum())
            -g.reference().volume(level.referenceY()))/MODEL_UNITS_PER_M3;
        var melt=state.melt().snapshot(t,mFree);
        var reference=state.reference().snapshot(state.referenceDegrees(),rFree);
        // Before the reference is physically charged, do not publish it as a measured vacuum.
        double ref=state.reference().initialized()?reference.absoluteKPa():CastingVacuumV046.REFERENCE_INITIAL_KPA;
        level=CastingManometerV009.solve(g,melt.absoluteKPa(),ref,charge);
        double materialFree=(shape.materialLockUnits()-(process.queuedRawCount()>0?100*unit:0))/MODEL_UNITS_PER_M3;
        double fluxFree=(shape.fluxLockUnits()-(process.queuedFluxCount()>0?Math.pow(.4,3):0))/MODEL_UNITS_PER_M3;
        var geometry=new CastingVacuumV046.Geometry(mFree,tankFree,rFree,materialFree,fluxFree,
            shape.tankEntryUnits()/MODEL_UNITS_PER_M3,shape.outletLanes().stream()
                .map(lane->new CastingVacuumV046.OutletLane(lane.id(),lane.freeUnits()/MODEL_UNITS_PER_M3)).toList(),
            shape.pumpSweptUnits()/MODEL_UNITS_PER_M3,
            exchange(shape.meltBreachArea()/256,mFree),tankFree>0?exchange(shape.tankBreachArea()/256,tankFree):0);
        return process.cacheVacuum(key,new VacuumProjection(geometry,melt,reference,installedTank?state.tank().snapshot(t,tankFree):null,level));
    }
    private static double exchange(double area,double volume){
        return -Math.expm1(-APERTURE_SPEED_M_S*area/(20*volume));
    }
    private static Projection separated(CastingProcessV009 process,boolean physicalTank,double additionalOpeningM2,Presence presence,long tick){
        var art=CastingArtDataV009.data();var shape=art.vacuum(process.height(),physicalTank);
        double moving=presence.bellows()?movingVolume(process.bellowsPull(tick)):0;
        double fuel=process.heat.duration<=0?0:art.lavaVolumeUnits()*process.heat.remainingUnits()/process.heat.duration;
        double base=shape.fireboxUnits()/MODEL_UNITS_PER_M3,displaced=(moving+fuel)/MODEL_UNITS_PER_M3;
        double area=shape.fireboxOpenArea()/256+additionalOpeningM2;
        double actualStroke=art.motion().pistonArea()*art.motion().travel()/MODEL_UNITS_PER_M3;
        var gas=new CastingProcessV009.GasGeometry(base,displaced,exchange(area,base-displaced),COMBUSTION_MOL_PER_TICK,
            CastingGasState.ATMOSPHERIC_KPA*1000*actualStroke/(CastingGasState.R*AMBIENT_KELVIN));
        return new Projection(gas,moving,fuel,process.hasPaidRaw()?100*art.unitsPerMB():0,process.hasPaidFlux()?Math.pow(.4,3):0,
            (process.crucible().amount()+(process.tank()==null?0:process.tank().amount()))*art.unitsPerMB(),area,0);
    }
    public static boolean measurementConflict(CastingProcessV009 process){
        return measurementConflict(process.height(),process.measurementVolumeUnits());
    }
    public static boolean measurementConflict(int height,double volume){
        var meter=CastingArtDataV009.data().presentation().manometers().get(height);
        if(meter==null || volume==0)return false;
        var g=meter.geometry();
        double low=g.well().volume(g.well().minimum())+g.reference().volume(g.reference().minimum())+g.pipeVolume();
        double high=g.well().volume(g.well().maximum())+g.reference().volume(g.reference().maximum())+g.pipeVolume();
        return volume<low || volume>high;
    }
    private static double wellVolume(CastingArtDataV009.Manometer meter,double surface,double top){
        double sum=0;
        for(var b:meter.well()){
            double x=Math.max(0,Math.min(46,b.maxX)-Math.max(2,b.minX)),z=Math.max(0,Math.min(46,b.maxZ)-Math.max(2,b.minZ));
            double y=Math.max(0,Math.min(Math.min(top,b.maxY),surface)-Math.max(2,b.minY));sum+=x*y*z;
        }
        return sum;
    }
    /** Seven-term analytic union, with continuous frozen swept/static nonintersection proof. */
    public static double movingVolume(double pull){return CastingArtDataV009.data().motion().volume(pull);}
    /** Frozen helper's three rigid-row translations, not its demo stage/timer. */
    public static double grilleOffset(int row,boolean open){
        if(row<0 || row>2)throw new IllegalArgumentException("Grille row");
        return open?29+row*.24-(23.8+row*2.12):0;
    }
    public static double grilleBlockingUnits(boolean open){
        return 7*.26*(open?1.5:6.39)+3*.22*11.06-7*.26*3*.22;
    }
    private static double overlap(double a,double b,double c,double d){return Math.max(0,Math.min(b,d)-Math.max(a,c));}
    private CastingGasBindingV009(){}
}
