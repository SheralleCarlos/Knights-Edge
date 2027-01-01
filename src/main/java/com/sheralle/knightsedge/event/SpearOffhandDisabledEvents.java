package com.sheralle.knightsedge.event;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.item.SpearItem;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraftforge.event.ItemAttributeModifierEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.living.LivingSwapItemsEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Rejects offhand placement and shields against existing stacks loaded from older saves. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SpearOffhandDisabledEvents {
    private SpearOffhandDisabledEvents() { }

    public static boolean rejectPlacement(Slot slot, ItemStack stack) {
        return slot.container instanceof Inventory && slot.getContainerSlot() == Inventory.SLOT_OFFHAND
                && stack.getItem() instanceof SpearItem;
    }

    public static boolean rejectMenuSwap(AbstractContainerMenu menu, int slot, int button, ClickType click) {
        return click == ClickType.SWAP && button == Inventory.SLOT_OFFHAND && slot >= 0 && slot < menu.slots.size()
                && menu.getSlot(slot).getItem().getItem() instanceof SpearItem;
    }

    public static boolean rejectCreativePlacement(ServerboundSetCreativeModeSlotPacket packet) {
        return packet.getSlotNum() == 45 && packet.getItem().getItem() instanceof SpearItem;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onSwapHands(LivingSwapItemsEvent.Hands event) {
        if (event.getEntity() instanceof Player && event.getItemSwappedToOffHand().getItem() instanceof SpearItem) {
            event.setCanceled(true);
        }
    }

    private static boolean rejected(PlayerInteractEvent event) {
        return !event.getLevel().isClientSide() && event.getHand() == InteractionHand.OFF_HAND
                && event.getItemStack().getItem() instanceof SpearItem;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onItem(PlayerInteractEvent.RightClickItem event) { rejectUse(event); }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onEntity(PlayerInteractEvent.EntityInteract event) { rejectUse(event); }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onSpecific(PlayerInteractEvent.EntityInteractSpecific event) { rejectUse(event); }

    private static void rejectUse(PlayerInteractEvent event) {
        if (!rejected(event)) return;
        event.setCancellationResult(InteractionResult.CONSUME);
        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onBlock(PlayerInteractEvent.RightClickBlock event) {
        // Block.use can inspect/mutate the held stack independently of useItem=DENY.
        // MAIN_HAND block/container interaction has already kept its normal priority.
        rejectUse(event);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onUseStart(LivingEntityUseItemEvent.Start event) {
        LivingEntity entity = event.getEntity();
        // Start fires BEFORE getUsedItemHand is set; compare the actual selected stack.
        if (!entity.level().isClientSide() && event.getItem().getItem() instanceof SpearItem
                && event.getItem() == entity.getOffhandItem()) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (!event.player.level().isClientSide() && event.player.isUsingItem()
                && event.player.getUsedItemHand() == InteractionHand.OFF_HAND
                && event.player.getUseItem().getItem() instanceof SpearItem) event.player.stopUsingItem();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onAttributes(ItemAttributeModifierEvent event) {
        // Also strips explicit stack NBT modifiers; MAINHAND and other items are untouched.
        if (event.getSlotType() == EquipmentSlot.OFFHAND
                && event.getItemStack().getItem() instanceof SpearItem) event.clearModifiers();
    }
}
