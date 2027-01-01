package com.sheralle.knightsedge.casting;

import com.google.gson.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Frozen native brick-wall projection only. Slanted functional solids are not AABB substitutes. */
public final class CastingWallDataV009 {
    public record Face(Direction direction, List<Double> uv) {
        public Face { uv=List.copyOf(uv); }
    }
    public record Wall(AABB bounds,List<Face> faces) {
        public Wall { faces=List.copyOf(faces); }
    }
    public record Key(int height,boolean tank,Direction front,boolean mirrored,BlockPos offset) {}
    public record Cell(Key key,List<Wall> canonicalWalls,VoxelShape occlusion) {
        public Cell { canonicalWalls=List.copyOf(canonicalWalls); }
    }
    private static final class Holder { static final Map<Key,Cell> CELLS=read(); }
    public static Collection<Cell> cells() { return Holder.CELLS.values(); }
    public static Cell cell(int height,boolean tank,Direction front,boolean mirror,BlockPos offset) {
        return Holder.CELLS.get(new Key(height,tank,front,mirror,offset));
    }
    /** Cell-local affine D4 transform; the owner-relative cell has already been transformed once. */
    public static Vec3 point(Vec3 local,Direction front,boolean mirrored) {
        double x=mirrored?1-local.x:local.x,z=local.z;
        return switch(front) {
            case SOUTH -> new Vec3(x,local.y,z);
            case WEST -> new Vec3(1-z,local.y,x);
            case NORTH -> new Vec3(1-x,local.y,1-z);
            case EAST -> new Vec3(z,local.y,1-x);
            default -> throw new IllegalArgumentException("Horizontal wall front");
        };
    }
    private static Map<Key,Cell> read() {
        JsonObject root=CastingArtDataV009.fixed("multiblock-geometry.json",CastingArtDataV009.GEOMETRY_SHA,Set.of("schema","layouts"));
        if(!root.get("schema").getAsString().equals("casting_multiblock_geometry_r002"))
            throw new IllegalStateException("Wall geometry schema");
        Map<Key,Cell> result=new HashMap<>();
        Map<List<AABB>,VoxelShape> canonicalShapes=new HashMap<>();
        for(int height=2;height<=4;height++) {
            JsonObject base=root.getAsJsonObject("layouts").getAsJsonObject("H"+height);
            for(boolean tank:new boolean[]{false,true}) {
                if(tank && height==2)continue;
                JsonObject layout=tank?base.getAsJsonObject("with_tank"):base;
                if(layout==null)throw new IllegalStateException("Missing tank wall layout");
                JsonArray cells=layout.getAsJsonArray("formed_cells");
                if(cells==null || cells.size()!=height*9)throw new IllegalStateException("Wall cell count");
                for(JsonElement raw:cells) {
                    JsonObject source=raw.getAsJsonObject();
                    String role=source.get("role").getAsString();
                    if(role.equals("casing") && !source.get("required_placed_filler").getAsString().equals("minecraft:deepslate_bricks"))
                        throw new IllegalStateException("Wall filler identity");
                    BlockPos canonical=offset(source.getAsJsonArray("owner_relative_cell"));
                    JsonObject baked=source.getAsJsonObject("vanilla_baked_casing");
                    if(!baked.getAsJsonObject("textures").get("wall").getAsString().equals("minecraft:block/deepslate_bricks"))
                        throw new IllegalStateException("Wall atlas identity");
                    List<Wall> walls=new ArrayList<>();
                    JsonArray elements=baked.getAsJsonArray("elements");
                    if(elements.size()>64)throw new IllegalStateException("Wall primitive budget");
                    for(JsonElement element:elements) {
                        JsonObject e=element.getAsJsonObject();Vec3 from=vector(e.getAsJsonArray("from")),to=vector(e.getAsJsonArray("to"));
                        if(from.x<0 || from.y<0 || from.z<0 || to.x>16 || to.y>16 || to.z>16
                            || from.x>=to.x || from.y>=to.y || from.z>=to.z)throw new IllegalStateException("Wall local bounds");
                        List<Face> faces=new ArrayList<>();
                        for(var entry:e.getAsJsonObject("faces").entrySet()) {
                            Direction direction=Direction.byName(entry.getKey());
                            JsonObject f=entry.getValue().getAsJsonObject();JsonArray uv=f.getAsJsonArray("uv");
                            if(direction==null || uv.size()!=4 || !f.get("texture").getAsString().equals("#wall"))
                                throw new IllegalStateException("Wall face binding");
                            List<Double> values=new ArrayList<>();
                            for(JsonElement value:uv) {
                                double n=value.getAsDouble();if(!Double.isFinite(n) || n<0 || n>16)throw new IllegalStateException("Wall UV");
                                values.add(n);
                            }
                            faces.add(new Face(direction,values));
                        }
                        walls.add(new Wall(new AABB(from.scale(1.0/16),to.scale(1.0/16)),faces));
                    }
                    List<Wall> canonicalWalls=List.copyOf(walls);
                    boolean fullBlock=canonicalWalls.size()==1 && canonicalWalls.get(0).bounds().equals(new AABB(0,0,0,1,1,1));
                    for(Direction front:Direction.Plane.HORIZONTAL)for(boolean mirror:new boolean[]{false,true}) {
                        BlockPos transformed=CastingStructureV009.transform(canonical,front,mirror);
                        Key key=new Key(height,tank,front,mirror,transformed);
                        VoxelShape oriented;
                        if(fullBlock) {
                            oriented=Shapes.block();
                        } else {
                            // Cache by (canonicalWalls, front, mirror) since vanilla VoxelShape is not an ExactShape for CastingHollow.orient.
                            List<AABB> orientedBoxes=new ArrayList<>(canonicalWalls.size());
                            for(Wall wall:canonicalWalls) {
                                AABB b=wall.bounds();
                                orientedBoxes.add(new AABB(point(new Vec3(b.minX,b.minY,b.minZ),front,mirror),point(new Vec3(b.maxX,b.maxY,b.maxZ),front,mirror)));
                            }
                            List<AABB> boxKey=List.copyOf(orientedBoxes);
                            oriented=canonicalShapes.get(boxKey);
                            if(oriented==null) {
                                VoxelShape s=Shapes.empty();
                                for(AABB b:boxKey)s=Shapes.or(s,Shapes.create(b));
                                oriented=s.optimize();
                                canonicalShapes.put(boxKey,oriented);
                            }
                        }
                        if(result.put(key,new Cell(key,canonicalWalls,oriented))!=null)throw new IllegalStateException("Duplicate wall cell");
                    }
                }
            }
        }
        return Map.copyOf(result);
    }
    private static BlockPos offset(JsonArray a) {
        Vec3 v=vector(a);int x=(int)v.x,y=(int)v.y,z=(int)v.z;
        if(x!=v.x || y!=v.y || z!=v.z || x< -1 || x>1 || y<0 || y>3 || z< -2 || z>0)
            throw new IllegalStateException("Wall address bounds");
        return new BlockPos(x,y,z);
    }
    private static Vec3 vector(JsonArray a) {
        if(a==null || a.size()!=3)throw new IllegalStateException("Wall vector");
        double[] v=new double[3];
        for(int k=0;k<3;k++){v[k]=a.get(k).getAsDouble();if(!Double.isFinite(v[k]))throw new IllegalStateException("Nonfinite wall vector");}
        return new Vec3(v[0],v[1],v[2]);
    }
    private CastingWallDataV009() {}
}
