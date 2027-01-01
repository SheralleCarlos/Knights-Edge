package com.sheralle.knightsedge.event;

import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.KnightsEdge;
import net.minecraft.advancements.Advancement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

public class PoisonCauldronItemEntityEvents {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long TRACKING_DURATION_TICKS = 200L;
    private static final int CONVERSION_ANIMATION_TICKS = 60;
    private static final ResourceLocation BREAKING_BAD_ALCHEMIST_ADVANCEMENT_ID =
            new ResourceLocation(KnightsEdge.MOD_ID, "breaking_bad_alchemist");

    private final Map<ResourceKey<Level>, Map<Integer, Long>> trackedSpiderEyesByLevel = new HashMap<>();
    private final Map<ResourceKey<Level>, Map<BlockPos, ConversionAnimationState>> conversionAnimationsByLevel = new HashMap<>();

    @SubscribeEvent
    public void onItemToss(ItemTossEvent event) {
        if (!(event.getEntity().level() instanceof ServerLevel serverLevel)) {
            return;
        }

        ItemEntity itemEntity = event.getEntity();
        if (!itemEntity.getItem().is(Items.FERMENTED_SPIDER_EYE)) {
            return;
        }

        trackedSpiderEyesByLevel
                .computeIfAbsent(serverLevel.dimension(), key -> new HashMap<>())
                .put(itemEntity.getId(), serverLevel.getGameTime() + TRACKING_DURATION_TICKS);
    }

    @SubscribeEvent
    public void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.level.isClientSide() || !(event.level instanceof ServerLevel serverLevel)) {
            return;
        }

        tickTrackedSpiderEyes(serverLevel);
        tickConversionAnimations(serverLevel);
    }

    private void tickTrackedSpiderEyes(ServerLevel serverLevel) {
        Map<Integer, Long> trackedItems = trackedSpiderEyesByLevel.get(serverLevel.dimension());
        if (trackedItems == null || trackedItems.isEmpty()) {
            return;
        }

        long gameTime = serverLevel.getGameTime();
        Iterator<Map.Entry<Integer, Long>> iterator = trackedItems.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Integer, Long> entry = iterator.next();
            if (gameTime > entry.getValue()) {
                iterator.remove();
                continue;
            }

            Entity entity = serverLevel.getEntity(entry.getKey());
            if (!(entity instanceof ItemEntity itemEntity) || !itemEntity.isAlive()) {
                iterator.remove();
                continue;
            }

            ItemStack itemStack = itemEntity.getItem();
            if (!itemStack.is(Items.FERMENTED_SPIDER_EYE)) {
                iterator.remove();
                continue;
            }

            if (tryStartConversionAnimation(serverLevel, itemEntity, itemStack)) {
                iterator.remove();
            }
        }

        if (trackedItems.isEmpty()) {
            trackedSpiderEyesByLevel.remove(serverLevel.dimension());
        }
    }

    private void tickConversionAnimations(ServerLevel serverLevel) {
        Map<BlockPos, ConversionAnimationState> animations = conversionAnimationsByLevel.get(serverLevel.dimension());
        if (animations == null || animations.isEmpty()) {
            return;
        }

        Iterator<Map.Entry<BlockPos, ConversionAnimationState>> iterator = animations.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<BlockPos, ConversionAnimationState> entry = iterator.next();
            BlockPos blockPos = entry.getKey();
            ConversionAnimationState state = entry.getValue();
            BlockState blockState = serverLevel.getBlockState(blockPos);

            if (!blockState.is(Blocks.WATER_CAULDRON) || blockState.getValue(LayeredCauldronBlock.LEVEL) < 1) {
                LOGGER.info(
                        "Poison cauldron conversion animation cancelled | pos={} | ageTicks={} | reason=invalid_block_state",
                        blockPos,
                        state.ageTicks
                );
                iterator.remove();
                continue;
            }

            state.ageTicks++;
            spawnDissolveAnimationParticles(serverLevel, blockPos, blockState, state.ageTicks);

            if (state.ageTicks < CONVERSION_ANIMATION_TICKS) {
                continue;
            }

            boolean converted = PoisonCauldronEvents.convertWaterCauldronToPoisonCauldron(serverLevel, blockPos, "thrown_fermented_spider_eye_animation_complete");
            if (converted && state.ownerPlayerId != null) {
                ServerPlayer owner = serverLevel.getServer().getPlayerList().getPlayer(state.ownerPlayerId);
                if (owner != null) {
                    awardAdvancement(owner);
                }
            }
            LOGGER.info(
                    "Poison cauldron conversion animation completed | pos={} | converted={} | finalLevel={}",
                    blockPos,
                    converted,
                    blockState.getValue(LayeredCauldronBlock.LEVEL)
            );
            iterator.remove();
        }

        if (animations.isEmpty()) {
            conversionAnimationsByLevel.remove(serverLevel.dimension());
        }
    }

    private boolean tryStartConversionAnimation(ServerLevel level, ItemEntity itemEntity, ItemStack itemStack) {
        BlockPos currentPos = itemEntity.blockPosition();
        if (tryStartConversionAt(level, currentPos, itemEntity, itemStack)) {
            return true;
        }

        return tryStartConversionAt(level, currentPos.below(), itemEntity, itemStack);
    }

    private boolean tryStartConversionAt(ServerLevel level, BlockPos blockPos, ItemEntity itemEntity, ItemStack itemStack) {
        BlockState blockState = level.getBlockState(blockPos);
        if (!blockState.is(Blocks.WATER_CAULDRON) || !intersectsWaterCauldronLiquid(blockPos, blockState, itemEntity.getBoundingBox())) {
            return false;
        }

        Map<BlockPos, ConversionAnimationState> animations = conversionAnimationsByLevel.computeIfAbsent(level.dimension(), key -> new HashMap<>());
        if (animations.containsKey(blockPos)) {
            LOGGER.info(
                    "Poison cauldron conversion animation ignored | pos={} | itemEntityId={} | reason=already_animating",
                    blockPos,
                    itemEntity.getId()
            );
            return false;
        }

        if (itemStack.getCount() > 1) {
            itemStack.shrink(1);
        } else {
            itemEntity.discard();
        }

        UUID ownerPlayerId = itemEntity.getOwner() == null ? null : itemEntity.getOwner().getUUID();
        animations.put(blockPos.immutable(), new ConversionAnimationState(ownerPlayerId));
        LOGGER.info(
                "Poison cauldron conversion animation started | pos={} | itemEntityId={} | remainingCount={}",
                blockPos,
                itemEntity.getId(),
                itemEntity.isAlive() ? itemEntity.getItem().getCount() : 0
        );
        return true;
    }

    private static void spawnDissolveAnimationParticles(ServerLevel level, BlockPos blockPos, BlockState blockState, int ageTicks) {
        double centerX = blockPos.getX() + 0.5D;
        double centerZ = blockPos.getZ() + 0.5D;
        double liquidTop = blockPos.getY() + switch (blockState.getValue(LayeredCauldronBlock.LEVEL)) {
            case 1 -> 9.0D / 16.0D;
            case 2 -> 12.0D / 16.0D;
            default -> 15.0D / 16.0D;
        };
        double centerY = liquidTop - 0.04D;

        if (ageTicks <= 10) {
            level.sendParticles(
                    new ItemParticleOption(ParticleTypes.ITEM, new ItemStack(Items.FERMENTED_SPIDER_EYE)),
                    centerX,
                    centerY,
                    centerZ,
                    4,
                    0.08D,
                    0.04D,
                    0.08D,
                    0.03D
            );
            return;
        }

        if (ageTicks <= 45) {
            level.sendParticles(
                    new ItemParticleOption(ParticleTypes.ITEM, new ItemStack(Items.FERMENTED_SPIDER_EYE)),
                    centerX,
                    centerY,
                    centerZ,
                    2,
                    0.06D,
                    0.03D,
                    0.06D,
                    0.015D
            );
            level.sendParticles(
                    ParticleTypes.POOF,
                    centerX,
                    centerY - 0.02D,
                    centerZ,
                    2,
                    0.10D,
                    0.03D,
                    0.10D,
                    0.002D
            );
            level.sendParticles(
                    ParticleTypes.BUBBLE,
                    centerX,
                    centerY - 0.04D,
                    centerZ,
                    2,
                    0.10D,
                    0.02D,
                    0.10D,
                    0.005D
            );
            return;
        }

        level.sendParticles(
                ParticleTypes.POOF,
                centerX,
                centerY,
                centerZ,
                4,
                0.12D,
                0.04D,
                0.12D,
                0.01D
        );
        level.sendParticles(
                ParticleTypes.BUBBLE,
                centerX,
                centerY - 0.04D,
                centerZ,
                3,
                0.12D,
                0.03D,
                0.12D,
                0.01D
        );
    }

    private static boolean intersectsWaterCauldronLiquid(BlockPos pos, BlockState state, AABB entityBounds) {
        double liquidTop = pos.getY() + switch (state.getValue(LayeredCauldronBlock.LEVEL)) {
            case 1 -> 9.0D / 16.0D;
            case 2 -> 12.0D / 16.0D;
            default -> 15.0D / 16.0D;
        };
        AABB liquidBounds = new AABB(
                pos.getX() + 2.0D / 16.0D, pos.getY() + 4.0D / 16.0D, pos.getZ() + 2.0D / 16.0D,
                pos.getX() + 14.0D / 16.0D, liquidTop, pos.getZ() + 14.0D / 16.0D
        );
        return entityBounds.intersects(liquidBounds);
    }

    private static void awardAdvancement(ServerPlayer player) {
        Advancement advancement = player.server.getAdvancements().getAdvancement(BREAKING_BAD_ALCHEMIST_ADVANCEMENT_ID);
        if (advancement == null) {
            LOGGER.warn("Poison cauldron conversion advancement missing | id={}", BREAKING_BAD_ALCHEMIST_ADVANCEMENT_ID);
            return;
        }

        var progress = player.getAdvancements().getOrStartProgress(advancement);
        for (String remainingCriterion : progress.getRemainingCriteria()) {
            player.getAdvancements().award(advancement, remainingCriterion);
        }
    }

    private static final class ConversionAnimationState {
        private final UUID ownerPlayerId;
        private int ageTicks;

        private ConversionAnimationState(UUID ownerPlayerId) {
            this.ownerPlayerId = ownerPlayerId;
            this.ageTicks = 0;
        }
    }
}
