package com.sheralle.knightsedge.event;

import com.sheralle.knightsedge.registry.ModPotions;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

public class CausticPoisonPotionEvents {
    private static final int DRINKING_NAUSEA_DURATION_TICKS = 400;
    private static final int DRINKING_NAUSEA_AMPLIFIER = 0;

    @SubscribeEvent
    public void onLivingEntityUseItemFinish(LivingEntityUseItemEvent.Finish event) {
        ItemStack itemStack = event.getItem();
        if (!itemStack.is(Items.POTION) || PotionUtils.getPotion(itemStack) != ModPotions.CAUSTIC_POISON.get()) {
            return;
        }

        LivingEntity livingEntity = event.getEntity();
        if (shouldApplyVisibleNausea(livingEntity)) {
            livingEntity.addEffect(new MobEffectInstance(
                    MobEffects.CONFUSION,
                    DRINKING_NAUSEA_DURATION_TICKS,
                    DRINKING_NAUSEA_AMPLIFIER
            ));
        }
    }

    private static boolean shouldApplyVisibleNausea(LivingEntity livingEntity) {
        MobEffectInstance existingEffect = livingEntity.getEffect(MobEffects.CONFUSION);
        if (existingEffect == null) {
            return true;
        }

        if (existingEffect.getAmplifier() > DRINKING_NAUSEA_AMPLIFIER) {
            return false;
        }

        return existingEffect.getAmplifier() < DRINKING_NAUSEA_AMPLIFIER
                || existingEffect.getDuration() < DRINKING_NAUSEA_DURATION_TICKS;
    }
}
