package com.sheralle.knightsedge.util;

import com.sheralle.knightsedge.network.SpearThrustNetwork.Variant;

/** Markers from the accepted spear_actions.world.json; whole clips keep their existing playback speed. */
public final class SpearThrustTiming {
    public static final double ORDINARY_STRIKE_SECONDS = 0.34D;
    public static final double ORDINARY_CLIP_SECONDS = 1.0D;
    public static final double SHIELD_FIRST_BASH_SECONDS = 0.34D;
    public static final double SHIELD_FIRST_STRIKE_SECONDS = 1.0D;
    public static final double SHIELD_FIRST_CLIP_SECONDS = 1.6D;
    public static final double SHIELD_STRIKE_SECONDS = 0.66D;
    public static final double SHIELD_CLIP_SECONDS = 1.26D;

    private SpearThrustTiming() { }

    public static long window(double delay) {
        if (!Double.isFinite(delay) || delay <= 0 || delay > Integer.MAX_VALUE - 1)
            throw new IllegalArgumentException("Invalid ordinary attack delay");
        return Math.max(1L, (long) Math.ceil(delay));
    }

    public static long actionWindow(double delay, Variant variant) {
        return variant == Variant.GE ? GeAttackContract.durationTicks() : window(delay);
    }

    public static double animationDuration(double delay, Variant variant) {
        if (variant == Variant.GE) return GeAttackContract.durationTicks();
        return variant == Variant.SHIELD_FIRST || variant == Variant.SHIELD_THRUST ? window(delay) : delay;
    }

    public static long strikeOffset(double duration, Variant variant) {
        if (variant == Variant.GE) return GeAttackContract.damageTickOffset();
        double fraction = switch (variant) {
            case SHIELD_FIRST -> SHIELD_FIRST_STRIKE_SECONDS / SHIELD_FIRST_CLIP_SECONDS;
            case SHIELD_THRUST -> SHIELD_STRIKE_SECONDS / SHIELD_CLIP_SECONDS;
            default -> ORDINARY_STRIKE_SECONDS / ORDINARY_CLIP_SECONDS;
        };
        return Math.max(1L, (long) Math.ceil(duration * fraction));
    }

    public static long shieldBashOffset(double duration) {
        double fraction = SHIELD_FIRST_BASH_SECONDS / SHIELD_FIRST_CLIP_SECONDS;
        return Math.max(1L, (long) Math.ceil(duration * fraction));
    }
}
