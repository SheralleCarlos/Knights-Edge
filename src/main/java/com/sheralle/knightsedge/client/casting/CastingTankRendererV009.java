package com.sheralle.knightsedge.client.casting;

import com.mojang.blaze3d.vertex.PoseStack;
import com.sheralle.knightsedge.casting.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.world.phys.AABB;

/** Formed tank hardware/liquid is drawn once by fuel; standalone cargo displays only local readonly data. */
public final class CastingTankRendererV009 implements BlockEntityRenderer<CastingTankEntityV009> {
    public CastingTankRendererV009(BlockEntityRendererProvider.Context context){}
    public void render(CastingTankEntityV009 tank,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        if(tank.getLevel()==null || CastingWorldContextV009.binding(tank.getLevel(),tank.getBlockPos())!=null)return;
        var view=tank.visual();
        if(view.getBoolean("Invalid") || view.contains("Owner",4) || !view.contains("DisplayAmount",3))return;
        int amount=view.getInt("DisplayAmount"),material=CastingVisualState.material(view.getString("DisplayContent"));
        if(amount<=0 || material==0)return;
        int color=CastingRenderGeometry.palette(material);
        boolean solid=view.getInt("DisplayPhase")==1;
        float heat=solid?0.30F*Math.min(1.0F,view.getInt("DisplayRemelt")/100F):1.0F;
        if(solid)color=CastingRenderGeometry.shade(color,.35F+.65F*view.getInt("DisplayRemelt")/100F);
        CastingMoltenFluidV046.box(buffers,pose,CastingPresentationV009.itemTankPool(amount),color,heat,!solid?LightTexture.FULL_BRIGHT:light,overlay);
    }
}
