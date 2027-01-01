package com.sheralle.knightsedge.casting;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Server-only spatial invalidation; values contain positions, never levels or paid ledgers. */
@Mod.EventBusSubscriber(modid = "knights_edge")
public final class CastingStructureCacheV009 {
    private static final Map<Level, Index> LEVELS = new WeakHashMap<>();
    private static final class Index {
        final Map<BlockPos, Set<BlockPos>> watchers = new HashMap<>();
        final Map<BlockPos, Set<BlockPos>> watched = new HashMap<>();
        final Map<BlockPos, BlockPos> claims = new HashMap<>();
        final Map<Long, Set<BlockPos>> chunks = new HashMap<>();
    }
    static void register(CastingFuelEntityV009 fuel) {
        Level level = fuel.getLevel(); if (level == null || level.isClientSide) return;
        Index index = LEVELS.computeIfAbsent(level, ignored -> new Index());
        BlockPos root = fuel.getBlockPos(); Set<BlockPos> old = index.watched.remove(root);
        if (old != null) for (BlockPos pos : old) {
            Set<BlockPos> chunkRoots = index.chunks.get(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
            if (chunkRoots != null) {
                chunkRoots.remove(root);
                if (chunkRoots.isEmpty()) index.chunks.remove(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
            }
            Set<BlockPos> list = index.watchers.get(pos);
            if (list != null) { list.remove(root); if (list.isEmpty()) index.watchers.remove(pos); }
        }
        Set<BlockPos> cells = new HashSet<>();
        var possible = CastingStructureV009.layout(4,fuel.layout().front(),fuel.layout().mirrored());
        for (var cell : possible.cells()) cells.add(possible.at(root, cell).immutable());
        index.watched.put(root.immutable(), cells);
        for (BlockPos pos : cells) {
            index.watchers.computeIfAbsent(pos, ignored -> new HashSet<>()).add(root.immutable());
            index.chunks.computeIfAbsent(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4), ignored -> new HashSet<>()).add(root.immutable());
        }
    }
    static boolean available(CastingFuelEntityV009 fuel, CastingStructureV009.Layout layout) {
        Index index = LEVELS.get(fuel.getLevel()); if (index == null) return true;
        for (var cell : layout.cells()) {
            BlockPos claimant = index.claims.get(layout.at(fuel.getBlockPos(), cell));
            if (claimant != null && !claimant.equals(fuel.getBlockPos())) return false;
        }
        return true;
    }
    static void claim(CastingFuelEntityV009 fuel) {
        Index index = LEVELS.get(fuel.getLevel());
        if (index != null) for (var cell : fuel.layout().cells())
            index.claims.put(fuel.layout().at(fuel.getBlockPos(), cell).immutable(), fuel.getBlockPos().immutable());
    }
    static void forget(CastingFuelEntityV009 fuel) {
        Index index = LEVELS.get(fuel.getLevel()); if (index == null) return;
        BlockPos root = fuel.getBlockPos();
        index.claims.entrySet().removeIf(entry -> entry.getValue().equals(root));
        Set<BlockPos> cells = index.watched.remove(root);
        if (cells != null) for (BlockPos pos : cells) {
            Set<BlockPos> chunkRoots = index.chunks.get(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
            if (chunkRoots != null) {
                chunkRoots.remove(root);
                if (chunkRoots.isEmpty()) index.chunks.remove(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
            }
            Set<BlockPos> list = index.watchers.get(pos);
            if (list != null) { list.remove(root); if (list.isEmpty()) index.watchers.remove(pos); }
        }
    }
    public static boolean claimed(Level level, BlockPos pos) {
        if (level.isClientSide) return false;
        Index index = LEVELS.get(level); return index != null && index.claims.containsKey(pos);
    }
    public static void invalidate(Level level, BlockPos changed) {
        if (level.isClientSide) return;
        Index index = LEVELS.get(level); if (index == null) return;
        Set<BlockPos> roots = index.watchers.get(changed); if (roots == null) return;
        for (BlockPos root : List.copyOf(roots)) if (level.hasChunkAt(root)
            && level.getBlockEntity(root) instanceof CastingFuelEntityV009 fuel) fuel.invalidateStructure();
    }
    static CastingFuelEntityV009 candidate(Level level, BlockPos module, CastingAssemblyLayout.Role role) {
        Index index = LEVELS.get(level); if (index == null) return null;
        Set<BlockPos> roots = index.watchers.get(module); if (roots == null) return null;
        CastingFuelEntityV009 found = null;
        for (BlockPos root : roots) if (level.hasChunkAt(root)
            && level.getBlockEntity(root) instanceof CastingFuelEntityV009 fuel && fuel.expectedModule(module, role)) {
            if (found != null && found != fuel) return null;
            found = fuel;
        }
        return found;
    }
    @SubscribeEvent public static void neighbors(BlockEvent.NeighborNotifyEvent event) {
        if (event.getLevel() instanceof Level level) invalidate(level, event.getPos());
    }
    @SubscribeEvent public static void breaking(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof Level level) invalidate(level, event.getPos());
    }
    @SubscribeEvent public static void chunk(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof Level level) || level.isClientSide) return;
        Index index = LEVELS.get(level); if (index == null) return;
        for (BlockPos root : List.copyOf(index.chunks.getOrDefault(event.getChunk().getPos().toLong(), Set.of()))) if (level.hasChunkAt(root)
            && level.getBlockEntity(root) instanceof CastingFuelEntityV009 fuel
            && fuel.touchesChunk(event.getChunk().getPos())) fuel.invalidateStructure();
    }
    @SubscribeEvent public static void chunk(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof Level level) || level.isClientSide) return;
        Index index = LEVELS.get(level); if (index == null) return;
        for (BlockPos root : List.copyOf(index.chunks.getOrDefault(event.getChunk().getPos().toLong(), Set.of()))) if (level.hasChunkAt(root)
            && level.getBlockEntity(root) instanceof CastingFuelEntityV009 fuel
            && fuel.touchesChunk(event.getChunk().getPos())) fuel.invalidateStructure();
        // Address-only reservations survive chunk suspension; no writes or forced loads.
    }
    private CastingStructureCacheV009() {}
}
