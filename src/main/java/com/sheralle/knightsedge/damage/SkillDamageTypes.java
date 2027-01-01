package com.sheralle.knightsedge.damage;

import com.sheralle.knightsedge.KnightsEdge;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;

public final class SkillDamageTypes {
    public static final ResourceKey<DamageType> STANCE = ResourceKey.create(
            Registries.DAMAGE_TYPE, new ResourceLocation(KnightsEdge.MOD_ID, "stance"));

    private SkillDamageTypes() {
    }

    public static DamageSource stance(ServerPlayer player) {
        // Attribute the kill without masquerading as a direct vanilla melee hit.
        return new DamageSource(player.level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(STANCE), null, player, player.getBoundingBox().getCenter());
    }

    public static boolean isStanceDamage(DamageSource source) {
        return source.is(STANCE);
    }
}
