package com.sheralle.knightsedge.damage;

import com.sheralle.knightsedge.KnightsEdge;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;

public final class ModDamageTypes {
    public static final ResourceKey<DamageType> CAUSTIC_CORROSION = ResourceKey.create(
            Registries.DAMAGE_TYPE,
            new ResourceLocation(KnightsEdge.MOD_ID, "caustic_corrosion")
    );
    public static final ResourceKey<DamageType> DOUBLE_EDGED_SPLASH = ResourceKey.create(
            Registries.DAMAGE_TYPE,
            new ResourceLocation(KnightsEdge.MOD_ID, "double_edged_splash")
    );
    public static final ResourceKey<DamageType> DOUBLE_EDGED_BACKLASH = ResourceKey.create(
            Registries.DAMAGE_TYPE,
            new ResourceLocation(KnightsEdge.MOD_ID, "double_edged_backlash")
    );

    private ModDamageTypes() {
    }

    public static DamageSource causticCorrosion(RegistryAccess registryAccess) {
        return new DamageSource(registryAccess.registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(CAUSTIC_CORROSION));
    }

    public static DamageSource doubleEdgedSplash(RegistryAccess registryAccess) {
        return new DamageSource(registryAccess.registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(DOUBLE_EDGED_SPLASH));
    }

    public static DamageSource doubleEdgedBacklash(RegistryAccess registryAccess) {
        return new DamageSource(registryAccess.registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(DOUBLE_EDGED_BACKLASH));
    }

    public static boolean isCausticCorrosion(DamageSource source) {
        return source.is(CAUSTIC_CORROSION);
    }

    public static boolean isDoubleEdgedSplash(DamageSource source) {
        return source.is(DOUBLE_EDGED_SPLASH);
    }

    public static boolean isDoubleEdgedBacklash(DamageSource source) {
        return source.is(DOUBLE_EDGED_BACKLASH);
    }

    public static boolean isDoubleEdgedDamage(DamageSource source) {
        return isDoubleEdgedSplash(source) || isDoubleEdgedBacklash(source);
    }
}
