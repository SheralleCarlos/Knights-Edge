package com.sheralle.knightsedge.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import java.util.HashMap;
import java.util.Map;

/** Vanilla beacon program, with two-sided real surfaces for mirrored hands and skin/armor layers. */
final class StanceSurfaceRenderTypes extends RenderType {
    private static final Map<ResourceLocation,RenderType> TYPES=new HashMap<>();
    private StanceSurfaceRenderTypes(){
        super("stance_surface_factory",DefaultVertexFormat.BLOCK,VertexFormat.Mode.QUADS,256,false,true,()->{},()->{});
    }
    static RenderType white(ResourceLocation texture){
        return TYPES.computeIfAbsent(texture, id -> create("beacon_beam",DefaultVertexFormat.BLOCK,
                VertexFormat.Mode.QUADS,256,false,true,CompositeState.builder()
                        .setShaderState(RENDERTYPE_BEACON_BEAM_SHADER)
                        .setTextureState(new TextureStateShard(id,false,false))
                        .setTransparencyState(NO_TRANSPARENCY).setCullState(NO_CULL)
                        .setDepthTestState(LEQUAL_DEPTH_TEST).setWriteMaskState(COLOR_DEPTH_WRITE)
                        .createCompositeState(false)));
    }
    static void clear(){TYPES.clear();}
}
