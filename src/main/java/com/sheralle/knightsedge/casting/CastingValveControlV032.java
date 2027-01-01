package com.sheralle.knightsedge.casting;

import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;

/** Server-owned detents and bounded tick poses; no client-supplied direction, rate or balance. */
public final class CastingValveControlV032 {
    public static final int POSE_COUNT=33, TURN_TICKS=com.sheralle.knightsedge.util.ActionSoundGate.Action.VALVE.ticks(), SHAKE_TICKS=16;
    private static final int[] RATES={0,5,10,20},SHAKE={0,1,2,2,2,1,0,-1,-2,-2,-2,-1,0,1,1,0};
    public enum Result { CHANGED, LIMIT, NEUTRAL, DUPLICATE }
    public record Motion(int index,long sequence,long turnStart,int from,long shakeStart) {
        public Motion {
            if(index<0 || index>3 || sequence<0 || from<-1 || from>31
                || turnStart!=Long.MIN_VALUE && (turnStart<0 || turnStart>Long.MAX_VALUE-TURN_TICKS)
                || shakeStart!=Long.MIN_VALUE && (shakeStart<0 || shakeStart>Long.MAX_VALUE-SHAKE_TICKS)
                || sequence==0 && (turnStart!=Long.MIN_VALUE || shakeStart!=Long.MIN_VALUE || from!=index*10))
                throw new IllegalArgumentException("Invalid valve motion");
        }
        public int rate(){return RATES[index];}
        public int step(long tick){
            int base=index*10;
            if(turnStart!=Long.MIN_VALUE && tick>=turnStart && tick-turnStart<TURN_TICKS)
                base=(int)Math.round(from+(index*10-from)*(tick-turnStart)/(double)TURN_TICKS);
            else if(turnStart!=Long.MIN_VALUE && tick<turnStart)base=from;
            if(shakeStart!=Long.MIN_VALUE && tick>=shakeStart && tick-shakeStart<SHAKE_TICKS)base+=SHAKE[(int)(tick-shakeStart)];
            return Math.max(-1,Math.min(31,base));
        }
        public double angle(long tick){return step(tick)*3.0;}
        public CompoundTag save(){
            CompoundTag tag=new CompoundTag();tag.putInt("Version",1);tag.putInt("Index",index);
            tag.putLong("Sequence",sequence);tag.putLong("TurnStart",turnStart);tag.putInt("From",from);tag.putLong("ShakeStart",shakeStart);return tag;
        }
    }
    private Motion motion=legacy(true);
    public Motion motion(){return motion;}
    public int rate(){return motion.rate();}
    public int index(){return motion.index();}
    public Result adjust(int direction,long tick){
        if(direction<-1 || direction>1 || tick<0 || tick>Long.MAX_VALUE-TURN_TICKS)throw new IllegalArgumentException("Invalid valve operation");
        if(motion.turnStart()==tick || motion.shakeStart()==tick)return Result.DUPLICATE;
        int next=Math.max(0,Math.min(3,motion.index()+direction));
        if(direction!=0 && next==motion.index())return Result.LIMIT;
        if(motion.sequence()==Long.MAX_VALUE)return Result.DUPLICATE;
        if(direction==0)motion=new Motion(motion.index(),motion.sequence()+1,motion.turnStart(),motion.from(),tick);
        else motion=new Motion(next,motion.sequence()+1,tick,motion.step(tick),Long.MIN_VALUE);
        return direction==0?Result.NEUTRAL:Result.CHANGED;
    }
    public static Motion legacy(boolean open){int index=open?3:0;return new Motion(index,0,Long.MIN_VALUE,index*10,Long.MIN_VALUE);}
    public static CastingValveControlV032 load(CompoundTag tag,boolean oldOpen){
        CastingValveControlV032 result=new CastingValveControlV032();
        result.motion=tag==null?legacy(oldOpen):read(tag);
        if((result.rate()>0)!=oldOpen)throw new IllegalArgumentException("Valve alias mismatch");
        return result;
    }
    public static Motion read(CompoundTag tag){
        if(!tag.contains("Version",3) || tag.getInt("Version")!=1 || !tag.contains("Index",3) || !tag.contains("Sequence",4)
            || !tag.contains("TurnStart",4) || !tag.contains("From",3) || !tag.contains("ShakeStart",4))
            throw new IllegalArgumentException("Incomplete valve motion");
        return new Motion(tag.getInt("Index"),tag.getLong("Sequence"),tag.getLong("TurnStart"),tag.getInt("From"),tag.getLong("ShakeStart"));
    }
    public static int direction(float yaw,Direction front){
        if(!Float.isFinite(yaw) || front.getAxis()==Direction.Axis.Y)throw new IllegalArgumentException("Invalid horizontal view");
        double radians=Math.toRadians(yaw),dot=-Math.sin(radians)*front.getStepX()+Math.cos(radians)*front.getStepZ();
        return Math.abs(dot)<=1e-12?0:dot>0?1:-1;
    }
    public record Window(Motion motion,long since,long until) {}
    /** Immutable publications only; lifetime is one revocable assembly/epoch binding. */
    public record History(Motion current,long since,java.util.List<Window> previous) {
        public History{previous=java.util.List.copyOf(previous);}
        public History advance(Motion next,long tick){
            if(current.equals(next))return this;
            java.util.List<Window> windows=new java.util.ArrayList<>();
            if(tick>since)windows.add(new Window(current,since,tick-1));
            for(var old:previous)if(old.until()>=tick-4 && windows.size()<4)windows.add(old);
            return new History(next,tick,windows);
        }
        public java.util.Set<Integer> steps(long tick){
            java.util.Set<Integer> result=new java.util.LinkedHashSet<>();
            for(long t=tick;t>=Math.max(0,tick-4);t--){
                if(t>=since)result.add(current.step(t));
                for(var old:previous)if(t>=old.since() && t<=old.until())result.add(old.motion().step(t));
            }
            return java.util.Set.copyOf(result);
        }
    }
    private CastingValveControlV032(){}
}
