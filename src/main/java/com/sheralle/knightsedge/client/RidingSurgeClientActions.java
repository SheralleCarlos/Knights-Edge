package com.sheralle.knightsedge.client;

import com.sheralle.knightsedge.item.GeItem;
import com.sheralle.knightsedge.network.RidingSurgeNetwork;
import com.sheralle.knightsedge.registry.ModEnchantments;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraftforge.client.event.InputEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Client-side input & 10-tick mounted / 16-tick elytra crescent cleave visual for Ge (LMB left & RMB right). */
final class RidingSurgeClientActions {
    private static final int MOUNTED_PULSE_TICKS = 10;
    private static final int ELYTRA_PULSE_TICKS = 16;
    private static int pulseTicks(boolean flight) { return flight ? ELYTRA_PULSE_TICKS : MOUNTED_PULSE_TICKS; }
    private static final Map<UUID, Cast> CASTS = new HashMap<>();
    private static long clock;

    private RidingSurgeClientActions() { }

    static void init() {
        RidingSurgeNetwork.setClientReceiver(trigger -> CASTS.put(
                trigger.playerId(), new Cast(clock, trigger.flight(), trigger.leftSlash())));
    }

    static void tick() {
        if (Minecraft.getInstance().isPaused()) return;
        clock++;
        CASTS.entrySet().removeIf(e -> clock - e.getValue().start > pulseTicks(e.getValue().flight()) + 4);
    }

    static void clear() { CASTS.clear(); }

    static boolean onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        Player p = mc.player;
        if (!event.isUseItem() || p == null || (!p.isPassenger() && !p.isFallFlying())) return false;
        ItemStack stack = p.getMainHandItem();
        if (!(stack.getItem() instanceof GeItem)) return false;
        // Mounted Ge always allows RMB Right crescent slash (plain or Riding Surge); Elytra RMB requires Riding Surge.
        if (p.isFallFlying() && EnchantmentHelper.getItemEnchantmentLevel(ModEnchantments.RIDING_SURGE.get(), stack) <= 0) {
            return false;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
        RidingSurgeNetwork.sendCast(false);
        return true;
    }

    static boolean active(LivingEntity entity) {
        if (entity == null || !entity.isAlive() || !(entity.getMainHandItem().getItem() instanceof GeItem)) return false;
        Cast c = CASTS.get(entity.getUUID());
        if (c == null || clock - c.start >= pulseTicks(c.flight)) return false;
        return c.flight ? entity.isFallFlying() : entity.isPassenger();
    }

    static String renderOwner(LivingEntity entity) {
        if (!active(entity)) return null;
        Cast c = CASTS.get(entity.getUUID());
        return c == null ? null : "riding-surge:" + c.start + ":" + c.flight + ":" + c.leftSlash;
    }

    static float visualProgress(LivingEntity entity, float partial, boolean flight) {
        return visualProgress(entity, partial, flight, false);
    }

    static float visualProgress(LivingEntity entity, float partial, boolean flight, boolean leftSlash) {
        if (!active(entity)) return -1.0F;
        Cast c = CASTS.get(entity.getUUID());
        if (c == null || c.flight != flight || c.leftSlash != leftSlash) return -1.0F;
        float t = clock - c.start + partial;
        int dur = pulseTicks(c.flight);
        return (t >= 0.0F && t < dur) ? t / dur : -1.0F;
    }

    static SpearAnimationSamples.Sample sample(LivingEntity entity, float partial) {
        if (!active(entity)) return null;
        Cast c = CASTS.get(entity.getUUID());
        if (c == null) return null;
        float t = clock - c.start + partial;
        int dur = pulseTicks(c.flight);
        if (t < 0.0F || t >= dur) return null;
        String clip = c.flight ? "elytra_attack_hold" : "mounted_attack_hold";
        float secs = (entity.tickCount + partial) / 20.0F;
        SpearAnimationSamples.Sample raw = SpearOrdinaryAnimation.sample(clip, secs);
        if (raw == null) return null;
        // Start/end smoothly from the live refined Ge cavalry/glide pose (zero entry/exit snap!).
        float move = c.flight
                ? (float) entity.getDeltaMovement().length()
                : Mth.clamp(entity.getVehicle() != null
                        ? (float) entity.getVehicle().getDeltaMovement().horizontalDistance() * 3.0F
                        : entity.walkAnimation.speed(partial), 0.0F, 1.0F);
        SpearAnimationSamples.Sample base = c.flight
                ? SpearErgonomics.refineFlightSample(raw, secs, move, true, true)
                : SpearErgonomics.refineMountedSample(raw, secs, move, true);

        float u = t / dur;
        // Clean 18t (0.90s) LOW horizontal cavalry/wingtip crescent cleave (NO sky flagpole!):
        float armYaw, armPitch, armRoll, torsoYaw, torsoPitch;
        if (u <= 0.22F) {
            float k = easeOutCubic(u / 0.22F);
            armYaw = Mth.lerp(k, 0.0F, -54.0F);
            armPitch = Mth.lerp(k, 0.0F, 6.0F);
            armRoll = Mth.lerp(k, 0.0F, 18.0F);
            torsoYaw = Mth.lerp(k, 0.0F, -34.0F);
            torsoPitch = Mth.lerp(k, 0.0F, -5.0F);
        } else if (u <= 0.50F) {
            float rk = (u - 0.22F) / 0.28F;
            float k = (float) Math.pow(rk, 2.3D);
            armYaw = Mth.lerp(k, -54.0F, 58.0F);
            armPitch = Mth.lerp(k, 6.0F, 14.0F);
            armRoll = Mth.lerp(k, 18.0F, -28.0F);
            torsoYaw = Mth.lerp(k, -34.0F, 40.0F);
            torsoPitch = Mth.lerp(k, -5.0F, 16.0F);
        } else if (u <= 0.66F) {
            float k = smooth((u - 0.50F) / 0.16F);
            armYaw = Mth.lerp(k, 58.0F, 66.0F);
            armPitch = Mth.lerp(k, 14.0F, 16.0F);
            armRoll = Mth.lerp(k, -28.0F, -32.0F);
            torsoYaw = Mth.lerp(k, 40.0F, 44.0F);
            torsoPitch = Mth.lerp(k, 16.0F, 18.0F);
        } else {
            float k = smooth((u - 0.66F) / 0.34F);
            armYaw = Mth.lerp(k, 66.0F, 0.0F);
            armPitch = Mth.lerp(k, 16.0F, 0.0F);
            armRoll = Mth.lerp(k, -32.0F, 0.0F);
            torsoYaw = Mth.lerp(k, 44.0F, 0.0F);
            torsoPitch = Mth.lerp(k, 18.0F, 0.0F);
        }
        float env = smooth(u / 0.10F) * smooth((1.0F - u) / 0.18F);
        float sideSign = c.leftSlash ? -1.0F : 1.0F;
        armYaw *= env * sideSign; armPitch *= env; armRoll *= env * sideSign; torsoYaw *= env * sideSign; torsoPitch *= env;
        // MC Y-down: +rotateY turns right (-X), +rotateX pitches chest FORWARD (-Z)!
        Quaternionf torsoTurn = new Quaternionf()
                .rotateY((float) Math.toRadians(-torsoYaw))
                .rotateX((float) Math.toRadians(torsoPitch));
        Quaternionf armSwing = new Quaternionf()
                .rotateY((float) Math.toRadians(-armYaw))
                .rotateX((float) Math.toRadians(armPitch))
                .rotateZ((float) Math.toRadians(armRoll));
        return SpearErgonomics.coupleTorsoAndRightHandWeapon(base, torsoTurn, armSwing, c.flight);
    }

    private static float easeOutCubic(float v) {
        float t = 1.0F - Mth.clamp(v, 0.0F, 1.0F);
        return 1.0F - t * t * t;
    }

    private static float smooth(float v) {
        float t = Mth.clamp(v, 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    private record Cast(long start, boolean flight, boolean leftSlash) { }
}
