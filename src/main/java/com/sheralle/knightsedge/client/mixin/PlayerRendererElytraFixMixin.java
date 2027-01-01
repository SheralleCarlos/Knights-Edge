package com.sheralle.knightsedge.client.mixin;

import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Fixes vanilla MC 1.20.1 bug MC-111516 in PlayerRenderer.setupRotations (m_7523_):
 * Math.acos() is called without clamping its dot-product ratio to [-1.0, 1.0],
 * producing NaN rotations during straight elytra flight that wipe out the entire
 * player model, elytra, and held weapon for 1-2 frames.
 */
@Mixin(targets = "net.minecraft.client.renderer.entity.player.PlayerRenderer", remap = false)
public abstract class PlayerRendererElytraFixMixin {
    @Redirect(
            method = "m_7523_(Lnet/minecraft/client/player/AbstractClientPlayer;Lcom/mojang/blaze3d/vertex/PoseStack;FFF)V",
            at = @At(value = "INVOKE", target = "Ljava/lang/Math;acos(D)D", remap = false),
            require = 0,
            remap = false
    )
    private double knightsedge$clampedAcos(double value) {
        return Math.acos(Mth.clamp(value, -1.0D, 1.0D));
    }
}
