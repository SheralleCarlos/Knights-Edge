package com.sheralle.knightsedge.damage;

import com.sheralle.knightsedge.KnightsEdge;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.phys.Vec3;

public final class ActiveSkillDamageTypes {
    public static final ResourceKey<DamageType> PHALANX = ResourceKey.create(
            Registries.DAMAGE_TYPE, new ResourceLocation(KnightsEdge.MOD_ID, "phalanx"));
    public static final ResourceKey<DamageType> MOUNTED_CHARGE = ResourceKey.create(
            Registries.DAMAGE_TYPE, new ResourceLocation(KnightsEdge.MOD_ID, "mounted_charge"));
    public static final ResourceKey<DamageType> RIDING_SURGE = ResourceKey.create(
            Registries.DAMAGE_TYPE, new ResourceLocation(KnightsEdge.MOD_ID, "riding_surge"));
    public static final ResourceKey<DamageType> PHANTOM_FLURRY = ResourceKey.create(
            Registries.DAMAGE_TYPE, new ResourceLocation(KnightsEdge.MOD_ID, "phantom_flurry"));

    private ActiveSkillDamageTypes() { }

    public static DamageSource phalanx(ServerPlayer owner) {
        return new SkillSource(owner, PHALANX, owner.position());
    }

    public static DamageSource mountedCharge(ServerPlayer owner, Vec3 impactOrigin) {
        return new SkillSource(owner, MOUNTED_CHARGE, impactOrigin);
    }

    public static DamageSource ridingSurge(ServerPlayer owner, Vec3 impactOrigin) {
        return new SkillSource(owner, RIDING_SURGE, impactOrigin);
    }

    public static DamageSource phantomFlurry(ServerPlayer owner, Vec3 impactOrigin) {
        return new SkillSource(owner, PHANTOM_FLURRY, impactOrigin);
    }

    /** Mandatory exclusion in ordinary-attack and kill-enchantment handlers. */
    public static boolean isActiveSkill(DamageSource source) {
        return source.is(PHALANX) || source.is(MOUNTED_CHARGE)
                || source.is(RIDING_SURGE) || source.is(PHANTOM_FLURRY);
    }

    public static ServerPlayer creditOwner(DamageSource source) {
        return source instanceof SkillSource skill ? skill.owner : null;
    }

    // No direct/causing entity: old melee hooks cannot multiply damage or apply poison.
    // Position preserves directional shield blocking. Credit is set on accepted damage.
    private static final class SkillSource extends DamageSource {
        private final ServerPlayer owner;

        private SkillSource(ServerPlayer owner, ResourceKey<DamageType> type, Vec3 position) {
            super(owner.level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(type),
                    position);
            this.owner = owner;
        }
    }
}
