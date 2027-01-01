package com.sheralle.knightsedge.util;

/** Pure, deterministic geometry and damage constants for ordinary Ge attacks. */
public final class GeCombatMath {
    public static final double REACH = 6.0D;
    public static final double ARC_WIDTH_AT_MAX_REACH = 2.4D;
    public static final double HALF_ARC_ANGLE_RADIANS = halfArcAngle(REACH);

    public static final double FIRST_STAGE_MULTIPLIER = 0.9D;
    public static final double SECOND_STAGE_MULTIPLIER = 0.6D;
    public static final double HEAVY_MULTIPLIER = 1.8D;
    public static final double BASE_DAMAGE_MULTIPLIER = 1.1D;

    private GeCombatMath() { }

    public static double geBaseDamage(double spearBaseDamage) {
        requireFiniteNonNegative(spearBaseDamage, "spearBaseDamage");
        return spearBaseDamage * BASE_DAMAGE_MULTIPLIER;
    }

    public static double halfArcAngle(double reach) {
        if (!Double.isFinite(reach) || reach <= 0.0D)
            throw new IllegalArgumentException("reach must be finite and positive");
        return Math.atan(ARC_WIDTH_AT_MAX_REACH / (2.0D * reach));
    }

    /** Returns the full lateral width of the attack cone at the supplied forward distance. */
    public static double arcWidth(double distance) {
        requireFiniteNonNegative(distance, "distance");
        return 2.0D * distance * Math.tan(HALF_ARC_ANGLE_RADIANS);
    }

    /**
     * Cosine falloff over the angular distance from the attack center line.
     * The center is exactly 1 and either edge (or anything outside it) is exactly 0.
     */
    public static double angleFalloff(double angleRadians) {
        return angleFalloff(angleRadians, REACH);
    }

    public static double angleFalloff(double angleRadians, double reach) {
        if (!Double.isFinite(angleRadians)) return 0.0D;
        double normalized = Math.abs(angleRadians) / halfArcAngle(reach);
        if (normalized >= 1.0D - 1.0E-12D) return 0.0D;
        return Math.cos(normalized * Math.PI * 0.5D);
    }

    public static double coneFalloff(double directionDot, double reach) {
        if (!Double.isFinite(directionDot)) return 0.0D;
        double dot = Math.max(-1.0D, Math.min(1.0D, directionDot));
        return angleFalloff(Math.acos(dot), reach);
    }

    public static double stageMultiplier(int stage) {
        return switch (stage) {
            case 1 -> FIRST_STAGE_MULTIPLIER;
            case 2 -> SECOND_STAGE_MULTIPLIER;
            default -> throw new IllegalArgumentException("Ge ordinary stage must be 1 or 2: " + stage);
        };
    }

    private static void requireFiniteNonNegative(double value, String name) {
        if (!Double.isFinite(value) || value < 0.0D)
            throw new IllegalArgumentException(name + " must be finite and non-negative");
    }
}
