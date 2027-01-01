package com.sheralle.knightsedge.casting;

import net.minecraft.core.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;

public final class CastingPath {
    public record Segment(BlockPos pos, Direction in, Direction out) {}
    public record Trace(List<Segment> segments, CastingMachineEntity table) {
        public Trace { segments = List.copyOf(segments); }
        public boolean valid() { return table != null && !segments.isEmpty() && segments.size() <= 16; }
    }
    private static final Trace BLOCKED = new Trace(List.of(), null);
    public static CastingMachineEntity destination(Level level, BlockPos source) { return trace(level, source).table(); }
    public static Trace trace(Level level, BlockPos source) {
        if (!CastingMachineBlock.validPair(level, source) || !(level.getBlockEntity(source) instanceof CastingMachineEntity furnace) || !furnace.footprintReady()) return BLOCKED;
        Direction travel = furnace.multiblock()?CastingAssembly.outletFacing(furnace):level.getBlockState(source).getValue(CastingMachineBlock.FACING).getOpposite();
        BlockPos previous = furnace.multiblock()?CastingAssembly.outlet(furnace):source.above();
        if(previous==null)return BLOCKED;
        BlockPos cursor = previous.relative(travel);
        List<Segment> segments = new ArrayList<>();
        Set<BlockPos> visited = new HashSet<>(); int count = 0;
        while (count < 16) {
            if (!level.hasChunkAt(cursor) || !visited.add(cursor)) return BLOCKED;
            BlockState state = level.getBlockState(cursor);
            if (!state.is(CastingRegistry.PIPE.get()) || !CastingPipeBlock.valid(state) || state.getValue(CastingPipeBlock.IN) != travel.getOpposite()) return BLOCKED;
            count++; Direction out = state.getValue(CastingPipeBlock.OUT);
            segments.add(new Segment(cursor.immutable(), state.getValue(CastingPipeBlock.IN), out));
            BlockPos next = cursor.relative(out); int neighbors = 0;
            for (Direction side : Direction.values()) {
                BlockPos neighbor = cursor.relative(side); if (!level.hasChunkAt(neighbor)) return BLOCKED;
                BlockState adjacent = level.getBlockState(neighbor);
                boolean device = neighbor.equals(furnace.multiblock()?CastingAssembly.outlet(furnace):source.above()) || isOutputCell(level,neighbor) || adjacent.is(CastingRegistry.PIPE.get()) || adjacent.is(CastingRegistry.TABLE.get()) || adjacent.is(CastingRegistry.COOLER.get()) || adjacent.is(CastingRegistry.FURNACE.get()) && adjacent.getValue(CastingMachineBlock.LEGACY) && adjacent.getValue(CastingMachineBlock.HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER;
                if (device) { neighbors++; if (!neighbor.equals(previous) && !neighbor.equals(next)) return BLOCKED; }
            }
            if (neighbors != 2 || !level.hasChunkAt(next)) return BLOCKED;
            if (level.getBlockState(next).is(CastingRegistry.TABLE.get())) {
                if (out != Direction.DOWN || !(level.getBlockEntity(next) instanceof CastingMachineEntity table)) return BLOCKED;
                return new Trace(segments, table);
            }
            previous = cursor; cursor = next; travel = out;
        }
        return BLOCKED;
    }

    public enum FlowStatus { VALID, INCOMPLETE, UNLOADED, DISCONNECTED, BRANCH, TOO_LONG, TARGET_BLOCKED, OPEN_SPILL }
    public record FlowTrace(List<Segment> segments, BlockPos outlet,
                            net.minecraft.world.level.block.entity.BlockEntity target, FlowStatus status,BlockPos openEnd) {
        public FlowTrace(List<Segment> segments,BlockPos outlet,net.minecraft.world.level.block.entity.BlockEntity target,FlowStatus status){this(segments,outlet,target,status,null);}
        public FlowTrace { segments = List.copyOf(segments); if (outlet != null) outlet = outlet.immutable();if(openEnd!=null)openEnd=openEnd.immutable(); }
        public boolean valid() { return status == FlowStatus.VALID && target != null && !segments.isEmpty() && segments.size() <= 16; }
        public boolean spill(){return status==FlowStatus.OPEN_SPILL && target==null && outlet!=null && openEnd!=null && segments.size()<=16;}
        public BlockPos terminal(){return openEnd;}
    }
    static FlowTrace blocked(FlowStatus status) { return new FlowTrace(List.of(),null,null,status); }
    /** Output is a live formed address, not a separately registered block or block entity. */
    public static boolean isOutputCell(net.minecraft.world.level.BlockGetter getter,BlockPos pos) {
        var binding=CastingWorldContextV009.binding(getter,pos);
        return binding!=null && pos.equals(CastingLowAdapterV018.output(binding.owner,binding.layout,binding.tank));
    }
    private static boolean flowDevice(Level level,BlockPos pos,BlockState state) {
        return state.is(CastingRegistry.PIPE.get()) || state.is(CastingRegistry.TABLE.get()) || state.is(CastingRegistry.COOLER.get())
            || isOutputCell(level,pos)
            || state.is(CastingRegistry.FURNACE.get()) && state.getValue(CastingMachineBlock.LEGACY)
                && state.getValue(CastingMachineBlock.HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER;
    }
    static boolean emptyEnd(Level level,BlockPos pos){
        return level.hasChunkAt(pos) && !level.isOutsideBuildHeight(pos) && level.getBlockState(pos).isAir() && level.getFluidState(pos).isEmpty();
    }
    /** One bounded actual-world trace; no target search, forced chunks or pipe fluid storage. */
    public static FlowTrace trace(Level level, CastingFuelEntityV009 fuel) {
        if (level == null || level.isClientSide || fuel.getLevel() != level || level.getBlockEntity(fuel.getBlockPos()) != fuel || !fuel.formed())
            return blocked(FlowStatus.INCOMPLETE);
        var plan = fuel.layout(); var port = plan.role(CastingStructureV009.Role.OUTLET);
        BlockPos outlet = fuel.outputCell();
        if (!level.hasChunkAt(outlet)) return blocked(FlowStatus.UNLOADED);
        var projection=CastingWorldContextV009.binding(level,outlet);
        if (projection==null || !projection.owner.equals(fuel.getBlockPos()))return blocked(FlowStatus.INCOMPLETE);
        if(fuel.physicalTank() && (projection.adapter==null || !projection.adapter.complete()))return blocked(FlowStatus.DISCONNECTED);
        Direction travel = port.facing(); BlockPos previous = outlet, cursor = outlet.relative(travel);
        List<Segment> segments = new ArrayList<>(16); Set<BlockPos> visited = new HashSet<>();
        if(emptyEnd(level,cursor))return new FlowTrace(List.of(),outlet,null,FlowStatus.OPEN_SPILL,cursor);
        for (int count = 0; count < 16; count++) {
            if (!level.hasChunkAt(cursor)) return blocked(FlowStatus.UNLOADED);
            if (!visited.add(cursor)) return blocked(FlowStatus.BRANCH);
            BlockState state = level.getBlockState(cursor);
            if (!state.is(CastingRegistry.PIPE.get()) || !CastingPipeBlock.valid(state)
                || state.getValue(CastingPipeBlock.IN) != travel.getOpposite()) return blocked(FlowStatus.DISCONNECTED);
            Direction out = state.getValue(CastingPipeBlock.OUT); BlockPos next = cursor.relative(out);
            int neighbors = 0;
            for (Direction side : Direction.values()) {
                BlockPos neighbor = cursor.relative(side);
                if (!level.hasChunkAt(neighbor)) return blocked(FlowStatus.UNLOADED);
                if (neighbor.equals(outlet) || flowDevice(level,neighbor,level.getBlockState(neighbor))) {
                    neighbors++;
                    if (!neighbor.equals(previous) && !neighbor.equals(next)) return blocked(FlowStatus.BRANCH);
                }
            }
            if(!level.hasChunkAt(next))return blocked(FlowStatus.UNLOADED);
            boolean open=emptyEnd(level,next);
            if (neighbors != (open?1:2)) return blocked(FlowStatus.DISCONNECTED);
            segments.add(new Segment(cursor.immutable(),state.getValue(CastingPipeBlock.IN),out));
            if(open)return new FlowTrace(segments,outlet,null,FlowStatus.OPEN_SPILL,next);
            BlockState end = level.getBlockState(next);
            if (end.is(CastingRegistry.TABLE.get()) || end.is(CastingRegistry.COOLER.get())) {
                if (out != Direction.DOWN) return blocked(FlowStatus.DISCONNECTED);
                var target = level.getBlockEntity(next);
                if (target instanceof CastingMachineEntity table && table.kind == CastingRegistry.Kind.TABLE
                    || target instanceof CastingCoolerEntityV009)
                    return new FlowTrace(segments,outlet,target,FlowStatus.VALID);
                return blocked(FlowStatus.TARGET_BLOCKED);
            }
            previous = cursor; cursor = next; travel = out;
        }
        return blocked(FlowStatus.TOO_LONG);
    }

    private CastingPath() {}
}
