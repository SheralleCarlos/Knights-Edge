package com.sheralle.knightsedge.event;

import com.sheralle.knightsedge.registry.ModItems;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Automatically grants one copy of Knight's Edge Illustrated Handbook on a player's first world join.
 * Uses Player.PERSISTED_NBT_TAG so it persists across death/respawn and relogs without ever duplicating.
 */
public final class KnightsHandbookEvents {
    private static final String GRANTED_KEY = "knights_edge_handbook_granted";

    @SubscribeEvent
    public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        CompoundTag root = player.getPersistentData();
        CompoundTag persisted = root.getCompound(Player.PERSISTED_NBT_TAG);
        if (persisted.getBoolean(GRANTED_KEY)) return;

        persisted.putBoolean(GRANTED_KEY, true);
        root.put(Player.PERSISTED_NBT_TAG, persisted);

        if (alreadyHasHandbook(player)) return;
        ItemStack book = new ItemStack(ModItems.KNIGHTS_HANDBOOK.get());
        Inventory inv = player.getInventory();
        // Prefer hotbar slot 8 (rightmost slot) if empty so we never displace slot 0 weapons/tools.
        if (inv.getItem(8).isEmpty()) {
            inv.setItem(8, book);
        } else if (!inv.add(book)) {
            player.drop(book, false);
        }
    }

    private static boolean alreadyHasHandbook(Player player) {
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (inv.getItem(i).is(ModItems.KNIGHTS_HANDBOOK.get())) return true;
        }
        return false;
    }
}
