package com.sheralle.knightsedge.effect;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.common.ForgeMod;

public class AcidCorrosionMobEffect extends MobEffect {
    private static final String MOVEMENT_SPEED_MODIFIER_ID = "86a8ecb7-3cf2-4f67-95a2-ce1c585611e7";
    private static final String ENTITY_REACH_MODIFIER_ID = "11ec190c-453c-487c-a80e-e15baa8a2a9e";
    private static final String BLOCK_REACH_MODIFIER_ID = "5fc42af7-3306-4f37-b4c2-52f61a6f2668";

    public AcidCorrosionMobEffect() {
        super(MobEffectCategory.HARMFUL, 0xB3D936);
        addAttributeModifier(Attributes.MOVEMENT_SPEED, MOVEMENT_SPEED_MODIFIER_ID, -0.4D, AttributeModifier.Operation.MULTIPLY_TOTAL);
        addAttributeModifier(ForgeMod.ENTITY_REACH.get(), ENTITY_REACH_MODIFIER_ID, -2.0D, AttributeModifier.Operation.ADDITION);
        addAttributeModifier(ForgeMod.BLOCK_REACH.get(), BLOCK_REACH_MODIFIER_ID, -2.0D, AttributeModifier.Operation.ADDITION);
    }

    @Override
    public void applyEffectTick(LivingEntity livingEntity, int amplifier) {
        if (!livingEntity.level().isClientSide()) {
            livingEntity.hurt(livingEntity.damageSources().magic(), 2.0F);
        }
    }

    @Override
    public boolean isDurationEffectTick(int duration, int amplifier) {
        return duration % 20 == 0;
    }
}
