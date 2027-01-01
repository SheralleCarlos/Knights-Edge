package com.sheralle.knightsedge.util;

import com.sheralle.knightsedge.item.GeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Runtime bridge for the independently delivered GeItem registration. */
public final class GeAttackRuntime {
    private GeAttackRuntime() { }

    public static boolean isGeItem(ItemStack stack) {
        return stack != null && !stack.isEmpty() && isGeItem(stack.getItem());
    }

    public static boolean isGeItem(Item item) {
        return item instanceof GeItem;
    }
}
