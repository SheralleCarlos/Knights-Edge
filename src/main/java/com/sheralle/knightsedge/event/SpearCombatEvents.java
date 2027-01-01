package com.sheralle.knightsedge.event;

import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.config.KnightsEdgeConfig;
import com.sheralle.knightsedge.item.GeItem;
import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.util.PlayerMotionTracker;
import com.sheralle.knightsedge.util.SpearCombatMath;
import com.sheralle.knightsedge.util.SpearHitFeedbackAggregator;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import org.slf4j.Logger;

import java.text.DecimalFormat;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

public class SpearCombatEvents {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int ATTACK_CONTEXT_TTL_TICKS = 0;
    private static final int PLAYER_MOTION_HISTORY_TICKS = 5;
    private static final DecimalFormat MULTIPLIER_FORMAT = new DecimalFormat("0.00");
    private static final DecimalFormat DAMAGE_FORMAT = new DecimalFormat("0.00");
    private static final DecimalFormat SPEED_FORMAT = new DecimalFormat("0.000");
    private static final SpearHitFeedbackAggregator HIT_FEEDBACK_AGGREGATOR = new SpearHitFeedbackAggregator();

    private final Map<UUID, PendingSpearAttack> pendingAttacks = new HashMap<>();
    private final Map<UUID, ResolvedKineticAttack> resolvedAttacks = new HashMap<>();
    private final PlayerMotionTracker playerMotionTracker = new PlayerMotionTracker(PLAYER_MOTION_HISTORY_TICKS);

    @SubscribeEvent
    public void onAttackEntity(AttackEntityEvent event) {
        Player player = event.getEntity();
        if (player.level().isClientSide()) {
            return;
        }

        if (!(player.getMainHandItem().getItem() instanceof SpearItem) || !ordinaryKineticEligible(player)) {
            pendingAttacks.remove(player.getUUID());
            return;
        }

        Entity target = event.getTarget();
        long currentTick = player.level().getGameTime();
        Vec3 playerMotion = playerMotionTracker.getBestRecentMotion(player, currentTick);
        Vec3 targetMotion = target instanceof Player targetPlayer
                ? playerMotionTracker.getBestRecentMotion(targetPlayer, currentTick)
                : SpearCombatMath.computeMotion3D(target);
        double playerSpeed3D = SpearCombatMath.computeSpeed3D(playerMotion);
        double targetSpeed3D = SpearCombatMath.computeSpeed3D(targetMotion);
        Vec3 attackDir = SpearCombatMath.computeAttackLineDirection(
                player.getEyePosition(),
                target.getBoundingBox().getCenter(),
                player.getLookAngle()
        );
        double relativeSpeed3D = SpearCombatMath.computeRelativeSpeed3D(attackDir, playerMotion, targetMotion);
        double kineticMultiplier = SpearCombatMath.computeKineticMultiplier(relativeSpeed3D);
        LOGGER.debug("Spear kinetic attack context | player={} | target={} | tick={} | flying={} | mounted={} | dir={} | playerMotion={} | targetMotion={} | relative3D={} | multiplier={}",
                player.getUUID(), target.getUUID(), currentTick, player.isFallFlying(), player.isPassenger(),
                attackDir, playerMotion, targetMotion, relativeSpeed3D, kineticMultiplier);
        long expireTick = currentTick + ATTACK_CONTEXT_TTL_TICKS;

        pendingAttacks.put(
                player.getUUID(),
                new PendingSpearAttack(
                        target.getId(),
                        kineticMultiplier,
                        relativeSpeed3D,
                        playerSpeed3D,
                        targetSpeed3D,
                        currentTick,
                        expireTick
                )
        );
    }

    @SubscribeEvent
    public void onLivingHurt(LivingHurtEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }

        DamageSource source = event.getSource();
        if (!source.is(DamageTypes.PLAYER_ATTACK) || source.isIndirect()
                || !(source.getEntity() instanceof Player player) || source.getDirectEntity() != player) {
            return;
        }

        if (!(player.getMainHandItem().getItem() instanceof SpearItem) || !ordinaryKineticEligible(player)) {
            pendingAttacks.remove(player.getUUID());
            return;
        }

        PendingSpearAttack pendingAttack = pendingAttacks.get(player.getUUID());
        if (pendingAttack == null) {
            return;
        }

        long currentTick = player.level().getGameTime();
        long contextAgeTicks = currentTick - pendingAttack.createdTick();
        if (pendingAttack.isExpired(currentTick) || pendingAttack.targetId() != event.getEntity().getId()) {
            if (KnightsEdgeConfig.shouldLogKineticDebug()) {
                LOGGER.info(
                        "Spear kinetic debug | player={} | skipReason={} | targetId={} | contextTargetId={} | contextAgeTicks={}",
                        player.getScoreboardName(),
                        pendingAttack.isExpired(currentTick) ? "expired_context" : "target_mismatch",
                        event.getEntity().getId(),
                        pendingAttack.targetId(),
                        contextAgeTicks
                );
            }
            pendingAttacks.remove(player.getUUID());
            return;
        }

        float rawDamage = event.getAmount();
        float finalDamage = (float) (rawDamage * pendingAttack.kineticMultiplier());
        if (!Float.isFinite(finalDamage) || finalDamage <= 0) {
            pendingAttacks.remove(player.getUUID());
            return;
        }
        event.setAmount(finalDamage);
        pendingAttacks.remove(player.getUUID());

        if (player instanceof ServerPlayer serverPlayer) {
            resolvedAttacks.put(player.getUUID(), new ResolvedKineticAttack(serverPlayer, source,
                    event.getEntity().getId(), event.getEntity().getHealth() + event.getEntity().getAbsorptionAmount(),
                    rawDamage, finalDamage, pendingAttack));
        }

        if (KnightsEdgeConfig.shouldLogKineticDebug()) {
            LOGGER.info(
                    "Spear kinetic debug | player={} | rawDamage={} | finalDamage={} | multiplier={} | forwardRelativeSpeed={} | playerSpeed3D={} | targetSpeed3D={} | contextAgeTicks={}",
                    player.getScoreboardName(),
                    formatDamage(rawDamage),
                    formatDamage(finalDamage),
                    formatMultiplier(pendingAttack.kineticMultiplier()),
                    formatSpeed(pendingAttack.forwardRelativeSpeed()),
                    formatSpeed(pendingAttack.playerSpeedXZ()),
                    formatSpeed(pendingAttack.targetSpeedXZ()),
                    contextAgeTicks
                );
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public void onKineticDamageAccepted(LivingDamageEvent event) {
        if (event.getEntity().level().isClientSide() || !(event.getSource().getEntity() instanceof ServerPlayer player)) return;
        ResolvedKineticAttack attack = resolvedAttacks.get(player.getUUID());
        if (attack == null || attack.source != event.getSource() || attack.targetId != event.getEntity().getId()) return;
        resolvedAttacks.remove(player.getUUID());
        // Forge fires this after armor/resistance/absorption; reject canceled or fully negated hits.
        boolean absorbed = event.getEntity().getHealth() + event.getEntity().getAbsorptionAmount() < attack.before;
        if (event.isCanceled() || !Float.isFinite(event.getAmount()) || event.getAmount() <= 0 && !absorbed) return;
        if (attack.context.isExpired(player.level().getGameTime())) return;
        recordKineticFeedback(player, attack.raw, attack.requested,
                attack.context.kineticMultiplier(), attack.context.forwardRelativeSpeed());
        LOGGER.debug("Accepted spear kinetic damage | player={} | target={} | requested={} | finalHealthDamage={} | absorbed={}",
                player.getUUID(), event.getEntity().getUUID(), attack.requested, event.getAmount(), absorbed);
    }

    public static void recordKineticFeedback(ServerPlayer player, float raw, float requested, double multiplier, double relative) {
        if (!Float.isFinite(raw) || !Float.isFinite(requested) || raw <= 0 || requested <= 0
                || !Double.isFinite(multiplier) || !Double.isFinite(relative)) return;
        HIT_FEEDBACK_AGGREGATOR.recordKineticFeedback(player, player.level().getGameTime(),
                raw, requested, multiplier, relative, KnightsEdgeConfig.shouldShowKineticDebugActionBar());
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.player.level().isClientSide()) {
            return;
        }

        playerMotionTracker.record(event.player, event.player.level().getGameTime());
    }

    @SubscribeEvent
    public void cleanupExpiredContexts(net.minecraftforge.event.TickEvent.LevelTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END || event.level.isClientSide()) {
            return;
        }

        long currentTick = event.level.getGameTime();
        playerMotionTracker.cleanup(currentTick);
        HIT_FEEDBACK_AGGREGATOR.cleanupExpired(currentTick);
        Iterator<Map.Entry<UUID, PendingSpearAttack>> iterator = pendingAttacks.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, PendingSpearAttack> entry = iterator.next();
            if (entry.getValue().isExpired(currentTick)) {
                iterator.remove();
            }
        }
        resolvedAttacks.values().removeIf(attack -> attack.context.isExpired(currentTick));
        HIT_FEEDBACK_AGGREGATOR.flush(event.level);
    }

    public static SpearHitFeedbackAggregator getHitFeedbackAggregator() {
        return HIT_FEEDBACK_AGGREGATOR;
    }

    private static boolean ordinaryKineticEligible(Player player) {
        return player.getMainHandItem().getItem() instanceof SpearItem
                && !(player.getMainHandItem().getItem() instanceof GeItem);
    }

    private static String formatMultiplier(double multiplier) {
        synchronized (MULTIPLIER_FORMAT) {
            return MULTIPLIER_FORMAT.format(multiplier) + "x";
        }
    }

    private static String formatDamage(float damage) {
        synchronized (DAMAGE_FORMAT) {
            return DAMAGE_FORMAT.format(damage);
        }
    }

    private static String formatSpeed(double speed) {
        synchronized (SPEED_FORMAT) {
            return SPEED_FORMAT.format(speed);
        }
    }

    private record PendingSpearAttack(
            int targetId,
            double kineticMultiplier,
            double forwardRelativeSpeed,
            double playerSpeedXZ,
            double targetSpeedXZ,
            long createdTick,
            long expireTick
    ) {
        private boolean isExpired(long gameTime) {
            return gameTime > expireTick;
        }
    }

    private record ResolvedKineticAttack(ServerPlayer player, DamageSource source, int targetId, float before,
                                        float raw, float requested, PendingSpearAttack context) { }
}
