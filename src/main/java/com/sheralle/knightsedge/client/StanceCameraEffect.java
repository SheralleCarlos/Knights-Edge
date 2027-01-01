package com.sheralle.knightsedge.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraftforge.client.event.ViewportEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Purely visual additive camera yaw/roll during Stance II release 360° spin.
 * Never mutates player.setYRot/setXRot or server aim, and ALWAYS returns smoothly to exact 0.000°.
 */
final class StanceCameraEffect {
    private static float activeYawDeg;
    private static float activeRollDeg;
    private static float lastRawDeg;
    private static float unwrappedDeg;
    private static float lockedTurnsDeg;
    private static boolean returning;
    private static boolean tracking;
    private static long lastTick = Long.MIN_VALUE;
    private static long lastNanos;

    private StanceCameraEffect() { }

    static void clear() {
        activeYawDeg = 0.0F;
        activeRollDeg = 0.0F;
        lastRawDeg = 0.0F;
        unwrappedDeg = 0.0F;
        lockedTurnsDeg = 0.0F;
        returning = false;
        tracking = false;
        lastTick = Long.MIN_VALUE;
        lastNanos = 0L;
    }

    static float yawOffsetDegrees() {
        return activeYawDeg;
    }

    static void apply(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !player.isAlive() || player.isPassenger() || player.isFallFlying()) {
            clear();
            return;
        }
        float partial = (float) event.getPartialTick();
        StanceFlexClientActions.Pose pose = StanceFlexClientActions.pose(player, partial);
        boolean inRelease = pose != null && !pose.ge() && !pose.spearThrust()
                && pose.frame().time() > 0.0F
                && StanceAuthorityClientActions.sweepDirection(player, partial) != null
                || (pose != null && !pose.ge() && !pose.spearThrust() && StanceAuthorityClientActions.inReleasePhase(player));

        long nowNanos = System.nanoTime();
        float dt = lastNanos == 0L ? 1.0F / 60.0F : Mth.clamp((nowNanos - lastNanos) * 1.0E-9F, 0.001F, 0.05F);
        lastNanos = nowNanos;
        float trackAlpha = 1.0F - (float) Math.exp(-dt * 16.0F);
        float rollAlpha = 1.0F - (float) Math.exp(-dt * 14.0F);
        float returnAlpha = 1.0F - (float) Math.exp(-dt * 9.5F);
        if (inRelease && pose != null) {
            Matrix4f bm = StanceFlexData.matrix(pose.frame().body());
            Vector3f fwd = bm.transformDirection(new Vector3f(0.0F, 0.0F, -1.0F));
            float rawDeg = (float) Math.toDegrees(Math.atan2(-fwd.x, -fwd.z));
            if (pose.mirrored()) rawDeg = -rawDeg;
            if (!tracking) {
                tracking = true;
                returning = false;
                lockedTurnsDeg = 0.0F;
                lastRawDeg = rawDeg;
                unwrappedDeg = 0.0F;
            } else {
                float step = Mth.wrapDegrees(rawDeg - lastRawDeg);
                unwrappedDeg += step;
                lastRawDeg = rawDeg;
            }
            // A01 fix: On release fadeout, lock the nearest completed 360° turn and fade ONLY the residual angle
            // instead of multiplying full unwrappedDeg (~379°) by weight (which caused a violent reverse 360° spin!).
            boolean fadeEnding = pose.weight() < 0.995F && Math.abs(unwrappedDeg) > 90.0F;
            if (fadeEnding && !returning) {
                returning = true;
                lockedTurnsDeg = 360.0F * Math.round(unwrappedDeg / 360.0F);
            }
            float targetYaw;
            if (returning) {
                float residual = unwrappedDeg - lockedTurnsDeg;
                targetYaw = lockedTurnsDeg + residual * pose.weight();
            } else {
                targetYaw = unwrappedDeg * pose.weight();
            }
            float targetRoll = Mth.clamp(Mth.wrapDegrees(targetYaw) * 0.035F, -4.5F, 4.5F) * pose.weight();
            activeYawDeg = Mth.lerp(trackAlpha, activeYawDeg, targetYaw);
            activeRollDeg = Mth.lerp(rollAlpha, activeRollDeg, targetRoll);
            lastTick = player.level().getGameTime();
        } else if (tracking || Math.abs(activeYawDeg) > 0.02F || Math.abs(activeRollDeg) > 0.02F) {
            // FPS-independent exponential return to exact 0.000° along shortest arc [-180, 180].
            tracking = false;
            returning = false;
            float residual = Mth.wrapDegrees(activeYawDeg);
            activeYawDeg = Mth.lerp(returnAlpha, residual, 0.0F);
            activeRollDeg = Mth.lerp(returnAlpha, activeRollDeg, 0.0F);
            if (Math.abs(activeYawDeg) < 0.05F && Math.abs(activeRollDeg) < 0.05F) {
                activeYawDeg = 0.0F;
                activeRollDeg = 0.0F;
                unwrappedDeg = 0.0F;
                lockedTurnsDeg = 0.0F;
            }
        }
        if (Math.abs(activeYawDeg) > 1.0E-3F) {
            event.setYaw(event.getYaw() + activeYawDeg);
        }
        if (Math.abs(activeRollDeg) > 1.0E-3F) {
            event.setRoll(event.getRoll() + activeRollDeg);
        }
    }
}
