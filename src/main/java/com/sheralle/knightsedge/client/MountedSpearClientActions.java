package com.sheralle.knightsedge.client;

import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.network.MountedChargeNetwork;
import com.sheralle.knightsedge.network.RidingSurgeNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import java.lang.reflect.Method;
import java.lang.reflect.InvocationTargetException;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Mounted LMB repeats vanilla attacks at existing cooldown; RMB requires authoritative status. */
public final class MountedSpearClientActions {
    private static final Method START_ATTACK = ObfuscationReflectionHelper.findMethod(Minecraft.class, "m_202354_");
    private static long nextRepeat;
    private static double lastAttackAt = -100.0D;
    private static long pendingSwingAttackSeq = -1L;
    private static long attackSeq = 0L;
    private static final Map<UUID, Charge> CHARGES = new HashMap<>();
    private static final Map<UUID, Long> ENDED = new HashMap<>();
    private static ClientLevel world;
    private static long clock;
    private static Held held;
    private static boolean latched;

    private MountedSpearClientActions() { }

    public static void init() {
        MountedChargeNetwork.setClientReceiver(MountedSpearClientActions::receive);
    }

    private static boolean rider(Player player) {
        return player != null && player.isAlive() && !player.isSpectator() && !player.isSleeping()
                && player.isPassenger() && !player.isFallFlying() && !player.isUsingItem()
                && player.getMainHandItem().getItem() instanceof SpearItem;
    }

    private static boolean localContext() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null && mc.player != null && mc.screen == null && mc.isWindowActive()
                && !mc.isPaused() && mc.player.containerMenu == mc.player.inventoryMenu;
    }

    private static void checkWorld() {
        ClientLevel current = Minecraft.getInstance().level;
        if (world != current) {
            clear();
            world = current;
        }
    }

    public static void clear() {
        held = null;
        pendingSwingAttackSeq = -1L;
        CHARGES.clear();
        ENDED.clear();
        latched = Minecraft.getInstance().options.keyAttack.isDown();
    }

    public static void tick() {
        if (Minecraft.getInstance().isPaused()) return;
        clock++;
        checkWorld();
        if (!Minecraft.getInstance().options.keyAttack.isDown()) release();
        if (held != null) {
            boolean geItem = com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(held.item.getDefaultInstance());
            if (!heldValid()) held = null;
            // A08 fix: check elapsed since latest attack (clock - lastAttackAt >= 13) so repeat mounted thrusts never cut off early!
            else if (!geItem && held.releaseRequested && (clock - lastAttackAt) >= 13.0D) held = null;
            else if (geItem && held.releaseRequested && !held.ending && (clock - lastAttackAt) >= 10.0D) {
                held.from = heldPose(Minecraft.getInstance().getFrameTime());
                held.ending = true;
                held.endedAt = clock;
            } else if (geItem && held.ending && elapsed(held.endedAt, 0) >= SpearOrdinaryAnimation.length("mounted_attack_end")) held = null;
        }
        Minecraft mc = Minecraft.getInstance();
        // S07 fix: fire mounted spear air-swing sound at tick +3.5 (aligned with 3.64-6.24t forward drive, not 312ms early at tick 0!).
        if (pendingSwingAttackSeq == attackSeq && mc.player != null && rider(mc.player)
                && !com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(mc.player.getMainHandItem())
                && (clock - lastAttackAt) >= 3.0D) {
            pendingSwingAttackSeq = -1L;
            SpearOrdinaryClientActions.playMobileAirSwing(mc.player);
        }
        // Mounted Ge LMB hold-to-repeat uses the server-authoritative trajectory-synced left crescent sweep.
        if (localContext() && rider(mc.player)
                && com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(mc.player.getMainHandItem())
                && mc.options.keyAttack.isDown() && charge(mc.player) == null
                && clock >= nextRepeat && mc.player.getAttackStrengthScale(0) >= 1) {
            nextRepeat = clock + repeatDelay(mc.player);
            lastAttackAt = clock;
            attackSeq++;
            RidingSurgeNetwork.sendCast(true);
        }
        if (heldValid() && !held.ending && mc.options.keyAttack.isDown() && clock >= nextRepeat
                && !com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(mc.player.getMainHandItem())
                && mc.hitResult != null && mc.hitResult.getType() != HitResult.Type.BLOCK
                && mc.player.getAttackStrengthScale(0) >= 1) {
            nextRepeat = clock + repeatDelay(mc.player);
            lastAttackAt = clock;
            attackSeq++;
            pendingSwingAttackSeq = attackSeq;
            try { START_ATTACK.invoke(mc); }
            catch (IllegalAccessException | InvocationTargetException exception) {
                cancelHeld();
                throw new IllegalStateException("Mounted vanilla attack dispatch failed", exception);
            }
        }
        CHARGES.entrySet().removeIf(entry -> {
            Charge charge = entry.getValue();
            Player player = world == null ? null : world.getPlayerByUUID(entry.getKey());
            if (clock - charge.received > 60 || player != null && !matches(charge, player)
                    || player == Minecraft.getInstance().player && !localContext()) {
                ENDED.merge(entry.getKey(), charge.status.sequence(), Math::max);
                return true;
            }
            return false;
        });
    }

    private static long repeatDelay(Player player) {
        double ticks = player.getCurrentItemAttackStrengthDelay();
        return Double.isFinite(ticks) && ticks > 0 ? Math.max(1, (long) Math.ceil(ticks)) : 20;
    }

    /** Held visual does not restart when another normal cooldown attack is dispatched. */
    public static boolean onInput(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isAttack()) return false;
        checkWorld();
        Minecraft mc = Minecraft.getInstance();
        if (!rider(mc.player)) return false;
        if (charge(mc.player) != null) {
            event.setCanceled(true);
            event.setSwingHand(false);
            return true;
        }
        // Mounted Ge LMB: cancel vanilla tick-0 single-target hit and dispatch trajectory-synced left crescent sweep.
        if (com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(mc.player.getMainHandItem())) {
            if (!localContext()) return false;
            event.setCanceled(true);
            event.setSwingHand(false);
            if (clock >= nextRepeat && mc.player.getAttackStrengthScale(0) >= 1) {
                latched = true;
                nextRepeat = clock + repeatDelay(mc.player);
                lastAttackAt = clock;
                attackSeq++;
                RidingSurgeNetwork.sendCast(true);
            }
            return true;
        }
        boolean lookingDownBlock = mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.BLOCK
                && mc.player.getXRot() >= 15.0F;
        if (!localContext() || !SpearOrdinaryAnimation.available()
                || mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.BLOCK && !lookingDownBlock) return false;
        if (latched) {
            if (clock >= nextRepeat && mc.player.getAttackStrengthScale(0) >= 1) {
                nextRepeat = clock + repeatDelay(mc.player);
                lastAttackAt = clock;
                attackSeq++;
                if (com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(mc.player.getMainHandItem())) {
                    SpearOrdinaryClientActions.playMobileAirSwing(mc.player);
                } else {
                    pendingSwingAttackSeq = attackSeq;
                }
                return false;
            }
            event.setCanceled(true);
            event.setSwingHand(false);
            return true;
        }
        // Reject rapid tap-reclick while vanilla weapon cooldown or anti-retrigger delay is active!
        if (clock < nextRepeat || mc.player.getAttackStrengthScale(0) < 1) {
            event.setCanceled(true);
            event.setSwingHand(false);
            return true;
        }
        latched = true;
        nextRepeat = clock + repeatDelay(mc.player);
        lastAttackAt = clock;
        attackSeq++;
        if (com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(mc.player.getMainHandItem())) {
            SpearOrdinaryClientActions.playMobileAirSwing(mc.player);
        } else {
            pendingSwingAttackSeq = attackSeq;
        }
        held = new Held(mc.player, mc.player.getInventory().selected, mc.player.getMainHandItem().getItem(),
                mc.player.getVehicle().getUUID(), clock);
        return false;
    }

    public static void release() {
        latched = false;
        if (held != null && !held.ending && heldValid()) {
            boolean geItem = com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(held.item.getDefaultInstance());
            if (!geItem) {
                held.releaseRequested = true;
                if ((clock - lastAttackAt) >= 13.0D) held = null;
                return;
            }
            if (geItem && (clock - lastAttackAt) < 10.0D) {
                held.releaseRequested = true;
                return;
            }
            held.from = heldPose(Minecraft.getInstance().getFrameTime());
            held.ending = true;
            held.endedAt = clock;
        }
    }

    public static void cancelHeld() { held = null; }

    static boolean isQuickCombatTap() {
        return held != null && (clock - held.started) < 10;
    }

    private static boolean heldValid() {
        Minecraft mc = Minecraft.getInstance();
        return held != null && held.player == mc.player && localContext() && rider(mc.player)
                && world == mc.level && mc.player.getInventory().selected == held.slot
                && mc.player.getMainHandItem().getItem() == held.item
                && mc.player.getVehicle().getUUID().equals(held.mount)
                && charge(mc.player) == null && SpearOrdinaryAnimation.available();
    }

    private static void receive(MountedChargeNetwork.Status status) {
        checkWorld();
        if (world == null || !world.dimension().location().equals(status.dimension()) || status.sequence() <= 0) return;
        UUID id = status.playerId();
        if (status.sequence() <= ENDED.getOrDefault(id, 0L)) return;
        Charge old = CHARGES.get(id);
        if (old != null && old.status.sequence() > status.sequence()) return;
        if (old != null && old.status.sequence() == status.sequence()) {
            if (status.phase().ordinal() < old.status.phase().ordinal()
                    || status.serverTick() < old.status.serverTick()
                    || status.sessionStartTick() != old.status.sessionStartTick()
                    || status.entityId() != old.status.entityId() || status.mountEntityId() != old.status.mountEntityId()
                    || !status.mountId().equals(old.status.mountId())) return;
            if (status.phase() == old.status.phase() && status.phaseStartTick() != old.status.phaseStartTick()) return;
        }
        if (status.phase() == MountedChargeNetwork.Phase.END || status.phase() == MountedChargeNetwork.Phase.CANCEL) {
            ENDED.merge(id, status.sequence(), Math::max);
            CHARGES.remove(id);
            return;
        }
        if (status.sessionStartTick() > status.phaseStartTick() || status.phaseStartTick() > status.serverTick()) return;
        Charge next = new Charge(status, clock);
        if (old != null && old.status.sequence() == status.sequence() && old.status.phase() == status.phase()) {
            next.elapsed = Math.max(next.elapsed, old.elapsed + clock - old.received);
        }
        Player player = world.getPlayerByUUID(id);
        if (player != null && !matches(next, player) || player == Minecraft.getInstance().player && !localContext()) {
            ENDED.merge(id, status.sequence(), Math::max);
            CHARGES.remove(id);
            return;
        }
        CHARGES.put(id, next);
        if (player == Minecraft.getInstance().player) {
            held = null;
            latched = Minecraft.getInstance().options.keyAttack.isDown();
            SpearOrdinaryClientActions.clear();
        }
    }

    private static boolean matches(Charge charge, Player player) {
        Entity mount = player.getVehicle();
        return rider(player) && player.getId() == charge.status.entityId()
                && (mount instanceof Horse || mount instanceof Pig)
                && mount.getId() == charge.status.mountEntityId() && mount.getUUID().equals(charge.status.mountId());
    }

    private static Charge charge(Player player) {
        if (player == null || world != Minecraft.getInstance().level) return null;
        Charge state = CHARGES.get(player.getUUID());
        return state != null && matches(state, player) && clock - state.received <= 60
                && (state.status.actionEndTick() < 0 || state.status.serverTick() + clock - state.received
                < state.status.actionEndTick())
                && (player != Minecraft.getInstance().player || localContext()) ? state : null;
    }

    static boolean mountedSpearIdle(LivingEntity entity) {
        if (!(entity instanceof Player player) || !rider(player) || !SpearOrdinaryAnimation.available()) return false;
        Entity mount = player.getVehicle();
        if (!(mount instanceof Horse || mount instanceof Pig)) return false;
        if (com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(player.getMainHandItem())) return false;
        return charge(player) == null && !(player == Minecraft.getInstance().player && heldValid());
    }

    public static boolean active(LivingEntity entity) {
        if (!(entity instanceof Player player) || !SpearOrdinaryAnimation.available()) return false;
        Charge state = charge(player);
        return state != null && !restoring(state, Minecraft.getInstance().getFrameTime())
                || player == Minecraft.getInstance().player && heldValid();
    }

    static String renderOwner(LivingEntity entity) {
        if (!(entity instanceof Player player)) return null;
        Charge current = charge(player);
        if (current != null && !restoring(current, Minecraft.getInstance().getFrameTime()))
            return "mounted-charge:" + current.status.sequence();
        return player == Minecraft.getInstance().player && heldValid()
                ? "mounted-held:" + held.started + ":" + held.ending : null;
    }

    public static SpearAnimationSamples.Sample sample(LivingEntity entity, float partial) {
        if (!(entity instanceof Player player) || !active(player)) return null;
        Charge charge = charge(player);
        if (charge == null) return heldPose(partial);
        float phaseAge = Math.max(0, charge.elapsed + clock - charge.received + partial);
        float seconds = switch (charge.status.phase()) {
            case CHARGE_UP -> Math.min(0.60F, phaseAge / 20);
            case DASH -> 0.60F + Math.min(0.15F, phaseAge / 20);
            case THRUST_DELAY -> 0.75F + Math.min(0.05F, phaseAge / 20);
            case THRUST -> 0.80F + Math.min(0.15F, phaseAge / 20);
            // A09 fix: start RECOVER at 0.95F (unified with chargeSeconds(), zero 50ms backward clock rewind!).
            case RECOVER -> 0.95F + Math.max(0.0F, SpearOrdinaryAnimation.length("mounted_charge") - 0.95F)
                    * Math.min(1, phaseAge / com.sheralle.knightsedge.util.SpearSkillParameters.CHARGE_RECOVERY_TICKS);
            default -> throw new IllegalStateException("Terminal charge must not render");
        };
        return SpearOrdinaryAnimation.sample("mounted_charge", seconds);
    }

    private static boolean restoring(Charge state, float partial) {
        // Predict the known RESTORE boundary from RECOVER too, so network receipt cannot
        // postpone the existing four-tick transition to the actual vanilla riding target.
        return state.status.phase() == MountedChargeNetwork.Phase.RESTORE
                || state.status.phase() == MountedChargeNetwork.Phase.RECOVER
                && state.elapsed + clock - state.received + partial
                >= com.sheralle.knightsedge.util.SpearSkillParameters.CHARGE_RECOVERY_TICKS;
    }

    private static SpearAnimationSamples.Sample heldPose(float partial) {
        boolean ge = com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(held.player.getMainHandItem());
        if (held.ending) {
            float age = elapsed(held.endedAt, partial);
            if (!ge) {
                float speed = held.player.getVehicle() != null
                        ? (float) held.player.getVehicle().getDeltaMovement().horizontalDistance() * 3.0F
                        : held.player.walkAnimation.speed(partial);
                SpearAnimationSamples.Sample rest = SpearErgonomics.refineMountedSample(
                        SpearOrdinaryAnimation.sample("mounted_attack_hold", (held.player.tickCount + partial) / 20.0F),
                        (held.player.tickCount + partial) / 20.0F, speed, false);
                float weight = Math.min(1.0F, age / 0.24F);
                return held.from.blend(rest, weight * weight * (3.0F - 2.0F * weight));
            }
            SpearAnimationSamples.Sample end = SpearOrdinaryAnimation.sample("mounted_attack_end", age);
            float weight = Math.min(1.0F, age / 0.34F);
            return held.from.blend(end, weight * weight * (3.0F - 2.0F * weight));
        }
        float age = elapsed(held.started, partial);
        if (!ge) {
            // Smooth entry from live +35° horseback carry (zero +80.2° sky-pop!) + REAL side-coiled torso twist & thrust pulse!
            SpearAnimationSamples.Sample base = SpearOrdinaryAnimation.sample("mounted_attack_hold", age);
            float pulseAge = (float) Math.max(0.0D, clock + (double) partial - lastAttackAt);
            float speed = held.player.getVehicle() != null
                    ? (float) held.player.getVehicle().getDeltaMovement().horizontalDistance() * 3.0F
                    : held.player.walkAnimation.speed(partial);
            base = SpearErgonomics.refineMountedSample(base, (held.player.tickCount + partial) / 20.0F, speed, false);
            return SpearErgonomics.applyAttackPulse(base, pulseAge, false, false);
        }
        float startLength = SpearOrdinaryAnimation.length("mounted_attack_start");
        SpearAnimationSamples.Sample base = age < startLength
                ? SpearOrdinaryAnimation.sample("mounted_attack_start", age)
                : SpearOrdinaryAnimation.sample("mounted_attack_hold", age - startLength);
        float pulseAge = (float) Math.max(0.0D, clock + (double) partial - lastAttackAt);
        float speed = held.player.getVehicle() != null
                ? (float) held.player.getVehicle().getDeltaMovement().horizontalDistance() * 3.0F
                : held.player.walkAnimation.speed(partial);
        base = SpearErgonomics.refineMountedSample(base, (held.player.tickCount + partial) / 20.0F, speed, true);
        return SpearErgonomics.applyAttackPulse(base, pulseAge, true, false);
    }

    static float mountedGePulseTicks(LivingEntity entity, float partial) {
        if (held == null || entity != held.player || !heldValid() || held.ending) return -1.0F;
        float age = (float) Math.max(0.0D, clock + (double) partial - lastAttackAt);
        return age < 10.0F ? age : -1.0F;
    }

    static float mountedSpearPulseTicks(LivingEntity entity, float partial) {
        if (held == null || entity != held.player || !heldValid() || held.ending) return -1.0F;
        float age = (float) Math.max(0.0D, clock + (double) partial - lastAttackAt);
        return age < 13.0F ? age : -1.0F;
    }

    /** Keep local rider glued to horse/pig saddle across ClientboundMoveVehiclePacket during DASH (zero mid-air lag!). */
    public static void onRenderTick(net.minecraftforge.event.TickEvent.RenderTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.START) return;
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || !player.isPassenger() || !isCharging(player)) return;
        Entity mount = player.getVehicle();
        if (mount == null || mount.isRemoved()) return;
        mount.positionRider(player);
        double offX = player.getX() - mount.getX();
        double offY = player.getY() - mount.getY();
        double offZ = player.getZ() - mount.getZ();
        // Entity.absMoveTo() (called by ClientboundMoveVehiclePacket during DASH) overwrites
        // mount.xo/yo/zo = newPos while leaving mount.xOld/yOld/zOld = prevTickPos.
        // LevelRenderer renders BOTH horse and rider with xOld/yOld/zOld, whereas Camera.setup /
        // Entity.getPosition(partialTick) reads player.xo/yo/zo — mirror mount.*Old unconditionally
        // so horse, rider, and camera stay locked on the exact same lerp(partialTick, prev, curr) curve.
        player.xo = mount.xOld + offX;
        player.yo = mount.yOld + offY;
        player.zo = mount.zOld + offZ;
        player.xOld = mount.xOld + offX;
        player.yOld = mount.yOld + offY;
        player.zOld = mount.zOld + offZ;
    }

    static boolean isCharging(LivingEntity entity) {
        if (!(entity instanceof Player player)) return false;
        Charge current = charge(player);
        return current != null && !restoring(current, Minecraft.getInstance().getFrameTime());
    }

    static MountedChargeNetwork.Phase chargePhase(LivingEntity entity) {
        if (!(entity instanceof Player player)) return null;
        Charge current = charge(player);
        if (current == null || restoring(current, Minecraft.getInstance().getFrameTime())) return null;
        return current.status.phase();
    }

    static long chargeSequence(LivingEntity entity) {
        if (!(entity instanceof Player player)) return -1L;
        Charge current = charge(player);
        return current == null ? -1L : current.status.sequence();
    }

    /** Exact server-clock charge animation time in [0.00, 1.60]s, or -1 if not charging. */
    static float chargeSeconds(LivingEntity entity, float partial) {
        if (!(entity instanceof Player player)) return -1.0F;
        Charge charge = charge(player);
        if (charge == null || restoring(charge, partial)) return -1.0F;
        float phaseAge = Math.max(0.0F, charge.elapsed + clock - charge.received + partial);
        return switch (charge.status.phase()) {
            case CHARGE_UP -> Math.min(0.60F, phaseAge / 20.0F);
            case DASH -> 0.60F + Math.min(0.15F, phaseAge / 20.0F);
            case THRUST_DELAY -> 0.75F + Math.min(0.05F, phaseAge / 20.0F);
            case THRUST -> 0.80F + Math.min(0.15F, phaseAge / 20.0F);
            case RECOVER -> 0.95F + (SpearOrdinaryAnimation.length("mounted_charge") + 0.05F - 0.95F)
                    * Math.min(1.0F, phaseAge / com.sheralle.knightsedge.util.SpearSkillParameters.CHARGE_RECOVERY_TICKS);
            default -> -1.0F;
        };
    }

    private static float elapsed(double start, float partial) { return (float) Math.max(0, clock + partial - start) / 20; }

    private static final class Charge {
        final MountedChargeNetwork.Status status;
        final long received;
        float elapsed;

        Charge(MountedChargeNetwork.Status status, long received) {
            this.status = status;
            this.received = received;
            elapsed = status.serverTick() - status.phaseStartTick();
        }
    }

    private static final class Held {
        final Player player;
        final int slot;
        final Item item;
        final UUID mount;
        final double started;
        boolean ending;
        boolean releaseRequested;
        double endedAt;
        SpearAnimationSamples.Sample from;

        Held(Player player, int slot, Item item, UUID mount, double started) {
            this.player = player;
            this.slot = slot;
            this.item = item;
            this.mount = mount;
            this.started = started;
        }
    }
}
