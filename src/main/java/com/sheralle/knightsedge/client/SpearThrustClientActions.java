package com.sheralle.knightsedge.client;

import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.network.SpearThrustNetwork;
import com.sheralle.knightsedge.network.SpearThrustNetwork.Action;
import com.sheralle.knightsedge.network.SpearThrustNetwork.Phase;
import com.sheralle.knightsedge.network.SpearThrustNetwork.Status;
import com.sheralle.knightsedge.network.SpearThrustNetwork.Variant;
import com.sheralle.knightsedge.network.StanceNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraftforge.client.event.InputEvent;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Ground intent and server-clock presentation only. Never calls vanilla attack/swing or damage. */
final class SpearThrustClientActions {
    private static final double TP_VISUAL_TICKS = 28.0D; // 1.40s smooth entry, full draw->thrust->retract
    private static final Map<UUID, Visual> VISUALS = new HashMap<>();
    private static final Map<UUID, TpTail> TP_TAILS = new HashMap<>();
    private static final Map<UUID, History> HISTORY = new HashMap<>();
    private static ClientLevel world;
    private static long clock, nextSequence, serverAnchor, anchorAt, cooldownEnd = -1;
    private static boolean anchored, held;
    private static Intent intent;

    private SpearThrustClientActions() { }

    static void init() { SpearThrustNetwork.setClientReceiver(SpearThrustClientActions::receive); }

    static boolean routesGround(Player player) {
        return player != null && !player.isPassenger() && !player.isFallFlying()
                && player.getMainHandItem().getItem() instanceof SpearItem;
    }

    private static boolean context(Player player) {
        Minecraft mc = Minecraft.getInstance();
        return routesGround(player) && player.level() == mc.level && player.isAlive()
                && !player.isSpectator() && !player.isSleeping()
                && ShieldSpearClientActions.compatibleUse(player)
                && (player != mc.player || mc.getConnection() != null && mc.screen == null
                && mc.isWindowActive() && !mc.isPaused() && player.containerMenu == player.inventoryMenu);
    }

    static boolean onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (!event.isAttack() || !routesGround(mc.player)) return false;
        event.setCanceled(true);
        event.setSwingHand(false);
        if (mc.gameMode != null) mc.gameMode.stopDestroyBlock();
        press();
        return true;
    }

    static void physicalEdge(int action) {
        if (action == GLFW.GLFW_RELEASE) { held = false; release(); }
        else if (action == GLFW.GLFW_PRESS && routesGround(Minecraft.getInstance().player)) press();
    }

    /** Also consumes actual queued clicks while vanilla shield use would suppress attack dispatch. */
    static void press() {
        ensureWorld();
        if (held) return;
        held = true;
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (!context(player) || intent != null || localNow() < cooldownEnd
                || StanceAuthorityClientActions.active(player) || PhalanxClientActions.blocksAttackInput()
                || GeHeavySmashClientActions.blocksCombatInput()) return;
        intent = new Intent(++nextSequence, player);
        SpearOrdinaryClientActions.clear();
        StanceClientEvents.beginThrustGesture(intent.sequence);
        send(Action.PRESS);
    }

    private static void send(Action action) {
        Minecraft mc = Minecraft.getInstance();
        if (intent == null || mc.getConnection() == null) return;
        SpearThrustNetwork.send(new SpearThrustNetwork.Input(action, intent.sequence,
                intent.slot, intent.dimension, -1));
        intent.lastSent = clock;
    }

    private static void release() {
        if (intent == null || intent.released) return;
        // Retain the sequence while waiting: early release is still allowed to receive a tap ACK.
        send(Action.RELEASE);
        intent.released = true;
    }

    static boolean ownsSequence(long sequence) { return intent != null && intent.sequence == sequence; }

    static boolean ownsInput() { return intent != null; }

    static boolean awaitingRaisedShield() {
        return intent != null && intent.shieldAtPress && validIntent();
    }

    private static boolean validIntent() {
        Minecraft mc = Minecraft.getInstance();
        return intent != null && context(mc.player) && mc.player.getId() == intent.entityId
                && mc.player.getInventory().selected == intent.slot
                && mc.player.getMainHandItem().getItem() == intent.item
                && mc.player.getMainArm() == intent.arm
                && StanceNetwork.stanceLevel(mc.player.getMainHandItem()) == intent.stanceLevel
                && world != null && world.dimension().location().equals(intent.dimension);
    }

    static void cancel() {
        if (intent == null) return;
        send(Action.CANCEL);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            History history = HISTORY.computeIfAbsent(mc.player.getUUID(), id -> new History(mc.player.getId()));
            history.finish(intent.sequence);
            VISUALS.remove(mc.player.getUUID());
            TP_TAILS.remove(mc.player.getUUID());
            StanceClientEvents.cancelThrustGesture(intent.sequence);
        }
        intent = null;
        held = mc.options.keyAttack.isDown();
    }

    private static void ensureWorld() {
        ClientLevel next = Minecraft.getInstance().level;
        if (world == next) return;
        cancel(); VISUALS.clear(); HISTORY.clear();
        anchored = false; cooldownEnd = -1; world = next;
    }

    static void tick() {
        ensureWorld();
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused()) { if (intent != null && !validIntent()) cancel(); return; }
        clock++;
        if (intent != null) {
            if (!validIntent() || clock - intent.received > SpearThrustNetwork.HEARTBEAT_TIMEOUT_TICKS) cancel();
            else if (!mc.options.keyAttack.isDown()) { held = false; release(); }
            else if (!intent.released && clock - intent.lastSent >= SpearThrustNetwork.HEARTBEAT_INTERVAL_TICKS)
                send(Action.KEEP_ALIVE);
        } else if (!mc.options.keyAttack.isDown()) held = false;
        VISUALS.entrySet().removeIf(entry -> {
            Player player = world == null ? null : world.getPlayerByUUID(entry.getKey());
            Visual visual = entry.getValue();
            boolean expired = !validVisual(player, visual)
                    || clock - visual.received > SpearThrustNetwork.HEARTBEAT_TIMEOUT_TICKS
                    || ordinary(visual.packet) && visual.now(0) >= visual.packet.actionEndTick();
            if (expired) {
                History history = HISTORY.get(entry.getKey());
                if (history != null) history.finish(visual.packet.sequence());
            }
            return expired;
        });
        TP_TAILS.entrySet().removeIf(entry -> {
            Player player = world == null ? null : world.getPlayerByUUID(entry.getKey());
            TpTail tail = entry.getValue();
            return !validTail(player, tail) || tail.now(0) >= tail.startTick + TP_VISUAL_TICKS;
        });
    }

    private static double localNow() {
        return anchored ? serverAnchor + Math.max(0, clock - anchorAt)
                : world == null ? 0 : world.getGameTime();
    }

    private static boolean ordinary(Status packet) {
        return packet.attackStartTick() >= 0 && (packet.phase() == Phase.ATTACK
                || packet.phase() == Phase.THRUST || packet.phase() == Phase.RECOVER);
    }

    private static boolean shield(Status packet) {
        return packet.variant() == Variant.SHIELD_FIRST || packet.variant() == Variant.SHIELD_THRUST;
    }

    private static boolean validVisual(Player player, Visual visual) {
        return context(player) && player.getId() == visual.packet.entityId()
                && (player != Minecraft.getInstance().player || player.getInventory().selected == visual.packet.slot())
                && player.getMainHandItem().getItem() == visual.item
                && player.getMainArm() == visual.arm
                && (!shield(visual.packet) || ShieldSpearClientActions.shield(player.getOffhandItem())
                && player.getOffhandItem().getItem() == visual.offItem);
    }

    private static Visual visual(LivingEntity entity) {
        if (!(entity instanceof Player player)) return null;
        ensureWorld();
        Visual visual = VISUALS.get(player.getUUID());
        return visual != null && validVisual(player, visual) && ordinary(visual.packet)
                && visual.now(0) < visual.packet.actionEndTick() ? visual : null;
    }

    static boolean active(LivingEntity entity) { return visual(entity) != null; }

    static boolean shieldActive(LivingEntity entity) {
        Visual visual = visual(entity);
        return visual != null && shield(visual.packet);
    }

    static ShieldWindow shieldWindow(LivingEntity entity, float partial) {
        Visual visual = visual(entity);
        if (visual == null || !shield(visual.packet)) return null;
        double now = visual.now(partial);
        return new ShieldWindow("shield-window:" + visual.packet.attackStartTick(), now - visual.packet.attackStartTick(),
                visual.packet.actionEndTick() - now, visual.packet.animationDurationTicks());
    }

    record ShieldWindow(String owner, double elapsed, double remaining, double duration) { }

    static String renderOwner(LivingEntity entity) {
        Visual visual = visual(entity);
        return visual == null ? null : "thrust:" + visual.packet.sequence() + ":" + visual.packet.attackStartTick();
    }

    private static float progress(Visual visual, float partial) {
        return (float) Math.max(0, Math.min(1,
                (visual.now(partial) - visual.packet.attackStartTick()) / visual.packet.animationDurationTicks()));
    }

    private static boolean validTail(Player player, TpTail tail) {
        return context(player) && player.getId() == tail.entityId
                && (player != Minecraft.getInstance().player || player.getInventory().selected == tail.slot)
                && player.getMainHandItem().getItem() == tail.item
                && player.getMainArm() == tail.arm;
    }

    static float tpVisualProgress(LivingEntity entity, float partial) {
        if (!(entity instanceof Player player)) return -1.0F;
        ensureWorld();
        TpTail tail = TP_TAILS.get(player.getUUID());
        if (tail == null || !validTail(player, tail)) return -1.0F;
        double elapsed = tail.now(partial) - tail.startTick;
        if (elapsed < 0.0D || elapsed >= TP_VISUAL_TICKS) return -1.0F;
        return (float) (elapsed / TP_VISUAL_TICKS);
    }

    static float ordinaryProgress(LivingEntity entity, float partial) {
        Visual visual = visual(entity);
        if (visual == null || shield(visual.packet) || visual.packet.variant() == Variant.GE) return -1.0F;
        return progress(visual, partial);
    }

    static float aimWeight(LivingEntity entity, float partial) {
        Visual visual = visual(entity);
        if (visual == null || shield(visual.packet)) return 0;
        float progress = progress(visual, partial);
        return smooth(progress / .08F) * (1 - smooth((progress - .88F) / .12F));
    }

    private static float smooth(float value) {
        value = Math.max(0, Math.min(1, value));
        return value * value * (3 - 2 * value);
    }

    static boolean isFirstShieldThrust(LivingEntity entity) {
        Visual visual = visual(entity);
        return visual != null && visual.packet.variant() == Variant.SHIELD_FIRST;
    }

    static ShieldSpearAnimation.Frame shieldFrame(LivingEntity entity, float partial) {
        Visual visual = visual(entity);
        return visual == null || !shield(visual.packet) ? null
                : ShieldSpearAnimation.sample(visual.packet.firstShieldAttack(), progress(visual, partial));
    }

    static SpearAnimationSamples.Sample sample(LivingEntity entity, float partial) {
        Visual visual = visual(entity);
        if (visual == null) return null;
        if (shield(visual.packet)) {
            ShieldSpearAnimation.Frame frame = shieldFrame(entity, partial);
            return frame == null ? null : frame.pose();
        }
        if (visual.packet.variant() == Variant.GE) return null;
        if (!SpearOrdinaryAnimation.available()) return null;
        String clip = visual.packet.variant() == Variant.CROUCH ? "crouch_attack" : "attack";
        return SpearOrdinaryAnimation.sample(clip, progress(visual, partial) * SpearOrdinaryAnimation.length(clip));
    }

    private static void receive(Status packet) {
        ensureWorld();
        if (world == null || !world.dimension().location().equals(packet.dimension())
                || packet.sequence() <= 0 || packet.revision() <= 0 || packet.slot() < 0 || packet.slot() > 8
                || packet.pressTick() > packet.serverTick()) return;
        Player player = world.getPlayerByUUID(packet.playerId());
        if (player == null || player.getId() != packet.entityId()) return;
        History history = HISTORY.get(packet.playerId());
        if (history == null || history.entityId != packet.entityId()) {
            history = new History(packet.entityId()); HISTORY.put(packet.playerId(), history);
            VISUALS.remove(packet.playerId());
        }
        if (packet.sequence() < history.sequence || packet.sequence() == history.sequence
                && (packet.revision() <= history.revision || packet.serverTick() < history.serverTick)) return;
        boolean local = player == Minecraft.getInstance().player;
        if (local && packet.sequence() <= nextSequence) {
            serverAnchor = Math.max(packet.serverTick(), anchored ? (long) localNow() : packet.serverTick());
            anchorAt = clock; anchored = true;
            cooldownEnd = Math.max(cooldownEnd, packet.cooldownEndTick());
        }
        history.sequence = packet.sequence(); history.revision = packet.revision(); history.serverTick = packet.serverTick();
        if (packet.phase() == Phase.END || packet.phase() == Phase.CANCEL || packet.phase() == Phase.REJECT) {
            GeAttackFlexClientActions.finishNatural(packet.playerId(), packet.sequence());
            history.finish(packet.sequence()); VISUALS.remove(packet.playerId());
            if (packet.phase() != Phase.END) TP_TAILS.remove(packet.playerId());
            if (local && ownsSequence(packet.sequence())) {
                StanceClientEvents.cancelThrustGesture(packet.sequence());
                intent = null;
            }
            return;
        }
        if (packet.sequence() <= history.ended || local && !ownsSequence(packet.sequence()) || !context(player)) return;
        if (local) {
            if (!validIntent() || packet.slot() != intent.slot) { cancel(); return; }
            intent.received = clock;
        }
        if (!ordinary(packet)) return; // BUFFER/STANCE visual comes from the existing stance authority channel.
        if (packet.attackStartTick() > packet.serverTick() || packet.thrustTick() < packet.attackStartTick()
                || packet.actionEndTick() <= packet.attackStartTick() || packet.thrustTick() > packet.actionEndTick()
                || packet.firstShieldAttack() != (packet.variant() == Variant.SHIELD_FIRST)
                || !Double.isFinite(packet.animationDurationTicks()) || packet.animationDurationTicks() <= 0) return;
        Visual old = VISUALS.get(packet.playerId());
        if (old != null && old.packet.sequence() == packet.sequence()
                && (packet.attackStartTick() != old.packet.attackStartTick()
                || packet.thrustTick() != old.packet.thrustTick() || packet.actionEndTick() != old.packet.actionEndTick()
                || packet.animationDurationTicks() != old.packet.animationDurationTicks()
                || packet.variant() != old.packet.variant() || packet.phase().ordinal() < old.packet.phase().ordinal())) return;
        double floor = old == null || old.packet.sequence() != packet.sequence() ? packet.serverTick() : old.now(0);
        if (!StanceAuthorityClientActions.cancelPresentation(player, packet.sequence())) {
            history.finish(packet.sequence());
            VISUALS.remove(packet.playerId());
            if (local) cancel();
            return;
        }
        VISUALS.put(packet.playerId(), new Visual(player, packet, Math.max(floor, packet.serverTick())));
        if (packet.variant() == Variant.STANDING && !shield(packet)) {
            TpTail oldTail = TP_TAILS.get(packet.playerId());
            if (oldTail == null || oldTail.sequence != packet.sequence()) {
                TP_TAILS.put(packet.playerId(), new TpTail(player, packet, Math.max(floor, packet.serverTick())));
            }
        } else {
            TP_TAILS.remove(packet.playerId());
        }
        if (packet.variant() == Variant.GE) GeAttackFlexClientActions.receive(player, packet);
        else GeAttackFlexClientActions.discard(packet.playerId());
        StanceClientActions.discardVisual(packet.playerId());
        StanceFlexClientActions.discard(packet.playerId());
        if (local) {
            PhalanxClientActions.discardLocalRecovery();
            StanceClientEvents.finishThrustBuffer(packet.sequence());
        }
    }

    static void clear() {
        cancel(); VISUALS.clear(); TP_TAILS.clear(); HISTORY.clear(); GeAttackFlexClientActions.clear();
        anchored = false; cooldownEnd = -1;
    }

    private static final class Intent {
        final long sequence;
        final int slot, entityId;
        final int stanceLevel;
        final Item item;
        final HumanoidArm arm;
        final ResourceLocation dimension;
        final boolean shieldAtPress;
        long lastSent = clock, received = clock;
        boolean released;
        Intent(long sequence, Player player) {
            this.sequence = sequence; slot = player.getInventory().selected; entityId = player.getId();
            item = player.getMainHandItem().getItem(); dimension = player.level().dimension().location();
            arm = player.getMainArm(); stanceLevel = StanceNetwork.stanceLevel(player.getMainHandItem());
            shieldAtPress = ShieldSpearClientActions.usingShield(player);
        }
    }

    private static final class History {
        final int entityId;
        long sequence, revision, serverTick = -1, ended;
        History(int entityId) { this.entityId = entityId; }
        void finish(long value) { ended = Math.max(ended, value); }
    }

    private static final class Visual {
        final Status packet;
        final Item item, offItem;
        final HumanoidArm arm;
        final long received = clock;
        final double floor;
        Visual(Player player, Status packet, double floor) {
            this.packet = packet; this.floor = floor;
            item = player.getMainHandItem().getItem(); offItem = player.getOffhandItem().getItem();
            arm = player.getMainArm();
        }
        double now(float partial) { return floor + Math.max(0, clock - received) + partial; }
    }

    private static final class TpTail {
        final long sequence, startTick;
        final int slot, entityId;
        final Item item;
        final HumanoidArm arm;
        final long received = clock;
        final double floor;
        TpTail(Player player, Status packet, double floor) {
            sequence = packet.sequence(); startTick = packet.attackStartTick();
            slot = packet.slot(); entityId = packet.entityId();
            item = player.getMainHandItem().getItem(); arm = player.getMainArm();
            this.floor = floor;
        }
        double now(float partial) { return floor + Math.max(0, clock - received) + partial; }
    }
}
