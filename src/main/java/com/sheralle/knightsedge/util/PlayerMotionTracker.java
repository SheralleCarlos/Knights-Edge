package com.sheralle.knightsedge.util;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/** Tracks 3-axis carrier/player displacement across server ticks, solving xo==x and grounded gravity traps. */
public final class PlayerMotionTracker {
    private static final double EPSILON = 1.0E-6D;
    // Ignore instantaneous teleports (ender pearl, chorus fruit, /tp) while preserving fast elytra dives (< 6 b/t).
    private static final double MAX_VALID_SPEED_SQ = 36.0D;

    private final int historyTicks;
    private final Map<UUID, Deque<MotionSample>> samplesByPlayer = new HashMap<>();

    public PlayerMotionTracker(int historyTicks) {
        this.historyTicks = historyTicks;
    }

    public void record(Player player, long gameTime) {
        Entity carrier = player.isPassenger() ? player.getRootVehicle() : player;
        int carrierId = carrier.getId();
        Vec3 pos = carrier.position();
        Vec3 directMotion = SpearCombatMath.computeMotion3D(player);
        recordSample(player.getUUID(), carrierId, gameTime, pos, directMotion);
    }

    public void recordSample(UUID playerId, int carrierId, long gameTime, Vec3 position, Vec3 directMotion) {
        Deque<MotionSample> samples = samplesByPlayer.computeIfAbsent(playerId, ignored -> new ArrayDeque<>());
        MotionSample latest = samples.peekLast();
        if (latest != null && latest.carrierId() != carrierId) {
            samples.clear();
            latest = null;
        }
        Vec3 derivedMotion = SpearCombatMath.isFinite(directMotion) ? directMotion : Vec3.ZERO;
        if (latest != null && gameTime > latest.gameTime() && SpearCombatMath.isFinite(position)) {
            long elapsed = Math.max(1L, gameTime - latest.gameTime());
            if (elapsed <= historyTicks) {
                Vec3 displacement = position.subtract(latest.position()).scale(1.0D / elapsed);
                if (displacement.lengthSqr() <= MAX_VALID_SPEED_SQ && displacement.lengthSqr() > derivedMotion.lengthSqr()) {
                    derivedMotion = displacement;
                }
            }
        }
        samples.addLast(new MotionSample(gameTime, carrierId, position, derivedMotion));
        while (samples.size() > historyTicks) {
            samples.removeFirst();
        }
    }

    public Vec3 getBestRecentMotion(Player player, long currentTick) {
        Entity carrier = player.isPassenger() ? player.getRootVehicle() : player;
        Vec3 currentMotion = SpearCombatMath.computeMotion3D(player);
        return resolveBestMotion(player.getUUID(), carrier.getId(), currentTick, carrier.position(), currentMotion);
    }

    public Vec3 resolveBestMotion(UUID playerId, int carrierId, long currentTick, Vec3 currentPos, Vec3 currentMotion) {
        Vec3 safeCurrent = SpearCombatMath.isFinite(currentMotion) ? currentMotion : Vec3.ZERO;
        Deque<MotionSample> samples = samplesByPlayer.get(playerId);
        if (samples == null || samples.isEmpty()) {
            return safeCurrent;
        }
        MotionSample latest = samples.peekLast();
        if (latest == null || latest.carrierId() != carrierId) {
            return safeCurrent;
        }

        // Prefer true server displacement since the last recorded tick over stale or gravity-noisy velocity fields.
        if (currentTick > latest.gameTime() && currentTick - latest.gameTime() <= historyTicks
                && SpearCombatMath.isFinite(currentPos)) {
            long elapsed = Math.max(1L, currentTick - latest.gameTime());
            Vec3 liveDelta = currentPos.subtract(latest.position()).scale(1.0D / elapsed);
            if (liveDelta.lengthSqr() > MAX_VALID_SPEED_SQ) {
                return safeCurrent.lengthSqr() <= MAX_VALID_SPEED_SQ ? safeCurrent : Vec3.ZERO;
            }
            if (liveDelta.lengthSqr() > EPSILON) {
                return liveDelta;
            }
            if (safeCurrent.lengthSqr() > EPSILON && safeCurrent.lengthSqr() <= MAX_VALID_SPEED_SQ) {
                return safeCurrent;
            }
            // Packet coalescing guard: reuse immediately adjacent sample (<=2 ticks) before zeroing out.
            if (elapsed <= 2L && latest.motion3D().lengthSqr() > EPSILON) {
                return latest.motion3D();
            }
            return Vec3.ZERO;
        }

        // Same-tick attack (currentTick == latest.gameTime()):
        // Never let airborne resting gravity (-0.0784 Y) or tiny water velocity shadow recorded 3D displacement!
        if (latest.motion3D().lengthSqr() > safeCurrent.lengthSqr() && latest.motion3D().lengthSqr() > EPSILON) {
            return latest.motion3D();
        }
        if (safeCurrent.lengthSqr() > EPSILON && safeCurrent.lengthSqr() <= MAX_VALID_SPEED_SQ) {
            return safeCurrent;
        }
        if (latest.motion3D().lengthSqr() > EPSILON) {
            return latest.motion3D();
        }
        MotionSample previous = getPreviousSample(samples);
        if (previous != null && previous.carrierId() == carrierId && currentTick - latest.gameTime() <= 1L) {
            long elapsedTicks = Math.max(1L, latest.gameTime() - previous.gameTime());
            Vec3 averaged = latest.position().subtract(previous.position()).scale(1.0D / elapsedTicks);
            if (averaged.lengthSqr() > EPSILON) {
                return averaged;
            }
        }
        return Vec3.ZERO;
    }

    public void cleanup(long currentTick) {
        Iterator<Map.Entry<UUID, Deque<MotionSample>>> iterator = samplesByPlayer.entrySet().iterator();
        while (iterator.hasNext()) {
            Deque<MotionSample> samples = iterator.next().getValue();
            while (!samples.isEmpty() && currentTick - samples.peekFirst().gameTime() > historyTicks) {
                samples.removeFirst();
            }
            if (samples.isEmpty()) {
                iterator.remove();
            }
        }
    }

    private static MotionSample getPreviousSample(Deque<MotionSample> samples) {
        Iterator<MotionSample> descendingIterator = samples.descendingIterator();
        if (!descendingIterator.hasNext()) {
            return null;
        }
        descendingIterator.next();
        return descendingIterator.hasNext() ? descendingIterator.next() : null;
    }

    private record MotionSample(long gameTime, int carrierId, Vec3 position, Vec3 motion3D) {
    }
}
