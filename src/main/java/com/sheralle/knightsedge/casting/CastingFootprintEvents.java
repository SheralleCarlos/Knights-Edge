package com.sheralle.knightsedge.casting;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.List;

/** Narrow native protection: only the 18 cells around an existing casting source. */
@Mod.EventBusSubscriber(modid = "knights_edge")
public final class CastingFootprintEvents {
    @SubscribeEvent
    public static void placing(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof Level level) || level.isClientSide) return;
        List<BlockSnapshot> snapshots = event instanceof BlockEvent.EntityMultiPlaceEvent multi ? multi.getReplacedBlockSnapshots() : List.of(event.getBlockSnapshot());
        for (BlockSnapshot snapshot : snapshots) {
            BlockPos cell = snapshot.getPos(); BlockState next = level.getBlockState(cell);
            for (int dy = 0; dy < 2; dy++) for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                BlockPos lower = cell.offset(dx, -dy, dz);
                if (!CastingFootprint.source(level, lower)) continue;
                BlockState source = level.getBlockState(lower);
                if(!source.getValue(CastingMachineBlock.LEGACY))continue;
                BlockPos owner = CastingFootprint.owner(next, cell);
                boolean owned = lower.equals(owner) && (next.is(CastingRegistry.PIPE.get()) ? cell.equals(CastingFootprint.connector(lower, source.getValue(CastingMachineBlock.FACING))) && next.getValue(CastingPipeBlock.FURNACE_FACING) == source.getValue(CastingMachineBlock.FACING) : next.getValue(CastingMachineBlock.FACING) == source.getValue(CastingMachineBlock.FACING));
                if (!owned) { event.setCanceled(true); return; }
            }
        }
    }
    @SubscribeEvent
    public static void breaking(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof Level level) || level.isClientSide) return;
        BlockPos lower = CastingFootprint.owner(event.getState(), event.getPos());
        // A paid copper channel can be removed independently without dropping the furnace.
        if (lower != null && level.hasChunkAt(lower) && level.getBlockState(lower).hasProperty(CastingMachineBlock.LEGACY) && level.getBlockState(lower).getValue(CastingMachineBlock.LEGACY) && !event.getState().is(CastingRegistry.PIPE.get()) && !CastingFootprint.mayBreak(level, lower, event.getPos(), event.getPlayer())) event.setCanceled(true);
    }
    private CastingFootprintEvents() {}
}
