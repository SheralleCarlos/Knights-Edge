package com.sheralle.knightsedge.network;

import com.sheralle.knightsedge.KnightsEdge;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

public final class RidingSurgeNetwork {
    private static final String PROTOCOL = "2";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(KnightsEdge.MOD_ID, "riding_surge"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);
    private static boolean registered;
    private static BiConsumer<ServerPlayer, Boolean> serverReceiver;
    private static Consumer<Trigger> clientReceiver;

    private RidingSurgeNetwork() { }

    public static void register() {
        if (registered) return;
        registered = true;
        CHANNEL.registerMessage(0, Cast.class, Cast::encode, Cast::decode, Cast::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(1, Trigger.class, Trigger::encode, Trigger::decode, Trigger::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    public static void setServerReceiver(BiConsumer<ServerPlayer, Boolean> receiver) { serverReceiver = receiver; }
    public static void setClientReceiver(Consumer<Trigger> receiver) { clientReceiver = receiver; }
    public static void sendCast() { sendCast(false); }
    public static void sendCast(boolean leftSlash) { CHANNEL.sendToServer(new Cast(leftSlash)); }

    public static void broadcast(ServerPlayer player, boolean flight, boolean leftSlash) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new Trigger(player.getUUID(), flight, leftSlash));
    }

    public record Cast(boolean leftSlash) {
        static void encode(Cast msg, FriendlyByteBuf buf) { buf.writeBoolean(msg.leftSlash); }
        static Cast decode(FriendlyByteBuf buf) { return new Cast(buf.readBoolean()); }
        static void handle(Cast msg, java.util.function.Supplier<NetworkEvent.Context> ctxSupplier) {
            NetworkEvent.Context ctx = ctxSupplier.get();
            ctx.enqueueWork(() -> {
                ServerPlayer sender = ctx.getSender();
                if (sender != null && serverReceiver != null) serverReceiver.accept(sender, msg.leftSlash);
            });
            ctx.setPacketHandled(true);
        }
    }

    public record Trigger(UUID playerId, boolean flight, boolean leftSlash) {
        static void encode(Trigger msg, FriendlyByteBuf buf) {
            buf.writeUUID(msg.playerId);
            buf.writeBoolean(msg.flight);
            buf.writeBoolean(msg.leftSlash);
        }
        static Trigger decode(FriendlyByteBuf buf) {
            return new Trigger(buf.readUUID(), buf.readBoolean(), buf.readBoolean());
        }
        static void handle(Trigger msg, java.util.function.Supplier<NetworkEvent.Context> ctxSupplier) {
            NetworkEvent.Context ctx = ctxSupplier.get();
            ctx.enqueueWork(() -> {
                if (clientReceiver != null) clientReceiver.accept(msg);
            });
            ctx.setPacketHandled(true);
        }
    }
}
