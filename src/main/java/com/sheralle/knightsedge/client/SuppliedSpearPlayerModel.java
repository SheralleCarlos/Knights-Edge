package com.sheralle.knightsedge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.player.AbstractClientPlayer;

/** Vanilla baked geometry/skin, with a final post-setup animation pass and scoped pose restoration. */
public final class SuppliedSpearPlayerModel extends PlayerModel<AbstractClientPlayer> {
    private final boolean slimArms;
    private final ModelPart[] controlled;
    private Snapshot[] saved;
    private AbstractClientPlayer posedPlayer;
    private StanceFlexClientActions.Pose flexPose;
    private Snapshot headLookRestore, hatLookRestore;

    public SuppliedSpearPlayerModel(ModelPart root, boolean slim) {
        super(root, slim);
        slimArms = slim;
        controlled = new ModelPart[]{head, hat, body, jacket, rightArm, rightSleeve,
                leftArm, leftSleeve, rightLeg, rightPants, leftLeg, leftPants};
    }

    @Override
    public void setupAnim(AbstractClientPlayer player, float walk, float walkAmount,
                          float age, float yaw, float pitch) {
        restoreSuppliedPose();
        boolean sprintLegs = player.getMainHandItem().getItem() instanceof com.sheralle.knightsedge.item.SpearItem
                && player.isSprinting() && !player.isPassenger() && !player.isFallFlying()
                && !player.isCrouching() && !ShieldSpearClientActions.keepVisible(player);
        var oldRight = rightArmPose;
        var oldLeft = leftArmPose;
        if (ShieldEntryPose.active(player)) {
            // Authoritative raised shield also covers remote metadata arriving after the action ACK.
            if (player.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT) leftArmPose = ArmPose.BLOCK;
            else rightArmPose = ArmPose.BLOCK;
        }
        try { super.setupAnim(player, sprintLegs ? walk * 1.5F : walk, walkAmount, age, yaw, pitch); }
        finally { rightArmPose = oldRight; leftArmPose = oldLeft; }
        posedPlayer = player;
        float partialTick = net.minecraft.client.Minecraft.getInstance().getFrameTime();
        flexPose = StanceFlexClientActions.poseThirdPerson(player, partialTick);
        if (StanceAuthorityClientActions.active(player)) {
            Snapshot headBefore = Snapshot.capture(head), hatBefore = Snapshot.capture(hat);
            if (StanceAuthorityClientActions.poseHead(player, head, hat, partialTick, flexPose)) {
                headLookRestore = headBefore; hatLookRestore = hatBefore;
            }
        }
        if (flexPose != null) {
            posedPlayer = player;
            SpearPoseTransitions.forget(player, "body");
            if (flexPose.ge()) {
                var entry = StanceFlexClientActions.entry(player, "body", partialTick);
                saved = new Snapshot[controlled.length];
                for (int i = 0; i < controlled.length; i++) saved[i] = Snapshot.capture(controlled[i]);
                if (entry.length == 6) {
                    SpearPoseTransitions.applyModel(new ModelPart[]{head, body, rightArm, leftArm, rightLeg, leftLeg}, entry);
                } else {
                    // Always seed baseline with live geIdleCarry pose so fadeIn/fadeOut never snap via vanilla arms!
                    PhalanxClientActions.applyGeIdleExitBody(this, player, slimArms);
                }
                hat.copyFrom(head); jacket.copyFrom(body);
                rightSleeve.copyFrom(rightArm); leftSleeve.copyFrom(leftArm);
                rightPants.copyFrom(rightLeg); leftPants.copyFrom(leftLeg);
                return;
            }
            var entry = StanceFlexClientActions.entry(player, "body", partialTick);
            if (entry.length == 6) {
                saved = new Snapshot[controlled.length];
                for (int i = 0; i < controlled.length; i++) saved[i] = Snapshot.capture(controlled[i]);
                SpearPoseTransitions.applyModel(new ModelPart[]{head, body, rightArm, leftArm, rightLeg, leftLeg}, entry);
                hat.copyFrom(head); jacket.copyFrom(body);
                rightSleeve.copyFrom(rightArm); leftSleeve.copyFrom(leftArm);
                rightPants.copyFrom(rightLeg); leftPants.copyFrom(leftLeg);
                return;
            }
            if (flexPose.spearThrust() || flexPose.shieldUpright()) {
                // Seed baseline from idle/walk carry (NOT old "attack" clip) so tick-19 VISUALS expiry causes ZERO snap!
                saved = new Snapshot[controlled.length];
                for (int i = 0; i < controlled.length; i++) saved[i] = Snapshot.capture(controlled[i]);
                PhalanxClientActions.applyIdleBaselineBody(this, player, slimArms, false);
                if (sprintLegs) {
                    saved[8].restore(rightLeg);
                    saved[10].restore(leftLeg);
                    pinLegsToBody();
                }
                hat.copyFrom(head); jacket.copyFrom(body);
                rightSleeve.copyFrom(rightArm); leftSleeve.copyFrom(leftArm);
                rightPants.copyFrom(rightLeg); leftPants.copyFrom(leftLeg);
                return;
            }
            if (flexPose.weight() >= 1 || !PhalanxClientActions.animating(player)) return;
        }
        boolean supplied = PhalanxClientActions.animating(player);
        float partial = net.minecraft.client.Minecraft.getInstance().getFrameTime();
        if (!supplied && !SpearPoseTransitions.hasHistory(player, "body")) {
            if ((player.isPassenger() || player.isFallFlying())
                    && player.getMainHandItem().getItem() instanceof com.sheralle.knightsedge.item.SpearItem) {
                SpearPoseTransitions.seedIdle(player, "body",
                        SpearPoseTransitions.matrices(new ModelPart[]{head, body, rightArm, leftArm, rightLeg, leftLeg}),
                        partial);
            }
            return;
        }
        saved = new Snapshot[controlled.length];
        for (int i = 0; i < controlled.length; i++) saved[i] = Snapshot.capture(controlled[i]);
        ShieldEntryPose.capture(this, player, partial);
        // This runs AFTER vanilla walk, attack, breathing and PlayerModel outer-layer copying.
        if (supplied) PhalanxClientActions.applySuppliedBody(this, player, slimArms);
        posedPlayer = player;
        if (sprintLegs) {
            // Keep vanilla distance-driven sprint gait even while LMB upper-body animation is active,
            // anchored strictly to the animated torso hip sockets (0.000 px waist gap!).
            saved[8].restore(rightLeg);
            saved[10].restore(leftLeg);
            pinLegsToBody();
        }
        if (flexPose == null && !ShieldEntryPose.apply(this, player, partial))
            SpearPoseTransitions.model(player,
                    new ModelPart[]{head, body, rightArm, leftArm, rightLeg, leftLeg}, partial);
        if (flexPose == null) ShieldEntryPose.resolved(player, partial);
        hat.copyFrom(head);
        jacket.copyFrom(body);
        rightPants.copyFrom(rightLeg);
        leftPants.copyFrom(leftLeg);
        rightSleeve.copyFrom(rightArm);
        leftSleeve.copyFrom(leftArm);
    }

    private void pinLegsToBody() {
        org.joml.Quaternionf bodyQ = new org.joml.Quaternionf().rotationZYX(body.zRot, body.yRot, body.xRot);
        org.joml.Vector3f rHip = bodyQ.transform(new org.joml.Vector3f(-1.9F, 12.0F, 0.0F)).add(body.x, body.y, body.z);
        org.joml.Vector3f lHip = bodyQ.transform(new org.joml.Vector3f(1.9F, 12.0F, 0.0F)).add(body.x, body.y, body.z);
        rightLeg.setPos(rHip.x, rHip.y, rHip.z);
        leftLeg.setPos(lHip.x, lHip.y, lHip.z);
    }

    public boolean slimArms() { return slimArms; }

    @Override
    public void renderToBuffer(PoseStack pose, VertexConsumer out, int light, int overlay, float r, float g, float b, float a) {
        if (flexPose == null) {
            super.renderToBuffer(pose,out,light,overlay,r,g,b,a);
            if (posedPlayer != null) ShieldEntryPose.observeModel(this, posedPlayer,
                    net.minecraft.client.Minecraft.getInstance().getFrameTime());
        }
        else {
            StanceChargeEffects.posedTorso(posedPlayer,pose,StanceFlexGeometryRenderer.bodyAttachment(flexPose, body)
                    .transformPosition(new org.joml.Vector3f(0,6F/16,0)));
            StanceFlexGeometryRenderer.render(this,slimArms,flexPose,pose,out,light,overlay,r,g,b,a);
        }
    }

    public void applyBodyAttachment(PoseStack pose, AbstractClientPlayer player) {
        if (posedPlayer != player || saved == null && flexPose == null) return;
        if (flexPose != null) {
            var matrix = StanceFlexGeometryRenderer.bodySurfaceAttachment(flexPose, body);
            pose.mulPoseMatrix(matrix);
            if (Math.abs(matrix.determinant3x3()) > 1.0E-7F)
                pose.last().normal().mul(new org.joml.Matrix3f(matrix).invert().transpose());
        } else body.translateAndRotate(pose);
    }

    public void applyCapeAttachment(PoseStack pose, AbstractClientPlayer player) {
        if (posedPlayer != player || saved == null && flexPose == null) return;
        PoseStack attachment = new PoseStack();
        applyBodyAttachment(attachment, player);
        Snapshot vanilla = saved == null ? Snapshot.capture(body) : saved[2];
        PartPose p = vanilla.pose();
        var baseline = new org.joml.Matrix4f().translation(p.x / 16, p.y / 16, p.z / 16)
                .rotateZYX(p.zRot, p.yRot, p.xRot)
                .scale(vanilla.xScale(), vanilla.yScale(), vanilla.zScale());
        if (flexPose != null && player.isCrouching()) {
            // Flex torso stands upright via StanceSilhouette crouch offset cancellation; blend baseline toward identity.
            baseline.lerp(new org.joml.Matrix4f(), Math.max(0F, Math.min(1F, flexPose.weight())));
        }
        // CapeLayer already supplies vanilla crouching and motion: apply only the torso delta.
        var matrix = new org.joml.Matrix4f(attachment.last().pose()).mul(baseline.invert());
        pose.mulPoseMatrix(matrix);
        if (Math.abs(matrix.determinant3x3()) > 1.0E-7F)
            pose.last().normal().mul(new org.joml.Matrix3f(matrix).invert().transpose());
    }

    public void applyElytraAttachment(PoseStack pose, AbstractClientPlayer player) {
        applyBodyAttachment(pose, player);
        // ElytraModel.setupAnim independently sets both wing roots to y=3 when crouching
        // (but not flying). The final torso now supplies that anchor: subtract it once.
        if (posedPlayer == player && (saved != null || flexPose != null)
                && !player.isFallFlying() && player.isCrouching()) {
            float crouchKeep = flexPose == null ? 1F : Math.max(0F, 1F - flexPose.weight());
            if (crouchKeep > 0F) pose.translate(0, (-3F / 16) * crouchKeep, 0);
        }
    }

    public void restoreSuppliedPose() {
        flexPose = null;
        posedPlayer = null;
        if (saved != null) for (int i = 0; i < controlled.length; i++) saved[i].restore(controlled[i]);
        saved = null;
        if (headLookRestore != null) headLookRestore.restore(head);
        if (hatLookRestore != null) hatLookRestore.restore(hat);
        headLookRestore = hatLookRestore = null;
        posedPlayer = null;
    }

    /** PartPose omits scale, and loadPose resets it: preserve all transform fields explicitly. */
    record Snapshot(PartPose pose, float xScale, float yScale, float zScale) {
        static Snapshot capture(ModelPart part) {
            return new Snapshot(part.storePose(), part.xScale, part.yScale, part.zScale);
        }

        void restore(ModelPart part) {
            part.loadPose(pose);
            part.xScale = xScale;
            part.yScale = yScale;
            part.zScale = zScale;
        }
    }
}
