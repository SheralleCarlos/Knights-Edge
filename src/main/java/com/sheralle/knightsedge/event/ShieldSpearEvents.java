package com.sheralle.knightsedge.event;

import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.network.ShieldSpearNetwork;
import com.sheralle.knightsedge.network.ShieldSpearNetwork.Phase;
import com.sheralle.knightsedge.registry.ModSounds;
import com.sheralle.knightsedge.util.ActionSoundGate;
import com.sheralle.knightsedge.util.ActionSoundGate.Action;
import com.sheralle.knightsedge.util.ShieldReleaseGate;
import com.sheralle.knightsedge.util.ShieldMovementLock;
import com.sheralle.knightsedge.util.StanceTimeline;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.ToolActions;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerDestroyItemEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Ground shield ordering only. Existing vanilla/stance code remains the sole damage owner. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ShieldSpearEvents {
    public static final int STANCE_RECOVERY_TICKS = StanceTimeline.ACTION_TAIL_REAL_TICKS;
    public static final int COMBO_IDLE_RESET_TICKS = 20;
    private static final Map<UUID, State> STATES = new HashMap<>();
    private static final Map<UUID, Long> INPUT_SEQUENCES = new HashMap<>();
    private static final Map<UUID, ShieldReleaseGate> GATES = new HashMap<>();
    private static long nextAction;

    private ShieldSpearEvents() { }

    public static boolean groundShieldPriority(Player player) {
        return !player.isPassenger() && player.getMainHandItem().getItem() instanceof SpearItem
                && !(player.getMainHandItem().getItem() instanceof com.sheralle.knightsedge.item.GeItem)
                && isShield(player.getOffhandItem());
    }

    private static boolean isShield(ItemStack stack) {
        return !stack.isEmpty() && stack.canPerformAction(ToolActions.SHIELD_BLOCK);
    }

    public static boolean usingOffhandShield(Player player) {
        return groundShieldPriority(player) && player.isUsingItem()
                && player.getUsedItemHand() == InteractionHand.OFF_HAND && isShield(player.getUseItem());
    }

    public static boolean allowsStanceWhileUsing(ServerPlayer player) {
        return usingOffhandShield(player) && !player.getCooldowns().isOnCooldown(player.getOffhandItem().getItem());
    }

    private static long now(ServerPlayer player) { return player.serverLevel().getGameTime(); }

    private static boolean eligible(ServerPlayer player) {
        return groundShieldPriority(player) && player.isAlive() && !player.isRemoved()
                && !player.isSpectator() && !player.isSleeping() && !player.isFallFlying()
                && player.containerMenu == player.inventoryMenu && player.connection != null
                && player.connection.connection.isConnected()
                && !player.getCooldowns().isOnCooldown(player.getOffhandItem().getItem());
    }

    private static State state(ServerPlayer player) {
        State old = STATES.get(player.getUUID());
        if (old != null && !valid(old)) { clear(player, Phase.CANCEL); old = null; }
        if (old == null && eligible(player)) {
            old = new State(player);
            STATES.put(player.getUUID(), old);
        }
        return old;
    }

    private static boolean valid(State state) {
        ServerPlayer player = state.player;
        return eligible(player) && player.level().dimension().location().equals(state.dimension)
                && player.getInventory().selected == state.slot && player.getMainHandItem() == state.spear
                && player.getOffhandItem() == state.shield;
    }

    private static boolean attacking(State state) {
        return state.stance || state.end > now(state.player);
    }

    /** Server-authoritative movement lock: once shield slams to ground on 1st LMB, player stays fixed in place until RMB is released! */
    public static boolean isMovementLocked(ServerPlayer player) {
        State state = STATES.get(player.getUUID());
        if (state == null || state.player != player || !valid(state) || !usingOffhandShield(player)) return false;
        if (state.shieldAttackUsed
                && (state.phase == Phase.GUARD || state.phase == Phase.ATTACK
                || state.phase == Phase.RECOVER || state.phase == Phase.STANCE_RELEASE)) {
            return true;
        }
        return state.lockShield && state.end > now(player)
                && (state.phase == Phase.ATTACK || state.phase == Phase.STANCE_RELEASE
                || state.phase == Phase.RECOVER);
    }

    public static void handleInput(ServerPlayer player, ShieldSpearNetwork.Input input) {
        if (input.sequence() <= INPUT_SEQUENCES.getOrDefault(player.getUUID(), 0L)) return;
        INPUT_SEQUENCES.put(player.getUUID(), input.sequence());
        if (input.slot() != player.getInventory().selected
                || !input.dimension().equals(player.level().dimension().location())) return;
        if (input.action() == ShieldSpearNetwork.Action.CANCEL) { clear(player, Phase.CANCEL); return; }
        State state = state(player);
        if (state == null) return;
        switch (input.action()) {
            case RMB_DOWN -> { state.down = true; state.heartbeat = now(player); }
            case KEEP_ALIVE -> { if (state.down) state.heartbeat = now(player); }
            case RMB_UP -> state.down = false;
            case ORDINARY_BEGIN -> {
                // SpearThrustNetwork is the sole ordinary acceptance channel.
            }
            default -> { }
        }
        if (!state.down && !attacking(state)) stopShield(state, true);
        sync(state);
    }

    static boolean beginOrdinary(ServerPlayer player) {
        double duration = player.getCurrentItemAttackStrengthDelay();
        if (!Double.isFinite(duration) || duration <= 0 || duration > Integer.MAX_VALUE - 1) return false;
        return beginOrdinary(player, Math.max(1L, (long) Math.ceil(duration)));
    }

    static boolean beginOrdinary(ServerPlayer player, long actionTicks) {
        if (actionTicks <= 0) return false;
        State state = state(player);
        if (state == null) return true; // Ordinary unshielded spear rhythm is unchanged.
        if (state.stance || state.lastOrdinary == now(player)) return false;
        // The visual intent and vanilla entity attack may arrive in different ticks.
        // Neither may restart an already accepted ordinary action's shield lock.
        if (state.phase == Phase.ATTACK && attacking(state)) return false;
        // A released RMB may retain only the current attack, not be prolonged by new intents.
        if (state.lockShield && !state.down && attacking(state)) return false;
        if (!thrustReady(player,usingOffhandShield(player) && state.guardStarted < now(player))) return false;
        resetIdleCombo(state);
        state.lastOrdinary = now(player);
        beginAction(state, Phase.ATTACK);
        state.end = now(player) + actionTicks;
        acceptThrust(state);
        sync(state);
        return true;
    }

    /** Align a stance-tap shield lock with the ordinary attack authority that consumed the tap. */
    static boolean alignOrdinaryEnd(ServerPlayer player, long actionEndTick) {
        State state = STATES.get(player.getUUID());
        if (state == null) return true;
        if (!valid(state) || state.stance || state.phase != Phase.ATTACK
                || state.attackStarted < 0 || actionEndTick <= now(player)) return false;
        if (state.end != actionEndTick) {
            state.end = actionEndTick;
            sync(state);
        }
        return true;
    }

    public record OrdinaryView(boolean shieldHeld, boolean firstShieldAttack, long startTick, long endTick) { }

    static boolean canBeginOrdinary(ServerPlayer player) {
        State state = STATES.get(player.getUUID());
        return (state == null || !valid(state) || !attacking(state))
                && thrustReady(player,state != null && valid(state)
                    && usingOffhandShield(player) && state.guardStarted < now(player));
    }

    private static long soundTick(ServerPlayer player) { return player.server.overworld().getGameTime(); }
    private static boolean thrustReady(ServerPlayer player, boolean locked) {
        return !locked || ActionSoundGate.ready(player.server,player.getUUID(),soundTick(player));
    }
    static boolean canReleaseThrust(ServerPlayer player) {
        State state = STATES.get(player.getUUID());
        return thrustReady(player,state != null && state.lockShield && usingOffhandShield(player));
    }

    static OrdinaryView ordinaryView(ServerPlayer player) {
        State state = STATES.get(player.getUUID());
        return state != null && valid(state) && state.phase == Phase.ATTACK
                ? new OrdinaryView(state.lockShield && usingOffhandShield(player), state.firstShieldAttack,
                state.attackStarted, state.end) : null;
    }

    static void cancelOrdinary(ServerPlayer player) {
        State state = STATES.get(player.getUUID());
        if (state != null && !state.stance && !state.stanceTail) clear(player, Phase.CANCEL);
    }

    private static void beginAction(State state, Phase phase) {
        ServerPlayer player = state.player;
        state.sequence = ++nextAction;
        state.started = now(player);
        state.attackStarted = -1;
        state.firstShieldAttack = false;
        state.lockShield = usingOffhandShield(player) && state.guardStarted < now(player);
        // Same-tick ordering is not proof of a prior raised shield.
        if (!state.lockShield) stopShield(state);
        state.phase = phase;
        state.phaseStarted = now(player);
    }

    private static void acceptThrust(State state) {
        state.attackStarted = now(state.player);
        if (state.lockShield && usingOffhandShield(state.player)) {
            ActionSoundGate.succeeded(state.player.server,state.player.getUUID(),soundTick(state.player),Action.SHIELD_THRUST);
            state.firstShieldAttack = !state.shieldAttackUsed;
            state.shieldAttackUsed = true;
            // Restored user-approved shield_thrust_motion_01.ogg at full original 1.0F volume.
            ModSounds.play(state.player.level(), state.player.blockPosition(), ModSounds.SHIELD_THRUST_MOTION, SoundSource.PLAYERS, 1.0F, 1.0F);
        }
    }

    public static void stanceStarted(ServerPlayer player) {
        State state = state(player);
        if (state == null) return;
        resetIdleCombo(state);
        beginAction(state, Phase.STANCE_PREPARE);
        state.stance = true;
        state.end = -1;
        sync(state);
    }

    public static void stanceCharging(ServerPlayer player) {
        State state = STATES.get(player.getUUID());
        if (state != null && state.stance) phase(state, Phase.STANCE_CHARGE);
    }

    public static boolean stanceReleased(ServerPlayer player, boolean tap) {
        return stanceReleased(player, tap, now(player) + STANCE_RECOVERY_TICKS);
    }

    public static boolean stanceReleased(ServerPlayer player, boolean tap, long actionEndTick) {
        State state = STATES.get(player.getUUID());
        if (state == null) return true;
        if (!state.stance || !canReleaseThrust(player)) return false;
        state.stance = false;
        acceptThrust(state);
        if (tap) {
            // Preserve the shield-before decision from the start of this attack.
            state.lastOrdinary = now(player);
            state.end = now(player) + Math.max(1L, (long) Math.ceil(player.getCurrentItemAttackStrengthDelay()));
            phase(state, Phase.ATTACK);
        } else {
            state.stanceTail = true;
            state.end = actionEndTick;
            phase(state, Phase.STANCE_RELEASE);
        }
        return true;
    }

    public static void stanceCanceled(ServerPlayer player) {
        State state = STATES.get(player.getUUID());
        if (state != null && (state.stance || state.stanceTail)) clear(player, Phase.CANCEL);
    }

    public static void stanceFinished(ServerPlayer player) {
        State state = STATES.get(player.getUUID());
        if (state != null) state.stanceTail = false;
    }

    /** Called on the server thread before vanilla handles RELEASE_USE_ITEM. */
    public static boolean deferRelease(ServerPlayer player) {
        State state = STATES.get(player.getUUID());
        if (state == null) return false;
        if (!valid(state)) { clear(player, Phase.CANCEL); return false; }
        state.down = false;
        boolean retain = attacking(state) && state.lockShield && usingOffhandShield(player);
        sync(state);
        return retain;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onItem(PlayerInteractEvent.RightClickItem event) { use(event, false); }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntity(PlayerInteractEvent.EntityInteract event) { use(event, false); }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onSpecific(PlayerInteractEvent.EntityInteractSpecific event) { use(event, false); }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onBlock(PlayerInteractEvent.RightClickBlock event) { use(event, true); }

    private static void use(PlayerInteractEvent event, boolean block) {
        Player player = event.getEntity();
        if (!(player.getMainHandItem().getItem() instanceof SpearItem)) return;
        if (event.getHand() == InteractionHand.MAIN_HAND) {
            // Preserve main-hand block/cauldron handling; reject the skill even if shield is disabled.
            if (!block && groundShieldPriority(player)) cancel(event, InteractionResult.PASS);
            else if (!block && player.isPassenger()
                    && SpearUseRestrictionEvents.allowedChargeMount(player.getVehicle())
                    && player.isUsingItem() && player.getUsedItemHand() == InteractionHand.OFF_HAND
                    && isShield(player.getUseItem())) player.stopUsingItem();
            return;
        }
        if (!isShield(player.getOffhandItem())) return;
        if (player.isPassenger() && SpearUseRestrictionEvents.allowedChargeMount(player.getVehicle())) {
            cancel(event, InteractionResult.CONSUME);
        } else if (player instanceof ServerPlayer server && groundShieldPriority(player)) {
            State state = state(server);
            if (state != null) {
                if (event instanceof PlayerInteractEvent.RightClickItem) {
                    state.down = true;
                    state.heartbeat = now(server);
                }
                if (attacking(state)) cancel(event, InteractionResult.CONSUME);
            }
        }
    }

    private static void cancel(PlayerInteractEvent event, InteractionResult result) {
        event.setCancellationResult(result);
        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onUseStart(LivingEntityUseItemEvent.Start event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getItem() == player.getOffhandItem()
                && groundShieldPriority(player)) {
            State state = state(player);
            if (state != null) {
                state.guardStarted = now(player);
                state.shieldAttackUsed = false;
                state.attackStarted = -1;
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onAttack(AttackEntityEvent event) {
        // Internal path hits must not restart shield timing or consume the first-attack marker.
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        State state = STATES.get(player.getUUID());
        if (state == null) return;
        if (!valid(state)) { clear(player, Phase.CANCEL); return; }
        if (!usingOffhandShield(player)) {
            state.guardStarted = Long.MAX_VALUE;
            state.shieldAttackUsed = false;
            state.attackStarted = -1;
        }
        if (state.down && now(player) - state.heartbeat > ShieldSpearNetwork.TIMEOUT_TICKS) {
            clear(player, Phase.CANCEL); return;
        }
        resetIdleCombo(state);
        if (state.phase == Phase.STANCE_RELEASE
                && now(player) - state.attackStarted >= StanceTimeline.RECOVER_START_REAL_TICKS) phase(state, Phase.RECOVER);
        if (attacking(state)) {
            if (!state.lockShield && usingOffhandShield(player)) stopShield(state);
        } else {
            state.lockShield = false;
            if (!state.down) { clear(player, Phase.END); return; }
            if (!usingOffhandShield(player) && !player.isUsingItem()) {
                // Invoke the original item use path; never synthesize immediate blocking.
                player.gameMode.useItem(player, player.level(), player.getOffhandItem(), InteractionHand.OFF_HAND);
            }
            Phase desired = usingOffhandShield(player) ? Phase.GUARD : Phase.WAIT_GUARD;
            if (state.phase != desired) phase(state, desired);
        }
        if (now(player) - state.lastSync >= 5) sync(state);
    }

    private static void resetIdleCombo(State state) {
        // While RMB shield remains held after the initial ground-slam thrust, the player stays
        // planted in place and every subsequent LMB is a 1-stage direct thrust (NO idle reset until RMB is released!).
    }

    private static void phase(State state, Phase phase) {
        state.phase = phase;
        state.phaseStarted = now(state.player);
        sync(state);
    }

    private static void stopShield(State state) {
        stopShield(state, false);
    }

    private static void stopShield(State state, boolean normalRelease) {
        if (state.player.isUsingItem() && state.player.getUsedItemHand() == InteractionHand.OFF_HAND
                && state.player.getUseItem() == state.shield) {
            if (normalRelease) state.player.releaseUsingItem();
            else state.player.stopUsingItem();
        }
        state.guardStarted = Long.MAX_VALUE;
        state.shieldAttackUsed = false;
        state.attackStarted = -1;
    }

    private static void clear(ServerPlayer player, Phase phase) {
        State state = STATES.remove(player.getUUID());
        if (state == null) return;
        try {
            try {
                stopShield(state, phase == Phase.END);
                if (state.stance || state.stanceTail) StanceEvents.cancel(player);
            } finally {
                ShieldMovementLock.update(state.player, false);
            }
        } finally {
            state.down = false;
            phase(state, phase);
        }
    }

    private static void sync(State state) {
        ServerPlayer player = state.player;
        ShieldMovementLock.update(player, isMovementLocked(player));
        state.lastSync = now(player);
        boolean terminal = state.phase == Phase.END || state.phase == Phase.CANCEL;
        ShieldSpearNetwork.Status packet = new ShieldSpearNetwork.Status(state.sequence, ++state.revision,
                state.phase, state.started, state.phaseStarted, state.end, now(player), player.getId(),
                player.getUUID(), state.dimension, state.down, usingOffhandShield(player),
                state.firstShieldAttack, state.attackStarted);
        state.viewers.add(player.getUUID());
        for (ServerPlayer viewer : player.serverLevel().players()) {
            if (viewer.distanceToSqr(player) <= 32 * 32) state.viewers.add(viewer.getUUID());
        }
        for (UUID id : state.viewers) {
            ServerPlayer viewer = player.server.getPlayerList().getPlayer(id);
            if (viewer == null || !terminal && viewer != player && (viewer.level() != player.level()
                    || viewer.distanceToSqr(player) > 32 * 32)) continue;
            try { ShieldSpearNetwork.sendStatus(viewer, packet); }
            catch (RuntimeException error) { LogUtils.getLogger().warn("Shield spear sync failed for {}", id, error); }
        }
        if (terminal) state.viewers.clear();
    }

    @SubscribeEvent
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ShieldReleaseGate old = GATES.remove(player.getUUID());
            if (old != null) old.close();
            GATES.put(player.getUUID(), new ShieldReleaseGate(player));
        }
    }
    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            try {
                clear(player, Phase.CANCEL);
            } finally {
                INPUT_SEQUENCES.remove(player.getUUID());
                ShieldReleaseGate gate = GATES.remove(player.getUUID());
                if (gate != null) gate.close();
            }
        }
    }
    @SubscribeEvent
    public static void death(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clear(player, Phase.CANCEL);
    }
    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clear(player, Phase.CANCEL);
    }
    @SubscribeEvent
    public static void menu(PlayerContainerEvent.Open event) {
        if (event.getEntity() instanceof ServerPlayer player) clear(player, Phase.CANCEL);
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void mount(EntityMountEvent event) {
        if (event.getEntityMounting() instanceof ServerPlayer player) clear(player, Phase.CANCEL);
    }
    @SubscribeEvent
    public static void destroyed(PlayerDestroyItemEvent event) {
        if (event.getEntity() instanceof ServerPlayer player
                && (event.getHand() == InteractionHand.MAIN_HAND || event.getHand() == InteractionHand.OFF_HAND)) {
            clear(player, Phase.CANCEL);
        }
    }
    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        try {
            for (State state : java.util.List.copyOf(STATES.values())) {
                try { clear(state.player, Phase.CANCEL); }
                catch (RuntimeException error) {
                    LogUtils.getLogger().warn("Shield spear shutdown state cleanup failed for {}",
                            state.player.getUUID(), error);
                }
            }
        } finally {
            try {
                for (ShieldReleaseGate gate : java.util.List.copyOf(GATES.values())) {
                    try { gate.close(); }
                    catch (RuntimeException error) {
                        LogUtils.getLogger().warn("Shield spear release gate shutdown failed", error);
                    }
                }
            } finally {
                STATES.clear(); GATES.clear(); INPUT_SEQUENCES.clear();
                ActionSoundGate.forgetScope(event.getServer());
                for (var level : event.getServer().getAllLevels()) ActionSoundGate.forgetScope(level);
            }
        }
    }

    @SubscribeEvent
    public static void levelUnloaded(net.minecraftforge.event.level.LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide()) ActionSoundGate.forgetScope(event.getLevel());
    }

    private static final class State {
        private final ServerPlayer player;
        private final ItemStack spear;
        private final ItemStack shield;
        private final int slot;
        private final net.minecraft.resources.ResourceLocation dimension;
        private final Set<UUID> viewers = new HashSet<>();
        private long sequence = ++nextAction;
        private long revision;
        private long started;
        private long phaseStarted;
        private long attackStarted = -1;
        private long end;
        private long guardStarted = Long.MAX_VALUE;
        private long lastOrdinary = Long.MIN_VALUE;
        private long heartbeat;
        private long lastSync;
        private boolean down;
        private boolean lockShield;
        private boolean stance;
        private boolean stanceTail;
        private boolean firstShieldAttack;
        private boolean shieldAttackUsed;
        private Phase phase = Phase.WAIT_GUARD;
        private State(ServerPlayer player) {
            this.player = player; spear = player.getMainHandItem(); shield = player.getOffhandItem();
            slot = player.getInventory().selected; dimension = player.level().dimension().location();
            started = phaseStarted = heartbeat = now(player);
        }
    }
}
