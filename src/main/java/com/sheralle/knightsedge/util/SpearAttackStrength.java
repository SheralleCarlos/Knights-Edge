package com.sheralle.knightsedge.util;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import java.lang.reflect.Field;

/** Narrow access to the vanilla counter, not a second damage formula or global cooldown. */
public final class SpearAttackStrength {
    // MC 1.20.1 LivingEntity.attackStrengthTicker (official aQ -> SRG f_20922_).
    private static final Field COUNTER = ObfuscationReflectionHelper.findField(LivingEntity.class, "f_20922_");

    private SpearAttackStrength() { }

    public static void set(ServerPlayer player, long ticks) {
        try { COUNTER.setInt(player, (int) Math.min(Integer.MAX_VALUE, Math.max(0L, ticks))); }
        catch (IllegalAccessException error) { throw new IllegalStateException("Cannot access spear attack counter", error); }
    }
}
