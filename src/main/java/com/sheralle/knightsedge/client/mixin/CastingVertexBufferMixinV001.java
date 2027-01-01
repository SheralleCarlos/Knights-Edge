package com.sheralle.knightsedge.client.mixin;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.sheralle.knightsedge.client.casting.CastingOpaqueUploadV001;
import java.nio.ByteBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Explicit SRG selectors are restricted by the bootstrap plugin to the measured Forge build. */
@Mixin(value = VertexBuffer.class, remap = false)
public abstract class CastingVertexBufferMixinV001 {
    @Redirect(method = "m_231218_(Lcom/mojang/blaze3d/vertex/BufferBuilder$DrawState;Ljava/nio/ByteBuffer;)Lcom/mojang/blaze3d/vertex/VertexFormat;",
            at = @At(value = "INVOKE", ordinal = 0,
                    target = "Lcom/mojang/blaze3d/systems/RenderSystem;glBufferData(ILjava/nio/ByteBuffer;I)V",
                    remap = false), require = 0, remap = false)
    private void knightsedge$upload(int target, ByteBuffer data, int usage,
                                   BufferBuilder.DrawState state, ByteBuffer originalData) {
        CastingOpaqueUploadV001.upload((VertexBuffer) (Object) this, state, data, originalData, target, usage);
    }

    @Redirect(method = "m_166882_()V",
            at = @At(value = "INVOKE", ordinal = 0,
                    target = "Lcom/mojang/blaze3d/systems/RenderSystem;drawElements(III)V",
                    remap = false), require = 0, remap = false)
    private void knightsedge$draw(int mode, int count, int type) {
        CastingOpaqueUploadV001.draw((VertexBuffer) (Object) this, mode, count, type);
    }
}
