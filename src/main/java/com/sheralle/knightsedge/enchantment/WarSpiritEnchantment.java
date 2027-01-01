package com.sheralle.knightsedge.enchantment;

import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;

public final class WarSpiritEnchantment extends SpearOnlyEnchantment {
    public WarSpiritEnchantment() {
        super(Rarity.RARE, 3);
    }

    @Override
    protected boolean checkCompatibility(Enchantment other) {
        return super.checkCompatibility(other) && other != Enchantments.MENDING;
    }
}
