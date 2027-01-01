package com.sheralle.knightsedge.client.casting;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.model.*;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraftforge.client.model.geometry.*;
import net.minecraftforge.client.model.pipeline.QuadBakingVertexConsumer;
import org.joml.*;
import java.io.*;
import java.lang.Math;
import java.util.function.Function;

/** Native static overlay for approved exports, shared by block and all item display contexts.
 * Brick faces remain in the native body model; no brick BER, tint, or emissive redraw. */
public final class CastingModuleGeometry implements IUnbakedGeometry<CastingModuleGeometry> {
    private final BlockModel body;
    private final JsonObject supplement;
    private CastingModuleGeometry(BlockModel body,JsonObject supplement){this.body=body;this.supplement=supplement;}
    public static final class Loader implements IGeometryLoader<CastingModuleGeometry>{
        public CastingModuleGeometry read(JsonObject json,JsonDeserializationContext context){
            if(json.has("casting_hollow_prototype")){
                String role=json.get("casting_hollow_prototype").getAsString();
                if(!java.util.Set.of("controller","gauge","bellows","material","flux","outlet").contains(role))throw new JsonParseException("Invalid hollow prototype");
                try(Reader r=Minecraft.getInstance().getResourceManager().openAsReader(new ResourceLocation("knights_edge","models/block/casting/hollow_item_"+role+".json"))){return read(JsonParser.parseReader(r).getAsJsonObject(),context);}catch(IOException failure){throw new JsonParseException("Missing approved item prototype",failure);}
            }
            boolean approvedContext=json.has("casting_mesh") && json.get("casting_mesh").getAsString().startsWith("knights_edge:casting/context/");
            if(!approvedContext && (!json.has("casting_art_approved") || !json.get("casting_art_approved").getAsBoolean()))throw new JsonParseException("Unapproved modular art");
            ResourceLocation key=new ResourceLocation(json.get("casting_mesh").getAsString());
            if(!key.getNamespace().equals("knights_edge") || !(key.getPath().startsWith("casting/modular/") || key.getPath().startsWith("casting/context/")) || !key.getPath().endsWith(".json"))throw new JsonParseException("Invalid modular mesh path");
            JsonObject vanilla=json.deepCopy();vanilla.remove("loader");vanilla.remove("casting_art_approved");vanilla.remove("casting_mesh");vanilla.remove("casting_part");
            try(Reader reader=Minecraft.getInstance().getResourceManager().openAsReader(key)){
                JsonObject mesh=JsonParser.parseReader(reader).getAsJsonObject();
                if(!mesh.get("schema").getAsString().equals("closed_duct_static_supplement_v1") || !mesh.get("source_cell_model_units").getAsBoolean() || mesh.getAsJsonArray("indexed_geometry").size()>64)throw new JsonParseException("Invalid cell-local modular mesh");
                String part=json.has("casting_part")?json.get("casting_part").getAsString():"static";
                if(!part.equals("static") && !part.equals("dynamic") && !part.equals("item"))throw new JsonParseException("Invalid modular mesh partition");
                if(!part.equals("static")){
                    JsonArray cubes=dynamicCubes(mesh);
                    if(part.equals("dynamic"))vanilla.add("elements",cubes);
                    else {JsonArray body=vanilla.getAsJsonArray("elements");if(body==null){body=new JsonArray();vanilla.add("elements",body);}cubes.forEach(body::add);}
                }
                // Dynamic skins use authored indexed meshes; translated cube parts remain native elements.
                return new CastingModuleGeometry(context.deserialize(vanilla,BlockModel.class),mesh);
            }catch(IOException | IllegalStateException | NullPointerException failure){throw new JsonParseException("Incomplete modular static overlay",failure);}
        }
    }
    private static JsonArray dynamicCubes(JsonObject mesh){
        JsonArray result=new JsonArray(),source=mesh.getAsJsonArray("dynamic_elements");if(source==null)return result;
        if(source.size()>128)throw new JsonParseException("Dynamic cube budget exceeded");
        for(JsonElement value:source){
            JsonObject cube=value.getAsJsonObject();
            if(!cube.get("type").getAsString().equals("cube"))throw new JsonParseException("Unsupported dynamic primitive");
            if(cube.has("rotation"))for(JsonElement axis:cube.getAsJsonArray("rotation"))if(axis.getAsDouble()!=0)throw new JsonParseException("Rotated dynamic primitive needs explicit mesh");
            JsonObject element=new JsonObject();element.add("from",cube.get("from"));element.add("to",cube.get("to"));JsonObject faces=new JsonObject();
            for(var entry:cube.getAsJsonObject("faces").entrySet()){
                JsonObject old=entry.getValue().getAsJsonObject(),face=new JsonObject();int texture=integer(old.get("texture"));
                if(texture==0)throw new JsonParseException("Dynamic brick shell forbidden");
                face.addProperty("texture","#t"+texture);JsonArray uv=new JsonArray();
                // Authored source uses64px metal atlases; vanilla faceUV is always0..16.
                for(JsonElement coordinate:old.getAsJsonArray("uv")){double n=coordinate.getAsDouble();if(!Double.isFinite(n))throw new JsonParseException("Invalid dynamic UV");uv.add(texture>=5?n:n/4);}
                if(uv.size()!=4)throw new JsonParseException("Invalid cube UV");face.add("uv",uv);faces.add(entry.getKey(),face);
            }
            element.add("faces",faces);result.add(element);
        }
        return result;
    }
    public void resolveParents(Function<ResourceLocation,UnbakedModel> getter,IGeometryBakingContext context){body.resolveParents(getter);}
    private static int integer(JsonElement value){
        if(value==null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber())throw new JsonParseException("Integral mesh field required");
        try{return value.getAsBigDecimal().intValueExact();}catch(ArithmeticException failure){throw new JsonParseException("Invalid mesh integer",failure);}
    }
    private static Vector3f vector(JsonArray a){
        if(a==null || a.size()!=3)throw new JsonParseException("Invalid mesh vector");
        Vector3f v=new Vector3f(a.get(0).getAsFloat(),a.get(1).getAsFloat(),a.get(2).getAsFloat());
        if(!Float.isFinite(v.x) || !Float.isFinite(v.y) || !Float.isFinite(v.z))throw new JsonParseException("Nonfinite mesh vector");
        return v;
    }
    private static Matrix4f matrix(JsonArray a){
        if(a==null || a.size()!=16)throw new JsonParseException("Invalid mesh matrix");
        float[] values=new float[16];
        for(int r=0;r<4;r++)for(int c=0;c<4;c++){float v=a.get(r*4+c).getAsFloat();if(!Float.isFinite(v))throw new JsonParseException("Nonfinite mesh matrix");values[c*4+r]=v;}
        Matrix4f result=new Matrix4f().set(values);
        if(result.m03()!=0 || result.m13()!=0 || result.m23()!=0 || result.m33()!=1 || result.determinant()<=0)throw new JsonParseException("Positive affine mesh matrix required");
        return result;
    }
    record MeshVertex(Vector3f position,Vector3f normal,double u,double v) {
        MeshVertex between(MeshVertex other,double t){
            return new MeshVertex(new Vector3f(position).lerp(other.position,(float)t),
                new Vector3f(normal).lerp(other.normal,(float)t),u+(other.u-u)*t,v+(other.v-v)*t);
        }
        double coordinate(boolean vertical){return vertical?v:u;}
    }
    // Repeat inside each atlas sprite, not across neighboring stitched textures.
    // Bake-time UV-plane clipping preserves authored position, winding and interpolation.
    static void repeatQuad(SimpleBakedModel.Builder result,TextureAtlasSprite sprite,Direction direction,boolean ao,java.util.List<MeshVertex> source){
        double minU=Double.POSITIVE_INFINITY,minV=minU,maxU=Double.NEGATIVE_INFINITY,maxV=maxU;
        for(var vertex:source){minU=Math.min(minU,vertex.u);maxU=Math.max(maxU,vertex.u);minV=Math.min(minV,vertex.v);maxV=Math.max(maxV,vertex.v);}
        if(minU>=0 && maxU<=1 && minV>=0 && maxV<=1){emitPolygon(result,sprite,direction,ao,source,0,0);return;}
        if(minU < -4096 || minV < -4096 || maxU > 4096 || maxV > 4096)throw new JsonParseException("UV repeat coordinate budget exceeded");
        int firstU=(int)Math.floor(minU),lastU=Math.max(firstU,(int)Math.ceil(maxU)-1);
        int firstV=(int)Math.floor(minV),lastV=Math.max(firstV,(int)Math.ceil(maxV)-1);
        if(lastU-firstU>=16 || lastV-firstV>=16)throw new JsonParseException("UV repeat tile budget exceeded");
        for(int u=firstU;u<=lastU;u++)for(int v=firstV;v<=lastV;v++){
            var polygon=clipUv(source,false,u,true);
            polygon=clipUv(polygon,false,u+1,false);
            polygon=clipUv(polygon,true,v,true);
            polygon=clipUv(polygon,true,v+1,false);
            emitPolygon(result,sprite,direction,ao,polygon,u,v);
        }
    }
    private static java.util.List<MeshVertex> clipUv(java.util.List<MeshVertex> source,boolean vertical,double boundary,boolean lower){
        java.util.List<MeshVertex> result=new java.util.ArrayList<>(source.size()+1);
        if(source.isEmpty())return result;
        MeshVertex previous=source.get(source.size()-1);
        boolean previousInside=lower?previous.coordinate(vertical)>=boundary:previous.coordinate(vertical)<=boundary;
        for(var current:source){
            boolean inside=lower?current.coordinate(vertical)>=boundary:current.coordinate(vertical)<=boundary;
            if(inside!=previousInside && current.coordinate(vertical)!=boundary && previous.coordinate(vertical)!=boundary){
                double t=(boundary-previous.coordinate(vertical))/(current.coordinate(vertical)-previous.coordinate(vertical));
                result.add(previous.between(current,t));
            }
            if(inside)result.add(current);
            previous=current;previousInside=inside;
        }
        return result;
    }
    private static void emitPolygon(SimpleBakedModel.Builder result,TextureAtlasSprite sprite,Direction direction,boolean ao,java.util.List<MeshVertex> polygon,int tileU,int tileV){
        if(polygon.size()<3)return;
        if(polygon.size()==4){emitQuad(result,sprite,direction,ao,polygon.get(0),polygon.get(1),polygon.get(2),polygon.get(3),tileU,tileV);return;}
        for(int i=1;i+1<polygon.size();i++)emitQuad(result,sprite,direction,ao,polygon.get(0),polygon.get(i),polygon.get(i+1),polygon.get(i+1),tileU,tileV);
    }
    private static void emitQuad(SimpleBakedModel.Builder result,TextureAtlasSprite sprite,Direction direction,boolean ao,MeshVertex a,MeshVertex b,MeshVertex c,MeshVertex d,int tileU,int tileV){
        Vector3f cross=new Vector3f(b.position).sub(a.position).cross(new Vector3f(c.position).sub(a.position));
        if(cross.lengthSquared()==0)return;
        QuadBakingVertexConsumer out=new QuadBakingVertexConsumer(result::addUnculledFace);
        out.setSprite(sprite);out.setDirection(direction);out.setShade(true);out.setHasAmbientOcclusion(ao);
        for(var vertex:java.util.List.of(a,b,c,d)){
            // Only clipping roundoff is bounded here; original out-of-range UV was split.
            double u=Math.max(0,Math.min(1,vertex.u-tileU)),v=Math.max(0,Math.min(1,vertex.v-tileV));
            float atlasU=Math.max(sprite.getU0(),Math.min(sprite.getU1(),sprite.getU((float)(u*16))));
            float atlasV=Math.max(sprite.getV0(),Math.min(sprite.getV1(),sprite.getV((float)(v*16))));
            Vector3f n=new Vector3f(vertex.normal).normalize(),p=vertex.position;
            out.vertex(p.x,p.y,p.z).color(255,255,255,255).uv(atlasU,atlasV).overlayCoords(0,0).uv2(0,0).normal(n.x,n.y,n.z).endVertex();
        }
    }

    public BakedModel bake(IGeometryBakingContext context,ModelBaker baker,Function<Material,TextureAtlasSprite> sprites,ModelState state,ItemOverrides overrides,ResourceLocation location){
        ModelState effective=UnbakedGeometryHelper.composeRootTransformIntoModelState(state,context.getRootTransform());
        BakedModel base=body.bake(baker,sprites,effective,location);
        SimpleBakedModel.Builder result=new SimpleBakedModel.Builder(context.useAmbientOcclusion(),context.useBlockLight(),context.isGui3d(),context.getTransforms(),overrides).particle(base.getParticleIcon());
        for(BakedQuad quad:base.getQuads(null,null,RandomSource.create(0)))result.addUnculledFace(quad);
        for(Direction side:Direction.values())for(BakedQuad quad:base.getQuads(null,side,RandomSource.create(0)))result.addCulledFace(side,quad);
        Matrix4f rotation=new Matrix4f().translation(.5F,.5F,.5F).mul(effective.getRotation().getMatrix()).translate(-.5F,-.5F,-.5F);
        for(JsonElement element:supplement.getAsJsonArray("indexed_geometry")){
            JsonObject mesh=element.getAsJsonObject();JsonArray vertices=mesh.getAsJsonArray("vertices"),uv=mesh.getAsJsonArray("uv"),normals=mesh.getAsJsonArray("normals"),faces=mesh.getAsJsonArray("faces");
            if(vertices==null || vertices.size()>4096 || uv==null || uv.size()!=vertices.size() || faces==null || faces.size()>1024)throw new JsonParseException("Invalid modular vertex budget");
            Matrix4f local=matrix(mesh.getAsJsonArray("matrix_row_major"));
            local.m30(local.m30()/16).m31(local.m31()/16).m32(local.m32()/16);
            Matrix4f transform=new Matrix4f(rotation).mul(local);
            Matrix3f normalTransform=new Matrix3f(transform).invert().transpose();
            boolean recalculate=normals==null || normals.size()!=vertices.size();
            for(JsonElement f:faces){
                JsonObject face=f.getAsJsonObject();int first=integer(face.get("first_vertex")),count=integer(face.get("count")),texture=integer(face.get("texture"));
                if(first<0 || count!=4 || first+count>vertices.size() || texture<0 || texture>32)throw new JsonParseException("Invalid modular quad");
                String binding=supplement.getAsJsonObject("texture_binding").get("t"+texture).getAsString();
                if(binding.equals("minecraft:block/stone_bricks"))throw new JsonParseException("Brick shell belongs to native body, not static overlay");
                TextureAtlasSprite sprite=sprites.apply(new Material(TextureAtlas.LOCATION_BLOCKS,new ResourceLocation(binding)));
                Vector3f a=vector(vertices.get(first).getAsJsonArray()),b=vector(vertices.get(first+1).getAsJsonArray()),c=vector(vertices.get(first+2).getAsJsonArray());
                Vector3f geometric=new Vector3f(b).sub(a).cross(new Vector3f(c).sub(a));
                if(geometric.lengthSquared()<1e-16F)throw new JsonParseException("Degenerate modular quad");
                geometric.normalize();
                Vector3f faceNormal=new Vector3f(geometric).mul(normalTransform).normalize();
                java.util.List<MeshVertex> polygon=new java.util.ArrayList<>(4);
                for(int i=first;i<first+4;i++){
                    Vector3f p=vector(vertices.get(i).getAsJsonArray()).div(16).mulPosition(transform);
                    Vector3f n=(recalculate?new Vector3f(geometric):vector(normals.get(i).getAsJsonArray())).mul(normalTransform);
                    if(n.lengthSquared()<1e-16F)throw new JsonParseException("Invalid modular vertex normal");n.normalize();
                    JsonArray t=uv.get(i).getAsJsonArray();if(t.size()!=2)throw new JsonParseException("Invalid modular UV");
                    float u=t.get(0).getAsFloat(),v=t.get(1).getAsFloat();if(!Float.isFinite(u) || !Float.isFinite(v))throw new JsonParseException("Nonfinite modular UV");
                    polygon.add(new MeshVertex(p,n,u,v));
                }
                repeatQuad(result,sprite,Direction.getNearest(faceNormal.x,faceNormal.y,faceNormal.z),context.useAmbientOcclusion(),polygon);
            }
        }
        return context.getRenderTypeHint()==null?result.build():result.build(context.getRenderType(context.getRenderTypeHint()));
    }
}
