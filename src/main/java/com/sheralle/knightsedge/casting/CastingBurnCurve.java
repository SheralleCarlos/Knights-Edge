package com.sheralle.knightsedge.casting;

/** Registered burn ticks are fuel units; this curve controls units consumed per tick. */
public final class CastingBurnCurve {
    public static final double MIN_MULTIPLIER = 1;
    public static final double MAX_MULTIPLIER = 6.5;
    private static final double[] CENTERS = {.063, .197, .346, .581, .716, .913};
    private static final double[] WIDTHS = {.018, .043, .012, .061, .021, .027};
    private static final double[] WEIGHTS = {.29, .47, .62, .38, .81, .97};
    public record Domain(int minimumC, int maximumC) {
        public Domain {
            if (minimumC < 0 || maximumC <= minimumC)
                throw new IllegalArgumentException("Burn curve requires 0 <= minimum < maximum");
        }
    }

    private CastingBurnCurve() {}

    public static double multiplier(double degrees, Domain domain) {
        if (!Double.isFinite(degrees) || degrees < 0 || domain == null)
            throw new IllegalArgumentException("Finite temperature and burn domain required");
        double u = Math.max(0, Math.min(1,
                (degrees - domain.minimumC()) / (domain.maximumC() - (double)domain.minimumC())));
        if (u == 0) return MIN_MULTIPLIER;
        if (u == 1) return MAX_MULTIPLIER;
        // The endpoint warp is C2; overlapping analytic features avoid fixed stage boundaries.
        double v = u * u * u * (10 + u * (-15 + 6 * u));
        double trend = .23 * v + .31 * v * v + .17 * v * v * v;
        for (int i = 0; i < CENTERS.length; i++) {
            double low = sigmoid(-CENTERS[i] / WIDTHS[i]);
            double high = sigmoid((1 - CENTERS[i]) / WIDTHS[i]);
            trend += WEIGHTS[i] * (sigmoid((v - CENTERS[i]) / WIDTHS[i]) - low) / (high - low);
        }
        double ripple = v * (1 - v) * (.4 * Math.sin(47 * v + 1.1 * Math.sin(13 * v))
                + .18 * Math.sin(89 * v + 3.2 * Math.cos(7 * v)));
        return Math.max(MIN_MULTIPLIER, Math.min(MAX_MULTIPLIER,
                MIN_MULTIPLIER + (MAX_MULTIPLIER - MIN_MULTIPLIER) * trend / 4.25 + ripple));
    }

    private static double sigmoid(double value) { return 1 / (1 + Math.exp(-value)); }

    /** An estimate at the current temperature, not a promise about future cooling or stoking. */
    public static long estimatedTicks(double remainingUnits, double degrees, Domain domain) {
        if (!Double.isFinite(remainingUnits) || remainingUnits < 0)
            throw new IllegalArgumentException("Finite nonnegative remaining fuel required");
        double estimate = Math.ceil(remainingUnits / multiplier(degrees, domain));
        if (estimate >= 0x1p63) throw new IllegalArgumentException("Burn estimate overflow");
        return (long)estimate;
    }
}
