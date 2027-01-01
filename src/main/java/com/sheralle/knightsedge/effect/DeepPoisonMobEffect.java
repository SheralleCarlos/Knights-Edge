package com.sheralle.knightsedge.effect;

import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.config.KnightsEdgeConfig;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;
import org.slf4j.Logger;

public class DeepPoisonMobEffect extends MobEffect {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int EFFECT_COLOR = 0x2E6B3A;
    private static final float DAMAGE_PERCENT_OF_MAX_HEALTH = 0.05F;
    private static final float SUSPEND_THRESHOLD_PERCENT = 0.30F;

    public DeepPoisonMobEffect() {
        super(MobEffectCategory.HARMFUL, EFFECT_COLOR);
    }

    @Override
    public void applyEffectTick(LivingEntity livingEntity, int amplifier) {
        if (livingEntity.level().isClientSide()) {
            return;
        }

        float maxHealth = livingEntity.getMaxHealth();
        float currentHealthBefore = livingEntity.getHealth();
        float damageRatio = KnightsEdgeConfig.COMMON_SPEC.isLoaded()
                ? KnightsEdgeConfig.DEEP_POISON_DAMAGE_RATIO.get().floatValue() : DAMAGE_PERCENT_OF_MAX_HEALTH;
        float suspendRatio = KnightsEdgeConfig.COMMON_SPEC.isLoaded()
                ? KnightsEdgeConfig.DEEP_POISON_SUSPEND_THRESHOLD.get().floatValue() : SUSPEND_THRESHOLD_PERCENT;
        float threshold = maxHealth * suspendRatio;
        int interval = Math.max(1, KnightsEdgeConfig.COMMON_SPEC.isLoaded()
                ? KnightsEdgeConfig.DEEP_POISON_DAMAGE_INTERVAL_TICKS.get() : 60);

        if (currentHealthBefore <= threshold) {
            if (LOGGER.isDebugEnabled()) {
                LOGGER.debug(
                        "Deep poison tick | target={} | maxHealth={} | currentHealthBefore={} | calculatedDamage={} | intervalTicks={} | suspended=true | threshold={}",
                        livingEntity.getScoreboardName(),
                        formatFloat(maxHealth),
                        formatFloat(currentHealthBefore),
                        formatFloat(maxHealth * damageRatio),
                        interval,
                        formatFloat(threshold)
                );
            }
            return;
        }

        float calculatedDamage = maxHealth * damageRatio;
        livingEntity.hurt(livingEntity.damageSources().magic(), calculatedDamage);
        if (LOGGER.isDebugEnabled()) {
            LOGGER.debug(
                    "Deep poison tick | target={} | amplifier={} | maxHealth={} | currentHealthBefore={} | calculatedDamage={} | intervalTicks={} | suspended=false | threshold={}",
                    livingEntity.getScoreboardName(),
                    amplifier,
                    formatFloat(maxHealth),
                    formatFloat(currentHealthBefore),
                    formatFloat(calculatedDamage),
                    interval,
                    formatFloat(threshold)
            );
        }
    }

    @Override
    public boolean isDurationEffectTick(int duration, int amplifier) {
        int interval = Math.max(1, KnightsEdgeConfig.COMMON_SPEC.isLoaded()
                ? KnightsEdgeConfig.DEEP_POISON_DAMAGE_INTERVAL_TICKS.get() : 60);
        return duration % interval == 0;
    }

    private static String formatFloat(float value) {
        return String.format(java.util.Locale.ROOT, "%.2f", value);
    }
}
