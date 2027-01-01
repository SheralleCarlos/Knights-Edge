package com.sheralle.knightsedge.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.KnightsEdge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.opengl.GL11;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.*;

/** Remaps actual final draw vertices to a white material; never substitutes proxy geometry. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, value = Dist.CLIENT)
public final class StanceSilhouette {
    private static AbstractClientPlayer current;
    private static boolean warned;
    private static final LinkedHashMap<ResourceLocation, Mask> MASKS = new LinkedHashMap<>();
    private static final long MAX_MASK_PIXELS = 16_777_216L;
    private static long maskPixels;
    private StanceSilhouette() { }
    static AbstractClientPlayer currentPlayer() { return current; }
    static void renderItems(net.minecraft.world.entity.player.Player player, float partial,
                            MultiBufferSource buffers, java.util.function.Consumer<MultiBufferSource> draw) {
        float pulse = StanceChargeEffects.silhouetteBrightness(player, partial);
        if (pulse < 0) {
            draw.accept(buffers);
            return;
        }
        draw.accept(new Capture(buffers, pulse));
    }
    static void clearMasks() {
        var manager=Minecraft.getInstance().getTextureManager();
        for(Mask mask:MASKS.values())manager.release(mask.location);
        MASKS.clear();
        maskPixels = 0;
        StanceSurfaceRenderTypes.clear();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void render(RenderPlayerEvent.Pre event) {
        if (current != null || !(event.getEntity() instanceof AbstractClientPlayer player)
                || !(event.getRenderer().getModel() instanceof SuppliedSpearPlayerModel)) return;
        float pulse = StanceChargeEffects.silhouetteBrightness(player,event.getPartialTick());
        if (pulse < 0 && StanceFlexClientActions.poseThirdPerson(player,event.getPartialTick()) == null) return;
        // Keep the engine's buffer scheduling (including Oculus); never flush another renderer's buffers.
        event.setCanceled(true);
        Capture capture = new Capture(event.getMultiBufferSource(), pulse);
        current = player;
        event.getPoseStack().pushPose();
        try {
            var flex=StanceFlexClientActions.poseThirdPerson(player,event.getPartialTick());
            if(flex!=null){
                var offset=event.getRenderer().getRenderOffset(player,event.getPartialTick());
                event.getPoseStack().translate(-offset.x*flex.weight(),-offset.y*flex.weight(),-offset.z*flex.weight());
            }
            event.getRenderer().render(player,player.getYRot(),event.getPartialTick(),event.getPoseStack(),capture,event.getPackedLight());
        } finally {
            event.getPoseStack().popPose();
            current = null;
            if (event.getRenderer().getModel() instanceof SuppliedSpearPlayerModel model) model.restoreSuppliedPose();
        }
    }

    private static ResourceLocation texture(RenderType type) {
        try {
            Object state = null;
            for (Field f : type.getClass().getDeclaredFields()) if (f.getType() == RenderType.CompositeState.class) {
                f.setAccessible(true); state = f.get(type); break;
            }
            if (state == null) return null;
            Object texture = null;
            for (Field f : RenderType.CompositeState.class.getDeclaredFields()) if (f.getType() == RenderStateShard.EmptyTextureStateShard.class) {
                f.setAccessible(true); texture = f.get(state); break;
            }
            if (texture == null) return null;
            for (Method method : RenderStateShard.EmptyTextureStateShard.class.getDeclaredMethods()) {
                if (method.getParameterCount() == 0 && method.getReturnType() == Optional.class) {
                    method.setAccessible(true);
                    Object value = ((Optional<?>)method.invoke(texture)).orElse(null);
                    return value instanceof ResourceLocation location ? location : null;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException exception) {
            if (!warned) { warned=true; LogUtils.getLogger().warn("Stance surface capture unavailable for custom material",exception); }
        }
        return null;
    }
    private static RenderType material(RenderType type) {
        for (int depth=0; depth<8; depth++) {
            String name=type.getClass().getName();
            if (!name.equals("net.irisshaders.iris.layer.InnerWrappedRenderType")
                    && !name.equals("net.irisshaders.iris.layer.OuterWrappedRenderType")) break;
            try {
                Object nested=type.getClass().getMethod("unwrap").invoke(type);
                if (!(nested instanceof RenderType next) || next==type) break;
                type=next;
            } catch (ReflectiveOperationException error) { break; }
        }
        return type;
    }
    private static String name(RenderType type) {
        try {
            for (Field field : RenderStateShard.class.getDeclaredFields()) {
                if (field.getType()==String.class && !Modifier.isStatic(field.getModifiers())) {
                    field.setAccessible(true); return (String)field.get(type);
                }
            }
        } catch (ReflectiveOperationException ignored) { }
        return "";
    }
    private static boolean supported(RenderType type) {
        if (type.mode() != VertexFormat.Mode.QUADS) return false;
        try {
            for (Field field : RenderStateShard.class.getDeclaredFields()) {
                if (field.getType() == String.class && !Modifier.isStatic(field.getModifiers())) {
                    field.setAccessible(true); String name=(String)field.get(type);
                    return !name.contains("glint") && !name.startsWith("text") && !name.contains("outline")
                            && !name.contains("shadow") && !name.contains("eyes");
                }
            }
        } catch (ReflectiveOperationException error) { return false; }
        return false;
    }

    private static Mask mask(ResourceLocation source) {
        var manager=Minecraft.getInstance().getTextureManager();
        int sourceId=manager.getTexture(source).getId();
        Mask old=MASKS.get(source);
        if (old != null && old.sourceId == sourceId) return old;
        int active=GlStateManager._getActiveTexture();
        int binding=GlStateManager._getInteger(GL11.GL_TEXTURE_BINDING_2D);
        int[] stores={GL11.GL_PACK_ALIGNMENT,GL11.GL_PACK_ROW_LENGTH,GL11.GL_PACK_SKIP_ROWS,GL11.GL_PACK_SKIP_PIXELS,
                GL11.GL_UNPACK_ALIGNMENT,GL11.GL_UNPACK_ROW_LENGTH,GL11.GL_UNPACK_SKIP_ROWS,GL11.GL_UNPACK_SKIP_PIXELS};
        int[] previous=new int[stores.length];
        for(int i=0;i<stores.length;i++)previous[i]=GlStateManager._getInteger(stores[i]);
        NativeImage image=null;
        try {
            GlStateManager._bindTexture(sourceId);
            int width=GlStateManager._getTexLevelParameter(GL11.GL_TEXTURE_2D,0,GL11.GL_TEXTURE_WIDTH);
            int height=GlStateManager._getTexLevelParameter(GL11.GL_TEXTURE_2D,0,GL11.GL_TEXTURE_HEIGHT);
            long pixels = (long) width * height;
            if(width<1 || height<1 || pixels>MAX_MASK_PIXELS) return null;
            long nextPixels=maskPixels-(old==null?0:old.pixels)+pixels;
            if((old==null && MASKS.size()>=16) || nextPixels>MAX_MASK_PIXELS) return null;
            image=new NativeImage(width,height,false);
            image.downloadTexture(0,false);
            BitSet opaque=new BitSet(width*height);
            for(int y=0;y<height;y++) for(int x=0;x<width;x++) {
                int alpha=image.getPixelRGBA(x,y)>>>24;
                if(alpha>=26)opaque.set(y*width+x);
            }
            ResourceLocation location=new ResourceLocation(KnightsEdge.MOD_ID,"runtime/stance_mask/"+source.getNamespace()+"/"+source.getPath());
            // Deferred buffers may reference this texture. Refresh only CPU coverage, never delete
            // or replace the still-bound white texture; allocate it once per source/reload epoch.
            if(old==null){
                image.close();
                image=new NativeImage(1,1,false);
                image.setPixelRGBA(0,0,0xFFFFFFFF);
                manager.register(location,new DynamicTexture(image)); image=null;
            }
            Mask result=new Mask(sourceId,location,pixels,opaque,width,height);
            MASKS.put(source,result);
            maskPixels = nextPixels;
            return result;
        } catch (RuntimeException error) {
            if(!warned){warned=true;LogUtils.getLogger().warn("Stance alpha mask unavailable; original surface retained",error);}
            return null;
        } finally {
            if(image!=null)image.close();
            GlStateManager._activeTexture(active);
            GlStateManager._bindTexture(binding);
            for(int i=0;i<stores.length;i++)GlStateManager._pixelStore(stores[i],previous[i]);
        }
    }
    private static final class Mask {
        final int sourceId; final ResourceLocation location; final long pixels; int age;
        final BitSet opaque; final int width,height;
        Mask(int sourceId,ResourceLocation location,long pixels,BitSet opaque,int width,int height){
            this.sourceId=sourceId;this.location=location;this.pixels=pixels;
            this.opaque=opaque;this.width=width;this.height=height;
        }
    }
    private static final class Capture implements MultiBufferSource {
        final MultiBufferSource target;
        final float brightness;
        Capture(MultiBufferSource target,float brightness){this.target=target;this.brightness=brightness;}
        @Override public VertexConsumer getBuffer(RenderType type) {
            if(brightness<0)return target.getBuffer(type);
            RenderType material=material(type);
            if(name(material).contains("glint"))return DISCARD;
            ResourceLocation texture=supported(material)?texture(material):null;
            if(texture==null && supported(material) && !warned){
                warned=true;
                LogUtils.getLogger().warn("Stance surface material not recognized: {}",material.getClass().getName());
            }
            Mask alpha=texture==null?null:mask(texture);
            if(alpha==null)return target.getBuffer(type);
            // Same final positions/UVs, but no original colored surface underneath. Depth writes
            // make skin/armor/item occlusion independent of opaque/translucent buffer draw order.
            VertexConsumer out=target.getBuffer(StanceSurfaceRenderTypes.white(alpha.location));
            return new StanceSurfaceConsumer(out,alpha.opaque,alpha.width,alpha.height,brightness);
        }
    }
    private static final VertexConsumer DISCARD=new VertexConsumer(){
        public VertexConsumer vertex(double x,double y,double z){return this;}
        public VertexConsumer color(int r,int g,int b,int a){return this;}
        public VertexConsumer uv(float u,float v){return this;}
        public VertexConsumer uv2(int u,int v){return this;}
        public VertexConsumer overlayCoords(int u,int v){return this;}
        public VertexConsumer normal(float x,float y,float z){return this;}
        public void defaultColor(int r,int g,int b,int a){ }
        public void unsetDefaultColor(){ }
        public void endVertex(){ }
    };
}
