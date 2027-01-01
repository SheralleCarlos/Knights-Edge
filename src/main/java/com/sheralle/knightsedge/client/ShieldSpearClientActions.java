package com.sheralle.knightsedge.client;

import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.network.ShieldSpearNetwork;
import com.sheralle.knightsedge.network.ShieldSpearNetwork.Action;
import com.sheralle.knightsedge.network.ShieldSpearNetwork.Phase;
import com.sheralle.knightsedge.network.ShieldSpearNetwork.Status;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.common.ToolActions;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Uses D06's authoritative protocol; never owns damage, targets or a second channel. */
public final class ShieldSpearClientActions {
    private static final Map<UUID, Visual> STATES = new HashMap<>();
    private static final Map<UUID, Long> ENDED = new HashMap<>();
    private static final Map<UUID, Strike> STRIKES = new HashMap<>();
    private static ClientLevel world;
    private static long clock, nextInput, lastHeartbeat, capturedAt;
    private static long useStarted = Long.MAX_VALUE, pendingUntil;
    private static boolean down, masked, physicalUse, released, session, wasUsing, requireRelease;
    private static int slot = -1;
    private static Item spear, shieldItem;
    private static ResourceLocation dimension;

    private ShieldSpearClientActions() { }

    public static void init() { ShieldSpearNetwork.setClientReceiver(ShieldSpearClientActions::receive); }

    public static boolean shield(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem().canPerformAction(stack, ToolActions.SHIELD_BLOCK);
    }

    public static boolean groundPriority(LivingEntity player) {
        return !player.isPassenger() && !player.isFallFlying()
                && player.getMainHandItem().getItem() instanceof SpearItem
                && !(player.getMainHandItem().getItem() instanceof com.sheralle.knightsedge.item.GeItem)
                && shield(player.getOffhandItem());
    }

    public static boolean usingShield(LivingEntity player) {
        return groundPriority(player) && player.isUsingItem()
                && player.getUsedItemHand() == InteractionHand.OFF_HAND && shield(player.getUseItem());
    }

    public static boolean compatibleUse(LivingEntity player) {
        return !player.isUsingItem() || usingShield(player)
                || (player instanceof Player p && com.sheralle.knightsedge.event.ElytraLanceEvents.isHoldingElytraLance(p));
    }

    public static boolean keepVisible(LivingEntity player) {
        if (SpearThrustClientActions.shieldActive(player)) return true;
        Visual state = STATES.get(player.getUUID());
        return groundPriority(player) && (usingShield(player)
                || state != null && validState(player, state) && state.status.shieldHeld());
    }

    private static boolean context() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.level != null && mc.getConnection() != null && mc.screen == null
                && mc.isWindowActive() && !mc.isPaused() && mc.player.isAlive() && !mc.player.isSpectator()
                && !mc.player.isSleeping() && groundPriority(mc.player) && compatibleUse(mc.player)
                && !mc.player.getCooldowns().isOnCooldown(mc.player.getOffhandItem().getItem())
                && mc.player.containerMenu == mc.player.inventoryMenu;
    }

    private static boolean sameItems() {
        Minecraft mc = Minecraft.getInstance();
        return context() && mc.player.getInventory().selected == slot
                && mc.player.getMainHandItem().getItem() == spear && mc.player.getOffhandItem().getItem() == shieldItem;
    }

    private static void capture() {
        Minecraft mc = Minecraft.getInstance();
        slot = mc.player.getInventory().selected;
        dimension = mc.level.dimension().location();
        spear = mc.player.getMainHandItem().getItem();
        shieldItem = mc.player.getOffhandItem().getItem();
        session = true;
        capturedAt = clock;
    }

    /** Selected offhand item-use path, AFTER block/entity dispatch; never raw RMB. */
    public static void onUsePath(PlayerInteractEvent.RightClickItem event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.isCanceled() || event.getEntity() != mc.player || event.getHand() != InteractionHand.OFF_HAND
                || !context() || !physicalDown()) return;
        ensureWorld();
        if (requireRelease) {
            event.setCancellationResult(InteractionResult.CONSUME);
            event.setCanceled(true);
            return;
        }
        if (!session) capture();
        if (!down) { down = true; released = false; send(Action.RMB_DOWN); }
        Visual state = STATES.get(mc.player.getUUID());
        boolean busy = SpearThrustClientActions.ownsInput() || StanceClientEvents.ownsStanceInput()
                || SpearOrdinaryClientActions.active(mc.player)
                || clock < pendingUntil || state != null && activeAction(state);
        if (busy && !usingShield(mc.player)) {
            event.setCancellationResult(InteractionResult.CONSUME);
            event.setCanceled(true);
        }
    }

    public static boolean onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        // Let vanilla dispatch block/container/entity handling before onUsePath selects the shield.
        return false;
    }

    private static boolean physicalDown() {
        return masked ? physicalUse : Minecraft.getInstance().options.keyUse.isDown();
    }

    private static void observeUse() {
        Player player = Minecraft.getInstance().player;
        boolean using = player != null && usingShield(player);
        if (using && !wasUsing) useStarted = clock;
        wasUsing = using;
        if (!using) useStarted = Long.MAX_VALUE;
    }

    public static void onMouse(InputEvent.MouseButton.Post event) {
        if (Minecraft.getInstance().options.keyUse.matchesMouse(event.getButton())) physicalEdge(event.getAction());
    }

    public static void onKey(InputEvent.Key event) {
        if (Minecraft.getInstance().options.keyUse.matches(event.getKey(), event.getScanCode())) physicalEdge(event.getAction());
    }

    private static void physicalEdge(int action) {
        if (action != GLFW.GLFW_PRESS && action != GLFW.GLFW_RELEASE) return;
        physicalUse = action == GLFW.GLFW_PRESS;
        if (!physicalUse) { requireRelease = false; releaseIntent(); }
        if (masked) Minecraft.getInstance().options.keyUse.setDown(true);
    }

    private static void releaseIntent() {
        if (session && down) { down = false; released = true; send(Action.RMB_UP); }
    }

    private static void send(Action action) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null || slot < 0 || dimension == null) return;
        ShieldSpearNetwork.send(new ShieldSpearNetwork.Input(action, ++nextInput, slot, dimension));
        lastHeartbeat = clock;
    }

    private static void ensureWorld() {
        if (world != Minecraft.getInstance().level) {
            cancel();
            STATES.clear();
            ENDED.clear();
            STRIKES.clear();
            world = Minecraft.getInstance().level;
            // nextInput remains connection-monotonic across world/dimension changes.
        }
    }

    /** Forge pre-client tick precedes vanilla handleKeybinds/releaseUsingItem. */
    public static void beginTick() {
        restoreKey();
        clock++;
        ensureWorld();
        Minecraft mc = Minecraft.getInstance();
        if (!physicalDown()) requireRelease = false;
        if (session && !sameItems()) { cancel(); return; }
        if (session && !STATES.containsKey(mc.player.getUUID())
                && clock - capturedAt > ShieldSpearNetwork.TIMEOUT_TICKS) { cancel(); return; }
        if (!context()) return;
        observeUse();
        boolean using = usingShield(mc.player);
        if (!physicalDown()) releaseIntent();
        // Vanilla suppresses attack dispatch while using a shield. Consume only actual clicks,
        // forwarding the same ground intent; no vanilla attack, swing or digging is invoked.
        if (using) {
            while (mc.options.keyAttack.consumeClick()) {
                if (mc.options.keyAttack.isDown()) SpearThrustClientActions.press();
            }
        }
        if (usingShield(mc.player) && retainUse()) {
            physicalUse = mc.options.keyUse.isDown();
            masked = true;
            mc.options.keyUse.setDown(true);
        }
    }

    private static boolean retainUse() {
        Minecraft mc = Minecraft.getInstance();
        if (!sameItems() || !usingShield(mc.player)) return false;
        if (SpearThrustClientActions.shieldActive(mc.player)) return true;
        Visual state = STATES.get(mc.player.getUUID());
        if (state != null && validState(mc.player, state)) {
            if (!state.status.shieldHeld()) return false;
            if (activeAction(state)) return true;
        }
        // Bound the owner prediction until authoritative ordering arrives; ties are never shield-first.
        return useStarted < clock && (SpearThrustClientActions.awaitingRaisedShield()
                || clock < pendingUntil || StanceClientEvents.ownsStanceInput());
    }

    private static boolean activeAction(Visual state) {
        Status s = state.status;
        long serverNow = s.serverTick() + Math.max(0, clock - state.received);
        return s.actionEndTick() < 0 ? s.phase() == Phase.STANCE_PREPARE || s.phase() == Phase.STANCE_CHARGE
                : s.actionEndTick() > serverNow;
    }

    /** Server-authorized planted lock: stays locked while shield remains planted on ground until RMB is released! */
    public static boolean movementLocked() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return false;
        if (SpearThrustClientActions.shieldActive(mc.player) || isPlanted(mc.player)) return true;
        if (!session || !sameItems()) return false;
        Visual state = STATES.get(mc.player.getUUID());
        if (state == null || !validState(mc.player, state) || !state.status.shieldHeld()
                || !activeAction(state)) return false;
        return switch (state.status.phase()) {
            case ATTACK, STANCE_RELEASE, RECOVER -> true;
            default -> false;
        };
    }

    private static final Map<UUID, float[]> GUARD_SMOOTH = new HashMap<>();

    /** True once 1st LMB slams the shield onto the ground and RMB remains continuously held (planted fixed stance). */
    static boolean isPlanted(LivingEntity player) {
        if (player == null || !groundPriority(player) || player.isPassenger() || player.isFallFlying()
                || StanceClientActions.hasVisual(player)) return false;
        if (SpearThrustClientActions.shieldActive(player)) return true;
        Visual state = STATES.get(player.getUUID());
        if (state == null || !validState(player, state) || !state.status.shieldHeld()) return false;
        Phase phase = state.status.phase();
        return state.status.attackStartTick() >= 0
                && (phase == Phase.GUARD || phase == Phase.ATTACK || phase == Phase.RECOVER);
    }

    static float plantedWeight(LivingEntity player, float partial) {
        if (player == null) return 0.0F;
        boolean want = isPlanted(player);
        float now = (player.tickCount + partial) / 20.0F;
        float[] st = GUARD_SMOOTH.computeIfAbsent(player.getUUID(), k -> new float[]{0.0F, now});
        float dt = now - st[1];
        if (dt < 0.0F || dt > 0.5F) dt = 0.0F;
        st[1] = now;
        float rate = want ? (1.0F / 0.16F) : (1.0F / 0.22F); // crisp 3.2t entry into slam, smooth 4.4t exit on RMB release
        if (want) st[0] = Math.min(1.0F, st[0] + dt * rate);
        else st[0] = Math.max(0.0F, st[0] - dt * rate);
        if (!want && st[0] <= 0.002F) {
            GUARD_SMOOTH.remove(player.getUUID());
            return 0.0F;
        }
        float w = st[0];
        return w * w * (3.0F - 2.0F * w);
    }

    static boolean isFirstShieldPoke(LivingEntity player) {
        if (player == null) return false;
        if (SpearThrustClientActions.shieldActive(player)) {
            return SpearThrustClientActions.isFirstShieldThrust(player);
        }
        Strike s = STRIKES.get(player.getUUID());
        return s != null && s.first;
    }

    static float pokeProgress(LivingEntity player, float partial) {
        var window = SpearThrustClientActions.shieldWindow(player, partial);
        if (window == null) window = ordinaryWindow(player, partial);
        if (window == null || window.duration() <= 0.0D) return -1.0F;
        return (float) Math.max(0.0D, Math.min(1.0D, window.elapsed() / window.duration()));
    }

    public static ShieldSpearAnimation.Frame frame(LivingEntity player, float partial) {
        if (player == null || player.isPassenger() || player.isFallFlying()
                || StanceClientActions.hasVisual(player)) return null;
        float pw = plantedWeight(player, partial);
        float p = pokeProgress(player, partial);
        // Pure RMB guard (before 1st LMB): return null so vanilla BLOCK + upright spear carry stay untouched!
        if (pw <= 0.002F && p < 0.0F) return null;
        boolean first = isFirstShieldPoke(player);
        return SpearErgonomics.shieldThrust1P(first, p, Math.max(pw, p >= 0.0F ? 1.0F : 0.0F));
    }

    static SpearThrustClientActions.ShieldWindow ordinaryWindow(LivingEntity player, float partial) {
        Visual state = STATES.get(player.getUUID());
        Strike strike = STRIKES.get(player.getUUID());
        if (state == null || strike == null || strike.sequence != state.status.sequence()
                || !validState(player, state) || !state.status.shieldHeld() || StanceClientActions.hasVisual(player)
                || state.status.phase() != Phase.ATTACK && state.status.phase() != Phase.RECOVER) return null;
        double now = state.status.serverTick() + Math.max(0, clock - state.received) + partial;
        return now >= strike.end ? null : new SpearThrustClientActions.ShieldWindow(
                "shield-window:" + strike.start, now - strike.start, strike.end - now, strike.end - strike.start);
    }

    static String renderOwner(LivingEntity player, float partial) {
        if (frame(player, partial) == null) return null;
        // One continuous owner across SHIELD_FIRST -> PLANTED -> SHIELD_THRUST so SpearPoseTransitions
        // blends smoothly once on entry from vanilla guard and once on exit when RMB is released!
        return "shield-planted";
    }

    public static void onMovementInput(MovementInputUpdateEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getEntity() != mc.player || !movementLocked()) return;
        var input = event.getInput();
        // Clear this tick's intent, not key state or motion. Vanilla rereads held keys next tick.
        input.forwardImpulse = 0;
        input.leftImpulse = 0;
        input.up = false;
        input.down = false;
        input.left = false;
        input.right = false;
        input.jumping = false;
        mc.player.setSprinting(false);
    }

    public static void tick() {
        restoreKey();
        ensureWorld();
        Minecraft mc = Minecraft.getInstance();
        if (session && !sameItems()) { cancel(); return; }
        observeUse();
        if (!physicalDown()) releaseIntent();
        if (session && clock - lastHeartbeat >= ShieldSpearNetwork.HEARTBEAT_TICKS) send(Action.KEEP_ALIVE);
        boolean invalidLocal = false;
        var iterator = STATES.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            Player player = world == null ? null : world.getPlayerByUUID(entry.getKey());
            if (player == null || !validState(player, entry.getValue())) {
                ENDED.merge(entry.getKey(), entry.getValue().status.sequence(), Math::max);
                STRIKES.remove(entry.getKey());
                invalidLocal |= player != null && player == mc.player;
                iterator.remove();
            }
        }
        if (invalidLocal) cancel();
    }

    private static void restoreKey() {
        if (masked) { Minecraft.getInstance().options.keyUse.setDown(physicalUse); masked = false; }
    }

    private static void receive(Status status) {
        ensureWorld();
        Minecraft mc = Minecraft.getInstance();
        if (world == null || !world.dimension().location().equals(status.dimension())
                || status.sequence() <= ENDED.getOrDefault(status.playerId(), 0L)) return;
        Visual old = STATES.get(status.playerId());
        if (old != null && (status.sequence() < old.status.sequence()
                || status.sequence() == old.status.sequence() && (status.revision() <= old.status.revision()
                || status.serverTick() < old.status.serverTick()))) return;
        if (status.phaseStartTick() > status.serverTick() || status.actionStartTick() > status.serverTick()
                || status.attackStartTick() > status.serverTick() || status.attackStartTick() < -1) return;
        Player player = world.getPlayerByUUID(status.playerId());
        if (player != null && player.getId() != status.entityId()) return;
        boolean local = player != null && player == mc.player;
        if (status.phase() != Phase.STANCE_CHARGE) StanceChargeEffects.stop(status.playerId());
        if (status.phase() == Phase.END || status.phase() == Phase.CANCEL) {
            if (status.phase() == Phase.CANCEL) StanceFlexClientActions.cancel(status.playerId());
            STATES.remove(status.playerId());
            STRIKES.remove(status.playerId());
            ENDED.merge(status.playerId(), status.sequence(), Math::max);
            if (local) {
                if (status.phase() == Phase.CANCEL) requireRelease = physicalDown();
                restoreKey();
                if (usingShield(player)) {
                    if (status.phase() == Phase.END && mc.gameMode != null) mc.gameMode.releaseUsingItem(player);
                    else player.stopUsingItem();
                }
                clearSession();
            }
            return;
        }
        if (player == null || player.getId() != status.entityId() || !groundPriority(player)) return;
        // Local sessions must originate from a selected use or a real attack, never a late ACK.
        if (local && !session) return;
        if (local && (!context() || session && !sameItems())) { cancel(); return; }
        STATES.put(status.playerId(), new Visual(status, player.getMainHandItem().getItem(),
                player.getOffhandItem().getItem(), player.getInventory().selected, clock));
        if (status.phase() == Phase.ATTACK && status.shieldHeld() && status.attackStartTick() >= 0) {
            // An accepted ordinary shield thrust replaces preparation/cosmetic stance, never RECOVER.
            StanceFlexClientActions.discard(status.playerId());
            StanceClientActions.discardVisual(status.playerId());
        }
        StanceFlexClientActions.receive(player,"shield",status.actionStartTick(),status.phase().name());
        updateStrike(status);
        if (local) {
            if (status.phase() != Phase.GUARD) pendingUntil = 0;
            if (!status.shieldHeld() && usingShield(player)) { restoreKey(); player.stopUsingItem(); }
            // Start only on an authoritative raise, never restart an already using shield each tick.
            if (status.shieldHeld() && !player.isUsingItem() && (!released || activeAction(STATES.get(player.getUUID())))) {
                player.startUsingItem(InteractionHand.OFF_HAND);
                useStarted = clock;
                wasUsing = true;
            }
        }
    }

    private static void updateStrike(Status status) {
        Strike previous = STRIKES.get(status.playerId());
        if (previous != null && previous.sequence != status.sequence()) {
            STRIKES.remove(status.playerId());
            previous = null;
        }
        if (!status.shieldHeld() || status.attackStartTick() < 0
                || status.phase() == Phase.STANCE_PREPARE || status.phase() == Phase.STANCE_CHARGE
                || status.phase() == Phase.STANCE_RELEASE || status.phase() == Phase.WAIT_GUARD) {
            STRIKES.remove(status.playerId());
            return;
        }
        // Keep the accepted endpoint while guarding, without inventing an attack on a late shield raise.
        // Stance release has its own visual; a RECOVER snapshot alone must not invent an ordinary attack.
        if ((status.phase() == Phase.ATTACK
                || (status.phase() == Phase.GUARD || status.phase() == Phase.RECOVER) && previous != null)
                && status.actionEndTick() > status.attackStartTick()) {
            STRIKES.put(status.playerId(), new Strike(status.sequence(), status.attackStartTick(),
                    status.actionEndTick(), status.firstShieldAttack()));
        }
    }

    private static boolean validState(LivingEntity player, Visual state) {
        Minecraft mc = Minecraft.getInstance();
        return world == mc.level && player.isAlive() && !player.isSpectator() && groundPriority(player)
                && compatibleUse(player) && player.getId() == state.status.entityId()
                && player.getMainHandItem().getItem() == state.spear && player.getOffhandItem().getItem() == state.shield
                && clock - state.received <= ShieldSpearNetwork.TIMEOUT_TICKS
                && (player != mc.player || context() && mc.player.getInventory().selected == state.slot);
    }

    private static void clearSession() {
        session = false; down = false; released = false; slot = -1; dimension = null;
        spear = null; shieldItem = null; pendingUntil = 0; wasUsing = false; useStarted = Long.MAX_VALUE;
    }

    static String chargeVfxKey(Player player) {
        Visual state = STATES.get(player.getUUID());
        return state != null && validState(player, state) && state.status.phase() == Phase.STANCE_CHARGE
                ? "shield:" + state.status.sequence() + ":" + state.status.actionStartTick() : null;
    }

    private static void cancel() {
        restoreKey();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            StanceChargeEffects.stop(mc.player.getUUID());
            StanceFlexClientActions.cancel(mc.player.getUUID());
            Visual old = STATES.remove(mc.player.getUUID());
            STRIKES.remove(mc.player.getUUID());
            if (old != null) ENDED.merge(mc.player.getUUID(), old.status.sequence(), Math::max);
        }
        if (session) {
            requireRelease = physicalDown();
            send(Action.CANCEL);
            if (mc.player != null && usingShield(mc.player)) mc.player.stopUsingItem();
        }
        clearSession();
    }

    public static void reset() {
        cancel(); STATES.clear(); ENDED.clear(); STRIKES.clear();
        nextInput = 0; world = null; requireRelease = false;
    }

    private record Visual(Status status, Item spear, Item shield, int slot, long received) { }
    private record Strike(long sequence, long start, long end, boolean first) { }
}
