package com.sheralle.knightsedge.client.casting;

import com.google.gson.*;
import com.sheralle.knightsedge.casting.*;
import java.util.*;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.model.*;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.data.*;
import net.minecraftforge.client.model.geometry.*;
import org.joml.Vector3f;

/** Resource-reload baked wall bank. Chunk workers receive immutable, revocable address tokens. */
public final class CastingWallModelsV009 implements IUnbakedGeometry<CastingWallModelsV009> {
    public static final ResourceLocation BANK=new ResourceLocation("knights_edge","block/casting/world_wall");
    private static final ModelProperty<Projection> PROJECTION=new ModelProperty<>();
    private record Projection(CastingWorldContextV009.Binding binding,CastingWallDataV009.Cell cell) {}
    private static final Projection UNFORMED=new Projection(null,null);
    record MeshPoint(Vec3 p,double u,double v) {}
    record MeshFace(String source,List<MeshPoint> points,Vec3 normal) {
        MeshFace{points=List.copyOf(points);}
    }
    record MeshCell(int height,boolean tank,BlockPos canonical) {}
    private record GeometryKey(List<Vec3> points) {
        GeometryKey{points=points.stream().sorted(Comparator.comparingDouble((Vec3 p)->p.x).thenComparingDouble(p->p.y).thenComparingDouble(p->p.z)).toList();}
    }
    static final class MeshData {
        static final Map<MeshCell,List<MeshFace>> CELLS=readMeshes();
    }
    private static List<MeshFace> liningCovers(MeshCell cell) {
        var layout=CastingFrozenModelsV009.Data.ROOT.getAsJsonObject("layouts").getAsJsonObject("H"+cell.height());
        var elements=layout.getAsJsonArray(cell.tank()?"tank_elements":"assembled_elements");
        Vec3 origin=new Vec3((cell.canonical().getX()+1)*16,cell.canonical().getY()*16,(cell.canonical().getZ()+2)*16);
        List<MeshFace> covers=new ArrayList<>();
        for(JsonElement raw:elements){
            var e=raw.getAsJsonObject();String name=e.get("name").getAsString();
            Direction face=name.equals("r002_fuel_pit_floor")?Direction.UP:
                name.equals("r002_fuel_mouth_left") || name.equals("r002_fuel_mouth_right")?Direction.SOUTH:null;
            if(face==null)continue;
            var surface=e.getAsJsonObject("faces").getAsJsonObject(face.getName());
            // t0 belongs to this brick bank; the BER explicitly omits it and cannot cover this face.
            if(surface==null || !surface.has("texture") || surface.get("texture").isJsonNull() || surface.get("texture").getAsInt()==0)continue;
            var points=rectangle(vector(e.getAsJsonArray("from")),vector(e.getAsJsonArray("to")),face);
            covers.add(move(new MeshFace(name,points,normal(points)),origin.scale(-1)));
        }
        return List.copyOf(covers);
    }
    private static Map<MeshCell,List<MeshFace>> readMeshes() {
        Map<MeshCell,List<MeshFace>> result=new HashMap<>(),cubeCovers=new HashMap<>();
        var brickTexture=CastingFrozenModelsV009.Data.ROOT.getAsJsonArray("textures").get(0).getAsJsonObject();
        if(brickTexture.get("uv_width").getAsDouble()!=16)
            throw new JsonParseException("Frozen brick UV scale");
        for(int h=2;h<=4;h++)for(boolean tank:new boolean[]{false,true}){
            if(tank && h==2)continue;
            var layout=CastingFrozenModelsV009.Data.ROOT.getAsJsonObject("layouts").getAsJsonObject("H"+h);
            var elements=layout.getAsJsonArray(tank?"tank_elements":"assembled_elements");
            Set<GeometryKey> existing=new HashSet<>();Map<GeometryKey,List<MeshFace>> candidates=new LinkedHashMap<>();
            for(JsonElement raw:elements){
                JsonObject e=raw.getAsJsonObject();
                if(e.has("visibility") && !e.get("visibility").getAsBoolean())continue;
                boolean mesh=e.get("type").getAsString().equals("mesh");
                for(var entry:e.getAsJsonObject("faces").entrySet()){
                    JsonObject f=entry.getValue().getAsJsonObject();
                    if(!f.has("texture") || f.get("texture").isJsonNull())continue;
                    int texture=f.get("texture").getAsInt();
                    List<MeshPoint> polygon;
                    if(mesh){
                        polygon=new ArrayList<>();
                        for(JsonElement id:f.getAsJsonArray("vertices")){
                            String key=id.getAsString();var uv=f.getAsJsonObject("uv").getAsJsonArray(key);
                            polygon.add(new MeshPoint(vector(e.getAsJsonObject("vertices").getAsJsonArray(key)),uv.get(0).getAsDouble(),uv.get(1).getAsDouble()));
                        }
                    }else polygon=rectangle(vector(e.getAsJsonArray("from")),vector(e.getAsJsonArray("to")),Direction.byName(entry.getKey()));
                    GeometryKey geometry=geometry(polygon);
                    if(!mesh || texture!=0){
                        if(!e.has("d07_dynamic") || !e.get("d07_dynamic").getAsBoolean())existing.add(geometry);
                        continue;
                    }
                    if(e.has("d07_dynamic") && e.get("d07_dynamic").getAsBoolean())throw new JsonParseException("Moving t0 wall needs its actual motion owner");
                    if(e.has("rotation"))for(JsonElement angle:e.getAsJsonArray("rotation"))if(angle.getAsDouble()!=0)throw new JsonParseException("Rotated t0 wall");
                    Vec3 normal=normal(polygon);
                    if(normal.lengthSqr()<.5 || polygon.size()>64)throw new JsonParseException("Frozen t0 surface");
                    for(MeshPoint p:polygon)if(p.p().x<0 || p.p().x>48 || p.p().y<0 || p.p().y>16*h || p.p().z<0 || p.p().z>48
                        || !Double.isFinite(p.u()) || !Double.isFinite(p.v()))throw new JsonParseException("Frozen t0 surface bounds");
                    candidates.computeIfAbsent(geometry,k->new ArrayList<>()).add(new MeshFace(e.get("uuid").getAsString()+"/"+entry.getKey(),polygon,normal));
                }
            }
            for(var entry:candidates.entrySet()){
                if(existing.contains(entry.getKey()))continue; // A cube/metal path already owns this exact surface.
                var group=entry.getValue();MeshFace face=group.get(0);
                if(group.stream().anyMatch(other->other.normal().dot(face.normal())<-.999999999))continue; // Opposing shared internal caps.
                double[] lo={Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY},hi={-Double.MAX_VALUE,-Double.MAX_VALUE,-Double.MAX_VALUE};
                for(MeshPoint p:face.points())for(int axis=0;axis<3;axis++){double n=component(p.p(),axis);lo[axis]=Math.min(lo[axis],n);hi[axis]=Math.max(hi[axis],n);}
                int[] first=new int[3],last=new int[3],limits={3,h,3};
                for(int axis=0;axis<3;axis++){
                    first[axis]=(int)Math.floor(lo[axis]/16);last[axis]=(int)Math.ceil(hi[axis]/16)-1;
                    if(lo[axis]==hi[axis]){
                        int at=(int)Math.floor(lo[axis]/16);
                        if(lo[axis]/16==Math.rint(lo[axis]/16) && component(face.normal(),axis)>0)at--;
                        first[axis]=last[axis]=at;
                    }
                    first[axis]=Math.max(0,first[axis]);last[axis]=Math.min(limits[axis]-1,last[axis]);
                }
                for(int x=first[0];x<=last[0];x++)for(int y=first[1];y<=last[1];y++)for(int z=first[2];z<=last[2];z++){
                    List<MeshPoint> clipped=face.points();
                    for(int axis=0;axis<3;axis++){
                        int cell=axis==0?x:axis==1?y:z;
                        clipped=clipAxis(clipAxis(clipped,axis,cell*16,true),axis,(cell+1)*16,false);
                    }
                    if(area(clipped)<1e-12)continue;
                    Vec3 origin=new Vec3(x*16,y*16,z*16);
                    var local=clipped.stream().map(p->new MeshPoint(p.p().subtract(origin),p.u(),p.v())).toList();
                    MeshCell key=new MeshCell(h,tank,new BlockPos(x-1,y,z-2));
                    List<MeshFace> emitted=result.computeIfAbsent(key,k->new ArrayList<>());
                    List<MeshFace> pieces=List.of(new MeshFace(face.source(),local,face.normal()));
                    for(MeshFace cover:cubeCovers.computeIfAbsent(key,CastingWallModelsV009::existingCubeCovers))pieces=subtractAll(pieces,cover);
                    for(MeshFace cover:emitted)pieces=subtractAll(pieces,cover);
                    for(Direction direction:Direction.values()){
                        BlockPos neighbor=key.canonical().relative(direction);Vec3 shift=new Vec3(direction.getStepX()*16,direction.getStepY()*16,direction.getStepZ()*16);
                        for(MeshFace cover:result.getOrDefault(new MeshCell(h,tank,neighbor),List.of()))pieces=subtractAll(pieces,move(cover,shift));
                    }
                    emitted.addAll(pieces);
                    if(emitted.size()>4096)throw new JsonParseException("Per-cell static mesh surface budget");
                }
            }
        }
        Map<MeshCell,List<MeshFace>> immutable=new HashMap<>();
        result.forEach((key,faces)->immutable.put(key,List.copyOf(faces)));return Map.copyOf(immutable);
    }
    private static MeshFace move(MeshFace face,Vec3 shift){
        return new MeshFace(face.source(),face.points().stream().map(p->new MeshPoint(p.p().add(shift),p.u(),p.v())).toList(),face.normal());
    }
    static List<MeshFace> existingCubeCovers(MeshCell key){
        List<MeshFace> result=new ArrayList<>();
        for(int[] offset:new int[][]{{0,0,0},{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}}){
            var cell=CastingWallDataV009.cell(key.height(),key.tank(),Direction.SOUTH,false,key.canonical().offset(offset[0],offset[1],offset[2]));
            if(cell==null)continue;Vec3 shift=new Vec3(offset[0]*16,offset[1]*16,offset[2]*16);
            for(MeshFace face:cubeFaces(cell))result.add(move(face,shift));
        }
        return List.copyOf(result);
    }
    static List<MeshFace> cubeFaces(CastingWallDataV009.Cell cell){
        List<MeshFace> result=new ArrayList<>();
        for(var wall:cell.canonicalWalls()){
            var b=wall.bounds();Vec3 a=new Vec3(b.minX*16,b.minY*16,b.minZ*16),z=new Vec3(b.maxX*16,b.maxY*16,b.maxZ*16);
            for(var face:wall.faces()){
                var points=rectangle(a,z,face.direction());result.add(new MeshFace("existing_cube",points,normal(points)));
            }
        }
        return result;
    }
    private static GeometryKey geometry(List<MeshPoint> points){return new GeometryKey(points.stream().map(MeshPoint::p).toList());}
    private static Vec3 vector(JsonArray a){return new Vec3(a.get(0).getAsDouble(),a.get(1).getAsDouble(),a.get(2).getAsDouble());}
    private static double component(Vec3 p,int axis){return axis==0?p.x:axis==1?p.y:p.z;}
    private static List<MeshPoint> rectangle(Vec3 a,Vec3 z,Direction face){
        int axis=face.getAxis()==Direction.Axis.X?0:face.getAxis()==Direction.Axis.Y?1:2;
        int one=axis==0?1:0,two=axis==2?1:2;double[] min={a.x,a.y,a.z},max={z.x,z.y,z.z};
        List<MeshPoint> result=new ArrayList<>();
        for(int[] bits:new int[][]{{0,0},{1,0},{1,1},{0,1}}){
            double[] p=min.clone();p[axis]=face.getAxisDirection()==Direction.AxisDirection.POSITIVE?max[axis]:min[axis];
            p[one]=bits[0]==0?min[one]:max[one];p[two]=bits[1]==0?min[two]:max[two];
            result.add(new MeshPoint(new Vec3(p[0],p[1],p[2]),0,0));
        }
        if(normal(result).dot(new Vec3(face.getStepX(),face.getStepY(),face.getStepZ()))<0)Collections.reverse(result);
        return result;
    }
    static Vec3 normal(List<MeshPoint> points){
        Vec3 sum=Vec3.ZERO;
        for(int i=1;i+1<points.size();i++)sum=sum.add(points.get(i).p().subtract(points.get(0).p()).cross(points.get(i+1).p().subtract(points.get(0).p())));
        return sum.lengthSqr()<1e-24?Vec3.ZERO:sum.scale(1/Math.sqrt(sum.lengthSqr()));
    }
    static double area(List<MeshPoint> points){
        Vec3 sum=Vec3.ZERO;
        for(int i=1;i+1<points.size();i++)sum=sum.add(points.get(i).p().subtract(points.get(0).p()).cross(points.get(i+1).p().subtract(points.get(0).p())));
        return sum.length()/2;
    }
    private static MeshPoint lerp(MeshPoint a,MeshPoint b,double t){
        return new MeshPoint(a.p().add(b.p().subtract(a.p()).scale(t)),a.u()+(b.u()-a.u())*t,a.v()+(b.v()-a.v())*t);
    }
    private static List<MeshPoint> clean(List<MeshPoint> points){
        List<MeshPoint> result=new ArrayList<>();
        for(MeshPoint p:points)if(result.isEmpty() || result.get(result.size()-1).p().distanceToSqr(p.p())>1e-24)result.add(p);
        if(result.size()>1 && result.get(0).p().distanceToSqr(result.get(result.size()-1).p())<1e-24)result.remove(result.size()-1);
        return result.size()<3?List.of():List.copyOf(result);
    }
    private static List<MeshPoint> clipAxis(List<MeshPoint> input,int axis,double bound,boolean lower){
        List<MeshPoint> result=new ArrayList<>();
        for(int i=0;i<input.size();i++){
            MeshPoint a=input.get(i),b=input.get((i+1)%input.size());double x=component(a.p(),axis)-bound,y=component(b.p(),axis)-bound;
            boolean in=lower?x>=0:x<=0,next=lower?y>=0:y<=0;
            if(in)result.add(a);
            if(in!=next){
                MeshPoint p=lerp(a,b,x/(x-y));Vec3 v=p.p();
                result.add(new MeshPoint(new Vec3(axis==0?bound:v.x,axis==1?bound:v.y,axis==2?bound:v.z),p.u(),p.v()));
            }
        }
        return clean(result);
    }
    private static List<MeshPoint> clipPlane(List<MeshPoint> input,Vec3 n,double d,boolean lower){
        List<MeshPoint> result=new ArrayList<>();
        for(int i=0;i<input.size();i++){
            MeshPoint a=input.get(i),b=input.get((i+1)%input.size());double x=n.dot(a.p())-d,y=n.dot(b.p())-d;
            boolean in=lower?x>=0:x<=0,next=lower?y>=0:y<=0;
            if(in)result.add(a);if(in!=next)result.add(lerp(a,b,x/(x-y)));
        }
        return clean(result);
    }
    private static List<MeshFace> subtractAll(List<MeshFace> faces,MeshFace cover){
        List<MeshFace> result=new ArrayList<>();for(MeshFace face:faces)result.addAll(subtract(face,cover));
        if(result.size()>4096)throw new JsonParseException("Static wall fragment budget");return result;
    }
    static List<MeshFace> subtract(MeshFace face,MeshFace cover){
        if(Math.abs(face.normal().dot(cover.normal()))<1-1e-9
            || Math.abs(face.normal().dot(face.points().get(0).p().subtract(cover.points().get(0).p())))>1e-9)return List.of(face);
        List<MeshFace> result=new ArrayList<>();List<MeshPoint> remaining=face.points();
        for(int i=0;i<cover.points().size() && !remaining.isEmpty();i++){
            Vec3 a=cover.points().get(i).p(),b=cover.points().get((i+1)%cover.points().size()).p();
            Vec3 inside=cover.normal().cross(b.subtract(a));double d=inside.dot(a);
            var outside=clipPlane(remaining,inside,d,false);
            if(area(outside)>1e-12)result.add(new MeshFace(face.source(),outside,face.normal()));
            remaining=clipPlane(remaining,inside,d,true);
        }
        return result;
    }
    private static BlockPos canonical(CastingWallDataV009.Key key){
        BlockPos p=key.offset();int x,z;
        switch(key.front()){
            case SOUTH->{x=p.getX();z=p.getZ();}case WEST->{x=p.getZ();z=-p.getX();}
            case NORTH->{x=-p.getX();z=-p.getZ();}case EAST->{x=-p.getZ();z=p.getX();}
            default->throw new IllegalArgumentException("Wall front");
        }
        return new BlockPos(key.mirrored()?-x:x,p.getY(),z);
    }
    public static final class Loader implements IGeometryLoader<CastingWallModelsV009> {
        public CastingWallModelsV009 read(JsonObject json,JsonDeserializationContext context) { return new CastingWallModelsV009(); }
    }
    public BakedModel bake(IGeometryBakingContext context,ModelBaker baker,Function<Material,TextureAtlasSprite> sprites,
                           ModelState state,ItemOverrides overrides,ResourceLocation location) {
        TextureAtlasSprite sprite=sprites.apply(new Material(TextureAtlas.LOCATION_BLOCKS,new ResourceLocation("minecraft","block/deepslate_bricks")));
        Map<CastingWallDataV009.Key,BakedModel> bank=new HashMap<>();
        FaceBakery faces=new FaceBakery();
        for(var cell:CastingWallDataV009.cells()) {
            var key=cell.key();var result=new SimpleBakedModel.Builder(true,true,true,ItemTransforms.NO_TRANSFORMS,ItemOverrides.EMPTY).particle(sprite);
            var meshKey=new MeshCell(key.height(),key.tank(),canonical(key));
            var lining=liningCovers(meshKey);
            for(var wall:cell.canonicalWalls()) {
                var b=wall.bounds();
                Vec3 a=CastingWallDataV009.point(new Vec3(b.minX,b.minY,b.minZ),key.front(),key.mirrored());
                Vec3 z=CastingWallDataV009.point(new Vec3(b.maxX,b.maxY,b.maxZ),key.front(),key.mirrored());
                Vector3f from=new Vector3f((float)Math.min(a.x,z.x)*16,(float)Math.min(a.y,z.y)*16,(float)Math.min(a.z,z.z)*16);
                Vector3f to=new Vector3f((float)Math.max(a.x,z.x)*16,(float)Math.max(a.y,z.y)*16,(float)Math.max(a.z,z.z)*16);
                for(var face:wall.faces()) {
                    var original=rectangle(new Vec3(b.minX*16,b.minY*16,b.minZ*16),new Vec3(b.maxX*16,b.maxY*16,b.maxZ*16),face.direction());
                    List<MeshFace> pieces=List.of(new MeshFace("brick",original,normal(original)));
                    for(MeshFace cover:lining)pieces=subtractAll(pieces,cover);
                    if(pieces.size()!=1 || area(pieces.get(0).points())<area(original)-1e-9){
                        for(MeshFace piece:pieces)emit(result,sprite,key,piece);
                        continue;
                    }
                    Direction direction=CastingStructureV009.transform(face.direction(),key.front(),key.mirrored());
                    // Bricks are world-grid locked after D4, just like their vanilla neighbors.
                    // Rotating already-baked UVs rotates/mirrors the brick course at cell seams.
                    BakedQuad quad=faces.bakeQuad(from,to,new BlockElementFace(null,-1,"wall",new BlockFaceUV(wallUV(from,to,direction),0)),
                        sprite,direction,BlockModelRotation.X0_Y0,null,true,location);
                    Direction boundary=boundary(quad);
                    if(boundary==null)result.addUnculledFace(quad);else result.addCulledFace(boundary,quad);
                }
            }
            for(MeshFace face:MeshData.CELLS.getOrDefault(meshKey,List.of())){
                emit(result,sprite,key,face);
            }
            bank.put(key,result.build());
        }
        return new Bank(Map.copyOf(bank),sprite);
    }
    private static void emit(SimpleBakedModel.Builder result,TextureAtlasSprite sprite,CastingWallDataV009.Key key,MeshFace face){
        Vec3 n=CastingWallDataV009.point(new Vec3(.5+face.normal().x,face.normal().y,.5+face.normal().z),key.front(),key.mirrored()).subtract(.5,0,.5);
        Direction direction=Direction.getNearest(n.x,n.y,n.z);
        List<CastingModuleGeometry.MeshVertex> polygon=new ArrayList<>();
        for(MeshPoint point:face.points()){
            Vec3 p=CastingWallDataV009.point(point.p().scale(1.0/16),key.front(),key.mirrored());
            double u=switch(direction){case NORTH->1-p.x;case SOUTH,UP,DOWN->p.x;case WEST->p.z;case EAST->1-p.z;};
            double v=switch(direction){case UP->p.z;case DOWN->1-p.z;default->1-p.y;};
            polygon.add(new CastingModuleGeometry.MeshVertex(new Vector3f((float)p.x,(float)p.y,(float)p.z),new Vector3f((float)n.x,(float)n.y,(float)n.z),u,v));
        }
        if(key.mirrored())Collections.reverse(polygon);
        CastingModuleGeometry.repeatQuad(result,sprite,direction,true,polygon);
    }
    // Native BlockElement default UV convention, in model units (one tile per block).
    private static float[] wallUV(Vector3f from,Vector3f to,Direction face) {
        return switch(face) {
            case DOWN -> new float[]{from.x,16-to.z,to.x,16-from.z};
            case UP -> new float[]{from.x,from.z,to.x,to.z};
            case NORTH -> new float[]{16-to.x,16-to.y,16-from.x,16-from.y};
            case SOUTH -> new float[]{from.x,16-to.y,to.x,16-from.y};
            case WEST -> new float[]{from.z,16-to.y,to.z,16-from.y};
            case EAST -> new float[]{16-to.z,16-to.y,16-from.z,16-from.y};
        };
    }
    private static BakedQuad transform(BakedQuad source,Direction front,boolean mirrored) {
        int[] old=source.getVertices(),data=old.clone();int stride=old.length/4;
        if(stride<8)throw new IllegalStateException("Native wall vertex format");
        Direction normal=CastingStructureV009.transform(source.getDirection(),front,mirrored);
        int packed=(normal.getStepX()*127&255)|((normal.getStepY()*127&255)<<8)|((normal.getStepZ()*127&255)<<16);
        for(int i=0;i<4;i++) {
            int sourceIndex=(mirrored?3-i:i)*stride,dest=i*stride;
            System.arraycopy(old,sourceIndex,data,dest,stride);
            Vec3 p=CastingWallDataV009.point(new Vec3(Float.intBitsToFloat(old[sourceIndex]),Float.intBitsToFloat(old[sourceIndex+1]),Float.intBitsToFloat(old[sourceIndex+2])),front,mirrored);
            data[dest]=Float.floatToRawIntBits((float)p.x);data[dest+1]=Float.floatToRawIntBits((float)p.y);data[dest+2]=Float.floatToRawIntBits((float)p.z);
            data[dest+7]=packed;
        }
        return new BakedQuad(data,source.getTintIndex(),normal,source.getSprite(),source.isShade(),source.hasAmbientOcclusion());
    }
    private static Direction boundary(BakedQuad quad) {
        Direction d=quad.getDirection();int axis=d.getAxis()==Direction.Axis.X?0:d.getAxis()==Direction.Axis.Y?1:2;
        int target=Float.floatToRawIntBits(d.getAxisDirection()==Direction.AxisDirection.POSITIVE?1F:0F);
        int[] vertices=quad.getVertices();int stride=vertices.length/4;
        for(int i=0;i<4;i++)if(vertices[i*stride+axis]!=target)return null;
        return d;
    }
    static BakedModel cellModel(CastingWallDataV009.Key key) {
        BakedModel raw = Minecraft.getInstance().getModelManager().getModel(BANK);
        return raw instanceof Bank bank ? bank.models.get(key) : null;
    }
    private static final class Bank extends BakedModelWrapper<BakedModel> {
        final Map<CastingWallDataV009.Key,BakedModel> models;
        Bank(Map<CastingWallDataV009.Key,BakedModel> models,TextureAtlasSprite sprite) {
            super(new SimpleBakedModel.Builder(true,true,true,ItemTransforms.NO_TRANSFORMS,ItemOverrides.EMPTY).particle(sprite).build());
            this.models=models;
        }
    }
    private static final class Wrapper extends BakedModelWrapper<BakedModel> {
        final Bank bank;
        final Map<Direction,BakedModel> independent;
        Wrapper(BakedModel original,Bank bank,Map<Direction,BakedModel> independent) { super(original);this.bank=bank;this.independent=independent; }
        public ModelData getModelData(BlockAndTintGetter getter,BlockPos pos,BlockState state,ModelData data) {
            ModelData inherited=super.getModelData(getter,pos,state,data);
            var binding=CastingWorldContextV009.binding(getter,pos);
            var cell=binding==null?null:binding.wall(pos);
            return inherited.derive().with(PROJECTION,cell==null?UNFORMED:new Projection(binding,cell)).build();
        }
        private BakedModel independent(BlockState state){
            if(state==null || independent.isEmpty())return null;
            if(state.hasProperty(CastingHollow.HOLLOW) && state.getValue(CastingHollow.HOLLOW))return null;
            Direction front=state.hasProperty(CastingModuleBlock.FACING)?state.getValue(CastingModuleBlock.FACING):Direction.SOUTH;
            if(!front.getAxis().isHorizontal() && state.hasProperty(CastingModuleBlock.ORIENTATION))front=state.getValue(CastingModuleBlock.ORIENTATION);
            return independent.get(front);
        }
        public List<BakedQuad> getQuads(BlockState state,Direction side,RandomSource random){
            if(state!=null && state.getBlock() instanceof CastingModuleBlock block && block.role==CastingAssemblyLayout.Role.BELLOWS){
                BakedModel model=independent(state);if(model!=null)return model.getQuads(state,side,random);
            }
            return super.getQuads(state,side,random);
        }
        public List<BakedQuad> getQuads(BlockState state,Direction side,RandomSource random,ModelData data,RenderType type) {
            Projection projection=data.get(PROJECTION);
            if(projection==null || projection.binding()==null || !projection.binding().active()) {
                BakedModel standalone=independent(state);
                if(standalone!=null)return standalone.getQuads(state,side,random,data,type);
                return super.getQuads(state,side,random,data,type);
            }
            BakedModel wall=bank.models.get(projection.cell().key());
            if(wall==null)throw new IllegalStateException("Unbaked frozen wall cell");
            return wall.getQuads(state,side,random,data,type);
        }
    }
    public static void install(Map<ResourceLocation,BakedModel> models) {
        BakedModel raw=models.get(BANK);
        if(!(raw instanceof Bank bank))throw new IllegalStateException("Missing frozen wall bank");
        ResourceLocation block=new ResourceLocation("minecraft","deepslate_bricks");
        for(var entry:List.copyOf(models.entrySet()))if(entry.getKey() instanceof ModelResourceLocation key
            && key.getNamespace().equals(block.getNamespace()) && key.getPath().equals(block.getPath())
            && !key.getVariant().equals("inventory"))models.put(entry.getKey(),new Wrapper(entry.getValue(),bank,Map.of()));
        Map<String,Map<Direction,BakedModel>> independent=new HashMap<>();
        Map<String,String> selectors=Map.of("casting_bellows","module_bellows","casting_material_port","module_material","casting_flux_port","module_flux");
        for(var selector:selectors.entrySet()) {
            BakedModel source=models.get(new ResourceLocation("knights_edge","block/casting/"+selector.getValue()));
            if(source==null)throw new IllegalStateException("Missing independent frozen module");
            Map<Direction,BakedModel> rotated=new EnumMap<>(Direction.class);
            for(Direction front:Direction.Plane.HORIZONTAL) {
                var builder=new SimpleBakedModel.Builder(true,true,true,ItemTransforms.NO_TRANSFORMS,ItemOverrides.EMPTY).particle(source.getParticleIcon());
                if(selector.getKey().equals("casting_bellows")){
                    var furnace=models.get(CastingFurnaceModelsV009.BANK);
                    if(!(furnace instanceof CastingFurnaceModelsV009.Bank movingBank))throw new IllegalStateException("Missing bellows world bank");
                    for(BakedQuad quad:movingBank.standaloneBellows(front,false))builder.addUnculledFace(quad);
                }else{
                    for(BakedQuad quad:source.getQuads(null,null,RandomSource.create(0)))builder.addUnculledFace(transform(quad,front,false));
                    for(Direction face:Direction.values())for(BakedQuad quad:source.getQuads(null,face,RandomSource.create(0)))builder.addUnculledFace(transform(quad,front,false));
                }
                rotated.put(front,builder.build());
            }
            independent.put(selector.getKey(),Map.copyOf(rotated));
        }
        for(var entry:List.copyOf(models.entrySet()))if(entry.getKey() instanceof ModelResourceLocation key
            && key.getNamespace().equals("knights_edge") && Set.of("casting_fuel_port","casting_bellows","casting_material_port","casting_flux_port","casting_tank").contains(key.getPath())
            && !key.getVariant().equals("inventory"))models.put(entry.getKey(),new Wrapper(entry.getValue(),bank,independent.getOrDefault(key.getPath(),Map.of())));
        CastingWorldContextV009.renderLevelResolver(getter->{
            var current=Minecraft.getInstance().level;
            // Forge's nullable, identity-scoped API also covers Embeddium WorldSlice.
            // Never use the current client level for an unrelated getter or another level.
            return current!=null && getter.getModelDataManager()==current.getModelDataManager()?current:null;
        });
    }
}
