package com.sheralle.knightsedge.event;

import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.config.KnightsEdgeConfig;
import com.sheralle.knightsedge.damage.ModDamageTypes;
import com.sheralle.knightsedge.damage.ActiveSkillDamageTypes;
import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.registry.ModEnchantments;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraftforge.event.AnvilUpdateEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;

import java.util.Locale;
import java.util.Map;

public class UndeadRepairEvents {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int BASE_REPAIR_AMOUNT = 3;
    private static final double LEVEL_FOUR_EXTRA_CHANCE = 0.03D;
    private static final ResourceKey<DamageType> STANCE_DAMAGE = ResourceKey.create(
            Registries.DAMAGE_TYPE, new ResourceLocation("knights_edge", "stance"));

    @SubscribeEvent
    public void onAnvilUpdate(AnvilUpdateEvent event) {
        ItemStack left = event.getLeft();
        ItemStack right = event.getRight();
        if (left.isEmpty() || right.isEmpty()) {
            return;
        }

        int rightUndeadRepairLevel = getUndeadRepairLevel(right);
        if (rightUndeadRepairLevel <= 0) {
            return;
        }

        if (!(left.getItem() instanceof SpearItem)) {
            LOGGER.debug(
                    "Undead repair anvil block | leftItem={} | rightItem={} | level={} | reason=left_not_spear",
                    ForgeRegistries.ITEMS.getKey(left.getItem()),
                    ForgeRegistries.ITEMS.getKey(right.getItem()),
                    rightUndeadRepairLevel
            );
            event.setOutput(ItemStack.EMPTY);
            event.setCost(0);
            event.setMaterialCost(0);
        }
    }

    @SubscribeEvent
    public void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }

        LivingEntity target = event.getEntity();
        DamageSource source = event.getSource();
        if (ModDamageTypes.isDoubleEdgedDamage(source) || source.is(STANCE_DAMAGE)
                || ActiveSkillDamageTypes.isActiveSkill(source)) {
            return;
        }

        Entity sourceEntity = source.getEntity();
        Entity directEntity = source.getDirectEntity();
        Player player = resolveKillerPlayer(target, sourceEntity);

        String skipReason = null;
        MobType targetMobType = target.getMobType();
        ItemStack mainHandItem = ItemStack.EMPTY;
        boolean isSpear = false;
        int undeadRepairLevel = 0;
        double configBaseChance = KnightsEdgeConfig.UNDEAD_REPAIR_BASE_CHANCE.get();
        double calculatedChance = 0.0D;
        double roll = -1.0D;
        boolean triggered = false;
        int oldDamage = -1;
        int newDamage = -1;
        int repairedAmount = 0;
        boolean extraTriggered = false;

        if (player == null) {
            skipReason = "no_player_killer";
        } else {
            mainHandItem = player.getMainHandItem();
            isSpear = mainHandItem.getItem() instanceof SpearItem;
            if (!isSpear) {
                skipReason = "main_hand_not_spear";
            } else {
                undeadRepairLevel = getUndeadRepairLevel(mainHandItem);
                if (undeadRepairLevel <= 0) {
                    skipReason = "undead_repair_level_zero";
                } else if (targetMobType != MobType.UNDEAD) {
                    skipReason = "target_not_undead";
                } else {
                    oldDamage = mainHandItem.getDamageValue();
                    if (oldDamage <= 0) {
                        newDamage = oldDamage;
                        skipReason = "full_durability";
                    } else {
                        calculatedChance = computeRepairChance(configBaseChance, undeadRepairLevel);
                        roll = player.level().random.nextDouble();
                        triggered = roll < calculatedChance;
                        // Draw independently, including when the base roll fails or repairs to full.
                        boolean extraSuccess = undeadRepairLevel >= 4
                                && player.level().random.nextDouble() < LEVEL_FOUR_EXTRA_CHANCE;

                        if (!triggered) {
                            newDamage = oldDamage;
                            skipReason = "chance_failed";
                        } else {
                            newDamage = Math.max(0, oldDamage - BASE_REPAIR_AMOUNT);
                            mainHandItem.setDamageValue(newDamage);
                            repairedAmount = oldDamage - newDamage;
                        }
                        if (extraSuccess && newDamage > 0) {
                            int extraNewDamage = Math.max(0, newDamage - 1);
                            int extraAmount = newDamage - extraNewDamage;
                            mainHandItem.setDamageValue(extraNewDamage);
                            newDamage = extraNewDamage;
                            extraTriggered = extraAmount > 0;
                            skipReason = "extra_repaired";
                        }
                    }
                }
            }
        }

        if (skipReason == null) {
            skipReason = triggered ? "repaired" : "completed";
        }

        if (LOGGER.isDebugEnabled() && (targetMobType == MobType.UNDEAD || player != null)) {
            logRepairDiagnostics(
                    target,
                    sourceEntity,
                    directEntity,
                    player,
                    mainHandItem,
                    isSpear,
                    undeadRepairLevel,
                    configBaseChance,
                    calculatedChance,
                    roll,
                    triggered,
                    oldDamage,
                    newDamage,
                    repairedAmount,
                    extraTriggered,
                    skipReason
            );
        }
    }

    private static Player resolveKillerPlayer(LivingEntity target, Entity sourceEntity) {
        if (sourceEntity instanceof Player player) {
            return player;
        }

        return target.getKillCredit() instanceof Player player ? player : null;
    }

    private static double computeRepairChance(double baseChance, int enchantmentLevel) {
        double clampedBaseChance = Mth.clamp(baseChance, 0.0D, 1.0D);
        double repairChance = clampedBaseChance + (enchantmentLevel - 1) * (clampedBaseChance - 0.01D);
        return Mth.clamp(repairChance, 0.0D, 1.0D);
    }

    private static int getUndeadRepairLevel(ItemStack stack) {
        for (Map.Entry<Enchantment, Integer> entry : EnchantmentHelper.getEnchantments(stack).entrySet()) {
            if (entry.getKey() == ModEnchantments.UNDEAD_REPAIR.get()) {
                return entry.getValue();
            }
        }

        return 0;
    }

    private static void logRepairDiagnostics(
            LivingEntity target,
            Entity sourceEntity,
            Entity directEntity,
            Player player,
            ItemStack mainHandItem,
            boolean isSpear,
            int undeadRepairLevel,
            double configBaseChance,
            double calculatedChance,
            double roll,
            boolean triggered,
            int oldDamage,
            int newDamage,
            int repairedAmount,
            boolean extraTriggered,
            String skipReason
    ) {
        LOGGER.debug(
                "Undead repair debug | eventFired=true | targetEntityType={} | targetMobType={} | sourceEntityClass={} | sourceEntityId={} | directEntityClass={} | directEntityId={} | killerPlayer={} | mainHandItem={} | isSpear={} | undeadRepairLevel={} | baseChance={} | calculatedChance={} | roll={} | triggered={} | oldDamage={} | newDamage={} | repairedAmount={} | extraTriggered={} | skipReason={}",
                target.getType(),
                target.getMobType(),
                sourceEntity == null ? "null" : sourceEntity.getClass().getSimpleName(),
                sourceEntity == null ? -1 : sourceEntity.getId(),
                directEntity == null ? "null" : directEntity.getClass().getSimpleName(),
                directEntity == null ? -1 : directEntity.getId(),
                player == null ? "null" : player.getScoreboardName(),
                mainHandItem.isEmpty() ? "empty" : String.valueOf(ForgeRegistries.ITEMS.getKey(mainHandItem.getItem())),
                isSpear,
                undeadRepairLevel,
                formatDouble(configBaseChance),
                formatDouble(calculatedChance),
                roll < 0.0D ? "n/a" : formatDouble(roll),
                triggered,
                oldDamage,
                newDamage,
                repairedAmount,
                extraTriggered,
                skipReason
        );
    }

    private static String formatDouble(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }
}
