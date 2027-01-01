package com.sheralle.knightsedge.enchantment;

import com.sheralle.knightsedge.item.GeItem;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentCategory;

/** Ge-exclusive active combat skill enchantment: Riding Surge (mounted / elytra sweeping arc slash). */
public final class RidingSurgeEnchantment extends Enchantment {
    public static final EnchantmentCategory GE_ONLY = EnchantmentCategory.create(
            "knights_edge_ge_riding_surge", item -> item instanceof GeItem);

    public RidingSurgeEnchantment() {
        super(Rarity.RARE, GE_ONLY, new EquipmentSlot[]{EquipmentSlot.MAINHAND});
    }

    @Override
    public int getMaxLevel() {
        return 3;
    }

    @Override
    public int getMinCost(int level) {
        return 12 + (level - 1) * 9;
    }

    @Override
    public int getMaxCost(int level) {
        return getMinCost(level) + 22;
    }

    @Override
    public boolean canEnchant(ItemStack stack) {
        return stack.getItem() instanceof GeItem;
    }

    @Override
    public boolean canApplyAtEnchantingTable(ItemStack stack) {
        return canEnchant(stack);
    }
}
