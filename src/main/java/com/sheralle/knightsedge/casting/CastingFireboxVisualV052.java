package com.sheralle.knightsedge.casting;

import net.minecraft.nbt.*;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.*;

/** Read-only representation of paid fuel. Never fed back into process inventory or gas geometry. */
public final class CastingFireboxVisualV052 {
    // Frozen floor r002_floor is y=2, inside the four two-unit casing walls.
    public static final AABB FLOOR=new AABB(2.02,2.02,2.02,45.98,2.02+CastingArtDataV009.data().lavaVolumeUnits()/(43.96*43.96),45.98);
    // Solid fuel lies inside r002_fuel_pit_floor, not on the entire lava/casing floor.
    private static final double PIT_X=8, PIT_Z=24, WIDTH=32, DEPTH=20;
    private static int columns(int total){return total<=24?6:total<=32?8:(int)Math.ceil(Math.sqrt(total*WIDTH/DEPTH));}
    private static int rows(int total,int columns){return total<=32?4:(total+columns-1)/columns;}
    private static int centerOut(int i,int slots){return (i%2==0)?(slots-1)/2-i/2:(slots-1)/2+1+i/2;}
    public static Vec3 center(int index,int total){
        if(index<0 || index>=total || total<1 || total>2049)throw new IllegalArgumentException("Fuel display index");
        int cols=columns(total), rows=rows(total,cols);
        return new Vec3(PIT_X+(centerOut(index%cols,cols)+.5)*WIDTH/cols,0,
            PIT_Z+(centerOut(index/cols,rows)+.5)*DEPTH/rows);
    }
    public static double scale(int total){
        int cols=columns(total);
        return Math.min(1, Math.min(WIDTH/cols,DEPTH/rows(total,cols))/5);
    }
    public static ListTag display(CastingProcessV009 p){
        ListTag list=new ListTag();
        if(p.heat.remaining>0&&!p.heat.lava)add(list,p.heat.burningInput,1,true,p.heat.duration>0?p.heat.remainingUnits()/p.heat.duration:0);
        for(var stack:p.fuelQueue())add(list,stack,stack.getCount(),false,1);
        return list;
    }
    private static void add(ListTag list,ItemStack stack,int count,boolean active,double fraction){
        if(stack.isEmpty())return;
        CompoundTag entry=new CompoundTag(),identity=CastingVisualState.displayStack(stack.copyWithCount(1));
        if(identity.sizeInBytes()>768){identity.remove("tag");identity.putBoolean("DisplayTruncated",true);}
        entry.put("Stack",identity);entry.putInt("Units",count);entry.putBoolean("Active",active);entry.putDouble("Fraction",fraction);list.add(entry);
    }
    public static boolean valid(CompoundTag visual){
        if(!visual.contains("FuelDisplay",9))return false;
        ListTag list=visual.getList("FuelDisplay",10);if(list.size()>33||visual.getList("FuelDisplay",10).size()!=((ListTag)visual.get("FuelDisplay")).size()||list.sizeInBytes()>36000)return false;
        int count=0,active=0;
        for(int i=0;i<list.size();i++){
            CompoundTag e=list.getCompound(i);if(!e.contains("Stack",10)||e.getCompound("Stack").sizeInBytes()>1024||!e.contains("Units",3)
                ||e.getInt("Units")<1||e.getInt("Units")>64||!e.contains("Active",1)||!e.contains("Fraction",6))return false;
            ItemStack s=ItemStack.of(e.getCompound("Stack"));double f=e.getDouble("Fraction");
            if(s.isEmpty()||s.getCount()!=1||s.is(Items.LAVA_BUCKET)||!Double.isFinite(f)||f<=0||f>1)return false;
            count+=e.getInt("Units");if(e.getBoolean("Active")){active++;if(i!=0||e.getInt("Units")!=1)return false;}else if(f!=1)return false;
        }
        return count==visual.getInt("SolidFuelCount")&&count<=2049&&active==(visual.getInt("Remaining")>0&&!visual.getBoolean("Lava")?1:0);
    }
    private CastingFireboxVisualV052(){}
}
