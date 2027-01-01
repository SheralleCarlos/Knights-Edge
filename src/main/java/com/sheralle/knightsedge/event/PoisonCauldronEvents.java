package com.sheralle.knightsedge.event;

import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.block.PoisonCauldronBlock;
import com.sheralle.knightsedge.registry.ModBlocks;
import com.sheralle.knightsedge.registry.ModPotions;
import com.sheralle.knightsedge.world.PoisonCauldronSavedData;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.slf4j.Logger;

public class PoisonCauldronEvents {
    private static final Logger LOGGER = LogUtils.getLogger();

    @SubscribeEvent
    public void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel().isClientSide() || event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }

        if (!(event.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }

        ItemStack heldItem = event.getItemStack();
        BlockPos blockPos = event.getPos();
        BlockState blockState = serverLevel.getBlockState(blockPos);
        if (!"knights_edge".equals(serverLevel.getBlockState(blockPos).getBlock().builtInRegistryHolder().key().location().getNamespace())
                && !serverLevel.getBlockState(blockPos).is(net.minecraft.world.level.block.Blocks.CAULDRON)
                && !serverLevel.getBlockState(blockPos).is(net.minecraft.world.level.block.Blocks.WATER_CAULDRON)) {
            return;
        }
        migrateLegacyPoisonCauldrons(serverLevel.getServer());

        if (!isPoisonCauldron(serverLevel, blockPos)) {
            return;
        }

        if (heldItem.is(Items.POTION) && PotionUtils.getPotion(heldItem) == ModPotions.CAUSTIC_POISON.get()) {
            pourPoison(event, serverLevel, blockPos, blockState, heldItem);
            return;
        }

        if (heldItem.is(Items.BUCKET)) {
            if (PoisonCauldronBlock.hasLiquid(blockState)) {
                blockBucketInteraction(event, heldItem);
            }
            return;
        }

        if (heldItem.is(Items.GLASS_BOTTLE)) {
            if (!PoisonCauldronBlock.hasLiquid(blockState)) {
                showMessage(event.getEntity() instanceof ServerPlayer serverPlayer ? serverPlayer : null,
                        "message.knights_edge.cauldron.empty",
                        ChatFormatting.GRAY);
                event.setCancellationResult(InteractionResult.sidedSuccess(false));
                event.setCanceled(true);
                return;
            }
            bottlePoison(event, serverLevel, blockPos, blockState, heldItem);
        }
    }

    @SubscribeEvent
    public void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel().isClientSide() || !(event.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }

        BlockPos blockPos = event.getPos();
        BlockState blockState = serverLevel.getBlockState(blockPos);
        if (!blockState.is(ModBlocks.POISON_CAULDRON.get())) {
            return;
        }

        PoisonCauldronSavedData data = PoisonCauldronSavedData.get(serverLevel);
        LOGGER.info(
                "Poison cauldron broken | pos={} | dimension={}",
                blockPos,
                serverLevel.dimension().location()
        );

        if (data.clearPoisonCauldron(serverLevel, blockPos, "block_broken")) {
            LOGGER.info(
                    "Legacy poison cauldron marker cleared on break | pos={} | dimension={}",
                    blockPos,
                    serverLevel.dimension().location()
            );
        }

        ServerPlayer player = event.getPlayer() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
        boolean creativeBreak = player != null && player.getAbilities().instabuild;
        boolean doTileDrops = serverLevel.getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS);

        event.setCanceled(true);
        serverLevel.setBlock(blockPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

        if (!creativeBreak && doTileDrops) {
            ItemStack dropStack = new ItemStack(ModBlocks.POISON_CAULDRON.get().asItem());
            Block.popResource(serverLevel, blockPos, dropStack);
            LOGGER.info(
                    "Poison cauldron manual drop | item={} | player={} | pos={} | creative={} | doTileDrops={}",
                    dropStack.getItem(),
                    player != null ? player.getScoreboardName() : "unknown",
                    blockPos,
                    creativeBreak,
                    doTileDrops
            );
        }
    }

    @SubscribeEvent
    public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            migrateLegacyPoisonCauldrons(serverPlayer.server);
        }
    }

    @SubscribeEvent
    public void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            migrateLegacyPoisonCauldrons(serverPlayer.server);
        }
    }

    @SubscribeEvent
    public void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            migrateLegacyPoisonCauldrons(serverPlayer.server);
        }
    }

    private static void playConversionParticles(ServerLevel level, BlockPos blockPos) {
        double centerX = blockPos.getX() + 0.5D;
        double centerY = blockPos.getY() + 0.72D;
        double centerZ = blockPos.getZ() + 0.5D;
        level.sendParticles(ParticleTypes.WITCH, centerX, centerY, centerZ, 10, 0.18D, 0.10D, 0.18D, 0.01D);
    }

    private static void blockBucketInteraction(PlayerInteractEvent.RightClickBlock event, ItemStack heldItem) {
        showMessage(event.getEntity() instanceof ServerPlayer serverPlayer ? serverPlayer : null,
                "message.knights_edge.cauldron.no_bucket",
                ChatFormatting.RED);
        LOGGER.info(
                "Poison cauldron bucket blocked | player={} | pos={} | item={}",
                event.getEntity().getScoreboardName(),
                event.getPos(),
                heldItem.getItem()
        );
        event.setCancellationResult(InteractionResult.sidedSuccess(false));
        event.setCanceled(true);
    }

    private static void pourPoison(
            PlayerInteractEvent.RightClickBlock event,
            ServerLevel level,
            BlockPos blockPos,
            BlockState blockState,
            ItemStack heldItem
    ) {
        int currentLevel = PoisonCauldronBlock.getPoisonLevel(blockState);
        if (currentLevel >= PoisonCauldronBlock.MAX_LEVEL) {
            showMessage(event.getEntity() instanceof ServerPlayer serverPlayer ? serverPlayer : null,
                    "message.knights_edge.cauldron.full",
                    ChatFormatting.GREEN);
            event.setCancellationResult(InteractionResult.sidedSuccess(false));
            event.setCanceled(true);
            return;
        }

        int newLevel = currentLevel + 1;
        BlockState nextState = ModBlocks.POISON_CAULDRON.get().defaultBlockState()
                .setValue(PoisonCauldronBlock.LEVEL, newLevel);
        level.setBlock(blockPos, nextState, Block.UPDATE_ALL);
        if (currentLevel == 0) {
            level.scheduleTick(blockPos, ModBlocks.POISON_CAULDRON.get(), 60);
        }

        boolean consumePotion = !event.getEntity().getAbilities().instabuild;
        if (consumePotion) {
            heldItem.shrink(1);
            ItemStack emptyBottle = new ItemStack(Items.GLASS_BOTTLE);
            if (!event.getEntity().addItem(emptyBottle)) {
                event.getEntity().drop(emptyBottle, false);
            }
        }

        playConversionParticles(level, blockPos);
        level.playSound(null, blockPos, SoundEvents.BOTTLE_EMPTY, SoundSource.BLOCKS, 0.8F, 1.0F);
        showMessage(event.getEntity() instanceof ServerPlayer serverPlayer ? serverPlayer : null,
                "message.knights_edge.cauldron.poured_poison",
                ChatFormatting.DARK_GREEN);
        LOGGER.info(
                "Poison cauldron filled | player={} | pos={} | levelBefore={} | levelAfter={}",
                event.getEntity().getScoreboardName(),
                blockPos,
                currentLevel,
                newLevel
        );
        event.setCancellationResult(InteractionResult.sidedSuccess(false));
        event.setCanceled(true);
    }

    private static void bottlePoison(
            PlayerInteractEvent.RightClickBlock event,
            ServerLevel level,
            BlockPos blockPos,
            BlockState blockState,
            ItemStack heldItem
    ) {
        ItemStack poisonBottle = PotionUtils.setPotion(new ItemStack(Items.POTION), ModPotions.CAUSTIC_POISON.get());
        boolean consumeBottle = !event.getEntity().getAbilities().instabuild;

        if (consumeBottle) {
            heldItem.shrink(1);
        }

        if (!event.getEntity().addItem(poisonBottle.copy())) {
            event.getEntity().drop(poisonBottle.copy(), false);
        }

        consumePoisonCauldronLevel(level, blockPos, blockState);
        showMessage(event.getEntity() instanceof ServerPlayer serverPlayer ? serverPlayer : null,
                "message.knights_edge.cauldron.bottled_poison",
                ChatFormatting.DARK_GREEN);
        LOGGER.info(
                "Poison cauldron bottled | player={} | pos={} | cauldronLevelBefore={} | consumedBottle={}",
                event.getEntity().getScoreboardName(),
                blockPos,
                PoisonCauldronBlock.getPoisonLevel(blockState),
                consumeBottle
        );
        event.setCancellationResult(InteractionResult.sidedSuccess(false));
        event.setCanceled(true);
    }

    public static boolean isPoisonCauldron(ServerLevel level, BlockPos blockPos) {
        BlockState blockState = level.getBlockState(blockPos);
        if (blockState.is(ModBlocks.POISON_CAULDRON.get())) {
            return true;
        }

        PoisonCauldronSavedData data = PoisonCauldronSavedData.get(level);
        if (data.isPoisonCauldron(level, blockPos) && blockState.is(Blocks.WATER_CAULDRON)) {
            int levelValue = blockState.getValue(LayeredCauldronBlock.LEVEL);
            level.setBlock(blockPos, ModBlocks.POISON_CAULDRON.get().defaultBlockState().setValue(PoisonCauldronBlock.LEVEL, levelValue), 3);
            data.clearPoisonCauldron(level, blockPos, "lazy_migrated_to_custom_block");
            LOGGER.info(
                    "Legacy poison cauldron lazily migrated | pos={} | dimension={} | level={}",
                    blockPos,
                    level.dimension().location(),
                    levelValue
            );
            return true;
        }

        return false;
    }

    public static boolean convertWaterCauldronToPoisonCauldron(ServerLevel level, BlockPos blockPos, String triggerSource) {
        BlockState blockState = level.getBlockState(blockPos);
        if (!blockState.is(Blocks.WATER_CAULDRON)) {
            return false;
        }

        int levelValue = blockState.getValue(LayeredCauldronBlock.LEVEL);
        level.setBlock(blockPos, ModBlocks.POISON_CAULDRON.get().defaultBlockState().setValue(PoisonCauldronBlock.LEVEL, levelValue), 3);
        PoisonCauldronSavedData.get(level).clearPoisonCauldron(level, blockPos, "converted_to_custom_block");
        playConversionParticles(level, blockPos);
        level.playSound(null, blockPos, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 0.6F, 1.0F);
        LOGGER.info(
                "Poison cauldron converted | pos={} | level={} | source={}",
                blockPos,
                levelValue,
                triggerSource
        );
        return true;
    }

    public static void consumePoisonCauldronLevel(ServerLevel level, BlockPos blockPos, BlockState blockState) {
        int currentLevel = PoisonCauldronBlock.getPoisonLevel(blockState);
        if (currentLevel <= 1) {
            level.setBlock(blockPos, ModBlocks.POISON_CAULDRON.get().defaultBlockState().setValue(PoisonCauldronBlock.LEVEL, PoisonCauldronBlock.MIN_LEVEL), 3);
            PoisonCauldronSavedData.get(level).clearPoisonCauldron(level, blockPos, "layer_empty");
            LOGGER.info(
                    "Poison cauldron emptied to standalone empty cauldron | pos={} | dimension={}",
                    blockPos,
                    level.dimension().location()
            );
            return;
        }

        level.setBlock(blockPos, ModBlocks.POISON_CAULDRON.get().defaultBlockState().setValue(PoisonCauldronBlock.LEVEL, currentLevel - 1), 3);
    }

    private static void migrateLegacyPoisonCauldrons(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            PoisonCauldronSavedData data = PoisonCauldronSavedData.get(level);
            for (Long positionKey : data.getAllPositions()) {
                BlockPos blockPos = BlockPos.of(positionKey);
                BlockState blockState = level.getBlockState(blockPos);

                if (blockState.is(ModBlocks.POISON_CAULDRON.get())) {
                    data.clearPoisonCauldron(level, blockPos, "legacy_marker_on_custom_block");
                    continue;
                }

                if (blockState.is(Blocks.WATER_CAULDRON)) {
                    int levelValue = blockState.getValue(LayeredCauldronBlock.LEVEL);
                    level.setBlock(blockPos, ModBlocks.POISON_CAULDRON.get().defaultBlockState().setValue(PoisonCauldronBlock.LEVEL, levelValue), 3);
                    data.clearPoisonCauldron(level, blockPos, "migrated_to_custom_block");
                    LOGGER.info(
                            "Legacy poison cauldron migrated | pos={} | dimension={} | level={}",
                            blockPos,
                            level.dimension().location(),
                            levelValue
                    );
                    continue;
                }

                data.clearPoisonCauldron(level, blockPos, "legacy_marker_invalid_state");
            }
        }
    }

    private static void showMessage(ServerPlayer player, String translationKey, ChatFormatting formatting) {
        // Keep cauldron interaction feedback visual/audio only.
    }
}
