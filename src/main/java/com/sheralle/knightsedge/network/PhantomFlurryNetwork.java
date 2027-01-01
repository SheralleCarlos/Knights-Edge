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
import java.util.function.Consumer;

public final class PhantomFlurryNetwork {
    public static final int TOTAL_TICKS = 22;
    private static final String PROTOCOL = "1";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(KnightsEdge.MOD_ID, "phantom_flurry"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);
    private static boolean registered;
    private static Consumer<ServerPlayer> serverReceiver;
    private static Consumer<Trigger> clientReceiver;

    private PhantomFlurryNetwork() { }

    public static void register() {
        if (registered) return;
        registered = true;
        CHANNEL.registerMessage(0, Cast.class, Cast::encode, Cast::decode, Cast::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(1, Trigger.class, Trigger::encode, Trigger::decode, Trigger::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    public static void setServerReceiver(Consumer<ServerPlayer> receiver) { serverReceiver = receiver; }
    public static void setClientReceiver(Consumer<Trigger> receiver) { clientReceiver = receiver; }
    public static void sendCast() { CHANNEL.sendToServer(new Cast()); }

    public static void broadcast(ServerPlayer player) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), new Trigger(player.getUUID()));
    }

    public record Cast() {
        static void encode(Cast msg, FriendlyByteBuf buf) { }
        static Cast decode(FriendlyByteBuf buf) { return new Cast(); }
        static void handle(Cast msg, java.util.function.Supplier<NetworkEvent.Context> ctxSupplier) {
            NetworkEvent.Context ctx = ctxSupplier.get();
            ctx.enqueueWork(() -> {
                ServerPlayer sender = ctx.getSender();
                if (sender != null && serverReceiver != null) serverReceiver.accept(sender);
            });
            ctx.setPacketHandled(true);
        }
    }

    public record Trigger(UUID playerId) {
        static void encode(Trigger msg, FriendlyByteBuf buf) { buf.writeUUID(msg.playerId); }
        static Trigger decode(FriendlyByteBuf buf) { return new Trigger(buf.readUUID()); }
        static void handle(Trigger msg, java.util.function.Supplier<NetworkEvent.Context> ctxSupplier) {
            NetworkEvent.Context ctx = ctxSupplier.get();
            ctx.enqueueWork(() -> {
                if (clientReceiver != null) clientReceiver.accept(msg);
            });
            ctx.setPacketHandled(true);
        }
    }
}
