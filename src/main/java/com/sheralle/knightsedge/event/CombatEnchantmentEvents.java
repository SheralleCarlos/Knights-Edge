package com.sheralle.knightsedge.event;

import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.registry.ModEnchantments;
import com.sheralle.knightsedge.util.SpearEnchantmentMath;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class CombatEnchantmentEvents {
    public static final String WAR_SPIRIT_KILLS_TAG = "KnightsEdgeWarSpiritKills";
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<UUID, Attack> ATTACKS = new HashMap<>();
    private static final Map<UUID, Integer> SUPPRESSED = new HashMap<>();

    /** Skills must use their own damage type, never playerAttack. */
    public static boolean isOrdinaryMeleeSource(DamageSource source) {
        return source.is(DamageTypes.PLAYER_ATTACK) && !source.isIndirect()
                && source.getEntity() instanceof Player
                && source.getDirectEntity() == source.getEntity();
    }

    /** Optional extra guard for synchronous skill execution, including nested skill calls. */
    public static void runWithoutCombatEnchantments(Player player, Runnable action) {
        UUID id = player.getUUID();
        invalidateAttack(player);
        SUPPRESSED.merge(id, 1, Integer::sum);
        try {
            action.run();
        } finally {
            int depth = SUPPRESSED.getOrDefault(id, 1) - 1;
            if (depth == 0) {
                SUPPRESSED.remove(id);
            } else {
                SUPPRESSED.put(id, depth);
            }
            invalidateAttack(player);
        }
    }

    public static void invalidateAttack(Player player) {
        ATTACKS.remove(player.getUUID());
    }

    public static int getWarSpiritKills(ItemStack stack) {
        return stack.hasTag() ? Math.max(0, stack.getTag().getInt(WAR_SPIRIT_KILLS_TAG)) : 0;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public void onAttack(AttackEntityEvent event) {
        Player player = event.getEntity();
        if (player.level().isClientSide()) {
            return;
        }
        invalidateAttack(player);
        ItemStack stack = player.getMainHandItem();
        if (!event.isCanceled() && !SUPPRESSED.containsKey(player.getUUID())
                && stack.getItem() instanceof SpearItem && event.getTarget() instanceof LivingEntity target) {
            ATTACKS.put(player.getUUID(), new Attack(player, target, stack));
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onHurt(LivingHurtEvent event) {
        if (event.getEntity().level().isClientSide() || event.getAmount() <= 0
                || !isOrdinaryMeleeSource(event.getSource())) {
            return;
        }
        Player player = (Player) event.getSource().getEntity();
        Attack attack = matching(player, event.getEntity(), player.getMainHandItem());
        if (attack == null || attack.source != null) {
            return;
        }
        attack.source = event.getSource();
        attack.hurtEvent = event;
        double multiplier = SpearEnchantmentMath.warSpiritMultiplier(attack.warLevel,
                SpearEnchantmentMath.warSpiritStacks(getWarSpiritKills(attack.stack)));
        event.setAmount((float) (event.getAmount() * multiplier));
        if (attack.warLevel > 0) {
            LOGGER.debug("Combat enchantments | player={} | target={} | warMultiplier={}",
                    player.getScoreboardName(), attack.target.getId(), multiplier);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onDeath(LivingDeathEvent event) {
        if (event.getEntity().level().isClientSide() || !isOrdinaryMeleeSource(event.getSource())) {
            return;
        }
        Player player = (Player) event.getSource().getEntity();
        Attack attack = matching(player, event.getEntity(), player.getMainHandItem());
        if (attack != null && attack.source == event.getSource()) {
            // Death precedes Item.hurtEnemy. Do not spend durability or repair here.
            attack.deathEvent = event;
        }
    }

    public static void hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        if (attacker.level().isClientSide()) {
            return;
        }
        Attack attack = attacker instanceof Player player ? matching(player, target, stack) : null;
        if (attacker instanceof Player player) {
            invalidateAttack(player);
        }
        int wear = 1;
        boolean noWear = false;
        int repair = 0;
        if (attack != null && attack.hurtEvent != null
                && !attack.hurtEvent.isCanceled() && attack.hurtEvent.getAmount() > 0) {
            if (attack.warLevel > 0 && SpearEnchantmentMath.warSpiritExtraWear(attacker.getRandom().nextDouble())) {
                wear++;
            }
            if (attack.deathEvent != null && !attack.deathEvent.isCanceled() && target.isDeadOrDying()) {
                if (attack.warLevel > 0 && target instanceof Enemy) {
                    int kills = SpearEnchantmentMath.incrementKills(getWarSpiritKills(stack));
                    stack.getOrCreateTag().putInt(WAR_SPIRIT_KILLS_TAG, kills);
                    LOGGER.debug("Combat enchantments | player={} | warKills={} | stacks={}",
                            attacker.getScoreboardName(), kills, SpearEnchantmentMath.warSpiritStacks(kills));
                }
                if (attack.fayu) {
                    // Independent draws even when the first succeeds.
                    noWear = SpearEnchantmentMath.fayuNoWear(attacker.getRandom().nextDouble());
                    if (SpearEnchantmentMath.fayuRepair(attacker.getRandom().nextDouble())) {
                        repair = SpearEnchantmentMath.fayuRepairAmount(stack.getMaxDamage());
                    }
                }
            }
            if (attack.warLevel > 0 && attacker instanceof net.minecraft.server.level.ServerPlayer player) {
                SpearCombatEvents.getHitFeedbackAggregator().recordWarHit(player,
                        Math.max(0F, attack.initialHealth - target.getHealth()), getWarSpiritKills(stack));
            }
        }
        int before = stack.getDamageValue();
        // Apply earned repair before the single break-capable call, protecting the last durability point.
        if (repair > 0) {
            stack.setDamageValue(SpearEnchantmentMath.repairedDamage(before, stack.getMaxDamage(), repair));
        }
        if (!noWear) {
            stack.hurtAndBreak(wear, attacker, entity -> entity.broadcastBreakEvent(EquipmentSlot.MAINHAND));
        }
        if (attack != null && (attack.warLevel > 0 || attack.fayu)) {
            LOGGER.debug("Combat enchantments | player={} | target={} | wear={} | fayuNoWear={} | repair={} | before={} | after={} | broken={}",
                    attacker.getScoreboardName(), target.getId(), wear, noWear, repair, before,
                    stack.getDamageValue(), stack.isEmpty());
        }
    }

    private static Attack matching(Player player, LivingEntity target, ItemStack stack) {
        Attack attack = ATTACKS.get(player.getUUID());
        return attack != null && !SUPPRESSED.containsKey(player.getUUID())
                && attack.player == player && attack.target == target && attack.stack == stack
                && player.getMainHandItem() == stack && !stack.isEmpty()
                && attack.tick == player.level().getGameTime() ? attack : null;
    }

    @SubscribeEvent
    public void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase == TickEvent.Phase.END && !event.level.isClientSide()) {
            ATTACKS.values().removeIf(attack -> attack.player.level() == event.level);
        }
    }

    private static final class Attack {
        private final Player player;
        private final LivingEntity target;
        private final ItemStack stack;
        private final long tick;
        private final int warLevel;
        private final float initialHealth;
        private final boolean fayu;
        private DamageSource source;
        private LivingHurtEvent hurtEvent;
        private LivingDeathEvent deathEvent;

        private Attack(Player player, LivingEntity target, ItemStack stack) {
            this.player = player;
            this.target = target;
            this.initialHealth = target.getHealth();
            this.stack = stack;
            this.tick = player.level().getGameTime();
            this.warLevel = EnchantmentHelper.getItemEnchantmentLevel(ModEnchantments.WAR_SPIRIT.get(), stack);
            this.fayu = EnchantmentHelper.getItemEnchantmentLevel(ModEnchantments.FAYU.get(), stack) > 0;
        }
    }
}
