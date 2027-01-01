package com.sheralle.knightsedge.client;

import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Additive secondary head rotation driven by torso torque (yaw/pitch/roll),
 * keeping free look intact at idle (delta=0) and letting the head naturally follow
 * heavy swings, thrusts, lunges, and spins with smooth return to center.
 */
final class HeadCoupling {
    private static final float MAX_YAW_RAD = (float) Math.toRadians(48.0D);
    private static final float MAX_PITCH_RAD = (float) Math.toRadians(32.0D);
    private static final float MAX_ROLL_RAD = (float) Math.toRadians(18.0D);

    private HeadCoupling() { }

    static Quaternionf explicitOffset(float[] yawPitchRollRad) {
        if (yawPitchRollRad == null || yawPitchRollRad.length < 3) return new Quaternionf();
        float yaw = Mth.clamp(yawPitchRollRad[0], -MAX_YAW_RAD, MAX_YAW_RAD);
        float pitch = Mth.clamp(yawPitchRollRad[1], -MAX_PITCH_RAD, MAX_PITCH_RAD);
        float roll = Mth.clamp(yawPitchRollRad[2], -MAX_ROLL_RAD, MAX_ROLL_RAD);
        if (Math.abs(yaw) < 1.0E-4F && Math.abs(pitch) < 1.0E-4F && Math.abs(roll) < 1.0E-4F) return new Quaternionf();
        return new Quaternionf().rotationYXZ(yaw, pitch, roll).normalize();
    }

    static Quaternionf bodyDeltaRotation(Quaternionf bodyRot, float weight,
                                         float yawScale, float pitchScale, float rollScale) {
        if (bodyRot == null || weight <= 0.001F) return new Quaternionf();
        Quaternionf q = new Quaternionf(bodyRot).normalize();
        Vector3f fwd = q.transform(new Vector3f(0.0F, 0.0F, -1.0F));
        Vector3f up = q.transform(new Vector3f(0.0F, 1.0F, 0.0F));
        float yaw = Mth.clamp((float) Math.atan2(-fwd.x, -fwd.z), -MAX_YAW_RAD, MAX_YAW_RAD) * yawScale * weight;
        float pitch = Mth.clamp((float) Math.asin(Mth.clamp(fwd.y, -1.0F, 1.0F)), -MAX_PITCH_RAD, MAX_PITCH_RAD) * pitchScale * weight;
        float roll = Mth.clamp((float) Math.atan2(-up.x, Math.max(0.1F, up.y)), -MAX_ROLL_RAD, MAX_ROLL_RAD) * rollScale * weight;
        if (Math.abs(yaw) < 1.0E-4F && Math.abs(pitch) < 1.0E-4F && Math.abs(roll) < 1.0E-4F) return new Quaternionf();
        return new Quaternionf().rotationYXZ(yaw, pitch, roll).normalize();
    }

    static void apply(ModelPart head, ModelPart hat, Quaternionf bodyRot, float weight,
                      float yawScale, float pitchScale, float rollScale) {
        if (head == null || bodyRot == null || weight <= 0.001F) return;
        Quaternionf delta = bodyDeltaRotation(bodyRot, weight, yawScale, pitchScale, rollScale);
        if (Math.abs(delta.w) >= 0.999999F) return;
        Quaternionf base = new Quaternionf().rotationZYX(head.zRot, head.yRot, head.xRot);
        Quaternionf out = new Quaternionf(delta).mul(base).normalize();
        PhalanxClientActions.setArm(head, out);
        if (hat != null) hat.copyFrom(head);
    }
}
