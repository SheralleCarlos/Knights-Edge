package com.sheralle.knightsedge.event;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.item.GeItem;
import com.sheralle.knightsedge.item.SpearItem;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Both sides, before skill prediction; no raw RMB cancellation or attack handling. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SpearUseRestrictionEvents {
    private SpearUseRestrictionEvents() { }

    public static boolean allowedChargeMount(Entity mount) {
        // Deliberately not AbstractHorse: donkeys, mules and undead horses are excluded.
        return mount instanceof Horse || mount instanceof Pig;
    }

    public static boolean blocksSkill(Player player) {
        return player.isFallFlying()
                || player.isPassenger() && !allowedChargeMount(player.getVehicle());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onItem(PlayerInteractEvent.RightClickItem event) {
        restrict(event, false);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntity(PlayerInteractEvent.EntityInteract event) {
        restrict(event, false);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntitySpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        restrict(event, false);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onBlock(PlayerInteractEvent.RightClickBlock event) {
        // Unsupported mounts only lose the skill; their block interactions stay vanilla.
        restrict(event, true);
    }

    private static void restrict(PlayerInteractEvent event, boolean blockInteraction) {
        Player player = event.getEntity();
        Object item = player.getMainHandItem().getItem();
        if (event.getHand() != InteractionHand.MAIN_HAND
                || !(item instanceof SpearItem && !(item instanceof GeItem))
                || (blockInteraction ? !player.isFallFlying() : !blocksSkill(player))) return;
        // Allow Elytra RMB hold to enter SpearItem.use() continuous lance couch while skills stay blocked.
        if (player.isFallFlying() && !blockInteraction
                && event instanceof PlayerInteractEvent.RightClickItem) return;
        // Cancel this hand, but allow shield fallback. The existing offhand policy still
        // rejects non-shields; non-spear main-hand fireworks never enter this gate.
        event.setCancellationResult(InteractionResult.PASS);
        event.setCanceled(true);
    }
}
