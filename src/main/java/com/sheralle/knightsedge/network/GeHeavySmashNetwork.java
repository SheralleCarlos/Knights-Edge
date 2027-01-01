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

/** Compact fixed-action protocol for the Ge-only ground heavy smash. */
public final class GeHeavySmashNetwork {
    public static final int VISUAL_RADIUS = 32;
    public static final int STATUS_TIMEOUT_TICKS = 30;
    private static final String VERSION = "1";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(KnightsEdge.MOD_ID, "ge_heavy_smash"), () -> VERSION,
            VERSION::equals, VERSION::equals);
    private static boolean registered;
    private static Consumer<Status> clientReceiver = status -> { };
    private static BiConsumer<ServerPlayer, Input> serverReceiver = (player, input) -> { };

    private GeHeavySmashNetwork() { }

    public static synchronized void register() {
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
        if (viewer.connection != null && viewer.connection.connection.isConnected())
            CHANNEL.sendTo(status, viewer.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
    }

    public enum Action { START, CANCEL }
    public enum Phase { WINDUP, IMPACT, RECOVER, END, REJECT, CANCEL }
    public enum RejectReason { NONE, INVALID_STATE, BUSY, COOLDOWN, STALE_SEQUENCE, INVALID_CONTEXT }

    public record Input(Action action, long sequence, int slot, ResourceLocation dimension) {
        private static void encode(Input packet, FriendlyByteBuf buffer) {
            buffer.writeEnum(packet.action); buffer.writeLong(packet.sequence); buffer.writeByte(packet.slot);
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

    public record Status(long sequence, long revision, Phase phase, RejectReason rejectReason,
                         int entityId, UUID playerId, ResourceLocation dimension, int slot,
                         long actionStartTick, long impactTick, long recoveryEndTick, long serverTick) {
        private static void encode(Status packet, FriendlyByteBuf buffer) {
            buffer.writeLong(packet.sequence); buffer.writeLong(packet.revision); buffer.writeEnum(packet.phase);
            buffer.writeEnum(packet.rejectReason); buffer.writeVarInt(packet.entityId); buffer.writeUUID(packet.playerId);
            buffer.writeResourceLocation(packet.dimension); buffer.writeByte(packet.slot);
            buffer.writeLong(packet.actionStartTick); buffer.writeLong(packet.impactTick);
            buffer.writeLong(packet.recoveryEndTick); buffer.writeLong(packet.serverTick);
        }
        private static Status decode(FriendlyByteBuf buffer) {
            return new Status(buffer.readLong(), buffer.readLong(), buffer.readEnum(Phase.class),
                    buffer.readEnum(RejectReason.class), buffer.readVarInt(), buffer.readUUID(),
                    buffer.readResourceLocation(), buffer.readUnsignedByte(), buffer.readLong(),
                    buffer.readLong(), buffer.readLong(), buffer.readLong());
        }
        private static void handle(Status packet, Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            context.enqueueWork(() -> clientReceiver.accept(packet));
            context.setPacketHandled(true);
        }
    }
}
