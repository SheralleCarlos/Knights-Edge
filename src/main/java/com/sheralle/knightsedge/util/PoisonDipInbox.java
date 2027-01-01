package com.sheralle.knightsedge.util;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Bounded, pure receive ledger. Generation is NOT the per-snapshot message sequence. */
public final class PoisonDipInbox {
    public static final int MAX_OWNERS = 256;
    public static final int TIMEOUT_TICKS = 30;
    public enum Result { REJECT, ACTIVE, TERMINAL }
    public record Message(UUID stream, UUID owner, UUID custody, long generation, long messageSequence,
                          long startTick, long serverTick, boolean active, long anchor, int direction) { }
    private final Map<UUID, Entry> owners = new LinkedHashMap<>();
    private UUID stream;
    private long maximumMessage;
    private long retiredMessageFloor;
    private long retiredGenerationFloor;

    /** A new physical connection cannot inherit the former connection's stream or clock. */
    public void resetConnection() {
        owners.clear(); stream = null; maximumMessage = retiredMessageFloor = retiredGenerationFloor = 0;
    }
    /** Clear world presentation, but fence every already-seen message on the same connection. */
    public void resetWorld() {
        owners.clear(); retiredMessageFloor = Math.max(retiredMessageFloor, maximumMessage);
        retiredGenerationFloor = 0; // A new world may legitimately observe an older live custody via a NEW message.
    }
    public Result accept(Message message, long clock) {
        if (message == null || message.stream == null || message.owner == null || message.custody == null
                || message.generation <= 0 || message.messageSequence <= 0 || message.startTick < 0
                || message.serverTick < message.startTick || message.direction < 0 || message.direction >= 4 || clock < 0)
            return Result.REJECT;
        if (stream != null && !stream.equals(message.stream)) return Result.REJECT;
        Entry old = owners.get(message.owner);
        if (old == null && (message.messageSequence <= retiredMessageFloor
                || message.generation <= retiredGenerationFloor)) return Result.REJECT;
        if (old != null) {
            old.expire(clock);
            if (message.generation < old.message.generation
                    || message.messageSequence <= old.message.messageSequence) return Result.REJECT;
            if (message.generation == old.message.generation) {
                if (!message.custody.equals(old.message.custody) || message.startTick != old.message.startTick
                        || message.anchor != old.message.anchor || message.direction != old.message.direction
                        || message.serverTick < old.message.serverTick || old.terminal && message.active)
                    return Result.REJECT;
            } else if (message.custody.equals(old.message.custody)
                    || message.serverTick < old.message.serverTick) return Result.REJECT;
        }
        if (stream == null) stream = message.stream;
        maximumMessage = Math.max(maximumMessage, message.messageSequence);
        double elapsed = message.serverTick - message.startTick;
        if (old != null && message.generation == old.message.generation)
            elapsed = Math.max(elapsed, old.elapsed(clock, 0));
        boolean terminal = !message.active || elapsed >= PoisonDipTimeline.DURATION_TICKS;
        if (old == null && owners.size() >= MAX_OWNERS) evict();
        owners.put(message.owner, new Entry(message, clock, elapsed, terminal));
        return terminal ? Result.TERMINAL : Result.ACTIVE;
    }
    private void evict() {
        UUID victim = null;
        for (var entry : owners.entrySet()) if (entry.getValue().terminal) { victim = entry.getKey(); break; }
        if (victim == null) victim = owners.keySet().iterator().next();
        Entry removed = owners.remove(victim);
        // Under capacity pressure fail closed for forgotten generations, including newer
        // heartbeats of a locally timed-out custody. Never forget a tombstone and revive it.
        // Tracked live owners continue normally; new operations have a newer global generation.
        retiredGenerationFloor = Math.max(retiredGenerationFloor, removed.message.generation);
        retiredMessageFloor = Math.max(retiredMessageFloor, maximumMessage);
    }
    public boolean active(UUID owner, UUID custody, long clock) {
        Entry entry = owners.get(owner);
        if (entry == null || !entry.message.custody.equals(custody)) return false;
        entry.expire(clock);
        return !entry.terminal;
    }
    public double elapsed(UUID owner, UUID custody, long clock, float partial) {
        Entry entry = owners.get(owner);
        if (entry == null || !entry.message.custody.equals(custody)) return Double.NaN;
        return entry.elapsed(clock, partial);
    }
    public void expire(long clock) { for (Entry entry : owners.values()) entry.expire(clock); }
    public int ownerCount() { return owners.size(); }
    public long replayFloor() { return retiredMessageFloor; }
    public long maximumMessage() { return maximumMessage; }

    private static final class Entry {
        final Message message;
        final long received;
        final double elapsedAnchor;
        boolean terminal;
        Entry(Message message, long received, double elapsedAnchor, boolean terminal) {
            this.message = message; this.received = received; this.elapsedAnchor = elapsedAnchor; this.terminal = terminal;
        }
        double elapsed(long clock, float partial) {
            return elapsedAnchor + Math.max(0, clock - received) + Math.max(0, partial);
        }
        void expire(long clock) {
            if (clock - received > TIMEOUT_TICKS || elapsed(clock, 0) >= PoisonDipTimeline.DURATION_TICKS)
                terminal = true;
        }
    }
}
