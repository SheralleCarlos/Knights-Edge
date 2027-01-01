package com.sheralle.knightsedge.casting;

import java.util.Objects;
import java.util.function.ToIntFunction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** One paid receiver: new200mB casts, or an explicitly preserved legacy100mB obligation. */
public final class CastingMoldCastingV009 {
    private final CastingReservoirV009 liquid = new CastingReservoirV009(200);
    private ItemStack mold = ItemStack.EMPTY, pending = ItemStack.EMPTY, ready = ItemStack.EMPTY;
    private ResourceLocation pinnedMold, pinnedRecipe, legacyContent;
    private CastingReservoirV009.Identity castIdentity;
    private boolean legacy;
    private int legacyAmount, progress;
    private long lastTick = Long.MIN_VALUE, fullReceiptTick = Long.MIN_VALUE, lastReceiptTick = Long.MIN_VALUE;

    public boolean installMold(ItemStack held, boolean creative) {
        if (!mold.isEmpty() || amount() != 0 || !ready.isEmpty() || CastingMoldItem.type(held) == null) return false;
        mold = held.copyWithCount(1); if (!creative) held.shrink(1); return true;
    }
    public ItemStack mold() { return mold.copy(); }
    public ItemStack ready() { return ready.copy(); }
    public ItemStack pending() { return pending.copy(); }
    public int progress() { return progress; }
    public int amount() { return legacy ? legacyAmount : liquid.snapshot().amount(); }
    public int requiredAmount() { return legacy ? 100 : 200; }
    public boolean legacy() { return legacy; }
    public ResourceLocation content() { return legacy ? legacyContent : castIdentity == null ? null : castIdentity.content(); }
    public ResourceLocation pinnedRecipe() { return pinnedRecipe; }
    public ResourceLocation pinnedMold() { return pinnedMold; }
    public CastingReservoirV009.Snapshot liquid() { return liquid.snapshot(); }
    public CastingReservoirV009.Identity castIdentity() { return castIdentity; }
    public ItemStack takeMold() {
        if (amount() != 0 || !ready.isEmpty()) return ItemStack.EMPTY;
        ItemStack taken = mold; mold = ItemStack.EMPTY; return taken;
    }
    public ItemStack takeReady() { return takeReady(Integer.MAX_VALUE); }
    public ItemStack takeReady(int count) {
        ItemStack taken = count < 1 ? ItemStack.EMPTY : ready.split(count);
        if (!taken.isEmpty() && ready.isEmpty() && amount() == 0) {
            castIdentity = null; pinnedMold = pinnedRecipe = legacyContent = null; legacy = false; progress = 0;
        }
        return taken;
    }
    public int receiveFrom(Level level, CastingProcessV009 source, boolean formed, boolean actualRoute, long tick) {
        return source == null ? 0 : receive(level, source.outputIdentity(), target -> source.transferTo(target,formed,actualRoute,tick),tick);
    }
    /** Legacy source adapter still debits its one original ledger in the calling owner. */
    public int receiveFrom(Level level, CastingReservoirV009 source, long tick) {
        return source == null ? 0 : receive(level,source.snapshot().identity(),target -> source.transferTo(target,tick),tick);
    }
    private int receive(Level level, CastingReservoirV009.Identity incoming,
            ToIntFunction<CastingReservoirV009> transfer, long tick) {
        if (level == null || level.isClientSide || tick != level.getGameTime() || tick == lastReceiptTick
            || incoming == null || !ready.isEmpty() || amount() == requiredAmount()) return 0;
        ResourceLocation type = CastingMoldItem.type(mold);
        if (type == null) return 0;
        if (legacy) {
            if (!type.equals(pinnedMold) || !incoming.content().equals(legacyContent)) return 0;
            // This local adapter represents already paid legacy volume, not another entitlement.
            // Its identity is presentation only; legacy liquid can never be refunded as raw.
            CastingReservoirV009 adapter = new CastingReservoirV009(100);
            if (legacyAmount > 0 && !adapter.accept(incoming,legacyAmount)) return 0;
            int moved = transfer.applyAsInt(adapter);
            if (moved == 0) return 0;
            legacyAmount = adapter.snapshot().amount(); castIdentity = incoming; lastReceiptTick = tick;
            if (legacyAmount == 100) fullReceiptTick = tick;
            return moved;
        }
        CastingRecipe recipe = null;
        if (amount() == 0) {
            recipe = CastingRecipe.unique(level,CastingRecipe.Operation.POUR,
                r -> r.content.equals(incoming.content()) && r.moldType.equals(type));
            if (recipe == null || recipe.amount != 200 || recipe.coolingTicks != 60 || recipe.output().getCount() != 1) return 0;
        } else if (!type.equals(pinnedMold) || castIdentity == null || !castIdentity.matches(incoming)) return 0;
        int moved = transfer.applyAsInt(liquid);
        if (moved == 0) return 0;
        if (recipe != null) {
            pending = AlloyReinforcement.castingOutput(recipe, mold); pinnedRecipe = recipe.getId(); pinnedMold = type;
            castIdentity = incoming; progress = 0;
        }
        lastReceiptTick = tick;
        if (amount() == 200) fullReceiptTick = tick;
        return moved;
    }
    public void tick(long tick) {
        if (tick == lastTick) return;
        lastTick = tick;
        if (amount() != requiredAmount() || tick <= fullReceiptTick || !ready.isEmpty()) return;
        if (pending.isEmpty() || !Objects.equals(CastingMoldItem.type(mold),pinnedMold))
            throw new IllegalStateException("Paid mold/output identity changed");
        if (progress < 60) progress++;
        if (progress == 60) {
            if (legacy) legacyAmount = 0;
            else if (liquid.takeExact(200) == null) throw new IllegalStateException("Paid cast volume disappeared");
            ready = pending; pending = ItemStack.EMPTY; progress = 0;
        }
    }
    public static CastingMoldCastingV009 fromLegacy(ItemStack mold,ItemStack output,int amount,int progress,
            String content,String recipe,ItemStack pending,long lastReceipt,long fullReceipt) {
        CastingMoldCastingV009 next = new CastingMoldCastingV009();
        next.mold = mold.copy(); next.ready = output.copy(); next.pending = pending.copy();
        next.legacy = amount > 0 || !output.isEmpty(); next.legacyAmount = amount; next.progress = progress;
        next.legacyContent = content.isEmpty()?null:checkedId(content); next.pinnedRecipe = recipe.isEmpty()?null:checkedId(recipe);
        next.pinnedMold = amount > 0 ? CastingMoldItem.type(mold) : null;
        next.lastReceiptTick = lastReceipt; next.fullReceiptTick = fullReceipt;
        if (!next.legacy) { next.legacyContent = next.pinnedRecipe = null; }
        return load(next.save());
    }
    public CompoundTag save() {
        CompoundTag tag = new CompoundTag(); tag.putInt("Version",2); tag.put("Liquid",liquid.save());
        tag.put("Mold",mold.save(new CompoundTag())); tag.put("Pending",pending.save(new CompoundTag()));
        tag.put("Ready",ready.save(new CompoundTag())); tag.putInt("Progress",progress);
        tag.putLong("LastTick",lastTick); tag.putLong("FullReceiptTick",fullReceiptTick); tag.putLong("LastReceiptTick",lastReceiptTick);
        tag.putBoolean("Legacy100",legacy); tag.putInt("LegacyAmount",legacyAmount);
        if (legacyContent != null) tag.putString("LegacyContent",legacyContent.toString());
        if (pinnedMold != null) tag.putString("PinnedMold",pinnedMold.toString());
        if (pinnedRecipe != null) tag.putString("PinnedRecipe",pinnedRecipe.toString());
        if (castIdentity != null) tag.put("CastIdentity",castIdentity.save());
        return tag;
    }
    private static ResourceLocation checkedId(String value) {
        ResourceLocation id=value.isEmpty()?null:ResourceLocation.tryParse(value);
        if(id==null || id.getPath().isEmpty())throw new IllegalArgumentException("Invalid receiver resource identity");
        return id;
    }
    static ResourceLocation optionalId(CompoundTag tag,String key) {
        if(!tag.contains(key))return null;
        if(!tag.contains(key,8))throw new IllegalArgumentException("Invalid receiver identity type");
        return checkedId(tag.getString(key));
    }
    /** Only this canonical idle writer state was always rejected by the old absent-ID parser. */
    static boolean recoverableIdle(CompoundTag raw,CastingMoldCastingV009 parsed) {
        return raw.contains("Version",3) && raw.getInt("Version")==2
            && !raw.contains("LegacyContent") && !raw.contains("PinnedMold") && !raw.contains("PinnedRecipe")
            && !parsed.legacy && parsed.amount()==0 && parsed.progress==0 && parsed.pending.isEmpty()
            && parsed.ready.isEmpty() && parsed.castIdentity==null && raw.equals(parsed.save());
    }
    private static ItemStack storedStack(CompoundTag tag) {
        if(tag.contains("id") && !tag.contains("id",8) || tag.contains("Count") && !tag.contains("Count",1)
            || tag.contains("tag") && !tag.contains("tag",10) || tag.contains("ForgeCaps") && !tag.contains("ForgeCaps",10))
            throw new IllegalArgumentException("Invalid receiver item encoding");
        ItemStack stack=ItemStack.of(tag);
        if(stack.isEmpty() && (tag.getByte("Count")!=0 || tag.contains("id") && !tag.getString("id").equals("minecraft:air")))
            throw new IllegalArgumentException("Unresolved receiver paid item");
        return stack;
    }
    public static CastingMoldCastingV009 load(CompoundTag tag) {
        if (!tag.contains("Version",3) || (tag.getInt("Version") != 1 && tag.getInt("Version") != 2)
            || !tag.contains("Liquid",10) || !tag.contains("Mold",10) || !tag.contains("Pending",10)
            || !tag.contains("Ready",10) || !tag.contains("Progress",3) || !tag.contains("LastTick",4)
            || !tag.contains("FullReceiptTick",4)) throw new IllegalArgumentException("Incomplete mold receiver payload");
        CompoundTag liquidTag=tag.getCompound("Liquid");
        if(liquidTag.contains("Identity") && !liquidTag.contains("Identity",10))throw new IllegalArgumentException("Invalid liquid identity type");
        CastingMoldCastingV009 next = new CastingMoldCastingV009(); next.liquid.load(liquidTag);
        next.mold = storedStack(tag.getCompound("Mold")); next.pending = storedStack(tag.getCompound("Pending"));
        next.ready = storedStack(tag.getCompound("Ready")); next.progress = tag.getInt("Progress");
        next.pinnedMold = optionalId(tag,"PinnedMold");
        next.pinnedRecipe = optionalId(tag,"PinnedRecipe");
        if(tag.contains("CastIdentity") && !tag.contains("CastIdentity",10))throw new IllegalArgumentException("Invalid cast identity type");
        next.castIdentity = tag.contains("CastIdentity",10) ? CastingReservoirV009.Identity.load(tag.getCompound("CastIdentity")) : null;
        next.lastTick = tag.getLong("LastTick"); next.fullReceiptTick = tag.getLong("FullReceiptTick");
        if (tag.getInt("Version") == 2) {
            if (!tag.contains("Legacy100",1) || !tag.contains("LegacyAmount",3) || !tag.contains("LastReceiptTick",4))
                throw new IllegalArgumentException("Incomplete receiver migration fields");
            next.legacy = tag.getBoolean("Legacy100"); next.legacyAmount = tag.getInt("LegacyAmount");
            next.legacyContent = optionalId(tag,"LegacyContent");
            next.lastReceiptTick = tag.getLong("LastReceiptTick");
        }
        if (next.progress < 0 || next.progress > (next.legacy ? 60 : 59)
            || next.liquid.snapshot().phase() != CastingReservoirV009.Phase.LIQUID
            || !next.mold.isEmpty() && (next.mold.getCount() != 1 || CastingMoldItem.type(next.mold) == null)
            || !next.pending.isEmpty() && next.pending.getCount() != 1
            || !next.ready.isEmpty() && next.ready.getCount() > next.ready.getMaxStackSize())
            throw new IllegalArgumentException("Invalid mold inventory/progress");
        if (next.legacy) {
            if (next.liquid.snapshot().amount() != 0 || next.legacyAmount < 0 || next.legacyAmount > 100
                || next.legacyAmount < 100 && next.progress != 0
                || next.legacyAmount > 0 && (next.legacyContent == null || CastingVisualState.material(next.legacyContent.toString()) == 0
                    || next.pinnedRecipe == null || next.pending.isEmpty() || next.pinnedMold == null
                    || !Objects.equals(CastingMoldItem.type(next.mold),next.pinnedMold))
                || next.legacyAmount == 0 && (!next.pending.isEmpty() || next.ready.isEmpty()))
                throw new IllegalArgumentException("Invalid legacy paid cast");
        } else {
            int amount = next.liquid.snapshot().amount(); boolean occupied = amount > 0 || !next.ready.isEmpty();
            if (next.legacyAmount != 0 || next.legacyContent != null || amount < 200 && next.progress != 0
                || occupied && (next.pinnedMold == null || next.pinnedRecipe == null || next.castIdentity == null
                    || !Objects.equals(CastingMoldItem.type(next.mold),next.pinnedMold))
                || amount > 0 && (next.pending.getCount() != 1 || !next.ready.isEmpty() || !next.castIdentity.matches(next.liquid.snapshot().identity()))
                || !next.ready.isEmpty() && (next.ready.getCount() != 1 || !next.pending.isEmpty() || amount != 0)
                || !occupied && (!next.pending.isEmpty() || next.castIdentity != null || next.pinnedMold != null || next.pinnedRecipe != null))
                throw new IllegalArgumentException("Invalid mold paid entitlement");
        }
        return next;
    }
}
