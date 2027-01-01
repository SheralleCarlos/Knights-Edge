package com.sheralle.knightsedge.casting;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.*;
import net.minecraftforge.network.simple.SimpleChannel;
import java.util.Optional;
import java.util.function.Supplier;

public final class CastingNetwork {
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(CastingRegistry.id("casting"), () -> "1", "1"::equals, "1"::equals);
    public record Action(int containerId, BlockPos pos, int action, int revision) {
        public static void encode(Action packet, FriendlyByteBuf buf) { buf.writeVarInt(packet.containerId); buf.writeBlockPos(packet.pos); buf.writeByte(packet.action); buf.writeInt(packet.revision); }
        public static Action decode(FriendlyByteBuf buf) { return new Action(buf.readVarInt(), buf.readBlockPos(), buf.readUnsignedByte(), buf.readInt()); }
        public static void handle(Action packet, Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player == null || packet.action > 3 || !(player.containerMenu instanceof CastingMenu menu) || menu.containerId != packet.containerId || !menu.machine.getBlockPos().equals(packet.pos) || !player.level().hasChunkAt(packet.pos) || !menu.stillValid(player)) return;
                menu.machine.action(player, packet.action, packet.revision); menu.broadcastChanges();
            }); context.setPacketHandled(true);
        }
    }
    public static void register() { CHANNEL.registerMessage(0, Action.class, Action::encode, Action::decode, Action::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER)); }
    private CastingNetwork() {}
}
