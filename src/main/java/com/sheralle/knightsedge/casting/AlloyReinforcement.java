package com.sheralle.knightsedge.casting;

import com.sheralle.knightsedge.registry.ModItems;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** One marker, applied once per cast weapon head; never changes registered/base item values. */
public final class AlloyReinforcement {
    public static final String FLAG = "KnightsEdgeAlloyReinforced";
    public static final double DAMAGE_MULTIPLIER = 1.2D;
    public static final int DURABILITY_NUMERATOR = 7, DURABILITY_DENOMINATOR = 5;

    private AlloyReinforcement() {}

    public static boolean hasFlag(ItemStack stack) {
        return !stack.isEmpty() && stack.hasTag() && stack.getTag().contains(FLAG, Tag.TAG_BYTE)
                && stack.getTag().getBoolean(FLAG);
    }

    public static boolean isReinforcedMold(ItemStack stack) {
        return CastingRegistry.id("spearhead").equals(CastingMoldItem.type(stack)) && hasFlag(stack);
    }

    public static boolean isReinforcedSpear(ItemStack stack) {
        return (stack.is(ModItems.NETHERITE_SPEAR.get()) || stack.is(ModItems.NETHERITE_GE.get())) && hasFlag(stack);
    }

    public static boolean isReinforcedGeMold(ItemStack stack) {
        return CastingRegistry.id("gehead").equals(CastingMoldItem.type(stack)) && hasFlag(stack);
    }

    public static double attackDamage(double base, boolean reinforced) {
        return reinforced ? base * DAMAGE_MULTIPLIER : base;
    }

    /** Explicit floor of exact rational x1.4, without floating-point truncation artifacts. */
    public static int maxDurability(int base, boolean reinforced) {
        return reinforced ? (int) Math.min(Integer.MAX_VALUE,
                (long) base * DURABILITY_NUMERATOR / DURABILITY_DENOMINATOR) : base;
    }

    /** Called only when the first paid liquid quantum commits, never at cooling completion. */
    public static ItemStack castingOutput(CastingRecipe recipe, ItemStack mold) {
        ItemStack output = recipe.output();
        if (recipe.operation == CastingRecipe.Operation.POUR
                && recipe.content.equals(CastingRegistry.id("netherite"))
                && recipe.moldType.equals(CastingRegistry.id("spearhead"))
                && output.is(CastingRegistry.HEADS.get("netherite").get())) {
            if (isReinforcedMold(mold)) output.getOrCreateTag().putBoolean(FLAG, true);
            else if (output.hasTag()) output.getTag().remove(FLAG);
        } else if (recipe.operation == CastingRecipe.Operation.POUR
                && recipe.content.equals(CastingRegistry.id("netherite"))
                && recipe.moldType.equals(CastingRegistry.id("gehead"))
                && output.is(CastingRegistry.GE_HEADS.get("netherite").get())) {
            if (isReinforcedGeMold(mold)) output.getOrCreateTag().putBoolean(FLAG, true);
            else if (output.hasTag()) output.getTag().remove(FLAG);
        }
        return output;
    }
}
