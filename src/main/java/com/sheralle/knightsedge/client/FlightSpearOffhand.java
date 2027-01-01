package com.sheralle.knightsedge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Only the actual offhand shield during the existing local held-flight LMB visual. */
final class FlightSpearOffhand {
    private FlightSpearOffhand() { }

    static SpearAnimationSamples.Sample reference(LivingEntity entity, float partial) {
        if (!SpearOrdinaryClientActions.flightVisualActive(entity)
                || !entity.getOffhandItem().is(Items.SHIELD)) return null;
        return SpearOrdinaryAnimation.sample("elytra_flight", (entity.tickCount + partial) / 20.0F);
    }

    static boolean transform(PoseStack pose, LivingEntity entity, float partial) {
        SpearAnimationSamples.Sample reference = reference(entity, partial);
        if (reference == null) return false;
        boolean leftMain = entity.getMainArm() == HumanoidArm.LEFT;
        if (leftMain) pose.scale(-1, 1, 1);
        // The offhand is the source LEFT arm before the complete handedness reflection.
        // Slim's existing rotated half-pixel arm correction preserves this classic wrist center.
        Vector3f wrist = reference.arm(false).transform(new Vector3f(1, 10, 0))
                .add(reference.leftPivot()).div(16);
        pose.translate(wrist.x, wrist.y, wrist.z);
        // ShieldModel's outer face is -Z (plate z=-2..-1, handle z=-1..5).
        // The normal flight torso's front becomes its underside through PlayerRenderer's
        // existing flight pitch. Do not inherit either attack arm/root or apply flight pitch twice.
        pose.mulPose(new Quaternionf(reference.body().rotation()));
        pose.translate(0, 0, -2F / 16);
        pose.scale(1, -1, -1); // Cancel BEWLR's flip, leaving the real shield/banner/foil renderer.
        pose.translate(0.5D, 0.5D, 0.5D); // Cancel ItemRenderer's centering once.
        SpearPoseTransitions.restoreItemBasis(pose, leftMain, -0.5F);
        return true;
    }

    static void firstPersonBasis(PoseStack pose, LivingEntity entity, float partial) {
        SpearAnimationSamples.Sample reference = reference(entity, partial);
        // Same existing flight camera basis as PhalanxClientActions.renderSuppliedHands (STANDING eye height, not 0.4F prone!).
        float eye = entity.getEyeHeight(net.minecraft.world.entity.Pose.STANDING);
        pose.translate(0, 1.5D - eye, 0);
        pose.scale(-1, -1, 1);
        Vector3f neck = reference.head().position();
        pose.translate(neck.x / 16, neck.y / 16, neck.z / 16);
        pose.mulPose(Axis.XP.rotationDegrees(90));
        pose.translate(-neck.x / 16, -neck.y / 16, -neck.z / 16);
    }
}
