package com.sheralle.knightsedge.client.casting;

import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import com.sheralle.knightsedge.casting.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.core.Direction;

public final class CastingNeedleRenderer implements BlockEntityRenderer<CastingMachineEntity> {
    private final ItemRenderer items;
    public CastingNeedleRenderer(BlockEntityRendererProvider.Context context) { items = context.getItemRenderer(); }
    private final java.util.Map<CastingMachineEntity, Long> smokeTicks = new java.util.WeakHashMap<>();
    public void render(CastingMachineEntity machine, float tick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (machine.getLevel() == null || !CastingMachineBlock.validPair(machine.getLevel(), machine.getBlockPos())) return;
        Direction facing = machine.getBlockState().getValue(CastingMachineBlock.FACING);
        CastingVisualState state = machine.visual();
        // Functional grid placeholder is native stone bricks. Candidate dynamic anchors
        // are not promoted until MAIN supplies the approved module/art binding.
        if(state!=null && state.furnace().getBoolean("Multiblock")){if(CastingHollow.is(machine))CastingModularVisuals.render(machine,tick,pose,buffers,items,light,overlay);return;}
        pose.pushPose(); CastingRenderGeometry.facing(pose, facing);
        if (state != null && state.phase() != CastingVisualState.Phase.INVALID) {
            CastingRenderGeometry.grate(pose, buffers, state.grilleOpen(), light, overlay);
            if (state.fuel() > 0 && state.furnace().getBoolean("Lava")) CastingRenderGeometry.fuel(pose, buffers, 3 + (float)(CastingFlowGeometry.BATCH_VOLUME * state.fuel() / 1000 / 32), state.burning(), light, overlay);
            CastingRenderGeometry.powder(pose, buffers, state.fluxCount(), light, overlay);
            if (state.material() > 0) CastingInputGeometry.render(machine, state, pose, buffers, light, overlay);
            boolean acknowledged = CastingFlowGeometry.transferAcknowledged(machine);
            boolean melting = !acknowledged && (state.phase() == CastingVisualState.Phase.MELTING || state.phase() == CastingVisualState.Phase.PAUSED || state.progress() > 0);
            double mb = acknowledged || state.amount() > 0 || state.phase() == CastingVisualState.Phase.TRANSFER ? CastingFlowGeometry.furnaceMilliBuckets(machine) : melting ? state.progress() : 0;
            if (state.material() > 0 && mb > 0) {
                float surface = (float)(17.2 + mb * CastingFlowGeometry.batchVolume() / 100 / 26.22);
                CastingRenderGeometry.box(pose, buffers, 5.15F, 17.2F, 7.2F, 10.85F, surface, 11.8F, CastingRenderGeometry.palette(state.material()), 255, LightTexture.FULL_BRIGHT, overlay);
            }
            // The presentation valve follows actual transfer, never a demo's repeating clock.
            boolean flow = CastingFlowGeometry.streamMilliBuckets(machine, tick) > 0;
            CastingRenderGeometry.box(pose, buffers, 7, flow ? 19.1F : 17, 13.1F, 9, flow ? 21.1F : 19, 13.25F, 0xa46136, 255, light, overlay);
            long now = machine.getLevel().getGameTime();
            if (state.burning() && state.footprintReady() && Math.abs(now-state.tick()) <= 2 && now % 3 == 0 && smokeTicks.getOrDefault(machine, -1L) != now) {
                smokeTicks.put(machine, now);
                double a = Math.toRadians(CastingPorts.yaw(facing));
                double x = 8 - 3.5*Math.sin(a), z = 8 + 3.5*Math.cos(a);
                machine.getLevel().addParticle(net.minecraft.core.particles.ParticleTypes.LARGE_SMOKE, machine.getBlockPos().getX()+x/16, machine.getBlockPos().getY()+2, machine.getBlockPos().getZ()+z/16, 0, .025, 0);
            }
        }
        pose.pushPose(); pose.translate(8 / 16.0, 10.625 / 16.0, 2.0375 / 16.0); pose.scale(1.5F, 1, 1.5F);
        float angle = 60 - 120 * Math.max(0, Math.min(1600, machine.temperature)) / 1600F;
        pose.mulPose(Axis.ZP.rotationDegrees(angle));
        VertexConsumer out = buffers.getBuffer(RenderType.lines()); PoseStack.Pose matrix = pose.last();
        out.vertex(matrix.pose(), 0, 0, 0).color(24, 29, 24, 255).normal(matrix.normal(), 0, 1, 0).endVertex();
        out.vertex(matrix.pose(), 0, 2.65F / 16F, 0).color(24, 29, 24, 255).normal(matrix.normal(), 0, 1, 0).endVertex();
        pose.popPose(); pose.popPose();
        CastingFlowGeometry.render(machine, tick, pose, buffers, overlay);
    }
    public int getViewDistance() { return 80; }
}
