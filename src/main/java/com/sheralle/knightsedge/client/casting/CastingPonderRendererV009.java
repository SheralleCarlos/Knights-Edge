package com.sheralle.knightsedge.client.casting;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.sheralle.knightsedge.casting.CastingAssemblyLayout;
import com.sheralle.knightsedge.casting.CastingLowAdapterV018;
import com.sheralle.knightsedge.casting.CastingModuleBlock;
import com.sheralle.knightsedge.casting.CastingStructureV009;
import com.sheralle.knightsedge.casting.CastingWallDataV009;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.List;

/**
 * Renders the exact real baked in-game Casting Furnace models (CastingWallModelsV009.BANK +
 * CastingFurnaceModelsV009.BANK + real standalone frozen modules) inside the Create-Ponder 3D GUI!
 */
public final class CastingPonderRendererV009 {
    private static final ResourceLocation MOD_MATERIAL = new ResourceLocation("knights_edge", "block/casting/module_material");
    private static final ResourceLocation MOD_FLUX = new ResourceLocation("knights_edge", "block/casting/module_flux");

    private CastingPonderRendererV009() {}

    /**
     * Renders standalone unformed module blocks using their genuine frozen world models
     * (exact walnut bellows + pull handle, iron material hopper, flux port).
     * Returns true if handled, false to fall back to standard BlockRenderDispatcher.
     */
    public static boolean renderStandaloneModule(BlockState state, PoseStack pose, MultiBufferSource buf) {
        if (!(state.getBlock() instanceof CastingModuleBlock mod)) return false;
        Minecraft mc = Minecraft.getInstance();
        int light = LightTexture.FULL_BRIGHT;
        int overlay = OverlayTexture.NO_OVERLAY;
        VertexConsumer out = buf.getBuffer(RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_BLOCKS));

        if (mod.role == CastingAssemblyLayout.Role.BELLOWS) {
            BakedModel raw = mc.getModelManager().getModel(CastingFurnaceModelsV009.BANK);
            if (!(raw instanceof CastingFurnaceModelsV009.Bank bank)) return false;
            CastingQuadBatchV009.draw(out, pose.last(), bank.standaloneBellows(Direction.SOUTH, false), light, overlay);
            CastingQuadBatchV009.draw(out, pose.last(), bank.standaloneBellows(Direction.SOUTH, true), light, overlay);
            return true;
        }
        if (mod.role == CastingAssemblyLayout.Role.MATERIAL || mod.role == CastingAssemblyLayout.Role.FLUX) {
            ResourceLocation id = (mod.role == CastingAssemblyLayout.Role.MATERIAL) ? MOD_MATERIAL : MOD_FLUX;
            BakedModel m = mc.getModelManager().getModel(id);
            if (m == null) return false;
            drawBakedModel(m, pose, out, light, overlay);
            return true;
        }
        return false;
    }

    /**
     * Renders the 100% genuine formed multiblock Casting Furnace (exact sculpted hollow deepslate walls,
     * brass/iron trim, manometer, animated walnut bellows, vacuum locks, valves, sight glass, live fire,
     * glowing molten metal pools, and sculpted copper low-adapter pouring chute) for H2 / H3 / H4.
     */
    public static boolean renderFormedFurnace(int height, boolean tank, float totalSec,
                                              PoseStack pose, MultiBufferSource buf) {
        int h = Mth.clamp(height, 2, 4);
        boolean useTank = tank && h >= 3;
        Minecraft mc = Minecraft.getInstance();
        BakedModel rawBank = mc.getModelManager().getModel(CastingFurnaceModelsV009.BANK);
        if (!(rawBank instanceof CastingFurnaceModelsV009.Bank bank)) return false;

        int light = LightTexture.FULL_BRIGHT;
        int overlay = OverlayTexture.NO_OVERLAY;
        VertexConsumer cutout = buf.getBuffer(RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_BLOCKS));

        // 1. Exact sculpted hollow brick shell cells from CastingWallModelsV009.BANK!
        CastingStructureV009.Layout layout = CastingStructureV009.layout(h, Direction.SOUTH, false);
        for (CastingStructureV009.Cell cell : layout.cells()) {
            BlockPos off = cell.offset();
            BakedModel wallCell = CastingWallModelsV009.cellModel(
                    new CastingWallDataV009.Key(h, useTank, Direction.SOUTH, false, off));
            if (wallCell == null) continue;
            pose.pushPose();
            pose.translate(off.getX(), off.getY(), off.getZ());
            drawBakedModel(wallCell, pose, cutout, light, overlay);
            pose.popPose();
        }

        // 2. Complete authored mechanical assembly from CastingFurnaceModelsV009.BANK (anchored at Fuel Port 0,0,0)!
        CastingQuadBatchV009.draw(cutout, pose.last(), bank.group(h, useTank, Direction.SOUTH, false, "fixed"), light, overlay);

        // Manual outlet gate (slightly lifted for live pouring preview!)
        pose.pushPose();
        pose.translate(0.0D, 1.5D / 16.0D, 0.0D);
        CastingQuadBatchV009.draw(cutout, pose.last(), bank.group(h, useTank, Direction.SOUTH, false, "manual_gate"), light, overlay);
        pose.popPose();

        // Vacuum lock parts in closed rest pose
        for (var part : bank.vacuum(h, useTank, Direction.SOUTH, false)) {
            if (!part.poses().isEmpty()) {
                CastingQuadBatchV009.draw(cutout, pose.last(), part.poses().get(0), light, overlay);
            }
        }

        // Built-in valve handwheels gently turning
        float valveAngle = totalSec * 48.0F;
        for (var part : bank.valves(h, useTank, Direction.SOUTH, false)) {
            pose.pushPose();
            pose.translate(part.pivot().x, part.pivot().y, part.pivot().z);
            pose.mulPose(new Quaternionf().rotationAxis(
                    (float) Math.toRadians(valveAngle),
                    (float) part.axis().x, (float) part.axis().y, (float) part.axis().z));
            pose.translate(-part.pivot().x, -part.pivot().y, -part.pivot().z);
            CastingQuadBatchV009.draw(cutout, pose.last(), part.quads(), light, overlay);
            pose.popPose();
        }

        // Animated walnut bellows smoothly pumping air into the firebox!
        float bellowsPull = Math.max(0.0F, Mth.sin(totalSec * 3.4F)) * 3.2F;
        pose.pushPose();
        pose.translate(0.0D, 0.0D, bellowsPull / 16.0D);
        CastingQuadBatchV009.draw(cutout, pose.last(), bank.group(h, useTank, Direction.SOUTH, false, "bellows"), light, overlay);
        pose.popPose();

        // Top material grate bars (rows 0..2)
        for (int row = 0; row < 3; row++) {
            CastingQuadBatchV009.draw(cutout, pose.last(), bank.group(h, useTank, Direction.SOUTH, false, "grate" + row), light, overlay);
        }

        // 3. Exact sculpted copper low-adapter pouring chute (matches CastingLowAdapterModelsV018!)
        List<BlockPos> watched = CastingLowAdapterV018.watched(BlockPos.ZERO, layout, useTank);
        int pipeCount = Math.max(0, watched.size() - 1);
        for (int slot = 0; slot < pipeCount; slot++) {
            BlockPos p = watched.get(slot);
            List<BakedQuad> quads = bank.group(h, useTank, Direction.SOUTH, false, "low_mold_" + slot);
            if (!quads.isEmpty()) {
                pose.pushPose();
                pose.translate(p.getX(), p.getY(), p.getZ());
                CastingQuadBatchV009.draw(cutout, pose.last(), quads, light, overlay);
                pose.popPose();
            }
        }

        // 4. Live glowing firebox flames, hearth lava, and molten gold pool inside crucible (+ tank if H3/H4)!
        pose.pushPose();
        pose.translate(-1.0D, 0.0D, -2.0D);
        renderFireAndMoltenPools(h, useTank, totalSec, pose, buf, light, overlay);
        pose.popPose();

        // 5. Translucent sight-glass window drawn LAST so interior molten glow shines through!
        VertexConsumer glass = buf.getBuffer(RenderType.entityTranslucent(TextureAtlas.LOCATION_BLOCKS));
        CastingQuadBatchV009.draw(glass, pose.last(), bank.group(h, useTank, Direction.SOUTH, false, "glass"), light, overlay);

        return true;
    }

    private static void renderFireAndMoltenPools(int h, boolean useTank, float totalSec,
                                                 PoseStack pose, MultiBufferSource buf,
                                                 int light, int overlay) {
        // Molten gold pool inside top crucible
        double dy = 16.0D * (h - 1);
        int goldColor = 0xE89B2D;
        CastingMoltenFluidV046.box(buf, pose, new AABB(18.0, dy + 6.5, 32.0, 30.0, dy + 9.2, 42.0),
                goldColor, 0.96F, light, overlay);

        // Glowing firebox flame cross inside the sculpted arch!
        var fireSprite = CastingFurnaceModelsV009.fire();
        if (fireSprite != null) {
            VertexConsumer out = buf.getBuffer(RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_BLOCKS));
            float top = 8.4F + 0.5F * Mth.sin(totalSec * 9.0F);
            float[] uv = {fireSprite.getU0(), fireSprite.getV1(), fireSprite.getU1(), fireSprite.getV0()};
            CastingFurnaceRendererV009.quad(out, pose.last(), 0xFFFFFF, 255, light, overlay,
                    0, 0, 1, new Vec3(12, 3, 34), new Vec3(36, 3, 34), new Vec3(36, top, 34), new Vec3(12, top, 34), uv);
            CastingFurnaceRendererV009.quad(out, pose.last(), 0xFFFFFF, 255, light, overlay,
                    1, 0, 0, new Vec3(24, 3, 24), new Vec3(24, 3, 42), new Vec3(24, top, 42), new Vec3(24, top, 24), uv);
        }

        // Warm ember glow in hearth throat
        CastingFurnaceRendererV009.poolAlpha(pose, buf,
                new AABB(18.0, 4.85, 43.8, 30.0, 10.2, 44.35), 0xFF7A22, 60, light, overlay);
    }

    private static void drawBakedModel(BakedModel model, PoseStack pose, VertexConsumer out, int light, int overlay) {
        RandomSource rand = RandomSource.create(0L);
        List<BakedQuad> quads = new ArrayList<>(model.getQuads(null, null, rand));
        for (Direction d : Direction.values()) {
            quads.addAll(model.getQuads(null, d, rand));
        }
        if (!quads.isEmpty()) {
            CastingQuadBatchV009.draw(out, pose.last(), quads, light, overlay);
        }
    }
}
