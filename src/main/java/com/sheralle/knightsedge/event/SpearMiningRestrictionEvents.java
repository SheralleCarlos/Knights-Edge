package com.sheralle.knightsedge.event;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.item.SpearItem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Forge invokes LeftClickBlock from server dig packets, not just client input. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SpearMiningRestrictionEvents {
    private SpearMiningRestrictionEvents() { }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void dig(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getEntity() instanceof ServerPlayer player
                && player.getMainHandItem().getItem() instanceof SpearItem) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void destroy(BlockEvent.BreakEvent event) {
        if (event.getPlayer() instanceof ServerPlayer player
                && player.getMainHandItem().getItem() instanceof SpearItem) event.setCanceled(true);
    }
}
