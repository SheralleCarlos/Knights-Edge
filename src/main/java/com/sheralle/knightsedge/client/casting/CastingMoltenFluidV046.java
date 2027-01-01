package com.sheralle.knightsedge.client.casting;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.sheralle.knightsedge.KnightsEdge;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Shared batch-safe molten fluid renderer backed by core shader knights_edge:casting_molten.
 * Encodes material palette in vertex RGB and normalized heat (1.0 molten .. 0.0 solidified) in vertex alpha,
 * so multiple furnaces/molds/coolers batch cleanly in one draw call with scrolling magma & cooling cracks.
 */
final class CastingMoltenFluidV046 {
    static final ResourceLocation LAVA_TEX = new ResourceLocation(KnightsEdge.MOD_ID, "textures/block/casting/lava_still.png");
    private static volatile ShaderInstance shader;
    private static RenderType renderType;

    static void setShader(ShaderInstance instance) {
        shader = instance;
        renderType = null;
    }

    private static final class MoltenType extends RenderType {
        private MoltenType() {
            super("knights_edge_unused", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 256, false, false, () -> {}, () -> {});
        }
        static RenderType createMolten() {
            return RenderType.create(
                    "knights_edge_casting_molten",
                    DefaultVertexFormat.NEW_ENTITY,
                    VertexFormat.Mode.QUADS,
                    256,
                    false,
                    false,
                    RenderType.CompositeState.builder()
                            .setShaderState(new RenderStateShard.ShaderStateShard(() -> shader))
                            .setTextureState(new RenderStateShard.TextureStateShard(LAVA_TEX, false, false))
                            .setTransparencyState(NO_TRANSPARENCY)
                            .setLightmapState(LIGHTMAP)
                            .setOverlayState(OVERLAY)
                            .setCullState(NO_CULL)
                            .createCompositeState(false));
        }
    }

    static RenderType renderType() {
        ShaderInstance s = shader;
        if (s == null) return RenderType.entityTranslucent(CastingFurnaceRendererV009.WHITE);
        RenderType rt = renderType;
        if (rt == null) {
            rt = MoltenType.createMolten();
            renderType = rt;
        }
        return rt;
    }

    static VertexConsumer buffer(MultiBufferSource buffers) {
        return buffers.getBuffer(renderType());
    }

    static void quad(VertexConsumer out, PoseStack.Pose pose, int rgb, float heat, int light, int overlay,
                     float nx, float ny, float nz,
                     Vec3 a, Vec3 b, Vec3 c, Vec3 d,
                     float u0, float v0, float u1, float v1) {
        int r = (rgb >> 16) & 255;
        int g = (rgb >> 8) & 255;
        int bl = rgb & 255;
        int ha = Math.max(0, Math.min(255, Math.round(heat * 255.0F)));
        out.vertex(pose.pose(), (float) a.x / 16F, (float) a.y / 16F, (float) a.z / 16F)
                .color(r, g, bl, ha).uv(u0, v0).overlayCoords(overlay).uv2(light).normal(pose.normal(), nx, ny, nz).endVertex();
        out.vertex(pose.pose(), (float) b.x / 16F, (float) b.y / 16F, (float) b.z / 16F)
                .color(r, g, bl, ha).uv(u0, v1).overlayCoords(overlay).uv2(light).normal(pose.normal(), nx, ny, nz).endVertex();
        out.vertex(pose.pose(), (float) c.x / 16F, (float) c.y / 16F, (float) c.z / 16F)
                .color(r, g, bl, ha).uv(u1, v1).overlayCoords(overlay).uv2(light).normal(pose.normal(), nx, ny, nz).endVertex();
        out.vertex(pose.pose(), (float) d.x / 16F, (float) d.y / 16F, (float) d.z / 16F)
                .color(r, g, bl, ha).uv(u1, v0).overlayCoords(overlay).uv2(light).normal(pose.normal(), nx, ny, nz).endVertex();
    }

    /** Renders a box in 16-unit model space with continuous planar UVs aligned across adjacent mold columns. */
    static void box(MultiBufferSource buffers, PoseStack pose, AABB b, int rgb, float heat, int light, int overlay) {
        box(buffer(buffers), pose.last(), b, rgb, heat, light, overlay);
    }

    static void box(VertexConsumer out, PoseStack.Pose pose, AABB b, int rgb, float heat, int light, int overlay) {
        float x0 = (float) b.minX / 16F, y0 = (float) b.minY / 16F, z0 = (float) b.minZ / 16F;
        float x1 = (float) b.maxX / 16F, y1 = (float) b.maxY / 16F, z1 = (float) b.maxZ / 16F;
        int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, bl = rgb & 255;
        int ha = Math.max(0, Math.min(255, Math.round(heat * 255.0F)));
        // Use world-unit planar UVs so crust cracks stay seamless across coalesced mold columns.
        face(out, pose, r, g, bl, ha, light, overlay, 0, -1, 0, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, z1, x0, z0, x1, z0, x1, z1);
        face(out, pose, r, g, bl, ha, light, overlay, 0, 1, 0, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, z0, x0, z1, x1, z1, x1, z0);
        face(out, pose, r, g, bl, ha, light, overlay, -1, 0, 0, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, z0, y0, z1, y0, z1, y1, z0, y1);
        face(out, pose, r, g, bl, ha, light, overlay, 1, 0, 0, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, z1, y0, z0, y0, z0, y1, z1, y1);
        face(out, pose, r, g, bl, ha, light, overlay, 0, 0, -1, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, x0, y0, x0, y1, x1, y1);
        face(out, pose, r, g, bl, ha, light, overlay, 0, 0, 1, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, x0, y0, x1, y0, x1, y1, x0, y1);
    }

    private static void face(VertexConsumer out, PoseStack.Pose p, int r, int g, int bl, int ha, int light, int overlay,
                             float nx, float ny, float nz,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz,
                             float ua, float va, float ub, float vb, float uc, float vc, float ud, float vd) {
        out.vertex(p.pose(), ax, ay, az).color(r, g, bl, ha).uv(ua, va).overlayCoords(overlay).uv2(light).normal(p.normal(), nx, ny, nz).endVertex();
        out.vertex(p.pose(), bx, by, bz).color(r, g, bl, ha).uv(ub, vb).overlayCoords(overlay).uv2(light).normal(p.normal(), nx, ny, nz).endVertex();
        out.vertex(p.pose(), cx, cy, cz).color(r, g, bl, ha).uv(uc, vc).overlayCoords(overlay).uv2(light).normal(p.normal(), nx, ny, nz).endVertex();
        out.vertex(p.pose(), dx, dy, dz).color(r, g, bl, ha).uv(ud, vd).overlayCoords(overlay).uv2(light).normal(p.normal(), nx, ny, nz).endVertex();
    }

    private CastingMoltenFluidV046() { }
}
