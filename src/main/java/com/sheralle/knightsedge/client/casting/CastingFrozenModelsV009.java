package com.sheralle.knightsedge.client.casting;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.sheralle.knightsedge.casting.CastingArtDataV009;
import com.sheralle.knightsedge.casting.CastingValvePoseV018;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.function.Function;
import net.minecraft.client.renderer.block.model.*;
import net.minecraft.client.renderer.FaceInfo;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.model.*;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraftforge.client.model.geometry.*;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Frozen primitives baked once per model reload; no sprite or JSON work in the BER. */
public final class CastingFrozenModelsV009 implements IUnbakedGeometry<CastingFrozenModelsV009> {
    private static final int MAX_MESH_VERTICES=4096,MAX_MESH_FACES=3072;
    private static final int MAX_PART_VERTICES=16384,MAX_PART_FACES=12288,MAX_PART_CORNERS=65536;
    private final BlockModel cubes;
    private final List<JsonObject> meshes;
    private final Vector3f origin;
    private final List<JsonObject> wideCubes;
    private final boolean authoredNormals;
    private CastingFrozenModelsV009(BlockModel cubes,List<JsonObject> meshes,Vector3f origin,List<JsonObject> wideCubes,boolean authoredNormals) {
        this.cubes=cubes;this.meshes=List.copyOf(meshes);this.origin=origin;this.wideCubes=List.copyOf(wideCubes);this.authoredNormals=authoredNormals;
    }
    static final class Data {
        static final JsonObject ROOT=read();
        private static JsonObject read() {
            JsonObject result=CastingArtDataV009.fixed("multiblock-geometry.json",CastingArtDataV009.GEOMETRY_SHA,
                Set.of("schema","receivers","standalone_module_enclosures","tank_item","textures","external_routes_by_layout","temperature_dial","optional_valve_module","layouts"));
            JsonObject layouts=result.getAsJsonObject("layouts"),kept=new JsonObject();
            for(int height=2;height<=4;height++) {
                JsonObject base=layouts.getAsJsonObject("H"+height),entry=new JsonObject();
                entry.add("assembled_elements",base.getAsJsonArray("assembled_elements"));
                if(height>2)entry.add("tank_elements",base.getAsJsonObject("with_tank").getAsJsonArray("assembled_elements"));
                kept.add("H"+height,entry);
            }
            result.add("layouts",kept);
            if(!result.get("schema").getAsString().equals("casting_multiblock_geometry_r002"))
                throw new IllegalStateException("Frozen geometry schema");
            return result;
        }
    }
    private static final class BoundedInput extends FilterInputStream {
        private long remaining=48L*1024*1024;
        BoundedInput(InputStream raw) {super(raw);}
        public int read()throws IOException {int value=in.read();if(value>=0 && --remaining<0)throw new IOException("Frozen geometry byte budget");return value;}
        public int read(byte[] bytes,int offset,int length)throws IOException {
            int count=in.read(bytes,offset,length);if(count>0 && (remaining-=count)<0)throw new IOException("Frozen geometry byte budget");return count;
        }
    }
    public static final class Loader implements IGeometryLoader<CastingFrozenModelsV009> {
        public CastingFrozenModelsV009 read(JsonObject json,JsonDeserializationContext context) {
            String part=json.get("casting_frozen_part").getAsString();
            Vector3f origin=new Vector3f();JsonArray elements=new JsonArray();
            if(part.startsWith("standalone/")) {
                String role=part.substring(11);
                if(!Set.of("fuel","bellows","material","flux","outlet").contains(role))throw new JsonParseException("Unknown standalone role");
                if(role.equals("outlet")){
                    JsonObject shell=new JsonObject();shell.addProperty("type","cube");
                    shell.add("from",array(0,0,0));shell.add("to",array(16,16,16));JsonObject faces=new JsonObject();
                    for(Direction face:Direction.values()){
                        JsonObject surface=new JsonObject();surface.addProperty("texture",0);surface.add("uv",array(0,0,16,16));faces.add(face.getName(),surface);
                    }
                    shell.add("faces",faces);elements.add(shell);
                }else for(JsonElement raw:Data.ROOT.getAsJsonObject("standalone_module_enclosures").getAsJsonObject(role).getAsJsonArray("elements")){
                    if(role.equals("fuel") && com.sheralle.knightsedge.casting.CastingProjection.formedInstrument(raw.getAsJsonObject().get("name").getAsString()))continue;
                    elements.add(raw);
                }
            }else if(part.equals("optional_valve")){
                int step=json.has("casting_valve_step")?json.get("casting_valve_step").getAsInt():0;
                if(step< -1 || step>31)throw new JsonParseException("Optional item pose");
                elements=Data.ROOT.getAsJsonObject("optional_valve_module").getAsJsonArray("elements").deepCopy();
                for(JsonElement raw:elements){var e=raw.getAsJsonObject();
                    for(var vertex:e.getAsJsonObject("vertices").entrySet()){
                        var xyz=vertex.getValue().getAsJsonArray();
                        var p=CastingValvePoseV018.point(e,new net.minecraft.world.phys.Vec3(xyz.get(0).getAsDouble(),xyz.get(1).getAsDouble(),xyz.get(2).getAsDouble()),step/30.0);
                        vertex.setValue(array(p.x,p.y,p.z));
                    }
                    for(var face:e.getAsJsonObject("faces").entrySet())if(face.getValue().getAsJsonObject().has("normal")){
                        var f=face.getValue().getAsJsonObject();var n=f.getAsJsonArray("normal");
                        var p=CastingValvePoseV018.normal(e,new net.minecraft.world.phys.Vec3(n.get(0).getAsDouble(),n.get(1).getAsDouble(),n.get(2).getAsDouble()),step/30.0);f.add("normal",array(p.x,p.y,p.z));
                    }
                }
            }else if(part.equals("cooler")){
                for(JsonElement raw:Data.ROOT.getAsJsonObject("receivers").getAsJsonObject("cooler100").getAsJsonArray("elements"))
                    if(!raw.getAsJsonObject().get("name").getAsString().equals("r002_cooler_copper_inlet"))elements.add(raw);
            }
            else if(part.equals("tank"))elements=Data.ROOT.getAsJsonObject("tank_item").getAsJsonArray("elements");
            else if(part.equals("table") || part.equals("mold")) {
                JsonObject source=Data.ROOT.getAsJsonObject("receivers").getAsJsonObject("mold200");
                origin=vector(source.getAsJsonArray(part.equals("table")?"table_origin":"mold_origin"));
                for(JsonElement raw:source.getAsJsonArray("elements")) {
                    String name=raw.getAsJsonObject().get("name").getAsString();
                    boolean mold=CastingArtDataV009.data().presentation().moldNames().contains(name);
                    if(mold==part.equals("mold"))elements.add(raw);
                }
            }else if(part.equals("cast")) {
                for(var box:CastingReceiverRendererV009.columns()) {
                    JsonObject cube=new JsonObject();cube.addProperty("type","cube");
                    cube.add("from",array(box.minX,box.minY,box.minZ));cube.add("to",array(box.maxX,box.maxY,box.maxZ));
                    JsonObject faces=new JsonObject();
                    for(Direction face:Direction.values()) {
                        JsonObject f=new JsonObject();f.addProperty("texture",2);f.add("uv",array(0,0,64,64));faces.add(face.getName(),f);
                    }
                    cube.add("faces",faces);elements.add(cube);
                }
            }else throw new JsonParseException("Unknown frozen selector");
            return fromElements(json,elements,origin,context);
        }
    }
    static CastingFrozenModelsV009 fromElements(JsonObject json,JsonArray elements,Vector3f origin,JsonDeserializationContext context) {
            String part=json.has("casting_frozen_part")?json.get("casting_frozen_part").getAsString():"formed";
            if(elements.size()>1024)throw new JsonParseException("Frozen element budget");
            JsonObject body=json.deepCopy();body.remove("loader");body.remove("casting_frozen_part");body.remove("casting_valve_step");
            JsonObject textures=new JsonObject();CastingArtDataV009.data().textures().forEach(textures::addProperty);
            if(part.equals("cast") && json.has("casting_cast_texture"))textures.addProperty("t2",json.get("casting_cast_texture").getAsString());
            if(Data.ROOT.getAsJsonArray("textures").size()<=9)textures.addProperty("t9","minecraft:block/glass");body.add("textures",textures);
            JsonArray nativeCubes=new JsonArray();List<JsonObject> meshes=new ArrayList<>(),wide=new ArrayList<>();
            for(JsonElement raw:elements) {
                JsonObject element=raw.getAsJsonObject();
                if(com.sheralle.knightsedge.casting.CastingVacuumPoseV046.dynamic(element))com.sheralle.knightsedge.casting.CastingVacuumPoseV046.read(element);
                if(element.has("visibility") && !element.get("visibility").getAsBoolean())continue;
                if(element.has("rotation"))for(JsonElement angle:element.getAsJsonArray("rotation"))
                    if(angle.getAsDouble()!=0)throw new JsonParseException("Unbound rotated frozen primitive");
                String type=element.get("type").getAsString();
                if(type.equals("mesh")) {meshes.add(element);continue;}
                if(!type.equals("cube"))throw new JsonParseException("Frozen primitive type");
                // Formed H4 spans beyond vanilla JSON element limits. Native FaceBakery accepts
                // the bounded authored coordinates directly, without changing or clipping them.
                if(part.equals("formed") || cubeOverflow(element)){wide.add(element);continue;}
                JsonObject cube=new JsonObject();
                Vector3f from=vector(element.getAsJsonArray("from")).sub(origin),to=vector(element.getAsJsonArray("to")).sub(origin);
                cube.add("from",array(from.x,from.y,from.z));cube.add("to",array(to.x,to.y,to.z));
                JsonObject faces=new JsonObject();
                for(var entry:element.getAsJsonObject("faces").entrySet()) {
                    JsonObject face=entry.getValue().getAsJsonObject().deepCopy();
                    if(!face.has("texture") || face.get("texture").isJsonNull())continue;
                    int texture=face.get("texture").getAsInt();face.addProperty("texture","#t"+texture);
                    JsonArray uv=new JsonArray();for(JsonElement n:face.getAsJsonArray("uv"))uv.add(n.getAsDouble()/(textureWidth(texture)/16.0));
                    face.add("uv",uv);faces.add(entry.getKey(),face);
                }
                cube.add("faces",faces);nativeCubes.add(cube);
            }
            validateMeshes(meshes);
            body.add("elements",nativeCubes);body.addProperty("ambientocclusion",true);
            return new CastingFrozenModelsV009(context.deserialize(body,BlockModel.class),meshes,origin,wide,part.equals("optional_valve"));
    }
    /** S045 gas-junction meshes reach 3469 vertices/2899 faces; retain finite per-part work. */
    private static void validateMeshes(List<JsonObject> meshes){
        int vertices=0,faces=0,corners=0;
        for(JsonObject mesh:meshes){
            int vertexCount=mesh.getAsJsonObject("vertices").size(),faceCount=mesh.getAsJsonObject("faces").size();
            if(vertexCount>MAX_MESH_VERTICES || faceCount>MAX_MESH_FACES)
                throw new JsonParseException("Frozen mesh budget: "+mesh.get("name")+" vertices="+vertexCount+" faces="+faceCount);
            vertices+=vertexCount;faces+=faceCount;
            if(vertices>MAX_PART_VERTICES || faces>MAX_PART_FACES)throw new JsonParseException("Frozen part mesh budget");
            for(var raw:mesh.getAsJsonObject("faces").entrySet()){
                JsonObject face=raw.getValue().getAsJsonObject();JsonArray indices=face.getAsJsonArray("vertices");
                if(!face.has("texture") || face.get("texture").isJsonNull())continue;
                if(indices==null || indices.size()<3 || indices.size()>64)throw new JsonParseException("Frozen polygon budget");
                corners+=indices.size();
                if(corners>MAX_PART_CORNERS)throw new JsonParseException("Frozen part corner budget");
            }
        }
    }
    // Only the nineteen proven axis faces; keep sloped and every other authored face intact.
    private static boolean crucibleUV(JsonObject mesh,String face) {
        String name=mesh.has("name")?mesh.get("name").getAsString():"";
        boolean side=Set.of("wall_2","wall_3","wall_4","wall_5").contains(face);
        return switch(name) {
            case "r002_crucible_west_slope" -> side;
            case "r002_crucible_west_rim","r002_crucible_front_1_1","r002_crucible_front_1_2" -> side || face.equals("wall_0");
            default -> false;
        };
    }
    private static float[] cubeUV(JsonObject face,int texture){
        JsonArray raw=face.getAsJsonArray("uv");if(raw==null || raw.size()!=4)throw new JsonParseException("Frozen cube UV");
        float[] uv=new float[4];double divisor=textureWidth(texture)/16.0;
        for(int i=0;i<4;i++){
            double value=raw.get(i).getAsDouble()/divisor;
            if(!Double.isFinite(value) || Math.abs(value)>65536)throw new JsonParseException("Frozen cube UV budget");
            uv[i]=(float)value;
        }
        return uv;
    }
    private static boolean overflow(float[] uv){for(float value:uv)if(value<0 || value>16)return true;return false;}
    private static boolean cubeOverflow(JsonObject cube){
        for(var entry:cube.getAsJsonObject("faces").entrySet()){
            JsonObject face=entry.getValue().getAsJsonObject();
            if(face.has("texture") && !face.get("texture").isJsonNull() && overflow(cubeUV(face,face.get("texture").getAsInt())))return true;
        }
        return false;
    }
    private static String textureBinding(int index){return index==9 && Data.ROOT.getAsJsonArray("textures").size()<=9?"minecraft:block/glass":CastingArtDataV009.data().textures().get("t"+index);}
    private static double textureWidth(int index){
        JsonArray textures=Data.ROOT.getAsJsonArray("textures");
        if(index==9 && textures.size()<=9)return 64;
        double width=textures.get(index).getAsJsonObject().get("uv_width").getAsDouble();
        if(!Double.isFinite(width) || width<=0 || width>4096)throw new JsonParseException("Frozen UV width");return width;
    }
    private static JsonArray array(double... values) {JsonArray a=new JsonArray();for(double n:values)a.add(n);return a;}
    private static Vector3f vector(JsonArray a) {
        if(a==null || a.size()!=3)throw new JsonParseException("Frozen vector");
        Vector3f v=new Vector3f(a.get(0).getAsFloat(),a.get(1).getAsFloat(),a.get(2).getAsFloat());
        if(!Float.isFinite(v.x) || !Float.isFinite(v.y) || !Float.isFinite(v.z))throw new JsonParseException("Nonfinite frozen vector");
        return v;
    }
    /** Preserve the native cube face/UV rotation, but tile before converting to stitched atlas coordinates. */
    private static void repeatCube(SimpleBakedModel.Builder result,FaceBakery bakery,Vector3f from,Vector3f to,BlockFaceUV mapping,
            TextureAtlasSprite sprite,Direction direction,ModelState state,Matrix3f normals,ResourceLocation location){
        if(direction==null)throw new JsonParseException("Frozen cube face direction");
        if(state.isUvLocked())mapping=FaceBakery.recomputeUVs(mapping,direction,state.getRotation(),location);
        float[] bounds=new float[6];
        bounds[FaceInfo.Constants.MIN_X]=from.x/16;bounds[FaceInfo.Constants.MIN_Y]=from.y/16;bounds[FaceInfo.Constants.MIN_Z]=from.z/16;
        bounds[FaceInfo.Constants.MAX_X]=to.x/16;bounds[FaceInfo.Constants.MAX_Y]=to.y/16;bounds[FaceInfo.Constants.MAX_Z]=to.z/16;
        Vector3f normal=new Vector3f(direction.getStepX(),direction.getStepY(),direction.getStepZ()).mul(normals).normalize();
        List<CastingModuleGeometry.MeshVertex> polygon=new ArrayList<>(4);
        for(int i=0;i<4;i++){
            var corner=FaceInfo.fromFacing(direction).getVertexInfo(i);
            Vector3f point=new Vector3f(bounds[corner.xFace],bounds[corner.yFace],bounds[corner.zFace]);
            bakery.applyModelRotation(point,state.getRotation());
            polygon.add(new CastingModuleGeometry.MeshVertex(point,new Vector3f(normal),mapping.getU(i)/16.0,mapping.getV(i)/16.0));
        }
        if(state.getRotation().getMatrix().determinant()<0)Collections.reverse(polygon);
        CastingModuleGeometry.repeatQuad(result,sprite,Direction.getNearest(normal.x,normal.y,normal.z),true,polygon);
    }
    public void resolveParents(Function<ResourceLocation,UnbakedModel> getter,IGeometryBakingContext context) {cubes.resolveParents(getter);}
    public BakedModel bake(IGeometryBakingContext context,ModelBaker baker,Function<Material,TextureAtlasSprite> sprites,
                           ModelState state,ItemOverrides overrides,ResourceLocation location) {
        validateMeshes(meshes);
        ModelState effective=UnbakedGeometryHelper.composeRootTransformIntoModelState(state,context.getRootTransform());
        BakedModel body=cubes.bake(baker,sprites,effective,location);
        SimpleBakedModel.Builder result=new SimpleBakedModel.Builder(true,context.useBlockLight(),context.isGui3d(),context.getTransforms(),overrides).particle(body.getParticleIcon());
        for(BakedQuad q:body.getQuads(null,null,RandomSource.create(0)))result.addUnculledFace(q);
        for(Direction face:Direction.values())for(BakedQuad q:body.getQuads(null,face,RandomSource.create(0)))result.addCulledFace(face,q);
        FaceBakery bakery=new FaceBakery();
        Matrix4f transform=new Matrix4f().translation(.5F,.5F,.5F).mul(effective.getRotation().getMatrix()).translate(-.5F,-.5F,-.5F);
        Matrix3f normals=new Matrix3f(transform).invert().transpose();
        for(JsonObject cube:wideCubes) {
            Vector3f from=vector(cube.getAsJsonArray("from")).sub(origin),to=vector(cube.getAsJsonArray("to")).sub(origin);
            for(var entry:cube.getAsJsonObject("faces").entrySet()) {
                var face=entry.getValue().getAsJsonObject();
                if(!face.has("texture") || face.get("texture").isJsonNull())continue;
                int texture=face.get("texture").getAsInt();String binding=textureBinding(texture);
                TextureAtlasSprite sprite=sprites.apply(new Material(TextureAtlas.LOCATION_BLOCKS,new ResourceLocation(binding)));
                float[] uv=cubeUV(face,texture);Direction direction=Direction.byName(entry.getKey());
                BlockFaceUV mapping=new BlockFaceUV(uv,face.has("rotation")?face.get("rotation").getAsInt():0);
                if(overflow(uv)){
                    repeatCube(result,bakery,from,to,mapping,sprite,direction,effective,normals,location);
                    continue;
                }
                BakedQuad quad=bakery.bakeQuad(from,to,new BlockElementFace(null,-1,"#t"+texture,mapping),
                    sprite,direction,effective,null,true,location);
                result.addUnculledFace(quad);
            }
        }
        for(JsonObject mesh:meshes) {
            JsonObject vertices=mesh.getAsJsonObject("vertices"),faces=mesh.getAsJsonObject("faces");
            for(var entry:faces.entrySet()) {
                JsonObject face=entry.getValue().getAsJsonObject();JsonArray indices=face.getAsJsonArray("vertices");
                if(!face.has("texture") || face.get("texture").isJsonNull())continue;
                if(indices.size()<3 || indices.size()>64)throw new JsonParseException("Frozen polygon budget");
                int texture=face.get("texture").getAsInt();String binding=textureBinding(texture);
                if(binding==null)throw new JsonParseException("Frozen atlas binding");
                TextureAtlasSprite sprite=sprites.apply(new Material(TextureAtlas.LOCATION_BLOCKS,new ResourceLocation(binding)));
                Vector3f a=vector(vertices.getAsJsonArray(indices.get(0).getAsString()));
                Vector3f b=vector(vertices.getAsJsonArray(indices.get(1).getAsString()));
                Vector3f c=vector(vertices.getAsJsonArray(indices.get(2).getAsString()));
                Vector3f normal=new Vector3f(b).sub(a).cross(new Vector3f(c).sub(a));
                if(authoredNormals && face.has("normal"))normal=vector(face.getAsJsonArray("normal"));
                if(normal.lengthSquared()<1e-16F)continue;
                boolean repaired=texture==1 && crucibleUV(mesh,entry.getKey());
                Direction projection=Direction.getNearest(normal.x,normal.y,normal.z);
                normal.mul(normals).normalize();List<CastingModuleGeometry.MeshVertex> polygon=new ArrayList<>(indices.size());
                for(JsonElement key:indices) {
                    String id=key.getAsString();Vector3f canonical=vector(vertices.getAsJsonArray(id));
                    Vector3f p=new Vector3f(canonical).sub(origin).div(16).mulPosition(transform);
                    JsonArray uv=face.getAsJsonObject("uv").getAsJsonArray(id);double size=textureWidth(texture);
                    double u=uv.get(0).getAsDouble()/size,v=uv.get(1).getAsDouble()/size;
                    if(repaired){
                        // Same axis/sign/phase and one16-unit tile as the adjacent t1 cubes.
                        // Their later common D4 transform retains this shared periodic seam.
                        u=(switch(projection){case NORTH->16-canonical.x;case SOUTH,UP,DOWN->canonical.x;case WEST->canonical.z;case EAST->16-canonical.z;})/16.0;
                        v=(switch(projection){case UP->canonical.z;case DOWN->16-canonical.z;default->16-canonical.y;})/16.0;
                    }
                    polygon.add(new CastingModuleGeometry.MeshVertex(p,new Vector3f(normal),u,v));
                }
                CastingModuleGeometry.repeatQuad(result,sprite,Direction.getNearest(normal.x,normal.y,normal.z),true,polygon);
            }
        }
        return context.getRenderTypeHint()==null?result.build():result.build(context.getRenderType(context.getRenderTypeHint()));
    }
}
