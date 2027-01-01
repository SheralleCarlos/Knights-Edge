package com.sheralle.knightsedge.util;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;

/** Move the custody stack once. Never call Inventory.add or alter abilities, count or original NBT. */
public final class PolearmReturn {
    public enum Destination { MAIN_HAND, INVENTORY, DROP, RETAINED }
    private PolearmReturn() { }

    public static Destination transfer(ServerPlayer player, ItemStack original) {
        if (original.isEmpty()) return Destination.RETAINED;
        if (player.getMainHandItem().isEmpty()) {
            player.setItemSlot(EquipmentSlot.MAINHAND, original);
            return Destination.MAIN_HAND;
        }
        var inventory = player.getInventory();
        int slot = inventory.getFreeSlot();
        if (slot >= 0 && slot < inventory.items.size() && inventory.getItem(slot).isEmpty()) {
            inventory.setItem(slot, original);
            inventory.setChanged();
            return Destination.INVENTORY;
        }
        // Mapped Player.drop(stack,false,false) CREATES the vanilla entity but does not add it.
        // Unlike the two-argument ForgeHooks path, we inspect the actual spawn result.
        ItemEntity drop = player.drop(original, false, false);
        if (drop == null || drop.getItem() != original || !player.serverLevel().addFreshEntity(drop))
            return Destination.RETAINED;
        return Destination.DROP;
    }
}
