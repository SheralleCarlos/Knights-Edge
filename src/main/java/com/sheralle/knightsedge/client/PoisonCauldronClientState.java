package com.sheralle.knightsedge.client;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

public final class PoisonCauldronClientState {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<ResourceLocation, Set<Long>> POSITIONS_BY_DIMENSION = new HashMap<>();

    private PoisonCauldronClientState() {
    }

    public static void replacePositions(ResourceLocation dimensionId, Set<Long> positions) {
        POSITIONS_BY_DIMENSION.put(dimensionId, new LinkedHashSet<>(positions));
        LOGGER.info(
                "Poison cauldron client sync received | dimension={} | count={} | clientCacheSize={}",
                dimensionId,
                positions.size(),
                POSITIONS_BY_DIMENSION.get(dimensionId).size()
        );
    }

    public static Set<Long> getPositions(Level level) {
        return POSITIONS_BY_DIMENSION.getOrDefault(level.dimension().location(), Set.of());
    }

    public static boolean isPoisonCauldron(Level level, BlockPos blockPos) {
        return getPositions(level).contains(blockPos.asLong());
    }

    public static void clearAll() {
        POSITIONS_BY_DIMENSION.clear();
        LOGGER.info("Poison cauldron client cache cleared");
    }
}
