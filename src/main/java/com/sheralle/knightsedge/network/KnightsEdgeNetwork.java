package com.sheralle.knightsedge.network;

import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.world.PoisonCauldronSavedData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;
import org.slf4j.Logger;

import java.util.Set;

public final class KnightsEdgeNetwork {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String PROTOCOL_VERSION = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(KnightsEdge.MOD_ID, "main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals
    );

    private static int packetId = 0;

    private KnightsEdgeNetwork() {
    }

    public static void register() {
        CHANNEL.registerMessage(
                packetId++,
                SyncPoisonCauldronsS2CPacket.class,
                SyncPoisonCauldronsS2CPacket::encode,
                SyncPoisonCauldronsS2CPacket::decode,
                SyncPoisonCauldronsS2CPacket::handle
        );
    }

    public static void syncPoisonCauldrons(ServerLevel level) {
        Set<Long> positions = PoisonCauldronSavedData.get(level).getAllPositions();
        SyncPoisonCauldronsS2CPacket packet = new SyncPoisonCauldronsS2CPacket(level.dimension().location(), positions);
        int playerCount = 0;
        for (ServerPlayer player : level.players()) {
            CHANNEL.sendTo(packet, player.connection.connection, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT);
            playerCount++;
        }
        LOGGER.info(
                "Poison cauldron sync sent | dimension={} | count={} | syncPlayerCount={}",
                level.dimension().location(),
                positions.size(),
                playerCount
        );
    }

    public static void syncPoisonCauldrons(ServerPlayer player) {
        if (player.level() instanceof ServerLevel serverLevel) {
            Set<Long> positions = PoisonCauldronSavedData.get(serverLevel).getAllPositions();
            SyncPoisonCauldronsS2CPacket packet = new SyncPoisonCauldronsS2CPacket(serverLevel.dimension().location(), positions);
            CHANNEL.sendTo(packet, player.connection.connection, net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT);
            LOGGER.info(
                    "Poison cauldron sync sent to player | player={} | dimension={} | count={} | syncPlayerCount=1",
                    player.getScoreboardName(),
                    serverLevel.dimension().location(),
                    positions.size()
            );
        }
    }
}
