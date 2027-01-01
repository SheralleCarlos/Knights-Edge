package com.sheralle.knightsedge.casting;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;

/** Manual outlet gate, outside the main cavity (x>=2), in the gap between the
 * outlet sensing ducts (x<=1.7 or x>=1.85 at the swept height).
 * The entire .125-unit plate retracts into the existing upper lip; no gas ledger is displaced. */
public final class CastingOutletGateV051 {
    private CastingOutletGateV051() {}
    public static double opening(int step){
        int s=Math.max(0,Math.min(30,step));
        return s<=20?s*.025:.5+(s-20)*.05;
    }
    public static double floor(int height,boolean tank){return tank?32:height*16-12;}
    public static AABB canonical(int height,boolean tank,int step){
        double y=floor(height,tank)+2*opening(step);
        return new AABB(1.7125,y,23,1.8375,y+2,25);
    }
    public static AABB ownerBox(int height,boolean tank,Direction front,boolean mirror,int step){
        var b=canonical(height,tank,step);
        var a=CastingWallDataV009.point(new Vec3((b.minX-16)/16,b.minY/16,(b.minZ-32)/16),front,mirror);
        var z=CastingWallDataV009.point(new Vec3((b.maxX-16)/16,b.maxY/16,(b.maxZ-32)/16),front,mirror);
        return new AABB(a,z);
    }
    private record Key(int height,boolean tank,Direction front,boolean mirror,BlockPos offset,int step,VoxelShape base){}
    // Bounded, immutable, resource-independent geometry. No world, owner, motion or inventory references.
    private static final Map<Key,VoxelShape> SHAPES=new LinkedHashMap<>(128,.75F,true){
        protected boolean removeEldestEntry(Map.Entry<Key,VoxelShape> e){return size()>1320;}
    };
    public static VoxelShape append(VoxelShape base,CastingWorldContextV009.Binding binding,BlockPos pos,int step){
        var p=binding.layout;var offset=pos.subtract(binding.owner);
        var box=ownerBox(p.height(),binding.tank,p.front(),p.mirrored(),step).move(-offset.getX(),-offset.getY(),-offset.getZ());
        if(!box.intersects(new AABB(0,0,0,1,1,1)))return base;
        var key=new Key(p.height(),binding.tank,p.front(),p.mirrored(),offset,Math.max(0,Math.min(30,step)),base);
        synchronized(SHAPES){return SHAPES.computeIfAbsent(key,k->CastingHollow.overlay(base,Shapes.create(box)));}
    }
}
