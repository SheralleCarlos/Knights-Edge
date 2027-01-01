package com.sheralle.knightsedge.item;

import com.sheralle.knightsedge.registry.ModItems;
import net.minecraft.world.item.ItemStack;

/**
 * Dagger-axe weapon tier that reuses the established spear stat and poison contract.
 * Attack routing distinguishes this subclass without changing the shared spear implementation.
 */
public final class GeItem extends SpearItem {
    public GeItem(double baseDamage, int poisonCapacity, int durability, Properties properties) {
        super(baseDamage, poisonCapacity, durability, properties);
    }

    @Override
    public boolean isValidRepairItem(ItemStack stack, ItemStack repairCandidate) {
        return (stack.is(ModItems.WOODEN_GE.get()) && repairCandidate.is(ModItems.WOODEN_SPEAR_SHAFT.get()))
                || (stack.is(ModItems.STONE_GE.get()) && repairCandidate.is(ModItems.STONE_SPEAR_SHAFT.get()))
                || (stack.is(ModItems.IRON_GE.get()) && repairCandidate.is(ModItems.IRON_SPEAR_SHAFT.get()))
                || (stack.is(ModItems.DIAMOND_GE.get()) && repairCandidate.is(ModItems.DIAMOND_SPEAR_SHAFT.get()))
                || (stack.is(ModItems.NETHERITE_GE.get()) && repairCandidate.is(ModItems.NETHERITE_SPEAR_SHAFT.get()));
    }
}
