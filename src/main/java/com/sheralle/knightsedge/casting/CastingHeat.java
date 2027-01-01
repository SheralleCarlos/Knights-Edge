package com.sheralle.knightsedge.casting;

import com.sheralle.knightsedge.config.KnightsEdgeConfig;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraftforge.common.ForgeHooks;

/** Server heat/fuel ledger. Registered duration is charged once, never multiplied by height. */
public final class CastingHeat {
    public static final int MAX_TEMPERATURE = 1600;
    public double degrees;
    public int remaining, duration, blowTicks;
    public boolean lava, raised;
    public double raisedTarget;
    public ItemStack burningInput = ItemStack.EMPTY;
    private int oscillation;
    private int holdTicks;
    public int holdTicks(){return holdTicks;}
    private double remainingUnits, lastDebit;
    public double remainingUnits() { return remainingUnits; }
    public double burnRate() { return lastDebit; }
    public long estimatedBurnTicks() { return CastingBurnCurve.estimatedTicks(remainingUnits, degrees, KnightsEdgeConfig.getCastingBurnDomain()); }
    public static int burnTime(ItemStack stack) { return stack.isEmpty() ? 0 : Math.max(0, ForgeHooks.getBurnTime(stack, RecipeType.SMELTING)); }
    public boolean start(ItemStack input) {
        int registered = burnTime(input);
        if (remaining != 0 || registered == 0) return false;
        burningInput = input.copyWithCount(1);
        remaining = duration = registered; remainingUnits = registered; lastDebit = 0;
        lava = input.is(Items.LAVA_BUCKET);raised=false;raisedTarget=0;
        return true;
    }
    /** Promote an already-paid bucket without re-registering duration or replacing active fuel. */
    public boolean startStoredLava(int paidDuration) {
        if(remaining!=0 || paidDuration<=0)return false;
        burningInput=new ItemStack(Items.LAVA_BUCKET);remaining=duration=paidDuration;
        remainingUnits=paidDuration;lastDebit=0;lava=true;raised=false;raisedTarget=0;
        return true;
    }
    public void refreshBlow() { blowTicks = CastingBellowsV009.DURATION; }
    public boolean tick(boolean enabled, boolean structureReady) {
        boolean burning=enabled && structureReady && remainingUnits>0;
        boolean blown=blowTicks>0;if(blowTicks>0)blowTicks--;
        lastDebit=0;
        if(burning){
            lastDebit=Math.min(remainingUnits,CastingBurnCurve.multiplier(degrees,KnightsEdgeConfig.getCastingBurnDomain()));
            remainingUnits=Math.max(0,remainingUnits-lastDebit);remaining=(int)Math.ceil(remainingUnits);
            burning=remainingUnits>0;
        }
        double base=lava?425+wave(oscillation++,25):400;
        if(!burning){
            holdTicks=0;degrees=Math.max(0,degrees-2);raised=false;raisedTarget=0;
        }else if(blown){
            degrees=Math.min(MAX_TEMPERATURE-5,degrees+2.4);raised=true;raisedTarget=Math.max(5,degrees);holdTicks=100;
        }else if(degrees<base){
            degrees=Math.min(base,degrees+2.4);holdTicks=0;raised=false;raisedTarget=0;
        }else if(!raised && holdTicks==0){
            degrees=Math.max(base,degrees-2.4);
        }else if(holdTicks>0){
            holdTicks--;
        }else degrees=Math.max(base,degrees-.4);
        return burning;
    }
    private static double wave(int tick,int amplitude){int phase=Math.floorMod(tick,amplitude*4);return phase<=amplitude*2?-amplitude+phase:amplitude*3-phase;}
    public int displayFuel() { return duration <= 0 ? 0 : (int)Math.ceil(1000.0 * remainingUnits / duration); }
    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Version",3); tag.putInt("HoldTicks",holdTicks); tag.putDouble("RemainingUnits",remainingUnits); tag.putDouble("Degrees",degrees); tag.putInt("Remaining",remaining); tag.putInt("Duration",duration); tag.putInt("Blow",blowTicks);
        tag.putBoolean("Lava",lava); tag.putBoolean("Raised",raised); tag.putDouble("Target",raisedTarget); tag.putInt("Oscillation",oscillation);
        tag.put("BurningInput",burningInput.save(new CompoundTag()));
        return tag;
    }
    public boolean load(CompoundTag tag) {
        if (!tag.contains("Version",3) || (tag.getInt("Version") < 1 || tag.getInt("Version") > 3) || !tag.contains("Degrees",6) || !tag.contains("Target",6)) return false;
        for (String key : java.util.List.of("Remaining","Duration","Blow","Oscillation")) if (!tag.contains(key,3)) return false;
        for (String key : java.util.List.of("Lava","Raised")) if (!tag.contains(key,1)) return false;
        if (!tag.contains("BurningInput",10)) return false;
        double t = tag.getDouble("Degrees"), target = tag.getDouble("Target"); int left = tag.getInt("Remaining"), total = tag.getInt("Duration"), blow = tag.getInt("Blow");
        ItemStack input = ItemStack.of(tag.getCompound("BurningInput"));
        double units = tag.getInt("Version") == 1 ? left : tag.getDouble("RemainingUnits");
        if (tag.getInt("Version") >= 2 && !tag.contains("RemainingUnits",6)
            || !Double.isFinite(units) || units < 0 || units > total || Math.ceil(units) != left) return false;
        if (!Double.isFinite(t) || t < 0 || t > MAX_TEMPERATURE || !Double.isFinite(target) || target < 0 || target > MAX_TEMPERATURE - 5 || left < 0 || total < 0 || left > total || blow < 0 || blow > (tag.getInt("Version")>=3?CastingBellowsV009.DURATION:60) || left > 0 && (input.isEmpty() || input.getCount() != 1) || tag.getBoolean("Lava") != input.is(Items.LAVA_BUCKET)) return false;
        if(tag.getInt("Version")>=3 && (!tag.contains("HoldTicks",3)||tag.getInt("HoldTicks")<0||tag.getInt("HoldTicks")>100))return false;
        holdTicks=tag.getInt("Version")>=3?tag.getInt("HoldTicks"):0;
        degrees=t; raisedTarget=target; remaining=left; remainingUnits=units; lastDebit=0; duration=total;
        blowTicks=tag.getInt("Version")>=3?blow:Math.min(blow,CastingBellowsV009.DURATION);
        lava=tag.getBoolean("Lava"); raised=tag.getBoolean("Raised"); oscillation=tag.getInt("Oscillation"); burningInput=input;
        return true;
    }
    public void loadLegacy(int temperature, int remainingMilliBuckets) {
        holdTicks=0;blowTicks=oscillation=0;raised=false;raisedTarget=0;
        degrees = temperature; remaining = remainingMilliBuckets; remainingUnits = remainingMilliBuckets; lastDebit = 0;
        duration = remainingMilliBuckets > 0 ? 1000 : 0; lava = remainingMilliBuckets > 0;
        burningInput = lava ? new ItemStack(Items.LAVA_BUCKET) : ItemStack.EMPTY;
        // Legacy paid remaining fuel is not expanded into fresh registered bucket duration.
    }
}
