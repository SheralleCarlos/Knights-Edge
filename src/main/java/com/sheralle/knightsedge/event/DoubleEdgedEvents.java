package com.sheralle.knightsedge.event;

import com.sheralle.knightsedge.config.KnightsEdgeConfig;
import com.sheralle.knightsedge.damage.ModDamageTypes;
import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.registry.ModEnchantments;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.List;

public class DoubleEdgedEvents {
    private static final double SPLASH_RADIUS = 2.0D;
    private static final float SPLASH_DAMAGE_RATIO = 0.3F;
    private static final float BACKLASH_DAMAGE_RATIO = 0.2F;

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onLivingHurt(LivingHurtEvent event) {
        if (event.getEntity().level().isClientSide() || event.isCanceled() || event.getAmount() <= 0.0F) {
            return;
        }

        DamageSource source = event.getSource();
        if (!source.is(DamageTypes.PLAYER_ATTACK) || source.isIndirect() || ModDamageTypes.isDoubleEdgedDamage(source)) {
            return;
        }

        if (!(source.getEntity() instanceof Player player) || source.getDirectEntity() != player) {
            return;
        }

        ItemStack mainHandItem = player.getMainHandItem();
        if (!(mainHandItem.getItem() instanceof SpearItem)) {
            return;
        }

        if (EnchantmentHelper.getItemEnchantmentLevel(ModEnchantments.DOUBLE_EDGED.get(), mainHandItem) <= 0) {
            return;
        }

        float resolvedDamage = event.getAmount();
        if (resolvedDamage <= 0.0F) {
            return;
        }

        applyBehindSplashDamage(player, event.getEntity(), resolvedDamage);
        tryApplyBacklash(player, resolvedDamage);
    }

    private static void applyBehindSplashDamage(Player player, LivingEntity primaryTarget, float resolvedDamage) {
        if (!(player.level() instanceof ServerLevel serverLevel)) {
            return;
        }

        float splashDamage = resolvedDamage * SPLASH_DAMAGE_RATIO;
        if (splashDamage <= 0.0F) {
            return;
        }

        AABB searchBounds = player.getBoundingBox().inflate(SPLASH_RADIUS);
        List<LivingEntity> nearbyEntities = serverLevel.getEntitiesOfClass(
                LivingEntity.class,
                searchBounds,
                entity -> entity.isAlive() && entity != player && entity != primaryTarget && isBehindPlayer(player, entity)
        );

        if (nearbyEntities.isEmpty()) {
            return;
        }

        DamageSource splashSource = ModDamageTypes.doubleEdgedSplash(serverLevel.registryAccess());
        for (LivingEntity entity : nearbyEntities) {
            entity.hurt(splashSource, splashDamage);
        }
    }

    private static void tryApplyBacklash(Player player, float resolvedDamage) {
        if (!(player.level() instanceof ServerLevel serverLevel)) {
            return;
        }

        double backlashChance = KnightsEdgeConfig.getDoubleEdgedSelfDamageChance();
        if (backlashChance <= 0.0D || serverLevel.random.nextDouble() >= backlashChance) {
            return;
        }

        float backlashDamage = resolvedDamage * BACKLASH_DAMAGE_RATIO;
        if (backlashDamage <= 0.0F) {
            return;
        }

        player.hurt(ModDamageTypes.doubleEdgedBacklash(serverLevel.registryAccess()), backlashDamage);
    }

    private static boolean isBehindPlayer(Player player, Entity entity) {
        Vec3 look = player.getLookAngle();
        Vec3 horizontalLook = new Vec3(look.x, 0.0D, look.z);
        if (horizontalLook.lengthSqr() < 1.0E-6D) {
            horizontalLook = Vec3.directionFromRotation(0.0F, player.getYRot());
        }

        Vec3 toEntity = entity.position().subtract(player.position());
        Vec3 horizontalOffset = new Vec3(toEntity.x, 0.0D, toEntity.z);
        double distanceSquared = horizontalOffset.lengthSqr();
        if (distanceSquared <= 1.0E-6D || distanceSquared > SPLASH_RADIUS * SPLASH_RADIUS) {
            return false;
        }

        return horizontalOffset.normalize().dot(horizontalLook.normalize()) < 0.0D;
    }
}
