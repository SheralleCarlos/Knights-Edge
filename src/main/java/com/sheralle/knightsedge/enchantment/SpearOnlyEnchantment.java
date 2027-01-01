package com.sheralle.knightsedge.enchantment;

import com.sheralle.knightsedge.item.SpearItem;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentCategory;

abstract class SpearOnlyEnchantment extends Enchantment {
    private static final EnchantmentCategory SPEAR_ONLY = EnchantmentCategory.create(
            "knights_edge_combat_spear", item -> item instanceof SpearItem);
    private final int maxLevel;

    protected SpearOnlyEnchantment(Rarity rarity, int maxLevel) {
        super(rarity, SPEAR_ONLY, new EquipmentSlot[]{EquipmentSlot.MAINHAND});
        this.maxLevel = maxLevel;
    }

    @Override
    public int getMaxLevel() {
        return maxLevel;
    }

    @Override
    public int getMinCost(int level) {
        return 10 + (level - 1) * 8;
    }

    @Override
    public int getMaxCost(int level) {
        return getMinCost(level) + 20;
    }

    @Override
    public boolean canEnchant(ItemStack stack) {
        return stack.getItem() instanceof SpearItem;
    }

    @Override
    public boolean canApplyAtEnchantingTable(ItemStack stack) {
        return canEnchant(stack);
    }
}
