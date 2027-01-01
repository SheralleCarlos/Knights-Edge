package com.sheralle.knightsedge.client;

import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.util.GeAttackRuntime;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Zero-clip right-side cavalry & elytra flex controller for non-Ge Spear items (长矛马战 & 鞘翅).
 * v44: Fixes the v43 instant pop/teleport on mounted RMB charge!
 * - Drives the full 5-phase server-clock cavalry lance charge curve:
 *   CHARGE_UP (0.00-0.60s) -> DASH (0.60-0.70s) -> THRUST_DELAY (0.70-0.75s)
 *   -> THRUST (0.75-0.90s axial punch) -> RECOVER (0.90-1.60s smooth ease-back to carry).
 *   Full-path clearance outside horse flank and neck.
 * - Applies a per-player continuous exponential damper (dt-clamped) so carry <-> charge <-> LMB
 *   transitions, early cancels, and rapid repeats NEVER teleport/pop in a single frame.
 */
final class SpearMobileFlexPose {
    private static final float S_REAR = 5.34F;
    private static final Map<UUID, SmoothState> SMOOTH = new WeakHashMap<>();

    private SpearMobileFlexPose() { }

    static void clear() { SMOOTH.clear(); }

    static StanceFlexClientActions.Pose pose(LivingEntity entity, float partial) {
        return pose(entity, partial, false);
    }

    static StanceFlexClientActions.Pose pose(LivingEntity entity, float partial, boolean firstPerson) {
        if (!(entity instanceof Player player) || !GeAttackFlexData.available()) return null;
        if (!player.isAlive() || player.isSpectator() || player.isSleeping()) return null;
        if (!(player.getMainHandItem().getItem() instanceof SpearItem)) return null;
        if (GeAttackRuntime.isGeItem(player.getMainHandItem())) return null;
        if (ShieldSpearClientActions.shield(player.getOffhandItem())) return null;
        boolean holdingElytra = player.isFallFlying()
                && com.sheralle.knightsedge.event.ElytraLanceEvents.isHoldingElytraLance(player);
        if (!player.isFallFlying() && !player.isPassenger()) return null;

        float secs = (player.tickCount + partial) / 20.0F;
        return player.isFallFlying()
                ? buildElytra(player, secs, partial, firstPerson, holdingElytra)
                : buildMounted(player, secs, partial, firstPerson);
    }

    private static StanceFlexClientActions.Pose buildMounted(Player player, float secs, float partial, boolean firstPerson) {
        float rawHoriz = player.getVehicle() != null
                ? (float) player.getVehicle().getDeltaMovement().horizontalDistance()
                : 0.0F;
        float speed = Mth.clamp(Math.max(rawHoriz * 3.8F, player.walkAnimation.speed(partial)), 0.0F, 1.0F);
        float breath = (float) Math.sin(secs * (Math.PI * 2.0D / 2.4D));
        float gallop = (float) Math.sin(secs * (Math.PI * 2.0D / 0.44D)) * speed;
        float bob = breath * 0.16F - Math.abs(gallop) * 0.36F;

        // Natural extended-arm mounted carry pose:
        // Shoulder at (4.65, 22.6, 0), armLen=11.4 -> unclamped range d in [7.86..11.40] px!
        // carryR=(7.0, 12.2, -3.4) -> dR=11.13px (natural -28° relaxed elbow hanging beside saddle).
        // reinsL=(-3.8, 16.0, -8.4) -> dL=9.64px (natural relaxed forearm holding reins forward over neck).
        // Pure right-hand leather-wrap weld (sR=+5.34px, 0.000px slip, ZERO throw, ZERO chop!).
        final Vector3f carryR = new Vector3f(
                8.2F + 0.2F * speed,
                12.4F + bob * 0.70F + 0.2F * speed,
                -3.5F - 0.45F * speed - gallop * 0.50F);
        final Vector3f carryD = new Vector3f(
                0.02F,
                0.24F - 0.04F * speed + gallop * 0.035F,
                -0.97F).normalize();
        final Vector3f reinsL = new Vector3f(
                -6.4F,
                13.6F + bob * 0.55F,
                -8.4F - 0.45F * speed + gallop * 0.30F);

        // Elevated first-person mounted spear (+24.8 deg carry -> +13.9 deg couch -> +9.2/+8.6 deg thrust):
        // Sits gracefully on the right side without blocking crosshair or lying flat across the screen!
        final Vector3f fpCarryR = new Vector3f(6.2F, 19.2F + bob * 0.36F, -6.2F - 0.28F * speed - gallop * 0.30F);
        final Vector3f fpCarryD = new Vector3f(-0.06F, 0.42F + gallop * 0.018F, -0.905F).normalize();
        final Vector3f fpCoilR  = new Vector3f(6.8F, 19.8F, -3.8F);
        final Vector3f fpCoilD  = new Vector3f(-0.08F, 0.24F, -0.967F).normalize();
        final Vector3f fpThrsR  = new Vector3f(5.6F, 21.0F, -10.4F);
        final Vector3f fpThrsD  = new Vector3f(-0.08F, 0.16F, -0.984F).normalize();

        Vector3f gR = new Vector3f(carryR);
        Vector3f gL = new Vector3f(reinsL);
        Vector3f spearDir = new Vector3f(carryD);
        Vector3f fpR = new Vector3f(fpCarryR);
        Vector3f fpDir = new Vector3f(fpCarryD);
        final float idleBodyYaw = -8.0F - 2.0F * speed;
        final float idleBodyPitch = 4.0F + 4.5F * speed + gallop * 1.4F;
        final float idleHipZ = -0.15F * speed;
        float bodyYawDeg = idleBodyYaw;
        float bodyPitchDeg = idleBodyPitch;
        float hipZ = idleHipZ;
        float hipDrop = bob * 0.42F;
        float hYaw = 4.0F, hPitch = 1.0F;

        float chargeSec = MountedSpearClientActions.chargeSeconds(player, partial);
        float pulseTicks = MountedSpearClientActions.mountedSpearPulseTicks(player, partial);
        final Vector3f coilR   = new Vector3f(7.8F, 15.2F + bob * 0.3F, 4.4F);
        final Vector3f dashR   = new Vector3f(7.8F, 14.4F + bob * 0.25F, 2.4F);
        final Vector3f gatherR = new Vector3f(7.8F, 15.0F, 3.8F);
        final Vector3f thrustR = new Vector3f(6.6F, 18.0F, -13.6F);
        final Vector3f thrustD = new Vector3f(0.02F, 0.08F, -0.996F).normalize();
        final Vector3f coilL   = new Vector3f(-3.8F, 15.8F, -8.4F);
        final Vector3f thrustL = new Vector3f(-3.6F, 16.8F, -9.2F);

        if (chargeSec >= 0.0F) {
            // Extended snap-thrust mounted charge pose:
            // - Removed ALL high-frequency sin(58/72 Hz) jitter oscillators (pure smooth curves!).
            // - Extended lance punch to dR≈11.12px (-28° crisp armored arm) with outward elbow pole.
            // - Arm reach stays within [8.88..11.13] px across all keyframes and substeps.
            final Vector3f cCoilR   = new Vector3f(8.0F, 14.0F, 4.0F);
            final Vector3f cCoilL   = new Vector3f(-3.8F, 15.6F, -9.4F);
            final Vector3f cThrsR   = new Vector3f(6.2F, 18.2F, -16.2F);
            final Vector3f cThrsL   = new Vector3f(-3.6F, 15.8F, -11.4F);
            final Vector3f cDrivR   = new Vector3f(6.2F, 18.3F, -16.4F);
            final Vector3f cDrivL   = new Vector3f(-3.6F, 15.9F, -11.6F);
            final Vector3f brakeR   = new Vector3f(6.5F, 17.9F, -15.8F);
            final Vector3f brakeL   = new Vector3f(-3.6F, 15.6F, -11.2F);
            final Vector3f flatD    = new Vector3f(0.02F, 0.04F, -0.999F).normalize();
            final Vector3f fpLance  = new Vector3f(5.0F, 21.4F, -12.0F);
            final Vector3f fpDrive  = new Vector3f(4.9F, 21.5F, -12.4F);
            final Vector3f fpBrake  = new Vector3f(5.5F, 20.9F, -10.6F);
            final Vector3f fpFlatD  = new Vector3f(-0.08F, 0.15F, -0.985F).normalize();
            if (chargeSec <= 0.60F) {
                float k = smooth(chargeSec / 0.60F);
                gR = arcLerp(carryR, cCoilR, k, 1.2F, 0.0F);
                gL = lerp(reinsL, cCoilL, k);
                spearDir = slerp(carryD, flatD, k);
                fpR = lerp(fpCarryR, fpCoilR, k);
                fpDir = slerp(fpCarryD, fpCoilD, k);
                bodyYawDeg = Mth.lerp(k, idleBodyYaw, -38.0F);
                bodyPitchDeg = Mth.lerp(k, idleBodyPitch, 6.0F);
                hipZ = Mth.lerp(k, idleHipZ, 0.4F);
                hipDrop = Mth.lerp(k, bob * 0.42F, -0.35F);
                hYaw = Mth.lerp(k, 4.0F, 14.0F);
                hPitch = Mth.lerp(k, 1.0F, -3.5F);
            } else if (chargeSec <= 0.645F) {
                // INSTANT explosive snap-thrust the moment the horse erupts forward (A09 fix: start from fpCoilD, zero 5.26° jump!).
                float k = 1.0F - (float) Math.pow(1.0F - (chargeSec - 0.60F) / 0.045F, 4.0D);
                gR = arcLerp(cCoilR, cThrsR, k, 2.0F, -0.3F);
                gL = lerp(cCoilL, cThrsL, k);
                spearDir = slerp(flatD, thrustD, k);
                fpR = lerp(fpCoilR, fpLance, k);
                fpDir = slerp(fpCoilD, fpThrsD, k);
                bodyYawDeg = Mth.lerp(k, -38.0F, 16.0F);
                bodyPitchDeg = Mth.lerp(k, 6.0F, 18.0F);
                hipZ = Mth.lerp(k, 0.4F, -1.5F);
                hipDrop = Mth.lerp(k, -0.35F, -0.50F);
                hYaw = Mth.lerp(k, 14.0F, -4.0F);
                hPitch = Mth.lerp(k, -3.5F, -7.0F);
            } else if (chargeSec <= 0.80F) {
                // Locked full-extension skewer driving straight through the entire 7.5m dash (zero jitter!).
                float k = smooth((chargeSec - 0.645F) / 0.155F);
                gR = lerp(cThrsR, cDrivR, k);
                gL = lerp(cThrsL, cDrivL, k);
                spearDir = new Vector3f(thrustD);
                fpR = lerp(fpLance, fpDrive, k);
                fpDir = new Vector3f(fpThrsD);
                bodyYawDeg = Mth.lerp(k, 16.0F, 14.0F);
                bodyPitchDeg = Mth.lerp(k, 18.0F, 19.0F);
                hipZ = Mth.lerp(k, -1.5F, -1.6F);
                hipDrop = -0.50F;
                hYaw = Mth.lerp(k, -4.0F, -3.0F);
                hPitch = -7.0F;
            } else if (chargeSec <= 0.96F) {
                // Smooth braking inertia overshoot as the horse finishes the dash.
                float k = easeOutCubic((chargeSec - 0.80F) / 0.16F);
                gR = lerp(cDrivR, brakeR, k);
                gL = lerp(cDrivL, brakeL, k);
                spearDir = new Vector3f(thrustD);
                fpR = lerp(fpDrive, fpBrake, k);
                fpDir = new Vector3f(fpThrsD);
                bodyYawDeg = Mth.lerp(k, 14.0F, 12.0F);
                bodyPitchDeg = Mth.lerp(k, 19.0F, 20.0F);
                hipZ = Mth.lerp(k, -1.6F, -1.7F);
                hipDrop = Mth.lerp(k, -0.50F, -0.55F);
                hYaw = Mth.lerp(k, -3.0F, -2.0F);
                hPitch = Mth.lerp(k, -7.0F, -8.0F);
            } else {
                // Smooth damped recovery back to relaxed mounted carry.
                float k = smooth((chargeSec - 0.96F) / 0.69F);
                gR = arcLerp(brakeR, carryR, k, 1.8F, -0.2F);
                gL = lerp(brakeL, reinsL, k);
                spearDir = slerp(thrustD, carryD, k);
                fpR = lerp(fpBrake, fpCarryR, k);
                fpDir = slerp(fpThrsD, fpCarryD, k);
                bodyYawDeg = Mth.lerp(k, 12.0F, -8.0F);
                bodyPitchDeg = Mth.lerp(k, 20.0F, 4.0F + 4.5F * speed);
                hipZ = Mth.lerp(k, -1.7F, 0.0F);
                hipDrop = Mth.lerp(k, -0.55F, bob * 0.42F);
                hYaw = Mth.lerp(k, -2.0F, 4.0F);
                hPitch = Mth.lerp(k, -8.0F, 1.0F);
            }
        } else if (pulseTicks >= 0.0F && pulseTicks < 13.0F) {
            // Crisp 13t (0.65s): relaxed straight arm -> bend elbow back (82°) -> FULL straight-arm lance punch (44°)!
            float u = pulseTicks / 13.0F;
            if (u <= 0.28F) {
                float k = smooth(u / 0.28F);
                gR = arcLerp(carryR, coilR, k, 1.4F, 0.0F);
                gL = lerp(reinsL, coilL, k);
                spearDir = slerp(carryD, thrustD, k);
                fpR = lerp(fpCarryR, fpCoilR, k);
                fpDir = slerp(fpCarryD, fpCoilD, k);
                bodyYawDeg = Mth.lerp(k, -8.0F, -38.0F);
                bodyPitchDeg = Mth.lerp(k, 4.0F + 4.5F * speed, -2.0F);
                hipZ = Mth.lerp(k, 0.0F, 0.6F);
                hYaw = Mth.lerp(k, 4.0F, 14.0F);
            } else if (u <= 0.48F) {
                float k = 1.0F - (float) Math.pow(1.0F - (u - 0.28F) / 0.20F, 3.0D);
                gR = arcLerp(coilR, thrustR, k, 2.6F, -0.8F);
                gL = lerp(coilL, thrustL, k);
                spearDir = new Vector3f(thrustD);
                fpR = lerp(fpCoilR, fpThrsR, k);
                fpDir = slerp(fpCoilD, fpThrsD, k);
                bodyYawDeg = Mth.lerp(k, -38.0F, 12.0F);
                bodyPitchDeg = Mth.lerp(k, -2.0F, 12.0F);
                hipZ = Mth.lerp(k, 0.6F, -1.2F);
                hYaw = Mth.lerp(k, 14.0F, -2.0F);
                hPitch = Mth.lerp(k, 1.0F, 6.0F);
            } else if (u <= 0.62F) {
                gR = new Vector3f(thrustR);
                gL = new Vector3f(thrustL);
                spearDir = new Vector3f(thrustD);
                fpR = new Vector3f(fpThrsR);
                fpDir = new Vector3f(fpThrsD);
                bodyYawDeg = 12.0F; bodyPitchDeg = 12.0F; hipZ = -1.2F; hYaw = -2.0F; hPitch = 6.0F;
            } else {
                float k = smooth((u - 0.62F) / 0.38F);
                gR = arcLerp(thrustR, carryR, k, 1.8F, -0.4F);
                gL = lerp(thrustL, reinsL, k);
                spearDir = slerp(thrustD, carryD, k);
                fpR = lerp(fpThrsR, fpCarryR, k);
                fpDir = slerp(fpThrsD, fpCarryD, k);
                bodyYawDeg = Mth.lerp(k, 12.0F, -8.0F);
                bodyPitchDeg = Mth.lerp(k, 12.0F, 4.0F + 4.5F * speed);
                hipZ = Mth.lerp(k, -1.2F, 0.0F);
                hYaw = Mth.lerp(k, -2.0F, 4.0F);
                hPitch = Mth.lerp(k, 6.0F, 1.0F);
            }
        }

        // Continuous damped smoothing eliminates single-frame teleports on cancel, interrupt, or rapid repeat.
        // Tighten tau to 0.008s during the DASH snap-thrust burst [0.60, 0.72]s.
        float dampTau = (chargeSec >= 0.60F && chargeSec <= 0.72F) ? 0.008F : 0.028F;
        SmoothState st = SMOOTH.computeIfAbsent(player.getUUID(), k -> new SmoothState());
        float alpha = st.step(player, secs, false, dampTau);
        if (alpha < 1.0F) {
            gR = lerp(st.gR, gR, alpha);
            gL = lerp(st.gL, gL, alpha);
            spearDir = slerp(st.dir, spearDir, alpha);
            fpR = lerp(st.fpR, fpR, alpha);
            fpDir = slerp(st.fpDir, fpDir, alpha);
            bodyYawDeg = Mth.lerp(alpha, st.bodyYaw, bodyYawDeg);
            bodyPitchDeg = Mth.lerp(alpha, st.bodyPitch, bodyPitchDeg);
            hipZ = Mth.lerp(alpha, st.hipZ, hipZ);
            hipDrop = Mth.lerp(alpha, st.hipDrop, hipDrop);
            hYaw = Mth.lerp(alpha, st.hYaw, hYaw);
            hPitch = Mth.lerp(alpha, st.hPitch, hPitch);
        }
        st.save(gR, gL, spearDir, fpR, fpDir, bodyYawDeg, bodyPitchDeg, hipZ, hipDrop, hYaw, hPitch, 0.0F);

        Vector3f finalR = new Vector3f(gR);
        Vector3f finalDir = new Vector3f(spearDir);
        float finalBodyYaw = bodyYawDeg;
        float finalBodyPitch = bodyPitchDeg;
        if (!firstPerson) {
            // Share horizontal aim yaw across torso (+45%) and arm (clamped ±24°) so looking sideways never cramps/stretches the arm!
            float headYawDelta = Mth.wrapDegrees(Mth.rotLerp(partial, player.yHeadRotO, player.yHeadRot)
                    - Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot));
            float aimYaw = Mth.clamp(headYawDelta, -52.0F, 52.0F);
            float torsoShareYaw = aimYaw * 0.45F;
            float relAimYaw = Mth.clamp(aimYaw - torsoShareYaw, -24.0F, 24.0F);
            float aimPitch = Mth.clamp(player.getViewXRot(partial), -60.0F, 60.0F);
            finalBodyYaw += -torsoShareYaw;
            Matrix4f aimMat = new Matrix4f()
                    .rotateY((float) Math.toRadians(-relAimYaw - torsoShareYaw))
                    .rotateX((float) Math.toRadians(-aimPitch));
            Vector3f pivot = new Vector3f(0.0F, 22.0F, 0.0F);
            finalR = aimMat.transformPosition(new Vector3f(finalR).sub(pivot)).add(pivot);
            finalDir = aimMat.transformDirection(finalDir).normalize();
            finalBodyPitch += aimPitch * 0.25F;
        }

        Matrix4f fpWeapon = firstPerson ? buildWeaponMatrix(fpR, fpDir) : null;
        return assemblePose(player, finalR, gL, finalDir, finalBodyYaw, finalBodyPitch, 0.0F,
                hipZ, hipDrop, hYaw, hPitch, false, false, fpWeapon);
    }

    private static StanceFlexClientActions.Pose buildElytra(Player player, float secs, float partial,
                                                            boolean firstPerson, boolean holding) {
        float speed = Mth.clamp((float) player.getDeltaMovement().length() * 1.4F, 0.0F, 1.0F);
        float flutter = (float) Math.sin(secs * (Math.PI * 2.0D / 0.55D)) * (0.18F + 0.36F * speed);
        float sway = (float) Math.sin(secs * (Math.PI * 2.0D / 2.4D));

        // Natural streamlined Elytra lance reach (relaxed straight-ish arms instead of cramped -65°..-71° bend!)
        final Vector3f glideR = new Vector3f(sway * 0.08F, 27.6F + flutter * 0.20F, -9.2F);
        final Vector3f glideL = new Vector3f(sway * 0.08F, 19.6F + flutter * 0.16F, -9.8F);
        final Vector3f couchR = new Vector3f(0.0F, 29.2F, -8.8F);
        final Vector3f couchL = new Vector3f(0.0F, 22.2F, -9.4F);

        Vector3f gR = holding ? new Vector3f(couchR) : new Vector3f(glideR);
        Vector3f gL = holding ? new Vector3f(couchL) : new Vector3f(glideL);
        // Upright first-person couched lance while holding RMB:
        Vector3f fpR = new Vector3f(5.4F, 20.6F, -7.8F);
        Vector3f fpDir = new Vector3f(-0.08F, 0.14F, -0.987F).normalize();
        float twistZ = 0.0F;
        float hYaw = 0.0F;

        Vector3f spearDir = new Vector3f(gR).sub(gL).normalize();
        SmoothState st = SMOOTH.computeIfAbsent(player.getUUID(), k -> new SmoothState());
        float dt = st.dt(player, secs, true);
        // A03 fix: Smooth 1P Elytra lance entry (~0.22s / 4.4t) & exit (~0.30s / 6.0t) so raising/lowering NEVER hard-cuts!
        float targetLanceW = holding ? 1.0F : 0.0F;
        if (firstPerson) {
            float rate = holding ? (1.0F / 0.22F) : (1.0F / 0.30F);
            if (st.elytraLanceW < targetLanceW) st.elytraLanceW = Math.min(targetLanceW, st.elytraLanceW + dt * rate);
            else st.elytraLanceW = Math.max(targetLanceW, st.elytraLanceW - dt * rate);
            if (!holding && st.elytraLanceW <= 0.002F) {
                st.elytraLanceW = 0.0F;
                return null;
            }
        } else {
            st.elytraLanceW = targetLanceW;
        }
        float alpha = st.step(player, secs, true, 0.036F);
        if (alpha < 1.0F) {
            gR = lerp(st.gR, gR, alpha);
            gL = lerp(st.gL, gL, alpha);
            fpR = lerp(st.fpR, fpR, alpha);
            fpDir = slerp(st.fpDir, fpDir, alpha);
            twistZ = Mth.lerp(alpha, st.bodyYaw, twistZ);
            hYaw = Mth.lerp(alpha, st.hYaw, hYaw);
            spearDir = new Vector3f(gR).sub(gL).normalize();
        }
        st.save(gR, gL, spearDir, fpR, fpDir, twistZ, 0.0F, 0.0F, 0.0F, hYaw, 0.0F, 1.0F);

        Matrix4f fpWeapon = firstPerson ? buildWeaponMatrix(fpR, fpDir) : null;
        float poseWeight = firstPerson ? smooth(st.elytraLanceW) : 1.0F;
        return assemblePose(player, gR, gL, spearDir, 0.0F, 0.0F, twistZ,
                0.0F, 0.0F, hYaw, 0.0F, true, true, fpWeapon, poseWeight);
    }

    private static Matrix4f buildWeaponMatrix(Vector3f palmR, Vector3f shaftDir) {
        Vector3f dir = new Vector3f(shaftDir).normalize();
        Vector3f refUp = new Vector3f(0.0F, 1.0F, 0.0F);
        if (Math.abs(dir.dot(refUp)) > 0.92F) refUp.set(0.0F, 0.0F, -1.0F);
        Vector3f xAxis = new Vector3f(refUp).cross(dir).normalize();
        Vector3f zAxis = new Vector3f(xAxis).cross(dir).normalize();
        xAxis = new Vector3f(dir).cross(zAxis).normalize();
        Vector3f gripOrigin = new Vector3f(palmR).fma(-S_REAR, dir);
        return new Matrix4f().set(
                xAxis.x, xAxis.y, xAxis.z, 0.0F,
                dir.x, dir.y, dir.z, 0.0F,
                zAxis.x, zAxis.y, zAxis.z, 0.0F,
                gripOrigin.x, gripOrigin.y, gripOrigin.z, 1.0F);
    }

    private static StanceFlexClientActions.Pose assemblePose(Player player, Vector3f gR, Vector3f gL,
                                                             Vector3f shaftDir, float bodyYawDeg,
                                                             float bodyPitchDeg, float bodyRollDeg,
                                                             float hipZ, float hipDrop,
                                                             float hYaw, float hPitch, boolean flight,
                                                             boolean lockTwoHand, Matrix4f fpWeapon) {
        return assemblePose(player, gR, gL, shaftDir, bodyYawDeg, bodyPitchDeg, bodyRollDeg,
                hipZ, hipDrop, hYaw, hPitch, flight, lockTwoHand, fpWeapon, 1.0F);
    }

    private static StanceFlexClientActions.Pose assemblePose(Player player, Vector3f gR, Vector3f gL,
                                                             Vector3f shaftDir, float bodyYawDeg,
                                                             float bodyPitchDeg, float bodyRollDeg,
                                                             float hipZ, float hipDrop,
                                                             float hYaw, float hPitch, boolean flight,
                                                             boolean lockTwoHand, Matrix4f fpWeapon, float weight) {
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
        // Natural outward knightly shoulder elbow pole (eliminates cramped ribcage C-hook in mounted charge/carry!).
        Vector3f poleR = bodyMat.transformDirection(flight
                ? new Vector3f(0.65F, -0.45F, 0.55F)
                : new Vector3f(0.82F, -0.18F, 0.54F)).normalize();
        Vector3f poleL = bodyMat.transformDirection(flight
                ? new Vector3f(-0.65F, -0.45F, 0.55F)
                : new Vector3f(-0.55F, -0.55F, 0.62F)).normalize();
        GeIdlePose.ArmSolution solR = GeIdlePose.solveArm(shR, gR, poleR, -1.62F, 0.0F, 11.4F);
        GeIdlePose.ArmSolution solL = GeIdlePose.solveArm(shL, gL, poleL, -1.62F, 0.0F, 11.4F);

        Vector3f palmR = solR.matrix().transformPosition(StanceFlexClientActions.bend(0.0F, 11.4F, 0.0F, solR.angle()));
        Vector3f palmL = solL.matrix().transformPosition(StanceFlexClientActions.bend(0.0F, 11.4F, 0.0F, solL.angle()));
        Vector3f dir = new Vector3f(shaftDir).normalize();
        Vector3f rearPalm = palmR;
        if (lockTwoHand) {
            // In prone elytra (flight=true), R is front & L is rear along +Y so arms bend cleanly with fixed torso!
            Vector3f span = flight ? new Vector3f(palmR).sub(palmL) : new Vector3f(palmL).sub(palmR);
            if (span.lengthSquared() > 1.0E-5F) dir = span.normalize();
            if (flight) rearPalm = palmL;
        }
        Matrix4f weaponMat = buildWeaponMatrix(rearPalm, dir);

        float[][] outLimbs = new float[4][];
        outLimbs[0] = solR.matrix().get(new float[16]);
        outLimbs[1] = solL.matrix().get(new float[16]);
        outLimbs[2] = new Matrix4f().get(new float[16]);
        outLimbs[3] = new Matrix4f().get(new float[16]);
        float[] outAngles = {solR.angle(), solL.angle(), 0.0F, 0.0F};

        float[][][] outLegs = flight
                ? GeMobileFlexPose.elytraLegs(restR, restL, bodyMat)
                : GeMobileFlexPose.mountedLegs(restR, restL, bodyMat);

        Vector3f neck = bodyMat.transformPosition(new Vector3f(0.0F, 12.0F, 0.0F));
        float[] headPos = {neck.x, neck.y, neck.z};
        float[] headOvr = {(float) Math.toRadians(hYaw), (float) Math.toRadians(hPitch), 0.0F};
        StanceFlexData.Frame frame = new StanceFlexData.Frame(0.0F, bodyMat.get(new float[16]),
                weaponMat.get(new float[16]), headPos, outLimbs, outAngles, outLegs);
        return new StanceFlexClientActions.Pose(frame, weight, leftMain, false, null, false, fpWeapon, headOvr);
    }

    private static final class SmoothState {
        Object level;
        boolean flight;
        boolean init;
        float lastSecs;
        float lastLanceSecs;
        float elytraLanceW;
        final Vector3f gR = new Vector3f(), gL = new Vector3f(), dir = new Vector3f(0.0F, 0.0F, -1.0F);
        final Vector3f fpR = new Vector3f(6.2F, 19.2F, -6.2F), fpDir = new Vector3f(-0.06F, 0.42F, -0.905F);
        float bodyYaw, bodyPitch, hipZ, hipDrop, hYaw, hPitch, twoHandW;

        float dt(Player player, float secs, boolean isFlight) {
            if (!init || level != player.level() || flight != isFlight) {
                lastLanceSecs = secs;
                elytraLanceW = 0.0F;
                return 0.0F;
            }
            float d = secs - lastLanceSecs;
            if (d < 0.0F || d > 0.5F) {
                lastLanceSecs = secs;
                return 0.0F;
            }
            if (d < 1.0E-5F) return 0.0F;
            lastLanceSecs = secs;
            return Math.min(d, 0.08F);
        }

        float step(Player player, float secs, boolean isFlight, float tau) {
            float dt = secs - lastSecs;
            if (!init || level != player.level() || flight != isFlight || dt < 0.0F || dt > 0.5F) {
                level = player.level();
                flight = isFlight;
                init = true;
                lastSecs = secs;
                return 1.0F;
            }
            if (dt < 1.0E-5F) return 0.0F;
            lastSecs = secs;
            return Mth.clamp(1.0F - (float) Math.exp(-Math.min(dt, 0.12F) / tau), 0.0F, 1.0F);
        }

        void save(Vector3f r, Vector3f l, Vector3f d, Vector3f fr, Vector3f fd,
                  float by, float bp, float hz, float hd, float hy, float hp, float w2h) {
            gR.set(r); gL.set(l); dir.set(d);
            fpR.set(fr); fpDir.set(fd);
            bodyYaw = by; bodyPitch = bp; hipZ = hz; hipDrop = hd; hYaw = hy; hPitch = hp;
            twoHandW = w2h;
        }
    }

    private static Vector3f arcLerp(Vector3f a, Vector3f b, float k, float outX, float dropY) {
        float s = (float) Math.sin(Math.PI * Mth.clamp(k, 0.0F, 1.0F));
        return new Vector3f(a).lerp(b, k).add(outX * s, dropY * s, 0.0F);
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
