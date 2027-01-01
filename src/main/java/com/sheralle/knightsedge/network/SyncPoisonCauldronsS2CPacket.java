package com.sheralle.knightsedge.network;

import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.client.PoisonCauldronClientState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkEvent;
import org.slf4j.Logger;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Supplier;

public record SyncPoisonCauldronsS2CPacket(ResourceLocation dimensionId, Set<Long> positions) {
    private static final Logger LOGGER = LogUtils.getLogger();

    public static void encode(SyncPoisonCauldronsS2CPacket packet, FriendlyByteBuf buffer) {
        buffer.writeResourceLocation(packet.dimensionId);
        buffer.writeVarInt(packet.positions.size());
        for (Long position : packet.positions) {
            buffer.writeLong(position);
        }
    }

    public static SyncPoisonCauldronsS2CPacket decode(FriendlyByteBuf buffer) {
        ResourceLocation dimensionId = buffer.readResourceLocation();
        int size = buffer.readVarInt();
        Set<Long> positions = new LinkedHashSet<>();
        for (int index = 0; index < size; index++) {
            positions.add(buffer.readLong());
        }
        return new SyncPoisonCauldronsS2CPacket(dimensionId, positions);
    }

    public static void handle(SyncPoisonCauldronsS2CPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> {
            PoisonCauldronClientState.replacePositions(packet.dimensionId, packet.positions);
            LOGGER.info(
                    "Poison cauldron packet handled on client thread | dimension={} | count={}",
                    packet.dimensionId,
                    packet.positions.size()
            );
        });
        context.setPacketHandled(true);
    }
}
