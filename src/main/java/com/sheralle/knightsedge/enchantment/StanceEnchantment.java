package com.sheralle.knightsedge.enchantment;

import net.minecraft.world.item.enchantment.Enchantment;

public final class StanceEnchantment extends SpearOnlyEnchantment {
    public StanceEnchantment() {
        super(Rarity.RARE, 2);
    }

    @Override
    protected boolean checkCompatibility(Enchantment other) {
        return super.checkCompatibility(other) && !(other instanceof DoubleEdgedEnchantment);
    }
}
