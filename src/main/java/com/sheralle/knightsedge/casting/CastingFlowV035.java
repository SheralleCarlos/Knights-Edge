package com.sheralle.knightsedge.casting;

import java.util.HashSet;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;

/** Bounded readonly FlowV3. Wasted volume has no receiver and no paid client ledger. */
public final class CastingFlowV035 {
    public enum Disposition { NONE, DELIVERED, SPILLED }
    private static boolean integer(CompoundTag t,String k,int max){return t.contains(k,3) && t.getInt(k)>=0 && t.getInt(k)<=max;}
    private static boolean near(BlockPos a,BlockPos b){
        return Math.abs((long)a.getX()-b.getX())<=20 && Math.abs((long)a.getY()-b.getY())<=20 && Math.abs((long)a.getZ()-b.getZ())<=20;
    }
    public static boolean valid(CompoundTag t,BlockPos owner){
        if(!t.contains("Version",3) || t.getInt("Version")!=3 || !t.contains("Disposition",1)
            || t.getByte("Disposition")<0 || t.getByte("Disposition")>2
            || !integer(t,"Status",CastingPath.FlowStatus.values().length-1) || !t.contains("FromTank",1) || t.getByte("FromTank")<0 || t.getByte("FromTank")>1
            || !integer(t,"Delivered",20) || !integer(t,"Wasted",20) || !integer(t,"Committed",20)
            || t.getInt("Delivered")+t.getInt("Wasted")!=t.getInt("Committed")
            || !integer(t,"StreamAllocation",20) || t.getInt("StreamAllocation")!=t.getInt("Committed")
            || !integer(t,"PipeStoredAmount",0) || !integer(t,"TargetAmount",200) || !integer(t,"ReceiverRetainedAmount",200)
            || !integer(t,"SettingAtCommit",20) || !t.contains("CommitTick",4) || !t.contains("Content",8)
            || t.getString("Content").length()>256 || !t.contains("Route",12) || !t.contains("Directions",11)
            || !t.contains("InsideGasAllocation",6) || !Double.isFinite(t.getDouble("InsideGasAllocation"))
            || t.getDouble("InsideGasAllocation")<0 || t.getDouble("InsideGasAllocation")>t.getInt("Committed"))return false;
        int total=t.getInt("Committed"),rate=t.getInt("SettingAtCommit"),mode=t.getByte("Disposition"),status=t.getInt("Status");
        if(rate!=0 && rate!=5 && rate!=10 && rate!=20 || total>rate || (total==0)!=(rate==0)
            || total>0 && (t.getLong("CommitTick")<0 || CastingVisualState.material(t.getString("Content"))==0))return false;
        if(mode==0 && total!=0 || mode==1 && (t.getInt("Delivered")<=0 || t.getInt("Wasted")!=0 || status!=CastingPath.FlowStatus.VALID.ordinal())
            || mode==2 && (t.getInt("Wasted")<=0 || t.getInt("Delivered")!=0 || status!=CastingPath.FlowStatus.OPEN_SPILL.ordinal()))return false;
        long[] route=t.getLongArray("Route");int[] dirs=t.getIntArray("Directions");
        if(route.length>16 || dirs.length!=route.length*2)return false;
        HashSet<BlockPos> seen=new HashSet<>();BlockPos first=null,last=null;
        for(int i=0;i<route.length;i++){
            BlockPos p=BlockPos.of(route[i]);int in=dirs[i*2],out=dirs[i*2+1];
            if(!near(owner,p) || !seen.add(p) || in<0 || in>5 || out<0 || out>5 || in==out
                || in==Direction.DOWN.get3DDataValue() || out==Direction.UP.get3DDataValue())return false;
            if(i==0)first=p;
            else if(!p.equals(last.relative(Direction.from3DDataValue(dirs[(i-1)*2+1])))
                || in!=Direction.from3DDataValue(dirs[(i-1)*2+1]).getOpposite().get3DDataValue())return false;
            last=p;
        }
        if(t.contains("Outlet") && (!t.contains("Outlet",4) || !near(owner,BlockPos.of(t.getLong("Outlet")))))return false;
        if(first!=null && (!t.contains("Outlet",4) || !first.relative(Direction.from3DDataValue(dirs[0])).equals(BlockPos.of(t.getLong("Outlet")))))return false;
        boolean spill=status==CastingPath.FlowStatus.OPEN_SPILL.ordinal();
        if(spill){
            if(t.contains("Target") || t.contains("TargetEpoch") || t.getInt("TargetAmount")!=0 || t.getInt("ReceiverRetainedAmount")!=0
                || !t.contains("Terminal",4) || !t.contains("Outlet",4) || !integer(t,"TerminalDirection",5)
                || t.getInt("TerminalDirection")==Direction.UP.get3DDataValue())return false;
            BlockPos terminal=BlockPos.of(t.getLong("Terminal"));
            Direction out=Direction.from3DDataValue(t.getInt("TerminalDirection"));
            if(!near(owner,terminal) || seen.contains(terminal) || !terminal.equals((last==null?BlockPos.of(t.getLong("Outlet")):last).relative(out))
                || last!=null && out.get3DDataValue()!=dirs[dirs.length-1])return false;
        }else{
            if(t.contains("Terminal") || t.contains("TerminalDirection") || t.getInt("Wasted")!=0
                || t.getInt("ReceiverRetainedAmount")!=t.getInt("TargetAmount")-t.getInt("Delivered"))return false;
            if(t.contains("Target") && (!t.contains("Target",4) || !t.hasUUID("TargetEpoch") || last==null
                || dirs[dirs.length-1]!=Direction.DOWN.get3DDataValue() || !BlockPos.of(t.getLong("Target")).equals(last.below())))return false;
            if(mode==1 && !t.contains("Target",4))return false;
        }
        return true;
    }
    private CastingFlowV035(){}
}
