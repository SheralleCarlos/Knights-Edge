package com.sheralle.knightsedge.registry;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.effect.DeepPoisonMobEffect;
import com.sheralle.knightsedge.effect.AcidCorrosionMobEffect;
import net.minecraft.world.effect.MobEffect;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModMobEffects {
    public static final DeferredRegister<MobEffect> MOB_EFFECTS =
            DeferredRegister.create(ForgeRegistries.MOB_EFFECTS, KnightsEdge.MOD_ID);

    public static final RegistryObject<MobEffect> DEEP_POISON = MOB_EFFECTS.register(
            "deep_poison",
            DeepPoisonMobEffect::new
    );
    public static final RegistryObject<MobEffect> ACID_CORROSION = MOB_EFFECTS.register(
            "acid_corrosion",
            AcidCorrosionMobEffect::new
    );

    private ModMobEffects() {
    }

    public static void register(IEventBus eventBus) {
        MOB_EFFECTS.register(eventBus);
    }
}
