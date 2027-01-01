package com.sheralle.knightsedge.network;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.event.MountedHorseMotionEvents;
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

/** Server-authoritative mounted presentation; no C2S attack or damage messages. */
public final class MountedChargeNetwork {
    private static final String VERSION = "2";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(KnightsEdge.MOD_ID, "mounted_charge"), () -> VERSION,
            VERSION::equals, VERSION::equals);
    private static Consumer<Status> clientReceiver = status -> { };
    private static boolean registered;

    private MountedChargeNetwork() { }

    public static synchronized void register() {
        if (registered) return;
        CHANNEL.registerMessage(0, Status.class, Status::encode, Status::decode, Status::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        registered = true;
    }

    public static void setClientReceiver(Consumer<Status> receiver) {
        clientReceiver = Objects.requireNonNull(receiver);
    }

    public static void sendStatus(ServerPlayer viewer, Status status) {
        if (viewer.connection != null && viewer.connection.connection.isConnected()) {
            CHANNEL.sendTo(status, viewer.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
        }
    }

    public enum Phase { CHARGE_UP, DASH, THRUST_DELAY, THRUST, RECOVER, RESTORE, END, CANCEL }

    /** Timestamps use the session ServerLevel game time, not client receipt time. */
    public record Status(long sequence, Phase phase, long sessionStartTick, long phaseStartTick,
                         long serverTick, int entityId, UUID playerId, int mountEntityId,
                         UUID mountId, ResourceLocation dimension, long actionEndTick) {
        public Status(long sequence, Phase phase, long sessionStartTick, long phaseStartTick,
                      long serverTick, int entityId, UUID playerId, int mountEntityId,
                      UUID mountId, ResourceLocation dimension) {
            this(sequence, phase, sessionStartTick, phaseStartTick, serverTick, entityId, playerId,
                    mountEntityId, mountId, dimension, -1);
        }

        private static void encode(Status value, FriendlyByteBuf buffer) {
            buffer.writeLong(value.sequence);
            buffer.writeEnum(value.phase);
            buffer.writeLong(value.sessionStartTick);
            buffer.writeLong(value.phaseStartTick);
            buffer.writeLong(value.serverTick);
            buffer.writeVarInt(value.entityId);
            buffer.writeUUID(value.playerId);
            buffer.writeVarInt(value.mountEntityId);
            buffer.writeUUID(value.mountId);
            buffer.writeResourceLocation(value.dimension);
            buffer.writeLong(value.actionEndTick);
        }

        private static Status decode(FriendlyByteBuf buffer) {
            return new Status(buffer.readLong(), buffer.readEnum(Phase.class), buffer.readLong(),
                    buffer.readLong(), buffer.readLong(), buffer.readVarInt(), buffer.readUUID(),
                    buffer.readVarInt(), buffer.readUUID(), buffer.readResourceLocation(), buffer.readLong());
        }

        private static void handle(Status packet, Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            context.enqueueWork(() -> {
                MountedHorseMotionEvents.acceptStatus(packet);
                clientReceiver.accept(packet);
            });
            context.setPacketHandled(true);
        }
    }
}
