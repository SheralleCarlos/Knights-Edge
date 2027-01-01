package com.sheralle.knightsedge.network;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.event.StanceEvents;
import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.registry.ModEnchantments;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class StanceNetwork {
    private static final String VERSION = "3";
    public static final int HOLD_THRESHOLD = SpearThrustNetwork.TAP_MAX_TICKS + 1;
    public static final int VISUAL_RADIUS = 32;
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(KnightsEdge.MOD_ID, "stance"), () -> VERSION,
            VERSION::equals, VERSION::equals);
    private static boolean registered;
    private static Consumer<Status> clientReceiver = status -> { };
    private static Consumer<Aim> aimReceiver = aim -> { };

    private StanceNetwork() {
    }

    public static synchronized void register() {
        if (registered) {
            return;
        }
        CHANNEL.registerMessage(0, Input.class, Input::encode, Input::decode, Input::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(1, Status.class, Status::encode, Status::decode, Status::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(2, Aim.class, Aim::encode, Aim::decode, Aim::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        registered = true;
    }

    // Installed only by the physical-client event instance; no client classes on a server.
    public static void setClientReceiver(Consumer<Status> receiver) {
        clientReceiver = receiver;
    }

    public static void setAimReceiver(Consumer<Aim> receiver) { aimReceiver = receiver; }

    public static void send(Input input) {
        CHANNEL.sendToServer(input);
    }

    public static int stanceLevel(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof SpearItem)) {
            return 0;
        }
        int level = EnchantmentHelper.getItemEnchantmentLevel(ModEnchantments.STANCE.get(), stack);
        return level >= 1 && level <= 2 ? level : 0;
    }

    public static int fullChargeTicks(int level) {
        return level == 2 ? 24 : 30;
    }

    public static double multiplier(int level, int ticks) {
        return 0.6D + (level == 2 ? 1.3D : 1.2D)
                * Math.max(0, Math.min(ticks, fullChargeTicks(level))) / fullChargeTicks(level);
    }

    public static void sync(ServerPlayer player, long sequence, Phase phase, int ticks, int level,
                            boolean nearby) {
        long now = player.level().getGameTime();
        Status status = new Status(sequence, phase, ticks, level, player.getId(), player.getUUID(),
                player.level().dimension().location(), player.getLookAngle(), 1, now, now,
                phase == Phase.CANCEL || phase == Phase.END || phase == Phase.TAP ? now : -1,
                now, player.getYRot(), player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT,
                player.getLookAngle());
        sync(player, status, nearby);
    }

    public static void sync(ServerPlayer player, Status status, boolean nearby) {
        for (ServerPlayer viewer : player.serverLevel().players()) {
            if ((viewer == player || nearby && viewer.distanceToSqr(player) <= VISUAL_RADIUS * VISUAL_RADIUS)
                    && viewer.connection != null && viewer.connection.connection.isConnected()) {
                CHANNEL.sendTo(status, viewer.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
            }
        }
    }

    public static void sendAim(ServerPlayer player, Aim aim) {
        if (player.connection != null && player.connection.connection.isConnected())
            CHANNEL.sendTo(aim, player.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
    }

    public enum Action { START, RELEASE, CANCEL, KEEP_ALIVE }
    public enum Phase { PREPARE, CHARGING, TAP, RELEASE, CANCEL, RECOVER, END }

    public record Input(Action action, long sequence, int slot, int level, ResourceLocation dimension) {
        private static void encode(Input packet, FriendlyByteBuf buffer) {
            buffer.writeEnum(packet.action);
            buffer.writeLong(packet.sequence);
            buffer.writeByte(packet.slot);
            buffer.writeByte(packet.level);
            buffer.writeResourceLocation(packet.dimension);
        }

        private static Input decode(FriendlyByteBuf buffer) {
            return new Input(buffer.readEnum(Action.class), buffer.readLong(), buffer.readUnsignedByte(),
                    buffer.readUnsignedByte(), buffer.readResourceLocation());
        }

        private static void handle(Input packet, Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) {
                    StanceEvents.handleInput(player, packet);
                }
            });
            context.setPacketHandled(true);
        }
    }

    public record Status(long sequence, Phase phase, int ticks, int level, int entityId, UUID playerId,
                         ResourceLocation dimension, Vec3 direction, long revision,
                         long actionStartTick, long phaseStartTick, long actionEndTick, long serverTick,
                         float baseYaw, boolean mirrored, Vec3 sweepDirection) {
        public Status(long sequence, Phase phase, int ticks, int level, int entityId, UUID playerId,
                      ResourceLocation dimension, Vec3 direction) {
            this(sequence, phase, ticks, level, entityId, playerId, dimension, direction, 0, -1, -1, -1, -1,
                    com.sheralle.knightsedge.util.StanceTimeline.yaw(direction, 0), false, direction);
        }

        private static void encode(Status packet, FriendlyByteBuf buffer) {
            buffer.writeLong(packet.sequence);
            buffer.writeEnum(packet.phase);
            buffer.writeByte(packet.ticks);
            buffer.writeByte(packet.level);
            buffer.writeVarInt(packet.entityId);
            buffer.writeUUID(packet.playerId);
            buffer.writeResourceLocation(packet.dimension);
            buffer.writeFloat((float) packet.direction.x);
            buffer.writeFloat((float) packet.direction.y);
            buffer.writeFloat((float) packet.direction.z);
            buffer.writeLong(packet.revision);
            buffer.writeLong(packet.actionStartTick);
            buffer.writeLong(packet.phaseStartTick);
            buffer.writeLong(packet.actionEndTick);
            buffer.writeLong(packet.serverTick);
            buffer.writeFloat(packet.baseYaw);
            buffer.writeBoolean(packet.mirrored);
            buffer.writeDouble(packet.sweepDirection.x);
            buffer.writeDouble(packet.sweepDirection.y);
            buffer.writeDouble(packet.sweepDirection.z);
        }

        private static Status decode(FriendlyByteBuf buffer) {
            return new Status(buffer.readLong(), buffer.readEnum(Phase.class), buffer.readUnsignedByte(),
                    buffer.readUnsignedByte(), buffer.readVarInt(), buffer.readUUID(), buffer.readResourceLocation(),
                    new Vec3(buffer.readFloat(), buffer.readFloat(), buffer.readFloat()), buffer.readLong(),
                    buffer.readLong(), buffer.readLong(), buffer.readLong(), buffer.readLong(), buffer.readFloat(),
                    buffer.readBoolean(), new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()));
        }

        private static void handle(Status packet, Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            context.enqueueWork(() -> clientReceiver.accept(packet));
            context.setPacketHandled(true);
        }
    }

    /** Only an accepted server damage source can create this owner-camera notification. */
    public record Aim(long sequence, long revision, long serverTick, int entityId, UUID playerId,
                      ResourceLocation dimension, Vec3 direction) {
        private static void encode(Aim p, FriendlyByteBuf b) {
            b.writeLong(p.sequence); b.writeLong(p.revision); b.writeLong(p.serverTick);
            b.writeVarInt(p.entityId); b.writeUUID(p.playerId); b.writeResourceLocation(p.dimension);
            b.writeDouble(p.direction.x); b.writeDouble(p.direction.y); b.writeDouble(p.direction.z);
        }

        private static Aim decode(FriendlyByteBuf b) {
            return new Aim(b.readLong(), b.readLong(), b.readLong(), b.readVarInt(), b.readUUID(),
                    b.readResourceLocation(), new Vec3(b.readDouble(), b.readDouble(), b.readDouble()));
        }

        private static void handle(Aim packet, Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            context.enqueueWork(() -> aimReceiver.accept(packet));
            context.setPacketHandled(true);
        }
    }
}
