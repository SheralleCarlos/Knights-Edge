package com.sheralle.knightsedge.client.casting;

import com.mojang.blaze3d.vertex.*;
import java.lang.invoke.*;
import java.util.*;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.joml.Matrix3f;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/** Optional Sodium API batching. All geometry remains in the normal engine buffer/shader pipeline. */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid="knights_edge",value=net.minecraftforge.api.distmarker.Dist.CLIENT)
public final class CastingQuadBatchV009 {
    private static final int STRIDE=36,QUADS_PER_BATCH=64;
    private static final class OptionalApi {static final Api VALUE=Api.find();}
    // Identity keys belong to the current baked bank. No world, item, NBT, light or Pose is cached.
    private static final Map<List<BakedQuad>,Prepared> PREPARED=new IdentityHashMap<>();
    private static Object bankIdentity;
    private static void clearNow(){PREPARED.clear();bankIdentity=null;}
    static void clear(){var mc=net.minecraft.client.Minecraft.getInstance();if(mc!=null&&!mc.isSameThread())mc.execute(CastingQuadBatchV009::clearNow);else clearNow();}
    @net.minecraftforge.eventbus.api.SubscribeEvent public static void unloaded(net.minecraftforge.event.level.LevelEvent.Unload event){if(event.getLevel().isClientSide())clear();}
    private record Position(int x,int y,int z){}
    private static final class Prepared {
        final float[] positions,normals,transformedPositions;final int[] data,transformedNormals;
        final TextureAtlasSprite[] sprites;
        Prepared(List<BakedQuad> quads){
            Map<Position,Integer> points=new HashMap<>();Map<Integer,Integer> directions=new HashMap<>();
            List<Position> unique=new ArrayList<>();List<Integer> uniqueNormals=new ArrayList<>();
            Set<TextureAtlasSprite> spriteSet=Collections.newSetFromMap(new IdentityHashMap<>());
            data=new int[quads.size()*4*6];int out=0;
            for(var quad:quads){spriteSet.add(quad.getSprite());int[] v=quad.getVertices();int stride=v.length/4;
                for(int i=0;i<4;i++){int at=i*stride;var p=new Position(v[at],v[at+1],v[at+2]);
                    int point=points.computeIfAbsent(p,key->{unique.add(key);return unique.size()-1;});
                    int packed=v[at+7]&0xffffff;
                    // Reserve the high byte for a direction fallback with exact +/-1 components.
                    if(packed==0)packed=(quad.getDirection().ordinal()+1)<<24;
                    int direction=directions.computeIfAbsent(packed,key->{uniqueNormals.add(key);return uniqueNormals.size()-1;});
                    data[out++]=point*3;data[out++]=direction;data[out++]=v[at+3];data[out++]=v[at+4];data[out++]=v[at+5];data[out++]=v[at+6];
                }
            }
            positions=new float[unique.size()*3];int at=0;for(var p:unique){positions[at++]=Float.intBitsToFloat(p.x());positions[at++]=Float.intBitsToFloat(p.y());positions[at++]=Float.intBitsToFloat(p.z());}
            normals=new float[uniqueNormals.size()*3];at=0;for(int packed:uniqueNormals){
                if((packed>>>24)!=0){var face=net.minecraft.core.Direction.values()[(packed>>>24)-1];normals[at++]=face.getStepX();normals[at++]=face.getStepY();normals[at++]=face.getStepZ();}
                else {normals[at++]=(byte)packed*.007874016f;normals[at++]=(byte)(packed>>>8)*.007874016f;normals[at++]=(byte)(packed>>>16)*.007874016f;}
            }
            transformedPositions=new float[positions.length];transformedNormals=new int[uniqueNormals.size()];sprites=spriteSet.toArray(TextureAtlasSprite[]::new);
        }
        void transform(PoseStack.Pose pose){var m=pose.pose();for(int at=0;at<positions.length;at+=3){float x=positions[at],y=positions[at+1],z=positions[at+2];
            transformedPositions[at]=m.m00()*x+(m.m10()*y+(m.m20()*z+m.m30()));
            transformedPositions[at+1]=m.m01()*x+(m.m11()*y+(m.m21()*z+m.m31()));
            transformedPositions[at+2]=m.m02()*x+(m.m12()*y+(m.m22()*z+m.m32()));
        }for(int at=0;at<normals.length;at+=3)transformedNormals[at/3]=normal(pose.normal(),normals[at],normals[at+1],normals[at+2]);}
        void emit(long start,int first,int count,int light,int overlay){long dest=start;for(int i=first;i<first+count;i++,dest+=STRIDE){int at=i*6,p=data[at];
            MemoryUtil.memPutFloat(dest,transformedPositions[p]);MemoryUtil.memPutFloat(dest+4,transformedPositions[p+1]);MemoryUtil.memPutFloat(dest+8,transformedPositions[p+2]);
            MemoryUtil.memPutInt(dest+12,data[at+2]);MemoryUtil.memPutInt(dest+16,data[at+3]);MemoryUtil.memPutInt(dest+20,data[at+4]);MemoryUtil.memPutInt(dest+24,overlay);
            int baked=data[at+5];MemoryUtil.memPutInt(dest+28,baked==0?light:Math.max(baked&255,light&255)|(Math.max((baked>>>16)&255,(light>>>16)&255)<<16));MemoryUtil.memPutInt(dest+32,transformedNormals[data[at+1]]);
        }}
    }
    private record Api(MethodHandle writer,MethodHandle push,MethodHandle sprite) {
        static Api find(){
            try {
                var lookup=MethodHandles.publicLookup();
                Class<?> writer=Class.forName("net.caffeinemc.mods.sodium.api.vertex.buffer.VertexBufferWriter");
                Class<?> format=Class.forName("net.caffeinemc.mods.sodium.api.vertex.format.VertexFormatDescription");
                Class<?> model=Class.forName("net.caffeinemc.mods.sodium.api.vertex.format.common.ModelVertex");
                if(model.getField("STRIDE").getInt(null)!=STRIDE)return null;
                Object description=model.getField("FORMAT").get(null);
                var get=lookup.findStatic(writer,"tryOf",MethodType.methodType(writer,VertexConsumer.class)).asType(MethodType.methodType(Object.class,VertexConsumer.class));
                var push=lookup.findVirtual(writer,"push",MethodType.methodType(void.class,MemoryStack.class,long.class,int.class,format))
                    .asType(MethodType.methodType(void.class,Object.class,MemoryStack.class,long.class,int.class,Object.class));
                push=MethodHandles.insertArguments(push,4,description);
                var sprite=lookup.findStatic(Class.forName("me.jellysquid.mods.sodium.client.render.texture.SpriteUtil"),"markSpriteActive",MethodType.methodType(void.class,TextureAtlasSprite.class));
                return new Api(get,push,sprite);
            }catch(ReflectiveOperationException|LinkageError unavailable){return null;}
        }
    }
    static void draw(VertexConsumer out,PoseStack.Pose pose,List<BakedQuad> quads,int light,int overlay){
        if(quads.isEmpty())return;
        Api api=OptionalApi.VALUE;Object writer=null;
        if(api!=null)try{writer=(Object)api.writer.invokeExact(out);}catch(Throwable unavailable){/* Unsupported consumer keeps its native bulk path. */}
        if(writer==null){for(var quad:quads)out.putBulkData(pose,quad,1,1,1,light,overlay);return;}
        Object bank=net.minecraft.client.Minecraft.getInstance().getModelManager().getModel(CastingFurnaceModelsV009.BANK);
        if(bankIdentity!=bank){PREPARED.clear();bankIdentity=bank;}
        Prepared prepared=PREPARED.computeIfAbsent(quads,Prepared::new);prepared.transform(pose);
        try(var stack=MemoryStack.stackPush()){
            for(var sprite:prepared.sprites)api.sprite.invokeExact(sprite);
            long start=stack.nmalloc(16,QUADS_PER_BATCH*4*STRIDE);int total=quads.size()*4;
            for(int first=0;first<total;first+=QUADS_PER_BATCH*4){int count=Math.min(QUADS_PER_BATCH*4,total-first);prepared.emit(start,first,count,light,overlay);api.push.invokeExact(writer,stack,start,count);}
        }catch(Throwable failure){throw new IllegalStateException("Casting vertex batch submission failed",failure);}
    }
    private static int normal(Matrix3f m,float x,float y,float z){
        return pack(m.m00()*x+(m.m10()*y+m.m20()*z))|(pack(m.m01()*x+(m.m11()*y+m.m21()*z))<<8)|(pack(m.m02()*x+(m.m12()*y+m.m22()*z))<<16);
    }
    private static int pack(float value){return (int)(Math.max(-1,Math.min(1,value))*127)&255;}
    private CastingQuadBatchV009(){}
}
