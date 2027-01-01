package com.sheralle.knightsedge.network;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.event.ShieldSpearEvents;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Intent/state only. Neither message invokes an attack or accepts a client duration. */
public final class ShieldSpearNetwork {
    public static final int HEARTBEAT_TICKS = 10;
    public static final int TIMEOUT_TICKS = 30;
    private static final String VERSION = "2";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(KnightsEdge.MOD_ID, "shield_spear"), () -> VERSION,
            VERSION::equals, VERSION::equals);
    private static Consumer<Status> receiver = status -> { };
    private static boolean registered;

    private ShieldSpearNetwork() { }

    public static synchronized void register() {
        if (registered) return;
        CHANNEL.registerMessage(0, Input.class, Input::encode, Input::decode, Input::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(1, Status.class, Status::encode, Status::decode, Status::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        registered = true;
    }

    public static void setClientReceiver(Consumer<Status> consumer) { receiver = Objects.requireNonNull(consumer); }
    public static void send(Input input) { CHANNEL.sendToServer(input); }
    public static void sendStatus(ServerPlayer player, Status status) {
        if (player.connection != null && player.connection.connection.isConnected()) {
            CHANNEL.sendTo(status, player.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
        }
    }

    public enum Action { RMB_DOWN, KEEP_ALIVE, RMB_UP, ORDINARY_BEGIN, CANCEL }
    public enum Phase { GUARD, WAIT_GUARD, ATTACK, STANCE_PREPARE, STANCE_CHARGE, STANCE_RELEASE, RECOVER, END, CANCEL }

    /** Sequence increases on EVERY input message, including heartbeats and releases. */
    public record Input(Action action, long sequence, int slot, ResourceLocation dimension) {
        private static void encode(Input p, FriendlyByteBuf b) {
            b.writeEnum(p.action); b.writeLong(p.sequence); b.writeByte(p.slot); b.writeResourceLocation(p.dimension);
        }
        private static Input decode(FriendlyByteBuf b) {
            return new Input(b.readEnum(Action.class), b.readLong(), b.readUnsignedByte(), b.readResourceLocation());
        }
        private static void handle(Input p, Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) ShieldSpearEvents.handleInput(player, p);
            });
            context.setPacketHandled(true);
        }
    }

    /** attackStartTick=-1 before a thrust; its value and first flag survive RECOVER. All ticks are server game time. */
    public record Status(long sequence, long revision, Phase phase, long actionStartTick,
                         long phaseStartTick, long actionEndTick, long serverTick, int entityId,
                         UUID playerId, ResourceLocation dimension, boolean rmbDown, boolean shieldHeld,
                         boolean firstShieldAttack, long attackStartTick) {
        private static void encode(Status p, FriendlyByteBuf b) {
            b.writeLong(p.sequence); b.writeLong(p.revision); b.writeEnum(p.phase);
            b.writeLong(p.actionStartTick); b.writeLong(p.phaseStartTick); b.writeLong(p.actionEndTick);
            b.writeLong(p.serverTick); b.writeVarInt(p.entityId); b.writeUUID(p.playerId);
            b.writeResourceLocation(p.dimension); b.writeBoolean(p.rmbDown); b.writeBoolean(p.shieldHeld);
            b.writeBoolean(p.firstShieldAttack); b.writeLong(p.attackStartTick);
        }
        private static Status decode(FriendlyByteBuf b) {
            return new Status(b.readLong(), b.readLong(), b.readEnum(Phase.class), b.readLong(),
                    b.readLong(), b.readLong(), b.readLong(), b.readVarInt(), b.readUUID(),
                    b.readResourceLocation(), b.readBoolean(), b.readBoolean(), b.readBoolean(), b.readLong());
        }
        private static void handle(Status p, Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            context.enqueueWork(() -> receiver.accept(p));
            context.setPacketHandled(true);
        }
    }
}
