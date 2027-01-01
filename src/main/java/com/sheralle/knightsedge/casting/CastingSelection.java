package com.sheralle.knightsedge.casting;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;

/** Common exact pickup supplement; never changes a world cell, collision or ray endpoint. */
@Mod.EventBusSubscriber(modid = "knights_edge", bus = Mod.EventBusSubscriber.Bus.MOD)
public final class CastingSelection {
    public static final int HOOK_VERSION = 1;
    private static final double MAX_RAY_LENGTH_SQUARED = 64 * 64;
    private static final int MAX_RAY_CELLS = 116;
    private static final ThreadLocal<Boolean> ACTIVE = new ThreadLocal<>();
    private static final Predicate<BlockState> MECHANICAL = state -> isBellows(state) || isOutlet(state);

    private CastingSelection() {}

    @SubscribeEvent
    public static void commonSetup(FMLCommonSetupEvent event) {
        try {
            var mode = ClipContext.class.getDeclaredMethod("knightsedge$castingOutlineNone$v1");
            var hook = BlockGetter.class.getDeclaredMethod("knightsedge$castingPickupHook$v1");
            if (mode.getReturnType() != boolean.class || !mode.isSynthetic()
                || hook.getReturnType() != int.class || !hook.isSynthetic() || ((Integer) hook.invoke(null)) != HOOK_VERSION)
                throw new IllegalStateException("CASTING_SELECTION_HOOK_V1 invalid transformation contract");
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("CASTING_SELECTION_HOOK_V1 missing common native transformation", failure);
        }
    }

    // Invoked once at the native BlockGetter.clip return, only for OUTLINE/NONE.
    public static BlockHitResult afterClip(BlockHitResult nativeHit, BlockGetter getter, ClipContext context) {
        if (!(getter instanceof Level level) || nativeHit == null
            || CastingHollow.binding(level.isClientSide).art() == null && !CastingWorldContextV009.hasAny(level) || ACTIVE.get() != null) return nativeHit;
        Vec3 from = context.getFrom(), to = context.getTo();
        if (!finite(from) || !finite(to)) return nativeHit;
        double lengthSquared = from.distanceToSqr(to);
        if (lengthSquared < 1e-12 || lengthSquared > MAX_RAY_LENGTH_SQUARED) return nativeHit;
        Vec3 scanEnd = nativeHit.getType() == HitResult.Type.BLOCK ? nativeHit.getLocation() : to;
        if (!finite(scanEnd) || from.distanceToSqr(scanEnd) > lengthSquared) return nativeHit;
        if (!CastingWorldContextV009.mayHaveAssembly(level,from,scanEnd) && !nearbyPalette(level, from, scanEnd)) return nativeHit;
        ACTIVE.set(Boolean.TRUE);
        try {
            Search search = new Search(level, context, nativeHit, lengthSquared);
            BlockGetter.traverseBlocks(from, scanEnd, search,
                (walk, cell) -> walk.visit(cell), walk -> Boolean.FALSE);
            return search.incomplete ? nativeHit : search.nearest;
        } finally {
            ACTIVE.remove();
        }
    }

    private static boolean finite(Vec3 point) {
        return Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z)
            && Math.abs(point.x) <= 30000001 && Math.abs(point.z) <= 30000001
            && Math.abs(point.y) < Integer.MAX_VALUE - 2;
    }

    private static boolean isBellows(BlockState state) {
        return state.getBlock() instanceof CastingModuleBlock block
            && block.role == CastingAssemblyLayout.Role.BELLOWS;
    }

    private static boolean isOutlet(BlockState state) {
        return state.getBlock() instanceof CastingModuleBlock block && block.role==CastingAssemblyLayout.Role.OUTLET;
    }

    // No negative-result cache: a new formation or chunk packet is visible immediately.
    // Normal <=5-block rays touch at most eight sections here; <=64-block rays at most180.
    private static boolean nearbyPalette(Level level, Vec3 from, Vec3 to) {
        int minX = (Mth.floor(Math.min(from.x, to.x)) - 1) >> 4;
        int maxX = (Mth.floor(Math.max(from.x, to.x)) + 1) >> 4;
        int minZ = (Mth.floor(Math.min(from.z, to.z)) - 1) >> 4;
        int maxZ = (Mth.floor(Math.max(from.z, to.z)) + 1) >> 4;
        int minY = Math.max(Mth.floor(Math.min(from.y, to.y)), level.getMinBuildHeight());
        int maxY = Math.min(Mth.floor(Math.max(from.y, to.y)), level.getMaxBuildHeight() - 1);
        if (minY > maxY) return false;
        int first = level.getSectionIndex(minY), last = level.getSectionIndex(maxY);
        for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++) {
            LevelChunk chunk = level.getChunkSource().getChunk(x, z, false);
            if (chunk == null) continue;
            var sections = chunk.getSections();
            for (int y = first; y <= last; y++)
                if (!sections[y].hasOnlyAir() && sections[y].maybeHas(MECHANICAL)) return true;
        }
        return false;
    }

    private static final class Search {
        private final Level level;
        private final ClipContext context;
        private final double rayLengthSquared;
        private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        private Set<BlockPos> checked;
        private BlockHitResult nearest;
        private double nearestDistance;
        private int cells;
        private boolean incomplete;

        Search(Level level, ClipContext context, BlockHitResult nativeHit, double lengthSquared) {
            this.level = level;
            this.context = context;
            this.nearest = nativeHit;
            this.rayLengthSquared = lengthSquared;
            this.nearestDistance = nativeHit.getType() == HitResult.Type.BLOCK
                ? context.getFrom().distanceToSqr(nativeHit.getLocation()) : lengthSquared;
        }

        Boolean visit(BlockPos cell) {
            if (++cells > MAX_RAY_CELLS || !level.hasChunkAt(cell)) {
                incomplete = true;
                return Boolean.TRUE;
            }
            // Authored parts protrude <1 block only along the horizontal handle axis.
            // Four adjacent owners per ray cell, never a full structure/world scan.
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                probe.set(cell.getX() + direction.getStepX(), cell.getY(), cell.getZ() + direction.getStepZ());
                LevelChunk chunk = level.getChunkSource().getChunk(probe.getX() >> 4, probe.getZ() >> 4, false);
                if (chunk == null || level.isOutsideBuildHeight(probe)) continue;
                BlockState state = chunk.getBlockState(probe);
                if (!isBellows(state) && !isOutlet(state)) {
                    BlockPos pos=probe.immutable();
                    if(CastingWorldContextV009.binding(level,pos)!=null){
                        BlockHitResult candidate=CastingWorldShapesV009.clipValve(level,pos,context);
                        if(candidate!=null){double distance=context.getFrom().distanceToSqr(candidate.getLocation());
                            if(Double.isFinite(distance) && distance<nearestDistance && distance<=rayLengthSquared){nearest=candidate;nearestDistance=distance;}}
                    }
                    continue;
                }
                BlockPos pos = probe.immutable();
                if (checked == null) checked = new HashSet<>();
                if (!checked.add(pos) || !(chunk.getBlockEntities().get(pos) instanceof CastingModuleEntity member)
                    || member.isRemoved()) continue;
                CastingFuelEntityV009 fuel=member.fuelController();
                if(fuel!=null || isOutlet(state) && !state.getValue(CastingHollow.HOLLOW)) {
                    BlockHitResult candidate=CastingWorldShapesV009.clipMechanical(level,pos,context);
                    if(candidate!=null && candidate.getType()==HitResult.Type.BLOCK) {
                        double distance=context.getFrom().distanceToSqr(candidate.getLocation());
                        if(Double.isFinite(distance) && distance<nearestDistance && distance<=rayLengthSquared){nearest=candidate;nearestDistance=distance;}
                    }
                    continue;
                }
                if(!isBellows(state) || !state.getValue(CastingHollow.HOLLOW) || state.getValue(CastingModuleBlock.ORIENTATION)!=direction.getOpposite())continue;
                CastingMachineEntity owner = member.controller();
                if (owner == null || owner.isRemoved() || !CastingHollow.is(owner)
                    || state.getValue(CastingHollow.HEIGHT) != owner.assemblyHeight
                    || state.getValue(CastingModuleBlock.ORIENTATION) != owner.getBlockState().getValue(CastingMachineBlock.FACING)
                    || !CastingAssembly.cell(owner, CastingHollow.offset(state.getValue(CastingHollow.CELL))).equals(pos)) continue;
                BlockHitResult candidate = CastingHollow.clipBellowsOutline(owner, pos, context);
                if (candidate == null || candidate.getType() != HitResult.Type.BLOCK) continue;
                double distance = context.getFrom().distanceToSqr(candidate.getLocation());
                if (Double.isFinite(distance) && distance < nearestDistance && distance <= rayLengthSquared) {
                    nearest = candidate;
                    nearestDistance = distance;
                }
            }
            return null;
        }
    }
}
