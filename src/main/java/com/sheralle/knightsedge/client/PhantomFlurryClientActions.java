package com.sheralle.knightsedge.client;

import com.sheralle.knightsedge.item.GeItem;
import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.network.PhantomFlurryNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.client.event.InputEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Client-side input & 3-beat rapid thrust animation overlay for Spear Phantom Flurry (Shift+RMB). */
final class PhantomFlurryClientActions {
    private static final Map<UUID, Long> STARTED = new HashMap<>();
    private static long clock;

    private PhantomFlurryClientActions() { }

    static void init() {
        PhantomFlurryNetwork.setClientReceiver(trigger -> STARTED.compute(trigger.playerId(),
                (id, prev) -> (prev != null && clock - prev <= 10) ? prev : clock));
    }

    static void tick() {
        if (Minecraft.getInstance().isPaused()) return;
        clock++;
        STARTED.entrySet().removeIf(e -> clock - e.getValue() > PhantomFlurryNetwork.TOTAL_TICKS + 4);
        Minecraft mc = Minecraft.getInstance();
        Player p = mc.player;
        if (p != null && STARTED.containsKey(p.getUUID())
                && (StanceClientActions.hasVisual(p) || ShieldSpearClientActions.groundPriority(p)
                || PhalanxClientActions.showing(p) || p.isPassenger() || p.isFallFlying()
                || !(p.getMainHandItem().getItem() instanceof SpearItem))) {
            STARTED.remove(p.getUUID());
        }
    }

    static void clear() { STARTED.clear(); }

    static boolean onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND) return false;
        Minecraft mc = Minecraft.getInstance();
        Player p = mc.player;
        if (p == null || p.isPassenger() || p.isFallFlying()
                || !(p.getMainHandItem().getItem() instanceof SpearItem)
                || p.getMainHandItem().getItem() instanceof GeItem
                || ShieldSpearClientActions.groundPriority(p)
                || StanceClientActions.hasVisual(p)
                || active(p)
                || SpearThrustClientActions.active(p)
                || p.getCooldowns().isOnCooldown(p.getMainHandItem().getItem())) return false;
        // Support BOTH triggers:
        // 1) RLMB (hold Phalanx RMB brace + tap LMB) -> upgrades straight into Phantom Flurry!
        // 2) Shift+RMB (original crouched flurry cast; preserves PoisonCauldron block dipping).
        boolean rlmbTrigger = event.isAttack() && PhalanxClientActions.holdingForFlurry();
        boolean shiftRmbTrigger = event.isUseItem() && p.isShiftKeyDown() && !p.isUsingItem()
                && !PhalanxClientActions.showing(p)
                && (mc.hitResult == null || mc.hitResult.getType() != HitResult.Type.BLOCK);
        if (!rlmbTrigger && !shiftRmbTrigger) return false;
        if (rlmbTrigger) {
            PhalanxClientActions.handoffToFlurry();
        }
        // Start immediately on client to eliminate the 1-frame Phalanx -> idle -> PhantomFlurry flash!
        STARTED.put(p.getUUID(), clock);
        event.setCanceled(true);
        event.setSwingHand(false);
        if (mc.gameMode != null) mc.gameMode.stopDestroyBlock();
        PhantomFlurryNetwork.sendCast();
        return true;
    }

    static boolean active(LivingEntity entity) {
        if (entity == null || !entity.isAlive() || entity.isPassenger() || entity.isFallFlying()
                || !(entity.getMainHandItem().getItem() instanceof SpearItem)
                || entity.getMainHandItem().getItem() instanceof GeItem) return false;
        Long start = STARTED.get(entity.getUUID());
        return start != null && clock - start < PhantomFlurryNetwork.TOTAL_TICKS;
    }

    static String renderOwner(LivingEntity entity) {
        if (!active(entity)) return null;
        Long start = STARTED.get(entity.getUUID());
        return start == null ? null : "phantom-flurry:" + start;
    }

    static float visualTicks(LivingEntity entity, float partial) {
        if (!active(entity)) return -1.0F;
        Long start = STARTED.get(entity.getUUID());
        if (start == null) return -1.0F;
        float t = clock - start + partial;
        return (t >= 0.0F && t < PhantomFlurryNetwork.TOTAL_TICKS) ? t : -1.0F;
    }

    static int activeBurstBeat(LivingEntity entity, float partial) {
        float t = visualTicks(entity, partial);
        if (t < 0.0F) return 0;
        if (t >= 4.2F && t <= 6.6F) return 1;
        if (t >= 8.2F && t <= 10.6F) return 2;
        if (t >= 12.2F && t <= 16.0F) return 3;
        return 0;
    }

    static SpearAnimationSamples.Sample sample(LivingEntity entity, float partial) {
        if (!active(entity)) return null;
        Long start = STARTED.get(entity.getUUID());
        if (start == null) return null;
        float t = clock - start + partial;
        if (t < 0.0F || t >= PhantomFlurryNetwork.TOTAL_TICKS) return null;
        // Stable ready-guard base frame (eliminates underlying thrust clip push-pull twitch!).
        SpearAnimationSamples.Sample base = SpearOrdinaryAnimation.sample("thrust", 0.22F);
        if (base == null) return null;

        // Crisp 22t (1.10s) 3-beat flurry matching HIT_TICKS={6,10,15} & toPhantomFlurryFlexPose:
        // Smooth 4.0t entry, fast 4-5t beat cadence with strong side-coil, smooth 6.0t exit!
        float w1 = snapBeat(t, 4.0F, 5.5F, 6.5F, 8.2F);
        float w2 = snapBeat(t, 8.0F, 9.5F, 10.5F, 12.2F);
        float w3 = snapBeat(t, 12.0F, 14.2F, 16.0F, 21.8F);
        float draw1 = snapBeat(t, 0.4F, 2.8F, 3.8F, 4.8F) * 0.22F;
        float draw2 = snapBeat(t, 6.6F, 7.6F, 8.0F, 8.8F) * 0.20F;
        float draw3 = snapBeat(t, 10.6F, 11.6F, 12.0F, 12.9F) * 0.24F;
        float punch = Math.max(w1 * 0.38F, Math.max(w2 * 0.40F, w3 * 0.52F))
                - Math.max(draw1, Math.max(draw2, draw3));
        // Tight focused spread around crosshair (+X = screen-left, +Y = screen-down in sample space).
        float offX = w1 * 0.028F - w2 * 0.028F;
        float offY = w1 * 0.018F - w2 * 0.018F;
        float yawDeg = -w1 * 2.6F + w2 * 2.6F;
        float pitchDeg = w1 * 1.8F - w2 * 1.8F;
        Quaternionf aimDelta = new Quaternionf().rotationYXZ(
                (float) Math.toRadians(yawDeg), (float) Math.toRadians(pitchDeg), 0.0F);
        SpearAnimationSamples.Sample flurry = SpearErgonomics.coupleTwoHandLunge(
                base, aimDelta, new Vector3f(offX, offY, -punch));
        // Smooth entry/exit blend directly with live refined idle/crouch_idle (ZERO 1-frame snap!).
        float inW = smooth(t / 4.0F);
        float outW = smooth((PhantomFlurryNetwork.TOTAL_TICKS - t) / 6.0F);
        float env = inW * outW;
        if (env >= 0.999F) return flurry;
        boolean crouch = SpearOrdinaryClientActions.crouching(entity);
        float secs = (entity.tickCount + partial) / 20.0F;
        SpearAnimationSamples.Sample rest = SpearOrdinaryAnimation.sample(crouch ? "crouch_idle" : "idle", secs);
        return rest == null ? flurry : rest.blend(flurry, env);
    }

    private static float smooth(float v) {
        float t = Mth.clamp(v, 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    /** Asymmetric snap envelope: explosive burst (t0->t1), clean flat taut impact hold (t1->t2), smooth retract (t2->t3). */
    private static float snapBeat(float t, float t0, float t1, float t2, float t3) {
        if (t <= t0 || t >= t3) return 0.0F;
        if (t < t1) {
            float k = (t - t0) / (t1 - t0);
            float u = 1.0F - k;
            return 1.0F - u * u * u;
        }
        if (t <= t2) return 1.0F;
        float k = (t - t2) / (t3 - t2);
        return 1.0F - k * k * (3.0F - 2.0F * k);
    }
}
