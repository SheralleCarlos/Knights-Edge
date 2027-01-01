package com.sheralle.knightsedge.event;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.item.SpearItem;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.ToolActions;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Sprint state only; never restores sprint or changes velocity/attack attributes. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SpearUseSprintEvents {
    private SpearUseSprintEvents() { }

    public static boolean usingSpear(Player player) {
        return player.isUsingItem() && player.getUsedItemHand() == InteractionHand.MAIN_HAND
                && player.getUseItem().getItem() instanceof SpearItem
                && !player.getUseItem().canPerformAction(ToolActions.SHIELD_BLOCK);
    }

    public static boolean usingShield(Player player) {
        return player.isUsingItem() && player.getUseItem().canPerformAction(ToolActions.SHIELD_BLOCK);
    }

    private static void enforce(Player player) {
        if (!player.level().isClientSide() && player.isPassenger() && !usingShield(player)
                && (usingSpear(player) || SpearActiveSkillEvents.isSkillExecuting(player))) {
            player.setSprinting(false);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        // Both boundaries: clear previous sprint and reassert after ordinary player updates.
        enforce(event.player);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLivingTick(LivingEvent.LivingTickEvent event) {
        if (event.getEntity() instanceof Player player) enforce(player);
    }
}
