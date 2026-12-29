package com.sheralle.knightsedge.enchantment;

import com.sheralle.knightsedge.item.GeItem;
import com.sheralle.knightsedge.item.SpearItem;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentCategory;

public class VenomousEnchantment extends Enchantment {
    private static final EnchantmentCategory SPEAR_ONLY =
            EnchantmentCategory.create("knights_edge_spear_venomous", item -> item instanceof SpearItem && !(item instanceof GeItem));

    public VenomousEnchantment() {
        super(Rarity.UNCOMMON, SPEAR_ONLY, new EquipmentSlot[]{EquipmentSlot.MAINHAND});
    }

    @Override
    public int getMaxLevel() {
        return 2;
    }

    @Override
    public int getMinCost(int level) {
        return 8 + (level - 1) * 10;
    }

    @Override
    public int getMaxCost(int level) {
        return getMinCost(level) + 18;
    }

    @Override
    public boolean canEnchant(ItemStack stack) {
        return stack.getItem() instanceof SpearItem && !(stack.getItem() instanceof GeItem);
    }

    @Override
    public boolean canApplyAtEnchantingTable(ItemStack stack) {
        return canEnchant(stack);
    }
}
