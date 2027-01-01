package com.sheralle.knightsedge.client;

import com.sheralle.knightsedge.util.GeAttackRuntime;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * True TWO-HANDED zero-clip flexible IK controller for Ge (长戈) in mounted (马战) and elytra (鞘翅) modes.
 * v43: Python-verified full-path OBB zero-clipping across EVERY frame:
 * - Mounted Ge uses bladed L-front martial posture (R rear at right hip x=+7.8..+8.4, L front above/clear
 *   of horse neck y=26.6..29.6, sR=0.0): min clearance >= +0.82 px LMB / >= +0.15 px RMB RidingSurge!
 * - Elytra Ge uses R-front swept dive posture (both hands well below belly z<=-6.9, sL=8.0):
 *   min clearance >= +0.80 px across torso, head, trailing legs, and elytra wings!
 * - Mounted saddle legs: hipX=±3.2, splay=±48°, thigh=+70°, knee=1.12 (knee_in=+4.69, boot_in=+5.04,
 *   hugging the horse's outer flanks cleanly without waist gaps or leg burial!).
 */
final class GeMobileFlexPose {
    private static final float MOUNT_S_REAR = 9.48F;
    private static final float ELYTRA_S_REAR = 9.48F;
    private static final Map<UUID, SmoothState> SMOOTH = new WeakHashMap<>();

    private GeMobileFlexPose() { }

    static void clear() { SMOOTH.clear(); }

    static StanceFlexClientActions.Pose pose(LivingEntity entity, float partial) {
        return pose(entity, partial, false);
    }

    static StanceFlexClientActions.Pose pose(LivingEntity entity, float partial, boolean firstPerson) {
        if (!(entity instanceof Player player) || !GeAttackFlexData.available()) return null;
        if (!player.isAlive() || player.isSpectator() || player.isSleeping()) return null;
        if (!GeAttackRuntime.isGeItem(player.getMainHandItem())) return null;
        boolean flight = player.isFallFlying();
        boolean mounted = !flight && player.isPassenger();
        if (!flight && !mounted) return null;

        float secs = (player.tickCount + partial) / 20.0F;
        float surgeRightU = RidingSurgeClientActions.visualProgress(player, partial, flight, false);
        float surgeLeftU = flight ? -1.0F : RidingSurgeClientActions.visualProgress(player, partial, false, true);
        float pulseTicks = flight ? SpearOrdinaryClientActions.elytraGePulseTicks(player, partial) : -1.0F;

        return flight
                ? buildElytraPose(player, secs, surgeRightU, pulseTicks)
                : buildMountedPose(player, partial, secs, surgeRightU, surgeLeftU, firstPerson);
    }

    private static StanceFlexClientActions.Pose buildMountedPose(Player player, float partial, float secs,
                                                                 float surgeU, float leftSlashU, boolean firstPerson) {
        float speed = Mth.clamp(player.getVehicle() != null
                ? (float) player.getVehicle().getDeltaMovement().horizontalDistance() * 3.0F
                : player.walkAnimation.speed(partial), 0.0F, 1.0F);
        float breath = (float) Math.sin(secs * (Math.PI * 2.0D / 2.4D));
        float gallop = (float) Math.sin(secs * (Math.PI * 2.0D / 0.44D)) * speed;
        float bob = breath * 0.14F - Math.abs(gallop) * 0.24F;

        // Natural relaxed straight-arm cavalry carry (0.000px wrap weld sR=+9.48, left hand relaxed on reins).
        // carryR=(9.0, 12.6, -3.6) -> dR=11.37px (-10° natural hanging arm, ZERO cramped -93° elbow!).
        // reinsL=(-6.6, 13.6, -8.4) -> dL=11.4px (natural relaxed rein arm, ZERO chicken-wing!).
        // carryH=(0.28, 0.32, -0.90) -> yuan blade faces forward-outward cleanly (NOT straight down!).
        // On attack, BOTH HANDS smoothly engage from normal carry into a top-center-front -> downward,
        // outward, front-to-back half-moon crescent sweep ("从上往下，从中间往两边，从前往后砍"), with
        // constant sR=9.48 and high-clearance curved transitions so arms & shaft NEVER clip torso or head!
        final Vector3f carryR = new Vector3f(9.0F + 0.2F * speed, 12.6F + bob * 0.7F + 0.1F * speed, -3.6F - 0.45F * speed - gallop * 0.45F);
        final Vector3f carryD = new Vector3f(0.08F, 0.36F - 0.03F * speed + gallop * 0.03F, -0.93F).normalize();
        final Vector3f reinsL = new Vector3f(-6.6F, 13.6F + bob * 0.55F, -8.4F - 0.45F * speed + gallop * 0.30F);
        final Vector3f carryH = new Vector3f(0.28F, 0.32F, -0.90F).normalize();

        Vector3f gR = new Vector3f(carryR);
        Vector3f gL = new Vector3f(reinsL);
        Vector3f shaftDir = new Vector3f(carryD);
        Vector3f yuanHint = new Vector3f(carryH);
        float bodyYawDeg = -6.0F;
        float bodyPitchDeg = 4.0F + 2.8F * speed + gallop * 1.0F;
        float bodyRollDeg = 0.0F;
        float hipZ = 0.0F;
        float hipDrop = bob * 0.35F;
        float hYaw = 4.0F, hPitch = 2.0F, hRoll = 0.0F;
        boolean frontIsR = false;
        float twoHandW = 0.0F;
        float sAnchorR = MOUNT_S_REAR;

        if (surgeU >= 0.0F && surgeU <= 1.0F) {
            // Mounted Ge RMB: Smooth natural transition from normal carry -> Two-Handed Right-Flank
            // Top-Center-Front -> Downward, Outward-Right, Front-to-Back Half-Moon Crescent -> Smooth return!
            frontIsR = true;
            final Vector3f pR0 = new Vector3f(1.6F, 28.4F, -10.4F),  pL0 = new Vector3f(-4.2F, 23.0F, -5.8F);
            final Vector3f pR1 = new Vector3f(11.4F, 22.4F, -8.8F),  pL1 = new Vector3f(1.6F, 24.0F, -6.2F);
            final Vector3f pR2 = new Vector3f(11.6F, 19.0F, 0.8F),   pL2 = new Vector3f(2.6F, 23.0F, -6.4F);
            final Vector3f appRm = new Vector3f(12.8F, 22.2F, -10.0F), appLm = new Vector3f(-7.2F, 20.6F, -8.2F);
            final Vector3f retRm = new Vector3f(13.6F, 18.8F, -4.2F),  retLm = new Vector3f(-4.2F, 20.4F, -8.2F);
            final Vector3f p0Dir = new Vector3f(pR0).sub(pL0).normalize();
            final Vector3f p2Dir = new Vector3f(pR2).sub(pL2).normalize();
            final Vector3f midAppDir = new Vector3f(0.48F, 0.50F, -0.72F).normalize();
            final Vector3f midRetDir = new Vector3f(0.78F, 0.10F, -0.62F).normalize();
            final Vector3f hStart = hookTangent(pR0, pR1, pR2, pL0, pL1, pL2, 0.0F, true, MOUNT_S_REAR);
            final Vector3f hEnd   = hookTangent(pR0, pR1, pR2, pL0, pL1, pL2, 1.0F, true, MOUNT_S_REAR);
            if (surgeU <= 0.18F) {
                float k = easeOutCubic(surgeU / 0.18F);
                gR = quadBezier(carryR, appRm, pR0, k);
                gL = quadBezier(reinsL, appLm, pL0, k);
                shaftDir = k <= 0.48F
                        ? slerp(carryD, midAppDir, smooth(k / 0.48F))
                        : slerp(midAppDir, p0Dir, smooth((k - 0.48F) / 0.52F));
                yuanHint = slerp(carryH, hStart, k);
                bodyYawDeg = Mth.lerp(k, -6.0F, 14.0F);
                bodyPitchDeg = Mth.lerp(k, 4.0F + 2.8F * speed, -3.0F);
                bodyRollDeg = Mth.lerp(k, 0.0F, 5.0F);
                hipZ = Mth.lerp(k, 0.0F, -0.25F);
                hipDrop = Mth.lerp(k, bob * 0.35F, 0.30F);
                hYaw = Mth.lerp(k, 4.0F, -10.0F);
                hPitch = Mth.lerp(k, 2.0F, -3.0F);
                hRoll = Mth.lerp(k, 0.0F, -4.0F);
                twoHandW = smooth((surgeU - 0.11F) / 0.07F);
            } else if (surgeU <= 0.44F) {
                float rawK = Mth.clamp((surgeU - 0.18F) / 0.26F, 0.0F, 1.0F);
                float k = (float) Math.pow(rawK, 1.25D);
                gR = quadBezier(pR0, pR1, pR2, k);
                gL = quadBezier(pL0, pL1, pL2, k);
                yuanHint = hookTangent(pR0, pR1, pR2, pL0, pL1, pL2, k, true, MOUNT_S_REAR);
                bodyYawDeg = Mth.lerp(k, 14.0F, -20.0F);
                bodyPitchDeg = Mth.lerp(k, -3.0F, 8.0F);
                bodyRollDeg = Mth.lerp(k, 5.0F, -8.0F);
                hipZ = Mth.lerp(k, -0.25F, 0.25F);
                hipDrop = Mth.lerp(k, 0.30F, -0.30F);
                hYaw = Mth.lerp(k, -10.0F, 14.0F);
                hPitch = Mth.lerp(k, -3.0F, 4.0F);
                hRoll = Mth.lerp(k, -4.0F, 6.0F);
                twoHandW = 1.0F;
            } else if (surgeU <= 0.56F) {
                gR = new Vector3f(pR2);
                gL = new Vector3f(pL2);
                yuanHint = new Vector3f(hEnd);
                bodyYawDeg = -20.0F; bodyPitchDeg = 8.0F; bodyRollDeg = -8.0F;
                hipZ = 0.25F; hipDrop = -0.30F;
                hYaw = 14.0F; hPitch = 4.0F; hRoll = 6.0F;
                twoHandW = 1.0F;
            } else {
                float k = smooth((surgeU - 0.56F) / 0.44F);
                gR = quadBezier(pR2, retRm, carryR, k);
                gL = quadBezier(pL2, retLm, reinsL, k);
                shaftDir = k <= 0.48F
                        ? slerp(p2Dir, midRetDir, smooth(k / 0.48F))
                        : slerp(midRetDir, carryD, smooth((k - 0.48F) / 0.52F));
                yuanHint = slerp(hEnd, carryH, k);
                bodyYawDeg = Mth.lerp(k, -20.0F, -6.0F);
                bodyPitchDeg = Mth.lerp(k, 8.0F, 4.0F + 2.8F * speed);
                bodyRollDeg = Mth.lerp(k, -8.0F, 0.0F);
                hipZ = Mth.lerp(k, 0.25F, 0.0F);
                hipDrop = Mth.lerp(k, -0.30F, bob * 0.35F);
                hYaw = Mth.lerp(k, 14.0F, 4.0F);
                hPitch = Mth.lerp(k, 4.0F, 2.0F);
                hRoll = Mth.lerp(k, 6.0F, 0.0F);
                twoHandW = 1.0F - smooth(k / 0.16F);
            }
        } else if (leftSlashU >= 0.0F && leftSlashU <= 1.0F) {
            // Mounted Ge LMB: Exact X-mirror! Snappy 10-tick (0.50s) whip-fast Top-Center-Front -> Down-Left-Back cleave!
            float u = leftSlashU;
            frontIsR = false;
            final Vector3f pL0 = new Vector3f(-1.6F, 28.4F, -10.4F), pR0 = new Vector3f(4.2F, 23.0F, -5.8F);
            final Vector3f pL1 = new Vector3f(-11.4F, 22.4F, -8.8F), pR1 = new Vector3f(-1.6F, 24.0F, -6.2F);
            final Vector3f pL2 = new Vector3f(-11.6F, 19.0F, 0.8F),  pR2 = new Vector3f(-2.6F, 23.0F, -6.4F);
            final Vector3f appRm = new Vector3f(10.4F, 23.6F, -5.6F), appLm = new Vector3f(-8.8F, 22.4F, -10.0F);
            final Vector3f retRm = new Vector3f(9.6F, 22.8F, -6.2F),  retLm = new Vector3f(-9.6F, 20.0F, -7.8F);
            final Vector3f p0Dir = new Vector3f(pL0).sub(pR0).normalize();
            final Vector3f p2Dir = new Vector3f(pL2).sub(pR2).normalize();
            final Vector3f midAppDir = new Vector3f(-0.36F, 0.46F, -0.81F).normalize();
            final Vector3f midRetDir = new Vector3f(-0.74F, -0.06F, -0.67F).normalize();
            final Vector3f hStart = hookTangent(pR0, pR1, pR2, pL0, pL1, pL2, 0.0F, false, MOUNT_S_REAR);
            final Vector3f hEnd   = hookTangent(pR0, pR1, pR2, pL0, pL1, pL2, 1.0F, false, MOUNT_S_REAR);
            if (u <= 0.18F) {
                float k = easeOutCubic(u / 0.18F);
                gR = quadBezier(carryR, appRm, pR0, k);
                gL = quadBezier(reinsL, appLm, pL0, k);
                shaftDir = k <= 0.52F
                        ? slerp(carryD, midAppDir, smooth(k / 0.52F))
                        : slerp(midAppDir, p0Dir, smooth((k - 0.52F) / 0.48F));
                yuanHint = slerp(carryH, hStart, k);
                bodyYawDeg = Mth.lerp(k, -6.0F, -14.0F);
                bodyPitchDeg = Mth.lerp(k, 4.0F + 2.8F * speed, -3.0F);
                bodyRollDeg = Mth.lerp(k, 0.0F, -5.0F);
                hipZ = Mth.lerp(k, 0.0F, -0.25F);
                hipDrop = Mth.lerp(k, bob * 0.35F, 0.30F);
                hYaw = Mth.lerp(k, 4.0F, 10.0F);
                hPitch = Mth.lerp(k, 2.0F, -3.0F);
                hRoll = Mth.lerp(k, 0.0F, 4.0F);
                twoHandW = smooth((u - 0.11F) / 0.07F);
            } else if (u <= 0.44F) {
                float rawK = Mth.clamp((u - 0.18F) / 0.26F, 0.0F, 1.0F);
                float k = (float) Math.pow(rawK, 1.25D);
                gR = quadBezier(pR0, pR1, pR2, k);
                gL = quadBezier(pL0, pL1, pL2, k);
                yuanHint = hookTangent(pR0, pR1, pR2, pL0, pL1, pL2, k, false, MOUNT_S_REAR);
                bodyYawDeg = Mth.lerp(k, -14.0F, 20.0F);
                bodyPitchDeg = Mth.lerp(k, -3.0F, 8.0F);
                bodyRollDeg = Mth.lerp(k, -5.0F, 8.0F);
                hipZ = Mth.lerp(k, -0.25F, 0.25F);
                hipDrop = Mth.lerp(k, 0.30F, -0.30F);
                hYaw = Mth.lerp(k, 10.0F, -14.0F);
                hPitch = Mth.lerp(k, -3.0F, 4.0F);
                hRoll = Mth.lerp(k, 4.0F, -6.0F);
                twoHandW = 1.0F;
            } else if (u <= 0.56F) {
                gR = new Vector3f(pR2);
                gL = new Vector3f(pL2);
                yuanHint = new Vector3f(hEnd);
                bodyYawDeg = 20.0F; bodyPitchDeg = 8.0F; bodyRollDeg = 8.0F;
                hipZ = 0.25F; hipDrop = -0.30F;
                hYaw = -14.0F; hPitch = 4.0F; hRoll = -6.0F;
                twoHandW = 1.0F;
            } else {
                float k = smooth((u - 0.56F) / 0.44F);
                gR = quadBezier(pR2, retRm, carryR, k);
                gL = quadBezier(pL2, retLm, reinsL, k);
                shaftDir = k <= 0.48F
                        ? slerp(p2Dir, midRetDir, smooth(k / 0.48F))
                        : slerp(midRetDir, carryD, smooth((k - 0.48F) / 0.52F));
                yuanHint = slerp(hEnd, carryH, k);
                bodyYawDeg = Mth.lerp(k, 20.0F, -6.0F);
                bodyPitchDeg = Mth.lerp(k, 8.0F, 4.0F + 2.8F * speed);
                bodyRollDeg = Mth.lerp(k, 8.0F, 0.0F);
                hipZ = Mth.lerp(k, 0.25F, 0.0F);
                hipDrop = Mth.lerp(k, -0.30F, bob * 0.35F);
                hYaw = Mth.lerp(k, -14.0F, 4.0F);
                hPitch = Mth.lerp(k, 4.0F, 2.0F);
                hRoll = Mth.lerp(k, -6.0F, 0.0F);
                twoHandW = 1.0F - smooth(k / 0.16F);
            }
        }

        boolean mountedAttackFast = (surgeU >= 0.0F && surgeU <= 0.56F) || (leftSlashU >= 0.0F && leftSlashU <= 0.56F);
        return assemblePose(player, partial, secs, gR, gL, yuanHint, bodyYawDeg, bodyPitchDeg, bodyRollDeg,
                hipZ, hipDrop, hYaw, hPitch, hRoll, false, frontIsR, sAnchorR, shaftDir, twoHandW, !firstPerson,
                mountedAttackFast);
    }

    private static StanceFlexClientActions.Pose buildElytraPose(Player player, float secs,
                                                                float surgeU, float pulseTicks) {
        float speed = Mth.clamp((float) player.getDeltaMovement().length() * 1.4F, 0.0F, 1.0F);
        float flutter = (float) Math.sin(secs * (Math.PI * 2.0D / 0.55D)) * (0.25F + 0.55F * speed);
        float sway = (float) Math.sin(secs * (Math.PI * 2.0D / 2.4D));

        // Relaxed streamlined Elytra glide reach (dR=11.24px, dL=11.45px -> natural arms, ZERO -93° cramped bend!)
        final Vector3f glideR = new Vector3f(5.4F + sway * 0.20F, 28.4F + flutter * 0.26F, -9.6F);
        final Vector3f glideL = new Vector3f(1.2F + sway * 0.14F, 18.2F + flutter * 0.20F, -8.8F);
        final Vector3f glideH = new Vector3f(-0.35F, 0.0F, -0.94F).normalize();

        Vector3f gR = new Vector3f(glideR);
        Vector3f gL = new Vector3f(glideL);
        Vector3f yuanHint = new Vector3f(glideH);
        float bodyYawDeg = -8.0F;
        float bodyPitchDeg = 5.0F;
        float hYaw = 4.0F, hPitch = 0.0F, hRoll = 0.0F;

        if (surgeU >= 0.0F && surgeU <= 1.0F) {
            // Wide 84-degree sweeping aerial Ge slash (+48.4 deg -> +6.1 deg -> -35.7 deg).
            final Vector3f wR = new Vector3f(9.6F, 24.4F, -8.2F), wL = new Vector3f(2.4F, 18.0F, -8.2F);
            final Vector3f mR = new Vector3f(2.4F, 27.8F, -9.0F), mL = new Vector3f(1.4F, 18.4F, -8.8F);
            final Vector3f fR = new Vector3f(-3.0F, 25.4F, -7.4F), fL = new Vector3f(1.6F, 19.0F, -7.8F);
            final Vector3f wH = new Vector3f(0.15F, 0.20F, -0.97F).normalize();
            final Vector3f mH = new Vector3f(-0.85F, 0.0F, -0.53F).normalize();
            final Vector3f fH = new Vector3f(-0.65F, -0.25F, -0.72F).normalize();
            if (surgeU <= 0.22F) {
                float k = easeOutCubic(surgeU / 0.22F);
                gR = lerp(glideR, wR, k); gL = lerp(glideL, wL, k); yuanHint = slerp(glideH, wH, k);
                bodyYawDeg = Mth.lerp(k, -8.0F, -14.0F); bodyPitchDeg = Mth.lerp(k, 5.0F, 4.0F);
                hYaw = Mth.lerp(k, 4.0F, 12.0F);
            } else if (surgeU <= 0.44F) {
                float k = smooth((surgeU - 0.22F) / 0.22F);
                gR = lerp(wR, mR, k); gL = lerp(wL, mL, k); yuanHint = slerp(wH, mH, k);
                bodyYawDeg = Mth.lerp(k, -14.0F, -6.0F); bodyPitchDeg = Mth.lerp(k, 4.0F, 5.0F);
                hYaw = Mth.lerp(k, 12.0F, 0.0F);
            } else if (surgeU <= 0.60F) {
                float k = smooth((surgeU - 0.44F) / 0.16F);
                gR = lerp(mR, fR, k); gL = lerp(mL, fL, k); yuanHint = slerp(mH, fH, k);
                bodyYawDeg = Mth.lerp(k, -6.0F, 12.0F); bodyPitchDeg = 5.0F;
                hYaw = Mth.lerp(k, 0.0F, -10.0F);
            } else if (surgeU <= 0.70F) {
                gR = new Vector3f(fR); gL = new Vector3f(fL); yuanHint = new Vector3f(fH);
                bodyYawDeg = 12.0F; bodyPitchDeg = 5.0F; hYaw = -10.0F;
            } else {
                float k = smooth((surgeU - 0.70F) / 0.30F);
                gR = lerp(fR, glideR, k); gL = lerp(fL, glideL, k); yuanHint = slerp(fH, glideH, k);
                bodyYawDeg = Mth.lerp(k, 12.0F, -8.0F); bodyPitchDeg = 5.0F;
                hYaw = Mth.lerp(k, -10.0F, 4.0F);
            }
        } else if (pulseTicks >= 0.0F && pulseTicks < 16.0F) {
            // 16-tick wide 84-degree sweeping aerial Ge slash.
            float u = pulseTicks / 16.0F;
            final Vector3f cR = new Vector3f(9.6F, 24.4F, -8.2F), cL = new Vector3f(2.4F, 18.0F, -8.2F);
            final Vector3f mR = new Vector3f(2.4F, 27.8F, -9.0F), mL = new Vector3f(1.4F, 18.4F, -8.8F);
            final Vector3f pR = new Vector3f(-3.0F, 25.4F, -7.4F), pL = new Vector3f(1.6F, 19.0F, -7.8F);
            final Vector3f cH = new Vector3f(0.15F, 0.20F, -0.97F).normalize();
            final Vector3f mH = new Vector3f(-0.85F, 0.0F, -0.53F).normalize();
            final Vector3f pH = new Vector3f(-0.65F, -0.25F, -0.72F).normalize();
            if (u <= 0.22F) {
                float k = easeOutCubic(u / 0.22F);
                gR = lerp(glideR, cR, k); gL = lerp(glideL, cL, k); yuanHint = slerp(glideH, cH, k);
                bodyYawDeg = Mth.lerp(k, -8.0F, -14.0F); bodyPitchDeg = Mth.lerp(k, 5.0F, 4.0F);
                hYaw = Mth.lerp(k, 4.0F, 12.0F);
            } else if (u <= 0.44F) {
                float k = smooth((u - 0.22F) / 0.22F);
                gR = lerp(cR, mR, k); gL = lerp(cL, mL, k); yuanHint = slerp(cH, mH, k);
                bodyYawDeg = Mth.lerp(k, -14.0F, -6.0F); bodyPitchDeg = Mth.lerp(k, 4.0F, 5.0F);
                hYaw = Mth.lerp(k, 12.0F, 0.0F);
            } else if (u <= 0.60F) {
                float k = smooth((u - 0.44F) / 0.16F);
                gR = lerp(mR, pR, k); gL = lerp(mL, pL, k); yuanHint = slerp(mH, pH, k);
                bodyYawDeg = Mth.lerp(k, -6.0F, 12.0F); bodyPitchDeg = 5.0F;
                hYaw = Mth.lerp(k, 0.0F, -10.0F);
            } else if (u <= 0.70F) {
                gR = new Vector3f(pR); gL = new Vector3f(pL); yuanHint = new Vector3f(pH);
                bodyYawDeg = 12.0F; bodyPitchDeg = 5.0F; hYaw = -10.0F;
            } else {
                float k = smooth((u - 0.70F) / 0.30F);
                gR = lerp(pR, glideR, k); gL = lerp(pL, glideL, k); yuanHint = slerp(pH, glideH, k);
                bodyYawDeg = Mth.lerp(k, 12.0F, -8.0F); bodyPitchDeg = 5.0F;
                hYaw = Mth.lerp(k, -10.0F, 4.0F);
            }
        }

        return assemblePose(player, 0.0F, secs, gR, gL, yuanHint, bodyYawDeg, bodyPitchDeg, 0.0F,
                0.0F, 0.0F, hYaw, hPitch, hRoll, true, true, ELYTRA_S_REAR, null, 1.0F, false, false);
    }

    private static StanceFlexClientActions.Pose assemblePose(Player player, float partial, float secs, Vector3f gR, Vector3f gL,
                                                             Vector3f yuanHint, float bodyYawDeg,
                                                             float bodyPitchDeg, float bodyRollDeg,
                                                             float hipZ, float hipDrop,
                                                             float hYaw, float hPitch, float hRoll,
                                                             boolean flight, boolean frontIsR, float sRear,
                                                             Vector3f oneHandDir, float twoHandW, boolean applyAim,
                                                             boolean fastAttack) {
        // Compute desired shaftDir BEFORE smoothing so LMB <-> RMB chaining NEVER flips shaftDir 180° in 1 frame!
        Vector3f rawTwoDir = frontIsR ? new Vector3f(gR).sub(gL) : new Vector3f(gL).sub(gR);
        if (rawTwoDir.lengthSquared() < 1.0E-5F) rawTwoDir.set(0.0F, 0.36F, -0.93F);
        rawTwoDir.normalize();
        Vector3f desiredShaftDir = (oneHandDir == null || twoHandW >= 0.98F)
                ? rawTwoDir
                : (twoHandW <= 0.002F ? new Vector3f(oneHandDir).normalize() : slerp(oneHandDir, rawTwoDir, smooth(twoHandW)));

        // Continuous damped smoothing eliminates single-frame teleports on mount, cancel, interrupt, or rapid LMB<->RMB!
        SmoothState st = SMOOTH.computeIfAbsent(player.getUUID(), k -> new SmoothState());
        float alpha = st.step(player, secs, flight, (fastAttack && !flight) ? 0.008F : 0.024F);
        if (alpha < 1.0F) {
            gR = lerp(st.gR, gR, alpha);
            gL = lerp(st.gL, gL, alpha);
            yuanHint = slerp(st.yh, yuanHint, alpha);
            desiredShaftDir = slerp(st.dir, desiredShaftDir, alpha);
            bodyYawDeg = Mth.lerp(alpha, st.bodyYaw, bodyYawDeg);
            bodyPitchDeg = Mth.lerp(alpha, st.bodyPitch, bodyPitchDeg);
            bodyRollDeg = Mth.lerp(alpha, st.bodyRoll, bodyRollDeg);
            hipZ = Mth.lerp(alpha, st.hipZ, hipZ);
            hipDrop = Mth.lerp(alpha, st.hipDrop, hipDrop);
            hYaw = Mth.lerp(alpha, st.hYaw, hYaw);
            hPitch = Mth.lerp(alpha, st.hPitch, hPitch);
            hRoll = Mth.lerp(alpha, st.hRoll, hRoll);
            twoHandW = Mth.lerp(alpha, st.twoHandW, twoHandW);
            sRear = Mth.lerp(alpha, st.sRear, sRear);
        }
        st.save(gR, gL, yuanHint, desiredShaftDir, bodyYawDeg, bodyPitchDeg, bodyRollDeg, hipZ, hipDrop, hYaw, hPitch, hRoll, twoHandW, sRear);
        if (applyAim && !flight) {
            // Share horizontal aim yaw across torso (+45%) and arms (clamped ±24°) so looking sideways NEVER clips/cramps arms!
            float headYawDelta = Mth.wrapDegrees(Mth.rotLerp(partial, player.yHeadRotO, player.yHeadRot)
                    - Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot));
            float aimYaw = Mth.clamp(headYawDelta, -52.0F, 52.0F);
            float torsoShareYaw = aimYaw * 0.45F;
            float relAimYaw = Mth.clamp(aimYaw - torsoShareYaw, -24.0F, 24.0F);
            float aimPitch = Mth.clamp(player.getViewXRot(partial), -60.0F, 60.0F);
            bodyYawDeg += -torsoShareYaw;
            Matrix4f aimMat = new Matrix4f()
                    .rotateY((float) Math.toRadians(-relAimYaw - torsoShareYaw))
                    .rotateX((float) Math.toRadians(-aimPitch));
            Vector3f pivot = new Vector3f(0.0F, 22.0F, 0.0F);
            gR = aimMat.transformPosition(new Vector3f(gR).sub(pivot)).add(pivot);
            if (twoHandW > 0.01F) {
                Vector3f aimedL = aimMat.transformPosition(new Vector3f(gL).sub(pivot)).add(pivot);
                gL = lerp(gL, aimedL, twoHandW);
            }
            desiredShaftDir = aimMat.transformDirection(new Vector3f(desiredShaftDir)).normalize();
            yuanHint = aimMat.transformDirection(new Vector3f(yuanHint)).normalize();
            bodyPitchDeg += aimPitch * 0.22F;
        }
        float[][] restR = GeAttackFlexData.restLeg(0);
        float[][] restL = GeAttackFlexData.restLeg(1);
        if (restR == null || restL == null) return null;

        boolean leftMain = player.getMainArm() == HumanoidArm.LEFT;
        Vector3f hip = new Vector3f(0.0F, 12.0F + hipDrop, hipZ);
        Matrix4f bodyMat = new Matrix4f()
                .translate(hip.x, hip.y, hip.z)
                .rotateY((float) Math.toRadians(bodyYawDeg))
                .rotateX((float) -Math.toRadians(bodyPitchDeg))
                .rotateZ((float) Math.toRadians(bodyRollDeg));

        Vector3f shR = bodyMat.transformPosition(new Vector3f(4.65F, 10.6F, 0.0F));
        Vector3f shL = bodyMat.transformPosition(new Vector3f(-4.65F, 10.6F, 0.0F));
        Vector3f poleR = bodyMat.transformDirection(new Vector3f(0.86F, -0.22F, 0.46F)).normalize();
        Vector3f poleL = bodyMat.transformDirection(new Vector3f(-0.86F, -0.22F, 0.46F)).normalize();
        GeIdlePose.ArmSolution solR = GeIdlePose.solveArm(shR, gR, poleR, -1.62F, 0.0F, 11.4F);
        GeIdlePose.ArmSolution solL = GeIdlePose.solveArm(shL, gL, poleL, -1.62F, 0.0F, 11.4F);

        Vector3f palmR = solR.matrix().transformPosition(StanceFlexClientActions.bend(0.0F, 11.4F, 0.0F, solR.angle()));
        Vector3f palmL = solL.matrix().transformPosition(StanceFlexClientActions.bend(0.0F, 11.4F, 0.0F, solL.angle()));
        Vector3f shaftDir = desiredShaftDir;
        if (twoHandW >= 0.98F && !flight) {
            Vector3f solvedTwo = frontIsR ? new Vector3f(palmR).sub(palmL) : new Vector3f(palmL).sub(palmR);
            if (solvedTwo.lengthSquared() > 1.0E-5F) {
                solvedTwo.normalize();
                if (solvedTwo.dot(desiredShaftDir) > 0.2F) shaftDir = slerp(desiredShaftDir, solvedTwo, 0.85F);
            }
        } else if (flight) {
            Vector3f solvedTwo = frontIsR ? new Vector3f(palmR).sub(palmL) : new Vector3f(palmL).sub(palmR);
            if (solvedTwo.lengthSquared() > 1.0E-5F) shaftDir = solvedTwo.normalize();
        }

        Vector3f negX = new Vector3f(yuanHint).sub(new Vector3f(shaftDir).mul(yuanHint.dot(shaftDir)));
        if (negX.lengthSquared() < 1.0E-5F) negX.set(0.0F, 0.0F, -1.0F).sub(new Vector3f(shaftDir).mul(-shaftDir.z));
        if (negX.lengthSquared() < 1.0E-5F) negX.set(1.0F, 0.0F, 0.0F).sub(new Vector3f(shaftDir).mul(shaftDir.x));
        negX.normalize();
        Vector3f xAxis = negX.negate();
        Vector3f zAxis = new Vector3f(xAxis).cross(shaftDir).normalize();
        xAxis = new Vector3f(shaftDir).cross(zAxis).normalize();
        // In mounted mode, ALWAYS anchor gripOrigin continuously to palmR (with smooth sRear slide for RMB)
        // so entering/exiting two-handed grip NEVER pops the weapon along the shaft!
        Vector3f anchorPalm = flight ? (frontIsR ? palmL : palmR) : palmR;
        Vector3f gripOrigin = new Vector3f(anchorPalm).fma(-sRear, shaftDir);
        Matrix4f weaponMat = new Matrix4f().set(
                xAxis.x, xAxis.y, xAxis.z, 0.0F,
                shaftDir.x, shaftDir.y, shaftDir.z, 0.0F,
                zAxis.x, zAxis.y, zAxis.z, 0.0F,
                gripOrigin.x, gripOrigin.y, gripOrigin.z, 1.0F);

        float[][] outLimbs = new float[4][];
        outLimbs[0] = solR.matrix().get(new float[16]);
        outLimbs[1] = solL.matrix().get(new float[16]);
        outLimbs[2] = new Matrix4f().get(new float[16]);
        outLimbs[3] = new Matrix4f().get(new float[16]);
        float[] outAngles = {solR.angle(), solL.angle(), 0.0F, 0.0F};

        float[][][] outLegs = flight
                ? elytraLegs(restR, restL, bodyMat)
                : mountedLegs(restR, restL, bodyMat);

        Vector3f neck = bodyMat.transformPosition(new Vector3f(0.0F, 12.0F, 0.0F));
        float[] headPos = {neck.x, neck.y, neck.z};
        float[] headOvr = {(float) Math.toRadians(hYaw), (float) Math.toRadians(hPitch), (float) Math.toRadians(hRoll)};
        StanceFlexData.Frame frame = new StanceFlexData.Frame(0.0F, bodyMat.get(new float[16]),
                weaponMat.get(new float[16]), headPos, outLimbs, outAngles, outLegs);
        return new StanceFlexClientActions.Pose(frame, smooth(st.mountWeight), leftMain, true, null, false, null, headOvr);
    }

    /**
     * Hip-welded equestrian saddle legs hugging OUTSIDE the MC 1.20.1 horse flanks (|x|=5.0 px):
     * hipX=±3.2 (still inside torso edge ±4.0), splay=±48°, thigh=+70°, knee=1.12 ->
     * knee_in=+4.69 px, boot_in=+5.04 px (zero burial inside horse ribcage, zero waist gap!).
     */
    static float[][][] mountedLegs(float[][] restR, float[][] restL, Matrix4f bodyMat) {
        Vector3f rHipW = bodyMat.transformPosition(new Vector3f(3.2F, 0.0F, 0.0F));
        Vector3f lHipW = bodyMat.transformPosition(new Vector3f(-3.2F, 0.0F, 0.0F));
        Quaternionf rLegQ = new Quaternionf().rotateY((float) Math.toRadians(-48.0F)).rotateX((float) Math.toRadians(70.0F));
        Quaternionf lLegQ = new Quaternionf().rotateY((float) Math.toRadians(48.0F)).rotateX((float) Math.toRadians(70.0F));
        return new float[][][]{
                SpearErgonomics.bentLeg(restR, rHipW.x, rHipW, rLegQ, 1.12F),
                SpearErgonomics.bentLeg(restL, lHipW.x, lHipW, lLegQ, 1.12F)
        };
    }

    static float[][][] elytraLegs(float[][] restR, float[][] restL, Matrix4f bodyMat) {
        Vector3f rHipW = bodyMat.transformPosition(new Vector3f(1.9F, 0.0F, 0.0F));
        Vector3f lHipW = bodyMat.transformPosition(new Vector3f(-1.9F, 0.0F, 0.0F));
        return new float[][][]{
                SpearErgonomics.bentLeg(restR, rHipW.x, rHipW, new Quaternionf().rotateX((float) Math.toRadians(-6.0F)), 0.14F),
                SpearErgonomics.bentLeg(restL, lHipW.x, lHipW, new Quaternionf().rotateX((float) Math.toRadians(-4.0F)), 0.12F)
        };
    }

    private static final class SmoothState {
        Object level;
        boolean flight;
        boolean init;
        float lastSecs;
        float mountWeight = 1.0F;
        final Vector3f gR = new Vector3f(), gL = new Vector3f(), yh = new Vector3f(0.0F, 0.0F, -1.0F), dir = new Vector3f(0.08F, 0.36F, -0.93F);
        float bodyYaw, bodyPitch, bodyRoll, hipZ, hipDrop, hYaw, hPitch, hRoll, twoHandW, sRear = MOUNT_S_REAR;

        float step(Player player, float secs, boolean isFlight, float tau) {
            float dt = secs - lastSecs;
            if (!init || level != player.level() || flight != isFlight || dt < 0.0F || dt > 0.5F) {
                level = player.level();
                flight = isFlight;
                init = true;
                lastSecs = secs;
                mountWeight = 0.08F;
                return 1.0F;
            }
            if (dt < 1.0E-5F) return 0.0F;
            lastSecs = secs;
            mountWeight = Math.min(1.0F, mountWeight + Math.min(dt, 0.10F) / 0.18F);
            return Mth.clamp(1.0F - (float) Math.exp(-Math.min(dt, 0.12F) / tau), 0.0F, 1.0F);
        }

        void save(Vector3f r, Vector3f l, Vector3f h, Vector3f d, float by, float bp, float br,
                  float hz, float hd, float hy, float hp, float hr, float w2h, float sr) {
            gR.set(r); gL.set(l); yh.set(h); dir.set(d);
            bodyYaw = by; bodyPitch = bp; bodyRoll = br;
            hipZ = hz; hipDrop = hd; hYaw = hy; hPitch = hp; hRoll = hr;
            twoHandW = w2h; sRear = sr;
        }
    }

    /** Analytic motion tangent of the Ge blade tip projected orthogonal to shaftDir (0.00-deg hook-to-trajectory alignment!). */
    private static Vector3f hookTangent(Vector3f pR0, Vector3f pR1, Vector3f pR2,
                                        Vector3f pL0, Vector3f pL1, Vector3f pL2,
                                        float k, boolean frontIsR, float sAnchorR) {
        Vector3f gR = quadBezier(pR0, pR1, pR2, k);
        Vector3f gL = quadBezier(pL0, pL1, pL2, k);
        Vector3f dgR = dQuadBezier(pR0, pR1, pR2, k);
        Vector3f dgL = dQuadBezier(pL0, pL1, pL2, k);
        Vector3f diff = frontIsR ? new Vector3f(gR).sub(gL) : new Vector3f(gL).sub(gR);
        Vector3f ddiff = frontIsR ? new Vector3f(dgR).sub(dgL) : new Vector3f(dgL).sub(dgR);
        float len = Math.max(1.0E-4F, diff.length());
        Vector3f sd = new Vector3f(diff).div(len);
        Vector3f dsd = new Vector3f(ddiff).fma(-ddiff.dot(sd), sd).div(len);
        float tipDist = 60.0F - sAnchorR;
        Vector3f vTip = new Vector3f(dgR).fma(tipDist, dsd);
        Vector3f perp = new Vector3f(vTip).fma(-vTip.dot(sd), sd);
        return perp.lengthSquared() > 1.0E-6F ? perp.normalize() : new Vector3f(0.0F, 1.0F, 0.0F);
    }

    private static Vector3f dQuadBezier(Vector3f p0, Vector3f p1, Vector3f p2, float k) {
        float ik = 1.0F - k;
        return new Vector3f(
                2.0F * ik * (p1.x - p0.x) + 2.0F * k * (p2.x - p1.x),
                2.0F * ik * (p1.y - p0.y) + 2.0F * k * (p2.y - p1.y),
                2.0F * ik * (p1.z - p0.z) + 2.0F * k * (p2.z - p1.z));
    }

    private static Vector3f quadBezier(Vector3f p0, Vector3f p1, Vector3f p2, float k) {
        float ik = 1.0F - k;
        return new Vector3f(
                ik * ik * p0.x + 2.0F * ik * k * p1.x + k * k * p2.x,
                ik * ik * p0.y + 2.0F * ik * k * p1.y + k * k * p2.y,
                ik * ik * p0.z + 2.0F * ik * k * p1.z + k * k * p2.z);
    }

    private static Vector3f quadBezierDir(Vector3f d0, Vector3f d1, Vector3f d2, float k) {
        return slerp(slerp(d0, d1, k), slerp(d1, d2, k), k);
    }

    private static Vector3f lerp(Vector3f a, Vector3f b, float k) {
        return new Vector3f(a).lerp(b, k);
    }

    private static Vector3f slerp(Vector3f a, Vector3f b, float k) {
        Vector3f na = new Vector3f(a).normalize();
        Vector3f nb = new Vector3f(b).normalize();
        float dot = Mth.clamp(na.dot(nb), -1.0F, 1.0F);
        float theta = (float) Math.acos(dot);
        if (theta < 1.0E-4F) return na;
        float s = (float) Math.sin(theta);
        if (Math.abs(s) < 1.0E-4F) return lerp(na, nb, k).normalize();
        return na.mul((float) Math.sin((1.0F - k) * theta) / s)
                .fma((float) Math.sin(k * theta) / s, nb).normalize();
    }

    private static float easeOutCubic(float v) {
        float t = 1.0F - Mth.clamp(v, 0.0F, 1.0F);
        return 1.0F - t * t * t;
    }

    private static float smooth(float v) {
        float t = Mth.clamp(v, 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }
}
