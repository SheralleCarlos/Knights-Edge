package com.sheralle.knightsedge.event;

import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.block.PoisonCauldronBlock;
import com.sheralle.knightsedge.item.SpearItem;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.slf4j.Logger;

public class SpearPoisonRefillEvents {
    private static final Logger LOGGER = LogUtils.getLogger();

    @SubscribeEvent
    public void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel().isClientSide() || event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }

        if (!(event.getItemStack().getItem() instanceof SpearItem spearItem)) {
            return;
        }

        if (!(event.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }

        if (!(event.getEntity() instanceof ServerPlayer serverPlayer)) {
            return;
        }

        BlockPos blockPos = event.getPos();
        BlockState blockState = serverLevel.getBlockState(blockPos);
        if (!PoisonCauldronEvents.isPoisonCauldron(serverLevel, blockPos)) {
            return;
        }

        if (!PoisonCauldronBlock.hasLiquid(blockState)) {
            showActionbar(serverPlayer, "message.knights_edge.cauldron.empty", ChatFormatting.GRAY);
            event.setCancellationResult(InteractionResult.sidedSuccess(false));
            event.setCanceled(true);
            return;
        }

        RefillState refillState = getRefillState(event.getItemStack(), spearItem);
        if (refillState == RefillState.REQUIRES_VENOMOUS) {
            showActionbar(serverPlayer, "message.knights_edge.poison.requires_venomous", ChatFormatting.YELLOW);
            LOGGER.info(
                    "Poison refill skipped | player={} | item={} | reason=requires_venomous",
                    serverPlayer.getScoreboardName(),
                    event.getItemStack().getItem()
            );
            event.setCancellationResult(InteractionResult.sidedSuccess(false));
            event.setCanceled(true);
            return;
        }

        if (refillState == RefillState.POISON_FULL) {
            int effectiveCapacity = spearItem.getEffectivePoisonCapacity(event.getItemStack());
            showActionbar(
                    serverPlayer,
                    Component.translatable("message.knights_edge.poison.full", effectiveCapacity, effectiveCapacity).withStyle(ChatFormatting.DARK_GREEN)
            );
            LOGGER.info(
                    "Poison refill skipped | player={} | item={} | reason=poison_full | hasTag={} | poisonStatus={}",
                    serverPlayer.getScoreboardName(),
                    event.getItemStack().getItem(),
                    spearItem.hasPoisonAmountTag(event.getItemStack()),
                    spearItem.formatPoisonStatus(event.getItemStack())
            );
            event.setCancellationResult(InteractionResult.sidedSuccess(false));
            event.setCanceled(true);
            return;
        }

        SpearVenomTemperingEvents.tryStartTempering(serverPlayer, serverLevel, blockPos, blockState, event.getItemStack(), spearItem);
        event.setCancellationResult(InteractionResult.sidedSuccess(false));
        event.setCanceled(true);
    }

    public static RefillState getRefillState(ItemStack stack, SpearItem spearItem) {
        if (!spearItem.hasVenomous(stack)) {
            return RefillState.REQUIRES_VENOMOUS;
        }

        if (spearItem.isPoisonFull(stack)) {
            return RefillState.POISON_FULL;
        }

        return RefillState.READY;
    }

    public static boolean completeRefillAfterAnimation(
            ServerPlayer serverPlayer,
            ServerLevel serverLevel,
            BlockPos blockPos,
            ItemStack stack,
            SpearItem spearItem
    ) {
        if (!PoisonCauldronEvents.isPoisonCauldron(serverLevel, blockPos)) {
            return false;
        }

        BlockState blockState = serverLevel.getBlockState(blockPos);
        if (!PoisonCauldronBlock.hasLiquid(blockState)) {
            return false;
        }

        if (getRefillState(stack, spearItem) != RefillState.READY) {
            return false;
        }

        int refillAmount = spearItem.getPoisonRefillAmount(stack);
        int poisonBefore = spearItem.getCurrentPoisonAmount(stack);
        int poisonAfter = spearItem.refillPoison(stack, refillAmount);
        PoisonCauldronEvents.consumePoisonCauldronLevel(serverLevel, blockPos, blockState);

        showActionbar(
                serverPlayer,
                Component.translatable(
                        "message.knights_edge.poison.refilled",
                        poisonAfter,
                        spearItem.getEffectivePoisonCapacity(stack)
                ).withStyle(ChatFormatting.DARK_GREEN)
        );

        LOGGER.info(
                "Poison refill applied | player={} | item={} | poisonBefore={} | poisonAfter={} | refillAmount={} | cauldronLevelBefore={}",
                serverPlayer.getScoreboardName(),
                stack.getItem(),
                poisonBefore,
                poisonAfter,
                refillAmount,
                PoisonCauldronBlock.getPoisonLevel(blockState)
        );
        return true;
    }

    private static void showActionbar(ServerPlayer serverPlayer, String translationKey, ChatFormatting formatting) {
        showActionbar(serverPlayer, Component.translatable(translationKey).withStyle(formatting));
    }

    private static void showActionbar(ServerPlayer serverPlayer, Component component) {
        // Keep poison refill feedback visual/audio only.
    }

    public enum RefillState {
        READY,
        REQUIRES_VENOMOUS,
        POISON_FULL
    }
}
