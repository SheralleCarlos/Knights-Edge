package com.sheralle.knightsedge.client.casting;

import com.mojang.blaze3d.vertex.PoseStack;
import com.sheralle.knightsedge.casting.*;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.*;

/** The unformed fan is static native model geometry; only its true needle is dynamic. */
public final class CastingModuleRenderer implements BlockEntityRenderer<CastingModuleEntity> {
    public CastingModuleRenderer(BlockEntityRendererProvider.Context context){}
    public void render(CastingModuleEntity module,float tick,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        var state=module.getBlockState();
        if(module.getLevel()==null || !(state.getBlock() instanceof CastingModuleBlock block))return;
        if(block.role==CastingAssemblyLayout.Role.BELLOWS && (!state.hasProperty(CastingHollow.HOLLOW) || !state.getValue(CastingHollow.HOLLOW))){
            // The formed owner is the sole moving-part renderer; an unformed module shows rest pose.
            if(CastingWorldContextV009.binding(module.getLevel(),module.getBlockPos())!=null)return;
            var baked=net.minecraft.client.Minecraft.getInstance().getModelManager().getModel(CastingFurnaceModelsV009.BANK);
            if(!(baked instanceof CastingFurnaceModelsV009.Bank bank))return;
            var front=state.getValue(CastingModuleBlock.FACING);
            if(!front.getAxis().isHorizontal())front=state.getValue(CastingModuleBlock.ORIENTATION);
            var out=buffers.getBuffer(net.minecraft.client.renderer.RenderType.entityCutoutNoCull(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS));
            for(var q:bank.standaloneBellows(front,true))out.putBulkData(pose.last(),q,1,1,1,light,overlay);
            return;
        }
        if(block.role!=CastingAssemblyLayout.Role.GAUGE || CastingProjection.assembled(state))return;
        var owner=module.controller();var visual=owner==null?null:owner.visual();
        double degrees=visual==null?0:visual.furnace().getDouble("Degrees");
        pose.pushPose();CastingRenderGeometry.facing(pose,state.getValue(CastingModuleBlock.ORIENTATION));
        CastingModularVisuals.needle(pose,buffers,degrees,true,light,overlay);pose.popPose();
    }
}
