package com.sheralle.knightsedge.registry;

import com.sheralle.knightsedge.KnightsEdge;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.Collections;

public final class ModPotions {
    public static final DeferredRegister<Potion> POTIONS =
            DeferredRegister.create(ForgeRegistries.POTIONS, KnightsEdge.MOD_ID);

    public static final RegistryObject<Potion> CAUSTIC_POISON = POTIONS.register(
            "caustic_poison",
            () -> new Potion(
                    createAcidCorrosionInstance(),
                    new MobEffectInstance(MobEffects.POISON, 400, 0)
            )
    );

    private ModPotions() {
    }

    public static void register(IEventBus eventBus) {
        POTIONS.register(eventBus);
    }

    private static MobEffectInstance createAcidCorrosionInstance() {
        MobEffectInstance acidCorrosion = new MobEffectInstance(ModMobEffects.ACID_CORROSION.get(), 400, 0, false, true, true);
        acidCorrosion.setCurativeItems(Collections.emptyList());
        return acidCorrosion;
    }
}
