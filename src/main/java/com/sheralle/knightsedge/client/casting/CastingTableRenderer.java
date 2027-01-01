package com.sheralle.knightsedge.client.casting;

import com.mojang.blaze3d.vertex.PoseStack;
import com.sheralle.knightsedge.casting.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.client.renderer.entity.ItemRenderer;

public final class CastingTableRenderer implements BlockEntityRenderer<CastingMachineEntity> {
    private final ItemRenderer items;
    public CastingTableRenderer(BlockEntityRendererProvider.Context context) { items = context.getItemRenderer(); }
    public void render(CastingMachineEntity machine, float tick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (CastingReceiverRendererV009.table(machine, pose, buffers, light, overlay)) return;
        CastingVisualState state = machine.visual();
        if (machine.getLevel() == null || state == null || state.phase() == CastingVisualState.Phase.INVALID) return;
        pose.pushPose(); CastingRenderGeometry.facing(pose, machine.getBlockState().getValue(CastingMachineBlock.FACING));
        if(CastingModularVisuals.enabled())CastingModularVisuals.inserted(items,net.minecraft.world.item.ItemStack.of(state.moldStack()),machine,pose,buffers,light,overlay,false);
        else if (!state.moldItem().isEmpty()) CastingRenderGeometry.mold(items, state.moldItem(), machine.getLevel(), pose, buffers, light, overlay);
        if (state.amount() > 0 && state.material() > 0) {
            float cooling = state.amount() == 100 ? Math.min(1, state.progress() / 60F) : 0;
            int color = CastingRenderGeometry.shade(CastingRenderGeometry.palette(state.material()), 1 - .55F * cooling);
            double retained = CastingFlowGeometry.tableMilliBuckets(machine, tick);
            if(CastingModularVisuals.enabled())CastingModularVisuals.fill(pose,buffers,retained,color,cooling<.7F?LightTexture.FULL_BRIGHT:light,overlay);
            else if (retained > 0) CastingRenderGeometry.moldFill(pose, buffers, (float)(retained / 100), color, cooling < .7F ? LightTexture.FULL_BRIGHT : light, overlay);
        }
        if(CastingModularVisuals.enabled())CastingModularVisuals.inserted(items,net.minecraft.world.item.ItemStack.of(state.readyStack()),machine,pose,buffers,light,overlay,true);
        else if (!state.readyItem().isEmpty()) CastingRenderGeometry.item(items, state.readyItem(), machine.getLevel(), pose, buffers, 8, 12.3F, 8, .4F, light, overlay);
        // The source BER owns the whole ribbon, including this pour. No second jet.
        pose.popPose();
    }
}
