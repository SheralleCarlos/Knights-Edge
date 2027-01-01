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

/** Ground ordinary attacks are intents, never client-selected thrust damage. */
public final class SpearThrustNetwork {
    public static final int TAP_MAX_TICKS = 9;
    public static final int HEARTBEAT_INTERVAL_TICKS = 10;
    public static final int HEARTBEAT_TIMEOUT_TICKS = 30;
    private static final String VERSION = "2";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(KnightsEdge.MOD_ID, "spear_thrust"), () -> VERSION,
            VERSION::equals, VERSION::equals);
    private static boolean registered;
    private static Consumer<Status> clientReceiver = status -> { };
    private static BiConsumer<ServerPlayer, Input> serverReceiver = (player, input) -> { };

    private SpearThrustNetwork() { }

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
        if (viewer.connection != null && viewer.connection.connection.isConnected()) {
            CHANNEL.sendTo(status, viewer.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
        }
    }

    public enum Action { PRESS, RELEASE, KEEP_ALIVE, CANCEL }
    public enum Phase { BUFFER, ATTACK, THRUST, RECOVER, STANCE, END, CANCEL, REJECT }
    public enum Variant { STANDING, CROUCH, SHIELD_FIRST, SHIELD_THRUST, GE }
    public enum RejectReason { NONE, INVALID_STATE, COOLDOWN, BUSY, STALE_SEQUENCE, INVALID_CONTEXT, TIMEOUT }

    /** One positive sequence per press; all subsequent packets retain that sequence. */
    public record Input(Action action, long sequence, int slot, ResourceLocation dimension,
                        int legacyTargetId) {
        public Input(Action action, long sequence, int slot, ResourceLocation dimension) {
            this(action, sequence, slot, dimension, -1);
        }

        private static void encode(Input p, FriendlyByteBuf b) {
            b.writeEnum(p.action); b.writeLong(p.sequence); b.writeByte(p.slot);
            b.writeResourceLocation(p.dimension); b.writeVarInt(p.legacyTargetId);
        }

        private static Input decode(FriendlyByteBuf b) {
            return new Input(b.readEnum(Action.class), b.readLong(), b.readUnsignedByte(),
                    b.readResourceLocation(), b.readVarInt());
        }

        private static void handle(Input p, Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) serverReceiver.accept(player, p);
            });
            context.setPacketHandled(true);
        }
    }

    /** Absolute ticks use the sending ServerLevel gameTime, not local wall-clock time. */
    public record Status(long sequence, long revision, Phase phase, RejectReason rejectReason,
                         int entityId, UUID playerId, ResourceLocation dimension, int slot,
                         long pressTick, long attackStartTick, long thrustTick, long actionEndTick,
                         long cooldownEndTick, long serverTick, Variant variant,
                         boolean firstShieldAttack, double animationDurationTicks) {
        private static void encode(Status p, FriendlyByteBuf b) {
            b.writeLong(p.sequence); b.writeLong(p.revision); b.writeEnum(p.phase);
            b.writeEnum(p.rejectReason); b.writeVarInt(p.entityId); b.writeUUID(p.playerId);
            b.writeResourceLocation(p.dimension); b.writeByte(p.slot);
            b.writeLong(p.pressTick); b.writeLong(p.attackStartTick); b.writeLong(p.thrustTick);
            b.writeLong(p.actionEndTick); b.writeLong(p.cooldownEndTick); b.writeLong(p.serverTick);
            b.writeEnum(p.variant); b.writeBoolean(p.firstShieldAttack);
            b.writeDouble(p.animationDurationTicks);
        }

        private static Status decode(FriendlyByteBuf b) {
            return new Status(b.readLong(), b.readLong(), b.readEnum(Phase.class),
                    b.readEnum(RejectReason.class), b.readVarInt(), b.readUUID(),
                    b.readResourceLocation(), b.readUnsignedByte(), b.readLong(), b.readLong(),
                    b.readLong(), b.readLong(), b.readLong(), b.readLong(), b.readEnum(Variant.class),
                    b.readBoolean(), b.readDouble());
        }

        private static void handle(Status p, Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            context.enqueueWork(() -> clientReceiver.accept(p));
            context.setPacketHandled(true);
        }
    }
}
