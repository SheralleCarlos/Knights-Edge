package com.sheralle.knightsedge.casting;

import net.minecraft.core.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.level.BlockEvent;
import java.util.*;

/** Native-cell ownership only; the lower BE remains the sole paid-state owner. */
public final class CastingFootprint {
    public static final int READY = 0, LEGACY = 1, UNLOADED = 2, BOUNDARY = 3,
            CONFLICT = 4, ENTITY = 5, DENIED = 6, INCOMPLETE = 7;
    private static final Map<Level, Set<BlockPos>> MUTATING = new WeakHashMap<>();
    private static final ThreadLocal<Boolean> BREAK_PROBE = ThreadLocal.withInitial(() -> false);
    public static AABB bounds(BlockPos lower) { return new AABB(lower.getX() - .25, lower.getY(), lower.getZ() - .25, lower.getX() + 1.25, lower.getY() + 2, lower.getZ() + 1.25); }
    public static List<BlockPos> cells(BlockPos lower) {
        List<BlockPos> result = new ArrayList<>(18);
        for (int y = 0; y < 2; y++) for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) result.add(lower.offset(x, y, z));
        return result;
    }
    public static boolean mutating(Level level, BlockPos lower) { return MUTATING.getOrDefault(level, Set.of()).contains(lower); }
    private static void begin(Level level, BlockPos lower) { MUTATING.computeIfAbsent(level, l -> new HashSet<>()).add(lower.immutable()); }
    private static void end(Level level, BlockPos lower) { Set<BlockPos> active = MUTATING.get(level); if (active != null) { active.remove(lower); if (active.isEmpty()) MUTATING.remove(level); } }
    public static BlockPos connector(BlockPos lower, Direction facing) { return lower.above().relative(facing.getOpposite()); }
    public static boolean source(Level level, BlockPos lower) {
        if (!level.hasChunkAt(lower)) return false;
        BlockState state = level.getBlockState(lower);
        return state.is(CastingRegistry.FURNACE.get()) && state.getValue(CastingMachineBlock.LEGACY) && state.getValue(CastingMachineBlock.HALF) == DoubleBlockHalf.LOWER;
    }
    public static BlockState reservation(BlockPos lower, BlockPos cell, Direction facing) {
        return CastingRegistry.RESERVATION.get().defaultBlockState().setValue(CastingReservationBlock.X, cell.getX() - lower.getX() + 1).setValue(CastingReservationBlock.Z, cell.getZ() - lower.getZ() + 1)
                .setValue(CastingMachineBlock.HALF, cell.getY() == lower.getY() ? DoubleBlockHalf.LOWER : DoubleBlockHalf.UPPER).setValue(CastingMachineBlock.FACING, facing);
    }
    public static BlockPos owner(BlockState state, BlockPos pos) {
        if (state.is(CastingRegistry.FURNACE.get())) return CastingMachineBlock.lower(pos, state);
        if (state.is(CastingRegistry.RESERVATION.get())) return pos.offset(1 - state.getValue(CastingReservationBlock.X), state.getValue(CastingMachineBlock.HALF) == DoubleBlockHalf.UPPER ? -1 : 0, 1 - state.getValue(CastingReservationBlock.Z));
        if (state.is(CastingRegistry.PIPE.get()) && state.getValue(CastingPipeBlock.CONNECTOR)) return pos.relative(state.getValue(CastingPipeBlock.FURNACE_FACING)).below();
        return null;
    }
    private static boolean matching(BlockState state, BlockPos pos, BlockPos lower, Direction facing) {
        BlockPos owner = owner(state, pos);
        if (!lower.equals(owner)) return false;
        if (state.is(CastingRegistry.PIPE.get())) return pos.equals(connector(lower, facing)) && state.getValue(CastingPipeBlock.FURNACE_FACING) == facing;
        return state.getValue(CastingMachineBlock.FACING) == facing;
    }
    private static int boundary(Level level, BlockPos lower) {
        AABB envelope = bounds(lower);
        var border = level.getWorldBorder();
        // The native AABB overload tests intersection, not full containment.
        if (!(envelope.minX >= border.getMinX() && envelope.maxX <= border.getMaxX()
                && envelope.minZ >= border.getMinZ() && envelope.maxZ <= border.getMaxZ())) return BOUNDARY;
        for (BlockPos cell : cells(lower)) {
            if (!level.isInWorldBounds(cell) || !level.getWorldBorder().isWithinBounds(cell)) return BOUNDARY;
            if (!level.hasChunkAt(cell)) return UNLOADED;
        }
        return READY;
    }
    public static int readiness(Level level, BlockPos lower) {
        int edge = boundary(level, lower); if (edge != READY) return edge;
        if (!CastingMachineBlock.validPair(level, lower)) return INCOMPLETE;
        Direction facing = level.getBlockState(lower).getValue(CastingMachineBlock.FACING);
        for (BlockPos cell : cells(lower)) if (!matching(level.getBlockState(cell), cell, lower, facing)) return CONFLICT;
        return READY;
    }
    public static int preflight(Level level, BlockPos lower, Direction facing, Player player, ItemStack held, Direction hitFace, boolean repairing) {
        int edge = boundary(level, lower); if (edge != READY) return edge;
        for (BlockPos cell : cells(lower)) {
            if (player != null && (!player.mayBuild() || !level.mayInteract(player, cell) || !player.mayUseItemAt(cell, hitFace, held))) return DENIED;
            BlockState current = level.getBlockState(cell);
            if (repairing && matching(current, cell, lower, facing)) continue;
            if (current.isAir()) continue;
            if (cell.equals(connector(lower, facing)) && current.is(CastingRegistry.PIPE.get()) && !current.getValue(CastingPipeBlock.CONNECTOR)) continue;
            return CONFLICT;
        }
        return level.isUnobstructed(null, Shapes.create(bounds(lower))) ? READY : ENTITY;
    }
    public static boolean canPlace(BlockPlaceContext context, Direction facing) {
        return preflight(context.getLevel(), context.getClickedPos(), facing, context.getPlayer(), context.getItemInHand(), context.getClickedFace(), false) == READY;
    }
    private static boolean writeRing(Level level, BlockPos lower, Direction facing) {
        for (BlockPos cell : cells(lower)) {
            if (cell.getX() == lower.getX() && cell.getZ() == lower.getZ()) continue;
            BlockState current = level.getBlockState(cell), next;
            if (cell.equals(connector(lower, facing)) && current.is(CastingRegistry.PIPE.get())) next = current.setValue(CastingPipeBlock.CONNECTOR, true).setValue(CastingPipeBlock.FURNACE_FACING, facing);
            else next = reservation(lower, cell, facing);
            if (!current.equals(next) && !level.setBlock(cell, next, 3)) return false;
        }
        return true;
    }
    public static boolean placeCaptured(BlockPlaceContext context, BlockState state) {
        Level level = context.getLevel(); BlockPos lower = context.getClickedPos(); Direction facing = state.getValue(CastingMachineBlock.FACING);
        if (!canPlace(context, facing) || !level.isClientSide && (!level.captureBlockSnapshots || context.getPlayer() == null)) return false;
        int start = level.capturedBlockSnapshots.size(); begin(level, lower);
        boolean success = false;
        try {
            success = level.setBlock(lower, state, 3) && level.setBlock(lower.above(), state.setValue(CastingMachineBlock.HALF, DoubleBlockHalf.UPPER), 3) && writeRing(level, lower, facing);
            return success;
        } finally {
            // Forge only rolls back consuming use results, not a partial failed place.
            if (!success && !level.isClientSide) rollback(level, start);
            end(level, lower);
        }
    }
    private static void rollback(Level level, int start) {
        boolean capture = level.captureBlockSnapshots, restoring = level.restoringBlockSnapshots;
        level.captureBlockSnapshots = false; level.restoringBlockSnapshots = true;
        try { for (int i = level.capturedBlockSnapshots.size() - 1; i >= start; i--) level.capturedBlockSnapshots.get(i).restore(true, false); }
        finally { level.capturedBlockSnapshots.subList(start, level.capturedBlockSnapshots.size()).clear(); level.restoringBlockSnapshots = restoring; level.captureBlockSnapshots = capture; }
    }
    public static boolean repair(Level level, BlockPos lower, Player player, Direction face) {
        if (level.isClientSide || level.captureBlockSnapshots || level.restoringBlockSnapshots || !CastingMachineBlock.validPair(level, lower) || !(level.getBlockEntity(lower) instanceof CastingMachineEntity machine) || machine.invalid) return false;
        Direction facing = level.getBlockState(lower).getValue(CastingMachineBlock.FACING);
        int reason = preflight(level, lower, facing, player, ItemStack.EMPTY, face, true);
        if (reason != READY) { if (machine.footprintReason != reason) { machine.footprintReason = reason; machine.changed(true); } return false; }
        int start = level.capturedBlockSnapshots.size(); begin(level, lower); level.captureBlockSnapshots = true;
        boolean committed = false;
        try {
            if (!writeRing(level, lower, facing)) return false;
            level.captureBlockSnapshots = false;
            List<BlockSnapshot> changed = new ArrayList<>(level.capturedBlockSnapshots.subList(start, level.capturedBlockSnapshots.size()));
            // Include the paid center cells for protection inspection; never restore them.
            List<BlockSnapshot> inspection = new ArrayList<>(18);
            for (BlockPos cell : cells(lower)) inspection.add(changed.stream().filter(snapshot -> snapshot.getPos().equals(cell)).findFirst().orElseGet(() -> BlockSnapshot.create(level.dimension(), level, cell)));
            if (ForgeEventFactory.onMultiBlockPlace(player, inspection, face) || readiness(level, lower) != READY || level.getBlockEntity(lower) != machine) { machine.footprintReason = DENIED; return false; }
            committed = true;
            level.capturedBlockSnapshots.subList(start, level.capturedBlockSnapshots.size()).clear();
            for (BlockSnapshot snapshot : changed) {
                BlockPos cell = snapshot.getPos(); BlockState next = level.getBlockState(cell);
                next.onPlace(level, cell, snapshot.getReplacedBlock(), false);
                level.markAndNotifyBlock(cell, level.getChunkAt(cell), snapshot.getReplacedBlock(), next, snapshot.getFlag(), 512);
            }
            machine.footprintAuthorized = true; machine.footprintReason = readiness(level, lower); machine.changed(true);
            return machine.footprintReason == READY;
        } finally {
            level.captureBlockSnapshots = false;
            if (!committed) rollback(level, start);
            end(level, lower);
            if (!committed && level.getBlockEntity(lower) == machine) machine.changed(true);
        }
    }
    public static void remove(Level level, BlockPos lower, Direction facing) {
        if (level.isClientSide || level.captureBlockSnapshots || level.restoringBlockSnapshots || mutating(level, lower)) return;
        begin(level, lower);
        try {
            for (BlockPos cell : cells(lower)) {
                if (!level.hasChunkAt(cell)) continue;
                BlockState current = level.getBlockState(cell);
                if (!matching(current, cell, lower, facing)) continue;
                if (current.is(CastingRegistry.PIPE.get())) level.setBlock(cell, current.setValue(CastingPipeBlock.CONNECTOR, false), 3);
                else level.removeBlock(cell, false);
            }
        } finally { end(level, lower); }
    }
    public static boolean mayBreak(Level level, BlockPos lower, BlockPos clicked, Player player) {
        if (BREAK_PROBE.get()) return true;
        if (boundary(level, lower) != READY || !source(level, lower)) return false;
        BREAK_PROBE.set(true);
        try {
            for (BlockPos cell : cells(lower)) {
                if (!level.mayInteract(player, cell) || !player.mayBuild()) return false;
                if (!cell.equals(clicked) && MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, cell, level.getBlockState(cell), player))) return false;
            }
            return true;
        } finally { BREAK_PROBE.set(false); }
    }
    public static VoxelShape collision(BlockPos lower, BlockPos cell) {
        AABB world = bounds(lower), unit = new AABB(cell);
        return Shapes.create(new AABB(Math.max(world.minX, unit.minX) - cell.getX(), Math.max(world.minY, unit.minY) - cell.getY(), Math.max(world.minZ, unit.minZ) - cell.getZ(), Math.min(world.maxX, unit.maxX) - cell.getX(), Math.min(world.maxY, unit.maxY) - cell.getY(), Math.min(world.maxZ, unit.maxZ) - cell.getZ()));
    }
    private static VoxelShape modelBox(double x0, double y0, double z0, double x1, double y1, double z1) { return Shapes.box(x0 / 16, y0 / 16, z0 / 16, x1 / 16, y1 / 16, z1 / 16); }
    private static VoxelShape rotate(VoxelShape shape, Direction facing) {
        VoxelShape result = Shapes.empty(); int turns = CastingPorts.yaw(facing) / 90;
        for (AABB original : shape.toAabbs()) {
            AABB b = original;
            for (int i = 0; i < turns; i++) b = new AABB(1 - b.maxZ, b.minY, b.minX, 1 - b.minZ, b.maxY, b.maxX);
            result = Shapes.or(result, Shapes.create(b));
        }
        return result;
    }
    public static VoxelShape selection(BlockPos lower, BlockPos cell, Direction facing, boolean grilleOpen) {
        VoxelShape whole = Shapes.box(-.25, 0, -.25, 1.25, 2, 1.25);
        // Selection recesses only. Physical collision remains the full V005 envelope.
        VoxelShape holes = Shapes.or(modelBox(16.2, 24.75, 8.2, 19.8, 32, 11.8),
                modelBox(3.75, 22.25, -4, 12.25, 25.75, grilleOpen ? 3 : 2.25),
                modelBox(3.75, 5.05, -4, 12.25, 9.1, 2.3));
        VoxelShape picking = rotate(Shapes.join(whole, holes, BooleanOp.ONLY_FIRST), facing).move(lower.getX(), lower.getY(), lower.getZ());
        return Shapes.join(picking, Shapes.create(new AABB(cell)), BooleanOp.AND).move(-cell.getX(), -cell.getY(), -cell.getZ());
    }
    public static boolean grilleOpen(Level level, BlockPos lower) {
        if (!(level.getBlockEntity(lower) instanceof CastingMachineEntity machine)) return false;
        CastingVisualState visual = machine.visual();
        return level.isClientSide ? visual != null && visual.grilleOpen() : machine.getItem(0).isEmpty() && machine.escrow.isEmpty() && machine.amount == 0;
    }
    private CastingFootprint() {}
}
