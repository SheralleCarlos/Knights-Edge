package com.sheralle.knightsedge.casting;

import com.google.gson.*;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;

/** Authored canonical rigid matrices, shared by baked render and native exact surfaces. */
public final class CastingVacuumPoseV046 {
    public record Matrix(double a,double b,double c,double x,double d,double e,double f,double y,double g,double h,double i,double z) {
        public Vec3 point(Vec3 p){return normal(p).add(x,y,z);}
        public Vec3 normal(Vec3 p){return new Vec3(a*p.x+b*p.y+c*p.z,d*p.x+e*p.y+f*p.z,g*p.x+h*p.y+i*p.z);}
    }
    public record Motion(String kind,String signal,Vec3 axis,Vec3 pivot,double travel,double angle,
                         int index,int count,double firstX,double width,double plane,double pivotY,
                         boolean horizontal,double lift,double fold) {
        public Matrix at(double q){
            if(!Double.isFinite(q)||q<0||q>1)throw new IllegalArgumentException("Vacuum pose fraction");
            if(kind.equals("TRANSLATE"))return new Matrix(1,0,0,axis.x*travel*q,0,1,0,axis.y*travel*q,0,0,1,axis.z*travel*q);
            if(kind.equals("HINGE")){
                double r=Math.toRadians(angle*q),co=Math.cos(r),si=Math.sin(r),v=1-co;
                double a=co+axis.x*axis.x*v,b=axis.x*axis.y*v-axis.z*si,c=axis.x*axis.z*v+axis.y*si;
                double d=axis.y*axis.x*v+axis.z*si,e=co+axis.y*axis.y*v,f=axis.y*axis.z*v-axis.x*si;
                double g=axis.z*axis.x*v-axis.y*si,h=axis.z*axis.y*v+axis.x*si,i=co+axis.z*axis.z*v;
                return new Matrix(a,b,c,pivot.x-a*pivot.x-b*pivot.y-c*pivot.z,d,e,f,pivot.y-d*pivot.x-e*pivot.y-f*pivot.z,g,h,i,pivot.z-g*pivot.x-h*pivot.y-i*pivot.z);
            }
            double r=Math.toRadians(q*angle),co=Math.cos(r),si=Math.sin(r),sign=index%2==0?1:-1;
            double ox=firstX+index*width,oy=pivotY,oz=plane;
            double ax=firstX+index*width*co,ay=pivotY+(horizontal?(index%2)*width*si:lift*Math.sin(r));
            double az=plane+(horizontal?0:fold*(index%2)*width*si),s=(horizontal?1:fold)*sign*si;
            return horizontal?new Matrix(co,-s,0,ax-co*ox+s*oy,s,co,0,ay-s*ox-co*oy,0,0,1,0):
                new Matrix(co,0,-s,ax-co*ox+s*oz,0,1,0,ay-oy,s,0,co,az-s*ox-co*oz);
        }
    }
    public static boolean dynamic(JsonObject e){
        return e.has("d07_vacuum_motion") || e.has("d07_dynamic_selector") &&
            Set.of("vacuum_gate","vacuum_piston","vacuum_check").contains(e.get("d07_dynamic_selector").getAsString());
    }
    private static boolean signal(String s){
        return Set.of("feed_outer","feed_inner","flux_outer","flux_inner","tank_feed_upper","tank_feed_lower",
            "melt_extract","tank_extract","pump_stroke","pump_in_check","pump_out_check").contains(s)
            || s.matches("outlet_[a-z][a-z0-9_]{0,31}_(inner|outer|atmosphere|source_equalization)");
    }
    public static Motion read(JsonObject e){
        if(!dynamic(e) || !e.has("d07_dynamic") || !e.get("d07_dynamic").getAsBoolean()
            || !e.has("d07_vacuum_motion") || !e.has("d07_dynamic_selector"))throw new IllegalStateException("Incomplete vacuum motion");
        JsonObject m=e.getAsJsonObject("d07_vacuum_motion");String kind=m.get("kind").getAsString(),selector=e.get("d07_dynamic_selector").getAsString();
        if(!Set.of("TRANSLATE","HINGE","ACCORDION").contains(kind))throw new IllegalStateException("Unknown vacuum motion kind");
        String s;
        if(selector.equals("vacuum_piston")){if(!kind.equals("TRANSLATE"))throw new IllegalStateException("Piston motion");s="pump_stroke";}
        else if(selector.equals("vacuum_check")){
            String name=e.get("name").getAsString();s=name.endsWith("pump_in_check")?"pump_in_check":name.endsWith("pump_out_check")?"pump_out_check":"";
            if(!kind.equals("HINGE"))throw new IllegalStateException("Check motion");
        }else if(selector.equals("vacuum_gate"))s=m.get("gate").getAsString();
        else throw new IllegalStateException("Unknown vacuum selector");
        if(!signal(s))throw new IllegalStateException("Unknown vacuum signal");
        Vec3 axis=Vec3.ZERO,pivot=Vec3.ZERO;double travel=0,angle=0;int index=0,count=0;double first=0,width=0,plane=0,py=0,lift=0,fold=0;boolean horizontal=false;
        if(!kind.equals("ACCORDION")){
            axis=vector(m.getAsJsonArray("axis"));if(Math.abs(axis.lengthSqr()-1)>1e-10)throw new IllegalStateException("Vacuum unit axis");
            if(kind.equals("TRANSLATE"))travel=number(m,"travel",0,16);
            else {pivot=vector(m.getAsJsonArray("pivot"));angle=number(m,"angle_degrees",-90,90);}
        }else{
            index=integer(m,"index",0,15);count=integer(m,"count",1,16);if(index>=count)throw new IllegalStateException("Accordion leaf");
            first=number(m,"first_x",-16,80);width=number(m,"width",Double.MIN_VALUE,16);
            plane=number(m,"z_plane",-16,80);py=number(m,"pivot_y",-16,80);angle=number(m,"maximum_angle_degrees",0,90);
            lift=number(m,"lift_units",-16,16);fold=number(m,"fold_direction",-1,1);
            if(Math.abs(fold)!=1 || !m.get("horizontal").getAsJsonPrimitive().isBoolean())throw new IllegalStateException("Accordion orientation");
            horizontal=m.get("horizontal").getAsBoolean();
        }
        return new Motion(kind,s,axis,pivot,travel,angle,index,count,first,width,plane,py,horizontal,lift,fold);
    }
    private static double number(JsonObject e,String key,double min,double max){
        JsonElement v=e.get(key);if(v==null || !v.isJsonPrimitive() || !v.getAsJsonPrimitive().isNumber())throw new IllegalStateException("Numeric motion "+key);
        double n=v.getAsDouble();if(!Double.isFinite(n)||n<min||n>max)throw new IllegalStateException("Motion bounds "+key);return n;
    }
    private static int integer(JsonObject e,String key,int min,int max){
        double n=number(e,key,min,max);try{return e.get(key).getAsBigDecimal().intValueExact();}catch(ArithmeticException bad){throw new IllegalStateException("Motion integer "+key,bad);}
    }
    private static Vec3 vector(JsonArray a){
        if(a==null||a.size()!=3)throw new IllegalStateException("Motion vector");
        double[] v=new double[3];for(int i=0;i<3;i++){if(!a.get(i).isJsonPrimitive()||!a.get(i).getAsJsonPrimitive().isNumber())throw new IllegalStateException("Numeric motion vector");v[i]=a.get(i).getAsDouble();if(!Double.isFinite(v[i])||Math.abs(v[i])>256)throw new IllegalStateException("Motion vector bounds");}
        return new Vec3(v[0],v[1],v[2]);
    }
    /** Readonly metadata only. No world/BE/NBT is retained by worker publications. */
    public record Signals(Map<String,Boolean> gates,long extractionTick,long extractionSequence,String pumpSource,long stateTick,CastingVacuumV046.EntryEvent entry) {
        public static final Signals CLOSED=new Signals(Map.of(),Long.MIN_VALUE,0,"",Long.MIN_VALUE,CastingVacuumV046.EntryEvent.inactive(0));
        public Signals{gates=Map.copyOf(gates);}
        public boolean current(long tick){return stateTick!=Long.MIN_VALUE && tick>=stateTick && (tick==stateTick || stateTick<Long.MAX_VALUE && tick==stateTick+1);}
        public int entryPhase(long tick){return current(tick)?entry.phase(tick):0;}
        public boolean open(String name,long tick){
            boolean active=extractionTick!=Long.MIN_VALUE && extractionSequence>0 && (tick==extractionTick || extractionTick<Long.MAX_VALUE && tick==extractionTick+1);
            return switch(name){
                case "tank_feed_upper","tank_feed_lower" -> entryPhase(tick)>0?entryPhase(tick)==(name.equals("tank_feed_upper")?1:2):current(tick)&&gates.getOrDefault(name,false);
                case "feed_outer","feed_inner","flux_outer","flux_inner" -> gates.getOrDefault(name,false);
                case "pump_stroke","pump_in_check" -> active && (extractionSequence&1)!=0;
                case "pump_out_check" -> active && (extractionSequence&1)==0;
                case "melt_extract" -> active && pumpSource.equals("melt");
                case "tank_extract" -> active && pumpSource.equals("tank");
                default -> current(tick) && gates.getOrDefault(name,false);
            };
        }
        public Map<String,Boolean> at(long tick){
            Map<String,Boolean> all=new HashMap<>(gates);
            for(String s:List.of("pump_stroke","pump_in_check","pump_out_check","melt_extract","tank_extract"))all.put(s,open(s,tick));
            return Map.copyOf(all);
        }
    }
    public static Signals signals(CompoundTag v){
        if(!v.getBoolean("Bound") || !v.getBoolean("Sealed"))return Signals.CLOSED;
        Map<String,Boolean> gates=new HashMap<>();
        load(gates,"feed",v.getInt("MaterialPhase"));
        if(v.getCompound("MaterialLoading").getLong("StartedAt")==Long.MIN_VALUE)gates.put("feed_outer",false);load(gates,"flux",v.getInt("FluxPhase"));
        boolean entryPriming=v.getInt("EntryPhase")==CastingVacuumV046.LiquidPhase.PRIMING.ordinal();
        gates.put("tank_feed_upper",entryPriming);
        gates.put("tank_feed_lower",!v.contains("EntryEvent") && v.getInt("EntryPhase")==CastingVacuumV046.LiquidPhase.DESTINATION.ordinal());
        var lanes=v.getList("OutletLanes",10);
        for(int i=0;i<lanes.size();i++){
            var lane=lanes.getCompound(i);String id=lane.getString("Id");boolean destination=lane.getInt("Phase")==CastingVacuumV046.LiquidPhase.DESTINATION.ordinal()
                || lane.getInt("Phase")!=CastingVacuumV046.LiquidPhase.SOURCE.ordinal() && lane.getInt("Phase")!=CastingVacuumV046.LiquidPhase.PRIMING.ordinal() && lane.getInt("LastCommitAmount")>0 && lane.getLong("LastCommitTick")==v.getLong("Tick");
            boolean source=lane.getInt("Phase")==CastingVacuumV046.LiquidPhase.SOURCE.ordinal() || lane.getInt("Phase")==CastingVacuumV046.LiquidPhase.PRIMING.ordinal();
            gates.put("outlet_"+id+"_inner",source);gates.put("outlet_"+id+"_source_equalization",source);
            gates.put("outlet_"+id+"_outer",destination);gates.put("outlet_"+id+"_atmosphere",destination);
        }
        return new Signals(gates,v.getLong("ExtractionTick"),v.getLong("ExtractionSequence"),v.getString("PumpSource"),v.contains("Tick",4)?v.getLong("Tick"):Long.MIN_VALUE,
            !entryPriming && v.contains("EntryEvent",10)?CastingVacuumV046.EntryEvent.read(v.getCompound("EntryEvent")):CastingVacuumV046.EntryEvent.inactive(0));
    }
    private static void load(Map<String,Boolean> gates,String prefix,int phase){
        gates.put(prefix+"_outer",phase==CastingVacuumV046.LoadPhase.OUTER.ordinal());
        gates.put(prefix+"_inner",phase==CastingVacuumV046.LoadPhase.INNER.ordinal());
    }
    /** The rendered unit follows the actual isolated lock stages; no second inventory is created. */
    public static Vec3 loadingPosition(CompoundTag vacuum,boolean flux,Vec3 waiting,Vec3 paid,long tick,float partial){
        String prefix=flux?"Flux":"Material";int phase=vacuum.getInt(prefix+"Phase");
        if(!vacuum.contains(prefix+"Loading",10))return waiting;
        CompoundTag trace=vacuum.getCompound(prefix+"Loading");
        if(!CastingVacuumV046.validLoading(trace,phase) || trace.getLong("PhaseStart")==Long.MIN_VALUE)return waiting;
        long start=trace.getLong("PhaseStart");
        double age=tick<start?0:(double)(tick-start)+Math.max(0,Math.min(1,partial));
        if(phase==CastingVacuumV046.LoadPhase.OUTER.ordinal()){
            double q=Math.max(0,Math.min(1,age/(CastingVacuumV046.LOAD_OUTER_TICKS-2)));
            return waiting.add((flux?new Vec3(0,4.8,0):new Vec3(0,0,4.8)).scale(1-q));
        }
        if(phase==CastingVacuumV046.LoadPhase.INNER.ordinal())return waiting.lerp(paid,Math.max(0,Math.min(1,age/CastingVacuumV046.LOAD_INNER_TICKS)));
        return waiting;
    }
    private CastingVacuumPoseV046(){}
}
