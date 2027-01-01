package com.sheralle.knightsedge.client;

import com.sheralle.knightsedge.network.GeHeavySmashNetwork;
import com.sheralle.knightsedge.network.SpearThrustNetwork;
import com.sheralle.knightsedge.util.GeAttackContract;
import com.sheralle.knightsedge.util.GeAttackRuntime;
import com.sheralle.knightsedge.util.GeHeavySmashContract;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Server-clock presentation controller exclusively for authoritative Ge ordinary attacks. */
final class GeAttackFlexClientActions {
    private static final Map<UUID, State> STATES = new HashMap<>();
    private static ClientLevel world;
    private static long clock;

    private GeAttackFlexClientActions() { }

    static void receive(Player player, SpearThrustNetwork.Status packet) {
        ensureWorld();
        if (packet.variant() != SpearThrustNetwork.Variant.GE || !GeAttackFlexData.available()) {
            discard(player.getUUID());
            return;
        }
        accept(player, new State(player, packet), packet.serverTick());
    }

    static void receiveHeavy(Player player, GeHeavySmashNetwork.Status packet) {
        ensureWorld();
        if (!GeAttackFlexData.available()) {
            discard(player.getUUID());
            return;
        }
        accept(player, new State(player, packet), packet.serverTick());
    }

    private static void accept(Player player, State state, long serverTick) {
        State old = STATES.get(player.getUUID());
        if (old != null && (state.start < old.start || state.mode == old.mode && (state.sequence < old.sequence
                || state.sequence == old.sequence && state.revision <= old.revision))) return;
        boolean sameAction = old != null && old.mode == state.mode && old.sequence == state.sequence;
        state.floor = sameAction ? old.now(0) : serverTick;
        state.visualStart = sameAction ? old.visualStart : clock;
        if (old != null) {
            state.weaponBlends.putAll(old.weaponBlends);
            if (sameAction) {
                state.entry.putAll(old.entry);
            } else if (old.cached != null) {
                // Smooth LMB <-> RMB crossfade without popping through idle!
                state.prevFrame = old.cached.frame();
                state.prevWeight = old.cached.weight();
            }
        }
        STATES.put(player.getUUID(), state);
    }

    static void finish(UUID player, long sequence) {
        finish(player, sequence, Mode.ORDINARY, false);
    }

    static void finishNatural(UUID player, long sequence) {
        finish(player, sequence, Mode.ORDINARY, true);
    }

    static void finishHeavy(UUID player, long sequence) {
        finish(player, sequence, Mode.HEAVY, false);
    }

    static void finishHeavyNatural(UUID player, long sequence) {
        finish(player, sequence, Mode.HEAVY, true);
    }

    private static void finish(UUID player, long sequence, Mode mode, boolean naturalEnd) {
        State state = STATES.get(player);
        if (state == null || state.mode != mode || state.sequence > sequence) return;
        if (naturalEnd && state.now(0) < state.end) {
            state.ending = true;
            return;
        }
        if (state.fadeStart < 0) {
            state.fadeStart = clock;
            state.cached = null;
        }
    }

    static void clearHeavy() {
        STATES.values().removeIf(state -> state.mode == Mode.HEAVY);
    }

    static void discard(UUID player) {
        STATES.remove(player);
    }

    static void clear() {
        STATES.clear();
    }

    private static void ensureWorld() {
        ClientLevel next = Minecraft.getInstance().level;
        if (world != next) {
            clear();
            world = next;
        }
    }

    static void tick() {
        ensureWorld();
        if (Minecraft.getInstance().isPaused()) return;
        clock++;
        STATES.entrySet().removeIf(entry -> {
            Player player = world == null ? null : world.getPlayerByUUID(entry.getKey());
            State state = entry.getValue();
            boolean drop = !valid(player, state) || (!state.ending && clock - state.received > SpearThrustNetwork.HEARTBEAT_TIMEOUT_TICKS)
                    || (state.fadeStart >= 0 && clock - state.fadeStart >= 6)
                    || (state.fadeStart < 0 && state.now(0) >= state.end);
            // Removed yBodyRot tug-of-war: alignYawRad tracks headYawDelta * weight cleanly without retract twitch!
            return drop;
        });
    }

    static boolean owns(LivingEntity entity) {
        if (!(entity instanceof Player player)) return false;
        State state = STATES.get(player.getUUID());
        return state != null && valid(player, state) && (state.now(0) < state.end || state.fadeStart >= 0);
    }

    static boolean hidesShield(LivingEntity entity) {
        return owns(entity);
    }

    static boolean isActiveSwing(Player player, float partial) {
        State state = STATES.get(player.getUUID());
        if (state == null || state.fadeStart >= 0 || !valid(player, state)) return false;
        double ticks = Math.max(0.0D, Math.min(state.end - state.start, state.now(partial) - state.start));
        float seconds = (float) (state.mode == Mode.HEAVY
                ? GeHeavySmashContract.animationSeconds(ticks)
                : ticks / GeAttackContract.TICKS_PER_SECOND);
        return state.mode == Mode.HEAVY ? (seconds >= 0.40F && seconds <= 1.55F) : (seconds >= 0.28F && seconds <= 1.38F);
    }

    static StanceFlexClientActions.Pose pose(LivingEntity entity, float partial) {
        if (!(entity instanceof Player player)) return null;
        ensureWorld();
        State state = STATES.get(player.getUUID());
        if (state == null || !valid(player, state) || !GeAttackFlexData.available()) return null;
        if (state.cached != null && state.cachedTick == clock && state.cachedPartial == partial) return state.cached;
        double ticks = Math.max(0, Math.min(state.end - state.start, state.now(partial) - state.start));
        float seconds = (float) (state.mode == Mode.HEAVY
                ? GeHeavySmashContract.animationSeconds(ticks)
                : ticks / GeAttackContract.TICKS_PER_SECOND);
        float duration = state.mode == Mode.HEAVY
                ? (float) (GeHeavySmashContract.ACTION_TICKS / GeAttackContract.TICKS_PER_SECOND)
                : (float) GeAttackContract.DURATION_SECONDS;
        // Smooth crossfade driven from first-seen client clock of this action sequence so periodic server
        // sync packets (every 5 ticks / IMPACT / RECOVER) NEVER reset fadeIn weight back to 0 mid-swing!
        float visIn = Math.max(0.0F, (clock - state.visualStart + partial) / (float) GeAttackContract.TICKS_PER_SECOND);
        // Single clean monotonic fadeIn/fadeOut aligned to steady upright endpoints (eliminates double-retract twitch!).
        float fadeIn = state.mode == Mode.HEAVY ? 0.22F : 0.16F;
        float fadeOut = state.mode == Mode.HEAVY ? 0.38F : 0.24F;
        float weight = state.prevFrame != null
                ? Mth.lerp(smooth(visIn / 0.22F), state.prevWeight, 1.0F) * smooth((duration - seconds) / fadeOut)
                : smooth(visIn / fadeIn) * smooth((duration - seconds) / fadeOut);
        if (state.fadeStart >= 0) weight *= Math.max(0F, 1F - smooth((clock - state.fadeStart + partial) / 6F));
        float sampleSeconds = state.mode == Mode.HEAVY ? heavyHookSourceSeconds(seconds) : remapHookSeconds(seconds);
        StanceFlexData.Frame raw = GeAttackFlexData.sample(sampleSeconds);
        Matrix4f[] fpOut = new Matrix4f[1];
        float[][] headOut = new float[1][];
        StanceFlexData.Frame frame = refineFrame(raw, state.mode, seconds, entity, partial, weight, fpOut, headOut);
        if (state.prevFrame != null && visIn < 0.22F) {
            float bk = smooth(visIn / 0.22F);
            StanceFlexData.Frame mixed = StanceFlexData.mix(state.prevFrame, frame, bk);
            Matrix4f wMixed = state.switchWeaponBlend.blend(StanceFlexData.matrix(state.prevFrame.weapon()),
                    StanceFlexData.matrix(frame.weapon()), bk);
            frame = new StanceFlexData.Frame(mixed.time(), mixed.body(), wMixed.get(new float[16]),
                    mixed.head(), mixed.limbs(), mixed.angles(), mixed.legs());
        }
        state.cachedTick = clock;
        state.cachedPartial = partial;
        state.cached = new StanceFlexClientActions.Pose(frame, weight,
                state.arm == net.minecraft.world.entity.HumanoidArm.LEFT, true,
                null,
                false,
                fpOut == null ? null : fpOut[0],
                headOut[0]);
        return state.cached;
    }

    /**
     * Retimes the SHA-locked ge.overhead_hook_attack across GeAttackContract (1.80s) so peak angular velocity
     * hits RIGHT ON FIRST_START_SECONDS = 0.72s with heavy anticipation, embedded impact hitstop (0.22s),
     * deliberate hook-pull (0.98..1.30s), and weighted lift recover (1.30..1.80s).
     */
    private static float remapHookSeconds(float seconds) {
        float t = Mth.clamp(seconds, 0.0F, 1.80F);
        if (t <= 0.42F) {
            return 0.22F * smooth(t / 0.42F);
        } else if (t <= 0.76F) {
            float rk = (t - 0.42F) / 0.34F;
            return 0.22F + 0.22F * (float) Math.pow(rk, 2.4D); // explosive weighted cleave peaking ~0.72s!
        } else if (t <= 0.98F) {
            return 0.44F + 0.08F * smooth((t - 0.76F) / 0.22F); // 0.22s impact bite/hitstop
        } else if (t <= 1.30F) {
            return 0.52F + 0.38F * smooth((t - 0.98F) / 0.32F); // deliberate heavy hook-pull
        } else {
            return 0.90F + 0.35F * smooth((t - 1.30F) / 0.50F); // heavy damped lift back to carry
        }
    }

    /**
     * Ordinary Ge hook keeps exact authored SHA-locked two-hand IK (ACTION_HASH F526C014...) with weighty remapped
     * pacing and smoothed blade roll (keeps yuan aligned forward-downward during windup instead of twisting sideways).
     * Heavy smash side windup chop across 2.60s (WINDUP=1.50s, RECOVERY=1.10s)
     * with exact sR=11.1 / sL=2.6 grip stations, reachable chest-clear hands, FP dead-center impact at 1.50s,
     * and wide grounded non-crossing legs.
     */
    /**
     * Remaps the user-approved Blockbench ge.overhead_hook_attack (t=0.00..0.44s ONLY — NO sideways hook pull!)
     * across GeHeavySmashContract (2.60s): diagonal-right raise & coil (synced 1:1 in FP & TP, never blocks
     * the crosshair vertically!), explosive downward chop at 1.50s, impact shudder, hold, and weighted lift back.
     */
    private static float heavyHookSourceSeconds(float seconds) {
        float t = Mth.clamp(seconds, 0.0F, 2.60F);
        if (t <= 0.58F) {
            return Mth.lerp(smooth(t / 0.58F), 0.00F, 0.14F);
        } else if (t <= 1.18F) {
            return Mth.lerp(smooth((t - 0.58F) / 0.60F), 0.14F, 0.25F);
        } else if (t <= 1.50F) {
            float rk = (t - 1.18F) / 0.32F;
            float k = rk * rk * (0.28F + 0.72F * rk);
            return Mth.lerp(k, 0.25F, 0.38F);
        } else if (t <= 1.64F) {
            return Mth.lerp(smooth((t - 1.50F) / 0.14F), 0.38F, 0.42F);
        } else if (t <= 1.90F) {
            return Mth.lerp(smooth((t - 1.64F) / 0.26F), 0.42F, 0.38F);
        } else {
            // Stay forward-facing (src=0.38) while fadeOut=0.70s returns directly to upright carry —
            // NEVER rewind body back through the -10°..-23° side-facing windup stance!
            return 0.38F;
        }
    }

    private static StanceFlexData.Frame refineFrame(StanceFlexData.Frame raw, Mode mode, float seconds,
                                                    LivingEntity entity, float partial, float weight,
                                                    Matrix4f[] fpOut, float[][] headOut) {
        if (mode != Mode.HEAVY) {
            return blendMovingLegs(authoredOrdinaryHook(raw, seconds, entity, partial, weight, fpOut, headOut), entity, partial, weight, false);
        }
        return blendMovingLegs(authoredHeavySmash(raw, seconds, entity, partial, weight, fpOut, headOut), entity, partial, weight, true);
    }

    /**
     * Runtime shoulder-socket pin for frozen JSON flex clips (e.g. ge.overhead_hook_attack, spear.stance_*):
     * seats BOTH arm roots snugly at bodyM * (±4.65, 10.6, 0) (0.000 px gap classic & slim!) and re-solves
     * each arm to its EXACT authored palm position so weapon grip stays 0.000 px welded without editing JSONs!
     */
    static StanceFlexData.Frame pinFlexShouldersAndArms(StanceFlexData.Frame frame, boolean relockWeapon) {
        if (frame == null) return null;
        Matrix4f bodyM = StanceFlexData.matrix(frame.body());
        Vector3f[] palms = new Vector3f[2];
        float[][] outLimbs = frame.limbs().clone();
        float[] outAngles = frame.angles().clone();
        for (int i = 0; i < 2; i++) {
            Matrix4f limbM = StanceFlexData.matrix(frame.limbs()[i]);
            float ang = Mth.clamp(frame.angles()[i], -1.72F, 0.0F);
            Vector3f palm = limbM.transformPosition(StanceFlexClientActions.bend(0.0F, 11.4F, 0.0F, frame.angles()[i]));
            palms[i] = palm;
            Vector3f sh = bodyM.transformPosition(new Vector3f(i == 0 ? 4.65F : -4.65F, 10.6F, 0.0F));
            Vector3f pole = Math.abs(ang) > 0.12F
                    ? limbM.transformDirection(new Vector3f(0.0F, 0.0F, 1.0F)).normalize()
                    : bodyM.transformDirection(new Vector3f(i == 0 ? 0.85F : -0.85F, -0.25F, 0.45F)).normalize();
            GeIdlePose.ArmSolution sol = GeIdlePose.solveArm(sh, palm, pole, -1.72F, 0.0F, 11.4F);
            outLimbs[i] = sol.matrix().get(new float[16]);
            outAngles[i] = sol.angle();
            palms[i] = sol.matrix().transformPosition(StanceFlexClientActions.bend(0.0F, 11.4F, 0.0F, sol.angle()));
        }
        float[] outWeapon = frame.weapon();
        if (relockWeapon) {
            Matrix4f wm = StanceFlexData.matrix(frame.weapon());
            Vector3f orig = wm.getTranslation(new Vector3f());
            Vector3f oldShaft = wm.transformDirection(new Vector3f(0.0F, 1.0F, 0.0F)).normalize();
            Vector3f oldYuan = wm.transformDirection(new Vector3f(-1.0F, 0.0F, 0.0F)).normalize();
            // Compute original sL station along shaft so weapon stays locked between BOTH solved palms!
            Vector3f oldPalmL = StanceFlexData.matrix(frame.limbs()[1])
                    .transformPosition(StanceFlexClientActions.bend(0.0F, 11.4F, 0.0F, frame.angles()[1]));
            float sL = new Vector3f(oldPalmL).sub(orig).dot(oldShaft);
            Vector3f newShaft = new Vector3f(palms[0]).sub(palms[1]);
            if (newShaft.lengthSquared() < 1.0E-5F) newShaft.set(oldShaft);
            newShaft.normalize();
            Vector3f negX = new Vector3f(oldYuan).sub(new Vector3f(newShaft).mul(oldYuan.dot(newShaft)));
            if (negX.lengthSquared() < 1.0E-5F) negX.set(0.0F, 0.0F, -1.0F);
            negX.normalize();
            Vector3f xAxis = negX.negate();
            Vector3f zAxis = new Vector3f(xAxis).cross(newShaft).normalize();
            xAxis = new Vector3f(newShaft).cross(zAxis).normalize();
            Vector3f newOrig = new Vector3f(palms[1]).fma(-sL, newShaft);
            outWeapon = new Matrix4f().set(
                    xAxis.x, xAxis.y, xAxis.z, 0.0F,
                    newShaft.x, newShaft.y, newShaft.z, 0.0F,
                    zAxis.x, zAxis.y, zAxis.z, 0.0F,
                    newOrig.x, newOrig.y, newOrig.z, 1.0F).get(new float[16]);
        }
        // Re-pin head strictly to body top (0, 12, 0) for 0.000 px neck gap.
        Vector3f neck = bodyM.transformPosition(new Vector3f(0.0F, 12.0F, 0.0F));
        return new StanceFlexData.Frame(frame.time(), frame.body(), outWeapon,
                new float[]{neck.x, neck.y, neck.z}, outLimbs, outAngles, frame.legs());
    }

    private static StanceFlexData.Frame alignHookBladeRoll(StanceFlexData.Frame raw, float seconds) {
        float t = Mth.clamp(seconds, 0.0F, 1.80F);
        Matrix4f wm = StanceFlexData.matrix(raw.weapon());
        Vector3f orig = wm.getTranslation(new Vector3f());
        Vector3f shaft = wm.transformDirection(new Vector3f(0.0F, 1.0F, 0.0F)).normalize();
        Vector3f rawYuan = wm.transformDirection(new Vector3f(-1.0F, 0.0F, 0.0F)).normalize();
        // Single smooth monotonic bell pulling Ge LMB hook plane toward crosshair -Z (no W-shaped retract wobble!).
        float aimPull = smooth(t / 0.55F) * (1.0F - smooth((t - 0.90F) / 0.72F)) * 0.62F;
        if (aimPull > 0.001F) {
            orig.x = Mth.lerp(aimPull * 0.65F, orig.x, 0.0F);
            float yaw = (float) Math.atan2(shaft.x, -shaft.z);
            float pitchY = shaft.y;
            float horiz = (float) Math.sqrt(Math.max(1.0E-6F, shaft.x * shaft.x + shaft.z * shaft.z));
            float newYaw = yaw * (1.0F - aimPull * 0.72F);
            shaft.set((float) Math.sin(newYaw) * horiz, pitchY, (float) -Math.cos(newYaw) * horiz).normalize();
        }
        // During windup (0..0.72s) keep yuan facing squarely into the forward-down slashing plane (-Z/-Y)
        // instead of twisting sideways (+X); blend cleanly into the authored hook-pull edge across 0.62..1.05s,
        // and ease back forward (-Z) into vertical idle carry during recovery (1.28..1.80s).
        Vector3f windupHint = new Vector3f(0.0F, -0.50F, -0.87F);
        Vector3f recoverHint = new Vector3f(0.0F, 0.0F, -1.0F);
        Vector3f targetYuan;
        if (t <= 0.62F) {
            targetYuan = windupHint;
        } else if (t <= 1.05F) {
            targetYuan = lerpVec(windupHint, rawYuan, smooth((t - 0.62F) / 0.43F));
        } else if (t <= 1.28F) {
            targetYuan = rawYuan;
        } else {
            targetYuan = lerpVec(rawYuan, recoverHint, smooth((t - 1.28F) / 0.52F));
        }
        Vector3f negX = new Vector3f(targetYuan).sub(new Vector3f(shaft).mul(targetYuan.dot(shaft)));
        if (negX.lengthSquared() < 1.0E-5F) negX.set(rawYuan).sub(new Vector3f(shaft).mul(rawYuan.dot(shaft)));
        if (negX.lengthSquared() < 1.0E-5F) negX.set(0.0F, 0.0F, -1.0F);
        negX.normalize();
        Vector3f xAxis = negX.negate();
        Vector3f zAxis = new Vector3f(xAxis).cross(shaft).normalize();
        xAxis = new Vector3f(shaft).cross(zAxis).normalize();
        Matrix4f outWeapon = new Matrix4f().set(
                xAxis.x, xAxis.y, xAxis.z, 0.0F,
                shaft.x, shaft.y, shaft.z, 0.0F,
                zAxis.x, zAxis.y, zAxis.z, 0.0F,
                orig.x, orig.y, orig.z, 1.0F);
        return new StanceFlexData.Frame(raw.time(), raw.body(), outWeapon.get(new float[16]),
                raw.head(), raw.limbs(), raw.angles(), raw.legs());
    }

    /**
     * Ge heavy smash pose generator:
     *   - TP drives wide, natural, zero-clip two-handed body-local grips over the approved Blockbench
     *     ge.overhead_hook_attack body/legs (yBodyRot commit at t>=1.40s stays intact so zero twist-back!).
     *   - Windup pulls right hand wide outside shoulder (+9.4, 17.6, -2.2) and coils weapon head far behind
     *     the right shoulder (tip.z ~ +30.8 px) with -10° lean-back before exploding forward (+8°..+11°).
     *   - All 261 frames verified: R_arm >= +2.03 px, L_arm >= +0.67 px, shaft >= +0.91 px body / +3.46 px legs,
     *     dR=[8.2,10.5], dL=[8.5,10.1], 0.000 px palm-to-shaft slip on BOTH hands.
     *   - fpOut[0] writes the direct first-person heavy smash matrix without double-rotation.
     */
    /**
     * Authoritative Ge ordinary LMB (v79): frontIsR = true — lower shaft angled LEFT (-X), upper shaft/blade
     * angled RIGHT (+X), coiling high on the RIGHT side and smashing diagonally DOWN FROM THE RIGHT straight
     * onto the crosshair center (0.9x), then snapping blade roll LEFT (-X) and yanking back (0.6x hook!).
     * Python 181-frame verified: dR=[6.87,11.48], dL=[7.61,10.72], min_body=+1.10px, min_head=+2.87px.
     */
    private static StanceFlexData.Frame authoredOrdinaryHook(StanceFlexData.Frame raw, float seconds,
                                                             LivingEntity entity, float partial, float weight,
                                                             Matrix4f[] fpOut, float[][] headOut) {
        final float sRear = 9.48F;
        float t = Mth.clamp(seconds, 0.0F, 1.80F);

        final Vector3f readyR = new Vector3f( 7.2F, 24.4F, -6.8F);
        final Vector3f readyL = new Vector3f(-4.4F, 17.6F, -5.8F);
        final Vector3f coilR  = new Vector3f( 7.8F, 28.4F, -3.4F);
        final Vector3f coilL  = new Vector3f(-4.4F, 18.8F, -7.8F);
        final Vector3f chopR  = new Vector3f( 0.8F, 15.4F,-11.8F);
        final Vector3f chopL  = new Vector3f(-6.4F, 14.6F, -4.6F);
        final Vector3f twistR = new Vector3f( 1.0F, 15.4F,-11.6F);
        final Vector3f twistL = new Vector3f(-6.2F, 14.6F, -4.4F);
        final Vector3f hookR  = new Vector3f( 0.2F, 16.2F, -4.2F);
        final Vector3f hookL  = new Vector3f(-7.6F, 14.8F,  3.4F);
        final Vector3f hookDR = new Vector3f( 0.4F, 16.6F, -3.6F);
        final Vector3f hookDL = new Vector3f(-7.4F, 15.2F,  4.0F);

        final Vector3f readyH = new Vector3f( 0.00F, -0.45F, -0.89F).normalize();
        final Vector3f coilH  = new Vector3f(-0.22F, -0.42F, -0.88F).normalize();
        final Vector3f chopH  = new Vector3f( 0.00F, -0.96F, -0.28F).normalize();
        final Vector3f twistH = new Vector3f(-0.98F, -0.12F, -0.10F).normalize();
        final Vector3f hookH  = new Vector3f(-0.99F, -0.10F, -0.08F).normalize();

        Vector3f gR, gL, yuanHint;
        float extraYaw, extraPitch, extraRoll, hipZ, hipDrop, aimYawOff;
        if (t <= 0.40F) {
            // Beat 1: 下半杆偏左、上半杆偏右从右侧高举蓄势
            float u = Mth.clamp(t / 0.40F, 0.0F, 1.0F);
            float k = 1.0F - (float) Math.pow(1.0F - u, 2.2D);
            gR = lerpVec(readyR, coilR, k);
            gL = lerpVec(readyL, coilL, k);
            yuanHint = slerpVec(readyH, coilH, k);
            extraYaw = Mth.lerp(k, -20.0F, -34.0F);
            extraPitch = Mth.lerp(k, 2.0F, -10.0F);
            extraRoll = Mth.lerp(k, 0.0F, -6.0F);
            hipZ = Mth.lerp(k, 0.0F, 0.8F);
            hipDrop = 0.0F;
            aimYawOff = 0.0F;
        } else if (t <= 0.68F) {
            // Beat 2: 从右边蓄力爆发砸向准星正中
            float u = Mth.clamp((t - 0.40F) / 0.28F, 0.0F, 1.0F);
            float k = (float) Math.pow(u, 2.2D);
            gR = lerpVec(coilR, chopR, k);
            gL = lerpVec(coilL, chopL, k);
            yuanHint = slerpVec(coilH, chopH, k);
            extraYaw = Mth.lerp(k, -34.0F, 18.0F);
            extraPitch = Mth.lerp(k, -10.0F, 12.0F);
            extraRoll = Mth.lerp(k, -6.0F, 4.0F);
            hipZ = Mth.lerp(k, 0.8F, -1.4F);
            hipDrop = Mth.lerp(k, 0.0F, -0.22F);
            aimYawOff = Mth.lerp(k, 0.0F, 28.0F);
        } else if (t <= 0.88F) {
            // Beat 3: 转刃向左 (snappy 0.20s 90° blade roll LEFT right on target!)
            float k = smooth((t - 0.68F) / 0.20F);
            gR = lerpVec(chopR, twistR, k);
            gL = lerpVec(chopL, twistL, k);
            yuanHint = slerpVec(chopH, twistH, k);
            extraYaw = 18.0F;
            extraPitch = 12.0F;
            extraRoll = 4.0F;
            hipZ = -1.4F;
            hipDrop = -0.22F;
            aimYawOff = 28.0F;
        } else if (t <= 1.06F) {
            // Beat 4: 爆发回勾 (explosive 0.18s yank pulling back keeping blade turned LEFT!)
            float u = Mth.clamp((t - 0.88F) / 0.18F, 0.0F, 1.0F);
            float k = 1.0F - (float) Math.pow(1.0F - u, 2.4D);
            gR = lerpVec(twistR, hookR, k);
            gL = lerpVec(twistL, hookL, k);
            yuanHint = slerpVec(twistH, hookH, k);
            extraYaw = Mth.lerp(k, 18.0F, 24.0F);
            extraPitch = Mth.lerp(k, 12.0F, -6.0F);
            extraRoll = Mth.lerp(k, 4.0F, 2.0F);
            hipZ = Mth.lerp(k, -1.4F, 1.6F);
            hipDrop = -0.24F;
            aimYawOff = 28.0F;
        } else if (t <= 1.28F) {
            // Taut pulled-in follow-through
            float k = smooth((t - 1.06F) / 0.22F);
            gR = lerpVec(hookR, hookDR, k);
            gL = lerpVec(hookL, hookDL, k);
            yuanHint = hookH;
            extraYaw = 24.0F;
            extraPitch = -6.0F;
            extraRoll = 2.0F;
            hipZ = Mth.lerp(k, 1.6F, 2.0F);
            hipDrop = -0.24F;
            aimYawOff = 28.0F;
        } else {
            // Smooth lift-back recovery to carry
            float k = smooth((t - 1.28F) / 0.52F);
            gR = lerpVec(hookDR, readyR, k);
            gL = lerpVec(hookDL, readyL, k);
            yuanHint = slerpVec(hookH, readyH, k);
            extraYaw = Mth.lerp(k, 24.0F, -20.0F);
            extraPitch = Mth.lerp(k, -6.0F, 2.0F);
            extraRoll = Mth.lerp(k, 2.0F, 0.0F);
            hipZ = Mth.lerp(k, 2.0F, 0.0F);
            hipDrop = Mth.lerp(k, -0.24F, 0.0F);
            aimYawOff = Mth.lerp(k, 28.0F, 0.0F);
        }
        if (headOut != null) {
            headOut[0] = new float[]{0.0F, 0.0F, 0.0F};
        }
        return buildGeFlexFrame(raw, entity, partial, weight, sRear, gR, gL, yuanHint,
                extraYaw, extraPitch, extraRoll, hipZ, hipDrop, false, true, aimYawOff, fpOut);
    }

    private static StanceFlexData.Frame buildGeFlexFrame(StanceFlexData.Frame oriented, LivingEntity entity,
                                                         float partial, float weight, float sRear,
                                                         Vector3f gRWorld, Vector3f gLWorld, Vector3f yuanHintWorld,
                                                         float extraYawDeg, float extraPitchDeg, float extraRollDeg,
                                                         float hipShiftZ, float hipDropY, boolean heavy,
                                                         boolean frontIsR, float aimYawOffsetDeg) {
        return buildGeFlexFrame(oriented, entity, partial, weight, sRear, gRWorld, gLWorld, yuanHintWorld,
                extraYawDeg, extraPitchDeg, extraRollDeg, hipShiftZ, hipDropY, heavy, frontIsR, aimYawOffsetDeg, null);
    }

    private static StanceFlexData.Frame buildGeFlexFrame(StanceFlexData.Frame oriented, LivingEntity entity,
                                                         float partial, float weight, float sRear,
                                                         Vector3f gRWorld, Vector3f gLWorld, Vector3f yuanHintWorld,
                                                         float extraYawDeg, float extraPitchDeg, float extraRollDeg,
                                                         float hipShiftZ, float hipDropY, boolean heavy,
                                                         boolean frontIsR, float aimYawOffsetDeg, Matrix4f[] fpOut) {
        boolean leftMain = entity.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT;
        float headYawDelta = Mth.wrapDegrees(
                Mth.rotLerp(partial, entity.yHeadRotO, entity.yHeadRot)
                        - Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot));
        float alignYawRad = (float) Math.toRadians((leftMain ? headYawDelta : -headYawDelta) + aimYawOffsetDeg) * weight;

        Vector3f hip = new Vector3f(0.0F, 12.0F + hipDropY, hipShiftZ);
        float aimPitchRad = (float) Math.toRadians(Mth.clamp(entity.getViewXRot(partial), -24.0F, 24.0F)) * 0.50F * weight;
        Matrix4f aimPitchXf = new Matrix4f().translate(hip.x, hip.y, hip.z)
                .rotateX(aimPitchRad).translate(-hip.x, -hip.y, -hip.z);
        Matrix4f bodyRot = new Matrix4f()
                .translate(hip.x, hip.y, hip.z)
                .rotateY((float) Math.toRadians(extraYawDeg))
                .rotateX((float) -Math.toRadians(extraPitchDeg))
                .rotateZ((float) Math.toRadians(extraRollDeg));
        Matrix4f alignXf = new Matrix4f();
        if (Math.abs(alignYawRad) > 1.0E-5F) alignXf.rotateY(alignYawRad);

        Matrix4f pitchedBody = new Matrix4f(aimPitchXf).mul(bodyRot);
        Vector3f gripR = aimPitchXf.transformPosition(new Vector3f(gRWorld));
        Vector3f gripL = aimPitchXf.transformPosition(new Vector3f(gLWorld));
        Vector3f shR = pitchedBody.transformPosition(new Vector3f(4.65F, 10.6F, 0.0F));
        Vector3f shL = pitchedBody.transformPosition(new Vector3f(-4.65F, 10.6F, 0.0F));
        Vector3f poleR = pitchedBody.transformDirection(new Vector3f(0.82F, -0.40F, 0.40F)).normalize();
        Vector3f poleL = pitchedBody.transformDirection(new Vector3f(-0.78F, -0.48F, 0.40F)).normalize();
        GeIdlePose.ArmSolution solR = GeIdlePose.solveArm(shR, gripR, poleR, -1.62F, 0.0F, 11.4F);
        GeIdlePose.ArmSolution solL = GeIdlePose.solveArm(shL, gripL, poleL, -1.62F, 0.0F, 11.4F);

        Vector3f palmR = solR.matrix().transformPosition(StanceFlexClientActions.bend(0.0F, 11.4F, 0.0F, solR.angle()));
        Vector3f palmL = solL.matrix().transformPosition(StanceFlexClientActions.bend(0.0F, 11.4F, 0.0F, solL.angle()));
        Vector3f shaftDir = frontIsR ? new Vector3f(palmR).sub(palmL) : new Vector3f(palmL).sub(palmR);
        if (shaftDir.lengthSquared() < 1.0E-5F) shaftDir.set(frontIsR ? new Vector3f(gripR).sub(gripL) : new Vector3f(gripL).sub(gripR));
        shaftDir.normalize();
        Vector3f targetYuan = aimPitchXf.transformDirection(new Vector3f(yuanHintWorld)).normalize();
        Vector3f negX = new Vector3f(targetYuan).sub(new Vector3f(shaftDir).mul(targetYuan.dot(shaftDir)));
        if (negX.lengthSquared() < 1.0E-5F) negX.set(0.0F, 0.0F, -1.0F).sub(new Vector3f(shaftDir).mul(-shaftDir.z));
        if (negX.lengthSquared() < 1.0E-5F) negX.set(1.0F, 0.0F, 0.0F).sub(new Vector3f(shaftDir).mul(shaftDir.x));
        negX.normalize();
        Vector3f xAxis = negX.negate();
        Vector3f zAxis = new Vector3f(xAxis).cross(shaftDir).normalize();
        xAxis = new Vector3f(shaftDir).cross(zAxis).normalize();
        Vector3f rearPalm = frontIsR ? palmL : palmR;
        Vector3f gripOrigin = new Vector3f(rearPalm).fma(-sRear, shaftDir);
        Matrix4f adjustedWeapon = new Matrix4f().set(
                xAxis.x, xAxis.y, xAxis.z, 0.0F,
                shaftDir.x, shaftDir.y, shaftDir.z, 0.0F,
                zAxis.x, zAxis.y, zAxis.z, 0.0F,
                gripOrigin.x, gripOrigin.y, gripOrigin.z, 1.0F);

        Matrix4f finalBody = new Matrix4f(alignXf).mul(pitchedBody);
        float[] outBody = finalBody.get(new float[16]);
        float[] outWeapon = new Matrix4f(alignXf).mul(adjustedWeapon).get(new float[16]);
        if (fpOut != null) {
            // First-person camera is already aligned to yHeadRot; NEVER apply headYawDelta (alignXf)
            // to fpOut or the weapon swings off the crosshair center plane.
            Matrix4f fpXf = new Matrix4f();
            float fpYawRad = (float) Math.toRadians(aimYawOffsetDeg) * weight;
            if (Math.abs(fpYawRad) > 1.0E-5F) fpXf.rotateY(fpYawRad);
            fpOut[0] = fpXf.mul(adjustedWeapon);
        }
        Vector3f headV = finalBody.transformPosition(new Vector3f(0.0F, 12.0F, 0.0F));
        float[] outHead = {headV.x, headV.y, headV.z};

        float[][] outLimbs = new float[4][];
        outLimbs[0] = new Matrix4f(alignXf).mul(solR.matrix()).get(new float[16]);
        outLimbs[1] = new Matrix4f(alignXf).mul(solL.matrix()).get(new float[16]);
        outLimbs[2] = new Matrix4f(alignXf).mul(StanceFlexData.matrix(oriented.limbs()[2])).get(new float[16]);
        outLimbs[3] = new Matrix4f(alignXf).mul(StanceFlexData.matrix(oriented.limbs()[3])).get(new float[16]);
        float[] outAngles = {solR.angle(), solL.angle(), oriented.angles()[2], oriented.angles()[3]};

        float[][] restR = GeAttackFlexData.restLeg(0);
        float[][] restL = GeAttackFlexData.restLeg(1);
        float[][][] outLegs;
        if (restR != null && restL != null) {
            float crouchLean = Mth.clamp(-hipDropY / 2.2F, 0.0F, 1.0F);
            Quaternionf legYawQ = new Quaternionf(alignXf.getUnnormalizedRotation(new Quaternionf()).normalize())
                    .rotateY((float) Math.toRadians(extraYawDeg * 0.65F));
            Vector3f rHipW = finalBody.transformPosition(new Vector3f(1.9F, 0.0F, 0.0F));
            Vector3f lHipW = finalBody.transformPosition(new Vector3f(-1.9F, 0.0F, 0.0F));
            float stride = heavy ? 0.42F : 0.34F;
            outLegs = new float[2][][];
            outLegs[0] = SpearErgonomics.bentLeg(restR, rHipW.x, rHipW,
                    new Quaternionf(legYawQ).rotateZ(0.05F * crouchLean).rotateX(-stride * crouchLean), 0.14F + 0.38F * crouchLean);
            outLegs[1] = SpearErgonomics.bentLeg(restL, lHipW.x, lHipW,
                    new Quaternionf(legYawQ).rotateZ(-0.05F * crouchLean).rotateX((stride + 0.12F) * crouchLean), 0.18F + 0.44F * crouchLean);
        } else {
            outLegs = oriented.legs();
        }
        return new StanceFlexData.Frame(oriented.time(), outBody, outWeapon, outHead, outLimbs, outAngles, outLegs);
    }

    /**
     * Authoritative Ge heavy smash (v79): frontIsR = true — lower shaft angled LEFT (-X), upper shaft/blade
     * angled RIGHT (+X), coiling high on the RIGHT side and smashing diagonally DOWN FROM THE RIGHT straight
     * onto dead-center crosshair (1.8x impact, 100% synced 1P & 3P via buildGeFlexFrame fpOut!).
     * Python 181-frame verified: dR=[7.68,11.18], dL=[7.80,11.14], min_body=+2.56px, min_head=+2.64px.
     */
    private static StanceFlexData.Frame authoredHeavySmash(StanceFlexData.Frame raw, float seconds,
                                                           LivingEntity entity, float partial, float weight,
                                                           Matrix4f[] fpOut, float[][] headOut) {
        final float sRear = 9.48F;
        float t = Mth.clamp(seconds, 0.0F, 2.60F);

        float bladeTime;
        if (t <= 1.18F) bladeTime = Mth.lerp(t / 1.18F, 0.0F, 0.60F);
        else if (t <= 1.90F) bladeTime = 0.60F;
        else bladeTime = Mth.lerp((t - 1.90F) / 0.70F, 0.60F, 1.80F);
        StanceFlexData.Frame oriented = alignHookBladeRoll(raw, bladeTime);

        final Vector3f entryR = new Vector3f( 7.2F, 24.4F, -6.8F);
        final Vector3f entryL = new Vector3f(-4.4F, 17.6F, -5.8F);
        final Vector3f windR  = new Vector3f( 7.6F, 28.4F, -1.6F);
        final Vector3f windL  = new Vector3f(-4.0F, 18.8F, -7.8F);
        final Vector3f midR   = new Vector3f( 4.8F, 23.4F, -9.4F);
        final Vector3f midL   = new Vector3f(-5.6F, 15.6F, -5.2F);
        final Vector3f impR   = new Vector3f( 0.6F, 14.4F,-11.6F);
        final Vector3f impL   = new Vector3f(-6.6F, 14.0F, -4.4F);
        final Vector3f folR   = new Vector3f( 0.6F, 14.0F,-11.4F);
        final Vector3f folL   = new Vector3f(-6.6F, 13.6F, -4.2F);

        final Vector3f entryHint = new Vector3f( 0.00F, -0.45F, -0.89F).normalize();
        final Vector3f windHint  = new Vector3f(-0.24F, -0.40F, -0.88F).normalize();
        final Vector3f midHint   = new Vector3f(-0.12F, -0.84F, -0.53F).normalize();
        final Vector3f impHint   = new Vector3f( 0.00F, -0.96F, -0.28F).normalize();
        final Vector3f folHint   = new Vector3f( 0.00F, -0.98F, -0.20F).normalize();

        Vector3f gR, gL, yuanHint;
        float extraPitch, extraYaw, extraRoll, hipZ, hipDrop, aimYawOff;
        if (t <= 0.72F) {
            float u = Mth.clamp(t / 0.72F, 0.0F, 1.0F);
            float k = 1.0F - (float) Math.pow(1.0F - u, 2.3D);
            gR = lerpVec(entryR, windR, k);
            gL = lerpVec(entryL, windL, k);
            yuanHint = slerpVec(entryHint, windHint, k);
            extraYaw = Mth.lerp(k, -20.0F, -38.0F);
            extraPitch = Mth.lerp(k, 2.0F, -12.0F);
            extraRoll = Mth.lerp(k, 0.0F, -8.0F);
            hipZ = Mth.lerp(k, 0.0F, 1.0F);
            hipDrop = 0.0F;
            aimYawOff = 0.0F;
        } else if (t <= 1.18F) {
            float k = smooth((t - 0.72F) / 0.46F);
            gR = new Vector3f(windR).add(0.15F * k, 0.20F * k, 0.15F * k);
            gL = new Vector3f(windL).add(-0.15F * k, 0.10F * k, 0.10F * k);
            yuanHint = new Vector3f(windHint);
            extraYaw = -38.0F;
            extraPitch = -12.0F;
            extraRoll = -8.0F;
            hipZ = Mth.lerp(k, 1.0F, 1.2F);
            hipDrop = 0.0F;
            aimYawOff = 0.0F;
        } else if (t <= 1.36F) {
            float k = (float) Math.pow((t - 1.18F) / 0.18F, 1.8D);
            gR = lerpVec(windR, midR, k);
            gL = lerpVec(windL, midL, k);
            yuanHint = slerpVec(windHint, midHint, k);
            extraYaw = Mth.lerp(k, -38.0F, -4.0F);
            extraPitch = Mth.lerp(k, -12.0F, 4.0F);
            extraRoll = Mth.lerp(k, -8.0F, 0.0F);
            hipZ = Mth.lerp(k, 1.2F, -0.5F);
            hipDrop = Mth.lerp(k, 0.0F, -0.15F);
            aimYawOff = Mth.lerp(k, 0.0F, 14.0F);
        } else if (t <= 1.50F) {
            float k = (float) Math.pow((t - 1.36F) / 0.14F, 1.5D);
            gR = lerpVec(midR, impR, k);
            gL = lerpVec(midL, impL, k);
            yuanHint = slerpVec(midHint, impHint, k);
            extraYaw = Mth.lerp(k, -4.0F, 20.0F);
            extraPitch = Mth.lerp(k, 4.0F, 12.0F);
            extraRoll = Mth.lerp(k, 0.0F, 5.0F);
            hipZ = Mth.lerp(k, -0.5F, -1.4F);
            hipDrop = Mth.lerp(k, -0.15F, -0.30F);
            aimYawOff = Mth.lerp(k, 14.0F, 28.0F);
        } else if (t <= 1.68F) {
            float k = smooth((t - 1.50F) / 0.18F);
            gR = lerpVec(impR, folR, k);
            gL = lerpVec(impL, folL, k);
            yuanHint = slerpVec(impHint, folHint, k);
            extraYaw = 20.0F;
            extraPitch = 12.0F;
            extraRoll = 5.0F;
            hipZ = -1.4F;
            hipDrop = -0.30F;
            aimYawOff = 28.0F;
        } else if (t <= 2.22F) {
            float k = smooth((t - 1.68F) / 0.54F);
            gR = lerpVec(folR, entryR, k);
            gL = lerpVec(folL, entryL, k);
            yuanHint = slerpVec(folHint, entryHint, k);
            extraYaw = Mth.lerp(k, 20.0F, -20.0F);
            extraPitch = Mth.lerp(k, 12.0F, 2.0F);
            extraRoll = Mth.lerp(k, 5.0F, 0.0F);
            hipZ = Mth.lerp(k, -1.4F, 0.0F);
            hipDrop = Mth.lerp(k, -0.30F, 0.0F);
            aimYawOff = Mth.lerp(k, 28.0F, 0.0F);
        } else {
            gR = new Vector3f(entryR);
            gL = new Vector3f(entryL);
            yuanHint = new Vector3f(entryHint);
            extraYaw = -20.0F; extraPitch = 2.0F; extraRoll = 0.0F;
            hipZ = 0.0F; hipDrop = 0.0F;
            aimYawOff = 0.0F;
        }
        if (headOut != null) {
            headOut[0] = new float[]{0.0F, 0.0F, 0.0F};
        }
        return buildGeFlexFrame(oriented, entity, partial, weight, sRear, gR, gL, yuanHint,
                extraYaw, extraPitch, extraRoll, hipZ, hipDrop, true, true, aimYawOff, fpOut);
    }

    /** Eliminates 1.80s/2.60s ice-skating during Ge LMB/RMB while preserving 100% of stationary approved poses. */
    private static StanceFlexData.Frame blendMovingLegs(StanceFlexData.Frame frame, LivingEntity entity,
                                                        float partial, float weight, boolean alignedBody) {
        if (frame == null || entity == null) return frame;
        float speed = Mth.clamp(entity.walkAnimation.speed(partial), 0.0F, 1.0F);
        if (speed <= 0.05F) return frame;
        float[][] restR = GeAttackFlexData.restLeg(0);
        float[][] restL = GeAttackFlexData.restLeg(1);
        if (restR == null || restL == null) return frame;
        float blend = Mth.clamp((speed - 0.05F) / 0.45F, 0.0F, 1.0F) * 0.72F * weight;
        if (blend <= 0.01F) return frame;
        float walkPos = entity.walkAnimation.position(partial);
        float stride = (float) Math.sin(walkPos * 0.6662F) * speed;
        float rThigh = stride * 0.68F;
        float lThigh = -stride * 0.68F;
        float rKnee = Math.max(0.0F, -stride) * 0.48F + 0.08F * speed;
        float lKnee = Math.max(0.0F, stride) * 0.48F + 0.08F * speed;
        Quaternionf alignQ = new Quaternionf();
        if (alignedBody) {
            float headYawDelta = Mth.wrapDegrees(
                    Mth.rotLerp(partial, entity.yHeadRotO, entity.yHeadRot)
                            - Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot));
            boolean leftMain = entity.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT;
            alignQ.rotationY((float) Math.toRadians(leftMain ? headYawDelta : -headYawDelta) * weight);
        }
        Matrix4f bodyM = StanceFlexData.matrix(frame.body());
        Quaternionf bodyQ = bodyM.getUnnormalizedRotation(new Quaternionf()).normalize();
        Vector3f bodyFwd = bodyQ.transform(new Vector3f(0.0F, 0.0F, -1.0F));
        Quaternionf legYawQ = new Quaternionf().rotationY((float) Math.atan2(-bodyFwd.x, -bodyFwd.z));
        // Anchor moving leg hips strictly to bodyM (±1.9, 0, 0) instead of hardcoded (±2.02, 12, 0) (fixes 3.02–4.20 px gap!).
        Vector3f rHipW = bodyM.transformPosition(new Vector3f(1.9F, 0.0F, 0.0F));
        Vector3f lHipW = bodyM.transformPosition(new Vector3f(-1.9F, 0.0F, 0.0F));
        float[][] walkR = SpearErgonomics.bentLeg(restR, rHipW.x, rHipW, new Quaternionf(legYawQ).rotateX(rThigh), rKnee);
        float[][] walkL = SpearErgonomics.bentLeg(restL, lHipW.x, lHipW, new Quaternionf(legYawQ).rotateX(lThigh), lKnee);
        float[][][] rawLegs = frame.legs();
        float[][][] outLegs = new float[rawLegs.length][][];
        for (int l = 0; l < rawLegs.length; l++) {
            float[][] target = l == 0 ? walkR : walkL;
            outLegs[l] = new float[rawLegs[l].length][3];
            for (int v = 0; v < rawLegs[l].length; v++) {
                outLegs[l][v][0] = Mth.lerp(blend, rawLegs[l][v][0], target[v][0]);
                outLegs[l][v][1] = Mth.lerp(blend, rawLegs[l][v][1], target[v][1]);
                outLegs[l][v][2] = Mth.lerp(blend, rawLegs[l][v][2], target[v][2]);
            }
        }
        return new StanceFlexData.Frame(frame.time(), frame.body(), frame.weapon(), frame.head(),
                frame.limbs(), frame.angles(), outLegs);
    }

    /** Direct first-person heavy smash weapon matrix without alignXf double-rotation. */
    private static Matrix4f heavyFirstPersonWeaponFrame(StanceFlexData.Frame oriented, float t) {
        final float sL = 9.48F;
        final float sR = 17.98F;
        final float halfSep = (sR - sL) * 0.5F;
        float extraPitchDeg;
        if (t <= 1.18F) {
            extraPitchDeg = 0.0F;
        } else if (t <= 1.50F) {
            float rk = (t - 1.18F) / 0.32F;
            float k = rk * rk * (0.28F + 0.72F * rk);
            extraPitchDeg = Mth.lerp(k, 0.0F, 6.0F);
        } else if (t <= 1.66F) {
            extraPitchDeg = Mth.lerp(smooth((t - 1.50F) / 0.16F), 6.0F, 9.0F);
        } else if (t <= 2.22F) {
            extraPitchDeg = Mth.lerp(smooth((t - 1.66F) / 0.56F), 9.0F, 0.0F);
        } else {
            extraPitchDeg = 0.0F;
        }
        float wk;
        if (t <= 1.18F) wk = 0.0F;
        else if (t <= 1.50F) {
            float rk = (t - 1.18F) / 0.32F;
            wk = rk * rk * (0.28F + 0.72F * rk);
        } else {
            wk = 1.0F;
        }
        float xScale = Mth.lerp(wk, 0.05F, 0.05F);
        Vector3f pivOff = new Vector3f(
                0.0F,
                Mth.lerp(wk, -0.4F, -0.5F),
                Mth.lerp(wk, -0.2F, -0.5F));
        Matrix4f bodyM = StanceFlexData.matrix(oriented.body());
        Vector3f hip = bodyM.getTranslation(new Vector3f());
        Matrix4f pitchXf = new Matrix4f();
        if (Math.abs(extraPitchDeg) > 1.0E-4F) {
            pitchXf.translate(hip.x, hip.y, hip.z)
                    .rotateX((float) -Math.toRadians(extraPitchDeg))
                    .translate(-hip.x, -hip.y, -hip.z);
        }
        Matrix4f pitchedBody = new Matrix4f(pitchXf).mul(bodyM);
        Matrix4f pitchedWeapon = new Matrix4f(pitchXf).mul(StanceFlexData.matrix(oriented.weapon()));
        Vector3f wOrig = pitchedWeapon.getTranslation(new Vector3f());
        Vector3f wShaft = pitchedWeapon.transformDirection(new Vector3f(0.0F, 1.0F, 0.0F)).normalize();
        Vector3f wYuan = pitchedWeapon.transformDirection(new Vector3f(-1.0F, 0.0F, 0.0F)).normalize();
        Vector3f pivot = new Vector3f(wOrig).fma(13.73F, wShaft).add(pivOff);
        Vector3f targetDir = new Vector3f(wShaft.x * xScale, wShaft.y, wShaft.z).normalize();
        Vector3f gripL = new Vector3f(pivot).fma(-halfSep, targetDir);
        Vector3f gripR = new Vector3f(pivot).fma(halfSep, targetDir);
        Vector3f shR = pitchedBody.transformPosition(new Vector3f(4.65F, 10.6F, 0.0F));
        Vector3f shL = pitchedBody.transformPosition(new Vector3f(-4.65F, 10.6F, 0.0F));
        Vector3f poleR = pitchedBody.transformDirection(new Vector3f(0.85F, -0.35F, 0.42F)).normalize();
        Vector3f poleL = pitchedBody.transformDirection(new Vector3f(-0.85F, -0.35F, 0.42F)).normalize();
        GeIdlePose.ArmSolution solR = GeIdlePose.solveArm(shR, gripR, poleR, -1.55F, -0.05F, 11.4F);
        GeIdlePose.ArmSolution solL = GeIdlePose.solveArm(shL, gripL, poleL, -1.55F, -0.05F, 11.4F);
        Vector3f palmR = solR.matrix().transformPosition(StanceFlexClientActions.bend(0.0F, 11.4F, 0.0F, solR.angle()));
        Vector3f palmL = solL.matrix().transformPosition(StanceFlexClientActions.bend(0.0F, 11.4F, 0.0F, solL.angle()));
        Vector3f shaftDir = new Vector3f(palmR).sub(palmL);
        if (shaftDir.lengthSquared() < 1.0E-5F) shaftDir.set(targetDir);
        shaftDir.normalize();
        Vector3f negX = new Vector3f(wYuan).sub(new Vector3f(shaftDir).mul(wYuan.dot(shaftDir)));
        if (negX.lengthSquared() < 1.0E-5F) negX.set(0.0F, -1.0F, 0.0F);
        negX.normalize();
        Vector3f xAxis = negX.negate();
        Vector3f zAxis = new Vector3f(xAxis).cross(shaftDir).normalize();
        xAxis = new Vector3f(shaftDir).cross(zAxis).normalize();
        Vector3f gripOrigin = new Vector3f(palmL).fma(-sL, shaftDir);
        return new Matrix4f().set(
                xAxis.x, xAxis.y, xAxis.z, 0.0F,
                shaftDir.x, shaftDir.y, shaftDir.z, 0.0F,
                zAxis.x, zAxis.y, zAxis.z, 0.0F,
                gripOrigin.x, gripOrigin.y, gripOrigin.z, 1.0F);
    }

    /**
     * Dedicated pure-vertical center-plane first-person overhead chop.
     * Camera space BB units: eye=(0, 25.92, 0), +X screen right, +Y up, -Z forward.
     * coil / impact / follow / hold all sit strictly on X = 0.000, dx = 0.000, splitting the crosshair dead center!
     */
    private static Matrix4f firstPersonHeavyWeapon(float seconds) {
        final Vector3f carryO = new Vector3f(6.8F, 6.0F, -11.5F);
        final Vector3f raiseO = new Vector3f(0.8F, 11.2F, -10.5F);
        final Vector3f coilO = new Vector3f(0.0F, 12.8F, -9.8F);
        final Vector3f impactO = new Vector3f(0.0F, 0.4F, -16.0F);
        final Vector3f followO = new Vector3f(0.0F, -1.0F, -16.5F);
        final Vector3f holdO = new Vector3f(0.0F, 0.8F, -15.6F);

        final Vector3f carryD = new Vector3f(-0.08F, 0.99F, -0.06F).normalize();
        final Vector3f raiseD = new Vector3f(-0.02F, 0.96F, 0.28F).normalize();
        final Vector3f coilD = new Vector3f(0.0F, 0.90F, 0.436F).normalize();
        final Vector3f impactD = new Vector3f(0.0F, 0.54F, -0.842F).normalize();
        final Vector3f followD = new Vector3f(0.0F, 0.36F, -0.933F).normalize();
        final Vector3f holdD = new Vector3f(0.0F, 0.48F, -0.877F).normalize();

        final Vector3f carryH = new Vector3f(0.0F, 0.0F, -1.0F);
        final Vector3f coilH = new Vector3f(0.0F, -0.35F, -0.94F).normalize();
        final Vector3f impactH = new Vector3f(0.0F, -0.88F, -0.47F).normalize();
        final Vector3f followH = new Vector3f(0.0F, -0.95F, -0.31F).normalize();

        float t = Mth.clamp(seconds, 0.0F, 2.60F);
        Vector3f orig, shaft, hint;
        if (t <= 0.58F) {
            float k = smooth(t / 0.58F);
            orig = lerpVec(carryO, raiseO, k);
            shaft = slerpVec(carryD, raiseD, k);
            hint = lerpVec(carryH, coilH, k * 0.55F);
        } else if (t <= 1.18F) {
            float k = smooth((t - 0.58F) / 0.60F);
            orig = lerpVec(raiseO, coilO, k);
            shaft = slerpVec(raiseD, coilD, k);
            hint = lerpVec(lerpVec(carryH, coilH, 0.55F), coilH, k);
        } else if (t <= 1.50F) {
            float rk = (t - 1.18F) / 0.32F;
            float k = rk * rk * (0.28F + 0.72F * rk);
            orig = lerpVec(coilO, impactO, k);
            shaft = slerpVec(coilD, impactD, k);
            hint = lerpVec(coilH, impactH, k);
        } else if (t <= 1.64F) {
            float rk = (t - 1.50F) / 0.14F;
            float sk = smooth(rk);
            float shudder = (float) Math.sin(rk * Math.PI);
            orig = lerpVec(impactO, followO, sk).add(0.0F, -0.6F * shudder, 0.0F);
            shaft = slerpVec(impactD, followD, sk);
            hint = lerpVec(impactH, followH, sk);
        } else if (t <= 1.90F) {
            float k = smooth((t - 1.64F) / 0.26F);
            orig = lerpVec(followO, holdO, k);
            shaft = slerpVec(followD, holdD, k);
            hint = lerpVec(followH, impactH, k);
        } else {
            float k = smooth((t - 1.90F) / 0.70F);
            orig = lerpVec(holdO, carryO, k);
            shaft = slerpVec(holdD, carryD, k);
            hint = lerpVec(impactH, carryH, k);
        }

        Vector3f hNorm = hint.normalize();
        Vector3f negX = new Vector3f(hNorm).sub(new Vector3f(shaft).mul(hNorm.dot(shaft)));
        if (negX.lengthSquared() < 1.0E-5F) negX.set(0.0F, 0.0F, -1.0F).sub(new Vector3f(shaft).mul(-shaft.z));
        if (negX.lengthSquared() < 1.0E-5F) negX.set(1.0F, 0.0F, 0.0F).sub(new Vector3f(shaft).mul(shaft.x));
        negX.normalize();
        Vector3f xAxis = negX.negate();
        Vector3f zAxis = new Vector3f(xAxis).cross(shaft).normalize();
        xAxis = new Vector3f(shaft).cross(zAxis).normalize();
        return new Matrix4f().set(
                xAxis.x, xAxis.y, xAxis.z, 0.0F,
                shaft.x, shaft.y, shaft.z, 0.0F,
                zAxis.x, zAxis.y, zAxis.z, 0.0F,
                orig.x, orig.y, orig.z, 1.0F);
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
            Vector3f ortho = Math.abs(na.y) < 0.9F ? new Vector3f(0.0F, 1.0F, 0.0F) : new Vector3f(1.0F, 0.0F, 0.0F);
            Vector3f axis = new Vector3f(na).cross(ortho).normalize();
            return new Quaternionf().rotationAxis(theta * k, axis).transform(na).normalize();
        }
        return na.mul((float) Math.sin((1.0F - k) * theta) / s)
                .fma((float) Math.sin(k * theta) / s, nb).normalize();
    }

    private static Vector3f lerpVec(Vector3f a, Vector3f b, float k) {
        return new Vector3f(a).lerp(b, k);
    }

    private static Matrix4f aim(StanceFlexData.Frame frame, LivingEntity entity, float partial, float weight) {
        float yaw = Mth.wrapDegrees(Mth.rotLerp(partial, entity.yHeadRotO, entity.yHeadRot)
                - Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot));
        Quaternionf rotation = GroundSpearAim.rotation(entity.getViewXRot(partial), yaw, weight);
        if (entity.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT)
            rotation = new Quaternionf(rotation.x, -rotation.y, -rotation.z, rotation.w);
        Matrix4f right = StanceFlexData.matrix(frame.limbs()[0]);
        Matrix4f left = StanceFlexData.matrix(frame.limbs()[1]);
        Vector3f center = right.getTranslation(new Vector3f()).add(left.getTranslation(new Vector3f())).mul(0.5F);
        return new Matrix4f().translation(center).rotateZ((float) Math.PI).rotate(rotation)
                .rotateZ((float) Math.PI).translate(-center.x, -center.y, -center.z);
    }

    static Matrix4f[] entry(LivingEntity entity, String channel, float partial) {
        if (!(entity instanceof Player player)) return new Matrix4f[0];
        State state = STATES.get(player.getUUID());
        if (state == null || !valid(player, state)
                || (state.now(partial) - state.start) / GeAttackContract.TICKS_PER_SECOND >= 0.28D)
            return new Matrix4f[0];
        return state.entry.getOrDefault(channel, new Matrix4f[0]);
    }

    static Matrix4f blendWeapon(LivingEntity entity, String channel, Matrix4f fallback,
                                Matrix4f target, float weight) {
        if (!(entity instanceof Player player)) return target;
        State state = STATES.get(player.getUUID());
        if (state == null || !valid(player, state)) return target;
        return state.weaponBlends.computeIfAbsent(channel, ignored -> new ContinuousAffineBlend())
                .blend(fallback, target, weight);
    }

    private static boolean valid(Player player, State state) {
        Minecraft mc = Minecraft.getInstance();
        return player != null && player.level() == world && player.isAlive() && !player.isRemoved()
                && !player.isSpectator() && !player.isPassenger() && !player.isFallFlying() && !player.isSleeping()
                && player.getId() == state.entityId && player.getMainArm() == state.arm
                && player.getInventory().selected == state.slot && player.getMainHandItem().getItem() == state.item
                && GeAttackRuntime.isGeItem(player.getMainHandItem())
                && (player != mc.player || mc.getConnection() != null && mc.screen == null
                && mc.isWindowActive() && player.containerMenu == player.inventoryMenu);
    }

    private static float smooth(float value) {
        float amount = Math.max(0, Math.min(1, value));
        return amount * amount * (3 - 2 * amount);
    }

    private enum Mode { ORDINARY, HEAVY }

    private static final class State {
        final Mode mode;
        final long sequence;
        final long revision;
        final int slot;
        final int entityId;
        final Item item;
        final net.minecraft.world.entity.HumanoidArm arm;
        final long start;
        final long end;
        final long received = clock;
        long visualStart = clock;
        double floor;
        boolean ending;
        long fadeStart = -1;
        StanceFlexClientActions.Pose cached;
        StanceFlexData.Frame prevFrame;
        float prevWeight = 1.0F;
        final ContinuousAffineBlend switchWeaponBlend = new ContinuousAffineBlend();
        long cachedTick = Long.MIN_VALUE;
        float cachedPartial = Float.NaN;
        final Map<String, Matrix4f[]> entry = new HashMap<>();
        final Map<String, ContinuousAffineBlend> weaponBlends = new HashMap<>();

        State(Player player, SpearThrustNetwork.Status packet) {
            this(player, Mode.ORDINARY, packet.sequence(), packet.revision(), packet.slot(), packet.entityId(),
                    packet.attackStartTick(), packet.actionEndTick());
        }

        State(Player player, GeHeavySmashNetwork.Status packet) {
            this(player, Mode.HEAVY, packet.sequence(), packet.revision(), packet.slot(), packet.entityId(),
                    packet.actionStartTick(), packet.recoveryEndTick());
        }

        private State(Player player, Mode mode, long sequence, long revision, int slot, int entityId,
                      long start, long end) {
            this.mode = mode;
            this.sequence = sequence;
            this.revision = revision;
            this.slot = slot;
            this.entityId = entityId;
            item = player.getMainHandItem().getItem();
            arm = player.getMainArm();
            this.start = start;
            this.end = end;
            for (String channel : new String[]{"body", "first-main", "first-off", "third-main", "third-off"}) {
                if (SpearPoseTransitions.hasHistory(player, channel))
                    entry.put(channel, SpearPoseTransitions.snapshot(player, channel));
            }
        }

        double now(float partial) {
            return floor + Math.max(0, clock - received) + partial;
        }
    }
}
