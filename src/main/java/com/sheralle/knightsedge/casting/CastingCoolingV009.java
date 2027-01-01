package com.sheralle.knightsedge.casting;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;

/** Cooler ledger: one actual raw item per100mB, blocked until its output is removed. */
public final class CastingCoolingV009 {
    public static final int COOLING_TICKS = 60;
    private final CastingReservoirV009 liquid = new CastingReservoirV009(100);
    private ItemStack output = ItemStack.EMPTY;
    private int progress;
    private long lastCoolingTick = Long.MIN_VALUE, fullReceiptTick = Long.MIN_VALUE;

    public int receiveFrom(CastingReservoirV009 source, long serverTick) { return receiveFrom(source,serverTick,CastingReservoirV009.QUANTUM); }
    public int receiveFrom(CastingReservoirV009 source, long serverTick,int limit) {
        if (!output.isEmpty()) return 0;
        int moved = source == null ? 0 : source.transferTo(liquid, serverTick,limit);
        if (moved > 0 && liquid.snapshot().amount() == 100) fullReceiptTick = serverTick;
        return moved;
    }
    public void tick(long serverTick) {
        if (lastCoolingTick == serverTick) return;
        lastCoolingTick = serverTick;
        if (!output.isEmpty() || liquid.snapshot().amount() != 100 || serverTick <= fullReceiptTick) return;
        if (++progress == COOLING_TICKS) {
            CastingReservoirV009.Identity paid = liquid.takeExact(100);
            if (paid == null) throw new IllegalStateException("Cooler lost paid liquid");
            output = paid.raw(); progress = 0;
        }
    }
    public ItemStack output() { return output.copy(); }
    public int progress() { return progress; }
    public CastingReservoirV009.Snapshot liquid() { return liquid.snapshot(); }
    public ItemStack takeOutput() {
        ItemStack taken = output; output = ItemStack.EMPTY; return taken;
    }
    public CompoundTag save() {
        CompoundTag tag = new CompoundTag(); tag.putInt("Version", 1); tag.put("Liquid", liquid.save());
        tag.putInt("Progress", progress); tag.putLong("LastCoolingTick", lastCoolingTick); tag.putLong("FullReceiptTick", fullReceiptTick);
        if (!output.isEmpty()) tag.put("Output", output.save(new CompoundTag()));
        return tag;
    }
    public void load(CompoundTag tag) {
        if (!tag.contains("Version", 3) || tag.getInt("Version") != 1 || !tag.contains("Liquid", 10)
            || !tag.contains("Progress", 3) || !tag.contains("LastCoolingTick", 4) || !tag.contains("FullReceiptTick", 4))
            throw new IllegalArgumentException("Invalid cooler payload");
        CastingReservoirV009 checked = new CastingReservoirV009(100); checked.load(tag.getCompound("Liquid"));
        ItemStack item = tag.contains("Output", 10) ? ItemStack.of(tag.getCompound("Output")) : ItemStack.EMPTY;
        int ticks = tag.getInt("Progress");
        if (ticks < 0 || ticks >= COOLING_TICKS || !item.isEmpty() && (item.getCount() != 1 || checked.snapshot().amount() != 0 || ticks != 0)
            || checked.snapshot().phase() != CastingReservoirV009.Phase.LIQUID
            || ticks != 0 && checked.snapshot().amount() != 100
            || tag.contains("Output") && item.isEmpty())
            throw new IllegalArgumentException("Invalid cooler entitlement");
        liquid.load(tag.getCompound("Liquid")); output = item; progress = ticks;
        lastCoolingTick = tag.getLong("LastCoolingTick"); fullReceiptTick = tag.getLong("FullReceiptTick");
    }
}
