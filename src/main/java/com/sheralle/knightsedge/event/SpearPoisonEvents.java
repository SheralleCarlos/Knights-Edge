package com.sheralle.knightsedge.event;

import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.registry.ModEnchantments;
import com.sheralle.knightsedge.registry.ModMobEffects;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraftforge.event.AnvilUpdateEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;

import java.util.Locale;
public class SpearPoisonEvents {
    public static final int DEEP_POISON_DURATION_TICKS = 1200;
    private static final int DEEP_POISON_AMPLIFIER = 0;
    private static final int NAUSEA_DURATION_TICKS = 100;
    private static final int NAUSEA_AMPLIFIER = 0;
    private static final double PRESERVE_POISON_CHANCE = 0.50D;
    private static final double NAUSEA_CHANCE = 0.01D;
    private static final Logger LOGGER = LogUtils.getLogger();

    @SubscribeEvent
    public void onAnvilUpdate(AnvilUpdateEvent event) {
        ItemStack left = event.getLeft();
        ItemStack right = event.getRight();
        if (left.isEmpty() || right.isEmpty()) {
            return;
        }

        int rightVenomousLevel = getVenomousLevel(right);
        if (rightVenomousLevel <= 0) {
            return;
        }

        if (!(left.getItem() instanceof SpearItem)) {
            LOGGER.debug(
                    "Venomous anvil block | leftItem={} | rightItem={} | level={} | reason=left_not_mod_weapon",
                    ForgeRegistries.ITEMS.getKey(left.getItem()),
                    ForgeRegistries.ITEMS.getKey(right.getItem()),
                    rightVenomousLevel
            );
            event.setOutput(ItemStack.EMPTY);
            event.setCost(0);
            event.setMaterialCost(0);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onLivingDamage(LivingDamageEvent event) {
        if (event.getEntity().level().isClientSide() || event.isCanceled()
                || !Float.isFinite(event.getAmount()) || event.getAmount() <= 0.0F) {
            return;
        }

        LivingEntity target = event.getEntity();

        if (!event.getSource().is(DamageTypes.PLAYER_ATTACK)
                || !(event.getSource().getEntity() instanceof Player player) || event.getSource().getDirectEntity() != player) {
            return;
        }

        if (player instanceof ServerPlayer serverPlayer && SpearThrustEvents.defersPoison(serverPlayer, target)) return;
        applyPoison(player, target, player.getMainHandItem());
    }

    /** Call once only after a dedicated skill's hurt returned true. Returns actual load spent. */
    public static int afterSkillDamage(ServerPlayer player, LivingEntity target, ItemStack skillStack,
                                       float healthAndAbsorptionBefore) {
        float after = target.getHealth() + target.getAbsorptionAmount();
        if (player.level().isClientSide() || !player.isAlive() || !target.isAlive() || target.isRemoved()
                || target.level() != player.level() || player.getMainHandItem() != skillStack
                || skillStack.isEmpty() || !Float.isFinite(healthAndAbsorptionBefore)
                || !Float.isFinite(after) || after >= healthAndAbsorptionBefore) return 0;
        return applyPoison(player, target, skillStack);
    }

    private static int applyPoison(Player player, LivingEntity target, ItemStack mainHandItem) {
        if (!(mainHandItem.getItem() instanceof SpearItem spearItem)) {
            return 0;
        }

        int venomousLevel = spearItem.getVenomousLevel(mainHandItem);
        if (venomousLevel <= 0) {
            return 0;
        }

        long currentTick = player.level().getGameTime();
        boolean targetAlreadyPoisoned = target.hasEffect(ModMobEffects.DEEP_POISON.get());
        double preserveChance = PRESERVE_POISON_CHANCE;
        int currentPoison = spearItem.getCurrentPoisonAmount(mainHandItem);
        if (currentPoison <= 0) {
            if (player instanceof ServerPlayer serverPlayer) {
                SpearCombatEvents.getHitFeedbackAggregator().recordPoisonFeedback(
                        serverPlayer,
                        currentTick,
                        0,
                        spearItem.getEffectivePoisonCapacity(mainHandItem),
                        false,
                        false
                );
            }
            LOGGER.debug(
                    "Deep poison apply skipped | player={} | target={} | item={} | reason=no_poison_remaining | venomousLevel={} | preserveBaseChance={} | preserveBonusChance={} | preserveChance={} | preserveRoll=n/a | preserveTriggered=false | targetAlreadyPoisoned={} | poisonBefore=0 | poisonAfter=0 | poisonConsumed=false | nauseaRoll=n/a | nauseaTriggered=false",
                    player.getScoreboardName(),
                    target.getScoreboardName(),
                    mainHandItem.getItem(),
                    venomousLevel,
                    formatDouble(PRESERVE_POISON_CHANCE),
                    formatDouble(0.0D),
                    formatDouble(preserveChance),
                    targetAlreadyPoisoned
            );
            return 0;
        }

        double nauseaRoll = player.level().random.nextDouble();
        boolean nauseaTriggered = nauseaRoll < NAUSEA_CHANCE;
        if (nauseaTriggered) {
            target.addEffect(new MobEffectInstance(
                    MobEffects.CONFUSION,
                    NAUSEA_DURATION_TICKS,
                    NAUSEA_AMPLIFIER
            ));
        }

        int poisonBefore = currentPoison;
        double preserveRoll = player.level().random.nextDouble();
        boolean preserveTriggered = targetAlreadyPoisoned && preserveRoll < preserveChance;
        boolean poisonConsumed = !preserveTriggered;
        int remainingPoison = poisonConsumed ? spearItem.consumePoison(mainHandItem, 1) : poisonBefore;

        target.addEffect(new MobEffectInstance(
                ModMobEffects.DEEP_POISON.get(),
                DEEP_POISON_DURATION_TICKS,
                DEEP_POISON_AMPLIFIER
        ));

        if (player instanceof ServerPlayer serverPlayer) {
                SpearCombatEvents.getHitFeedbackAggregator().recordPoisonFeedback(
                    serverPlayer,
                    currentTick,
                    remainingPoison,
                    spearItem.getEffectivePoisonCapacity(mainHandItem),
                    !poisonConsumed,
                    nauseaTriggered
            );
        }

        LOGGER.debug(
                "Deep poison applied | player={} | target={} | item={} | venomousLevel={} | preserveBaseChance={} | preserveBonusChance={} | preserveChance={} | preserveRoll={} | preserveTriggered={} | targetAlreadyPoisoned={} | poisonBefore={} | poisonAfter={} | poisonConsumed={} | durationTicks={} | amplifier={} | nauseaRoll={} | nauseaTriggered={}",
                player.getScoreboardName(),
                target.getScoreboardName(),
                mainHandItem.getItem(),
                venomousLevel,
                formatDouble(PRESERVE_POISON_CHANCE),
                formatDouble(0.0D),
                formatDouble(preserveChance),
                formatDouble(preserveRoll),
                preserveTriggered,
                targetAlreadyPoisoned,
                poisonBefore,
                remainingPoison,
                poisonConsumed,
                DEEP_POISON_DURATION_TICKS,
                DEEP_POISON_AMPLIFIER,
                formatDouble(nauseaRoll),
                nauseaTriggered
        );
        return poisonConsumed ? 1 : 0;
    }

    private static int getVenomousLevel(ItemStack stack) {
        return EnchantmentHelper.getEnchantments(stack).getOrDefault(ModEnchantments.VENOMOUS.get(), 0);
    }

    private static String formatDouble(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }
}
