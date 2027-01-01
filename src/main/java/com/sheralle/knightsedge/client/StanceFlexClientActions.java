package com.sheralle.knightsedge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Visual clock only: no input veto, packets, attack calls or cooldown changes. */
public final class StanceFlexClientActions {
    private static final int EXIT_TICKS = 7;
    private static final float EXIT_SECONDS = EXIT_TICKS / 20.0F;
    private static final Map<UUID, State> STATES = new HashMap<>();
    private static final Map<UUID, Map<String, ContinuousAffineBlend>> THRUST_WEAPON_BLENDS = new HashMap<>();
    private static ClientLevel world;
    private static long clock;
    private StanceFlexClientActions() { }

    static void receiveAuthority(Player player, com.sheralle.knightsedge.network.StanceNetwork.Status packet) {
        String phase = packet.phase().name();
        State old = STATES.get(player.getUUID());
        if (phase.equals("END")) { finishAuthority(player.getUUID(), packet.sequence()); return; }
        if (phase.equals("CANCEL") && old != null) old.authoritySequence = 0;
        if (phase.equals("RECOVER") && old == null)
            receive(player, "stance", packet.sequence(), "PREPARE", true);
        receive(player, "stance", packet.sequence(), phase.equals("RECOVER") ? "RELEASE" : phase, true);
        State current = STATES.get(player.getUUID());
        if (current == null || phase.equals("CANCEL") || phase.equals("TAP")) return;
        current.authoritySequence = packet.sequence();
        if (phase.equals("RECOVER")) current.phase = "RELEASE";
        current.cached = null;
    }

    static void finishAuthority(UUID player, long sequence) {
        State current = STATES.get(player);
        if (current != null && current.authoritySequence == sequence) {
            Player actor = world == null ? null : world.getPlayerByUUID(player);
            if (actor != null && valid(actor, current)) {
                if (current.fade < 0) current.fade = clock;
                current.cached = null;
            } else {
                STATES.remove(player);
            }
        }
    }

    static void receive(Player player, String source, long sequence, String phase) {
        receive(player, source, sequence, phase, false);
    }

    private static void receive(Player player, String source, long sequence, String phase, boolean authority) {
        ensureWorld();
        if (!StanceFlexData.available()) return;
        phase = phase.replace("STANCE_", "");
        if (phase.equals("CHARGE")) phase = "CHARGING";
        if (phase.equals("TAP")) {
            State prev = STATES.get(player.getUUID());
            if (prev != null && valid(player, prev) && prev.cached != null && prev.cached.weight() > 0.04F) {
                if (prev.fade < 0) prev.fade = clock;
                prev.authoritySequence = 0;
                prev.cached = null;
            } else {
                STATES.remove(player.getUUID());
            }
            return;
        }
        if (!phase.equals("PREPARE") && !phase.equals("CHARGING") && !phase.equals("RELEASE") && !phase.equals("CANCEL")) return;
        State old = STATES.get(player.getUUID());
        // V3 stance timestamps own this pose. Shield heartbeat packets cannot restart its clock.
        if (!authority && old != null && old.authoritySequence > 0) return;
        // Both channels report termination. Keep the shield-owned cosmetic tail and its clock.
        if (!authority && old != null && old.token.startsWith("shield:") && old.tail() && source.equals("stance")
                && (phase.equals("RELEASE") || phase.equals("CANCEL"))) return;
        if (!authority && old != null && old.token.startsWith("shield:") && source.equals("stance") && !old.tail()
                && clock - old.received < 32) return;
        String token = source + ":" + sequence;
        if (old != null && old.token.equals(token) && old.tail()
                && (phase.equals("PREPARE") || phase.equals("CHARGING"))) return;
        if (old != null && old.token.equals(token) && old.phase.equals(phase)) { old.received = clock; return; }
        if (old == null && (phase.equals("CANCEL") || phase.equals("RELEASE"))) return;
        StanceFlexData.Frame from = old == null ? null : old.cached != null ? old.cached.frame() : sample(old, 0);
        State state = new State(player, token, phase);
        if (old != null) state.weaponBlends.putAll(old.weaponBlends);
        if (old != null && old.token.equals(token) && phase.equals("CHARGING")) {
            state.begin = old.begin;
            state.beginPartial = old.beginPartial;
            state.blendStart = old.blendStart;
            state.blendStartPartial = old.blendStartPartial;
            state.from = old.from;
            state.fromWeight = old.fromWeight;
            state.entry.putAll(old.entry);
        }
        else {
            state.from = from;
            if (old != null && old.cached != null) {
                state.fromWeight = old.cached.weight();
                if (state.fromWeight < 1) state.entry.putAll(old.entry);
            }
        }
        STATES.put(player.getUUID(), state);
    }

    static void cancel(UUID id) {
        State state = STATES.get(id);
        if (state != null && !state.tail()) {
            state.fromWeight = state.cached != null ? state.cached.weight() : 1;
            state.from = state.cached != null ? state.cached.frame() : sample(state, 0);
            state.phase = "CANCEL"; state.begin = clock; state.received = clock;
            state.blendStart = clock; state.blendStartPartial = Minecraft.getInstance().getFrameTime();
            state.authoritySequence = 0;
            state.beginPartial = Minecraft.getInstance().getFrameTime();
            state.phaseWeaponBlend = new ContinuousAffineBlend();
            state.cached = null;
        }
    }
    static void clear() {
        STATES.clear();
        THRUST_WEAPON_BLENDS.clear();
        SpearMobileFlexPose.clear();
        GeMobileFlexPose.clear();
        SpearErgonomics.clearFlurryState();
    }
    static void discard(UUID player) {
        State current = STATES.get(player);
        if (current != null && world != null) {
            Player actor = world.getPlayerByUUID(player);
            if (actor != null && valid(actor, current)) {
                if (current.fade < 0) current.fade = clock;
                current.cached = null;
                return;
            }
        }
        STATES.remove(player);
    }
    private static void ensureWorld() {
        ClientLevel next = Minecraft.getInstance().level;
        if (next != world) { clear(); world = next; }
    }
    static void tick() {
        ensureWorld();
        if (Minecraft.getInstance().isPaused()) return;
        clock++;
        STATES.entrySet().removeIf(entry -> {
            Player player = world == null ? null : world.getPlayerByUUID(entry.getKey());
            State state = entry.getValue();
            if (!valid(player, state)) return true;
            if (!state.tail() && clock - state.received > 32) cancel(entry.getKey());
            boolean other = interruptedByAction(player);
            if (other && state.fade < 0) state.fade = clock;
            // A02 fix: Unify exit duration to EXIT_TICKS (7 ticks / 0.35s) so state is never deleted at 4 ticks while weight is still ~39%!
            return state.fade >= 0 && clock - state.fade >= EXIT_TICKS
                    || state.tail() && state.authoritySequence == 0
                    && elapsed(state, 0) > ("RELEASE".equals(state.phase)
                        ? (float) com.sheralle.knightsedge.util.StanceTimeline.REAL_RELEASE_SECONDS
                        : StanceFlexData.length(state.clip())) + EXIT_SECONDS;
        });
    }
    private static boolean valid(Player player, State state) {
        return player != null && player.isAlive() && !player.isSpectator() && !player.isPassenger()
                && !player.isFallFlying() && !player.isSleeping() && player.getId() == state.entityId
                && player.getMainArm() == state.arm && player.getMainHandItem().getItem() == state.item
                && (player != Minecraft.getInstance().player || Minecraft.getInstance().screen == null
                && Minecraft.getInstance().isWindowActive() && player.containerMenu == player.inventoryMenu)
                && player.getInventory().selected == state.slot && player.level() == world;
    }
    private static boolean interruptedByAction(Player player) {
        return SpearOrdinaryClientActions.active(player) || PhalanxClientActions.showing(player)
                || PhantomFlurryClientActions.active(player)
                || ShieldSpearClientActions.frame(player, 0) != null;
    }
    /** Suppress the draw itself, so the surface adapter cannot emit a ghost shield. */
    static boolean canceling(LivingEntity entity) {
        if (!(entity instanceof Player player)) return false;
        State state = STATES.get(player.getUUID());
        return state != null && valid(player, state) && "CANCEL".equals(state.phase);
    }

    static boolean hideShield(LivingEntity entity, float partial) {
        ensureWorld();
        if (!(entity instanceof Player player)) return false;
        if (ShieldSpearClientActions.shield(player.getOffhandItem())
                && GeAttackFlexClientActions.hidesShield(player)) return true;
        if (ShieldSpearClientActions.shield(player.getOffhandItem())
                && StanceAuthorityClientActions.active(player)) return true;
        State state = STATES.get(player.getUUID());
        if (state == null || state.fade >= 0
                || !valid(player, state) || !ShieldSpearClientActions.shield(player.getOffhandItem())
                || interruptedByAction(player)) return false;
        Pose visual = pose(player, partial);
        return visual != null && !"CANCEL".equals(state.phase)
                && (state.authoritySequence > 0 && StanceAuthorityClientActions.active(player)
                || !state.tail() || elapsed(state, partial) < StanceFlexData.length(state.clip()) + 0.2F);
    }
    static boolean isThrustFlex(LivingEntity entity, float partial) {
        Pose p = poseThirdPerson(entity, partial);
        return p != null && (p.spearThrust() || p.shieldUpright());
    }

    static boolean isActiveReleaseSweep(Player player, float partial) {
        State state = STATES.get(player.getUUID());
        return state != null && state.fade < 0 && valid(player, state)
                && "RELEASE".equals(state.phase) && elapsed(state, partial) < 1.15F;
    }

    private static final java.util.Map<LivingEntity, LiveTrack> LIVE_TRACKS = new java.util.WeakHashMap<>();
    private static ClientLevel liveTrackWorld;

    private static final class LiveTrack {
        String owner = "none";
        String fromOwner = "none";
        double lastTime = -1.0D;
        double blendBegin = -1.0D;
        float blendDur = 6.0F;
        double entryBegin = -1.0D;
        float entryDur = 6.0F;
        StanceFlexData.Frame fromFrame;
        float fromWeight;
        StanceFlexData.Frame lastFrame;
        float lastWeight;
        boolean lastMirrored;
        boolean lastSpearThrust;
        Matrix4f lastAim;
        Matrix4f lastFpWeapon;
        float[] lastHeadOverride;
        boolean lastShieldUpright;
        Pose lastResult;
        ContinuousAffineBlend weaponBlend = new ContinuousAffineBlend();
    }

    static Pose poseThirdPerson(LivingEntity entity, float partial) {
        if (entity == null) return null;
        Pose mobileGe = GeMobileFlexPose.pose(entity, partial, false);
        if (mobileGe != null) return mobileGe;
        Pose mobileSpear = SpearMobileFlexPose.pose(entity, partial, false);
        if (mobileSpear != null) return mobileSpear;
        Pose ge = GeAttackFlexClientActions.pose(entity, partial);
        if (ge != null) return ge;
        if (com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(entity.getMainHandItem())
                && pose(entity, partial) == null) {
            return GeIdlePose.poseThirdPerson(entity, partial);
        }

        // Resolve desired raw spear Flex pose + semantic owner key.
        // If Stance is fading out because another spear action started, let the interrupting action take over
        // immediately on frame 0 and linearly crossfade from the live Stance snapshot!
        Pose shieldPoke = SpearErgonomics.toShieldPokeFlexPose(entity, partial);
        Pose flurry = shieldPoke != null ? null : SpearErgonomics.toPhantomFlurryFlexPose(entity, partial);
        Pose spear = (shieldPoke != null || flurry != null) ? null : SpearErgonomics.sampleToSpearFlexPose(entity, partial);
        State st = entity instanceof Player ? STATES.get(entity.getUUID()) : null;
        boolean stanceFadingToOther = st != null && (st.fade >= 0 || interruptedByAction((Player) entity))
                && (shieldPoke != null || flurry != null || spear != null);
        Pose stance = stanceFadingToOther ? null : pose(entity, partial);

        String owner;
        Pose raw;
        if (stance != null && st != null) {
            owner = "stance:" + st.token + ":" + st.phase;
            raw = stance;
        } else if (shieldPoke != null) {
            owner = "shield-poke-planted";
            raw = shieldPoke;
        } else if (flurry != null) {
            owner = "flurry:" + PhantomFlurryClientActions.renderOwner(entity);
            raw = flurry;
        } else if (spear != null) {
            owner = PhalanxClientActions.showing(entity)
                    ? "phalanx:" + SpearOrdinaryClientActions.crouching(entity)
                    : "thrust:" + SpearThrustClientActions.renderOwner(entity);
            raw = spear;
        } else {
            owner = "none";
            raw = null;
        }

        Minecraft mc = Minecraft.getInstance();
        if (liveTrackWorld != mc.level) {
            LIVE_TRACKS.clear();
            liveTrackWorld = mc.level;
        }
        if (!entity.isAlive() || entity.isSpectator() || entity.isPassenger() || entity.isFallFlying()
                || !(entity.getMainHandItem().getItem() instanceof com.sheralle.knightsedge.item.SpearItem)) {
            LIVE_TRACKS.remove(entity);
            return raw;
        }

        double now = entity.tickCount + (double) partial;
        LiveTrack tr = LIVE_TRACKS.get(entity);
        if (tr != null && Math.abs(tr.lastTime - now) < 1.0E-4D && tr.owner.equals(owner)) {
            return tr.lastResult;
        }
        if (tr == null || now < tr.lastTime || now - tr.lastTime > 8.0D) {
            tr = new LiveTrack();
            tr.owner = owner;
            tr.fromOwner = "none";
            tr.lastTime = now;
            if (raw != null && !owner.startsWith("stance:") && !owner.startsWith("thrust:") && !owner.startsWith("phalanx:") && raw.weight() >= 0.90F) {
                tr.entryBegin = now;
                tr.entryDur = owner.equals("shield-poke") ? 6.0F : 4.5F;
            }
            Pose initOut = raw;
            if (initOut != null && tr.entryBegin >= 0.0D && (now - tr.entryBegin) < tr.entryDur) {
                float eu = (float) Math.max(0.0D, Math.min(1.0D, (now - tr.entryBegin) / tr.entryDur));
                float esc = eu * eu * (3.0F - 2.0F * eu);
                initOut = new Pose(initOut.frame(), initOut.weight() * esc, initOut.mirrored(), false,
                        initOut.aim(), initOut.spearThrust(), initOut.fpWeapon(), initOut.headOverride(),
                        initOut.shieldUpright());
            }
            if (initOut != null) {
                tr.lastFrame = initOut.frame();
                tr.lastWeight = initOut.weight();
                tr.lastMirrored = initOut.mirrored();
                tr.lastSpearThrust = initOut.spearThrust();
                tr.lastAim = initOut.aim();
                tr.lastFpWeapon = initOut.fpWeapon();
                tr.lastHeadOverride = initOut.headOverride();
                tr.lastShieldUpright = initOut.shieldUpright();
            }
            tr.lastResult = initOut;
            LIVE_TRACKS.put(entity, tr);
            return initOut;
        }

        if (!owner.equals(tr.owner)) {
            tr.fromOwner = tr.owner;
            tr.fromFrame = tr.lastFrame;
            tr.fromWeight = tr.lastWeight;
            tr.blendBegin = now;
            if (owner.equals("none")) {
                tr.blendDur = (tr.fromOwner.equals("shield-poke") || tr.fromOwner.startsWith("flurry:")) ? 6.5F : 6.0F;
                tr.entryBegin = -1.0D;
            } else if (tr.fromOwner.equals("none") || tr.fromFrame == null) {
                tr.blendDur = 6.0F;
                if (!owner.startsWith("stance:") && !owner.startsWith("thrust:") && !owner.startsWith("phalanx:")
                        && raw != null && raw.weight() >= 0.90F) {
                    tr.entryBegin = now;
                    tr.entryDur = owner.equals("shield-poke") ? 6.0F : 4.5F;
                } else {
                    tr.entryBegin = -1.0D;
                }
            } else {
                tr.blendDur = owner.startsWith("flurry:") ? 4.0F : owner.equals("shield-poke") ? 5.0F : owner.startsWith("thrust:") ? 5.0F : 6.0F;
                tr.entryBegin = -1.0D;
            }
            tr.weaponBlend = new ContinuousAffineBlend();
            THRUST_WEAPON_BLENDS.remove(entity.getUUID());
            tr.owner = owner;
        }

        Pose out;
        boolean blending = tr.fromFrame != null && tr.fromWeight > 0.004F && (now - tr.blendBegin) < tr.blendDur;
        if (!blending) {
            tr.fromFrame = null;
            tr.fromWeight = 0.0F;
            out = raw;
            if (out != null && tr.entryBegin >= 0.0D && (now - tr.entryBegin) < tr.entryDur) {
                float eu = (float) Math.max(0.0D, Math.min(1.0D, (now - tr.entryBegin) / tr.entryDur));
                float esc = eu * eu * (3.0F - 2.0F * eu);
                out = new Pose(out.frame(), out.weight() * esc, out.mirrored(), false,
                        out.aim(), out.spearThrust(), out.fpWeapon(), out.headOverride(),
                        out.shieldUpright());
            } else if (tr.entryBegin >= 0.0D && (now - tr.entryBegin) >= tr.entryDur) {
                tr.entryBegin = -1.0D;
            }
        } else {
            float u = (float) Math.max(0.0D, Math.min(1.0D, (now - tr.blendBegin) / tr.blendDur));
            float k = u * u * (3.0F - 2.0F * u);
            if (raw != null) {
                StanceFlexData.Frame mixed = StanceFlexData.mix(tr.fromFrame, raw.frame(), k);
                float[] weapon = tr.weaponBlend.blend(
                        StanceFlexData.matrix(tr.fromFrame.weapon()),
                        StanceFlexData.matrix(raw.frame().weapon()), k).get(new float[16]);
                StanceFlexData.Frame frame = new StanceFlexData.Frame(mixed.time(), mixed.body(), weapon,
                        mixed.head(), mixed.limbs(), mixed.angles(), mixed.legs());
                float w = tr.fromWeight + (raw.weight() - tr.fromWeight) * k;
                // Keep Stance head-follow active while unwinding from Stance into any non-Stance action!
                boolean keepStanceHead = tr.fromOwner.startsWith("stance:") && !owner.startsWith("stance:");
                out = new Pose(frame, w, raw.mirrored(), false, raw.aim(),
                        keepStanceHead ? false : raw.spearThrust(), raw.fpWeapon(), raw.headOverride(),
                        raw.shieldUpright() || tr.lastShieldUpright && tr.fromOwner.equals("shield-poke"));
            } else {
                // Mid-action cut/cancel into vanilla idle/walk/sprint/crouch/shield: smoothly decay live snapshot!
                float w = tr.fromWeight * (1.0F - k);
                if (w <= 0.004F) {
                    tr.fromFrame = null;
                    tr.fromWeight = 0.0F;
                    out = null;
                } else {
                    out = new Pose(tr.fromFrame, w, tr.lastMirrored, false,
                            tr.lastAim, tr.lastSpearThrust, tr.lastFpWeapon, tr.lastHeadOverride,
                            tr.lastShieldUpright);
                }
            }
        }

        tr.lastTime = now;
        tr.lastResult = out;
        if (out != null) {
            tr.lastFrame = out.frame();
            tr.lastWeight = out.weight();
            tr.lastMirrored = out.mirrored();
            tr.lastSpearThrust = out.spearThrust();
            tr.lastAim = out.aim();
            tr.lastFpWeapon = out.fpWeapon();
            tr.lastHeadOverride = out.headOverride();
            tr.lastShieldUpright = out.shieldUpright();
        } else {
            tr.lastFrame = null;
            tr.lastWeight = 0.0F;
            tr.lastShieldUpright = false;
        }
        return out;
    }

    static Pose pose(LivingEntity entity, float partial) {
        Pose mobileGe = GeMobileFlexPose.pose(entity, partial, true);
        if (mobileGe != null) return mobileGe;
        Pose mobileSpear = SpearMobileFlexPose.pose(entity, partial, true);
        if (mobileSpear != null) return mobileSpear;
        Pose ge = GeAttackFlexClientActions.pose(entity, partial);
        if (ge != null) return ge;
        if (!(entity instanceof Player player)) return null;
        State state = STATES.get(player.getUUID());
        if (state == null || !valid(player, state) || !StanceFlexData.available()) return null;
        if (state.cached != null && state.cachedTick == clock && state.cachedPartial == partial) return state.cached;
        float elapsed = elapsed(state, partial);
        // Use local monotonic entry clock so server PREPARE buffer lag NEVER skips the 0->1 fade-in (f=15->16 snap)!
        float localEntryTicks = Math.max(0.0F, clock - state.begin + partial - state.beginPartial);
        float entryU = Math.min(1.0F, localEntryTicks / 6.0F);
        float entrySmooth = entryU * entryU * (3.0F - 2.0F * entryU);
        float weight = state.from != null
                ? state.fromWeight + (1.0F - state.fromWeight) * entrySmooth
                : entrySmooth;
        float clipDur = "RELEASE".equals(state.phase)
                ? (float) com.sheralle.knightsedge.util.StanceTimeline.REAL_RELEASE_SECONDS
                : StanceFlexData.length(state.clip());
        if (state.tail()) weight = Math.min(weight, Math.max(0, 1 - (elapsed - clipDur) / EXIT_SECONDS));
        if (state.fade >= 0 || interruptedByAction(player)) {
            float start = state.fade >= 0 ? state.fade : clock;
            float ft = Math.max(0.0F, Math.min(1.0F, (clock - start + partial) / (float) EXIT_TICKS));
            weight *= (1.0F - ft * ft * (3.0F - 2.0F * ft));
        }
        state.cachedTick = clock; state.cachedPartial = partial;
        StanceFlexData.Frame sampled = sample(state, partial);
        Matrix4f fp = stanceFirstPersonWeapon(sampled);
        state.cached = new Pose(sampled, weight, state.arm == net.minecraft.world.entity.HumanoidArm.LEFT, false, null, false, fp);
        return state.cached;
    }

    /**
     * Keeps Stance II spear clearly visible inside the 1st-person 70-deg FOV frustum during horizontal charge/sweep
     * without affecting third-person frames. Smoothly yields 0 offset when
     * the shaft is upright at entry/exit so transitions into idle carry are seamless.
     */
    private static Matrix4f stanceFirstPersonWeapon(StanceFlexData.Frame frame) {
        if (frame == null) return null;
        Matrix4f m = StanceFlexData.matrix(frame.weapon());
        float dirY = m.m11();
        float x = Math.max(0F, Math.min(1F, (0.92F - dirY) / 0.40F));
        float horizW = x * x * (3F - 2F * x);
        if (horizW <= 1.0E-4F) return m;
        // Shift forward (-Z), up (+Y), and slightly left (-X) in BB space (16 units = 1 block).
        return new Matrix4f().translation(-6.0F * horizW, 9.0F * horizW, -7.5F * horizW).mul(m);
    }
    private static StanceFlexData.Frame sample(State state, float partial) {
        float elapsed = elapsed(state, partial);
        String clip = state.clip();
        float seconds = elapsed;
        if (!state.tail()) {
            float prepare = StanceFlexData.length("prepare");
            clip = elapsed < prepare ? "prepare" : "charge";
            seconds = elapsed < prepare ? elapsed : elapsed - prepare;
        } else if ("RELEASE".equals(state.phase)) {
            seconds = (float) com.sheralle.knightsedge.util.StanceTimeline.clipSecondsFromReal(elapsed);
        }
        StanceFlexData.Frame frame = GeAttackFlexClientActions.pinFlexShouldersAndArms(
                StanceFlexData.sample(clip, seconds), false);
        // Prevent Ge's wider yuan blade (s_tip=+63px, -X=-7.58px) from dipping underground during Stance II sweep!
        if ("RELEASE".equals(state.phase) && com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(state.item.getDefaultInstance())) {
            Matrix4f wm = StanceFlexData.matrix(frame.weapon());
            Vector3f orig = wm.getTranslation(new Vector3f());
            Vector3f sd = wm.transformDirection(new Vector3f(0.0F, 1.0F, 0.0F)).normalize();
            Vector3f yuan = wm.transformDirection(new Vector3f(-1.0F, 0.0F, 0.0F)).normalize();
            float tipY = orig.y + 62.5F * sd.y + 7.6F * Math.min(0.0F, yuan.y);
            float buttY = orig.y - 14.95F * sd.y;
            float minY = Math.min(tipY, buttY);
            if (minY < 2.2F) {
                float liftY = 2.2F - minY;
                wm.m31(wm.m31() + liftY);
                frame = new StanceFlexData.Frame(frame.time(), frame.body(), wm.get(new float[16]),
                        frame.head(), frame.limbs(), frame.angles(), frame.legs());
            }
        }
        // Use local monotonic blend clock so delayed server packets NEVER skip the charge->release crossfade!
        float blendAge = Math.max(0.0F, (clock - state.blendStart + partial - state.blendStartPartial) / 20.0F);
        final float blendDur = 0.22F;
        if (state.from == null || blendAge >= blendDur) return frame;
        float t = Math.max(0.0F, Math.min(1.0F, blendAge / blendDur));
        float amount = t * t * (3.0F - 2.0F * t);
        StanceFlexData.Frame mixed = StanceFlexData.mix(state.from, frame, amount);
        float[] weapon = state.phaseWeaponBlend.blend(StanceFlexData.matrix(state.from.weapon()),
                StanceFlexData.matrix(frame.weapon()), amount).get(new float[16]);
        return new StanceFlexData.Frame(mixed.time(), mixed.body(), weapon, mixed.head(),
                mixed.limbs(), mixed.angles(), mixed.legs());
    }
    private static float elapsed(State state, float partial) {
        if (state.authoritySequence > 0) {
            float authority = StanceAuthorityClientActions.elapsed(state.playerId, state.tail(), partial);
            if (Float.isFinite(authority)) return authority;
        }
        return Math.max(0, (clock - state.begin + partial - state.beginPartial) / 20);
    }
    static Matrix4f[] entry(LivingEntity entity, String channel, float partial) {
        Matrix4f[] ge = GeAttackFlexClientActions.entry(entity, channel, partial);
        if (GeAttackFlexClientActions.owns(entity)) return ge;
        State state = STATES.get(entity.getUUID());
        if (!(entity instanceof Player player) || state == null || !valid(player, state)
                || state.from != null && state.fromWeight >= 1) return new Matrix4f[0];
        float localEntryTicks = Math.max(0.0F, clock - state.begin + partial - state.beginPartial);
        if (localEntryTicks >= 6.0F) return new Matrix4f[0];
        return state.entry.getOrDefault(channel, new Matrix4f[0]);
    }
    static boolean weapon(PoseStack pose, LivingEntity entity, boolean offhand) {
        return weapon(pose,entity,offhand,null);
    }
    static boolean weapon(PoseStack pose, LivingEntity entity, boolean offhand, Matrix4f fallback) {
        return weapon(pose, entity, offhand, fallback, offhand ? "third-off" : "third-main");
    }
    static boolean weapon(PoseStack pose, LivingEntity entity, boolean offhand, Matrix4f fallback, String channel) {
        float partial = Minecraft.getInstance().getFrameTime();
        Pose frame = channel.startsWith("first-") ? pose(entity, partial) : poseThirdPerson(entity, partial);
        if (frame == null && channel.equals("first-main")) frame = GeIdlePose.poseFirstPerson(entity, partial);
        if (frame == null || (frame.spearThrust && channel.startsWith("first-"))) return false;
        Matrix4f transform;
        if (!offhand) {
            Matrix4f weaponMatrix = (channel.startsWith("first-") && frame.fpWeapon != null)
                    ? new Matrix4f(frame.fpWeapon)
                    : StanceFlexData.matrix(frame.frame.weapon());
            if (frame.aim != null && !channel.startsWith("first-"))
                weaponMatrix = new Matrix4f(frame.aim).mul(weaponMatrix);
            transform = new Matrix4f().translation(0, 1.5F, 0).scale(-1, -1, 1)
                    .mul(blocks(weaponMatrix)).translate(0, 7F / 16, 0);
        } else {
            // Keep shield upright facing forward-right during Elden Ring Shield Poke (zero diagonal diamond tilt!).
            Matrix4f limb = StanceFlexData.matrix(frame.frame.limbs()[1]);
            Vector3f grip = bend(0, 12, 0, frame.frame.angles()[1]);
            if (frame.shieldUpright) {
                // Smoothly swing upright tower shield around vertical Y axis from idle left hip (-86°) to chest front (-14°),
                // NEVER blending vanilla item/shield or item/shield_blocking matrices (eliminates f=11/12/13 flicker & f=15..18 dirt-slam!).
                Vector3f palmW = limb.transformPosition(new Vector3f(grip));
                float w = Math.max(0.0F, Math.min(1.0F, frame.weight));
                float px = (-6.2F + (palmW.x - (-6.2F)) * w) / 16.0F;
                float py = (12.2F + (palmW.y - 12.2F) * w) / 16.0F;
                float pz = (0.0F + palmW.z * w) / 16.0F;
                float yawDeg = -86.0F + (-14.0F - (-86.0F)) * w;
                transform = new Matrix4f().translation(0, 1.5F, 0).scale(-1, -1, 1)
                        .translate(px, py, pz)
                        .rotateY((float) Math.toRadians(yawDeg))
                        .scale(1, -1, -1).translate(0.5F, 0.5F, 0.5F);
            } else {
                transform = new Matrix4f().translation(0, 1.5F, 0).scale(-1, -1, 1)
                        .mul(blocks(limb)).translate(grip.x / 16, grip.y / 16, grip.z / 16)
                        .rotateX(frame.frame.angles()[1]).scale(1, -1, -1).translate(0.5F, 0.5F, 0.5F);
            }
        }
        if (frame.mirrored) transform = new Matrix4f().scaling(-1,1,1).mul(transform);
        SpearPoseTransitions.restoreItemBasis(transform, frame.mirrored, offhand ? -0.5F : 0);
        if (fallback != null && !(offhand && frame.shieldUpright)) {
            if (frame.ge) transform = GeAttackFlexClientActions.blendWeapon(entity, channel, fallback, transform, frame.weight);
            else {
                State state = STATES.get(entity.getUUID());
                if (state != null) transform = state.weaponBlends.computeIfAbsent(channel, key -> new ContinuousAffineBlend())
                        .blend(fallback, transform, frame.weight);
                else if (frame.spearThrust || frame.shieldUpright || frame.weight < 0.999F) {
                    transform = THRUST_WEAPON_BLENDS
                            .computeIfAbsent(entity.getUUID(), key -> new HashMap<>())
                            .computeIfAbsent(channel, key -> new ContinuousAffineBlend())
                            .blend(fallback, transform, frame.weight);
                }
            }
        }
        pose.mulPoseMatrix(transform);
        if (Math.abs(transform.determinant3x3()) > 1.0E-7F)
            pose.last().normal().mul(new Matrix3f(transform).invert().transpose());
        return true;
    }

    static boolean renderHand(net.minecraftforge.client.event.RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        boolean off = event.getHand() == net.minecraft.world.InteractionHand.OFF_HAND;
        if (player == null) return false;
        Pose activePose = pose(player, event.getPartialTick());
        boolean activeFlex = activePose != null;
        if (!activeFlex && (off || GeIdlePose.poseFirstPerson(player, event.getPartialTick()) == null)) return false;
        SpearPoseTransitions.forget(player, off ? "first-off" : "first-main");
        var stack = off ? player.getOffhandItem() : player.getMainHandItem();
        event.setCanceled(true);
        if (off && !ShieldSpearClientActions.shield(stack)) return true;
        if (off && hideShield(player, event.getPartialTick())) return true;
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        try {
            StanceAuthorityClientActions.firstPersonBody(pose, player, event.getPartialTick());
            Matrix4f exit = PhalanxClientActions.flexExitTransform(player,off,true,event.getPartialTick());
            if (exit == null) {
                // Vanilla BLOCK uses applyItemArmTransform, then the item's first-person display.
                boolean left = (player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT) != off;
                PoseStack vanilla = new PoseStack();
                vanilla.translate((left ? -1 : 1)*0.56F,-0.52F-event.getEquipProgress()*0.6F,-0.72F);
                var context = left ? net.minecraft.world.item.ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                        : net.minecraft.world.item.ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
                mc.getItemRenderer().getModel(stack,player.level(),player,0).getTransforms().getTransform(context).apply(left,vanilla);
                float liveEye = player.getEyeHeight();
                exit = new Matrix4f().translation(0,1.5F-liveEye,0).scale(-1,-1,1).invert()
                        .mul(vanilla.last().pose());
            }
            float liveEye = player.isFallFlying()
                    ? player.getEyeHeight(net.minecraft.world.entity.Pose.STANDING) : player.getEyeHeight();
            Matrix4f[] entry = entry(player, off ? "first-off" : "first-main", event.getPartialTick());
            if (entry.length == 1) exit = new Matrix4f().translation(0,1.5F-liveEye,0)
                    .scale(-1,-1,1).invert().mul(entry[0]);
            pose.translate(0,1.5-liveEye,0);
            pose.scale(-1,-1,1);
            if (player.isFallFlying() && (activePose == null || activePose.fpWeapon() == null)) {
                pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(90.0F));
            }
            weapon(pose,player,off,exit,off ? "first-off" : "first-main");
            StanceSilhouette.renderItems(player, event.getPartialTick(), event.getMultiBufferSource(), buffers ->
                    mc.getEntityRenderDispatcher().getItemInHandRenderer().renderItem(player,stack,
                            net.minecraft.world.item.ItemDisplayContext.NONE,false,pose,buffers,event.getPackedLight()));
            if (!off) {
                WeaponBladeTrailRenderer.recordAndRenderFirstPerson(player, stack, pose,
                        event.getMultiBufferSource(), event.getPartialTick());
            }
        } finally { pose.popPose(); }
        return true;
    }
    static Matrix4f blocks(Matrix4f m) { return m.setTranslation(m.m30() / 16, m.m31() / 16, m.m32() / 16); }
    static Vector3f bend(float x, float y, float z, float angle) {
        return bendInto(x, y, z, angle, new Vector3f());
    }
    static Vector3f bendInto(float x, float y, float z, float angle, Vector3f dest) {
        // Adaptive crisp elbow hinge centered at y=6.0: R = L/|angle| >= 3.05 px (> max sleeve/armor |z|),
        // keeping limbs boxy at gentle bends (L=3.6 px) and preventing inner-vertex inversion / white crescent
        // blow-outs at extreme overhead angles (|angle| up to 1.72 rad -> L=5.25 px, still watertight!).
        float absA = Math.abs(angle);
        float span = Math.min(7.2F, Math.max(3.6F, 3.05F * absA));
        float start = 6.0F - span * 0.5F;
        float end = 6.0F + span * 0.5F;
        float k = angle / span, t = Math.max(0, Math.min(span, y - start)), theta = k * t;
        float cy = y, cz = 0;
        if (Math.abs(k) > 1.0E-7F && y > start) {
            cy = start + (float) Math.sin(theta) / k;
            cz = (1 - (float) Math.cos(theta)) / k;
            if (y > end) { cy += (y - end) * (float) Math.cos(angle); cz += (y - end) * (float) Math.sin(angle); }
        }
        float st = (float) Math.sin(theta), ct = (float) Math.cos(theta);
        return dest.set(x, cy - z * st, cz + z * ct);
    }
    record Pose(StanceFlexData.Frame frame, float weight, boolean mirrored, boolean ge,
                Matrix4f aim, boolean spearThrust, Matrix4f fpWeapon, float[] headOverride, boolean shieldUpright) {
        Pose(StanceFlexData.Frame frame, float weight, boolean mirrored, boolean ge,
             Matrix4f aim, boolean spearThrust, Matrix4f fpWeapon, float[] headOverride) {
            this(frame, weight, mirrored, ge, aim, spearThrust, fpWeapon, headOverride, false);
        }
        Pose(StanceFlexData.Frame frame, float weight, boolean mirrored, boolean ge,
             Matrix4f aim, boolean spearThrust, Matrix4f fpWeapon) {
            this(frame, weight, mirrored, ge, aim, spearThrust, fpWeapon, null, false);
        }
        Pose(StanceFlexData.Frame frame, float weight, boolean mirrored, boolean ge, Matrix4f aim, boolean spearThrust) {
            this(frame, weight, mirrored, ge, aim, spearThrust, null, null, false);
        }
        Pose(StanceFlexData.Frame frame, float weight, boolean mirrored, boolean ge, Matrix4f aim) {
            this(frame, weight, mirrored, ge, aim, false, null, null, false);
        }
        Pose(StanceFlexData.Frame frame, float weight, boolean mirrored, boolean ge) {
            this(frame, weight, mirrored, ge, null, false, null, null, false);
        }
    }
    private static final class State {
        final String token;
        final UUID playerId;
        final Item item;
        final int slot;
        final int entityId;
        final net.minecraft.world.entity.HumanoidArm arm;
        String phase;
        long begin = clock, blendStart = clock, received = clock, fade = -1;
        long authoritySequence;
        float beginPartial = Minecraft.getInstance().getFrameTime();
        float blendStartPartial = beginPartial;
        StanceFlexData.Frame from;
        float fromWeight = 1;
        Pose cached;
        long cachedTick;
        float cachedPartial;
        final Map<String, Matrix4f[]> entry = new HashMap<>();
        final Map<String, ContinuousAffineBlend> weaponBlends = new HashMap<>();
        ContinuousAffineBlend phaseWeaponBlend = new ContinuousAffineBlend();
        State(Player player, String token, String phase) {
            this.token = token; this.phase = phase; item = player.getMainHandItem().getItem(); slot = player.getInventory().selected;
            playerId = player.getUUID();
            entityId = player.getId(); arm = player.getMainArm();
            for (String channel : new String[]{"body", "first-main", "first-off", "third-main", "third-off"}) {
                if (SpearPoseTransitions.hasHistory(player, channel))
                    entry.put(channel, SpearPoseTransitions.snapshot(player, channel));
            }
        }
        boolean tail() { return phase.equals("RELEASE") || phase.equals("CANCEL"); }
        String clip() { return tail() ? phase.toLowerCase(java.util.Locale.ROOT) : "prepare"; }
    }
}
