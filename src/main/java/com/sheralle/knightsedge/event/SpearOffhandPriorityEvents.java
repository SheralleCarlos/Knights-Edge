package com.sheralle.knightsedge.event;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.item.SpearItem;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.ToolActions;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Both logical sides: reject only non-shield OFF_HAND use, never synthesize spear input. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SpearOffhandPriorityEvents {
    private SpearOffhandPriorityEvents() { }

    /** Shared visual/use predicate. Does not mutate either inventory stack. */
    public static boolean suppressOffhand(LivingEntity entity) {
        ItemStack offhand = entity.getOffhandItem();
        return entity.getMainHandItem().getItem() instanceof SpearItem
                && !offhand.isEmpty() && !offhand.canPerformAction(ToolActions.SHIELD_BLOCK);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onItem(PlayerInteractEvent.RightClickItem event) {
        rejectOffhand(event);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntity(PlayerInteractEvent.EntityInteract event) {
        rejectOffhand(event);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntitySpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        rejectOffhand(event);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onBlock(PlayerInteractEvent.RightClickBlock event) {
        // MAIN_HAND block priority is untouched. Denying only useItem would still allow
        // Block.use to consume the offhand stack (e.g. item-sensitive block interactions).
        rejectOffhand(event);
    }

    private static void rejectOffhand(PlayerInteractEvent event) {
        if (event.getHand() != InteractionHand.OFF_HAND || !suppressOffhand(event.getEntity())) return;
        event.setCancellationResult(InteractionResult.CONSUME);
        event.setCanceled(true);
    }
}
