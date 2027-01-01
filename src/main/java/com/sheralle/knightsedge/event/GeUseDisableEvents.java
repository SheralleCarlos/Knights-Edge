package com.sheralle.knightsedge.event;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.item.GeItem;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class GeUseDisableEvents {
    private GeUseDisableEvents() { }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onItem(PlayerInteractEvent.RightClickItem event) {
        cancel(event);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onBlock(PlayerInteractEvent.RightClickBlock event) {
        cancel(event);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntity(PlayerInteractEvent.EntityInteract event) {
        cancel(event);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntitySpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        cancel(event);
    }

    private static void cancel(PlayerInteractEvent event) {
        if (event.getHand() != InteractionHand.MAIN_HAND
                || !(event.getEntity().getMainHandItem().getItem() instanceof GeItem)) {
            return;
        }
        event.setCancellationResult(InteractionResult.FAIL);
        event.setCanceled(true);
    }
}
