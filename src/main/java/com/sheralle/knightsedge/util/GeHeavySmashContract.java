package com.sheralle.knightsedge.util;

/** Fixed Ge heavy-smash timing; intentionally has no held or charged phase. */
public final class GeHeavySmashContract {
    public static final int WINDUP_TICKS = 30;
    public static final int RECOVERY_TICKS = 22;
    public static final int ACTION_TICKS = WINDUP_TICKS + RECOVERY_TICKS;

    private GeHeavySmashContract() { }

    public static double animationSeconds(double elapsedTicks) {
        if (!Double.isFinite(elapsedTicks)) throw new IllegalArgumentException("Non-finite heavy-smash time");
        double elapsed = Math.max(0.0D, Math.min(ACTION_TICKS, elapsedTicks));
        return elapsed / GeAttackContract.TICKS_PER_SECOND;
    }
}
