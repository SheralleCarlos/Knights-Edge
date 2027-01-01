package com.sheralle.knightsedge.client;

import com.sheralle.knightsedge.network.GeHeavySmashNetwork;
import com.sheralle.knightsedge.util.GeAttackRuntime;
import com.sheralle.knightsedge.util.GeHeavySmashContract;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraftforge.client.event.InputEvent;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Local fixed-press intent and status bridge for the Ge heavy smash. */
final class GeHeavySmashClientActions {
    private static final Map<UUID, History> HISTORY = new HashMap<>();
    private static ClientLevel world;
    private static long clock, nextSequence;
    private static Intent intent;
    private static boolean latched;

    private GeHeavySmashClientActions() { }

    static void init() {
        GeHeavySmashNetwork.setClientReceiver(GeHeavySmashClientActions::receive);
    }

    private static boolean routes(Player player) {
        return player != null && !player.isPassenger() && !player.isFallFlying()
                && GeAttackRuntime.isGeItem(player.getMainHandItem());
    }

    private static boolean context(Player player) {
        Minecraft mc = Minecraft.getInstance();
        return routes(player) && player.level() == mc.level && player.isAlive() && !player.isRemoved()
                && !player.isSpectator() && !player.isSleeping() && !player.isUsingItem()
                && player.containerMenu == player.inventoryMenu && mc.getConnection() != null
                && mc.screen == null && mc.isWindowActive() && !mc.isPaused()
                && !ShieldSpearClientActions.groundPriority(player);
    }

    static boolean onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (!event.isUseItem() || !routes(mc.player)
                || ShieldSpearClientActions.groundPriority(mc.player)) return false;
        event.setCanceled(true);
        event.setSwingHand(false);
        if (latched) return true;
        latched = true;
        if (!context(mc.player) || intent != null) return true;
        if (SpearThrustClientActions.ownsInput()) SpearThrustClientActions.cancel();
        intent = new Intent(++nextSequence, mc.player);
        SpearOrdinaryClientActions.clear();
        send(GeHeavySmashNetwork.Action.START);
        return true;
    }

    private static void send(GeHeavySmashNetwork.Action action) {
        Minecraft mc = Minecraft.getInstance();
        if (intent == null || mc.getConnection() == null) return;
        GeHeavySmashNetwork.send(new GeHeavySmashNetwork.Input(action, intent.sequence,
                intent.slot, intent.dimension));
    }

    private static boolean validIntent() {
        Minecraft mc = Minecraft.getInstance();
        return intent != null && context(mc.player) && mc.player.getId() == intent.entityId
                && mc.player.getInventory().selected == intent.slot
                && mc.player.getMainHandItem().getItem() == intent.item
                && mc.level.dimension().location().equals(intent.dimension);
    }

    static boolean blocksCombatInput() { return intent != null; }

    static void physicalEdge(int action) {
        if (action == GLFW.GLFW_RELEASE) latched = false;
    }

    static void tick() {
        ensureWorld();
        if (Minecraft.getInstance().isPaused()) return;
        clock++;
        if (intent != null && (!validIntent()
                || clock - intent.received > GeHeavySmashNetwork.STATUS_TIMEOUT_TICKS)) cancel();
        if (!Minecraft.getInstance().options.keyUse.isDown()) latched = false;
    }

    private static void cancel() {
        if (intent == null) return;
        long sequence = intent.sequence;
        send(GeHeavySmashNetwork.Action.CANCEL);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) GeAttackFlexClientActions.finishHeavy(mc.player.getUUID(), sequence);
        intent = null;
    }

    private static void ensureWorld() {
        ClientLevel next = Minecraft.getInstance().level;
        if (world == next) return;
        cancel(); HISTORY.clear(); GeAttackFlexClientActions.clearHeavy();
        world = next; latched = false;
    }

    private static void receive(GeHeavySmashNetwork.Status packet) {
        ensureWorld();
        if (world == null || !world.dimension().location().equals(packet.dimension())
                || packet.sequence() <= 0 || packet.revision() <= 0 || packet.slot() < 0 || packet.slot() > 8)
            return;
        Player player = world.getPlayerByUUID(packet.playerId());
        if (player == null || player.getId() != packet.entityId()) return;
        History history = HISTORY.get(packet.playerId());
        if (history == null || history.entityId != packet.entityId()) {
            history = new History(packet.entityId());
            HISTORY.put(packet.playerId(), history);
        }
        if (packet.sequence() < history.sequence
                || packet.sequence() == history.sequence && (packet.revision() <= history.revision
                || packet.serverTick() < history.serverTick)) return;
        history.sequence = packet.sequence(); history.revision = packet.revision(); history.serverTick = packet.serverTick();
        boolean local = player == Minecraft.getInstance().player;
        boolean terminal = packet.phase() == GeHeavySmashNetwork.Phase.END
                || packet.phase() == GeHeavySmashNetwork.Phase.CANCEL
                || packet.phase() == GeHeavySmashNetwork.Phase.REJECT;
        if (local && (intent == null || intent.sequence != packet.sequence())) return;
        if (terminal) {
            if (packet.phase() == GeHeavySmashNetwork.Phase.END) {
                GeAttackFlexClientActions.finishHeavyNatural(packet.playerId(), packet.sequence());
            } else {
                GeAttackFlexClientActions.finishHeavy(packet.playerId(), packet.sequence());
            }
            history.ended = Math.max(history.ended, packet.sequence());
            if (local) intent = null;
            return;
        }
        if (packet.sequence() <= history.ended || packet.actionStartTick() > packet.serverTick()
                || packet.impactTick() != packet.actionStartTick() + GeHeavySmashContract.WINDUP_TICKS
                || packet.recoveryEndTick() != packet.actionStartTick() + GeHeavySmashContract.ACTION_TICKS
                || packet.serverTick() > packet.recoveryEndTick() || local && !validIntent()) {
            if (local) cancel();
            return;
        }
        if (local) intent.received = clock;
        GeAttackFlexClientActions.receiveHeavy(player, packet);
        StanceClientActions.discardVisual(packet.playerId());
        StanceFlexClientActions.discard(packet.playerId());
        if (local) PhalanxClientActions.discardLocalRecovery();
    }

    static void clear() {
        cancel(); HISTORY.clear(); GeAttackFlexClientActions.clearHeavy();
        world = null; latched = false;
    }

    private static final class Intent {
        final long sequence;
        final int slot, entityId;
        final Item item;
        final ResourceLocation dimension;
        long received = clock;
        Intent(long sequence, Player player) {
            this.sequence = sequence; slot = player.getInventory().selected; entityId = player.getId();
            item = player.getMainHandItem().getItem(); dimension = player.level().dimension().location();
        }
    }

    private static final class History {
        final int entityId;
        long sequence, revision, serverTick = -1, ended;
        History(int entityId) { this.entityId = entityId; }
    }
}
