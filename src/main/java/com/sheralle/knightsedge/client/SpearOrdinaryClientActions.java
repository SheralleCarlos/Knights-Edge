package com.sheralle.knightsedge.client;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.item.SpearItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Local ordinary presentation and authorized held-flight vanilla attack input. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, value = Dist.CLIENT)
public final class SpearOrdinaryClientActions {
    private static long clock;
    private static ClientLevel world;
    private static Attack attack;
    private static Flight flight;
    private static boolean flightLatched;
    private static final Method START_ATTACK = ObfuscationReflectionHelper.findMethod(Minecraft.class, "m_202354_");
    private static long nextFlightAttempt;
    private static double lastFlightPulseAt = -100.0D;
    private static boolean flightDispatchedSinceTick;
    private static boolean wasElytraLanceHolding;

    private SpearOrdinaryClientActions() { }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onAttack(AttackEntityEvent event) {
        if (!event.isCanceled() && event.getEntity().level().isClientSide()) start(event.getEntity());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onEmpty(PlayerInteractEvent.LeftClickEmpty event) {
        start(event.getEntity());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onMining(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getEntity() == Minecraft.getInstance().player) {
            clear();
            if (!(event.getEntity().isPassenger() && event.getEntity().getXRot() >= 15.0F
                    && MountedSpearClientActions.isQuickCombatTap())) {
                MountedSpearClientActions.cancelHeld();
            }
        }
    }

    private static boolean allowed(Player player) {
        Minecraft mc = Minecraft.getInstance();
        return player != null && player == mc.player && mc.level != null && mc.screen == null
                && mc.isWindowActive() && !mc.isPaused() && player.isAlive() && !player.isSpectator()
                && !player.isPassenger() && !player.isSleeping() && ShieldSpearClientActions.compatibleUse(player)
                && player.containerMenu == player.inventoryMenu && player.getMainHandItem().getItem() instanceof SpearItem
                && !StanceClientEvents.ownsStanceInput() && !StanceClientActions.hasVisual(player)
                && !PhalanxClientActions.blocksAttackInput() && !PhalanxClientActions.showing(player);
    }

    public static void start(Player player) {
        if (SpearThrustClientActions.routesGround(player)) return;
        if (!allowed(player) || player.isFallFlying()) return;
        if (!SpearOrdinaryAnimation.available()) return;
        // Await authored shield_attack: never substitute the existing two-hand upsweep.
        if (ShieldSpearClientActions.keepVisible(player)) return;
        double speed = player.getAttributeValue(Attributes.ATTACK_SPEED);
        double duration = 20.0D / speed;
        if (!Double.isFinite(speed) || speed <= 0 || !Double.isFinite(duration) || duration <= 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (world != mc.level) { clear(); world = mc.level; }
        // Integer clock avoids stale render-frame partialTick going negative on the next tick.
        attack = new Attack(player, player.getInventory().selected, player.getMainHandItem().getItem(),
                clock, duration, crouching(player) ? "crouch_attack" : "attack");
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused()) return;
        clock++;
        if (world != mc.level) { clear(); world = mc.level; }
        if (attack != null && (!valid(attack.player) || clock - attack.started >= attack.duration)) clear();
        if (!mc.options.keyAttack.isDown()) releaseFlight();
        if (flight != null && !flightValid(mc.player)) {
            flight = null;
        } else if (flight != null) {
            boolean geItem = com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(flight.item.getDefaultInstance());
            float minDur = geItem ? 0.68F : 0.58F;
            if (flight.releaseRequested && !flight.ending && (clock - flight.started) / 20.0F >= minDur) {
                flight.from = flightPose(Minecraft.getInstance().getFrameTime());
                flight.ending = true;
                flight.endedAt = clock;
            } else if (flight.ending && (clock - flight.endedAt) / 20.0F >= (geItem
                    ? SpearOrdinaryAnimation.length("elytra_attack_end") : 0.32F)) {
                flight = null;
            }
        }
        tickFlightAttack(mc);
        // Client-side couch-engage SFX and landing release for Elytra RMB hold lance.
        boolean nowHolding = mc.player != null
                && com.sheralle.knightsedge.event.ElytraLanceEvents.isHoldingElytraLance(mc.player);
        if (nowHolding && !wasElytraLanceHolding && mc.level != null) {
            mc.level.playLocalSound(mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                    com.sheralle.knightsedge.registry.ModSounds.SPEAR_THRUST_SWING.get(),
                    net.minecraft.sounds.SoundSource.PLAYERS, 0.65F, 0.88F, false);
        }
        wasElytraLanceHolding = nowHolding;
        if (mc.player != null && !mc.player.isFallFlying() && mc.player.isUsingItem()
                && mc.player.getUsedItemHand() == net.minecraft.world.InteractionHand.MAIN_HAND
                && com.sheralle.knightsedge.event.ElytraLanceEvents.isSpearNotGe(mc.player.getUseItem())) {
            mc.player.stopUsingItem();
        }
    }

    public static void clear() { attack = null; flight = null; nextFlightAttempt = 0; }

    static String renderOwner(LivingEntity entity) {
        String surge = RidingSurgeClientActions.renderOwner(entity);
        if (surge != null) return surge;
        String flurry = PhantomFlurryClientActions.renderOwner(entity);
        if (flurry != null) return flurry;
        String thrust = SpearThrustClientActions.renderOwner(entity);
        if (thrust != null) return thrust;
        if (!(entity instanceof Player player)) return null;
        if (flightValid(player)) return "flight:" + flight.started + ":" + flight.ending;
        return valid(player) && active(entity) ? "attack:" + attack.started : null;
    }

    private static long flightAttackDelay(Player player) {
        double delay = player.getCurrentItemAttackStrengthDelay();
        return Double.isFinite(delay) && delay > 0 ? Math.max(1, (long) Math.ceil(delay)) : 20;
    }

    private static void tickFlightAttack(Minecraft mc) {
        boolean alreadyDispatched = flightDispatchedSinceTick;
        flightDispatchedSinceTick = false;
        if (alreadyDispatched || !flightLatched || !mc.options.keyAttack.isDown()
                || !flightValid(mc.player) || flight.ending || mc.gameMode == null
                || !com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(mc.player.getMainHandItem())
                || mc.hitResult == null || mc.hitResult.getType() == HitResult.Type.BLOCK
                || clock < nextFlightAttempt || mc.player.getAttackStrengthScale(0) < 1) return;
        long delay = flightAttackDelay(mc.player);
        try {
            // Uses current crosshair, vanilla reach/cooldown/Forge checks and the normal attack packet.
            // The input callback reserves the interval; no direct target ID or damage call is added.
            START_ATTACK.invoke(mc);
        } catch (IllegalAccessException | InvocationTargetException exception) {
            clear();
            throw new IllegalStateException("Flight vanilla attack dispatch failed", exception);
        } finally {
            nextFlightAttempt = clock + delay;
            lastFlightPulseAt = clock;
            flightDispatchedSinceTick = false;
            playMobileAirSwing(mc.player);
        }
    }

    public static boolean crouching(LivingEntity entity) {
        return !entity.isFallFlying() && (entity.isCrouching() || entity.isShiftKeyDown());
    }

    /** Claims flight routing without canceling actual vanilla attacks or restarting the held visual. */
    public static boolean onFlightInput(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (!event.isAttack() || mc.player == null || !mc.player.isFallFlying()
                || !(mc.player.getMainHandItem().getItem() instanceof SpearItem)) return false;
        // Disable LMB attack during Elytra flight for standard spears (RMB hold lance couch only).
        if (!com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(mc.player.getMainHandItem())) {
            event.setCanceled(true);
            event.setSwingHand(false);
            return true;
        }
        if (!allowed(mc.player) || !SpearOrdinaryAnimation.available()
                || mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.BLOCK) return false;
        if (flightLatched) {
            if (flightDispatchedSinceTick || mc.player.getAttackStrengthScale(0) < 1
                    || clock < nextFlightAttempt) {
                event.setCanceled(true);
                event.setSwingHand(false);
            } else {
                flightDispatchedSinceTick = true;
                nextFlightAttempt = clock + flightAttackDelay(mc.player);
                lastFlightPulseAt = clock;
                playMobileAirSwing(mc.player);
            }
            return true;
        }
        // Reject rapid tap-reclick while vanilla weapon cooldown or anti-retrigger delay is active!
        if (flightDispatchedSinceTick || mc.player.getAttackStrengthScale(0) < 1
                || clock < nextFlightAttempt) {
            event.setCanceled(true);
            event.setSwingHand(false);
            return true;
        }
        if (world != mc.level) { clear(); world = mc.level; }
        flightLatched = true;
        attack = null;
        flight = new Flight(mc.player, mc.player.getInventory().selected,
                mc.player.getMainHandItem().getItem(), clock);
        flightDispatchedSinceTick = true;
        nextFlightAttempt = clock + flightAttackDelay(mc.player);
        lastFlightPulseAt = clock;
        playMobileAirSwing(mc.player);
        // Handled, NOT canceled: do not fall through into the ground stance gesture ledger.
        return true;
    }

    public static void releaseFlight() {
        flightLatched = false;
        if (flight != null && !flight.ending && SpearOrdinaryAnimation.available()) {
            boolean geItem = com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(flight.item.getDefaultInstance());
            if ((clock - flight.started) / 20.0F < (geItem ? 0.68F : 0.58F)) {
                flight.releaseRequested = true;
                return;
            }
            flight.from = flightPose(Minecraft.getInstance().getFrameTime());
            flight.ending = true;
            flight.endedAt = clock;
        }
    }

    private static boolean flightValid(Player player) {
        return flight != null && player == flight.player && allowed(player) && player.isFallFlying()
                && world == Minecraft.getInstance().level && player.getInventory().selected == flight.slot
                && player.getMainHandItem().getItem() == flight.item && SpearOrdinaryAnimation.available();
    }

    /** The accepted local held-flight visual, including its release; never infer remote attacks. */
    static boolean flightVisualActive(LivingEntity entity) {
        return entity instanceof Player player && flightValid(player);
    }

    static float elytraGePulseTicks(LivingEntity entity, float partial) {
        if (flight == null || entity != flight.player || !flightValid(flight.player) || flight.ending) return -1.0F;
        float age = (float) Math.max(0.0D, clock + (double) partial - lastFlightPulseAt);
        return age < 16.0F ? age : -1.0F;
    }

    static float elytraSpearPulseTicks(LivingEntity entity, float partial) {
        if (flight == null || entity != flight.player || !flightValid(flight.player) || flight.ending) return -1.0F;
        float age = (float) Math.max(0.0D, clock + (double) partial - lastFlightPulseAt);
        return age < 12.0F ? age : -1.0F;
    }

    public static float aimWeight(LivingEntity entity, float partial) {
        if (SpearThrustClientActions.active(entity)) return SpearThrustClientActions.aimWeight(entity, partial);
        if (attack == null || !active(entity) || entity.isFallFlying()) return 0;
        float progress = (float) ((clock + (double) partial - attack.started) / attack.duration);
        return smooth(progress / 0.08F) * (1 - smooth((progress - 0.88F) / 0.12F));
    }

    private static boolean valid(Player player) {
        return attack != null && attack.player == player && world == Minecraft.getInstance().level
                && allowed(player) && !player.isFallFlying() && player.getInventory().selected == attack.slot
                // Normal damage/poison synchronization can replace the client stack object.
                && player.getMainHandItem().getItem() == attack.item
                && SpearOrdinaryAnimation.available();
    }

    public static boolean active(LivingEntity entity) {
        if (RidingSurgeClientActions.active(entity) || PhantomFlurryClientActions.active(entity)) return true;
        if (MountedSpearClientActions.active(entity)) return true;
        if (SpearThrustClientActions.active(entity)) return SpearOrdinaryAnimation.available()
                && (!SpearThrustClientActions.shieldActive(entity) || ShieldSpearAnimation.available());
        if (!(entity instanceof Player player) || player != Minecraft.getInstance().player) return false;
        if (flightValid(player)) return true;
        if (!valid(player)) { attack = null; return false; }
        return clock - attack.started < attack.duration;
    }

    public static SpearAnimationSamples.Sample sample(LivingEntity entity, float partial) {
        SpearAnimationSamples.Sample surge = RidingSurgeClientActions.sample(entity, partial);
        if (surge != null) return surge;
        SpearAnimationSamples.Sample flurry = PhantomFlurryClientActions.sample(entity, partial);
        if (flurry != null) return flurry;
        SpearAnimationSamples.Sample mounted = MountedSpearClientActions.sample(entity, partial);
        if (mounted != null) return mounted;
        SpearAnimationSamples.Sample thrust = SpearThrustClientActions.sample(entity, partial);
        if (thrust != null) return thrust;
        if (SpearThrustClientActions.active(entity)) return null;
        if (!active(entity)) return null;
        if (flightValid(Minecraft.getInstance().player)) return flightPose(partial);
        float progress = (float) Mth.clamp((clock + (double) partial - attack.started) / attack.duration, 0, 1);
        return SpearOrdinaryAnimation.sample(attack.clip, progress * SpearOrdinaryAnimation.length(attack.clip));
    }

    private static SpearAnimationSamples.Sample flightPose(float partial) {
        float age = (float) (clock + (double) partial - flight.started) / 20;
        boolean ge = com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(flight.player.getMainHandItem());
        float secs = (flight.player.tickCount + partial) / 20.0F;
        float airSpeed = (float) flight.player.getDeltaMovement().length();
        if (flight.ending) {
            float end = (float) (clock + (double) partial - flight.endedAt) / 20;
            SpearAnimationSamples.Sample glide = SpearErgonomics.refineFlightSample(
                    SpearOrdinaryAnimation.sample("elytra_flight", secs),
                    secs, airSpeed, ge, false);
            return flight.from.blend(glide, smooth(end / 0.30F));
        }
        // Build both Spear and Ge aerial poses cleanly on top of elytra_flight (eliminates elytra_attack_hold's
        // forehead palm placement that caused 1P overhead clipping and off-screen Ge drift!).
        SpearAnimationSamples.Sample base = SpearErgonomics.refineFlightSample(
                SpearOrdinaryAnimation.sample("elytra_flight", secs), secs, airSpeed, ge, true);
        float pulseAge = (float) Math.max(0.0D, clock + (double) partial - lastFlightPulseAt);
        base = SpearErgonomics.applyAttackPulse(base, pulseAge, ge, true);
        if (age < 0.22F) {
            SpearAnimationSamples.Sample glide = SpearErgonomics.refineFlightSample(
                    SpearOrdinaryAnimation.sample("elytra_flight", secs), secs, airSpeed, ge, false);
            return glide.blend(base, smooth(age / 0.22F));
        }
        return base;
    }

    static void playMobileAirSwing(Player player) {
        Minecraft mc = Minecraft.getInstance();
        if (player == null || mc.level == null) return;
        if (mc.hitResult != null && mc.hitResult.getType() == net.minecraft.world.phys.HitResult.Type.ENTITY) return;
        boolean ge = com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(player.getMainHandItem());
        var evt = ge ? com.sheralle.knightsedge.registry.ModSounds.GE_HOOK_SWING.get()
                : player.isFallFlying() ? com.sheralle.knightsedge.registry.ModSounds.SPEAR_ELYTRA_STRIKE.get()
                : player.isPassenger() ? com.sheralle.knightsedge.registry.ModSounds.SPEAR_MOUNT_THRUST.get()
                : com.sheralle.knightsedge.registry.ModSounds.SPEAR_THRUST_SWING.get();
        mc.level.playLocalSound(player.getX(), player.getY(), player.getZ(),
                evt, net.minecraft.sounds.SoundSource.PLAYERS, 0.88F, 1.00F, false);
    }

    /** All samples come from the authoritative world export; mounted sessions have priority. */
    public static SpearAnimationSamples.Sample pose(LivingEntity entity, float partial) {
        if (!SpearOrdinaryAnimation.available()) return null;
        SpearAnimationSamples.Sample active = sample(entity, partial);
        if (active != null) return active;
        float seconds = (entity.tickCount + partial) / 20.0F;
        boolean ge = com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(entity.getMainHandItem());
        if (entity.isFallFlying()) {
            SpearAnimationSamples.Sample glide = SpearOrdinaryAnimation.sample("elytra_flight", seconds);
            return SpearErgonomics.refineFlightSample(glide, seconds, (float) entity.getDeltaMovement().length(), ge, false);
        }
        if (MountedSpearClientActions.mountedSpearIdle(entity)) {
            float speed = entity.getVehicle() != null
                    ? (float) entity.getVehicle().getDeltaMovement().horizontalDistance() * 3.0F
                    : entity.walkAnimation.speed(partial);
            return SpearErgonomics.refineMountedSample(
                    SpearOrdinaryAnimation.sample("mounted_attack_hold", seconds), seconds, speed, false);
        }
        boolean walking = PhalanxClientActions.walkMoving(entity, partial);
        boolean crouch = crouching(entity);
        String name = crouch ? (walking ? "crouch_walk" : "crouch_idle")
                : walking ? (entity.isSprinting() ? "sprint" : "walk") : "idle";
        SpearAnimationSamples.Sample base = SpearOrdinaryAnimation.sample(name, seconds);
        return !walking && ge ? SpearErgonomics.refineIdleSample(base, seconds, crouch, true) : base;
    }

    private static float smooth(float value) {
        float t = Mth.clamp(value, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private record Attack(Player player, int slot, Item item, double started, double duration,
                          String clip) { }

    private static final class Flight {
        final Player player;
        final int slot;
        final Item item;
        final double started;
        boolean ending;
        boolean releaseRequested;
        double endedAt;
        SpearAnimationSamples.Sample from;

        Flight(Player player, int slot, Item item, double started) {
            this.player = player;
            this.slot = slot;
            this.item = item;
            this.started = started;
        }
    }
}
