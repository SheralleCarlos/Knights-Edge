package com.sheralle.knightsedge.util;

import net.minecraft.ChatFormatting;
import com.sheralle.knightsedge.event.StanceEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.text.DecimalFormat;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

public class SpearHitFeedbackAggregator {
    private static final DecimalFormat DAMAGE_FORMAT = new DecimalFormat("0.00");
    private static final DecimalFormat MULTIPLIER_FORMAT = new DecimalFormat("0.00");
    private static final DecimalFormat SPEED_FORMAT = new DecimalFormat("0.00");
    private static final int FEEDBACK_TTL_TICKS = 2;

    private final Map<UUID, PendingHitFeedback> pendingFeedback = new HashMap<>();

    public void recordKineticFeedback(
            ServerPlayer player,
            long gameTime,
            float rawDamage,
            float finalDamage,
            double multiplier,
            double forwardRelativeSpeed,
            boolean showKineticActionBar
    ) {
        PendingHitFeedback feedback = pendingFeedback.computeIfAbsent(
                player.getUUID(),
                ignored -> new PendingHitFeedback(player, gameTime, gameTime + FEEDBACK_TTL_TICKS)
        );

        feedback.createdTick = gameTime;
        feedback.expireTick = gameTime + FEEDBACK_TTL_TICKS;
        feedback.showKineticActionBar = showKineticActionBar;
        feedback.hasKinetic = true;
        feedback.rawDamage = rawDamage;
        feedback.finalDamage = finalDamage;
        feedback.multiplier = multiplier;
        feedback.forwardRelativeSpeed = forwardRelativeSpeed;
    }

    public void recordWarHit(ServerPlayer player, float lostHealth, int kills) {
        long tick = player.level().getGameTime();
        PendingHitFeedback feedback = pendingFeedback.computeIfAbsent(player.getUUID(),
                ignored -> new PendingHitFeedback(player, tick, tick + FEEDBACK_TTL_TICKS));
        feedback.createdTick = tick;
        feedback.expireTick = tick + FEEDBACK_TTL_TICKS;
        feedback.warDamage = lostHealth;
        feedback.warKills = kills;
    }

    public void recordPoisonFeedback(
            ServerPlayer player,
            long gameTime,
            int currentPoison,
            int maxPoison,
            boolean poisonPreserved,
            boolean nauseaTriggered
    ) {
        PendingHitFeedback feedback = pendingFeedback.computeIfAbsent(
                player.getUUID(),
                ignored -> new PendingHitFeedback(player, gameTime, gameTime + FEEDBACK_TTL_TICKS)
        );

        feedback.createdTick = gameTime;
        feedback.expireTick = gameTime + FEEDBACK_TTL_TICKS;
        feedback.hasPoison = true;
        feedback.currentPoison = currentPoison;
        feedback.maxPoison = maxPoison;
        feedback.poisonPreserved = poisonPreserved;
        feedback.nauseaTriggered = nauseaTriggered;
    }

    public void flush(Level level) {
        long currentTick = level.getGameTime();
        Iterator<Map.Entry<UUID, PendingHitFeedback>> iterator = pendingFeedback.entrySet().iterator();
        while (iterator.hasNext()) {
            PendingHitFeedback feedback = iterator.next().getValue();
            if (feedback.isExpired(currentTick)) {
                iterator.remove();
                continue;
            }

            if (feedback.createdTick > currentTick) {
                continue;
            }

            if (StanceEvents.isCharging(feedback.player)) {
                iterator.remove();
                continue;
            }

            // Keep hit feedback clean without actionbar damage popups.
            iterator.remove();
        }
    }

    public void cleanupExpired(long gameTime) {
        pendingFeedback.entrySet().removeIf(entry -> entry.getValue().isExpired(gameTime));
    }

    private static Component buildMessage(PendingHitFeedback feedback) {
        if (feedback.showKineticActionBar && feedback.hasKinetic) {
            if (feedback.hasPoison) {
                return Component.translatable(
                        "actionbar.knights_edge.hit_feedback_with_kinetic",
                        formatDamage(feedback.rawDamage),
                        formatDamage(feedback.finalDamage),
                        formatMultiplier(feedback.multiplier),
                        formatSpeed(feedback.forwardRelativeSpeed),
                        feedback.currentPoison,
                        feedback.maxPoison,
                        poisonSuffix(feedback),
                        nauseaSuffix(feedback)
                ).withStyle(ChatFormatting.GOLD);
            }

            return Component.translatable(
                    "actionbar.knights_edge.kinetic_debug",
                    formatDamage(feedback.rawDamage),
                    formatDamage(feedback.finalDamage),
                    formatMultiplier(feedback.multiplier),
                    formatSpeed(feedback.forwardRelativeSpeed)
            ).withStyle(ChatFormatting.GOLD);
        }

        if (feedback.hasPoison) {
            return Component.translatable(
                    "actionbar.knights_edge.hit_feedback_poison_only",
                    feedback.currentPoison,
                    feedback.maxPoison,
                    poisonSuffix(feedback),
                    nauseaSuffix(feedback)
            ).withStyle(ChatFormatting.DARK_GREEN);
        }

        return Component.empty();
    }

    private static String formatDamage(float damage) {
        synchronized (DAMAGE_FORMAT) {
            return DAMAGE_FORMAT.format(damage);
        }
    }

    private static String formatMultiplier(double multiplier) {
        synchronized (MULTIPLIER_FORMAT) {
            return MULTIPLIER_FORMAT.format(multiplier) + "x";
        }
    }

    private static String formatSpeed(double speed) {
        synchronized (SPEED_FORMAT) {
            return SPEED_FORMAT.format(speed);
        }
    }

    private static Component poisonSuffix(PendingHitFeedback feedback) {
        return feedback.poisonPreserved
                ? Component.translatable("actionbar.knights_edge.poison_preserved_suffix")
                : Component.empty();
    }

    private static Component nauseaSuffix(PendingHitFeedback feedback) {
        return feedback.nauseaTriggered
                ? Component.translatable("actionbar.knights_edge.nausea_suffix")
                : Component.empty();
    }

    private static final class PendingHitFeedback {
        private final ServerPlayer player;
        private long createdTick;
        private long expireTick;
        private boolean showKineticActionBar;
        private boolean hasKinetic;
        private int warKills = -1;
        private float warDamage;
        private float rawDamage;
        private float finalDamage;
        private double multiplier;
        private double forwardRelativeSpeed;
        private boolean hasPoison;
        private int currentPoison;
        private int maxPoison;
        private boolean poisonPreserved;
        private boolean nauseaTriggered;

        private PendingHitFeedback(ServerPlayer player, long createdTick, long expireTick) {
            this.player = player;
            this.createdTick = createdTick;
            this.expireTick = expireTick;
        }

        private boolean isExpired(long gameTime) {
            return gameTime > expireTick;
        }
    }
}
