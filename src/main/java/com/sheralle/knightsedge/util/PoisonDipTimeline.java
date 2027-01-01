package com.sheralle.knightsedge.util;

/** Pure visual schedule inside the existing 100-tick refill transaction. */
public final class PoisonDipTimeline {
    public static final int DURATION_TICKS = 100;
    public static final int FALL_START = 18;
    public static final int SOAK_START = 34;
    public static final int WITHDRAW_START = 73;
    private PoisonDipTimeline() { }

    public enum Direction {
        NORTH_EAST("north_east"), NORTH_WEST("north_west"),
        SOUTH_EAST("south_east"), SOUTH_WEST("south_west");
        public final String suffix;
        Direction(String suffix) { this.suffix = suffix; }
    }

    public record Frame(String clip, double seconds) { }

    public static Frame frame(double elapsedTicks, Direction direction) {
        if (!Double.isFinite(elapsedTicks) || direction == null) throw new IllegalArgumentException("Invalid dip clock");
        double tick = Math.max(0, Math.min(DURATION_TICKS, elapsedTicks));
        if (tick < FALL_START) return new Frame("poison.dip", tick / 20);
        if (tick < SOAK_START) return new Frame("poison.fall_" + direction.suffix, (tick - FALL_START) / 20);
        if (tick < WITHDRAW_START) return new Frame("poison.soak_" + direction.suffix, ((tick - SOAK_START) / 20) % 1.6D);
        return new Frame("poison.withdraw_" + direction.suffix, (tick - WITHDRAW_START) / 20);
    }
}
