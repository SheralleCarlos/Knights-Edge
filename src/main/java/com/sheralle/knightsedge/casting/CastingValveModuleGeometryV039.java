package com.sheralle.knightsedge.casting;

import com.google.gson.*;
import java.util.*;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

/** One frozen rotor, 33 bounded poses, eight shared D4 views. No world access. */
public final class CastingValveModuleGeometryV039 {
    public static final String SELECTOR="optional_valve_rotor";
    private record Key(Direction front,boolean mirror){}
    private record Data(Map<Key,List<VoxelShape>> shapes,Map<Key,VoxelShape> collisions,Vec3 pivot,Vec3 axis){}
    private static final class Holder{static final Data DATA=load();}
    public static void prepare(){Holder.DATA.shapes().size();}
    public static Vec3 pivot(){return Holder.DATA.pivot();}
    public static Vec3 axis(){return Holder.DATA.axis();}
    public static VoxelShape shape(Direction front,boolean mirror,int step){
        if(step< -1 || step>31)throw new IllegalArgumentException("Optional valve pose");
        return Holder.DATA.shapes().get(new Key(front,mirror)).get(step+1);
    }
    public static VoxelShape collision(Direction front,boolean mirror){
        return Holder.DATA.collisions().get(new Key(front,mirror));
    }
    private static Data load(){
        var root=CastingArtDataV009.fixed("multiblock-geometry.json",CastingArtDataV009.GEOMETRY_SHA,Set.of("optional_valve_module"));
        var module=root.getAsJsonObject("optional_valve_module");var elements=module.getAsJsonArray("elements");
        if(elements.size()!=1)throw new IllegalStateException("Frozen optional rotor count");
        JsonObject rotor=elements.get(0).getAsJsonObject();
        if(!rotor.get("d07_dynamic_selector").getAsString().equals(SELECTOR)
            || !rotor.get("uuid").getAsString().equals("7545618b-14cc-2ace-d609-5f0233f9711e"))
            throw new IllegalStateException("Optional rotor identity");
        Vec3 pivot=CastingValvePoseV018.pivot(rotor).scale(1.0/16),axis=CastingValvePoseV018.axis(rotor);
        if(!pivot.equals(new Vec3(15.0/16,.5,.5)) || !axis.equals(new Vec3(1,0,0)))throw new IllegalStateException("Optional drive contract");
        var canonical=CastingWorldShapesV009.optionalWheel(rotor);Map<Key,List<VoxelShape>> result=new HashMap<>();
        // Stable swept occupancy prevents a later real pose rotating into an admitted entity.
        // This is the union of cached native solids, not an enclosing box or a pick surface.
        Set<AABB> sweptBoxes=new LinkedHashSet<>();AABB cell=new AABB(0,0,0,1,1,1);
        for(var shape:canonical)for(AABB box:shape.toAabbs())if(box.intersects(cell))sweptBoxes.add(box.intersect(cell));
        if(sweptBoxes.isEmpty() || sweptBoxes.size()>33*65536)throw new IllegalStateException("Optional swept collision budget");
        // Swept occupancy is ONLY used for getCollisionShape (never outline edges); skip eager EdgeCache build!
        VoxelShape swept=CastingHollow.indexedUnionLazy(List.copyOf(sweptBoxes),null);
        Map<Key,VoxelShape> collisions=new HashMap<>();
        for(Direction front:Direction.Plane.HORIZONTAL)for(boolean mirror:new boolean[]{false,true}){
            List<VoxelShape> poses=new ArrayList<>();for(var shape:canonical)poses.add(CastingHollow.orient(shape,front,mirror));
            result.put(new Key(front,mirror),List.copyOf(poses));
            collisions.put(new Key(front,mirror),CastingHollow.optionalAxisCollision(CastingHollow.orient(swept,front,mirror)));
        }
        return new Data(Map.copyOf(result),Map.copyOf(collisions),pivot,axis);
    }
    private CastingValveModuleGeometryV039(){}
}
