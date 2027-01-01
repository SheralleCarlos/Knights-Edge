package com.sheralle.knightsedge.client;

import com.sheralle.knightsedge.util.GeAttackRuntime;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Two-handed high diagonal guard Ge carry pose.
 * Right hand high-forward, left hand low-rear across torso, blade (yuan edge) forward-up (-Z/+Y).
 * Shared weaponMatrix drives BOTH third-person and first-person so FP and TP match 100%,
 * with smooth 24-strip curved arm bend and grounded articulated knee-bent legs.
 */
final class GeIdlePose {
    private static final float MAX_ARM_LEN = 11.7F;
    private static final float MIN_ARM_LEN = 6.8F;

    private GeIdlePose() { }

    static boolean active(LivingEntity entity) {
        // Vertical two-handed carry stance with attack-only curved arm flex:
        // Ge idle/walk uses clean rigid right-hand vertical carry matching the spear (blade facing -Z forward)
        // via diamond_ge.json display transforms + subtle vanilla arm poise in SuppliedSpearPlayerModel.
        // Flexible curved rendering is reserved strictly for high-difficulty attacks (Ge hook/smash, Stance II).
        return false;
    }

    static StanceFlexClientActions.Pose poseThirdPerson(LivingEntity entity, float partial) {
        return buildPose(entity, partial, false);
    }

    static StanceFlexClientActions.Pose poseFirstPerson(LivingEntity entity, float partial) {
        return buildPose(entity, partial, true);
    }

    private static StanceFlexClientActions.Pose buildPose(LivingEntity entity, float partial, boolean firstPerson) {
        if (!active(entity) || !GeAttackFlexData.available()) return null;
        Player player = (Player) entity;
        float t = (player.tickCount + partial) / 20.0F;
        float walkSpeed = Mth.clamp(player.walkAnimation.speed(partial), 0.0F, 1.0F);
        float walkPos = player.walkAnimation.position(partial);
        float sway = (float) Math.sin(walkPos * 0.6662F) * walkSpeed;
        float bob = (float) Math.abs(Math.cos(walkPos * 0.6662F)) * walkSpeed * 0.42F;
        float breath = (float) Math.sin(t * Math.PI * 2.0 / 2.8) * 0.16F;
        boolean crouching = !firstPerson && player.isCrouching();
        // MC PlayerRenderer already lowers body during crouch; apply only a light hip drop to avoid ground clipping.
        float crouchY = crouching ? -0.9F : 0.0F;

        // Two-handed high diagonal guard (BB: +X right, +Y up, -Z forward):
        // shaft runs from lower-left-rear (-X,-Y,+Z) diagonally up-forward-right (+X,+Y,-Z).
        Vector3f gripR = new Vector3f(
                (firstPerson ? 3.2F : 3.4F) + sway * 0.28F,
                (firstPerson ? 21.4F : 21.8F) + breath * 0.52F + bob * 0.52F + crouchY,
                firstPerson ? -10.2F : -10.0F);
        Vector3f gripL = new Vector3f(
                (firstPerson ? -3.4F : -3.6F) + sway * 0.24F,
                (firstPerson ? 15.2F : 15.6F) + breath * 0.40F + bob * 0.40F + crouchY,
                firstPerson ? -4.0F : -3.8F);
        Vector3f shaftDir = new Vector3f(gripR).sub(gripL).normalize();

        // Blade local -X (yuan edge) aims forward-up (-Z/+Y) with slight 18° roll so both FP & TP read sharply.
        Vector3f fwdUpHint = new Vector3f(0.0F, 0.52F, -0.85F).normalize();
        Vector3f xProj = new Vector3f(fwdUpHint).sub(new Vector3f(shaftDir).mul(fwdUpHint.dot(shaftDir)));
        if (xProj.lengthSquared() < 1.0E-5F) xProj.set(0.0F, 1.0F, 0.0F);
        xProj.normalize();
        Vector3f zOrtho = new Vector3f(xProj).cross(shaftDir).normalize();
        float roll = (float) Math.toRadians(18.0 + sway * 2.0);
        Vector3f xAxis = new Vector3f(xProj).mul((float) Math.cos(roll))
                .fma((float) Math.sin(roll), zOrtho).normalize();
        Vector3f zAxis = new Vector3f(xAxis).cross(shaftDir).normalize();

        // Seat right hand at s_R = 23.0 so the front shaft + half Ge head frame cleanly in both FP and TP.
        float gripStationR = 23.0F;
        Vector3f gripOrigin = new Vector3f(gripR).fma(-gripStationR, shaftDir);

        Matrix4f weaponMat = new Matrix4f();
        weaponMat.set(
                xAxis.x, xAxis.y, xAxis.z, 0,
                shaftDir.x, shaftDir.y, shaftDir.z, 0,
                zAxis.x, zAxis.y, zAxis.z, 0,
                gripOrigin.x, gripOrigin.y, gripOrigin.z, 1);

        // Athletic balanced stance facing slightly toward the raised diagonal line.
        float hipY = 12.0F + crouchY;
        float bodyYaw = (float) Math.toRadians(12.0 + sway * 2.2);
        float bodyPitch = (float) Math.toRadians(crouching ? 16.0 : (3.5 + walkSpeed * 3.0));
        Quaternionf bodyQ = new Quaternionf().rotationY(bodyYaw).rotateX(bodyPitch);
        Matrix4f bodyMat = new Matrix4f().translation(0.0F, hipY + breath * 0.30F + bob * 0.30F, 0.0F).rotate(bodyQ);

        Vector3f shR = bodyMat.transformPosition(new Vector3f(5.5F, 10.2F, 0.0F));
        Vector3f shL = bodyMat.transformPosition(new Vector3f(-5.5F, 10.2F, 0.0F));
        ArmSolution solR = solveArm(shR, gripR, new Vector3f(0.60F, -0.50F, 0.62F), -1.85F, -0.22F, 10.8F);
        ArmSolution solL = solveArm(shL, gripL, new Vector3f(-0.55F, -0.55F, 0.62F), -1.85F, -0.22F, 10.8F);

        StanceFlexData.Frame ref = GeAttackFlexData.sample(0.0F);
        float[][] limbs = new float[4][];
        limbs[0] = solR.matrix.get(new float[16]);
        limbs[1] = solL.matrix.get(new float[16]);
        limbs[2] = ref.limbs()[2];
        limbs[3] = ref.limbs()[3];
        float[] angles = {solR.angle, solL.angle, 0.0F, 0.0F};

        // Grounded stride with natural max 36° swing and smooth articulated knee bend (zero floating straight sticks).
        float[][][] legs = new float[2][][];
        float legScaleY = hipY / 12.0F;
        float[][] restR = GeAttackFlexData.restLeg(0);
        float[][] restL = GeAttackFlexData.restLeg(1);
        float phase = walkPos * 0.6662F;
        float swingR = (float) Math.cos(phase) * 0.62F * walkSpeed;
        float swingL = (float) Math.cos(phase + (float) Math.PI) * 0.62F * walkSpeed;
        float baseKnee = crouching ? 0.56F : (0.04F + 0.08F * walkSpeed);
        float kneeR = baseKnee + Math.max(0.0F, (float) Math.sin(phase + 0.6F)) * 0.38F * walkSpeed;
        float kneeL = baseKnee + Math.max(0.0F, (float) Math.sin(phase + (float) Math.PI + 0.6F)) * 0.38F * walkSpeed;
        float rWalkPitch = crouching ? 0.34F : swingR;
        float lWalkPitch = crouching ? 0.34F : swingL;
        legs[0] = restR != null
                ? bentUprightLeg(restR, 2.02F, hipY, legScaleY, rWalkPitch, kneeR)
                : rotatedLeg(ref.legs()[0], 2.0F, hipY, rWalkPitch);
        legs[1] = restL != null
                ? bentUprightLeg(restL, -2.02F, hipY, legScaleY, lWalkPitch, kneeL)
                : rotatedLeg(ref.legs()[1], -2.0F, hipY, lWalkPitch);

        Vector3f neck = bodyMat.transformPosition(new Vector3f(0.0F, 12.0F, 0.0F));
        float[] headPos = {neck.x, neck.y, neck.z};
        StanceFlexData.Frame frame = new StanceFlexData.Frame(0.0F, bodyMat.get(new float[16]),
                weaponMat.get(new float[16]), headPos, limbs, angles, legs);
        return new StanceFlexClientActions.Pose(frame, 1.0F, player.getMainArm() == HumanoidArm.LEFT, true);
    }

    private static float[][] bentUprightLeg(float[][] rest, float hipX, float hipY, float scaleY,
                                            float thighPitch, float kneeBend) {
        float[][] out = new float[rest.length][3];
        float c1 = (float) Math.cos(thighPitch);
        float s1 = (float) Math.sin(thighPitch);
        // Smooth circular-arc knee bend (thigh 0..4, arc 4..8, shin 8..12) so boots stay grounded.
        // Right-handed YZ transform: ry(y,z) = y*cos(a) - z*sin(a), rz(y,z) = y*sin(a) + z*cos(a).
        // Positive angle swings -Y toward -Z (forward); kneeBend bends shin backward toward +Z.
        float thighLen = 4.0F * scaleY;
        float arcLen = 4.0F * scaleY;
        float midY = -thighLen * c1;
        float midZ = -thighLen * s1;
        float k = kneeBend / Math.max(0.001F, arcLen);
        for (int i = 0; i < rest.length; i++) {
            float dx = rest[i][0];
            float ly = rest[i][1] * scaleY;
            float dz = rest[i][2];
            float cy, cz;
            if (ly <= thighLen) {
                cy = -ly * c1 - dz * s1;
                cz = -ly * s1 + dz * c1;
            } else {
                float u = Mth.clamp((ly - thighLen) / arcLen, 0.0F, 1.0F);
                float ang = thighPitch - kneeBend * u;
                float ds = ly - thighLen;
                float dyLocal, dzLocal;
                if (ly <= thighLen + arcLen && Math.abs(k) > 1.0E-5F) {
                    float theta = k * ds;
                    dyLocal = -(float) Math.sin(theta) / k;
                    dzLocal = (1.0F - (float) Math.cos(theta)) / k;
                } else if (Math.abs(k) > 1.0E-5F) {
                    float arcY = -(float) Math.sin(kneeBend) / k;
                    float arcZ = (1.0F - (float) Math.cos(kneeBend)) / k;
                    float rem = ds - arcLen;
                    dyLocal = arcY - rem * (float) Math.cos(kneeBend);
                    dzLocal = arcZ + rem * (float) Math.sin(kneeBend);
                } else {
                    dyLocal = -ds;
                    dzLocal = 0.0F;
                }
                cy = midY + (dyLocal * c1 - dzLocal * s1) - dz * (float) Math.sin(ang);
                cz = midZ + (dyLocal * s1 + dzLocal * c1) + dz * (float) Math.cos(ang);
            }
            out[i][0] = hipX + dx;
            out[i][1] = hipY + cy;
            out[i][2] = cz;
        }
        return out;
    }

    private static float[][] rotatedLeg(float[][] src, float hipX, float hipY, float pitchRad) {
        float[][] out = new float[src.length][3];
        float c = (float) Math.cos(pitchRad);
        float s = (float) Math.sin(pitchRad);
        for (int i = 0; i < src.length; i++) {
            float dx = src[i][0] - hipX;
            float dy = src[i][1] - hipY;
            float dz = src[i][2];
            out[i][0] = hipX + dx;
            out[i][1] = hipY + dy * c - dz * s;
            out[i][2] = dy * s + dz * c;
        }
        return out;
    }

    record ArmSolution(Matrix4f matrix, float angle) { }

    static ArmSolution solveArm(Vector3f shoulder, Vector3f targetWrist, Vector3f poleHint) {
        return solveArm(shoulder, targetWrist, poleHint, -2.05F, 0.0F, 12.0F);
    }

    static ArmSolution solveArm(Vector3f shoulder, Vector3f targetWrist, Vector3f poleHint,
                                float minAngle, float maxAngle, float wristLen) {
        Vector3f vec = new Vector3f(targetWrist).sub(shoulder);
        float dist = Math.max(0.001F, vec.length());
        float dClamped = Mth.clamp(dist, MIN_ARM_LEN, MAX_ARM_LEN);
        float lo = minAngle, hi = maxAngle;
        for (int i = 0; i < 18; i++) {
            float mid = (lo + hi) * 0.5F;
            Vector3f w = StanceFlexClientActions.bend(0, wristLen, 0, mid);
            if (Math.hypot(w.y, w.z) < dClamped) lo = mid;
            else hi = mid;
        }
        float angle = (lo + hi) * 0.5F;
        Vector3f wl = StanceFlexClientActions.bend(0, wristLen, 0, angle);
        Vector3f yL = new Vector3f(wl).normalize();
        Vector3f zL = new Vector3f(0, -yL.z, yL.y).normalize();
        Vector3f xL = new Vector3f(yL).cross(zL).normalize();

        Vector3f yW = new Vector3f(vec).div(dist);
        Vector3f proj = new Vector3f(poleHint).sub(new Vector3f(yW).mul(poleHint.dot(yW)));
        if (proj.lengthSquared() < 1.0E-6F) {
            proj.set(0, 0, 1).sub(new Vector3f(yW).mul(yW.z));
        }
        if (proj.lengthSquared() < 1.0E-6F) {
            proj.set(1, 0, 0).sub(new Vector3f(yW).mul(yW.x));
        }
        Vector3f zW = proj.normalize();
        Vector3f xW = new Vector3f(yW).cross(zW).normalize();

        Matrix3f rLocal = new Matrix3f(xL.x, xL.y, xL.z, yL.x, yL.y, yL.z, zL.x, zL.y, zL.z);
        Matrix3f rWorld = new Matrix3f(xW.x, xW.y, xW.z, yW.x, yW.y, yW.z, zW.x, zW.y, zW.z);
        Matrix3f r = rWorld.mul(rLocal.transpose());
        Matrix4f m = new Matrix4f().set(r).setTranslation(shoulder);
        return new ArmSolution(m, angle);
    }
}
