package com.sheralle.knightsedge.world;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.SavedData;
import org.slf4j.Logger;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

public class PoisonCauldronSavedData extends SavedData {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String DATA_NAME = "knights_edge_poison_cauldron";
    private static final String POSITIONS_TAG = "Positions";

    private final Set<Long> poisonCauldronPositions = new HashSet<>();

    public static PoisonCauldronSavedData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(PoisonCauldronSavedData::load, PoisonCauldronSavedData::new, DATA_NAME);
    }

    public static PoisonCauldronSavedData load(CompoundTag tag) {
        PoisonCauldronSavedData data = new PoisonCauldronSavedData();
        ListTag positions = tag.getList(POSITIONS_TAG, Tag.TAG_LONG);
        for (int index = 0; index < positions.size(); index++) {
            data.poisonCauldronPositions.add(((LongTag) positions.get(index)).getAsLong());
        }
        return data;
    }

    public boolean isPoisonCauldron(ServerLevel level, BlockPos blockPos) {
        long posKey = blockPos.asLong();
        if (!poisonCauldronPositions.contains(posKey)) {
            return false;
        }

        if (!level.getBlockState(blockPos).is(Blocks.WATER_CAULDRON)) {
            poisonCauldronPositions.remove(posKey);
            setDirty();
            LOGGER.info(
                    "Poison cauldron removed | reason=invalid_block | pos={} | dimension={}",
                    blockPos,
                    level.dimension().location()
            );
            return false;
        }

        return true;
    }

    public boolean markPoisonCauldron(ServerLevel level, BlockPos blockPos) {
        if (!level.getBlockState(blockPos).is(Blocks.WATER_CAULDRON)) {
            return false;
        }

        boolean added = poisonCauldronPositions.add(blockPos.asLong());
        if (added) {
            setDirty();
            LOGGER.info(
                    "Poison cauldron saved data marked | pos={} | dimension={} | trackedCount={}",
                    blockPos,
                    level.dimension().location(),
                    poisonCauldronPositions.size()
            );
        }
        return added;
    }

    public boolean clearPoisonCauldron(ServerLevel level, BlockPos blockPos, String reason) {
        boolean removed = poisonCauldronPositions.remove(blockPos.asLong());
        if (removed) {
            setDirty();
            LOGGER.info(
                    "Poison cauldron removed | reason={} | pos={} | dimension={} | trackedCount={}",
                    reason,
                    blockPos,
                    level.dimension().location(),
                    poisonCauldronPositions.size()
            );
        } else {
            LOGGER.info(
                    "Poison cauldron remove skipped | reason={} | pos={} | dimension={} | trackedCount={}",
                    reason,
                    blockPos,
                    level.dimension().location(),
                    poisonCauldronPositions.size()
            );
        }
        return removed;
    }

    public Set<Long> getAllPositions() {
        return new LinkedHashSet<>(poisonCauldronPositions);
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag positions = new ListTag();
        for (Long position : poisonCauldronPositions) {
            positions.add(LongTag.valueOf(position));
        }
        tag.put(POSITIONS_TAG, positions);
        return tag;
    }
}
