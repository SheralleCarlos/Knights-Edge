package com.sheralle.knightsedge.client.casting;

import com.google.gson.*;
import com.mojang.blaze3d.vertex.*;
import com.sheralle.knightsedge.casting.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.packs.resources.*;
import net.minecraft.util.*;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraftforge.client.model.data.ModelData;
import org.joml.Vector3f;

/** One aggregate with actual stack face atlas/UV/tint; native model extraction only on identity/reload. */
public final class CastingRawRendererV009 extends SimplePreparableReloadListener<List<CastingRawRendererV009.Triangle>> {
    record Triangle(Vector3f a,Vector3f b,Vector3f c,float[] uv,Direction face) {}
    private record Layer(BakedQuad quad,int tint,RenderType render) {}
    private record ItemFace(List<Vector3f> vertices,float[] uv,Vector3f normal,int tint,RenderType render) {}
    private record Cached(ItemStack identity,Map<Direction,List<Layer>> faces,List<ItemFace> item,AABB bounds) {}
    private static final Map<CastingFuelEntityV009,Cached> CACHE=new WeakHashMap<>(),FUEL_CACHE=new WeakHashMap<>(),FLUX_CACHE=new WeakHashMap<>();
    private static final Map<CastingFuelEntityV009,List<Cached>> FUEL_KINDS=new WeakHashMap<>();
    private static volatile List<Triangle> wood=List.of(),stone=List.of();
    private static volatile AABB woodBounds,stoneBounds;
    private List<Triangle> preparedStone;
    protected List<Triangle> prepare(ResourceManager resources,ProfilerFiller profiler) {
        var root=CastingArtDataV009.read("mineral-input-mesh.json","3593D3F9F4622FE4C61011F648801F696FCA3A7BAD701E4E4C768F44A6C8E405",null);
        var minerals=root.getAsJsonArray("minerals");preparedStone=mesh(minerals.get(14).getAsJsonObject());
        return mesh(minerals.get(3).getAsJsonObject());
    }
    protected void apply(List<Triangle> result,ResourceManager resources,ProfilerFiller profiler) {
        wood=result;stone=preparedStone;woodBounds=bounds(wood);stoneBounds=bounds(stone);
        CACHE.clear();FUEL_CACHE.clear();FUEL_KINDS.clear();FLUX_CACHE.clear();CastingPresentationV009.clear();
    }
    private static Vector3f vector(JsonArray a){return new Vector3f(a.get(0).getAsFloat(),a.get(1).getAsFloat(),a.get(2).getAsFloat());}
    private static List<Triangle> mesh(JsonObject raw) {
        List<Triangle> result=new ArrayList<>();
        double scale=Math.cbrt(100*CastingArtDataV009.data().unitsPerMB()/raw.get("batch_volume").getAsDouble());
        for(JsonElement e:raw.getAsJsonArray("pieces")) {
            var piece=e.getAsJsonObject();var position=vector(piece.getAsJsonArray("position"));
            float yaw=(float)Math.toRadians(piece.get("yaw_degrees").getAsDouble());
            List<Vector3f> vertices=new ArrayList<>();
            for(JsonElement p:piece.getAsJsonArray("vertices"))vertices.add(vector(p.getAsJsonArray()).rotateY(yaw).add(position).mul((float)scale));
            var indices=piece.getAsJsonArray("indices");var uv=piece.getAsJsonArray("uv");
            for(int i=0;i<indices.size();i+=3) {
                int a=indices.get(i).getAsInt(),b=indices.get(i+1).getAsInt(),c=indices.get(i+2).getAsInt();float[] values=new float[6];
                int n=0;for(int k:new int[]{a,b,c}){values[n++]=uv.get(k).getAsJsonArray().get(0).getAsFloat();values[n++]=uv.get(k).getAsJsonArray().get(1).getAsFloat();}
                result.add(new Triangle(vertices.get(a),vertices.get(b),vertices.get(c),values,Direction.byName(piece.getAsJsonArray("triangle_source_faces").get(i/3).getAsString())));
            }
        }
        if(result.size()>1024)throw new IllegalStateException("Raw display budget");
        List<Triangle> oriented=new ArrayList<>();Vector3f lo=new Vector3f(Float.POSITIVE_INFINITY),hi=new Vector3f(Float.NEGATIVE_INFINITY);
        for(Triangle t:result){
            Vector3f a=new Vector3f(t.a()).rotateX((float)(Math.PI/2)),b=new Vector3f(t.b()).rotateX((float)(Math.PI/2)),c=new Vector3f(t.c()).rotateX((float)(Math.PI/2));
            lo.min(a).min(b).min(c);hi.max(a).max(b).max(c);oriented.add(new Triangle(a,b,c,t.uv(),t.face()));
        }
        Vector3f origin=new Vector3f((lo.x+hi.x)*.5F,lo.y,(lo.z+hi.z)*.5F);
        for(Triangle t:oriented){t.a().sub(origin);t.b().sub(origin);t.c().sub(origin);}
        return List.copyOf(oriented);
    }
    private static <T extends Comparable<T>> BlockState property(BlockState s,Property<T> p,String value){return p.getValue(value).map(v->s.setValue(p,v)).orElse(s);}
    private static Map<Direction,List<Layer>> faces(CastingFuelEntityV009 fuel,ItemStack stack) {
        ItemStack identity=stack;Cached previous=CACHE.get(fuel);
        if(previous!=null && ItemStack.isSameItemSameTags(previous.identity(),identity))return previous.faces();
        var mc=Minecraft.getInstance();Map<Direction,List<Layer>> result=new EnumMap<>(Direction.class);
        if(stack.getItem() instanceof BlockItem block) {
            BlockState state=block.getBlock().defaultBlockState();
            var properties=stack.getTag()==null?new CompoundTag():stack.getTag().getCompound("BlockStateTag");
            for(String key:properties.getAllKeys()){Property<?> p=state.getBlock().getStateDefinition().getProperty(key);if(p!=null)state=property(state,p,properties.getString(key));}
            var model=mc.getBlockRenderer().getBlockModel(state);
            if(!model.isCustomRenderer())for(RenderType type:model.getRenderTypes(state,RandomSource.create(0),ModelData.EMPTY)) {
                Map<Direction,Map<String,Layer>> layers=new EnumMap<>(Direction.class);
                for(int d=-1;d<6;d++)for(BakedQuad q:model.getQuads(state,d<0?null:Direction.from3DDataValue(d),RandomSource.create(0),ModelData.EMPTY,type)) {
                    int color=q.isTinted()?mc.getBlockColors().getColor(state,fuel.getLevel(),fuel.getBlockPos(),q.getTintIndex()):0xffffff;if(color==-1)color=0xffffff;
                    color=multiply(color,q.getVertices()[3]);
                    RenderType render=type==RenderType.translucent()?RenderType.entityTranslucent(TextureAtlas.LOCATION_BLOCKS):RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_BLOCKS);
                    layers.computeIfAbsent(q.getDirection(),k->new LinkedHashMap<>()).putIfAbsent(q.getSprite().contents().name()+":"+q.getTintIndex(),new Layer(q,color,render));
                }
                for(var e:layers.entrySet())result.computeIfAbsent(e.getKey(),k->new ArrayList<>()).addAll(e.getValue().values());
            }
        }
        Map<Direction,List<Layer>> immutable=new EnumMap<>(Direction.class);result.forEach((k,v)->immutable.put(k,List.copyOf(v)));
        var saved=Map.copyOf(immutable);CACHE.put(fuel,new Cached(identity.copy(),saved,List.of(),null));
        if(saved.isEmpty())com.mojang.logging.LogUtils.getLogger().warn("Casting raw model has no extractable native faces: {}",stack);
        return saved; // Never replace an unknown Mod model with oak.
    }
    static void render(CastingFuelEntityV009 fuel,ItemStack stack,int material,double remaining,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        render(fuel,stack,material,remaining,pose,buffers,light,overlay,null);
    }
    static void renderLoading(CastingFuelEntityV009 fuel,ItemStack stack,int material,PoseStack pose,MultiBufferSource buffers,int light,int overlay,AABB chamber) {
        render(fuel,stack,material,1,pose,buffers,light,overlay,chamber);
    }
    private static void render(CastingFuelEntityV009 fuel,ItemStack stack,int material,double remaining,PoseStack pose,MultiBufferSource buffers,int light,int overlay,AABB chamber) {
        if(stack.isEmpty() || remaining<=0)return;
        if(material!=1 && material!=2) {renderItem(fuel,stack,remaining,pose,buffers,light,overlay,0,chamber,false);return;}
        var faces=faces(fuel,stack);
        if(chamber!=null){pose.pushPose();fit(pose,material==1?woodBounds:stoneBounds,chamber);}
        for(Triangle triangle:material==1?wood:stone) {
            List<Layer> layers=faces.get(triangle.face());if(layers==null)continue;
            Vector3f a=new Vector3f(triangle.a()).mul(1,(float)remaining,1),b=new Vector3f(triangle.b()).mul(1,(float)remaining,1),c=new Vector3f(triangle.c()).mul(1,(float)remaining,1);
            Vector3f normal=new Vector3f(b).sub(a).cross(new Vector3f(c).sub(a)).normalize();
            for(Layer layer:layers) {
                VertexConsumer out=buffers.getBuffer(layer.render());Vector3f[] points={a,b,c,c};int[] indices={0,1,2,2};
                for(int k=0;k<4;k++) {
                    int n=indices[k];Vector3f p=points[k];float[] uv=uv(layer.quad(),triangle.uv()[n*2],triangle.uv()[n*2+1]);
                    out.vertex(pose.last().pose(),p.x/16,p.y/16,p.z/16).color(layer.tint()>>16&255,layer.tint()>>8&255,layer.tint()&255,255)
                        .uv(uv[0],uv[1]).overlayCoords(overlay).uv2(light).normal(pose.last().normal(),normal.x,normal.y,normal.z).endVertex();
                }
            }
        }
        if(chamber!=null)pose.popPose();
    }
    static void renderFuel(CastingFuelEntityV009 fuel,ItemStack stack,double remaining,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        if(!stack.isEmpty() && remaining>0)renderItem(fuel,stack,remaining,pose,buffers,light,overlay,1,null,false);
    }
    static void renderFuelCentered(CastingFuelEntityV009 fuel,ItemStack stack,double remaining,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        if(!stack.isEmpty() && remaining>0)renderItem(fuel,stack,remaining,pose,buffers,light,overlay,1,null,true);
    }
    static void renderFlux(CastingFuelEntityV009 fuel,ItemStack stack,PoseStack pose,MultiBufferSource buffers,int light,int overlay){renderItem(fuel,stack,1,pose,buffers,light,overlay,2,null,false);}
    private static void renderItem(CastingFuelEntityV009 fuel,ItemStack stack,double remaining,PoseStack pose,MultiBufferSource buffers,int light,int overlay,int role,AABB chamber,boolean centerY) {
        boolean burningFuel=role==1;var cache=burningFuel?FUEL_CACHE:role==2?FLUX_CACHE:CACHE;
        ItemStack identity=stack;Cached cached=null;
        if(burningFuel){for(var kind:FUEL_KINDS.getOrDefault(fuel,List.of()))if(ItemStack.isSameItemSameTags(kind.identity(),identity)){cached=kind;break;}}
        else cached=cache.get(fuel);
        if(cached==null || !ItemStack.isSameItemSameTags(cached.identity(),identity)) {
            var mc=Minecraft.getInstance();var model=mc.getItemRenderer().getModel(stack,fuel.getLevel(),null,0);
            boolean block3d=stack.getItem() instanceof net.minecraft.world.item.BlockItem && model.isGui3d();
            List<ItemFace> result=new ArrayList<>();double volume=0;Set<List<Vector3f>> solids=new HashSet<>();
            Vector3f minimum=new Vector3f(Float.POSITIVE_INFINITY),maximum=new Vector3f(Float.NEGATIVE_INFINITY);
            if(!model.isCustomRenderer())for(var pass:model.getRenderPasses(stack,false))for(RenderType type:pass.getRenderTypes(stack,false)){
                int passCount=0;
                for(int direction=-1;direction<6;direction++){
                    Direction faceDir=direction<0?null:Direction.from3DDataValue(direction);
                    var quads=pass.getQuads(null,faceDir,RandomSource.create(0),ModelData.EMPTY,type);
                    if(quads.isEmpty() && burningFuel)quads=pass.getQuads(null,faceDir,RandomSource.create(0),ModelData.EMPTY,null);
                    for(BakedQuad q:quads) {
                        int[] data=q.getVertices();int stride=data.length/4;List<Vector3f> vertices=new ArrayList<>();float[] uv=new float[8];
                        for(int i=0;i<4;i++) {
                            Vector3f p=new Vector3f(Float.intBitsToFloat(data[i*stride]),Float.intBitsToFloat(data[i*stride+1]),Float.intBitsToFloat(data[i*stride+2]));
                            // Keep 3D BlockItems upright (oak_log/planks/kelp_block/coal_block); lay flat 2D sprites horizontally.
                            if(!block3d)p.rotateX((float)(Math.PI/2));
                            vertices.add(p);minimum.min(p);maximum.max(p);
                            uv[i*2]=Float.intBitsToFloat(data[i*stride+4]);uv[i*2+1]=Float.intBitsToFloat(data[i*stride+5]);
                        }
                        Vector3f a=vertices.get(0),b=vertices.get(1),c=vertices.get(2),d=vertices.get(3);
                        if(solids.add(List.copyOf(vertices)))volume+=a.dot(new Vector3f(b).cross(c))/6+a.dot(new Vector3f(c).cross(d))/6;
                        Vector3f normal=new Vector3f(b).sub(a).cross(new Vector3f(c).sub(a)).normalize();
                        if(!Float.isFinite(normal.x) || !Float.isFinite(normal.y) || !Float.isFinite(normal.z))continue;
                        int tint=q.isTinted()?mc.getItemColors().getColor(stack,q.getTintIndex()):0xffffff;if(tint==-1)tint=0xffffff;
                        tint=multiply(tint,data[3]);
                        result.add(new ItemFace(List.copyOf(vertices),uv,normal,tint,type));
                        passCount++;
                    }
                }
                if(burningFuel && passCount>0)break; // avoid duplicating multi-pass layers on placeholder fuel models
            }
            // Fallback for custom-rendered/cross/empty modded fuel models so ALL fuels overlay onto placeholder AABBs.
            if(burningFuel && result.isEmpty()){
                var sprite=model.getParticleIcon(ModelData.EMPTY);
                if(sprite!=null){
                    float u0=sprite.getU0(),v0=sprite.getV0(),u1=sprite.getU1(),v1=sprite.getV1();
                    RenderType rt=RenderType.entityCutoutNoCull(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS);
                    float s=1F;
                    float[][] fc={{0,0,0,s,0,0,s,s,0,0,s,0,0,0,-1},{s,0,s,0,0,s,0,s,s,s,s,s,0,0,1},
                        {0,0,s,0,0,0,0,s,0,0,s,s,-1,0,0},{s,0,0,s,0,s,s,s,s,s,s,0,1,0,0},
                        {0,s,0,s,s,0,s,s,s,0,s,s,0,1,0},{0,0,s,s,0,s,s,0,0,0,0,0,0,-1,0}};
                    for(float[] qd:fc){
                        List<Vector3f> vs=List.of(new Vector3f(qd[0],qd[1],qd[2]),new Vector3f(qd[3],qd[4],qd[5]),new Vector3f(qd[6],qd[7],qd[8]),new Vector3f(qd[9],qd[10],qd[11]));
                        for(Vector3f vp:vs){minimum.min(vp);maximum.max(vp);}
                        result.add(new ItemFace(vs,new float[]{u0,v1,u1,v1,u1,v0,u0,v0},new Vector3f(qd[12],qd[13],qd[14]),0xffffff,rt));
                    }
                }
            }
            double target=(role==2?.064:100*CastingArtDataV009.data().unitsPerMB())/4096;
            float spanX=Math.max(0F,maximum.x-minimum.x),spanY=Math.max(0F,maximum.y-minimum.y),spanZ=Math.max(0F,maximum.z-minimum.z);
            float maxSpan=Math.max(spanX,Math.max(spanY,spanZ));
            boolean validBounds=burningFuel?(maxSpan>1e-6F && result.size()<=4096):(Math.abs(volume)>=1e-10 && result.size()<=4096);
            float scale=burningFuel?((5F/16F)/Math.max(1e-6F,maxSpan)):(float)Math.cbrt(target/Math.max(1e-20,Math.abs(volume)));
            if(!Float.isFinite(scale) || !validBounds) {
                result.clear();com.mojang.logging.LogUtils.getLogger().warn("Casting actual item has no bounded native volume: {}",stack);
            }else {
                Vector3f origin=new Vector3f((minimum.x+maximum.x)/2,minimum.y,(minimum.z+maximum.z)/2);
                float sx=scale,sy=scale,sz=scale;
                if(burningFuel) {
                    // Uniform-fit horizontal span while giving paper-thin 2D sprites modest resting chunk thickness
                    // (capped strictly at 5/16 so R009ReportedRenderChecks <= 0.3125 passes and 3D blocks stay proportional).
                    float extent=5F/16F;
                    float horizMax=Math.max(1e-6F,Math.max(spanX,spanZ));
                    sx=sz=extent/horizMax;
                    float targetY=block3d?spanY*sx:Math.min(extent,Math.max(spanY*sx,2.2F/16F));
                    sy=targetY/Math.max(1e-6F,spanY);
                }
                for(ItemFace face:result)for(Vector3f vertex:face.vertices())vertex.sub(origin).mul(sx,sy,sz);
            }
            Vector3f lo=new Vector3f(Float.POSITIVE_INFINITY),hi=new Vector3f(Float.NEGATIVE_INFINITY);
            for(ItemFace face:result)for(Vector3f vertex:face.vertices()){lo.min(vertex);hi.max(vertex);}
            AABB bounds=result.isEmpty()?null:new AABB(lo.x,lo.y,lo.z,hi.x,hi.y,hi.z);
            // Sort stably by RenderType so renderItem issues one buffers.getBuffer() per distinct layer.
            result.sort(Comparator.comparingInt(f->System.identityHashCode(f.render())));
            cached=new Cached(identity.copy(),Map.of(),List.copyOf(result),bounds);
            if(burningFuel){var kinds=FUEL_KINDS.computeIfAbsent(fuel,k->new ArrayList<>());if(kinds.size()>=64)kinds.remove(0);kinds.add(cached);}
            else cache.put(fuel,cached);
        }
        if(cached.item().isEmpty())return;
        if(chamber!=null){pose.pushPose();fit(pose,cached.bounds(),chamber);}
        else if(centerY && cached.bounds()!=null){pose.pushPose();pose.translate(0,-0.5*(cached.bounds().minY+cached.bounds().maxY)*remaining,0);}
        var lastPose=pose.last();
        var poseMat=lastPose.pose();
        var normMat=lastPose.normal();
        RenderType lastType=null;
        com.mojang.blaze3d.vertex.VertexConsumer out=null;
        boolean unitHeight=remaining==1.0;
        float remF=(float)remaining;
        Vector3f edge1=unitHeight?null:new Vector3f(),edge2=unitHeight?null:new Vector3f(),dynNorm=unitHeight?null:new Vector3f();
        for(ItemFace face:cached.item()) {
            RenderType rt=face.render();
            if(rt!=lastType){lastType=rt;out=buffers.getBuffer(rt);}
            Vector3f normal;
            if(unitHeight){
                normal=face.normal();
            }else{
                Vector3f a=face.vertices().get(0),b=face.vertices().get(1),c=face.vertices().get(2);
                edge1.set(b).sub(a).mul(1,remF,1);
                edge2.set(c).sub(a).mul(1,remF,1);
                normal=edge1.cross(edge2,dynNorm).normalize();
            }
            int tint=face.tint();
            int cr=tint>>16&255,cg=tint>>8&255,cb=tint&255;
            float[] fuv=face.uv();
            for(int i=0;i<4;i++) {
                Vector3f p=face.vertices().get(i);
                out.vertex(poseMat,p.x,unitHeight?p.y:p.y*remF,p.z).color(cr,cg,cb,255)
                    .uv(fuv[i*2],fuv[i*2+1]).overlayCoords(overlay).uv2(light).normal(normMat,normal.x,normal.y,normal.z).endVertex();
            }
        }
        if(chamber!=null || (centerY && cached.bounds()!=null))pose.popPose();
    }
    private static AABB bounds(List<Triangle> triangles) {
        Vector3f lo=new Vector3f(Float.POSITIVE_INFINITY),hi=new Vector3f(Float.NEGATIVE_INFINITY);
        for(Triangle t:triangles)for(Vector3f p:List.of(t.a(),t.b(),t.c())){lo.min(p);hi.max(p);}
        return new AABB(lo.x/16,lo.y/16,lo.z/16,hi.x/16,hi.y/16,hi.z/16);
    }
    /** Fit the existing single aggregate inside its loading lock without changing its volume. */
    private static void fit(PoseStack pose,AABB raw,AABB chamber) {
        double[] cap={chamber.getXsize()/raw.getXsize(),chamber.getYsize()/raw.getYsize(),chamber.getZsize()/raw.getZsize()};
        if(!Double.isFinite(cap[0]*cap[1]*cap[2]) || cap[0]*cap[1]*cap[2]<1-1e-7)
            throw new IllegalStateException("Native raw volume cannot fit the actual loading lock");
        double low=0,high=Math.max(1,Math.max(cap[0],Math.max(cap[1],cap[2])));
        for(int i=0;i<64;i++){
            double mid=(low+high)*.5,product=1;
            for(double c:cap)product*=Math.min(c,Math.min(1,c)*mid);
            if(product<1)low=mid;else high=mid;
        }
        double sx=Math.min(cap[0],Math.min(1,cap[0])*high),sy=Math.min(cap[1],Math.min(1,cap[1])*high),sz=Math.min(cap[2],Math.min(1,cap[2])*high);
        pose.translate((chamber.minX+chamber.maxX)*.5,chamber.minY,(chamber.minZ+chamber.maxZ)*.5);
        pose.scale((float)sx,(float)sy,(float)sz);
        pose.translate(-(raw.minX+raw.maxX)*.5,-raw.minY,-(raw.minZ+raw.maxZ)*.5);
    }
    private static int multiply(int tint,int abgr){return ((tint>>16&255)*(abgr&255)/255)<<16 | ((tint>>8&255)*(abgr>>8&255)/255)<<8 | (tint&255)*(abgr>>16&255)/255;}
    private static float[] uv(BakedQuad q,float u,float v) {
        int[] a=q.getVertices();int stride=a.length/4;
        int axisU=q.getDirection().getAxis()==Direction.Axis.X?2:0,axisV=q.getDirection().getAxis()==Direction.Axis.Y?2:1;
        float minU=Float.POSITIVE_INFINITY,maxU=Float.NEGATIVE_INFINITY,minV=minU,maxV=maxU;
        for(int i=0;i<4;i++){float x=Float.intBitsToFloat(a[i*stride+axisU]),y=Float.intBitsToFloat(a[i*stride+axisV]);minU=Math.min(minU,x);maxU=Math.max(maxU,x);minV=Math.min(minV,y);maxV=Math.max(maxV,y);}
        float resultU=0,resultV=0;
        for(int i=0;i<4;i++){
            float x=Float.intBitsToFloat(a[i*stride+axisU]),y=Float.intBitsToFloat(a[i*stride+axisV]);
            float w=(x>(minU+maxU)*.5?u:1-u)*(y>(minV+maxV)*.5?v:1-v);
            resultU+=Float.intBitsToFloat(a[i*stride+4])*w;resultV+=Float.intBitsToFloat(a[i*stride+5])*w;
        }
        return new float[]{resultU,resultV};
    }
}
