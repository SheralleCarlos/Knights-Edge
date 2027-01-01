package com.sheralle.knightsedge.client.casting;

import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import com.sheralle.knightsedge.casting.CastingPorts;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraftforge.registries.ForgeRegistries;

final class CastingRenderGeometry {
    private static final ResourceLocation WHITE = new ResourceLocation("minecraft", "textures/block/white_concrete.png");
    private static final ResourceLocation LAVA = new ResourceLocation("knights_edge", "textures/block/casting/lava_still.png");
    static int palette(int material) {
        return switch (material) { case 1 -> 0x996035; case 2 -> 0x969b9c; case 3 -> 0xff8a32; case 4 -> 0x36dce8; case 5 -> 0x872b32; default -> 0x777777; };
    }
    static int shade(int color, float factor) {
        return Math.min(255, (int)((color >> 16 & 255) * factor)) << 16 | Math.min(255, (int)((color >> 8 & 255) * factor)) << 8 | Math.min(255, (int)((color & 255) * factor));
    }
    static void facing(PoseStack pose, Direction facing) {
        pose.translate(.5, 0, .5); pose.mulPose(Axis.YP.rotationDegrees(-CastingPorts.yaw(facing))); pose.translate(-.5, 0, -.5);
    }
    static void box(PoseStack pose, MultiBufferSource buffers, float x0, float y0, float z0, float x1, float y1, float z1, int color, int alpha, int light, int overlay) {
        box(pose, buffers, WHITE, x0, y0, z0, x1, y1, z1, color, alpha, light, overlay);
    }
    static void fuel(PoseStack pose, MultiBufferSource buffers, float surface, boolean burning, int light, int overlay) {
        box(pose, buffers, LAVA, 4, 3, 6, 12, surface, 10, burning ? 0xffffff : 0x987768, 255, burning ? LightTexture.FULL_BRIGHT : light, overlay);
    }
    static void lava(PoseStack pose,MultiBufferSource buffers,com.google.gson.JsonObject bounds,float surface,int light,int overlay){
        var a=bounds.getAsJsonArray("min");var b=bounds.getAsJsonArray("max");
        atlasBox(pose,buffers,"minecraft:block/lava_still",a.get(0).getAsFloat(),a.get(1).getAsFloat(),a.get(2).getAsFloat(),b.get(0).getAsFloat(),surface,b.get(2).getAsFloat(),light,overlay);
    }
    static void flame(PoseStack pose,MultiBufferSource buffers,float x0,float y0,float z0,float x1,float y1,float z1,int overlay){
        var sprite=net.minecraft.client.Minecraft.getInstance().getTextureAtlas(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS).apply(new ResourceLocation("minecraft","block/fire_0"));
        VertexConsumer out=buffers.getBuffer(RenderType.entityCutoutNoCull(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS));
        atlasFace(out,pose.last(),sprite,LightTexture.FULL_BRIGHT,overlay,-.7071068F,0,.7071068F,new float[][]{{x0,y0,z0},{x1,y0,z1},{x1,y1,z1},{x0,y1,z0}});
        atlasFace(out,pose.last(),sprite,LightTexture.FULL_BRIGHT,overlay,.7071068F,0,.7071068F,new float[][]{{x0,y0,z1},{x1,y0,z0},{x1,y1,z0},{x0,y1,z1}});
    }
    private static void atlasBox(PoseStack pose,MultiBufferSource buffers,String id,float x0,float y0,float z0,float x1,float y1,float z1,int light,int overlay){
        if(y1<=y0)return;
        var sprite=net.minecraft.client.Minecraft.getInstance().getTextureAtlas(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS).apply(new ResourceLocation(id));
        VertexConsumer out=buffers.getBuffer(RenderType.entityTranslucent(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS));
        atlasFace(out,pose.last(),sprite,light,overlay,0,1,0,new float[][]{{x0,y1,z0},{x0,y1,z1},{x1,y1,z1},{x1,y1,z0}});
        atlasFace(out,pose.last(),sprite,light,overlay,0,-1,0,new float[][]{{x0,y0,z1},{x0,y0,z0},{x1,y0,z0},{x1,y0,z1}});
        atlasFace(out,pose.last(),sprite,light,overlay,0,0,-1,new float[][]{{x1,y0,z0},{x0,y0,z0},{x0,y1,z0},{x1,y1,z0}});
        atlasFace(out,pose.last(),sprite,light,overlay,0,0,1,new float[][]{{x0,y0,z1},{x1,y0,z1},{x1,y1,z1},{x0,y1,z1}});
        atlasFace(out,pose.last(),sprite,light,overlay,-1,0,0,new float[][]{{x0,y0,z0},{x0,y1,z0},{x0,y1,z1},{x0,y0,z1}},true);
        atlasFace(out,pose.last(),sprite,light,overlay,1,0,0,new float[][]{{x1,y0,z1},{x1,y1,z1},{x1,y1,z0},{x1,y0,z0}},true);
    }
    private static void atlasFace(VertexConsumer out,PoseStack.Pose pose,net.minecraft.client.renderer.texture.TextureAtlasSprite sprite,int light,int overlay,float nx,float ny,float nz,float[][] p){
        atlasFace(out,pose,sprite,light,overlay,nx,ny,nz,p,false);
    }
    private static void atlasFace(VertexConsumer out,PoseStack.Pose pose,net.minecraft.client.renderer.texture.TextureAtlasSprite sprite,int light,int overlay,float nx,float ny,float nz,float[][] p,boolean reverseWinding){
        for(int emitted=0;emitted<4;emitted++){
            // Reverse topology while keeping the original UV attached to each position.
            int i=reverseWinding && emitted>0?4-emitted:emitted;
            out.vertex(pose.pose(),p[i][0]/16,p[i][1]/16,p[i][2]/16).color(255,255,255,255).uv(i<2?sprite.getU0():sprite.getU1(),i==0 || i==3?sprite.getV1():sprite.getV0()).overlayCoords(overlay).uv2(light).normal(pose.normal(),nx,ny,nz).endVertex();
        }
    }
    static void grate(PoseStack pose, MultiBufferSource buffers, boolean open, int light, int overlay) {
        var model = net.minecraft.client.Minecraft.getInstance().getModelManager().getModel(new ResourceLocation("knights_edge", "block/casting_furnace_grate"));
        pose.pushPose(); if (open) pose.translate(0, 3.2 / 16, 0);
        // The staged upper-local gate is rebased to lower-relative by +16 exactly once.
        pose.translate(0, 1, 0);
        VertexConsumer out = buffers.getBuffer(RenderType.entityCutoutNoCull(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS));
        var random = net.minecraft.util.RandomSource.create(0);
        for (var quad : model.getQuads(null, null, random)) out.putBulkData(pose.last(), quad, 1, 1, 1, light, overlay);
        for (Direction side : Direction.values()) for (var quad : model.getQuads(null, side, random)) out.putBulkData(pose.last(), quad, 1, 1, 1, light, overlay);
        pose.popPose();
    }
    static void powder(PoseStack pose, MultiBufferSource buffers, int count, int light, int overlay) {
        if (count <= 0) return;
        float fraction = Math.min(64, count) / 64F;
        // The sealed duct is not a separate fluid store; queued powder remains in its actual hopper.
        box(pose, buffers, 16.52F, 24.42F, 8.52F, 19.48F, 24.42F + .3F * fraction, 11.48F, 0xdddbbb, 255, light, overlay);
    }
    private static void box(PoseStack pose, MultiBufferSource buffers, ResourceLocation texture, float x0, float y0, float z0, float x1, float y1, float z1, int color, int alpha, int light, int overlay) {
        VertexConsumer out = buffers.getBuffer(RenderType.entityTranslucent(texture));
        face(out, pose.last(), color, alpha, light, overlay, 0, 1, 0, new float[][]{{x0,y1,z0},{x0,y1,z1},{x1,y1,z1},{x1,y1,z0}});
        face(out, pose.last(), shade(color, .65F), alpha, light, overlay, 0, -1, 0, new float[][]{{x0,y0,z1},{x0,y0,z0},{x1,y0,z0},{x1,y0,z1}});
        face(out, pose.last(), shade(color, .8F), alpha, light, overlay, 0, 0, -1, new float[][]{{x1,y0,z0},{x0,y0,z0},{x0,y1,z0},{x1,y1,z0}});
        face(out, pose.last(), shade(color, .8F), alpha, light, overlay, 0, 0, 1, new float[][]{{x0,y0,z1},{x1,y0,z1},{x1,y1,z1},{x0,y1,z1}});
        face(out, pose.last(), shade(color, .7F), alpha, light, overlay, -1, 0, 0, new float[][]{{x0,y0,z0},{x0,y0,z1},{x0,y1,z1},{x0,y1,z0}});
        face(out, pose.last(), shade(color, .7F), alpha, light, overlay, 1, 0, 0, new float[][]{{x1,y0,z1},{x1,y0,z0},{x1,y1,z0},{x1,y1,z1}});
    }
    private static void face(VertexConsumer out, PoseStack.Pose pose, int color, int alpha, int light, int overlay, float nx, float ny, float nz, float[][] points) {
        for (int i = 0; i < 4; i++) {
            float[] p = points[i];
            out.vertex(pose.pose(), p[0] / 16, p[1] / 16, p[2] / 16).color(color >> 16 & 255, color >> 8 & 255, color & 255, alpha).uv(i < 2 ? 0 : 1, i == 0 || i == 3 ? 0 : 1).overlayCoords(overlay).uv2(light).normal(pose.normal(), nx, ny, nz).endVertex();
        }
    }
    static void item(ItemRenderer renderer, String id, Level level, PoseStack pose, MultiBufferSource buffers, float x, float y, float z, float scale, int light, int overlay) {
        ResourceLocation key = ResourceLocation.tryParse(id);
        if (key == null || !ForgeRegistries.ITEMS.containsKey(key)) return;
        ItemStack item = new ItemStack(ForgeRegistries.ITEMS.getValue(key));
        pose.pushPose(); pose.translate(x / 16, y / 16, z / 16); pose.mulPose(Axis.XP.rotationDegrees(90)); pose.scale(scale, scale, scale);
        renderer.renderStatic(item, ItemDisplayContext.FIXED, light, overlay, pose, buffers, level, 0); pose.popPose();
    }
    static void mold(ItemRenderer renderer, String id, Level level, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        ResourceLocation key = ResourceLocation.tryParse(id);
        if (key == null || !ForgeRegistries.ITEMS.containsKey(key)) return;
        pose.pushPose(); pose.translate(.5, 11 / 16.0, .5); pose.scale(.75F, .75F, .75F); pose.translate(0, .5, 0);
        // NONE avoids the item's frame/GUI camera. ItemRenderer centers the native model.
        renderer.renderStatic(new ItemStack(ForgeRegistries.ITEMS.getValue(key)), ItemDisplayContext.NONE, light, overlay, pose, buffers, level, 0); pose.popPose();
    }
    static void moldFill(PoseStack pose, MultiBufferSource buffers, float fraction, int color, int light, int overlay) {
        float[][] widths = {{7.1F,8.9F},{7.1F,8.9F},{7.1F,8.9F},{7.15F,8.85F},{6.65F,9.35F},{6.65F,9.35F},{6.7F,9.3F},{6.8F,9.2F},{6.9F,9.1F},{7.05F,8.95F},{7.2F,8.8F},{7.35F,8.65F},{7.5F,8.5F},{7.68F,8.32F},{7.88F,8.12F}};
        // D07's exact fifteen native cavity slices, using the same insert as the real mold.
        pose.pushPose(); pose.translate(.5, 11 / 16.0, .5); pose.scale(.75F, .75F, .75F); pose.translate(-.5, 0, -.5);
        for (int i = 0; i < widths.length; i++) box(pose, buffers, widths[i][0], 1, i, widths[i][1], 1 + .7F * fraction, i + 1, color, 255, light, overlay);
        pose.popPose();
    }
    static void terminal(PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var model = net.minecraft.client.Minecraft.getInstance().getModelManager().getModel(new ResourceLocation("knights_edge", "block/casting_pipe_terminal_spout"));
        pose.pushPose(); pose.translate(0, 12 / 16.0, 0);
        VertexConsumer out = buffers.getBuffer(RenderType.entityCutoutNoCull(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS));
        var random = net.minecraft.util.RandomSource.create(0);
        for (var quad : model.getQuads(null, null, random)) out.putBulkData(pose.last(), quad, 1, 1, 1, light, overlay);
        for (Direction side : Direction.values()) for (var quad : model.getQuads(null, side, random)) out.putBulkData(pose.last(), quad, 1, 1, 1, light, overlay);
        pose.popPose();
    }
    private CastingRenderGeometry() {}
}
