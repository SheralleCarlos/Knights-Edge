package com.sheralle.knightsedge.block;

import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.damage.ModDamageTypes;
import com.sheralle.knightsedge.registry.ModMobEffects;
import com.sheralle.knightsedge.registry.ModSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.cauldron.CauldronInteraction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import org.joml.Vector3f;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractCauldronBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.AABB;
import org.slf4j.Logger;

import java.util.Collections;

public class PoisonCauldronBlock extends AbstractCauldronBlock {
    public static final int MIN_LEVEL = 0;
    public static final int MAX_LEVEL = 3;
    public static final IntegerProperty LEVEL = IntegerProperty.create("level", MIN_LEVEL, MAX_LEVEL);
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int POOF_INTERVAL_TICKS = 60;
    private static final float SLUDGE_SOUND_VOLUME = 0.75F;
    private static final String PLAYER_HIDDEN_NAUSEA_LOG_TICK_KEY = "knights_edge_last_hidden_nausea_log_tick";
    private static final int HIDDEN_NAUSEA_DURATION_TICKS = 100;
    private static final int HIDDEN_NAUSEA_REFRESH_THRESHOLD_TICKS = 40;
    private static final DustParticleOptions ACID_MIST = new DustParticleOptions(new Vector3f(0.28F, 0.92F, 0.34F), 0.85F);
    private static final DustParticleOptions ACID_BUBBLE_DROP = new DustParticleOptions(new Vector3f(0.62F, 1.0F, 0.42F), 0.65F);

    public PoisonCauldronBlock(Properties properties) {
        super(properties, CauldronInteraction.newInteractionMap());
        this.registerDefaultState(this.stateDefinition.any().setValue(LEVEL, MIN_LEVEL));
    }

    public static int getPoisonLevel(BlockState state) {
        return state.hasProperty(LEVEL) ? state.getValue(LEVEL) : 0;
    }

    public static boolean hasLiquid(BlockState state) {
        return state.getBlock() instanceof PoisonCauldronBlock && getPoisonLevel(state) > 0;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LEVEL);
    }

    @Override
    public boolean isFull(BlockState state) {
        return getPoisonLevel(state) >= MAX_LEVEL;
    }

    @Override
    protected double getContentHeight(BlockState state) {
        return switch (getPoisonLevel(state)) {
            case 1 -> 9.0D / 16.0D;
            case 2 -> 12.0D / 16.0D;
            case 3 -> 14.8D / 16.0D;
            default -> 4.0D / 16.0D;
        };
    }

    @Override
    public int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        return getPoisonLevel(state);
    }

    @Override
    public float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        return Blocks.CAULDRON.defaultBlockState().getDestroyProgress(player, level, pos);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        int cauldronLevel = getPoisonLevel(state);
        if (cauldronLevel <= 0) {
            return;
        }
        double liquidY = pos.getY() + getContentHeight(state) + 0.02D;
        // Continuous lively bubbling & emerald acid fumes while filled!
        int count = 1 + (random.nextInt(3) == 0 ? 1 : 0);
        for (int i = 0; i < count; i++) {
            double rx = pos.getX() + 0.22D + random.nextDouble() * 0.56D;
            double rz = pos.getZ() + 0.22D + random.nextDouble() * 0.56D;
            level.addParticle(ACID_BUBBLE_DROP, rx, liquidY + 0.01D, rz, 0.0D, 0.035D + random.nextDouble() * 0.025D, 0.0D);
        }
        if (random.nextInt(2) == 0) {
            double rx = pos.getX() + 0.24D + random.nextDouble() * 0.52D;
            double rz = pos.getZ() + 0.24D + random.nextDouble() * 0.52D;
            level.addParticle(ACID_MIST, rx, liquidY + 0.04D, rz, 0.0D, 0.025D, 0.0D);
        }
        if (random.nextInt(3) == 0) {
            double rx = pos.getX() + 0.25D + random.nextDouble() * 0.50D;
            double rz = pos.getZ() + 0.25D + random.nextDouble() * 0.50D;
            level.addParticle(ParticleTypes.BUBBLE_POP, rx, liquidY + 0.01D, rz, 0.0D, 0.04D, 0.0D);
        }
        if (random.nextInt(5) == 0) {
            double rx = pos.getX() + 0.28D + random.nextDouble() * 0.44D;
            double rz = pos.getZ() + 0.28D + random.nextDouble() * 0.44D;
            level.addParticle(ParticleTypes.ENTITY_EFFECT, rx, liquidY + 0.03D, rz, 0.30D, 0.90D, 0.32D);
        }
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide() && getPoisonLevel(state) > 0 && (!oldState.is(state.getBlock()) || getPoisonLevel(oldState) == 0)) {
            level.scheduleTick(pos, this, POOF_INTERVAL_TICKS);
        }
    }

    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!state.is(this)) {
            return;
        }

        int cauldronLevel = getPoisonLevel(state);
        if (cauldronLevel <= 0) {
            return;
        }

        double liquidY = pos.getY() + 0.48D + cauldronLevel * 0.1875D;
        level.sendParticles(
                ParticleTypes.POOF,
                pos.getX() + 0.5D,
                liquidY,
                pos.getZ() + 0.5D,
                3,
                0.25D,
                0.04D,
                0.25D,
                0.005D
        );
        var sound = switch (cauldronLevel) {
            case 1 -> ModSounds.POISON_CAULDRON_SLUDGE_LEVEL_1.get();
            case 2 -> ModSounds.POISON_CAULDRON_SLUDGE_LEVEL_2.get();
            default -> ModSounds.POISON_CAULDRON_SLUDGE_LEVEL_3.get();
        };
        int nextInterval = switch (cauldronLevel) {
            case 1 -> 92;
            case 2 -> 118;
            default -> 165;
        };
        level.playSound(null, pos, sound, SoundSource.BLOCKS, SLUDGE_SOUND_VOLUME, 1.0F);
        LOGGER.debug(
                "Poison cauldron ambient sound tick | pos={} | level={} | sound={} | volume={} | intervalTicks={} | players={} | side=server",
                pos, cauldronLevel, sound.getLocation(), SLUDGE_SOUND_VOLUME, nextInterval, level.players().size()
        );
        level.scheduleTick(pos, this, nextInterval);
    }

    @Override
    public void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        super.entityInside(state, level, pos, entity);
        if (level.isClientSide() || !hasLiquid(state) || !intersectsLiquid(state, pos, entity.getBoundingBox())) {
            return;
        }

        if (entity instanceof ItemEntity itemEntity && itemEntity.isAlive()) {
            level.playSound(null, pos, SoundEvents.GENERIC_BURN, SoundSource.BLOCKS, 0.5F, 1.0F);
            itemEntity.discard();
            return;
        }

        if (entity instanceof LivingEntity livingEntity) {
            MobEffectInstance acidCorrosion = new MobEffectInstance(ModMobEffects.ACID_CORROSION.get(), 200, 0, false, true, true);
            acidCorrosion.setCurativeItems(Collections.emptyList());
            livingEntity.addEffect(acidCorrosion);

            if (livingEntity instanceof Player player) {
                applyHiddenNausea(level, player);
            }
            // Symmetric caustic contact damage (2.0F every 20t = 2.0 DPS) on top of ACID_CORROSION (2.0 DPS) for both players and mobs.
            long gameTime = level.getGameTime();
            long lastDamageTick = livingEntity.getPersistentData().getLong("knights_edge_last_poison_cauldron_tick");
            if (gameTime - lastDamageTick >= 20L) {
                livingEntity.hurt(ModDamageTypes.causticCorrosion(level.registryAccess()), 2.0F);
                livingEntity.getPersistentData().putLong("knights_edge_last_poison_cauldron_tick", gameTime);
            }
        }
    }

    public static boolean isEntityInsidePoisonLiquid(net.minecraft.world.level.Level level, Entity entity) {
        BlockPos currentPos = entity.blockPosition();
        return isPoisonLiquidAt(level, currentPos, entity.getBoundingBox())
                || isPoisonLiquidAt(level, currentPos.below(), entity.getBoundingBox());
    }

    private static boolean isPoisonLiquidAt(net.minecraft.world.level.Level level, BlockPos pos, AABB entityBounds) {
        BlockState state = level.getBlockState(pos);
        return hasLiquid(state) && intersectsLiquid(state, pos, entityBounds);
    }

    private static boolean intersectsLiquid(BlockState state, BlockPos pos, AABB entityBounds) {
        int cauldronLevel = getPoisonLevel(state);
        if (cauldronLevel <= 0) {
            return false;
        }
        double liquidTop = pos.getY() + switch (cauldronLevel) {
            case 1 -> 9.0D / 16.0D;
            case 2 -> 12.0D / 16.0D;
            default -> 14.8D / 16.0D;
        };
        AABB liquidBounds = new AABB(
                pos.getX() + 2.0D / 16.0D, pos.getY() + 4.0D / 16.0D, pos.getZ() + 2.0D / 16.0D,
                pos.getX() + 14.0D / 16.0D, liquidTop, pos.getZ() + 14.0D / 16.0D
        );
        return entityBounds.intersects(liquidBounds);
    }

    private static void applyHiddenNausea(net.minecraft.world.level.Level level, Player player) {
        MobEffectInstance existingNausea = player.getEffect(MobEffects.CONFUSION);
        if (existingNausea != null) {
            if (existingNausea.getAmplifier() > 0 || existingNausea.getDuration() > HIDDEN_NAUSEA_DURATION_TICKS) {
                maybeLogHiddenNausea(level, player, "skipped_existing_stronger_or_longer", existingNausea.getDuration(), false, true, false);
                return;
            }

            if (existingNausea.getDuration() > HIDDEN_NAUSEA_REFRESH_THRESHOLD_TICKS) {
                maybeLogHiddenNausea(level, player, "skipped_refresh_not_needed", existingNausea.getDuration(), false, true, false);
                return;
            }
        }

        player.addEffect(new MobEffectInstance(
                MobEffects.CONFUSION,
                HIDDEN_NAUSEA_DURATION_TICKS,
                0,
                false,
                true,
                false
        ));
        maybeLogHiddenNausea(level, player, "applied", HIDDEN_NAUSEA_DURATION_TICKS, false, true, false);
    }

    private static void maybeLogHiddenNausea(
            net.minecraft.world.level.Level level,
            Player player,
            String state,
            int duration,
            boolean ambient,
            boolean visible,
            boolean showIcon
    ) {
        long gameTime = level.getGameTime();
        long lastLogTick = player.getPersistentData().getLong(PLAYER_HIDDEN_NAUSEA_LOG_TICK_KEY);
        if (gameTime - lastLogTick < 40L) {
            return;
        }

        player.getPersistentData().putLong(PLAYER_HIDDEN_NAUSEA_LOG_TICK_KEY, gameTime);
        LOGGER.debug(
                "Corrosive fluid hidden nausea | player={} | state={} | duration={} | ambient={} | visible={} | showIcon={}",
                player.getScoreboardName(),
                state,
                duration,
                ambient,
                visible,
                showIcon
        );
    }
}
