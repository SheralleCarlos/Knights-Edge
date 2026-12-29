package com.sheralle.knightsedge.enchantment;

import com.sheralle.knightsedge.item.GeItem;
import net.minecraft.world.item.ItemStack;

public final class BalanceEnchantment extends SpearOnlyEnchantment {
    public BalanceEnchantment() {
        super(Rarity.UNCOMMON, 4);
    }

    @Override
    public boolean canEnchant(ItemStack stack) {
        return super.canEnchant(stack) && !(stack.getItem() instanceof GeItem);
    }
}
