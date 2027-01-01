package com.sheralle.knightsedge.util;

/** Active-skill parameters only; these never modify ordinary attacks or item use. */
public final class SpearSkillParameters {
    public static final double PHALANX_REACH = 6.0D;
    public static final float PHALANX_DAMAGE_RATIO = 0.9F;
    public static final double CHARGE_DISTANCE = 7.5D;
    public static final double CHARGE_PATH_HALF_WIDTH = 1.15D;
    public static final double CHARGE_FORWARD_REACH = 1.60D;
    public static final double CHARGE_MIN_DAMAGE_RATIO = 0.60D;
    public static final double HORSE_FREE_PHASE_ACCELERATION = 0.00125D;
    public static final double SHIELD_BREAK_CHANCE = 0.30D;
    public static final double SHIELD_DURABILITY_RATIO = 0.10D;
    // Approved mounted timeline; presentation after DASH never performs an attack.
    public static final int CHARGE_UP_TICKS = 12;
    public static final int CHARGE_DASH_TICKS = 3;
    public static final int CHARGE_THRUST_DELAY_TICKS = 1;
    public static final int CHARGE_THRUST_TICKS = 3;
    // Production mounted_charge .90 -> 1.60 seconds, played at authored speed.
    public static final int CHARGE_RECOVERY_TICKS = 14;
    public static final int CHARGE_REST_BRIDGE_TICKS = 4;
    public static final int CHARGE_END_TAIL_TICKS = CHARGE_RECOVERY_TICKS + CHARGE_REST_BRIDGE_TICKS;
    /** Compatibility name for existing inspectors; mounted timing is now approved. */
    @Deprecated
    public static final int PROVISIONAL_CHARGE_TICKS = CHARGE_DASH_TICKS;
    // PROVISIONAL / UNCONFIRMED: centralized boundaries, awaiting user approval.
    public static final double PROVISIONAL_PHALANX_WIDTH = 3.0D;
    public static final double PROVISIONAL_PHALANX_HEIGHT = 3.0D;
    public static final double PROVISIONAL_PHALANX_KNOCKBACK = 1.5D;
    // Shield disable duration is not specified by V2; vanilla-style provisional value.
    public static final int PROVISIONAL_SHIELD_DISABLE_TICKS = 100;

    public static final double COLLISION_SUBSTEP = 0.1D;
    public static final double EPSILON = 1.0E-6D;
    public static final int MOTION_HISTORY_TICKS = 5;
    // Network cleanup deadline, not additional skill cooldown or movement duration.
    public static final int CONTROL_ACK_TIMEOUT_TICKS = 40;
    // Successful-cast presentation only; no damage, reach, duration or cooldown changes.
    public static final int PHALANX_FEEDBACK_SAMPLES = 6;
    public static final int CHARGE_FEEDBACK_INTERVAL_TICKS = 2;

    private SpearSkillParameters() { }

    /** None/I/II/III/IV = 100/90/80/70/60 ticks; malformed levels clamp. */
    public static int cooldownTicks(int balanceLevel) {
        return 100 - 10 * Math.max(0, Math.min(4, balanceLevel));
    }

    public static int phalanxCooldownTicks(int balanceLevel) {
        return cooldownTicks(balanceLevel) / 5;
    }

    /** Ge Riding Surge cooldown reduction via polearm-wide Balance (-10 ticks / -0.5s per level, min 10t). */
    public static int ridingSurgeCooldownTicks(int baseTicks, int balanceLevel) {
        int clampedBase = Math.max(10, baseTicks);
        int clampedLevel = Math.max(0, Math.min(4, balanceLevel));
        return Math.max(10, clampedBase - 10 * clampedLevel);
    }

    /** Total durability, not remaining durability: vanilla shield 336 -> 34. */
    public static int shieldDurabilityLoss(int maxDamage) {
        return maxDamage <= 0 ? 0 : (int) Math.ceil(maxDamage * SHIELD_DURABILITY_RATIO);
    }

    public static double chargeDamageRatio(double longitudinalDistance) {
        return 1.0D - (1.0D - CHARGE_MIN_DAMAGE_RATIO)
                * Math.max(0.0D, Math.min(1.0D, longitudinalDistance / CHARGE_DISTANCE));
    }

    public static boolean isInPhalanxHorizontalRegion(double forward, double lateral) {
        return forward > 0.0D && forward <= PHALANX_REACH
                && Math.abs(lateral) <= PROVISIONAL_PHALANX_WIDTH / 2.0D;
    }
}
