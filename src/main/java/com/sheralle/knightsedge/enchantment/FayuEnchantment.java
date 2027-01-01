package com.sheralle.knightsedge.enchantment;

import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;

public final class FayuEnchantment extends SpearOnlyEnchantment {
    public FayuEnchantment() {
        super(Rarity.RARE, 1);
    }

    @Override
    protected boolean checkCompatibility(Enchantment other) {
        return super.checkCompatibility(other) && other != Enchantments.MENDING
                && !(other instanceof UndeadRepairEnchantment);
    }
}
