package com.sheralle.knightsedge.client;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Runtime biomechanical refinements for spear ordinary thrust and phalanx animations.
 * Keeps authored weapon tracks and JSON SHA-256 locks intact (preserving spear-thrust-fp
 * and spear-loco-fp/tp) while eliminating dead plateaus, extreme torso roll, leg pops,
 * ±98° sprint legs, and frozen hold states.
 */
final class SpearErgonomics {
    private SpearErgonomics() { }

    /**
     * Rigidly rotates torso around hip (0,12,0) + keeps right/left shoulders & head welded (0.000 px gap)
     * while swinging the right arm & weapon together with 0.000 px palm-to-shaft slip.
     */
    static SpearAnimationSamples.Sample coupleTorsoAndRightHandWeapon(SpearAnimationSamples.Sample base,
                                                                      Quaternionf torsoTurn,
                                                                      Quaternionf armSwing,
                                                                      boolean flight) {
        if (base == null) return null;
        Quaternionf tRot = torsoTurn == null ? new Quaternionf() : new Quaternionf(torsoTurn).normalize();
        Quaternionf aRot = armSwing == null ? new Quaternionf() : new Quaternionf(armSwing).normalize();
        SpearAnimationSamples.Part oldBody = base.body();
        Vector3f hip = new Vector3f(oldBody.position()).add(oldBody.rotation().transform(new Vector3f(0.0F, 12.0F, 0.0F)));
        Quaternionf newBodyRot = new Quaternionf(tRot).mul(oldBody.rotation()).normalize();
        Vector3f newBodyPos = new Vector3f(hip).sub(newBodyRot.transform(new Vector3f(0.0F, 12.0F, 0.0F)));
        Vector3f newRPivot = new Vector3f(newBodyPos).add(newBodyRot.transform(new Vector3f(-5.0F, 2.0F, 0.0F)));
        Vector3f newLPivot = new Vector3f(newBodyPos).add(newBodyRot.transform(new Vector3f(5.0F, 2.0F, 0.0F)));
        Vector3f newHeadPos = new Vector3f(newBodyPos);

        Quaternionf totalWeaponRot = new Quaternionf(aRot).mul(tRot).normalize();
        Vector3f palmLocal = new Vector3f(-0.5F, 10.0F, 0.0F);
        Vector3f oldWrist = new Vector3f(base.rightPivot()).add(base.right().transform(new Vector3f(palmLocal)));
        Quaternionf newRight = new Quaternionf(totalWeaponRot).mul(base.right()).normalize();
        Quaternionf newLeft = new Quaternionf(tRot).mul(base.left()).normalize();
        Vector3f newWrist = new Vector3f(newRPivot).add(newRight.transform(new Vector3f(palmLocal)));
        Vector3f baseOriginPx = new Vector3f(-8.0F, 23.0F, 8.0F).fma(16.0F, base.position());
        Vector3f newOriginPx = new Vector3f(newWrist).add(totalWeaponRot.transform(new Vector3f(baseOriginPx).sub(oldWrist)));
        Vector3f newPosBlocks = new Vector3f(newOriginPx).sub(-8.0F, 23.0F, 8.0F).div(16.0F);
        Quaternionf newWeapon = new Quaternionf(totalWeaponRot).mul(base.weapon()).normalize();
        SpearAnimationSamples.Part newBody = new SpearAnimationSamples.Part(newBodyRot, newBodyPos);
        SpearAnimationSamples.Part newHead = new SpearAnimationSamples.Part(base.head().rotation(), newHeadPos);
        SpearAnimationSamples.Part newRLeg = flight
                ? new SpearAnimationSamples.Part(base.rightLeg().rotation(), new Vector3f(newBodyPos).add(newBodyRot.transform(new Vector3f(-1.9F, 12.0F, 0.0F))))
                : base.rightLeg();
        SpearAnimationSamples.Part newLLeg = flight
                ? new SpearAnimationSamples.Part(base.leftLeg().rotation(), new Vector3f(newBodyPos).add(newBodyRot.transform(new Vector3f(1.9F, 12.0F, 0.0F))))
                : base.leftLeg();
        return new SpearAnimationSamples.Sample(newRight, newLeft, newWeapon, newPosBlocks,
                newRPivot, newLPivot, newBody, newHead, newRLeg, newLLeg);
    }

    /**
     * Rotates a Part around the MC hip (0,12,0) instead of neck (0,0,0), keeping the waist joint stationary.
     */
    static SpearAnimationSamples.Part rotateBodyAroundHip(SpearAnimationSamples.Part body, Quaternionf newRot) {
        Vector3f hip = new Vector3f(body.position()).add(body.rotation().transform(new Vector3f(0.0F, 12.0F, 0.0F)));
        Quaternionf norm = new Quaternionf(newRot).normalize();
        Vector3f newPos = new Vector3f(hip).sub(norm.transform(new Vector3f(0.0F, 12.0F, 0.0F)));
        return new SpearAnimationSamples.Part(norm, newPos);
    }

    /**
     * Re-pins head, shoulders, and leg hips strictly to body-transformed MC sockets (0.000 px gap everywhere!),
     * preserving weapon-to-right-palm weld without editing any SHA-locked JSON.
     */
    static SpearAnimationSamples.Sample repinSampleToBody(SpearAnimationSamples.Sample sample) {
        if (sample == null) return null;
        SpearAnimationSamples.Part body = sample.body();
        Quaternionf br = body.rotation();
        Vector3f bp = body.position();
        Vector3f rSocket = new Vector3f(bp).add(br.transform(new Vector3f(-5.0F, 2.0F, 0.0F)));
        Vector3f lSocket = new Vector3f(bp).add(br.transform(new Vector3f(5.0F, 2.0F, 0.0F)));
        Vector3f headSocket = new Vector3f(bp);
        Vector3f rLegSocket = new Vector3f(bp).add(br.transform(new Vector3f(-1.9F, 12.0F, 0.0F)));
        Vector3f lLegSocket = new Vector3f(bp).add(br.transform(new Vector3f(1.9F, 12.0F, 0.0F)));
        // Shift weapon origin by right-shoulder correction so palm-to-shaft lock stays 0.000 px exact.
        Vector3f deltaRBlocks = new Vector3f(rSocket).sub(sample.rightPivot()).div(16.0F);
        Vector3f newPos = new Vector3f(sample.position()).add(deltaRBlocks);
        return new SpearAnimationSamples.Sample(
                sample.right(), sample.left(), sample.weapon(), newPos,
                rSocket, lSocket,
                body,
                new SpearAnimationSamples.Part(sample.head().rotation(), headSocket),
                new SpearAnimationSamples.Part(sample.rightLeg().rotation(), rLegSocket),
                new SpearAnimationSamples.Part(sample.leftLeg().rotation(), lLegSocket));
    }

    /**
     * Rigidly welds right hand/arm & weapon around the fixed torso shoulder socket (shoulderFollow=0.0F always,
     * eliminating the 1.18–3.00 px right-shoulder detachment bug!) with 0.000 px palm-to-shaft slip.
     */
    static SpearAnimationSamples.Sample coupleRightHandAndWeapon(SpearAnimationSamples.Sample base,
                                                                 Quaternionf deltaRot,
                                                                 Vector3f deltaPosBlocks,
                                                                 float shoulderFollow) {
        if (base == null) return null;
        Quaternionf rot = deltaRot == null ? new Quaternionf() : new Quaternionf(deltaRot).normalize();
        Vector3f oldRPivot = new Vector3f(base.rightPivot());
        // Always keep right arm welded directly to the torso shoulder socket (never rip the arm off!).
        Vector3f newRPivot = oldRPivot;
        Vector3f palmLocal = new Vector3f(-0.5F, 10.0F, 0.0F);
        Vector3f oldWrist = new Vector3f(oldRPivot).add(base.right().transform(new Vector3f(palmLocal)));
        Quaternionf newRight = new Quaternionf(rot).mul(base.right()).normalize();
        Vector3f newWrist = new Vector3f(newRPivot).add(newRight.transform(new Vector3f(palmLocal)));
        Vector3f baseOriginPx = new Vector3f(-8.0F, 23.0F, 8.0F).fma(16.0F, base.position());
        Vector3f relFromWrist = new Vector3f(baseOriginPx).sub(oldWrist);
        Vector3f newOriginPx = new Vector3f(newWrist).add(rot.transform(relFromWrist));
        Vector3f newPosBlocks = new Vector3f(newOriginPx).sub(-8.0F, 23.0F, 8.0F).div(16.0F);
        Quaternionf newWeapon = new Quaternionf(rot).mul(base.weapon()).normalize();
        return new SpearAnimationSamples.Sample(
                newRight, base.left(), newWeapon, newPosBlocks,
                newRPivot, base.leftPivot(),
                base.body(), base.head(), base.rightLeg(), base.leftLeg());
    }

    /**
     * Rigidly lunges the ENTIRE body (torso + head + BOTH arms + BOTH legs + weapon) together so two-handed
     * thrusts (e.g. Phantom Flurry) have 0.000 px gap at shoulders, neck, waist, and BOTH palms!
     */
    static SpearAnimationSamples.Sample coupleTwoHandLunge(SpearAnimationSamples.Sample base,
                                                           Quaternionf deltaRot,
                                                           Vector3f deltaPosBlocks) {
        if (base == null) return null;
        Quaternionf rot = deltaRot == null ? new Quaternionf() : new Quaternionf(deltaRot).normalize();
        Vector3f shiftPx = deltaPosBlocks == null ? new Vector3f() : new Vector3f(deltaPosBlocks).mul(16.0F);
        // Translate the whole rig uniformly so torso, shoulders, neck, and hips NEVER tear apart!
        SpearAnimationSamples.Part shiftedBody = new SpearAnimationSamples.Part(
                base.body().rotation(), new Vector3f(base.body().position()).add(shiftPx));
        // Add subtle upper-body twist around the hip (0,12,0) proportional to deltaRot.
        Vector3f fwd = rot.transform(new Vector3f(0.0F, 0.0F, -1.0F));
        float leanPitch = (float) Math.asin(Mth.clamp(fwd.y, -0.35F, 0.35F)) * 0.65F;
        float twistYaw = (float) Math.atan2(-fwd.x, -fwd.z) * 0.55F;
        Quaternionf bodyDelta = new Quaternionf().rotationYXZ(twistYaw, leanPitch, 0.0F).normalize();
        SpearAnimationSamples.Part body = rotateBodyAroundHip(shiftedBody, new Quaternionf(bodyDelta).mul(shiftedBody.rotation()));
        Vector3f bp = body.position();
        Quaternionf br = body.rotation();
        Vector3f newRPivot = new Vector3f(bp).add(br.transform(new Vector3f(-5.0F, 2.0F, 0.0F)));
        Vector3f newLPivot = new Vector3f(bp).add(br.transform(new Vector3f(5.0F, 2.0F, 0.0F)));
        Vector3f newHeadPos = new Vector3f(bp);
        Vector3f newRLegPos = new Vector3f(bp).add(br.transform(new Vector3f(-1.9F, 12.0F, 0.0F)));
        Vector3f newLLegPos = new Vector3f(bp).add(br.transform(new Vector3f(1.9F, 12.0F, 0.0F)));

        Vector3f palmLocal = new Vector3f(-0.5F, 10.0F, 0.0F);
        Vector3f oldWrist = new Vector3f(base.rightPivot()).add(base.right().transform(new Vector3f(palmLocal)));
        Quaternionf newRight = new Quaternionf(rot).mul(base.right()).normalize();
        Quaternionf newLeft = new Quaternionf(rot).mul(base.left()).normalize();
        Vector3f newWrist = new Vector3f(newRPivot).add(newRight.transform(new Vector3f(palmLocal)));
        Vector3f baseOriginPx = new Vector3f(-8.0F, 23.0F, 8.0F).fma(16.0F, base.position());
        Vector3f newOriginPx = new Vector3f(newWrist).add(rot.transform(new Vector3f(baseOriginPx).sub(oldWrist)));
        Vector3f newPosBlocks = new Vector3f(newOriginPx).sub(-8.0F, 23.0F, 8.0F).div(16.0F);
        Quaternionf newWeapon = new Quaternionf(rot).mul(base.weapon()).normalize();
        return new SpearAnimationSamples.Sample(
                newRight, newLeft, newWeapon, newPosBlocks,
                newRPivot, newLPivot,
                body,
                new SpearAnimationSamples.Part(base.head().rotation(), newHeadPos),
                new SpearAnimationSamples.Part(base.rightLeg().rotation(), newRLegPos),
                new SpearAnimationSamples.Part(base.leftLeg().rotation(), newLLegPos));
    }

    /**
     * Planted-feet micro-jab on top of an authored Spear sample: legs stay anchored (zero sliding),
     * upper torso leans slightly with the thrust, and both arms + weapon translate axially along -Z.
     */
    static SpearAnimationSamples.Sample coupleTwoHandPlantedJab(SpearAnimationSamples.Sample base, float forwardBlocks) {
        if (base == null || Math.abs(forwardBlocks) < 1.0E-5F) return base;
        float leanPitch = Mth.clamp(forwardBlocks * 0.14F, -0.05F, 0.08F);
        SpearAnimationSamples.Part body = rotateBodyAroundHip(
                base.body(), new Quaternionf().rotateX(leanPitch).mul(base.body().rotation()));
        Vector3f bp = body.position();
        Quaternionf br = body.rotation();
        Vector3f rSocket = new Vector3f(bp).add(br.transform(new Vector3f(-5.0F, 2.0F, 0.0F)));
        Vector3f lSocket = new Vector3f(bp).add(br.transform(new Vector3f(5.0F, 2.0F, 0.0F)));
        Vector3f shiftPx = new Vector3f(0.0F, 0.0F, -forwardBlocks * 16.0F);
        // Shift weapon & right/left arm shoulder pivot slightly forward while keeping feet welded to ground.
        Vector3f newPosBlocks = new Vector3f(base.position()).add(0.0F, 0.0F, -forwardBlocks);
        Vector3f newRPivot = new Vector3f(rSocket).add(0.0F, 0.0F, shiftPx.z * 0.25F);
        Vector3f newLPivot = new Vector3f(lSocket).add(0.0F, 0.0F, shiftPx.z * 0.25F);
        Quaternionf jabArm = new Quaternionf().rotateX(Mth.clamp(-forwardBlocks * 0.10F, -0.06F, 0.04F));
        Quaternionf newRight = new Quaternionf(jabArm).mul(base.right()).normalize();
        Quaternionf newLeft = new Quaternionf(jabArm).mul(base.left()).normalize();
        return new SpearAnimationSamples.Sample(
                newRight, newLeft, base.weapon(), newPosBlocks,
                newRPivot, newLPivot,
                body,
                new SpearAnimationSamples.Part(base.head().rotation(), new Vector3f(bp)),
                base.rightLeg(), base.leftLeg());
    }

    /** Eliminates frozen standing idle & 1P crouch_idle statues with subtle organic breathing (0.000 px joint gap!). */
    static SpearAnimationSamples.Sample refineIdleSample(SpearAnimationSamples.Sample sample,
                                                         float seconds, boolean crouch, boolean ge) {
        if (sample == null) return null;
        float period = crouch ? 2.6F : 3.2F;
        float breath = (float) Math.sin(seconds * (Math.PI * 2.0 / period));
        float drift = (float) Math.sin(seconds * (Math.PI * 2.0 / (period * 1.65F)));
        float amp = crouch ? 0.14F : 0.18F;
        float yPx = breath * amp;
        Quaternionf bodyBreath = new Quaternionf().rotationX((float) Math.toRadians(breath * (crouch ? 0.75F : 0.65F)));
        Quaternionf weaponSway = new Quaternionf()
                .rotationX((float) Math.toRadians(breath * (ge ? 0.9F : 0.55F)))
                .rotateY((float) Math.toRadians(drift * (ge ? 0.8F : 0.45F)))
                .rotateZ((float) Math.toRadians(ge ? drift * 0.65F : 0.0F));
        SpearAnimationSamples.Part baseBody = new SpearAnimationSamples.Part(
                sample.body().rotation(),
                new Vector3f(sample.body().position()).add(0, yPx, 0));
        SpearAnimationSamples.Part body = rotateBodyAroundHip(baseBody, new Quaternionf(bodyBreath).mul(baseBody.rotation()));
        SpearAnimationSamples.Sample breathed = repinSampleToBody(new SpearAnimationSamples.Sample(
                sample.right(), sample.left(), sample.weapon(), sample.position(),
                sample.rightPivot(), sample.leftPivot(),
                body, sample.head(), sample.rightLeg(), sample.leftLeg()));
        return coupleRightHandAndWeapon(breathed, weaponSway, null, 0.0F);
    }

    /**
     * Exact 1/3 pure-shaft grip lock (excluding weapon head) for rigid ground carry & 1P:
     * - Spear (butt=-15.00, collar=+46.01, len=61.01): sTarget = +5.34 px
     * - Ge    (butt=-14.95, collar=+58.35, len=73.30): sTarget = +9.48 px
     * Third-person raises the holding right arm slightly forward-up (preserving walk/breath deltas)
     * so the weapon butt clears the stone floor cleanly (floor_clr >= +1.20 px, 0.000 px palm slip!).
     * First-person keeps the palm comfortable near lower-right view and slides the shaft to exact 1/3.
     */
    static SpearAnimationSamples.Sample applyOneThirdShaftGrip(SpearAnimationSamples.Sample sample,
                                                               boolean ge, boolean crouch, boolean firstPerson) {
        if (sample == null) return null;
        final float sTarget = ge ? 9.48F : 5.34F;
        final float sButt = ge ? -14.95F : -15.00F;
        final float gripToButt = sTarget - sButt;
        final Vector3f palmLocal = new Vector3f(-0.5F, 10.0F, 0.0F);

        Quaternionf newRight = new Quaternionf(sample.right()).normalize();
        Quaternionf newWeapon = new Quaternionf(sample.weapon()).normalize();
        Vector3f shaftUp = newWeapon.transform(new Vector3f(0.0F, -1.0F, 0.0F)).normalize();

        if (!firstPerson) {
            // Preserve natural hanging/walking right arm elevation (never crank arm rigidly up to 86°/108°/120°!)
            // and clear the ground cleanly via a gentle forward polearm tilt so walk/sprint arm swing stays alive.
            float minTiltDeg = crouch && ge ? 34.0F : (ge ? 22.0F : (crouch ? 24.0F : 12.0F));
            float curTiltDeg = (float) Math.toDegrees(Math.atan2(-shaftUp.z, -shaftUp.y));
            if (curTiltDeg < minTiltDeg) {
                float tiltRad = (float) Math.toRadians(minTiltDeg - curTiltDeg);
                // MC ModelPart Y-down (-Z forward): +rotateX tilts shaftUp (0,-1,0) forward toward -Z!
                newWeapon = new Quaternionf().rotationX(tiltRad).mul(newWeapon).normalize();
                shaftUp = newWeapon.transform(new Vector3f(0.0F, -1.0F, 0.0F)).normalize();
            }
        }

        Vector3f palmMc = new Vector3f(sample.rightPivot()).add(newRight.transform(new Vector3f(palmLocal)));
        if (!firstPerson) {
            // Final safety guarantee: clear the ground (buttY <= 22.8 px, +1.2 px above floor) via subtle shaft tilt FIRST
            // so the right arm never gets forced upward into an unnatural bent/raised posture!
            float buttY = palmMc.y - gripToButt * shaftUp.y;
            if (buttY > 22.8F && gripToButt > 1.0F) {
                float cosMax = Mth.clamp((22.8F - palmMc.y) / gripToButt, 0.25F, 0.985F);
                float safeTiltRad = (float) Math.acos(cosMax);
                float curTiltRad = (float) Math.atan2(-shaftUp.z, -shaftUp.y);
                if (safeTiltRad > curTiltRad) {
                    newWeapon = new Quaternionf().rotationX(safeTiltRad - curTiltRad).mul(newWeapon).normalize();
                    shaftUp = newWeapon.transform(new Vector3f(0.0F, -1.0F, 0.0F)).normalize();
                }
            }
        }

        Vector3f newOriginMc = new Vector3f(palmMc).fma(-sTarget, shaftUp);
        Vector3f newPosBlocks = new Vector3f(newOriginMc).sub(-8.0F, 23.0F, 8.0F).div(16.0F);
        return new SpearAnimationSamples.Sample(
                newRight, sample.left(), newWeapon, newPosBlocks,
                sample.rightPivot(), sample.leftPivot(),
                sample.body(), sample.head(), sample.rightLeg(), sample.leftLeg());
    }

    /** Gives 1P/3P mounted Spear cavalry life AND Ge a distinct diagonal hook-carry posture (0.000 px shoulder/palm gap!). */
    static SpearAnimationSamples.Sample refineMountedSample(SpearAnimationSamples.Sample sample,
                                                            float seconds, float speed, boolean ge) {
        if (sample == null) return null;
        float move = Mth.clamp(speed, 0.0F, 1.0F);
        float breath = (float) Math.sin(seconds * (Math.PI * 2.0 / 2.2));
        float gallop = (float) Math.sin(seconds * (Math.PI * 2.0 / 0.42)) * move;
        float bobPx = breath * 0.14F - Math.abs(gallop) * 0.24F;
        // MC ModelPart Y-down (-Z forward): +rotateX lowers polearm to menacing horizontal cavalry guard!
        Quaternionf weaponOff = ge
                ? new Quaternionf()
                        .rotateY((float) Math.toRadians(-18.0F + gallop * 2.0F))
                        .rotateX((float) Math.toRadians(10.0F + breath * 1.1F + gallop * 1.8F))
                        .rotateZ((float) Math.toRadians(6.0F))
                : new Quaternionf()
                        .rotateX((float) Math.toRadians(breath * 0.65F + gallop * 1.2F));
        Quaternionf bodyOff = new Quaternionf().rotationX((float) Math.toRadians(-(breath * 0.6F + gallop * 1.1F)));
        SpearAnimationSamples.Part movedBody = new SpearAnimationSamples.Part(
                sample.body().rotation(),
                new Vector3f(sample.body().position()).add(0, bobPx, 0));
        SpearAnimationSamples.Part body = rotateBodyAroundHip(movedBody, new Quaternionf(bodyOff).mul(movedBody.rotation()));
        SpearAnimationSamples.Sample base = repinSampleToBody(new SpearAnimationSamples.Sample(
                sample.right(), sample.left(), sample.weapon(), sample.position(),
                sample.rightPivot(), sample.leftPivot(),
                body, sample.head(), sample.rightLeg(), sample.leftLeg()));
        return coupleRightHandAndWeapon(base, weaponOff, null, 0.0F);
    }

    /** Eliminates frozen elytra_flight / elytra_attack_hold with sleek couched dive-lance & live aero sway (0.000 px gap!). */
    static SpearAnimationSamples.Sample refineFlightSample(SpearAnimationSamples.Sample sample,
                                                           float seconds, float airSpeed, boolean ge, boolean attacking) {
        if (sample == null) return null;
        float speed = Mth.clamp(airSpeed * 1.4F, 0.0F, 1.0F);
        float flutter = (float) Math.sin(seconds * (Math.PI * 2.0 / (0.55F - 0.12F * speed))) * (0.45F + 0.55F * speed);
        float sway = (float) Math.sin(seconds * (Math.PI * 2.0 / 2.2));
        float bank = (float) Math.sin(seconds * (Math.PI * 2.0 / 1.45)) * (0.4F + 0.6F * speed);
        if (ge) {
            Quaternionf bodyAero = new Quaternionf()
                    .rotationX((float) Math.toRadians(flutter * (attacking ? 0.6F : 0.7F)))
                    .rotateZ((float) Math.toRadians(bank * (attacking ? 1.4F : 1.6F)));
            Quaternionf weaponOff = new Quaternionf()
                    .rotateZ((float) Math.toRadians((attacking ? -8.0F : -10.0F) + sway * (attacking ? 1.0F : 1.6F)))
                    .rotateX((float) Math.toRadians((attacking ? -14.0F : -10.0F) + flutter * (attacking ? 1.4F : 2.0F)))
                    .rotateY((float) Math.toRadians(bank * (attacking ? 0.8F : 1.0F)));
            SpearAnimationSamples.Part body = rotateBodyAroundHip(sample.body(), new Quaternionf(bodyAero).mul(sample.body().rotation()));
            SpearAnimationSamples.Sample pinned = repinSampleToBody(new SpearAnimationSamples.Sample(
                    sample.right(), sample.left(), sample.weapon(), sample.position(),
                    sample.rightPivot(), sample.leftPivot(),
                    body, sample.head(), sample.rightLeg(), sample.leftLeg()));
            return coupleRightHandAndWeapon(pinned, weaponOff, null, 0.0F);
        }
        // Spear: lift belly-down static hang (+9° glide / +11° couched attack) onto nose-forward dive axis + live wind flutter!
        float liftDeg = attacking ? -11.0F : -9.0F;
        Quaternionf bodyAero = new Quaternionf()
                .rotationX((float) Math.toRadians(flutter * 0.8F))
                .rotateZ((float) Math.toRadians(bank * 1.8F));
        Quaternionf weaponOff = new Quaternionf()
                .rotateX((float) Math.toRadians(liftDeg + flutter * (attacking ? 1.4F : 2.3F)))
                .rotateY((float) Math.toRadians(sway * (attacking ? 0.9F : 1.8F)))
                .rotateZ((float) Math.toRadians(bank * (attacking ? 0.7F : 1.3F)));
        SpearAnimationSamples.Part body = rotateBodyAroundHip(sample.body(), new Quaternionf(bodyAero).mul(sample.body().rotation()));
        SpearAnimationSamples.Sample pinned = repinSampleToBody(new SpearAnimationSamples.Sample(
                sample.right(), sample.left(), sample.weapon(), sample.position(),
                sample.rightPivot(), sample.leftPivot(),
                body, sample.head(), sample.rightLeg(), sample.leftLeg()));
        return coupleRightHandAndWeapon(pinned, weaponOff, null, 0.0F);
    }

    /**
     * Weighty attack overlay for mounted & elytra LMB (0.000 px shoulder/waist/neck/palm gap!):
     * - Ge: 16-tick (0.80s) heavy torso-driven rotational cleave (80° yaw / 42° pitch / 48° roll),
     *   zero forward throw shove, quartic acceleration into impact, weighted follow-through, curved recovery.
     * - Spear: snappy 9-tick axial thrust driven purely through shoulder+arm rotation (no ripped shoulder!).
     */
    static SpearAnimationSamples.Sample applyAttackPulse(SpearAnimationSamples.Sample sample,
                                                         float pulseTicks, boolean ge, boolean flight) {
        if (sample == null || pulseTicks < 0.0F) return sample;
        if (ge) {
            if (pulseTicks >= 16.0F) return sample;
            float u = pulseTicks / 16.0F;
            if (flight) {
                // Elytra MC space: -Y=forward nose, +Z=sky up. Rotate yaw strictly around +Z (never roll nose around Y)!
                float ay, ap, ty, ar;
                if (u <= 0.24F) {
                    float k = 1.0F - (float) Math.pow(1.0F - u / 0.24F, 2.4D);
                    ay = -14.0F * k;
                    ap = -6.0F * k;
                    ty = -6.0F * k;
                    ar = 10.0F * k;
                } else if (u <= 0.50F) {
                    float k = (float) Math.pow((u - 0.24F) / 0.26F, 2.2D);
                    ay = Mth.lerp(k, -14.0F, 28.0F);
                    ap = Mth.lerp(k, -6.0F, 8.0F);
                    ty = Mth.lerp(k, -6.0F, 14.0F);
                    ar = Mth.lerp(k, 10.0F, -12.0F);
                } else if (u <= 0.66F) {
                    float k = smooth((u - 0.50F) / 0.16F);
                    ay = Mth.lerp(k, 28.0F, 32.0F);
                    ap = Mth.lerp(k, 8.0F, 10.0F);
                    ty = Mth.lerp(k, 14.0F, 16.0F);
                    ar = Mth.lerp(k, -12.0F, -14.0F);
                } else {
                    float k = smooth((u - 0.66F) / 0.34F);
                    ay = 32.0F * (1.0F - k);
                    ap = 10.0F * (1.0F - k);
                    ty = 16.0F * (1.0F - k);
                    ar = -14.0F * (1.0F - k);
                }
                Quaternionf torsoTurn = new Quaternionf()
                        .rotateZ((float) Math.toRadians(ty))
                        .rotateX((float) Math.toRadians(ap * 0.35F));
                Quaternionf swing = new Quaternionf()
                        .rotateZ((float) Math.toRadians(ay))
                        .rotateX((float) Math.toRadians(ap))
                        .rotateY((float) Math.toRadians(ar));
                return coupleTorsoAndRightHandWeapon(sample, torsoTurn, swing, true);
            }
            float armYaw, armPitch, armRoll, torsoYaw, torsoPitch;
            if (u <= 0.24F) {
                float k = 1.0F - (float) Math.pow(1.0F - u / 0.24F, 2.5D);
                armYaw = Mth.lerp(k, 0.0F, -42.0F);
                armPitch = Mth.lerp(k, 0.0F, 4.0F);
                armRoll = Mth.lerp(k, 0.0F, 18.0F);
                torsoYaw = Mth.lerp(k, 0.0F, -28.0F);
                torsoPitch = Mth.lerp(k, 0.0F, -5.0F);
            } else if (u <= 0.50F) {
                float rk = (u - 0.24F) / 0.26F;
                float k = (float) Math.pow(rk, 2.3D);
                armYaw = Mth.lerp(k, -42.0F, flight ? 58.0F : 56.0F);
                armPitch = Mth.lerp(k, 4.0F, flight ? 12.0F : 14.0F);
                armRoll = Mth.lerp(k, 18.0F, -26.0F);
                torsoYaw = Mth.lerp(k, -28.0F, 34.0F);
                torsoPitch = Mth.lerp(k, -5.0F, 16.0F);
            } else if (u <= 0.66F) {
                float k = smooth((u - 0.50F) / 0.16F);
                armYaw = Mth.lerp(k, flight ? 58.0F : 56.0F, flight ? 66.0F : 64.0F);
                armPitch = Mth.lerp(k, flight ? 12.0F : 14.0F, flight ? 14.0F : 16.0F);
                armRoll = Mth.lerp(k, -26.0F, -30.0F);
                torsoYaw = Mth.lerp(k, 34.0F, 38.0F);
                torsoPitch = Mth.lerp(k, 16.0F, 18.0F);
            } else {
                float k = smooth((u - 0.66F) / 0.34F);
                armYaw = Mth.lerp(k, flight ? 66.0F : 64.0F, 0.0F);
                armPitch = Mth.lerp(k, flight ? 14.0F : 16.0F, 0.0F);
                armRoll = Mth.lerp(k, -30.0F, 0.0F);
                torsoYaw = Mth.lerp(k, 38.0F, 0.0F);
                torsoPitch = Mth.lerp(k, 18.0F, 0.0F);
            }
            Quaternionf torsoTurn = new Quaternionf()
                    .rotateY((float) Math.toRadians(-torsoYaw))
                    .rotateX((float) Math.toRadians(torsoPitch));
            Quaternionf swing = new Quaternionf()
                    .rotateY((float) Math.toRadians(-armYaw))
                    .rotateX((float) Math.toRadians(armPitch))
                    .rotateZ((float) Math.toRadians(armRoll));
            return coupleTorsoAndRightHandWeapon(sample, torsoTurn, swing, flight);
        }
        float durTicks = flight ? 12.0F : 13.0F;
        if (pulseTicks >= durTicks) return sample;
        if (flight) {
            // Elytra Spear axial dive-lance thrust: yaw strictly around sky axis (+Z), punch right arm forward (-Y),
            // keep body lunge modest (<=5.88px) so neck never overtakes palm or whips weapon overhead in 1P!
            float u = pulseTicks / durTicks;
            float j, ty;
            if (u <= 0.24F) {
                float k = smooth(u / 0.24F);
                j = -3.5F * k;
                ty = -8.0F * k;
            } else if (u <= 0.46F) {
                float rk = (u - 0.24F) / 0.22F;
                float k = 1.0F - (float) Math.pow(1.0F - rk, 3.0D);
                j = Mth.lerp(k, -3.5F, 14.0F);
                ty = Mth.lerp(k, -8.0F, 12.0F);
            } else if (u <= 0.60F) {
                j = 14.0F;
                ty = 12.0F;
            } else {
                float k = smooth((u - 0.60F) / 0.40F);
                j = 14.0F * (1.0F - k);
                ty = 12.0F * (1.0F - k);
            }
            if (Math.abs(j) <= 0.02F && Math.abs(ty) <= 0.05F) return sample;
            float armDeg = j > 0.0F ? -56.0F * (j / 14.0F) : 14.0F * (-j / 3.5F);
            Quaternionf armExt = new Quaternionf().rotationX((float) Math.toRadians(armDeg));
            Vector3f shiftPx = new Vector3f(0.0F, -1.0F, 0.0F).mul(j * 0.42F);
            SpearAnimationSamples.Part shiftedBody = new SpearAnimationSamples.Part(
                    sample.body().rotation(),
                    new Vector3f(sample.body().position()).add(shiftPx));
            Quaternionf newBodyRot = new Quaternionf().rotationZ((float) Math.toRadians(ty)).mul(shiftedBody.rotation()).normalize();
            SpearAnimationSamples.Part body = rotateBodyAroundHip(shiftedBody, newBodyRot);
            Vector3f bp = body.position();
            Quaternionf br = body.rotation();
            Vector3f newRPivot = new Vector3f(bp).add(br.transform(new Vector3f(-5.0F, 2.0F, 0.0F)));
            Vector3f newLPivot = new Vector3f(bp).add(br.transform(new Vector3f(5.0F, 2.0F, 0.0F)));
            Vector3f newHeadPos = new Vector3f(bp);
            Vector3f newRLegPos = new Vector3f(bp).add(br.transform(new Vector3f(-1.9F, 12.0F, 0.0F)));
            Vector3f newLLegPos = new Vector3f(bp).add(br.transform(new Vector3f(1.9F, 12.0F, 0.0F)));
            Vector3f palmLocal = new Vector3f(-0.5F, 10.0F, 0.0F);
            Quaternionf newRight = new Quaternionf(armExt).mul(sample.right()).normalize();
            Vector3f oldWrist = new Vector3f(sample.rightPivot()).add(sample.right().transform(new Vector3f(palmLocal)));
            Vector3f newWrist = new Vector3f(newRPivot).add(newRight.transform(new Vector3f(palmLocal)));
            Vector3f baseOriginPx = new Vector3f(-8.0F, 23.0F, 8.0F).fma(16.0F, sample.position());
            Vector3f newOriginPx = new Vector3f(newWrist).add(new Vector3f(baseOriginPx).sub(oldWrist));
            Vector3f newPosBlocks = new Vector3f(newOriginPx).sub(-8.0F, 23.0F, 8.0F).div(16.0F);
            return new SpearAnimationSamples.Sample(
                    newRight, new Quaternionf(sample.left()), sample.weapon(), newPosBlocks,
                    newRPivot, newLPivot, body,
                    new SpearAnimationSamples.Part(sample.head().rotation(), newHeadPos),
                    new SpearAnimationSamples.Part(sample.rightLeg().rotation(), newRLegPos),
                    new SpearAnimationSamples.Part(sample.leftLeg().rotation(), newLLegPos));
        }
        // Mounted Spear: pure straight-line axial cavalry lance thrust (0.0° vertical chop!).
        // Rear draw (-8px shaft slide + elbow pull +20° + torso coil +22°) -> explosive forward jab
        // (+12px slide + arm drive -10° + torso snap -20° = 27.1px / 1.69-block pure linear stab!) -> straight retract.
        float u = pulseTicks / durTicks;
        float slide, torsoYawDeg, torsoPitchDeg, armPitchDeg;
        if (u <= 0.26F) {
            float k = smooth(u / 0.26F);
            slide = -8.0F * k;
            torsoYawDeg = 22.0F * k;
            torsoPitchDeg = -2.0F * k;
            armPitchDeg = 20.0F * k;
        } else if (u <= 0.46F) {
            float rk = (u - 0.26F) / 0.20F;
            float k = 1.0F - (float) Math.pow(1.0F - rk, 3.0D);
            slide = Mth.lerp(k, -8.0F, 12.0F);
            torsoYawDeg = Mth.lerp(k, 22.0F, -20.0F);
            torsoPitchDeg = Mth.lerp(k, -2.0F, 7.0F);
            armPitchDeg = Mth.lerp(k, 20.0F, -10.0F);
        } else if (u <= 0.60F) {
            slide = 12.0F;
            torsoYawDeg = -20.0F;
            torsoPitchDeg = 7.0F;
            armPitchDeg = -10.0F;
        } else {
            float k = smooth((u - 0.60F) / 0.40F);
            slide = 12.0F * (1.0F - k);
            torsoYawDeg = -20.0F * (1.0F - k);
            torsoPitchDeg = 7.0F * (1.0F - k);
            armPitchDeg = -10.0F * (1.0F - k);
        }
        if (Math.abs(slide) <= 0.02F && Math.abs(torsoYawDeg) <= 0.05F) return sample;
        Quaternionf spineTwist = new Quaternionf()
                .rotateY((float) Math.toRadians(torsoYawDeg))
                .rotateX((float) Math.toRadians(torsoPitchDeg));
        Quaternionf newBodyRot = new Quaternionf(sample.body().rotation()).mul(spineTwist).normalize();
        SpearAnimationSamples.Part body = rotateBodyAroundHip(sample.body(), newBodyRot);
        Vector3f bp = body.position();
        Quaternionf br = body.rotation();
        Vector3f newRPivot = new Vector3f(bp).add(br.transform(new Vector3f(-5.0F, 2.0F, 0.0F)));
        Vector3f newLPivot = new Vector3f(bp).add(br.transform(new Vector3f(5.0F, 2.0F, 0.0F)));
        Vector3f newHeadPos = new Vector3f(bp);
        // Keep legs planted firmly on saddle (zero hip/boot drift!).
        Vector3f palmLocal = new Vector3f(-0.5F, 10.0F, 0.0F);
        Quaternionf newRight = new Quaternionf().rotationX((float) Math.toRadians(armPitchDeg)).mul(sample.right()).normalize();
        Vector3f oldWrist = new Vector3f(sample.rightPivot()).add(sample.right().transform(new Vector3f(palmLocal)));
        Vector3f newWrist = new Vector3f(newRPivot).add(newRight.transform(new Vector3f(palmLocal)));
        Vector3f shaftUp = sample.weapon().transform(new Vector3f(0.0F, -1.0F, 0.0F)).normalize();
        Vector3f baseOriginPx = new Vector3f(-8.0F, 23.0F, 8.0F).fma(16.0F, sample.position());
        Vector3f newOriginPx = new Vector3f(newWrist).add(new Vector3f(baseOriginPx).sub(oldWrist)).fma(slide, shaftUp);
        Vector3f newPosBlocks = new Vector3f(newOriginPx).sub(-8.0F, 23.0F, 8.0F).div(16.0F);
        return new SpearAnimationSamples.Sample(
                newRight, new Quaternionf(sample.left()), sample.weapon(), newPosBlocks,
                newRPivot, newLPivot, body,
                new SpearAnimationSamples.Part(sample.head().rotation(), newHeadPos),
                sample.rightLeg(), sample.leftLeg());
    }

    static SpearAnimationSamples.Sample refineHold(SpearAnimationSamples.Sample sample,
                                                   float holdSeconds, float walkSpeed,
                                                   boolean sprinting, float walkTime) {
        if (sample == null) return null;
        float breath = (float) Math.sin(holdSeconds * (Math.PI * 2.0 / 2.2));
        float drift = (float) Math.sin(holdSeconds * (Math.PI * 2.0 / 3.9));
        float strideBob = sprinting ? (float) Math.abs(Math.sin(walkTime * Math.PI * 4.0)) * 0.35F : 0.0F;
        float bodyBob = breath * 0.16F - strideBob;
        Quaternionf breathPitch = new Quaternionf().rotationX((float) Math.toRadians(-breath * 0.75F));
        Quaternionf weaponBreath = new Quaternionf().rotationX((float) Math.toRadians(breath * 0.45F))
                .rotateY((float) Math.toRadians(drift * 0.35F));
        SpearAnimationSamples.Part shiftedBody = new SpearAnimationSamples.Part(
                sample.body().rotation(),
                new Vector3f(sample.body().position()).add(0, bodyBob, 0));
        SpearAnimationSamples.Part body = rotateBodyAroundHip(shiftedBody, new Quaternionf(breathPitch).mul(shiftedBody.rotation()));
        return coupleRightHandAndWeapon(repinSampleToBody(new SpearAnimationSamples.Sample(
                sample.right(), sample.left(), sample.weapon(), sample.position(),
                sample.rightPivot(), sample.leftPivot(),
                body, sample.head(), sample.rightLeg(), sample.leftLeg())), weaponBreath, null, 0.0F);
    }

    static SpearAnimationSamples.Sample refinePhalanxTransition(SpearAnimationSamples.Sample sample,
                                                                float progress, boolean ending) {
        if (sample == null) return null;
        // Ease leg settles smoothly to prevent the -35.9° -> -26.0° snap and retract wobble.
        float p = Mth.clamp(progress, 0.0F, 1.0F);
        float weight = ending ? smooth(p) : smooth(Math.max(0.0F, (p - 0.65F) / 0.35F));
        if (weight <= 0.001F) return sample;
        Quaternionf rLegTarget = new Quaternionf().rotationYXZ(
                (float) Math.toRadians(ending ? 0.0F : -24.0F),
                (float) Math.toRadians(ending ? 0.0F : 22.0F),
                (float) Math.toRadians(ending ? 0.0F : 10.0F));
        Quaternionf lLegTarget = new Quaternionf().rotationYXZ(
                (float) Math.toRadians(ending ? 0.0F : -24.0F),
                (float) Math.toRadians(ending ? 0.0F : -20.0F),
                (float) Math.toRadians(ending ? 0.0F : -10.0F));
        return new SpearAnimationSamples.Sample(
                sample.right(), sample.left(),
                sample.weapon(), sample.position(),
                sample.rightPivot(), sample.leftPivot(),
                sample.body(), sample.head(),
                new SpearAnimationSamples.Part(
                        new Quaternionf(sample.rightLeg().rotation()).slerp(rLegTarget, weight * 0.55F).normalize(),
                        sample.rightLeg().position()),
                new SpearAnimationSamples.Part(
                        new Quaternionf(sample.leftLeg().rotation()).slerp(lLegTarget, weight * 0.55F).normalize(),
                        sample.leftLeg().position()));
    }

    static SpearAnimationSamples.Sample refineThirdPersonBody(SpearAnimationSamples.Sample sample,
                                                              LivingEntity entity, boolean phalanx, float partial) {
        return refineThirdPersonBody(sample, entity, phalanx, partial, false);
    }

    static SpearAnimationSamples.Sample refineThirdPersonBody(SpearAnimationSamples.Sample sample,
                                                              LivingEntity entity, boolean phalanx, float partial,
                                                              boolean idleAlreadyRefined) {
        if (sample == null) return null;
        boolean crouching = SpearOrdinaryClientActions.crouching(entity);
        boolean mounted = entity.isPassenger();
        float t = (entity.tickCount + partial) / 20.0F;
        if (mounted) {
            if (MountedSpearClientActions.active(entity) && entity == net.minecraft.client.Minecraft.getInstance().player) {
                return sample;
            }
            float move = Mth.clamp(entity.getVehicle() != null
                    ? (float) entity.getVehicle().getDeltaMovement().horizontalDistance() * 3.0F
                    : entity.walkAnimation.speed(partial), 0.0F, 1.0F);
            float breath = (float) Math.sin(t * (Math.PI * 2.0 / 2.0));
            float gallop = (float) Math.sin(t * (Math.PI * 2.0 / 0.42)) * move;
            float leanDeg = 6.0F + 9.0F * move + breath * 0.9F + gallop * 1.4F;
            Quaternionf bodyLean = new Quaternionf().rotationX((float) Math.toRadians(-leanDeg));
            Quaternionf weaponBrace = new Quaternionf().rotationX((float) Math.toRadians(breath * 0.7F + gallop * 1.1F));
            float bobY = breath * 0.14F - Math.abs(gallop) * 0.25F;
            SpearAnimationSamples.Part soft = softenRoll(sample.body(), 0.40F);
            SpearAnimationSamples.Part moved = new SpearAnimationSamples.Part(
                    soft.rotation(), new Vector3f(soft.position()).add(0, bobY, 0));
            SpearAnimationSamples.Part body = rotateBodyAroundHip(moved, new Quaternionf(bodyLean).mul(moved.rotation()));
            SpearAnimationSamples.Sample pinned = repinSampleToBody(new SpearAnimationSamples.Sample(
                    sample.right(), sample.left(), sample.weapon(), sample.position(),
                    sample.rightPivot(), sample.leftPivot(),
                    body, sample.head(), sample.rightLeg(), sample.leftLeg()));
            return coupleRightHandAndWeapon(pinned, weaponBrace, null, 0.0F);
        }

        float keepRoll = crouching ? 0.25F : (phalanx ? 0.38F : 0.55F);
        float keepSplay = crouching ? 0.30F : (phalanx ? 0.55F : 1.0F);
        SpearAnimationSamples.Part body = softenRoll(sample.body(), keepRoll);
        SpearAnimationSamples.Part rLeg = clampLegPitch(sample.rightLeg(), crouching ? 32.0F : 46.0F, keepSplay);
        SpearAnimationSamples.Part lLeg = clampLegPitch(sample.leftLeg(), crouching ? 32.0F : 46.0F, keepSplay);

        if (crouching && !phalanx && !idleAlreadyRefined) {
            float breath = (float) Math.sin(t * (Math.PI * 2.0 / 2.6));
            float bobPx = breath * 0.16F;
            Quaternionf bodyBreath = new Quaternionf().rotationX((float) Math.toRadians(-breath * 0.85F));
            Quaternionf weaponBreath = new Quaternionf().rotationX((float) Math.toRadians(breath * 0.55F));
            SpearAnimationSamples.Part moved = new SpearAnimationSamples.Part(
                    body.rotation(), new Vector3f(body.position()).add(0, bobPx, 0));
            body = rotateBodyAroundHip(moved, new Quaternionf(bodyBreath).mul(moved.rotation()));
            SpearAnimationSamples.Sample pinned = repinSampleToBody(new SpearAnimationSamples.Sample(
                    sample.right(), sample.left(), sample.weapon(), sample.position(),
                    sample.rightPivot(), sample.leftPivot(),
                    body, sample.head(), rLeg, lLeg));
            return coupleRightHandAndWeapon(pinned, weaponBreath, null, 0.0F);
        }

        return new SpearAnimationSamples.Sample(
                sample.right(), sample.left(),
                sample.weapon(), sample.position(),
                sample.rightPivot(), sample.leftPivot(),
                body, sample.head(), rLeg, lLeg);
    }

    private static SpearAnimationSamples.Part softenRoll(SpearAnimationSamples.Part part, float keepRoll) {
        Vector3f fwd = part.rotation().transform(new Vector3f(0, 0, -1));
        float yaw = (float) Math.atan2(-fwd.x, -fwd.z);
        float pitch = (float) Math.atan2(fwd.y, Math.sqrt(fwd.x * fwd.x + fwd.z * fwd.z));
        Quaternionf leveled = new Quaternionf().rotationY(yaw).rotateX(pitch).normalize();
        Quaternionf blended = new Quaternionf(leveled).slerp(part.rotation(), keepRoll).normalize();
        return rotateBodyAroundHip(part, blended);
    }

    private static SpearAnimationSamples.Part clampLegPitch(SpearAnimationSamples.Part part, float maxDeg, float keepSplay) {
        Vector3f down = part.rotation().transform(new Vector3f(0, 1, 0));
        float pitch = (float) Math.atan2(down.z, down.y);
        float roll = (float) Math.atan2(-down.x, Math.sqrt(down.y * down.y + down.z * down.z));
        float maxRad = (float) Math.toRadians(maxDeg);
        float clampedPitch = Mth.clamp(pitch, -maxRad, maxRad);
        float softenedRoll = roll * keepSplay;
        if (Math.abs(clampedPitch - pitch) < 0.001F && Math.abs(softenedRoll - roll) < 0.001F) return part;
        return new SpearAnimationSamples.Part(
                new Quaternionf().rotationZ(-softenedRoll).rotateX(clampedPitch).normalize(),
                part.position());
    }

    private static float smooth(float v) {
        float t = Mth.clamp(v, 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    /**
     * Converts refined TP spear ordinary thrust / phalanx samples into a smooth bent-arm, bent-knee
     * StanceFlexClientActions.Pose so arms and legs fold smoothly at joints instead of straight sticks.
     * Leaves the SHA-locked spear weapon track rendered independently by PhalanxItemLayers untouched.
     */
    /**
     * Thrust-only biomechanical flex pose with direct weapon binding:
     * - Idle, walk, sprint, phalanx, and FIRST-PERSON spear thrust stay completely untouched!
     * - Third-person ordinary non-shield standing spear thrust drives BOTH hands AND frame.weapon()
     *   directly in bladed martial-arts body-local BB space (-64° side stance pointing spear dead forward -Z!),
     *   locking shaftDir = normalize(palmL - palmR) and origin = palmR - sR * shaftDir for true 0.000 px
     *   two-hand parent binding (zero spearShift hack, zero detached shoulder gap!).
     */
    /**
     * Full-body 3-beat flexible Phantom Flurry combo (v40): low-left snap jab -> high-right rising jab
     * -> deep dead-center piercing finisher, with real bent elbows/knees and dynamic head whip!
     */
    private static final java.util.Map<java.util.UUID, Long> PHALANX_HANDOFF_MS = new java.util.HashMap<>();
    private static final java.util.Map<java.util.UUID, float[]> FLURRY_CROUCH_SMOOTH = new java.util.HashMap<>();

    static void clearFlurryState() {
        PHALANX_HANDOFF_MS.clear();
        FLURRY_CROUCH_SMOOTH.clear();
    }

    static void notifyPhalanxHandoff(java.util.UUID playerId) {
        if (playerId != null) {
            PHALANX_HANDOFF_MS.put(playerId, System.currentTimeMillis());
        }
    }

    /** Eliminates horizontal bodyPos slide (e.g. spear.hold z=-4.8 / crouch_hold x=-3.9) while keeping joints welded! */
    static SpearAnimationSamples.Sample zeroGroundBodyDrift(SpearAnimationSamples.Sample sample) {
        if (sample == null) return null;
        Vector3f bp = sample.body().position();
        if (Math.abs(bp.x) < 0.01F && Math.abs(bp.z) < 0.01F) return sample;
        SpearAnimationSamples.Part planted = new SpearAnimationSamples.Part(
                sample.body().rotation(), new Vector3f(0.0F, bp.y, 0.0F));
        return repinSampleToBody(new SpearAnimationSamples.Sample(
                sample.right(), sample.left(), sample.weapon(), sample.position(),
                sample.rightPivot(), sample.leftPivot(),
                planted, sample.head(), sample.rightLeg(), sample.leftLeg()));
    }

    /**
     * Unified PLANTED-HIP Flex Phalanx brace (shares exact (4.8, 17.5, 0->-6.8), byaw=-50°, hipZ=0 rig
     * with LMB thrust and RLMB Phantom Flurry -> 0.000 px teleport/cut on EVERY ground transition!).
     */
    static StanceFlexClientActions.Pose toPhalanxFlexPose(LivingEntity entity, float partial) {
        if (!GeAttackFlexData.available()) return null;
        float w = PhalanxClientActions.phalanxFlexWeight(entity, partial);
        if (w <= 0.002F) return null;
        boolean crouch = SpearOrdinaryClientActions.crouching(entity);
        float gy = crouch ? 16.3F : 17.5F;
        float hipY = crouch ? 10.8F : 12.0F;
        float basePitch = crouch ? 6.0F : 0.0F;
        float breath = (float) Math.sin(((entity.tickCount + partial) / 20.0F) * (Math.PI * 2.0 / 2.6)) * 0.16F;
        Vector3f gR = new Vector3f(4.8F, gy + breath, 0.0F);
        Vector3f gL = new Vector3f(4.8F, gy + breath, -6.8F);
        float byaw = Mth.lerp(w, 0.0F, -50.0F);
        float[] headOvr = {0.0F, 0.0F, 0.0F};
        return buildSpearTwoHandFlexPose(entity, partial, w, w, gR, gL,
                byaw, basePitch, 0.0F, hipY, 0.0F, headOvr);
    }

    static StanceFlexClientActions.Pose toPhantomFlurryFlexPose(LivingEntity entity, float partial) {
        if (!GeAttackFlexData.available()) return null;
        if (entity.isPassenger() || entity.isFallFlying() || entity.isSwimming()
                || ShieldSpearClientActions.keepVisible(entity)
                || ShieldSpearClientActions.shield(entity.getOffhandItem())) return null;
        float t = PhantomFlurryClientActions.visualTicks(entity, partial);
        if (t < 0.0F) return null;

        Long hAt = PHALANX_HANDOFF_MS.get(entity.getUUID());
        boolean fromPhalanx = hAt != null && (System.currentTimeMillis() - hAt) < 1500L;
        if (t >= 21.5F && hAt != null) {
            PHALANX_HANDOFF_MS.remove(entity.getUUID());
            FLURRY_CROUCH_SMOOTH.remove(entity.getUUID());
        }
        // Smooth 4.0t entry & 6.0t exit (ZERO 1-frame snap on crouch_flurry / RLMB!), fast 4-5t beat cadence!
        float inW = fromPhalanx ? 1.0F : smooth(t / 4.0F);
        float outW = smooth((22.0F - t) / 6.0F);
        float weight = inW * outW;
        if (weight <= 0.002F) return null;

        // A07 fix: smooth crouchWeight over 4 ticks so tapping/releasing Shift mid-flurry never snaps Y=13.8<->11.6!
        float targetCw = SpearOrdinaryClientActions.crouching(entity) ? 1.0F : 0.0F;
        float nowSec = (entity.tickCount + partial) / 20.0F;
        float[] cSt = FLURRY_CROUCH_SMOOTH.computeIfAbsent(entity.getUUID(), k -> new float[]{targetCw, nowSec});
        float cDt = nowSec - cSt[1];
        if (cDt < 0.0F || cDt > 0.5F) { cSt[0] = targetCw; cDt = 0.0F; }
        cSt[1] = nowSec;
        if (cSt[0] < targetCw) cSt[0] = Math.min(targetCw, cSt[0] + cDt * 5.0F);
        else cSt[0] = Math.max(targetCw, cSt[0] - cDt * 5.0F);
        float cw = cSt[0] * cSt[0] * (3.0F - 2.0F * cSt[0]);

        final Vector3f holdR  = fromPhalanx
                ? new Vector3f(4.8F, Mth.lerp(cw, 17.5F, 16.3F), 0.0F)
                : new Vector3f(Mth.lerp(cw, 5.2F, 5.5F), Mth.lerp(cw, 13.8F, 11.6F), Mth.lerp(cw, -1.0F, -1.8F));
        final Vector3f holdL  = fromPhalanx
                ? new Vector3f(4.8F, Mth.lerp(cw, 17.5F, 16.3F), -6.8F)
                : new Vector3f(Mth.lerp(cw, 5.0F, 5.3F), Mth.lerp(cw, 13.8F, 11.6F), Mth.lerp(cw, -7.2F, -8.0F));
        final Vector3f coil1R = new Vector3f(Mth.lerp(cw, 5.4F, 5.6F), Mth.lerp(cw, 13.2F, 11.2F), Mth.lerp(cw, +3.0F, +2.4F));
        final Vector3f coil1L = new Vector3f(Mth.lerp(cw, 5.0F, 5.2F), Mth.lerp(cw, 12.9F, 10.9F), Mth.lerp(cw, -3.2F, -3.8F));
        final Vector3f hit1R  = new Vector3f(Mth.lerp(cw, 5.3F, 5.6F), Mth.lerp(cw, 13.0F, 11.0F), Mth.lerp(cw, -5.0F, -4.9F));
        final Vector3f hit1L  = new Vector3f(Mth.lerp(cw, 4.9F, 5.2F), Mth.lerp(cw, 12.6F, 10.6F), Mth.lerp(cw, -11.2F, -11.1F));
        final Vector3f coil2R = new Vector3f(Mth.lerp(cw, 5.1F, 5.4F), Mth.lerp(cw, 14.1F, 11.9F), Mth.lerp(cw, +3.0F, +2.4F));
        final Vector3f coil2L = new Vector3f(Mth.lerp(cw, 4.8F, 5.1F), Mth.lerp(cw, 14.4F, 12.2F), Mth.lerp(cw, -3.2F, -3.8F));
        final Vector3f hit2R  = new Vector3f(Mth.lerp(cw, 5.1F, 5.4F), Mth.lerp(cw, 14.2F, 12.0F), Mth.lerp(cw, -5.2F, -5.2F));
        final Vector3f hit2L  = new Vector3f(Mth.lerp(cw, 4.8F, 5.1F), Mth.lerp(cw, 14.6F, 12.4F), Mth.lerp(cw, -11.4F, -11.4F));
        final Vector3f coil3R = new Vector3f(Mth.lerp(cw, 5.2F, 5.5F), Mth.lerp(cw, 13.8F, 11.9F), Mth.lerp(cw, +3.2F, +2.6F));
        final Vector3f coil3L = new Vector3f(Mth.lerp(cw, 4.9F, 5.2F), Mth.lerp(cw, 13.8F, 11.9F), Mth.lerp(cw, -3.0F, -3.6F));
        final Vector3f hit3R  = new Vector3f(Mth.lerp(cw, 6.0F, 6.2F), Mth.lerp(cw, 13.4F, 11.4F), Mth.lerp(cw, -6.0F, -6.0F));
        final Vector3f hit3L  = new Vector3f(Mth.lerp(cw, 5.7F, 5.9F), Mth.lerp(cw, 13.4F, 11.4F), Mth.lerp(cw, -12.2F, -12.2F));

        final float holdHipY  = fromPhalanx ? Mth.lerp(cw, 12.0F, 10.8F) : Mth.lerp(cw, 11.4F, 10.3F);
        final float holdHipZ  = fromPhalanx ? 0.0F : Mth.lerp(cw, 0.0F, +0.8F);
        final float coilHipY  = Mth.lerp(cw, 11.3F, 10.2F), coilHipZ  = Mth.lerp(cw, +2.2F, +2.6F);
        final float hit1HipY  = Mth.lerp(cw, 10.7F,  9.8F), hit1HipZ  = Mth.lerp(cw, -2.0F, -1.2F);
        final float hit2HipY  = Mth.lerp(cw, 10.8F,  9.9F), hit2HipZ  = Mth.lerp(cw, -2.2F, -1.4F);
        final float hit3HipY  = Mth.lerp(cw, 10.6F,  9.7F), hit3HipZ  = Mth.lerp(cw, -2.6F, -1.8F);

        final float holdYaw  = fromPhalanx ? -50.0F : Mth.lerp(cw, -60.0F, -58.0F);
        final float holdPitch = fromPhalanx ? Mth.lerp(cw, 0.0F, 6.0F) : Mth.lerp(cw, 6.0F, 20.0F);
        final float coil1Yaw = Mth.lerp(cw, -70.0F, -68.0F), coil1Pitch = Mth.lerp(cw,  3.0F, 16.0F);
        final float hit1Yaw  = Mth.lerp(cw, -40.0F, -38.0F), hit1Pitch  = Mth.lerp(cw, 18.0F, 26.0F);
        final float coil2Yaw = Mth.lerp(cw, -70.0F, -68.0F), coil2Pitch = Mth.lerp(cw,  2.0F, 14.0F);
        final float hit2Yaw  = Mth.lerp(cw, -40.0F, -38.0F), hit2Pitch  = Mth.lerp(cw, 16.0F, 24.0F);
        final float coil3Yaw = Mth.lerp(cw, -72.0F, -70.0F), coil3Pitch = Mth.lerp(cw,  2.0F, 14.0F);
        final float hit3Yaw  = Mth.lerp(cw, -36.0F, -34.0F), hit3Pitch  = Mth.lerp(cw, 20.0F, 28.0F);

        Vector3f gR, gL;
        float hipY, hipZ, targetYaw, bodyPitch;
        if (t <= 4.0F) {
            float k = smooth(t / 4.0F);
            gR = new Vector3f(holdR).lerp(coil1R, k); gL = new Vector3f(holdL).lerp(coil1L, k);
            hipY = Mth.lerp(k, holdHipY, coilHipY); hipZ = Mth.lerp(k, holdHipZ, coilHipZ);
            targetYaw = Mth.lerp(k, holdYaw, coil1Yaw); bodyPitch = Mth.lerp(k, holdPitch, coil1Pitch);
        } else if (t <= 5.6F) {
            float k = 1.0F - (float) Math.pow(1.0F - (t - 4.0F) / 1.6F, 2.5D);
            gR = new Vector3f(coil1R).lerp(hit1R, k); gL = new Vector3f(coil1L).lerp(hit1L, k);
            hipY = Mth.lerp(k, coilHipY, hit1HipY); hipZ = Mth.lerp(k, coilHipZ, hit1HipZ);
            targetYaw = Mth.lerp(k, coil1Yaw, hit1Yaw); bodyPitch = Mth.lerp(k, coil1Pitch, hit1Pitch);
        } else if (t <= 6.6F) {
            gR = new Vector3f(hit1R); gL = new Vector3f(hit1L);
            hipY = hit1HipY; hipZ = hit1HipZ; targetYaw = hit1Yaw; bodyPitch = hit1Pitch;
        } else if (t <= 8.0F) {
            float k = smooth((t - 6.6F) / 1.4F);
            gR = new Vector3f(hit1R).lerp(coil2R, k); gL = new Vector3f(hit1L).lerp(coil2L, k);
            hipY = Mth.lerp(k, hit1HipY, coilHipY); hipZ = Mth.lerp(k, hit1HipZ, coilHipZ);
            targetYaw = Mth.lerp(k, hit1Yaw, coil2Yaw); bodyPitch = Mth.lerp(k, hit1Pitch, coil2Pitch);
        } else if (t <= 9.6F) {
            float k = 1.0F - (float) Math.pow(1.0F - (t - 8.0F) / 1.6F, 2.5D);
            gR = new Vector3f(coil2R).lerp(hit2R, k); gL = new Vector3f(coil2L).lerp(hit2L, k);
            hipY = Mth.lerp(k, coilHipY, hit2HipY); hipZ = Mth.lerp(k, coilHipZ, hit2HipZ);
            targetYaw = Mth.lerp(k, coil2Yaw, hit2Yaw); bodyPitch = Mth.lerp(k, coil2Pitch, hit2Pitch);
        } else if (t <= 10.6F) {
            gR = new Vector3f(hit2R); gL = new Vector3f(hit2L);
            hipY = hit2HipY; hipZ = hit2HipZ; targetYaw = hit2Yaw; bodyPitch = hit2Pitch;
        } else if (t <= 12.1F) {
            float k = smooth((t - 10.6F) / 1.5F);
            gR = new Vector3f(hit2R).lerp(coil3R, k); gL = new Vector3f(hit2L).lerp(coil3L, k);
            hipY = Mth.lerp(k, hit2HipY, coilHipY); hipZ = Mth.lerp(k, hit2HipZ, coilHipZ + 0.2F);
            targetYaw = Mth.lerp(k, hit2Yaw, coil3Yaw); bodyPitch = Mth.lerp(k, hit2Pitch, coil3Pitch);
        } else if (t <= 14.3F) {
            float k = 1.0F - (float) Math.pow(1.0F - (t - 12.1F) / 2.2F, 2.6D);
            gR = new Vector3f(coil3R).lerp(hit3R, k); gL = new Vector3f(coil3L).lerp(hit3L, k);
            hipY = Mth.lerp(k, coilHipY, hit3HipY); hipZ = Mth.lerp(k, coilHipZ + 0.2F, hit3HipZ);
            targetYaw = Mth.lerp(k, coil3Yaw, hit3Yaw); bodyPitch = Mth.lerp(k, coil3Pitch, hit3Pitch);
        } else if (t <= 16.0F) {
            gR = new Vector3f(hit3R); gL = new Vector3f(hit3L);
            hipY = hit3HipY; hipZ = hit3HipZ; targetYaw = hit3Yaw; bodyPitch = hit3Pitch;
        } else {
            float k = smooth((t - 16.0F) / 6.0F);
            gR = new Vector3f(hit3R).lerp(holdR, k); gL = new Vector3f(hit3L).lerp(holdL, k);
            hipY = Mth.lerp(k, hit3HipY, holdHipY); hipZ = Mth.lerp(k, hit3HipZ, holdHipZ);
            targetYaw = Mth.lerp(k, hit3Yaw, holdYaw); bodyPitch = Mth.lerp(k, hit3Pitch, holdPitch);
        }
        float bodyYaw = Mth.lerp(weight, 0.0F, targetYaw);
        float[] headOvr = {0.0F, 0.0F, 0.0F};
        return buildSpearTwoHandFlexPose(entity, partial, t / 22.0F, weight, gR, gL,
                bodyYaw, bodyPitch, 0.0F, hipY, hipZ, headOvr);
    }

    /**
     * Shield-thrust third-person 24-segment curved flex pose:
     * - Pure RMB guard (before 1st LMB): returns null -> vanilla BLOCK + upright spear carry + free blocking walk.
     * - 1st LMB (SHIELD_FIRST): slams shield onto ground (Stage 1 bash at p=0.26), drops spear sideways to DEAD HORIZONTAL,
     *   then drives a PURE HORIZONTAL STRAIGHT THRUST (戳, pitch=0° — ZERO overhead chop 劈!) at p=0.625 & retracts horizontally.
     * - While RMB stays held (PLANTED): shield stays planted on ground, spear stays horizontal ready, player movement LOCKED!
     * - Repeat LMB while RMB held (SHIELD_THRUST): NO second slam — straight horizontal coil -> straight thrust -> retract!
     * - Release RMB: smooth fade back to normal standing carry & unlock movement.
     */
    static StanceFlexClientActions.Pose toShieldPokeFlexPose(LivingEntity entity, float partial) {
        if (entity == null || !GeAttackFlexData.available() || !ShieldSpearAnimation.available()) return null;
        if (entity.isPassenger() || entity.isFallFlying() || entity.isSwimming()
                || !(entity.getMainHandItem().getItem() instanceof com.sheralle.knightsedge.item.SpearItem)
                || com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(entity.getMainHandItem())
                || StanceClientActions.hasVisual(entity)) return null;
        float pw = ShieldSpearClientActions.plantedWeight(entity, partial);
        float p = ShieldSpearClientActions.pokeProgress(entity, partial);
        if (pw <= 0.002F && p < 0.0F) return null;
        float weight = Math.max(pw, p >= 0.0F ? 1.0F : 0.0F);
        float[][] restR = GeAttackFlexData.restLeg(0);
        float[][] restL = GeAttackFlexData.restLeg(1);
        if (restR == null || restL == null) return null;

        boolean first = ShieldSpearClientActions.isFirstShieldPoke(entity);
        float secs = (entity.tickCount + partial) / 20.0F;
        float breath = (float) Math.sin(secs * (Math.PI * 2.0D / 2.4D)) * 0.14F;

        // Grounded shield at (-3.8, 12.6, -8.2) with lateral spear clearance.
        final Vector3f slamR  = new Vector3f(7.6F, 12.6F, +2.8F), slamL  = new Vector3f(-3.8F, 12.6F, -8.2F);
        final Vector3f liftL  = new Vector3f(-4.4F, 16.4F, -9.8F);
        final Vector3f rdyR   = new Vector3f(7.4F, 12.8F + breath, -1.6F), rdyL = new Vector3f(-3.8F, 12.8F, -8.0F);
        final Vector3f coilR  = new Vector3f(7.6F, 12.8F, +3.6F), coilL  = new Vector3f(-3.8F, 12.8F, -7.8F);
        final Vector3f hitR   = new Vector3f(6.8F, 13.0F, -9.0F), hitL   = new Vector3f(-3.8F, 12.4F, -10.2F);

        Vector3f gR, gL;
        float byaw, bpitch, hipY, hipZ, spPitchDeg;
        if (p < 0.0F) {
            // PLANTED guard (RMB still held after 1st ground slam): shield stays on ground, spear horizontal ready!
            gR = new Vector3f(rdyR); gL = new Vector3f(rdyL);
            byaw = -36.0F; bpitch = 12.0F; hipY = 9.8F + breath * 0.4F; hipZ = -0.5F; spPitchDeg = 2.0F;
        } else if (first) {
            // SHIELD_FIRST: Stage 1 ground-slam (0..0.26) -> horizontal coil (0.26..0.44) -> STRAIGHT HORIZONTAL THRUST (0.44..0.625) -> axial retract!
            if (p <= 0.10F) {
                float k = smooth(p / 0.10F);
                gR = new Vector3f(rdyR).lerp(slamR, k);
                gL = new Vector3f(rdyL).lerp(liftL, k);
                byaw = Mth.lerp(k, -20.0F, -24.0F); bpitch = Mth.lerp(k, 8.0F, 6.0F);
                hipY = Mth.lerp(k, 10.6F, 10.8F); hipZ = Mth.lerp(k, 0.0F, -0.4F);
                spPitchDeg = Mth.lerp(k, 18.0F, 6.0F);
            } else if (p <= 0.26F) {
                float k = 1.0F - (float) Math.pow(1.0F - (p - 0.10F) / 0.16F, 2.4D);
                gR = new Vector3f(slamR);
                gL = new Vector3f(liftL).lerp(slamL, k);
                byaw = Mth.lerp(k, -24.0F, -32.0F); bpitch = Mth.lerp(k, 6.0F, 15.0F);
                hipY = Mth.lerp(k, 10.8F, 9.5F); hipZ = Mth.lerp(k, -0.4F, -1.1F);
                spPitchDeg = Mth.lerp(k, 6.0F, 0.0F);
            } else if (p <= 0.44F) {
                float k = smooth((p - 0.26F) / 0.18F);
                gR = new Vector3f(slamR).lerp(coilR, k);
                gL = new Vector3f(slamL).lerp(coilL, k);
                byaw = Mth.lerp(k, -32.0F, -52.0F); bpitch = Mth.lerp(k, 15.0F, 8.0F);
                hipY = Mth.lerp(k, 9.5F, 9.8F); hipZ = Mth.lerp(k, -1.1F, +0.8F);
                spPitchDeg = 0.0F;
            } else if (p <= 0.625F) {
                float k = 1.0F - (float) Math.pow(1.0F - (p - 0.44F) / 0.185F, 2.8D);
                gR = new Vector3f(coilR).lerp(hitR, k);
                gL = new Vector3f(coilL).lerp(hitL, k);
                byaw = Mth.lerp(k, -52.0F, -22.0F); bpitch = Mth.lerp(k, 8.0F, 18.0F);
                hipY = Mth.lerp(k, 9.8F, 9.6F); hipZ = Mth.lerp(k, +0.8F, -2.2F);
                spPitchDeg = 0.0F;
            } else if (p <= 0.72F) {
                gR = new Vector3f(hitR); gL = new Vector3f(hitL);
                byaw = -22.0F; bpitch = 18.0F; hipY = 9.6F; hipZ = -2.2F; spPitchDeg = 0.0F;
            } else {
                float k = smooth((p - 0.72F) / 0.28F);
                gR = new Vector3f(hitR).lerp(rdyR, k);
                gL = new Vector3f(hitL).lerp(rdyL, k);
                byaw = Mth.lerp(k, -22.0F, -36.0F); bpitch = Mth.lerp(k, 18.0F, 12.0F);
                hipY = Mth.lerp(k, 9.6F, 9.8F); hipZ = Mth.lerp(k, -2.2F, -0.5F);
                spPitchDeg = Mth.lerp(k, 0.0F, 2.0F);
            }
        } else {
            // SHIELD_THRUST (repeat LMB while planted): NO second slam — pure horizontal coil -> straight thrust -> retract!
            if (p <= 0.28F) {
                float k = smooth(p / 0.28F);
                gR = new Vector3f(rdyR).lerp(coilR, k);
                gL = new Vector3f(rdyL).lerp(coilL, k);
                byaw = Mth.lerp(k, -36.0F, -52.0F); bpitch = Mth.lerp(k, 12.0F, 8.0F);
                hipY = 9.8F; hipZ = Mth.lerp(k, -0.5F, +0.8F);
                spPitchDeg = Mth.lerp(k, 2.0F, 0.0F);
            } else if (p <= 0.524F) {
                float k = 1.0F - (float) Math.pow(1.0F - (p - 0.28F) / 0.244F, 2.8D);
                gR = new Vector3f(coilR).lerp(hitR, k);
                gL = new Vector3f(coilL).lerp(hitL, k);
                byaw = Mth.lerp(k, -52.0F, -22.0F); bpitch = Mth.lerp(k, 8.0F, 18.0F);
                hipY = Mth.lerp(k, 9.8F, 9.6F); hipZ = Mth.lerp(k, +0.8F, -2.2F);
                spPitchDeg = 0.0F;
            } else if (p <= 0.64F) {
                gR = new Vector3f(hitR); gL = new Vector3f(hitL);
                byaw = -22.0F; bpitch = 18.0F; hipY = 9.6F; hipZ = -2.2F; spPitchDeg = 0.0F;
            } else {
                float k = smooth((p - 0.64F) / 0.36F);
                gR = new Vector3f(hitR).lerp(rdyR, k);
                gL = new Vector3f(hitL).lerp(rdyL, k);
                byaw = Mth.lerp(k, -22.0F, -36.0F); bpitch = Mth.lerp(k, 18.0F, 12.0F);
                hipY = Mth.lerp(k, 9.6F, 9.8F); hipZ = Mth.lerp(k, -2.2F, -0.5F);
                spPitchDeg = Mth.lerp(k, 0.0F, 2.0F);
            }
        }

        boolean leftMain = entity.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT;
        float headYawDelta = Mth.wrapDegrees(
                Mth.rotLerp(partial, entity.yHeadRotO, entity.yHeadRot)
                        - Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot));
        Quaternionf alignQ = new Quaternionf().rotationY((float) Math.toRadians(leftMain ? headYawDelta : -headYawDelta));
        float aimPitchRad = (float) Math.toRadians(Mth.clamp(entity.getViewXRot(partial), -34.0F, 34.0F)) * 0.55F;
        Quaternionf aimQ = new Quaternionf(alignQ).rotateX(aimPitchRad);

        Vector3f hipWorld = alignQ.transform(new Vector3f(0.0F, hipY, hipZ));
        Quaternionf bodyQ = new Quaternionf(aimQ)
                .rotateY((float) Math.toRadians(byaw))
                .rotateX((float) Math.toRadians(-bpitch));
        org.joml.Matrix4f bodyMat = new org.joml.Matrix4f()
                .translation(hipWorld.x, hipWorld.y, hipWorld.z).rotate(bodyQ);

        Vector3f gripR = new Vector3f(hipWorld).add(aimQ.transform(new Vector3f(gR).sub(0.0F, hipY, hipZ)));
        Vector3f gripL = new Vector3f(hipWorld).add(aimQ.transform(new Vector3f(gL).sub(0.0F, hipY, hipZ)));
        Vector3f shR = bodyMat.transformPosition(new Vector3f(4.65F, 10.6F, 0.0F));
        Vector3f shL = bodyMat.transformPosition(new Vector3f(-4.65F, 10.6F, 0.0F));

        Vector3f poleR = bodyMat.transformDirection(new Vector3f(0.62F, -0.68F, 0.45F)).normalize();
        Vector3f poleL = bodyMat.transformDirection(new Vector3f(-0.55F, -0.45F, 0.65F)).normalize();
        GeIdlePose.ArmSolution solR = GeIdlePose.solveArm(shR, gripR, poleR, -1.70F, -0.06F, 11.4F);
        GeIdlePose.ArmSolution solL = GeIdlePose.solveArm(shL, gripL, poleL, -1.70F, -0.06F, 11.4F);

        Vector3f palmR = solR.matrix().transformPosition(StanceFlexClientActions.bend(0.0F, 11.4F, 0.0F, solR.angle()));
        float spRad = (float) Math.toRadians(spPitchDeg);
        Vector3f shaftDir = aimQ.transform(new Vector3f(0.0F, (float) Math.sin(spRad), -(float) Math.cos(spRad))).normalize();
        final float sR = 5.34F;
        Vector3f zAxis = new Vector3f(1.0F, 0.0F, 0.0F).fma(-shaftDir.x, shaftDir);
        if (zAxis.lengthSquared() < 1.0E-5F) zAxis.set(0.0F, 1.0F, 0.0F).fma(-shaftDir.y, shaftDir);
        zAxis.normalize();
        Vector3f xAxis = new Vector3f(shaftDir).cross(zAxis).normalize();
        zAxis = new Vector3f(xAxis).cross(shaftDir).normalize();
        Vector3f gripOrigin = new Vector3f(palmR).fma(-sR, shaftDir);
        org.joml.Matrix4f weaponMat = new org.joml.Matrix4f().set(
                xAxis.x, xAxis.y, xAxis.z, 0.0F,
                shaftDir.x, shaftDir.y, shaftDir.z, 0.0F,
                zAxis.x, zAxis.y, zAxis.z, 0.0F,
                gripOrigin.x, gripOrigin.y, gripOrigin.z, 1.0F);

        float[][] limbs = new float[4][];
        limbs[0] = solR.matrix().get(new float[16]);
        limbs[1] = solL.matrix().get(new float[16]);
        limbs[2] = new org.joml.Matrix4f().get(new float[16]);
        limbs[3] = new org.joml.Matrix4f().get(new float[16]);
        float[] angles = {solR.angle(), solL.angle(), 0.0F, 0.0F};

        // Grounded braced legs (movement is locked while shield is planted on the ground!).
        float lunge = Mth.clamp((bpitch - 8.0F) / 10.0F, 0.0F, 1.0F);
        Quaternionf legYawQ = new Quaternionf(alignQ).rotateY((float) Math.toRadians(byaw * 0.72F));
        Vector3f rHipW = bodyMat.transformPosition(new Vector3f(1.9F, 0.0F, 0.0F));
        Vector3f lHipW = bodyMat.transformPosition(new Vector3f(-1.9F, 0.0F, 0.0F));
        float[][][] legs = new float[2][][];
        legs[0] = bentLeg(restR, rHipW.x, rHipW, new Quaternionf(legYawQ).rotateZ(0.06F).rotateX(-0.36F - 0.16F * lunge), 0.34F + 0.14F * lunge);
        legs[1] = bentLeg(restL, lHipW.x, lHipW, new Quaternionf(legYawQ).rotateZ(-0.06F).rotateX(+0.44F + 0.16F * lunge), 0.42F + 0.18F * lunge);

        Vector3f neck = bodyMat.transformPosition(new Vector3f(0.0F, 12.0F, 0.0F));
        float[] headPos = {neck.x, neck.y, neck.z};
        float[] headOvr = {0.0F, 0.0F, 0.0F};
        StanceFlexData.Frame frame = new StanceFlexData.Frame(Math.max(0.0F, p), bodyMat.get(new float[16]),
                weaponMat.get(new float[16]), headPos, limbs, angles, legs);
        // spearThrust=true, shieldUpright=false: 1P uses shieldThrust1P; 3P offhand shield uses transformShield (true ground-slam + grounded hold!).
        return new StanceFlexClientActions.Pose(frame, weight, leftMain, false, null, true, null, headOvr, false);
    }

    /**
     * First-person and shield-bone frame for shield-thrust:
     * - Stage 1 on 1st LMB (0..0.26): authored Blockbench shield slams DOWN onto the ground!
     * - Shield stays planted on ground continuously across PLANTED guard & repeat SHIELD_THRUST until RMB is released!
     * - Spear ALWAYS performs a dead-straight horizontal THRUST (戳, pitch=0° — NEVER an overhead chop 劈!).
     */
    static ShieldSpearAnimation.Frame shieldThrust1P(boolean first, float p, float plantedW) {
        if (!SpearOrdinaryAnimation.available() || !ShieldSpearAnimation.available()) return null;
        SpearAnimationSamples.Sample base = SpearOrdinaryAnimation.sample("thrust", 0.22F);
        if (base == null) return null;
        final float slamEndFrac = (float) (com.sheralle.knightsedge.util.SpearThrustTiming.SHIELD_FIRST_BASH_SECONDS
                / com.sheralle.knightsedge.util.SpearThrustTiming.SHIELD_FIRST_CLIP_SECONDS);

        // Shield bone: true authored ground-slam during first 0..0.26, then firmly planted on ground!
        float shieldClipFrac = (first && p >= 0.0F && p <= 0.26F)
                ? (p / 0.26F) * slamEndFrac
                : slamEndFrac;
        ShieldSpearAnimation.Frame shieldRef = ShieldSpearAnimation.sample(true, shieldClipFrac);
        if (shieldRef == null) return null;

        float poke;
        float entryTiltDeg = 0.0F;
        float shieldBraceZ = 0.0F;
        if (p < 0.0F) {
            // Planted guard ready (RMB held after 1st ground slam)
            poke = 0.00F;
        } else if (first) {
            if (p <= 0.26F) {
                float k = smooth(p / 0.26F);
                entryTiltDeg = Mth.lerp(k, 28.0F, 0.0F);
                poke = Mth.lerp(k, 0.02F, -0.14F);
            } else if (p <= 0.44F) {
                float k = smooth((p - 0.26F) / 0.18F);
                poke = Mth.lerp(k, -0.14F, -0.20F);
            } else if (p <= 0.625F) {
                float k = 1.0F - (float) Math.pow(1.0F - (p - 0.44F) / 0.185F, 2.8D);
                poke = Mth.lerp(k, -0.20F, 0.50F);
                shieldBraceZ = -1.6F * k;
            } else if (p <= 0.72F) {
                poke = 0.50F;
                shieldBraceZ = -1.6F;
            } else {
                float k = smooth((p - 0.72F) / 0.28F);
                poke = Mth.lerp(k, 0.50F, 0.00F);
                shieldBraceZ = Mth.lerp(k, -1.6F, 0.0F);
            }
        } else {
            if (p <= 0.28F) {
                float k = smooth(p / 0.28F);
                poke = Mth.lerp(k, 0.00F, -0.20F);
            } else if (p <= 0.524F) {
                float k = 1.0F - (float) Math.pow(1.0F - (p - 0.28F) / 0.244F, 2.8D);
                poke = Mth.lerp(k, -0.20F, 0.50F);
                shieldBraceZ = -1.6F * k;
            } else if (p <= 0.64F) {
                poke = 0.50F;
                shieldBraceZ = -1.6F;
            } else {
                float k = smooth((p - 0.64F) / 0.36F);
                poke = Mth.lerp(k, 0.50F, 0.00F);
                shieldBraceZ = Mth.lerp(k, -1.6F, 0.0F);
            }
        }

        float pw = Mth.clamp(plantedW, 0.0F, 1.0F);
        float drop = 1.0F - pw;
        // MC ModelPart space: -X=right, -Y=up, -Z=forward -> rotateX(-deg) tilts tip UP toward idle carry!
        Quaternionf spearQ = new Quaternionf().rotateX((float) Math.toRadians(-(entryTiltDeg + drop * 24.0F)));
        SpearAnimationSamples.Sample rotated = coupleRightHandAndWeapon(base, spearQ, null, 0.0F);
        // Apply dead-straight axial horizontal stab translation (-Z = forward, -X = right clearance from shield, -Y = slight lift on release).
        Vector3f thrustPos = new Vector3f(rotated.position()).add(-0.08F + drop * 0.06F, -drop * 0.12F, -poke + drop * 0.10F);
        SpearAnimationSamples.Sample thrust = new SpearAnimationSamples.Sample(
                rotated.right(), rotated.left(), rotated.weapon(), thrustPos,
                rotated.rightPivot(), rotated.leftPivot(),
                rotated.body(), rotated.head(), rotated.rightLeg(), rotated.leftLeg());
        SpearAnimationSamples.Part sh = shieldRef.shield();
        if (Math.abs(shieldBraceZ) > 0.01F || drop > 0.002F) {
            // MC space (+Y=down): -drop*4.59 lifts the planted shield cleanly UP off the ground back to guard height on RMB release!
            Vector3f shPos = new Vector3f(sh.position()).add(drop * 0.68F, -drop * 4.59F, shieldBraceZ + drop * 0.95F);
            sh = new SpearAnimationSamples.Part(new Quaternionf(sh.rotation()), shPos);
        }
        return new ShieldSpearAnimation.Frame(thrust, sh);
    }

    static StanceFlexClientActions.Pose toThrustFlexPose(LivingEntity entity, float partial) {
        if (!GeAttackFlexData.available() || PhalanxClientActions.showing(entity)) return null;
        if (SpearOrdinaryClientActions.crouching(entity)
                || ShieldSpearClientActions.keepVisible(entity)
                || ShieldSpearClientActions.shield(entity.getOffhandItem())) return null;
        if (entity.isPassenger() || entity.isFallFlying() || entity.isSwimming()) return null;
        float p = SpearThrustClientActions.tpVisualProgress(entity, partial);
        if (p < 0.0F || p > 1.0F) return null;
        // Smooth 5.5t entry / 6.5t exit matched to 28-tick clip (zero snap to/from idle carry!).
        float weight = smooth(p / 0.20F) * smooth((1.0F - p) / 0.24F);
        if (weight <= 0.002F) return null;

        // Python-verified v50 PLANTED-HIP dead-straight horizontal -Z (hipZ=0.0, byaw=0->-50->0, 6.0px stroke!):
        final Vector3f holdR  = new Vector3f(4.8F, 17.5F,  0.0F);
        final Vector3f holdL  = new Vector3f(4.8F, 17.5F, -6.8F);
        final Vector3f coilR  = new Vector3f(4.8F, 17.5F,  3.0F);
        final Vector3f coilL  = new Vector3f(4.8F, 17.5F, -3.8F);
        final Vector3f burstR = new Vector3f(4.8F, 17.5F, -3.0F);
        final Vector3f burstL = new Vector3f(4.8F, 17.5F, -9.8F);

        Vector3f gR, gL;
        float bodyPitch = 0.0F;
        if (p <= 0.26F) {
            float k = smooth(p / 0.26F);
            gR = new Vector3f(holdR).lerp(coilR, k);
            gL = new Vector3f(holdL).lerp(coilL, k);
        } else if (p <= 0.46F) {
            float k = 1.0F - (float) Math.pow(1.0F - (p - 0.26F) / 0.20F, 2.3D);
            gR = new Vector3f(coilR).lerp(burstR, k);
            gL = new Vector3f(coilL).lerp(burstL, k);
            bodyPitch = 4.0F * k;
        } else if (p <= 0.62F) {
            gR = new Vector3f(burstR);
            gL = new Vector3f(burstL);
            bodyPitch = 4.0F;
        } else {
            float k = smooth((p - 0.62F) / 0.38F);
            gR = new Vector3f(burstR).lerp(holdR, k);
            gL = new Vector3f(burstL).lerp(holdL, k);
            bodyPitch = 4.0F * (1.0F - k);
        }
        float bodyYaw = Mth.lerp(weight, 0.0F, -50.0F);
        float[] headOvr = {0.0F, 0.0F, 0.0F};
        return buildSpearTwoHandFlexPose(entity, partial, p, weight, gR, gL,
                bodyYaw, bodyPitch, 0.0F, 12.0F, 0.0F, headOvr);
    }

    private static StanceFlexClientActions.Pose buildSpearTwoHandFlexPose(
            LivingEntity entity, float partial, float p, float weight,
            Vector3f gRWorld, Vector3f gLWorld,
            float bodyYawDeg, float bodyPitchDeg, float bodyRollDeg,
            float hipY, float hipZ, float[] headOvr) {
        float[][] restR = GeAttackFlexData.restLeg(0);
        float[][] restL = GeAttackFlexData.restLeg(1);
        if (restR == null || restL == null) return null;

        boolean leftMain = entity.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT;
        final float sR = 5.34F;
        float headYawDelta = Mth.wrapDegrees(
                Mth.rotLerp(partial, entity.yHeadRotO, entity.yHeadRot)
                        - Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot));
        float alignYawRad = (float) Math.toRadians(leftMain ? headYawDelta : -headYawDelta) * weight;
        Quaternionf alignQ = new Quaternionf().rotationY(alignYawRad);
        float walkSpeed = Mth.clamp(entity.walkAnimation.speed(partial), 0.0F, 1.0F);
        float walkPos = entity.walkAnimation.position(partial);
        float moveBlend = smooth(walkSpeed / 0.35F);
        boolean crouchMove = SpearOrdinaryClientActions.crouching(entity);
        float strideSin = (float) Math.sin(walkPos * 0.6662F) * walkSpeed;
        float bobY = moveBlend * Math.abs(strideSin) * (crouchMove ? 0.18F : (entity.isSprinting() ? 0.50F : 0.30F));
        float baseHipY = hipY;
        hipY += bobY;

        Vector3f hipWorld = alignQ.transform(new Vector3f(0.0F, hipY, hipZ));
        float aimPitchRad = (float) Math.toRadians(Mth.clamp(entity.getViewXRot(partial), -36.0F, 36.0F)) * 0.60F * weight;
        Quaternionf aimQ = new Quaternionf(alignQ).rotateX(aimPitchRad);
        Quaternionf bodyQ = new Quaternionf(aimQ)
                .rotateY((float) Math.toRadians(bodyYawDeg))
                .rotateX((float) Math.toRadians(-bodyPitchDeg))
                .rotateZ((float) Math.toRadians(bodyRollDeg));
        org.joml.Matrix4f bodyMat = new org.joml.Matrix4f()
                .translation(hipWorld.x, hipWorld.y, hipWorld.z).rotate(bodyQ);

        Vector3f gripR = new Vector3f(hipWorld).add(aimQ.transform(new Vector3f(gRWorld).sub(0.0F, baseHipY, hipZ)));
        Vector3f gripL = new Vector3f(hipWorld).add(aimQ.transform(new Vector3f(gLWorld).sub(0.0F, baseHipY, hipZ)));
        Vector3f shR = bodyMat.transformPosition(new Vector3f(4.65F, 10.6F, 0.0F));
        Vector3f shL = bodyMat.transformPosition(new Vector3f(-4.65F, 10.6F, 0.0F));

        // Outward-clear elbow poles prevent ribcage/chestplate clipping during Flurry & Phalanx.
        Vector3f poleR = bodyMat.transformDirection(new Vector3f(0.80F, -0.45F, 0.42F)).normalize();
        Vector3f poleL = bodyMat.transformDirection(new Vector3f(-0.55F, -0.68F, 0.48F)).normalize();
        GeIdlePose.ArmSolution solR = GeIdlePose.solveArm(shR, gripR, poleR, -1.70F, 0.0F, 11.4F);
        GeIdlePose.ArmSolution solL = GeIdlePose.solveArm(shL, gripL, poleL, -1.70F, 0.0F, 11.4F);

        Vector3f palmR = solR.matrix().transformPosition(StanceFlexClientActions.bend(0.0F, 11.4F, 0.0F, solR.angle()));
        Vector3f palmL = solL.matrix().transformPosition(StanceFlexClientActions.bend(0.0F, 11.4F, 0.0F, solL.angle()));
        Vector3f shaftDir = new Vector3f(palmL).sub(palmR);
        if (shaftDir.lengthSquared() < 1.0E-5F) shaftDir.set(0.0F, 0.0F, -1.0F);
        shaftDir.normalize();
        // Match spear.idle's exact BB zAxis = (+1, 0, 0) (rotation axis = [-1,0,0], pure 80.0° vertical pitch,
        // ZERO roll / ZERO yaw whip during idle <-> Phalanx <-> PhantomFlurry transitions!).
        Vector3f zAxis = new Vector3f(1.0F, 0.0F, 0.0F).fma(-shaftDir.x, shaftDir);
        if (zAxis.lengthSquared() < 1.0E-5F) zAxis.set(0.0F, 1.0F, 0.0F).fma(-shaftDir.y, shaftDir);
        zAxis.normalize();
        Vector3f xAxis = new Vector3f(shaftDir).cross(zAxis).normalize();
        zAxis = new Vector3f(xAxis).cross(shaftDir).normalize();
        Vector3f gripOrigin = new Vector3f(palmR).fma(-sR, shaftDir);
        org.joml.Matrix4f weaponMat = new org.joml.Matrix4f().set(
                xAxis.x, xAxis.y, xAxis.z, 0.0F,
                shaftDir.x, shaftDir.y, shaftDir.z, 0.0F,
                zAxis.x, zAxis.y, zAxis.z, 0.0F,
                gripOrigin.x, gripOrigin.y, gripOrigin.z, 1.0F);

        float[][] limbs = new float[4][];
        limbs[0] = solR.matrix().get(new float[16]);
        limbs[1] = solL.matrix().get(new float[16]);
        limbs[2] = new org.joml.Matrix4f().get(new float[16]);
        limbs[3] = new org.joml.Matrix4f().get(new float[16]);
        float[] angles = {solR.angle(), solL.angle(), 0.0F, 0.0F};

        float leanFrac = Mth.clamp(bodyPitchDeg / 18.0F, -1.0F, 1.0F);
        float stance = Math.max(Math.abs(bodyYawDeg) / 56.0F, Math.abs(leanFrac));
        float lunge = Math.max(0.0F, leanFrac);

        // Keep legs forward-aligned when walking/sprinting (no crab-walk sideways skating!).
        float strideAmp = crouchMove ? 0.56F : (entity.isSprinting() ? 0.88F : 0.72F);
        float legYawDeg = Mth.lerp(moveBlend, bodyYawDeg, bodyYawDeg * 0.12F);
        float rThighRad = Mth.lerp(moveBlend * 0.90F, -0.52F * lunge, strideSin * strideAmp);
        float rKneeRad = Mth.lerp(moveBlend * 0.75F, 0.14F * stance + 0.12F * lunge,
                0.16F + Math.max(0.0F, -strideSin) * 0.52F);
        float lThighRad = Mth.lerp(moveBlend * 0.90F, 0.60F * lunge, -strideSin * strideAmp);
        float lKneeRad = Mth.lerp(moveBlend * 0.75F, 0.48F * lunge + 0.12F * stance,
                0.16F + Math.max(0.0F, strideSin) * 0.52F);
        Quaternionf legYawQ = new Quaternionf(alignQ).rotateY((float) Math.toRadians(legYawDeg));
        Vector3f rHipW = bodyMat.transformPosition(new Vector3f(1.9F, 0.0F, 0.0F));
        Vector3f lHipW = bodyMat.transformPosition(new Vector3f(-1.9F, 0.0F, 0.0F));
        Quaternionf rHipQ = new Quaternionf(legYawQ).rotateZ(0.05F * stance).rotateX(rThighRad);
        Quaternionf lHipQ = new Quaternionf(legYawQ).rotateZ(-0.05F * stance).rotateX(lThighRad);
        float[][][] legs = new float[2][][];
        legs[0] = bentLeg(restR, rHipW.x, rHipW, rHipQ, rKneeRad);
        legs[1] = bentLeg(restL, lHipW.x, lHipW, lHipQ, lKneeRad);

        Vector3f neck = bodyMat.transformPosition(new Vector3f(0.0F, 12.0F, 0.0F));
        float[] headPos = {neck.x, neck.y, neck.z};
        StanceFlexData.Frame frame = new StanceFlexData.Frame(p, bodyMat.get(new float[16]),
                weaponMat.get(new float[16]), headPos, limbs, angles, legs);
        return new StanceFlexClientActions.Pose(frame, weight, leftMain, false, null, true, null, headOvr);
    }

    private static Vector3f slerpVec(Vector3f a, Vector3f b, float k) {
        if (a.lengthSquared() < 1.0E-8F) return new Vector3f(b).normalize();
        if (b.lengthSquared() < 1.0E-8F) return new Vector3f(a).normalize();
        Vector3f na = new Vector3f(a).normalize();
        Vector3f nb = new Vector3f(b).normalize();
        float dot = Mth.clamp(na.dot(nb), -1.0F, 1.0F);
        float theta = (float) Math.acos(dot);
        if (theta < 1.0E-4F) return na;
        float s = (float) Math.sin(theta);
        if (Math.abs(s) < 1.0E-4F) {
            Vector3f ortho = Math.abs(na.y) < 0.9F ? new Vector3f(0, 1, 0) : new Vector3f(1, 0, 0);
            Vector3f axis = new Vector3f(na).cross(ortho).normalize();
            return new Quaternionf().rotationAxis(theta * k, axis).transform(na).normalize();
        }
        return na.mul((float) Math.sin((1.0F - k) * theta) / s)
                .fma((float) Math.sin(k * theta) / s, nb).normalize();
    }

    /**
     * Converts the EXACT 3236f84 spear_actions.world.json ground action samples (attack, crouch_attack,
     * thrust, hold, walk_two_hand, crouch_walk_two_hand, sprint_two_hand, retract, crouch_thrust,
     * crouch_hold, crouch_retract) into 24-segment curved elbow & knee StanceFlexClientActions.Pose
     * with 0.000 px palm-to-shaft weld. Skips mounted, elytra (v53c untouched), shield-poke, Ge, and Stance II.
     */
    static StanceFlexClientActions.Pose sampleToSpearFlexPose(LivingEntity entity, float partial) {
        if (entity == null || !GeAttackFlexData.available() || !SpearOrdinaryAnimation.available()) return null;
        if (entity.isPassenger() || entity.isFallFlying() || entity.isSwimming()
                || !(entity.getMainHandItem().getItem() instanceof com.sheralle.knightsedge.item.SpearItem)
                || com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(entity.getMainHandItem())
                || ShieldSpearClientActions.keepVisible(entity)
                || ShieldSpearClientActions.shield(entity.getOffhandItem())
                || StanceClientActions.hasVisual(entity)
                || PhantomFlurryClientActions.active(entity)) return null;

        boolean phalanx = PhalanxClientActions.showing(entity);
        boolean thrust = !phalanx && SpearThrustClientActions.active(entity);
        if (!phalanx && !thrust) return null;

        float weight;
        float progress;
        if (phalanx) {
            weight = PhalanxClientActions.phalanxFlexWeight(entity, partial);
            progress = weight;
        } else {
            float p = SpearThrustClientActions.ordinaryProgress(entity, partial);
            if (p < 0.0F || p > 1.0F) return null;
            weight = smooth(p / 0.14F) * smooth((1.0F - p) / 0.16F);
            progress = p;
        }
        if (weight <= 0.002F) return null;

        SpearAnimationSamples.Sample s = PhalanxClientActions.refinedThirdPersonSample(entity, partial);
        if (s == null) return null;
        float[][] restR = GeAttackFlexData.restLeg(0);
        float[][] restL = GeAttackFlexData.restLeg(1);
        if (restR == null || restL == null) return null;

        // Remove horizontal bodyPos drift rigidly across the whole skeleton (zero arm stretch / zero skating!).
        Vector3f bp = s.body().position();
        Vector3f driftXZ = new Vector3f(bp.x, 0.0F, bp.z);
        Vector3f bodyPosNoDrift = new Vector3f(bp).sub(driftXZ);
        Quaternionf bodyQ_MC = s.body().rotation();
        Vector3f hipMC = new Vector3f(bodyPosNoDrift).add(bodyQ_MC.transform(new Vector3f(0.0F, 12.0F, 0.0F)));
        Vector3f hipBB = mcToBB(hipMC);
        Quaternionf bodyQ_BB = mcRotToBB(bodyQ_MC);
        org.joml.Matrix4f bodyMat = new org.joml.Matrix4f()
                .translation(hipBB.x, hipBB.y, hipBB.z).rotate(bodyQ_BB);

        Vector3f shR = bodyMat.transformPosition(new Vector3f(4.65F, 10.6F, 0.0F));
        Vector3f shL = bodyMat.transformPosition(new Vector3f(-4.65F, 10.6F, 0.0F));

        Vector3f pR_MC = new Vector3f(s.rightPivot()).add(s.right().transform(new Vector3f(-0.5F, 10.0F, 0.0F))).sub(driftXZ);
        Vector3f pL_MC = new Vector3f(s.leftPivot()).add(s.left().transform(new Vector3f(0.5F, 10.0F, 0.0F))).sub(driftXZ);
        Vector3f pR_BB = mcToBB(pR_MC);
        Vector3f pL_BB = mcToBB(pL_MC);

        Vector3f authoredUpMC = s.weapon().transform(new Vector3f(0.0F, -1.0F, 0.0F)).normalize();
        Vector3f authoredUpBB = new Vector3f(-authoredUpMC.x, -authoredUpMC.y, authoredUpMC.z).normalize();
        if (phalanx) {
            // Keep spear.thrust entry/hold strictly in the vertical YZ plane (eliminate -55° start tilt!).
            if (authoredUpBB.y * authoredUpBB.y + authoredUpBB.z * authoredUpBB.z > 1.0E-5F) {
                authoredUpBB.set(0.0F, authoredUpBB.y, authoredUpBB.z).normalize();
            }
        }
        Vector3f handSpan = new Vector3f(pL_BB).sub(pR_BB);
        float sep = handSpan.length();
        float dot = sep > 0.5F ? authoredUpBB.dot(new Vector3f(handSpan).div(sep)) : -1.0F;
        float twoHandW = smooth((dot - 0.55F) / 0.30F);

        final float maxArmReach = 11.38F;
        if (twoHandW > 0.001F) {
            // Keep left palm seated strictly along the exact authored shaft line (zero 30° sideways hijack!).
            float targetSep = Math.max(sep, 5.8F);
            Vector3f onAxisL = new Vector3f(pR_BB).fma(targetSep, authoredUpBB);
            pL_BB.lerp(onAxisL, twoHandW);
            float overR = Math.max(0.0F, pR_BB.distance(shR) - maxArmReach);
            float overL = Math.max(0.0F, pL_BB.distance(shL) - maxArmReach);
            if (overR > 0.0F || overL > 0.0F) {
                Vector3f midSh = new Vector3f(shR).add(shL).mul(0.5F);
                Vector3f midP = new Vector3f(pR_BB).add(pL_BB).mul(0.5F);
                Vector3f pullDir = new Vector3f(midSh).sub(midP);
                if (pullDir.lengthSquared() > 1.0E-5F) {
                    pullDir.normalize();
                    float mag = Math.min(3.0F, Math.max(overR, overL));
                    pR_BB.fma(mag * twoHandW, pullDir);
                    pL_BB.fma(mag * twoHandW, pullDir);
                }
            }
        }
        pR_BB = pullSoft(shR, pR_BB, maxArmReach);
        pL_BB = pullSoft(shL, pL_BB, maxArmReach);

        Vector3f poleR = bodyMat.transformDirection(new Vector3f(0.75F, -0.48F, 0.45F)).normalize();
        Vector3f poleL = bodyMat.transformDirection(new Vector3f(-0.55F, -0.68F, 0.48F)).normalize();
        GeIdlePose.ArmSolution solR = GeIdlePose.solveArm(shR, pR_BB, poleR, -1.70F, 0.0F, 11.4F);
        GeIdlePose.ArmSolution solL = GeIdlePose.solveArm(shL, pL_BB, poleL, -1.70F, 0.0F, 11.4F);

        Vector3f palmR = solR.matrix().transformPosition(StanceFlexClientActions.bend(0.0F, 11.4F, 0.0F, solR.angle()));
        // Drive weapon strictly along authoredUpBB (0.00° yaw drift, zero sideways whip!), pinned to palmR.
        Vector3f shaftDir = new Vector3f(authoredUpBB).normalize();

        final float sR = 5.34F;
        // Match spear.idle's exact BB zAxis = (+1, 0, 0) -> pure 80.0° vertical pitch around [-1,0,0], zero whip!
        Vector3f zAxis = new Vector3f(1.0F, 0.0F, 0.0F).fma(-shaftDir.x, shaftDir);
        if (zAxis.lengthSquared() < 1.0E-5F) zAxis.set(0.0F, 1.0F, 0.0F).fma(-shaftDir.y, shaftDir);
        zAxis.normalize();
        Vector3f xAxis = new Vector3f(shaftDir).cross(zAxis).normalize();
        zAxis = new Vector3f(xAxis).cross(shaftDir).normalize();
        Vector3f gripOrigin = new Vector3f(palmR).fma(-sR, shaftDir);
        org.joml.Matrix4f weaponMat = new org.joml.Matrix4f().set(
                xAxis.x, xAxis.y, xAxis.z, 0.0F,
                shaftDir.x, shaftDir.y, shaftDir.z, 0.0F,
                zAxis.x, zAxis.y, zAxis.z, 0.0F,
                gripOrigin.x, gripOrigin.y, gripOrigin.z, 1.0F);

        float[][] limbs = new float[4][];
        limbs[0] = solR.matrix().get(new float[16]);
        limbs[1] = solL.matrix().get(new float[16]);
        limbs[2] = new org.joml.Matrix4f().get(new float[16]);
        limbs[3] = new org.joml.Matrix4f().get(new float[16]);
        float[] angles = {solR.angle(), solL.angle(), 0.0F, 0.0F};

        // Grounded bent-knee legs anchored to torso hips, matching authored leg swings + natural knee flexion.
        boolean crouch = SpearOrdinaryClientActions.crouching(entity);
        float walkSpeed = Mth.clamp(entity.walkAnimation.speed(partial), 0.0F, 1.0F);
        float walkPos = entity.walkAnimation.position(partial);
        float strideSin = (float) Math.sin(walkPos * 0.6662F) * walkSpeed;
        float baseKnee = crouch ? 0.44F : (phalanx ? 0.28F : 0.20F);
        float rKneeRad = baseKnee + Math.max(0.0F, -strideSin) * 0.36F;
        float lKneeRad = baseKnee + Math.max(0.0F, strideSin) * 0.36F;
        if (thrust) {
            float drive = Mth.sin(progress * (float) Math.PI);
            rKneeRad += 0.14F * drive;
            lKneeRad += 0.26F * drive;
        }
        Vector3f rHipW = bodyMat.transformPosition(new Vector3f(1.9F, 0.0F, 0.0F));
        Vector3f lHipW = bodyMat.transformPosition(new Vector3f(-1.9F, 0.0F, 0.0F));
        Quaternionf rHipQ = mcRotToBB(s.rightLeg().rotation());
        Quaternionf lHipQ = mcRotToBB(s.leftLeg().rotation());
        if (walkSpeed > 0.04F) {
            float moveBlend = smooth(walkSpeed / 0.35F);
            float strideAmp = crouch ? 0.58F : (entity.isSprinting() ? 0.86F : 0.70F);
            // Forward-aligned stride so moving LMB / Phalanx never crab-walks or skates!
            Quaternionf strideR = new Quaternionf().rotateX(strideSin * strideAmp);
            Quaternionf strideL = new Quaternionf().rotateX(-strideSin * strideAmp);
            rHipQ = new Quaternionf(rHipQ).slerp(strideR, moveBlend * 0.86F).normalize();
            lHipQ = new Quaternionf(lHipQ).slerp(strideL, moveBlend * 0.86F).normalize();
        }
        float[][][] legs = new float[2][][];
        legs[0] = bentLeg(restR, rHipW.x, rHipW, rHipQ, rKneeRad);
        legs[1] = bentLeg(restL, lHipW.x, lHipW, lHipQ, lKneeRad);

        Vector3f neck = bodyMat.transformPosition(new Vector3f(0.0F, 12.0F, 0.0F));
        float[] headPos = {neck.x, neck.y, neck.z};
        boolean leftMain = entity.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT;
        float[] headOvr = {0.0F, 0.0F, 0.0F};
        StanceFlexData.Frame frame = new StanceFlexData.Frame(progress, bodyMat.get(new float[16]),
                weaponMat.get(new float[16]), headPos, limbs, angles, legs);
        return new StanceFlexClientActions.Pose(frame, weight, leftMain, false, null, true, null, headOvr);
    }

    static StanceFlexClientActions.Pose toFlexPose(LivingEntity entity, float partial) {
        if (!GeAttackFlexData.available()) return null;
        SpearAnimationSamples.Sample s = PhalanxClientActions.refinedThirdPersonSample(entity, partial);
        if (s == null) return null;
        float[][] restR = GeAttackFlexData.restLeg(0);
        float[][] restL = GeAttackFlexData.restLeg(1);
        if (restR == null || restL == null) return null;

        // Convert MC ModelPart coords (x right, y down from 0, hip y=12) to BB coords (-x, 24-y, z).
        boolean leftMain = entity.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT;
        Vector3f bodyPosBB = mcToBB(s.body().position());
        Quaternionf bodyQ = mcRotToBB(s.body().rotation());
        org.joml.Matrix4f bodyMat = new org.joml.Matrix4f().translation(bodyPosBB.x, bodyPosBB.y - 12.0F, bodyPosBB.z).rotate(bodyQ);

        // Anchor shoulders cleanly to torso (eliminating floating left shoulder pivot -10.57 in spear.hold!).
        Vector3f shR = bodyMat.transformPosition(new Vector3f(5.5F, 10.2F, 0.0F));
        Vector3f shL = bodyMat.transformPosition(new Vector3f(-5.5F, 10.2F, 0.0F));
        // Compute authored wrist positions in MC space -> BB space, softly drawn slightly closer so elbows always bend naturally.
        Vector3f wristR_MC = new Vector3f(s.rightPivot()).add(s.right().transform(new Vector3f(0.0F, 10.4F, 0.0F)));
        Vector3f wristL_MC = new Vector3f(s.leftPivot()).add(s.left().transform(new Vector3f(0.0F, 10.4F, 0.0F)));
        Vector3f wristR = pullSoft(shR, mcToBB(wristR_MC), 10.75F);
        Vector3f wristL = pullSoft(shL, mcToBB(wristL_MC), 10.75F);

        GeIdlePose.ArmSolution solR = GeIdlePose.solveArm(shR, wristR, new Vector3f(0.55F, -0.45F, 0.70F), -1.85F, -0.35F, 10.8F);
        GeIdlePose.ArmSolution solL = GeIdlePose.solveArm(shL, wristL, new Vector3f(-0.55F, -0.45F, 0.70F), -1.85F, -0.35F, 10.8F);

        float[][] limbs = new float[4][];
        limbs[0] = solR.matrix().get(new float[16]);
        limbs[1] = solL.matrix().get(new float[16]);
        limbs[2] = new org.joml.Matrix4f().get(new float[16]);
        limbs[3] = new org.joml.Matrix4f().get(new float[16]);
        float[] angles = {solR.angle(), solL.angle(), 0.0F, 0.0F};

        // Smooth bent-knee legs (thigh pitch + knee flexion curving naturally backward).
        float drive = (!PhalanxClientActions.showing(entity) && SpearOrdinaryClientActions.active(entity))
                ? Mth.sin(Mth.clamp(entity.getAttackAnim(partial), 0.0F, 1.0F) * (float) Math.PI) : 0.0F;
        float phalanxKnee = PhalanxClientActions.showing(entity) ? 0.36F : 0.14F;
        float[][][] legs = new float[2][][];
        legs[0] = bentLeg(restR, 2.02F, mcToBB(s.rightLeg().position()), mcRotToBB(s.rightLeg().rotation()), phalanxKnee + drive * 0.25F);
        legs[1] = bentLeg(restL, -2.02F, mcToBB(s.leftLeg().position()), mcRotToBB(s.leftLeg().rotation()), phalanxKnee + drive * 0.32F);

        Vector3f headPosBB = mcToBB(s.head().position());
        float[] headPos = {headPosBB.x, headPosBB.y, headPosBB.z};
        StanceFlexData.Frame frame = new StanceFlexData.Frame(0.0F, bodyMat.get(new float[16]),
                new org.joml.Matrix4f().get(new float[16]), headPos, limbs, angles, legs);
        return new StanceFlexClientActions.Pose(frame, 1.0F, leftMain, true);
    }

    private static Vector3f mcToBB(Vector3f mc) {
        return new Vector3f(-mc.x, 24.0F - mc.y, mc.z);
    }

    private static Quaternionf mcRotToBB(Quaternionf q) {
        // Conjugate rotation by diag(-1, -1, 1) = Rz(180°): flips X and Y, preserves Z and W!
        return new Quaternionf(-q.x, -q.y, q.z, q.w).normalize();
    }

    private static Vector3f pullSoft(Vector3f shoulder, Vector3f target, float maxDist) {
        Vector3f d = new Vector3f(target).sub(shoulder);
        float len = d.length();
        if (len > maxDist && len > 1.0E-4F) d.mul(maxDist / len);
        return new Vector3f(shoulder).add(d);
    }

    static float[][] bentLeg(float[][] rest, float hipX, Vector3f hipPosBB, Quaternionf hipRot, float kneeBendRad) {
        float[][] out = new float[rest.length][3];
        float hipY = Math.max(8.5F, Math.min(13.0F, hipPosBB.y));
        // Adaptive crisp knee hinge centered at y=6.0: R >= 3.05 px prevents inner-vertex inversion / fans!
        float span = Math.min(7.2F, Math.max(3.6F, 3.05F * Math.abs(kneeBendRad)));
        float start = 6.0F - span * 0.5F;
        float end = 6.0F + span * 0.5F;
        float k = kneeBendRad / span;
        for (int i = 0; i < rest.length; i++) {
            // Negate X to match GeAttackFlexData/stance_flex_mesh BB convention (rest x=-2 maps to outer right +X,
            // preventing legs from collapsing inside-out to 0px width during weight=0.50 linear fade!).
            float lx = -rest[i][0];
            // stance_flex_mesh.json: rest y=0 is HIP (top), rest y=12 is FOOT (bottom).
            float lyFromTop = rest[i][1];
            float lz = rest[i][2];
            float t = Math.max(0.0F, Math.min(span, lyFromTop - start));
            float theta = k * t;
            float cy = lyFromTop, cz = 0.0F;
            if (Math.abs(k) > 1.0E-5F && lyFromTop > start) {
                cy = start + (float) Math.sin(theta) / k;
                cz = (1.0F - (float) Math.cos(theta)) / k;
                if (lyFromTop > end) {
                    cy += (lyFromTop - end) * (float) Math.cos(kneeBendRad);
                    cz += (lyFromTop - end) * (float) Math.sin(kneeBendRad);
                }
            }
            float st = (float) Math.sin(theta), ct = (float) Math.cos(theta);
            Vector3f local = new Vector3f(lx, -(cy - lz * st), cz + lz * ct);
            hipRot.transform(local);
            out[i][0] = hipX + local.x;
            out[i][1] = hipY + local.y;
            out[i][2] = hipPosBB.z + local.z;
        }
        return out;
    }
}
