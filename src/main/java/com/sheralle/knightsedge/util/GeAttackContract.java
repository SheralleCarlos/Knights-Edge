package com.sheralle.knightsedge.util;

/** Frozen runtime timings and target displacement from approved GE-ATTACK-FLEX-V002. */
public final class GeAttackContract {
    public static final String REVISION = "GE-ATTACK-FLEX-V002";
    public static final double DURATION_SECONDS = 1.80D;
    public static final double FIRST_START_SECONDS = 0.72D;
    public static final double FIRST_END_SECONDS = 0.88D;
    public static final double SECOND_START_SECONDS = 1.00D;
    public static final double SECOND_END_SECONDS = 1.32D;
    public static final double TICKS_PER_SECOND = 20.0D;

    private static final Displacement FIRST = new Displacement(0.091755D, -0.331024D, 0.162115D);
    private static final Displacement SECOND = new Displacement(0.011315D, 0.012442D, 0.468984D);

    private GeAttackContract() { }

    public static long durationTicks() {
        return (long) Math.ceil(DURATION_SECONDS * TICKS_PER_SECOND);
    }

    public static long damageTickOffset() {
        return Math.max(1L, (long) Math.ceil(FIRST_START_SECONDS * TICKS_PER_SECOND));
    }

    public static long secondDamageTickOffset() {
        return Math.max(damageTickOffset() + 1L, (long) Math.ceil(SECOND_START_SECONDS * TICKS_PER_SECOND));
    }

    /** Minecraft horizontal right for a player yaw (yaw 0 faces +Z). */
    public static HorizontalDirection rightAtYaw(double yawDegrees) {
        if (!Double.isFinite(yawDegrees)) throw new IllegalArgumentException("Non-finite Ge attack yaw");
        double yaw = Math.toRadians(yawDegrees);
        return new HorizontalDirection(-Math.cos(yaw), -Math.sin(yaw));
    }

    public static Displacement displacementAt(double seconds) {
        if (!Double.isFinite(seconds)) throw new IllegalArgumentException("Non-finite Ge attack time");
        double first = progress(seconds, FIRST_START_SECONDS, FIRST_END_SECONDS);
        double second = progress(seconds, SECOND_START_SECONDS, SECOND_END_SECONDS);
        return FIRST.scale(first).add(SECOND.scale(second));
    }

    public static Displacement delta(double previousSeconds, double seconds) {
        return displacementAt(seconds).subtract(displacementAt(previousSeconds));
    }

    private static double progress(double seconds, double start, double end) {
        return Math.max(0.0D, Math.min(1.0D, (seconds - start) / (end - start)));
    }

    public record HorizontalDirection(double x, double z) {
        public HorizontalDirection {
            if (!Double.isFinite(x) || !Double.isFinite(z))
                throw new IllegalArgumentException("Non-finite Ge attack direction");
        }
    }

    /** Player-local displacement: lateral right, vertical up, and horizontal pull toward the player. */
    public record Displacement(double lateral, double vertical, double toward) {
        public Displacement {
            if (!Double.isFinite(lateral) || !Double.isFinite(vertical) || !Double.isFinite(toward))
                throw new IllegalArgumentException("Non-finite Ge attack displacement");
        }

        public Displacement add(Displacement other) {
            return new Displacement(lateral + other.lateral, vertical + other.vertical, toward + other.toward);
        }

        public Displacement subtract(Displacement other) {
            return new Displacement(lateral - other.lateral, vertical - other.vertical, toward - other.toward);
        }

        public Displacement scale(double amount) {
            return new Displacement(lateral * amount, vertical * amount, toward * amount);
        }
    }
}
