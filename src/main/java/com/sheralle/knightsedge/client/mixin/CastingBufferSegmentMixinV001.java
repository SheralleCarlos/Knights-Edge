package com.sheralle.knightsedge.client.mixin;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.sheralle.knightsedge.client.casting.CastingOpaqueUploadV001;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "net.irisshaders.batchedentityrendering.impl.BufferSegmentRenderer", remap = false)
public abstract class CastingBufferSegmentMixinV001 {
    @Redirect(method = "drawInner(Lnet/irisshaders/batchedentityrendering/impl/BufferSegment;)V",
            at = @At(value = "INVOKE", ordinal = 0,
                    target = "Lcom/mojang/blaze3d/vertex/BufferUploader;m_231202_(Lcom/mojang/blaze3d/vertex/BufferBuilder$RenderedBuffer;)V",
                    remap = false), require = 0, remap = false)
    private void knightsedge$draw(BufferBuilder.RenderedBuffer buffer, @Coerce Object segment) {
        Object previous = CastingOpaqueUploadV001.enterSegment(segment);
        try {
            BufferUploader.drawWithShader(buffer);
        } finally {
            CastingOpaqueUploadV001.leaveSegment(previous);
        }
    }
}
