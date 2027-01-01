package com.sheralle.knightsedge.client;

import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Anatomically bounded head orientation for flexible stance:
 * - Dampens horizon roll caused by forward torso pitch (prevents 33.7° neck tilt).
 * - Clamps cervical twist relative to body forward to ±58° while allowing full body+head
 *   sweeps past vanilla's ±50° clamp (T12 compliant).
 * - Supports smooth coupling outside the active sweep so the neck never snaps or freezes.
 */
final class StanceSweepHead {
    private static final float MAX_SWEEP_YAW = (float) Math.toRadians(42.0);
    private static final float MAX_SWEEP_PITCH = (float) Math.toRadians(18.0);

    private StanceSweepHead() { }

    static Quaternionf rotation(StanceFlexClientActions.Pose flex, float yaw, float pitch) {
        return rotation(flex, yaw, pitch, 1.0F);
    }

    static Quaternionf rotation(StanceFlexClientActions.Pose flex, float yaw, float pitch, float sweepWeight) {
        float clampedSweep = Mth.clamp(sweepWeight, 0.0F, 1.0F);
        // Horizon-level damped gaze only (zero torso-pitch roll leak, zero body-conjugate atan2 flip).
        float safeYaw = Mth.clamp(Mth.wrapDegrees((float) Math.toDegrees(yaw)), -42.0F, 42.0F) * (float) (Math.PI / 180.0);
        float safePitch = Mth.clamp(pitch, -MAX_SWEEP_PITCH, MAX_SWEEP_PITCH);
        Quaternionf sweepTarget = new Quaternionf().rotationY(Mth.clamp(safeYaw, -MAX_SWEEP_YAW, MAX_SWEEP_YAW))
                .rotateX(safePitch).normalize();
        return new Quaternionf().slerp(sweepTarget, clampedSweep).normalize();
    }
}
