package com.sheralle.knightsedge.network;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.util.PoisonDipTimeline;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/** Generation identifies custody; messageSequence orders snapshots in one logical-server stream. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class PoisonDipNetwork {
    private static final String VERSION = "2";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(KnightsEdge.MOD_ID, "poison_dip"), () -> VERSION, VERSION::equals, VERSION::equals);
    @FunctionalInterface public interface ClientReceiver {
        void accept(Status packet, Connection source, Object queuedEpoch);
    }
    private static ClientReceiver receiver = (packet, source, epoch) -> { };
    private static Supplier<Object> clientEpoch = () -> null;
    private static boolean registered;
    private PoisonDipNetwork() { }
    @SubscribeEvent public static void setup(FMLCommonSetupEvent event) { register(); }
    public static synchronized void register() {
        if (registered) return;
        CHANNEL.registerMessage(0, Status.class, Status::encode, Status::decode, Status::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        registered = true;
    }
    public static void setClientReceiver(ClientReceiver client, Supplier<Object> epoch) {
        receiver = client; clientEpoch = epoch;
    }
    public static void send(ServerPlayer player, Status status) {
        if (player.connection != null && player.connection.connection.isConnected())
            CHANNEL.sendTo(status, player.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
    }
    public record Status(UUID stream, UUID session, UUID owner, long sequence, long messageSequence,
                         ResourceLocation dimension, BlockPos cauldron, PoisonDipTimeline.Direction direction,
                         long startTick, long serverTick, boolean active, ItemStack stack) {
        private static void encode(Status p, FriendlyByteBuf b) {
            b.writeUUID(p.stream); b.writeUUID(p.session); b.writeUUID(p.owner);
            b.writeLong(p.sequence); b.writeLong(p.messageSequence); b.writeResourceLocation(p.dimension);
            b.writeBlockPos(p.cauldron); b.writeEnum(p.direction);
            b.writeLong(p.startTick); b.writeLong(p.serverTick); b.writeBoolean(p.active); b.writeItem(p.stack);
        }
        private static Status decode(FriendlyByteBuf b) {
            return new Status(b.readUUID(), b.readUUID(), b.readUUID(), b.readLong(), b.readLong(),
                    b.readResourceLocation(), b.readBlockPos(), b.readEnum(PoisonDipTimeline.Direction.class),
                    b.readLong(), b.readLong(), b.readBoolean(), b.readItem());
        }
        private static void handle(Status packet, Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            Connection source = context.getNetworkManager();
            // Only an opaque volatile token is read here. World/connection identity is checked
            // on the client thread, so work queued for an old world cannot bind a fresh epoch.
            Object queuedEpoch = clientEpoch.get();
            ClientReceiver target = receiver;
            context.enqueueWork(() -> target.accept(packet, source, queuedEpoch));
            context.setPacketHandled(true);
        }
    }
}
