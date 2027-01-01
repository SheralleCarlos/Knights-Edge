package com.sheralle.knightsedge.client.casting;

import com.mojang.blaze3d.vertex.PoseStack;
import com.sheralle.knightsedge.casting.*;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.RecipeManager;

import java.util.HashMap;
import java.util.Map;

public final class CastingBenchRendererV001 implements BlockEntityRenderer<CastingMachineEntity> {
    private final ItemRenderer items;
    private BakedModel materialModel;
    private ItemStack cachedMaterial = ItemStack.EMPTY;
    private RecipeManager recipeManager;
    private final Map<net.minecraft.resources.ResourceLocation, CastingRecipe> recipeByMold = new HashMap<>();
    private final Map<CastingRecipe, CastingBenchGroove> grooves = new HashMap<>();

    public CastingBenchRendererV001(BlockEntityRendererProvider.Context context) { items = context.getItemRenderer(); }

    public void render(CastingMachineEntity bench, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var level = bench.getLevel();
        if (level == null || bench.kind != CastingRegistry.Kind.BENCH) return;
        var view = bench.benchVisual();
        if (view.isEmpty() || !CastingMachineEntity.validBenchVisual(view, bench.getBlockPos()) || view.getBoolean("Invalid")) return;
        ItemStack input = ItemStack.of(view.getCompound("Input")), output = ItemStack.of(view.getCompound("Output"));
        boolean paired = !input.isEmpty() && !output.isEmpty();
        pose.pushPose();
        CastingRenderGeometry.facing(pose, bench.getBlockState().getValue(CastingMachineBlock.FACING));
        if (!input.isEmpty()) {
            pose.pushPose();
            if (!paired) {
                // Exact 1:1 size (14.0 × 5.1 × 14.0 px) & material (deepslate_top on up/down, deepslate on sides)
                // matching BOTH mold.json (spearhead) and mold_gehead.json outer perimeter seamlessly!
                drawMatchingBlank(pose, buffers, light, overlay, view.getInt("Hits"));
            } else {
                // Legacy-save defensive fallback only (new placements forbid putting a blank over an uncollected mold).
                slabPose(pose, .30, true);
                items.renderStatic(input, ItemDisplayContext.NONE, light, overlay, pose, buffers, level, 0);
            }
            pose.popPose();
        }
        if (!output.isEmpty()) {
            boolean geMold = CastingRegistry.id("gehead").equals(CastingMoldItem.type(output));
            pose.pushPose();
            if (!paired) {
                // Exact 1:1 parity with CastingReceiverRendererV009 (14.0 × 5.1 × 14.0 px real mold model!).
                pose.translate(0.0, 12.0 / 16.0, 0.625 / 16.0);
            } else {
                // Paired mode (blank slab + finished mold share one 16 px bench): still use the exact real mold model!
                pose.translate(0.70, 12.0 / 16.0, 0.50);
                pose.scale(0.46F, 0.46F, 0.46F);
                pose.translate(-0.5, 0.0, -7.375 / 16.0);
            }
            CastingReceiverRendererV009.model(
                    geMold ? CastingReceiverRendererV009.MOLD_GEHEAD : CastingReceiverRendererV009.MOLD,
                    pose, buffers, light, overlay);
            pose.popPose();
        }
        pose.popPose();
    }

    private static void drawMatchingBlank(PoseStack pose, MultiBufferSource buffers, int light, int overlay, int hits) {
        var side = CastingFurnaceModelsV009.deepslate();
        var top = CastingFurnaceModelsV009.deepslateTop();
        if (side == null || top == null) return;
        var out = buffers.getBuffer(net.minecraft.client.renderer.RenderType.entityCutoutNoCull(
                net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS));
        var p = pose.last();
        var m = p.pose();
        var n = p.normal();
        float x0 = 1.0F / 16.0F, x1 = 15.0F / 16.0F;
        float y0 = 12.0F / 16.0F, y1 = 17.1F / 16.0F;
        float z0 = 1.0F / 16.0F, z1 = 15.0F / 16.0F;

        float tu0 = top.getU(1.0), tu1 = top.getU(15.0), tv0 = top.getV(1.0), tv1 = top.getV(15.0);
        float su0 = side.getU(1.0), su1 = side.getU(15.0), sv0 = side.getV(10.9), sv1 = side.getV(16.0);

        // Up (+Y): deepslate_top (matches mold200 spearhead & mold_gehead up/down faces!)
        quad(out, m, n, light, overlay, 0, 1, 0, x0, y1, z0, tu0, tv0, x0, y1, z1, tu0, tv1, x1, y1, z1, tu1, tv1, x1, y1, z0, tu1, tv0, 255);
        // Down (-Y)
        quad(out, m, n, light, overlay, 0, -1, 0, x0, y0, z1, tu0, tv1, x0, y0, z0, tu0, tv0, x1, y0, z0, tu1, tv0, x1, y0, z1, tu1, tv1, 255);
        // North (-Z)
        quad(out, m, n, light, overlay, 0, 0, -1, x1, y0, z0, su0, sv1, x0, y0, z0, su1, sv1, x0, y1, z0, su1, sv0, x1, y1, z0, su0, sv0, 255);
        // South (+Z)
        quad(out, m, n, light, overlay, 0, 0, 1, x0, y0, z1, su0, sv1, x1, y0, z1, su1, sv1, x1, y1, z1, su1, sv0, x0, y1, z1, su0, sv0, 255);
        // West (-X)
        quad(out, m, n, light, overlay, -1, 0, 0, x0, y0, z0, su0, sv1, x0, y0, z1, su1, sv1, x0, y1, z1, su1, sv0, x0, y1, z0, su0, sv0, 255);
        // East (+X)
        quad(out, m, n, light, overlay, 1, 0, 0, x1, y0, z1, su0, sv1, x1, y0, z0, su1, sv1, x1, y1, z0, su1, sv0, x1, y1, z1, su0, sv0, 255);

        // Subtle carved-in-progress darkening mark on hits 1/2 (zero Z-fighting, 0.008 px above top).
        if (hits > 0) {
            float hy = y1 + 0.008F / 16.0F;
            float hw = (hits == 1 ? 0.9F : 1.35F) / 16.0F;
            float hl = (hits == 1 ? 3.2F : 5.2F) / 16.0F;
            float cx = 0.5F, cz = 0.5F;
            float cu0 = top.getU(6.0), cu1 = top.getU(10.0), cv0 = top.getV(4.0), cv1 = top.getV(12.0);
            int shade = hits == 1 ? 140 : 95;
            quad(out, m, n, light, overlay, 0, 1, 0, cx - hw, hy, cz - hl, cu0, cv0, cx - hw, hy, cz + hl, cu0, cv1, cx + hw, hy, cz + hl, cu1, cv1, cx + hw, hy, cz - hl, cu1, cv0, shade);
        }
    }

    private static void quad(com.mojang.blaze3d.vertex.VertexConsumer out, org.joml.Matrix4f m, org.joml.Matrix3f n,
                             int light, int overlay, float nx, float ny, float nz,
                             float ax, float ay, float az, float au, float av,
                             float bx, float by, float bz, float bu, float bv,
                             float cx, float cy, float cz, float cu, float cv,
                             float dx, float dy, float dz, float du, float dv, int shade) {
        out.vertex(m, ax, ay, az).color(shade, shade, shade, 255).uv(au, av).overlayCoords(overlay).uv2(light).normal(n, nx, ny, nz).endVertex();
        out.vertex(m, bx, by, bz).color(shade, shade, shade, 255).uv(bu, bv).overlayCoords(overlay).uv2(light).normal(n, nx, ny, nz).endVertex();
        out.vertex(m, cx, cy, cz).color(shade, shade, shade, 255).uv(cu, cv).overlayCoords(overlay).uv2(light).normal(n, nx, ny, nz).endVertex();
        out.vertex(m, dx, dy, dz).color(shade, shade, shade, 255).uv(du, dv).overlayCoords(overlay).uv2(light).normal(n, nx, ny, nz).endVertex();
    }

    static void slabPose(PoseStack pose, double x, boolean paired) {
        pose.translate(x, 13.02 / 16, .5);
        float s = paired ? .35F : .4375F;
        pose.scale(s, .125F, s);
    }
}
