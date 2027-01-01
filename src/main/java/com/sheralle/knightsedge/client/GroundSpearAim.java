package com.sheralle.knightsedge.client;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/** A single rigid shoulder-space transform shared by both hands and the weapon. */
public final class GroundSpearAim {
    private GroundSpearAim() { }

    public static Quaternionf rotation(float pitchDegrees, float yawDegrees, float weight) {
        float pitch = Math.max(-90, Math.min(90, pitchDegrees));
        float yaw = yawDegrees;
        float radians = (float) Math.PI / 180;
        return new Quaternionf().rotationYXZ(yaw * radians * weight, pitch * radians * weight, 0);
    }

    public static Vector3f position(Vector3f position, Quaternionf rotation) {
        return rotation.transform(new Vector3f(position).sub(0, 2, 0)).add(0, 2, 0);
    }

    public static SpearAnimationSamples.Sample apply(SpearAnimationSamples.Sample sample, Quaternionf aim) {
        if (sample == null || aim == null) return sample;
        // Decompose aim (YXZ: yaw around Y, pitch around X) so body rotates rigidly around the hip (0,12,0)
        // and BOTH shoulders stay welded to torso sockets (0.000 px gap) while arms & weapon track full aim!
        Vector3f fwd = aim.transform(new Vector3f(0.0F, 0.0F, -1.0F));
        float yawRad = (float) Math.atan2(-fwd.x, -fwd.z);
        float pitchRad = (float) Math.asin(Math.max(-1.0F, Math.min(1.0F, fwd.y)));
        float bodyPitch = Math.max(-0.38F, Math.min(0.38F, pitchRad * 0.35F));
        Quaternionf bodyTurn = new Quaternionf().rotationYXZ(yawRad, bodyPitch, 0.0F).normalize();

        SpearAnimationSamples.Part oldBody = sample.body();
        Vector3f hipPos = new Vector3f(oldBody.position()).add(oldBody.rotation().transform(new Vector3f(0.0F, 12.0F, 0.0F)));
        Quaternionf newBodyRot = new Quaternionf(bodyTurn).mul(oldBody.rotation()).normalize();
        Vector3f newBodyPos = new Vector3f(hipPos).sub(newBodyRot.transform(new Vector3f(0.0F, 12.0F, 0.0F)));

        Vector3f newRPivot = new Vector3f(newBodyPos).add(newBodyRot.transform(new Vector3f(-5.0F, 2.0F, 0.0F)));
        Vector3f newLPivot = new Vector3f(newBodyPos).add(newBodyRot.transform(new Vector3f(5.0F, 2.0F, 0.0F)));
        Vector3f newHeadPos = new Vector3f(newBodyPos);

        // Rotate arms & weapon by full aim, keeping the weapon welded to the right palm (0.000 px slip!).
        Vector3f palmLocal = new Vector3f(-1.0F, 10.0F, 0.0F);
        Vector3f oldWrist = new Vector3f(sample.rightPivot()).add(sample.right().transform(new Vector3f(palmLocal)));
        Quaternionf newRight = new Quaternionf(aim).mul(sample.right()).normalize();
        Quaternionf newLeft = new Quaternionf(aim).mul(sample.left()).normalize();
        Vector3f newWrist = new Vector3f(newRPivot).add(newRight.transform(new Vector3f(palmLocal)));
        Vector3f weaponPivot = new Vector3f(sample.position()).mul(16.0F).add(-8.0F, 23.0F, 8.0F);
        Vector3f newWeaponPivot = new Vector3f(newWrist).add(aim.transform(new Vector3f(weaponPivot).sub(oldWrist)));
        Vector3f weapon = newWeaponPivot.sub(-8.0F, 23.0F, 8.0F).div(16.0F);

        SpearAnimationSamples.Part newBody = new SpearAnimationSamples.Part(newBodyRot, newBodyPos);
        SpearAnimationSamples.Part newHead = new SpearAnimationSamples.Part(sample.head().rotation(), newHeadPos);
        return new SpearAnimationSamples.Sample(newRight, newLeft, new Quaternionf(aim).mul(sample.weapon()).normalize(),
                weapon, newRPivot, newLPivot, newBody, newHead, sample.rightLeg(), sample.leftLeg());
    }
}
