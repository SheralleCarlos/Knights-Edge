package com.sheralle.knightsedge.client;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.event.SpearUseSprintEvents;
import com.sheralle.knightsedge.item.SpearItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ToggleKeyMapping;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import java.lang.reflect.Field;

/** Input suppression is separate from animation, including during the animation freeze. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SpearUseSprintClientEvents {
    private static final Field SPRINT_TRIGGER = ObfuscationReflectionHelper.findField(
            LocalPlayer.class, "f_108583_");

    private SpearUseSprintClientEvents() { }

    private static boolean blocked(LocalPlayer player) {
        // Ground spear RMB no longer suppresses either sprint input mode.
        if (!player.isPassenger()) return false;
        return !SpearUseSprintEvents.usingShield(player)
                && (SpearUseSprintEvents.usingSpear(player)
                || player.getMainHandItem().getItem() instanceof SpearItem
                && PhalanxClientActions.blocksAttackInput());
    }

    private static void suppress(LocalPlayer player) {
        if (!blocked(player)) return;
        player.setSprinting(false);
        var sprintKey = Minecraft.getInstance().options.keySprint;
        sprintKey.setDown(false);
        // ToggleKeyMapping ignores false while toggle mode is enabled.
        if (sprintKey instanceof ToggleKeyMapping && sprintKey.isDown()) sprintKey.setDown(true);
        // MovementInputUpdate precedes vanilla's double-tap and sprint-key checks.
        // Reset the double-tap latch without altering forward/strafe input or movement.
        try {
            SPRINT_TRIGGER.setInt(player, 0);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException("Cannot reset spear-use sprint latch", exception);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (event.getEntity() == Minecraft.getInstance().player) {
            suppress(Minecraft.getInstance().player);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) suppress(player);
    }
}
