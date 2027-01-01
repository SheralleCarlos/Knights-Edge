package com.sheralle.knightsedge.casting;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Exclusive paid-volume ledger; no fluid capability, pipe storage or capacity-derived refunds. */
public final class CastingReservoirV009 {
    public static final int QUANTUM = 20, RAW_AMOUNT = 100, CAST_AMOUNT = 200;
    public static final int SOLIDIFY_TICKS = 600, REMELT_TICKS = 100, MAX_MELTING_POINT = 3000;
    public static final double FLUX_REDUCTION_RATIO = .50;
    public enum Phase { LIQUID, SOLID }
    public static final class Identity {
        private final ResourceLocation content;
        private final ItemStack raw;
        private final int threshold;
        public Identity(ResourceLocation content, ItemStack raw, int threshold) {
            if (content == null || raw == null || raw.isEmpty() || raw.getCount() != 1
                || naturalTemperature(content) < 0
                || threshold != naturalTemperature(content) && !fluxThreshold(content, threshold))
                throw new IllegalArgumentException("Invalid casting identity");
            this.content = content; this.raw = raw.copy(); this.threshold = threshold;
        }
        public ResourceLocation content() { return content; }
        public ItemStack raw() { return raw.copy(); }
        public int threshold() { return threshold; }
        public boolean matches(Identity other) {
            return other != null && content.equals(other.content) && ItemStack.isSameItemSameTags(raw, other.raw);
        }
        public Identity merge(Identity other) {
            if (!matches(other)) throw new IllegalArgumentException("Different casting materials");
            return threshold >= other.threshold ? this : other;
        }
        public CompoundTag save() {
            CompoundTag tag = new CompoundTag(); tag.putString("Content", content.toString());
            tag.put("ActualRaw", raw.save(new CompoundTag())); tag.putInt("Threshold", threshold); return tag;
        }
        public static Identity load(CompoundTag tag) {
            if (!tag.contains("Content", 8) || !tag.contains("ActualRaw", 10) || !tag.contains("Threshold", 3))
                throw new IllegalArgumentException("Missing casting identity fields");
            return new Identity(ResourceLocation.tryParse(tag.getString("Content")),
                ItemStack.of(tag.getCompound("ActualRaw")), tag.getInt("Threshold"));
        }
        public static int naturalTemperature(ResourceLocation content) {
            if (content == null || !content.getNamespace().equals("knights_edge")) return -1;
            return switch (content.getPath()) { case "wooden" -> 300; case "stone" -> 1000; case "iron" -> 1500;
                case "diamond" -> 2400; case "netherite" -> 3000; default -> -1; };
        }
        public static int fluxTemperature(ResourceLocation content) {
            int base = naturalTemperature(content);
            return base < 0 ? -1 : (int)(base * (1 - FLUX_REDUCTION_RATIO));
        }
        public static boolean fluxThreshold(ResourceLocation content, int threshold) {
            int current = fluxTemperature(content);
            if (current < 0) return false;
            // Only persisted pre-percentage paid identities may retain these old prices.
            int legacy = switch (content.getPath()) { case "wooden" -> 200; case "iron" -> 900; default -> current; };
            return threshold == current || threshold == legacy;
        }
    }
    public record Snapshot(int amount, int capacity, Phase phase, int coldTicks, int remeltTicks, Identity identity) {}
    private int capacity;
    private int amount, coldTicks, remeltTicks;
    private Phase phase = Phase.LIQUID;
    private Identity identity;
    private long lastSentTick = Long.MIN_VALUE, lastReceivedTick = Long.MIN_VALUE;

    public CastingReservoirV009(int capacity) {
        if (capacity < 100 || capacity > 600 || capacity % 100 != 0)
            throw new IllegalArgumentException("Invalid reservoir capacity");
        this.capacity = capacity;
    }
    public Snapshot snapshot() { return new Snapshot(amount, capacity, phase, coldTicks, remeltTicks, identity); }
    public boolean canAccept(Identity incoming, int units) {
        return incoming != null && units > 0 && units <= capacity - amount
            && phase == Phase.LIQUID && (identity == null || identity.matches(incoming));
    }
    /** Caller must already have reserved/paid input or debited the exclusive source. */
    public boolean accept(Identity incoming, int units) {
        if (!canAccept(incoming, units)) return false;
        identity = identity == null ? incoming : identity.merge(incoming);
        amount += units; return true;
    }
    public int transferTo(CastingReservoirV009 target, long serverTick) { return transferTo(target,serverTick,QUANTUM); }
    public int transferTo(CastingReservoirV009 target, long serverTick,int limit) {
        if(limit<0 || limit>QUANTUM)throw new IllegalArgumentException("Invalid transfer quantum");
        if (target == null || target == this || phase != Phase.LIQUID || amount == 0
            || serverTick == lastSentTick || serverTick == target.lastReceivedTick) return 0;
        int units = Math.min(limit, Math.min(amount, target.capacity - target.amount));
        if (!target.canAccept(identity, units)) return 0;
        // No callbacks between the two ledger writes. World owner publishes only after this commit.
        target.identity = target.identity == null ? identity : target.identity.merge(identity);
        // Moving cold liquid must not wash either ledger's accumulated freeze time.
        target.coldTicks = Math.max(target.coldTicks, coldTicks);
        target.amount += units; amount -= units;
        lastSentTick = serverTick; target.lastReceivedTick = serverTick;
        if (amount == 0) clearEmpty();
        return units;
    }
    /** Irreversible external debit; uses the same send guard as delivery, never creates a target. */
    int spill(long serverTick,int limit) {
        if(limit<0 || limit>QUANTUM)throw new IllegalArgumentException("Invalid spill quantum");
        if(phase!=Phase.LIQUID || amount==0 || serverTick==lastSentTick)return 0;
        int units=Math.min(limit,amount);if(units==0)return 0;
        amount-=units;lastSentTick=serverTick;if(amount==0)clearEmpty();return units;
    }
    /** Ownership handoff, not pipe flow: preserves phase/timers and never rounds or heats material. */
    public boolean moveOwnedTo(CastingReservoirV009 target, int units) {
        if (target == null || target == this || units <= 0 || units > amount || units > target.capacity - target.amount) return false;
        if (target.amount != 0 && (!identity.matches(target.identity) || phase != target.phase
            || coldTicks != target.coldTicks || remeltTicks != target.remeltTicks)) return false;
        target.identity = target.identity == null ? identity : target.identity.merge(identity);
        target.phase = phase; target.coldTicks = coldTicks; target.remeltTicks = remeltTicks;
        target.amount += units; amount -= units;
        target.lastSentTick = Math.max(lastSentTick, target.lastSentTick);
        target.lastReceivedTick = Math.max(lastReceivedTick, target.lastReceivedTick);
        if (amount == 0) clearEmpty();
        return true;
    }
    public Identity takeExact(int units) {
        if (phase != Phase.LIQUID || units <= 0 || amount < units) return null;
        Identity paid = identity; amount -= units;
        if (amount == 0) clearEmpty();
        return paid;
    }
    public void tickTemperature(double degreesC) {
        if (!Double.isFinite(degreesC) || degreesC < 0 || degreesC > CastingHeat.MAX_TEMPERATURE)
            throw new IllegalArgumentException("Invalid actual temperature");
        if (amount == 0) return;
        if (degreesC >= identity.threshold()) {
            coldTicks = 0;
            if (phase == Phase.SOLID && ++remeltTicks == REMELT_TICKS) {
                phase = Phase.LIQUID; remeltTicks = 0;
            }
        } else if (phase == Phase.LIQUID && ++coldTicks == SOLIDIFY_TICKS) {
            phase = Phase.SOLID; remeltTicks = 0;
        }
    }
    public CompoundTag save() {
        CompoundTag tag = new CompoundTag(); tag.putInt("Version", 1); tag.putInt("Capacity", capacity);
        tag.putInt("Amount", amount); tag.putString("Phase", phase.name());
        tag.putInt("ColdTicks", coldTicks); tag.putInt("RemeltTicks", remeltTicks);
        tag.putLong("LastSentTick", lastSentTick); tag.putLong("LastReceivedTick", lastReceivedTick);
        if (identity != null) tag.put("Identity", identity.save());
        return tag;
    }
    /** Validate into locals first; rejection leaves the existing paid ledger untouched. */
    public void load(CompoundTag tag) {
        for (String key : new String[]{"Version", "Capacity", "Amount", "ColdTicks", "RemeltTicks"})
            if (!tag.contains(key, 3)) throw new IllegalArgumentException("Missing reservoir integer: " + key);
        if (!tag.contains("Phase", 8) || !tag.contains("LastSentTick", 4) || !tag.contains("LastReceivedTick", 4)
            || tag.getInt("Version") != 1 || tag.getInt("Capacity") != capacity)
            throw new IllegalArgumentException("Invalid reservoir version or capacity");
        int units = tag.getInt("Amount"), cold = tag.getInt("ColdTicks"), remelt = tag.getInt("RemeltTicks");
        Phase next = Phase.valueOf(tag.getString("Phase"));
        Identity material = tag.contains("Identity", 10) ? Identity.load(tag.getCompound("Identity")) : null;
        if (units < 0 || units > capacity || cold < 0 || cold > SOLIDIFY_TICKS
            || remelt < 0 || remelt >= REMELT_TICKS || (units == 0) != (material == null)
            || units == 0 && (cold != 0 || remelt != 0 || next != Phase.LIQUID)
            || next == Phase.LIQUID && (cold >= SOLIDIFY_TICKS || remelt != 0))
            throw new IllegalArgumentException("Invalid reservoir paid state");
        amount = units; coldTicks = cold; remeltTicks = remelt; phase = next; identity = material;
        lastSentTick = tag.getLong("LastSentTick"); lastReceivedTick = tag.getLong("LastReceivedTick");
    }
    public boolean resize(int nextCapacity) {
        if (nextCapacity < 100 || nextCapacity > 600 || nextCapacity % 100 != 0 || amount > nextCapacity) return false;
        capacity = nextCapacity; return true;
    }
    /** Dismantling moves exact paid volume and phase, never reconstructing it from capacity. */
    public CastingReservoirV009 detach(int units, int detachedCapacity) {
        if (units < 0 || units > amount || units > detachedCapacity) throw new IllegalArgumentException("Invalid detached volume");
        CastingReservoirV009 detached = new CastingReservoirV009(detachedCapacity);
        if (units != 0) {
            detached.identity = identity; detached.amount = units; detached.phase = phase;
            detached.coldTicks = coldTicks; detached.remeltTicks = remeltTicks;
            detached.lastSentTick = lastSentTick; detached.lastReceivedTick = lastReceivedTick;
            amount -= units; if (amount == 0) clearEmpty();
        }
        return detached;
    }
    private void clearEmpty() { identity = null; phase = Phase.LIQUID; coldTicks = remeltTicks = 0; }
}
