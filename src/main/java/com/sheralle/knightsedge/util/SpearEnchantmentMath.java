package com.sheralle.knightsedge.util;

/** Side-effect-free formulas; no Minecraft runtime is required. */
public final class SpearEnchantmentMath {
    private SpearEnchantmentMath() {
    }

    public static int incrementKills(int kills) {
        return kills < 0 ? 1 : kills == Integer.MAX_VALUE ? kills : kills + 1;
    }

    public static int warSpiritStacks(int kills) {
        return Math.max(0, kills) / 10;
    }

    public static double warSpiritMultiplier(int level, int stacks) {
        int l = Math.max(0, Math.min(3, level));
        int s = Math.max(0, stacks);
        return 1.0D + 0.1D * l * Math.min(s, 3) + 0.04D * l * Math.max(s - 3, 0);
    }

    public static boolean warSpiritExtraWear(double roll) {
        return roll >= 0.0D && roll < 0.8D;
    }

    public static boolean fayuNoWear(double roll) {
        return roll >= 0.0D && roll < 0.05D;
    }

    public static boolean fayuRepair(double roll) {
        return roll >= 0.0D && roll < 0.01D;
    }

    public static int fayuRepairAmount(int maxDurability) {
        return 15 + Math.max(0, maxDurability) / 100;
    }

    public static int repairedDamage(int damage, int maxDurability, int repair) {
        int bounded = Math.max(0, Math.min(Math.max(0, maxDurability), damage));
        return Math.max(0, bounded - Math.max(0, repair));
    }

    public static int balanceCooldownTicks(int level) {
        return 100 - 10 * Math.max(0, Math.min(4, level));
    }
}
