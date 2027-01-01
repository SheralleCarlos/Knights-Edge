package com.sheralle.knightsedge.network;

import com.sheralle.knightsedge.KnightsEdge;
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
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Independent held-ground-skill protocol; contains no physical-client classes. */
public final class PhalanxNetwork {
    public static final int RAISE_TICKS = 4;
    public static final int GRIP_TICKS = 3;
    public static final int THRUST_TICKS = 3;
    public static final int TOTAL_STARTUP_TICKS = RAISE_TICKS + GRIP_TICKS + THRUST_TICKS;
    // Existing exported retract is 0.74 seconds (14.8 ticks); round up on the authority.
    public static final int RETRACT_TICKS = 15;
    public static final int REST_BRIDGE_TICKS = 4;
    public static final int RECOVERY_TICKS = RETRACT_TICKS + REST_BRIDGE_TICKS;
    public static final int HEARTBEAT_INTERVAL_TICKS = 10;
    public static final int HEARTBEAT_TIMEOUT_TICKS = 30;
    public static final int FAILED_RETRY_TICKS = 5;
    public static final int VISUAL_RADIUS = 32;
    private static final String VERSION = "2";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(KnightsEdge.MOD_ID, "phalanx"), () -> VERSION,
            VERSION::equals, VERSION::equals);
    private static boolean registered;
    private static Consumer<Status> clientReceiver = status -> { };
    private static BiConsumer<ServerPlayer, Input> serverReceiver = (player, input) -> { };

    private PhalanxNetwork() { }

    public static synchronized void register() {
        MountedChargeNetwork.register();
        if (registered) return;
        CHANNEL.registerMessage(0, Input.class, Input::encode, Input::decode, Input::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(1, Status.class, Status::encode, Status::decode, Status::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        registered = true;
    }

    public static void setClientReceiver(Consumer<Status> receiver) {
        clientReceiver = Objects.requireNonNull(receiver);
    }

    public static void setServerReceiver(BiConsumer<ServerPlayer, Input> receiver) {
        serverReceiver = Objects.requireNonNull(receiver);
    }

    public static void send(Input input) { CHANNEL.sendToServer(input); }

    public static void sendStatus(ServerPlayer viewer, Status status) {
        if (viewer.connection != null && viewer.connection.connection.isConnected()) {
            CHANNEL.sendTo(status, viewer.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
        }
    }

    public enum Action { START, KEEP_ALIVE, RELEASE, CANCEL }
    public enum Phase { START, HOLD, END, REJECT, RECOVER, CANCEL }

    public record Input(Action action, long sequence, int slot, ResourceLocation dimension) {
        private static void encode(Input packet, FriendlyByteBuf buffer) {
            buffer.writeEnum(packet.action);
            buffer.writeLong(packet.sequence);
            buffer.writeByte(packet.slot);
            buffer.writeResourceLocation(packet.dimension);
        }

        private static Input decode(FriendlyByteBuf buffer) {
            return new Input(buffer.readEnum(Action.class), buffer.readLong(), buffer.readUnsignedByte(),
                    buffer.readResourceLocation());
        }

        private static void handle(Input packet, Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) serverReceiver.accept(player, packet);
            });
            context.setPacketHandled(true);
        }
    }

    public record Status(long sequence, Phase phase, int elapsedTicks, int entityId,
                         UUID playerId, ResourceLocation dimension, long revision,
                         long actionStartTick, long phaseStartTick, long actionEndTick, long serverTick) {
        public Status(long sequence, Phase phase, int elapsedTicks, int entityId,
                      UUID playerId, ResourceLocation dimension) {
            this(sequence, phase, elapsedTicks, entityId, playerId, dimension, 0, -1, -1, -1, -1);
        }

        private static void encode(Status packet, FriendlyByteBuf buffer) {
            buffer.writeLong(packet.sequence);
            buffer.writeEnum(packet.phase);
            buffer.writeVarInt(packet.elapsedTicks);
            buffer.writeVarInt(packet.entityId);
            buffer.writeUUID(packet.playerId);
            buffer.writeResourceLocation(packet.dimension);
            buffer.writeLong(packet.revision);
            buffer.writeLong(packet.actionStartTick);
            buffer.writeLong(packet.phaseStartTick);
            buffer.writeLong(packet.actionEndTick);
            buffer.writeLong(packet.serverTick);
        }

        private static Status decode(FriendlyByteBuf buffer) {
            return new Status(buffer.readLong(), buffer.readEnum(Phase.class), buffer.readVarInt(),
                    buffer.readVarInt(), buffer.readUUID(), buffer.readResourceLocation(), buffer.readLong(),
                    buffer.readLong(), buffer.readLong(), buffer.readLong(), buffer.readLong());
        }

        private static void handle(Status packet, Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            context.enqueueWork(() -> clientReceiver.accept(packet));
            context.setPacketHandled(true);
        }
    }
}
