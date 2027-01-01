package com.sheralle.knightsedge.client;

import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.network.StanceNetwork;
import com.sheralle.knightsedge.util.StanceTimeline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** V3 presentation/input projection only. Accepted server timestamps own the lifecycle. */
final class StanceAuthorityClientActions {
    private static final Map<UUID, State> STATES = new HashMap<>();
    private static final Map<UUID, Long> ENDED = new HashMap<>();
    private static final Map<UUID, Integer> ACTORS = new HashMap<>();
    private static final Map<UUID, float[]> ROOT_RESTORE = new HashMap<>();
    private static ClientLevel world;
    private static long clock;

    private StanceAuthorityClientActions() { }

    private static void ensureWorld() {
        if (world != Minecraft.getInstance().level) { clear(); world = Minecraft.getInstance().level; }
    }

    static boolean receive(StanceNetwork.Status packet) {
        ensureWorld();
        Player player = world == null ? null : world.getPlayerByUUID(packet.playerId());
        if (player == null || player.getId() != packet.entityId()
                || !world.dimension().location().equals(packet.dimension()) || packet.revision() <= 0
                || packet.phaseStartTick() > packet.serverTick() || packet.actionStartTick() > packet.serverTick()
                || !finite(packet.direction()) || !Float.isFinite(packet.baseYaw())
                || !finite(packet.sweepDirection())) return false;
        State old = STATES.get(packet.playerId());
        Integer actor = ACTORS.put(packet.playerId(), packet.entityId());
        if (actor != null && actor != packet.entityId()) {
            if (old != null) old.clear();
            STATES.remove(packet.playerId()); ENDED.remove(packet.playerId()); old = null;
        }
        if (packet.sequence() <= ENDED.getOrDefault(packet.playerId(), 0L)
                || old != null && (packet.sequence() < old.packet.sequence()
                || packet.sequence() == old.packet.sequence() && (packet.revision() <= old.packet.revision()
                || packet.serverTick() < old.packet.serverTick()))) return false;
        if (packet.phase() == StanceNetwork.Phase.END || packet.phase() == StanceNetwork.Phase.CANCEL
                || packet.phase() == StanceNetwork.Phase.TAP) {
            if (old != null) old.clear();
            STATES.remove(packet.playerId());
            ENDED.merge(packet.playerId(), packet.sequence(), Math::max);
            restoreRoot(player);
            return true;
        }
        if (!valid(player, old != null && old.packet.sequence() == packet.sequence() ? old : null)) return false;
        State next = old != null && old.packet.sequence() == packet.sequence() ? old : new State(player);
        if (old != null && next != old) old.clear();
        if (next.packet != null && release(next.packet.phase()) && !release(packet.phase())) return false;
        next.packet = packet;
        next.received = clock;
        if (release(packet.phase())) {
            next.releaseStart = packet.phase() == StanceNetwork.Phase.RELEASE ? packet.phaseStartTick()
                    : packet.phaseStartTick() - StanceTimeline.RECOVER_START_REAL_TICKS;
            next.baseYaw = packet.baseYaw();
            next.mirrored = packet.mirrored();
        }
        STATES.put(packet.playerId(), next);
        return true;
    }

    static void receiveAim(StanceNetwork.Aim packet) {
        ensureWorld();
        Player player = Minecraft.getInstance().player;
        State state = player == null ? null : state(player);
        if (state == null || state.packet.phase() != StanceNetwork.Phase.CHARGING
                || packet.sequence() != state.packet.sequence() || packet.revision() <= state.aimRevision
                || packet.entityId() != player.getId() || !packet.playerId().equals(player.getUUID())
                || !packet.dimension().equals(world.dimension().location())
                || packet.serverTick() < state.packet.phaseStartTick() || !finite(packet.direction())) return;
        state.aimRevision = packet.revision();
        look(player, packet.direction()); // One accepted impact turns the camera; no fabricated attacker lookup.
    }

    private static boolean finite(Vec3 direction) {
        return Double.isFinite(direction.x) && Double.isFinite(direction.y) && Double.isFinite(direction.z)
                && direction.lengthSqr() > 1.0E-10;
    }

    private static boolean release(StanceNetwork.Phase phase) {
        return phase == StanceNetwork.Phase.RELEASE || phase == StanceNetwork.Phase.RECOVER;
    }

    private static boolean valid(Player player, State state) {
        Minecraft mc = Minecraft.getInstance();
        return player != null && player.level() == world && player.isAlive() && !player.isSpectator()
                && !player.isPassenger() && !player.isFallFlying() && !player.isSleeping()
                && player.getMainHandItem().getItem() instanceof SpearItem && ShieldSpearClientActions.compatibleUse(player)
                && (state == null || player.getId() == state.entityId && player.getMainHandItem().getItem() == state.item
                && player.getMainArm() == state.arm && (player != mc.player || player.getInventory().selected == state.slot))
                && (player != mc.player || mc.screen == null && mc.isWindowActive()
                && player.containerMenu == player.inventoryMenu);
    }

    private static State state(Player player) {
        ensureWorld();
        State state = STATES.get(player.getUUID());
        if (state == null) return null;
        if (!valid(player, state) || clock - state.received > 40) {
            Minecraft mc = Minecraft.getInstance();
            if (player == mc.player && mc.getConnection() != null && mc.level == world)
                StanceNetwork.send(new StanceNetwork.Input(StanceNetwork.Action.CANCEL,
                        state.packet.sequence(), state.slot, state.packet.level(), state.packet.dimension()));
            state.clear(); STATES.remove(player.getUUID());
            ENDED.merge(player.getUUID(), state.packet.sequence(), Math::max);
            StanceFlexClientActions.finishAuthority(player.getUUID(), state.packet.sequence());
            StanceClientActions.discardVisual(player.getUUID());
            restoreRoot(player); return null;
        }
        if (release(state.packet.phase()) && state.packet.actionEndTick() >= 0
                && now(state, 0) >= state.packet.actionEndTick()) {
            state.clear(); STATES.remove(player.getUUID());
            ENDED.merge(player.getUUID(), state.packet.sequence(), Math::max);
            StanceFlexClientActions.finishAuthority(player.getUUID(), state.packet.sequence());
            StanceClientActions.discardVisual(player.getUUID());
            restoreRoot(player); return null;
        }
        return state;
    }

    static boolean active(Player player) { return player != null && state(player) != null; }

    /** Retire this gesture/older presentation, never a newer one; late preparation cannot revive a tap. */
    static boolean cancelPresentation(Player player, long sequence) {
        ensureWorld();
        UUID id = player.getUUID();
        ENDED.merge(id, sequence, Math::max);
        State state = STATES.get(id);
        if (state == null) return true;
        if (state.packet.sequence() > sequence) return false;
        state.clear();
        STATES.remove(id);
        StanceChargeEffects.stop(id);
        StanceFlexClientActions.finishAuthority(id, state.packet.sequence());
        StanceClientActions.discardVisual(id);
        restoreRoot(player);
        return true;
    }

    static boolean returningToRest(Player player) {
        State state = player == null ? null : state(player);
        return state != null && release(state.packet.phase());
    }

    static boolean inReleasePhase(Player player) {
        State state = player == null ? null : state(player);
        return state != null && release(state.packet.phase());
    }

    static float elapsed(UUID player, boolean tail, float partial) {
        State state = STATES.get(player);
        if (state == null || tail && !release(state.packet.phase())) return Float.NaN;
        long start = tail ? state.releaseStart : state.packet.actionStartTick();
        return (float) Math.max(0, (now(state, partial) - start) / 20);
    }

    private static double now(State state, float partial) {
        return state.packet.serverTick() + Math.max(0, clock - state.received) + partial;
    }

    private static float restAmount(State state, float partial) {
        return Mth.clamp((float) (now(state, partial) - state.packet.actionEndTick()
                + StanceTimeline.RIGID_BLEND_TICKS) / StanceTimeline.RIGID_BLEND_TICKS, 0, 1);
    }

    static Vec3 sweepDirection(Player player, float partial) {
        State state = state(player);
        if (state == null || !release(state.packet.phase())) return null;
        double seconds = StanceTimeline.clipSecondsFromReal((now(state, partial) - state.releaseStart) / 20);
        if (seconds < StanceTimeline.SWEEP_START_SECONDS || seconds > StanceTimeline.SWEEP_END_SECONDS) return null;
        return StanceTimeline.directionAt(state.baseYaw, state.mirrored, seconds);
    }

    static void firstPersonBody(PoseStack pose, Player player, float partial) {
        State state = state(player);
        if (state == null || !release(state.packet.phase())) return;
        // Smooth entry over 5 ticks avoids the instant charge->release 1P drop snap!
        float enter = smooth((float) ((now(state, partial) - state.releaseStart) / 5.0))
                * (1 - restAmount(state, partial));
        pose.mulPose(Axis.XP.rotationDegrees(player.getViewXRot(partial) * enter));
        pose.mulPose(Axis.YP.rotationDegrees(Mth.wrapDegrees(
                player.getViewYRot(partial) + StanceCameraEffect.yawOffsetDegrees() - state.baseYaw) * enter));
    }

    private static void look(Player player, Vec3 direction) {
        float yaw = StanceTimeline.yaw(direction, player.getYRot());
        float pitch = (float) -Math.toDegrees(Math.atan2(direction.y, direction.horizontalDistance()));
        player.setYRot(yaw); player.yRotO = yaw;
        player.setXRot(Mth.clamp(pitch, -90, 90)); player.xRotO = player.getXRot();
        player.setYHeadRot(yaw); player.yHeadRotO = yaw;
    }

    static boolean poseHead(Player player, ModelPart head, ModelPart hat, float partial) {
        return poseHead(player, head, hat, partial, StanceFlexClientActions.pose(player, partial));
    }

    static boolean poseHead(Player player, ModelPart head, ModelPart hat, float partial,
                            StanceFlexClientActions.Pose flex) {
        State state = STATES.get(player.getUUID());
        if (state == null || flex == null || flex.ge()) return false;
        float sweepWeight = 0.0F;
        float yaw = 0.0F;
        float pitch = 0.0F;
        if (release(state.packet.phase())) {
            double seconds = (now(state, partial) - state.releaseStart) / 20.0;
            double start = StanceTimeline.SWEEP_START_SECONDS;
            double end = StanceTimeline.SWEEP_END_SECONDS;
            double inDur = 0.14;
            double outDur = 0.20;
            if (seconds >= start - inDur && seconds <= end + outDur) {
                double clampedSec = Math.max(start, Math.min(end, seconds));
                Vec3 direction = StanceTimeline.directionAt(state.baseYaw, state.mirrored, clampedSec);
                yaw = (float) Math.toRadians(Mth.wrapDegrees(StanceTimeline.yaw(direction, state.baseYaw) - state.baseYaw));
                pitch = (float) -Math.atan2(direction.y, direction.horizontalDistance());
                float fadeIn = smooth((float) ((seconds - (start - inDur)) / inDur));
                float fadeOut = smooth((float) (((end + outDur) - seconds) / outDur));
                sweepWeight = fadeIn * fadeOut;
            }
        }
        // Keep gaze rock-steady straight at player's aim target throughout Stance II charge & sweep.
        return false;
    }

    private static float smooth(float v) {
        float t = Mth.clamp(v, 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    static void prepareRoot(Player player) {
        restoreRoot(player);
        State state = state(player);
        if (state == null || !release(state.packet.phase())) return;
        ROOT_RESTORE.put(player.getUUID(), new float[]{player.yBodyRot, player.yBodyRotO});
        float partial = Minecraft.getInstance().getFrameTime();
        float enter = smooth((float) ((now(state, partial) - state.releaseStart) / 5.0));
        float rest = smooth(restAmount(state, partial));
        // Smoothly ease body yaw into baseYaw on RELEASE entry (zero tick-0 teleport!) and back out on rest.
        float lockedYaw = Mth.rotLerp(enter, player.yBodyRot, state.baseYaw);
        float lockedYawO = Mth.rotLerp(enter, player.yBodyRotO, state.baseYaw);
        player.yBodyRot = Mth.rotLerp(rest, lockedYaw, player.yBodyRot);
        player.yBodyRotO = Mth.rotLerp(rest, lockedYawO, player.yBodyRotO);
    }

    static void restoreRoot(Player player) {
        float[] values = ROOT_RESTORE.remove(player.getUUID());
        if (values != null) { player.yBodyRot = values[0]; player.yBodyRotO = values[1]; }
    }

    static void onMovementInput(MovementInputUpdateEvent event) {
        if (event.getEntity() != Minecraft.getInstance().player || !active(event.getEntity())) return;
        var input = event.getInput();
        input.forwardImpulse = input.leftImpulse = 0;
        input.up = input.down = input.left = input.right = input.jumping = false;
        event.getEntity().setSprinting(false);
    }

    static void tick() {
        ensureWorld();
        if (Minecraft.getInstance().isPaused()) return;
        clock++;
        for (UUID id : new ArrayList<>(STATES.keySet())) {
            Player player = world == null ? null : world.getPlayerByUUID(id);
            State state = player == null ? null : state(player);
            if (state == null) {
                State removed = STATES.remove(id);
                if (removed != null) {
                    removed.clear();
                    StanceFlexClientActions.finishAuthority(id, removed.packet.sequence());
                    StanceClientActions.discardVisual(id);
                    ENDED.merge(id, removed.packet.sequence(), Math::max);
                }
                continue;
            }
            state.motes.removeIf(particle -> !particle.isAlive());
            double seconds = elapsed(id, true, 0);
            if (!Double.isFinite(seconds)) continue;
            double from = Math.max(StanceTimeline.REAL_SWEEP_START_SECONDS, Math.max(seconds - .05, state.lastSweep));
            double end = Math.min(seconds, StanceTimeline.REAL_SWEEP_END_SECONDS);
            state.lastSweep = seconds;
        }
    }

    static void clear() {
        for (State state : STATES.values()) state.clear();
        if (world != null) for (UUID id : new ArrayList<>(ROOT_RESTORE.keySet())) {
            Player player = world.getPlayerByUUID(id); if (player != null) restoreRoot(player);
        }
        STATES.clear(); ENDED.clear(); ACTORS.clear(); ROOT_RESTORE.clear();
        StanceCameraEffect.clear();
    }

    private static final class State {
        final int entityId, slot;
        final Object item;
        final HumanoidArm arm;
        final List<Particle> motes = new ArrayList<>();
        StanceNetwork.Status packet;
        long received, releaseStart, aimRevision;
        float baseYaw;
        boolean mirrored;
        double lastSweep;
        State(Player player) {
            entityId = player.getId(); slot = player.getInventory().selected;
            item = player.getMainHandItem().getItem(); arm = player.getMainArm();
        }
        void clear() { for (Particle mote : motes) mote.remove(); motes.clear(); }
    }
}
