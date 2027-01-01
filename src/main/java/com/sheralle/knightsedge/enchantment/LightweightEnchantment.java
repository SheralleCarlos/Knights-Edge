package com.sheralle.knightsedge.enchantment;

import com.sheralle.knightsedge.item.SpearItem;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentCategory;

public class LightweightEnchantment extends Enchantment {
    private static final EnchantmentCategory SPEAR_ONLY =
            EnchantmentCategory.create("knights_edge_spear_lightweight", item -> item instanceof SpearItem);

    public LightweightEnchantment() {
        super(Rarity.UNCOMMON, SPEAR_ONLY, new EquipmentSlot[]{EquipmentSlot.MAINHAND});
    }

    @Override
    public int getMaxLevel() {
        return 1;
    }

    @Override
    public int getMinCost(int level) {
        return 12;
    }

    @Override
    public int getMaxCost(int level) {
        return 30;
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
