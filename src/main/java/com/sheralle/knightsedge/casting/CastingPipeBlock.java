package com.sheralle.knightsedge.casting;

import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import java.util.*;

public final class CastingPipeBlock extends Block {
    public static final DirectionProperty IN = DirectionProperty.create("ingress"), OUT = DirectionProperty.create("egress");
    public static final BooleanProperty CONNECTOR = BooleanProperty.create("furnace_connector");
    public static final DirectionProperty FURNACE_FACING = BlockStateProperties.HORIZONTAL_FACING;
    private static final List<Direction> INPUTS = List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.UP);
    private static final List<Direction> OUTPUTS = List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.DOWN);
    public CastingPipeBlock(Properties props) { super(props.pushReaction(PushReaction.BLOCK).noOcclusion()); registerDefaultState(stateDefinition.any().setValue(IN, Direction.NORTH).setValue(OUT, Direction.SOUTH).setValue(CONNECTOR, false).setValue(FURNACE_FACING, Direction.NORTH)); }
    public void appendHoverText(net.minecraft.world.item.ItemStack stack, net.minecraft.world.level.BlockGetter level, List<Component> lines, net.minecraft.world.item.TooltipFlag flag) { lines.add(Component.translatable("casting.knights_edge.pipe_help")); }
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(IN, OUT, CONNECTOR, FURNACE_FACING); }
    public static boolean valid(BlockState state) { return state.getValue(IN) != Direction.DOWN && state.getValue(OUT) != Direction.UP && state.getValue(IN) != state.getValue(OUT); }
    public net.minecraft.world.phys.shapes.VoxelShape getShape(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos, net.minecraft.world.phys.shapes.CollisionContext context) {
        net.minecraft.world.phys.shapes.VoxelShape shape = CastingHollowShapesV064.pipe(state.getValue(IN), state.getValue(OUT));
        if (state.getValue(CONNECTOR)) shape = net.minecraft.world.phys.shapes.Shapes.or(shape, CastingFootprint.selection(CastingFootprint.owner(state, pos), pos, state.getValue(FURNACE_FACING), false));
        return shape;
    }
    public net.minecraft.world.phys.shapes.VoxelShape getCollisionShape(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos, net.minecraft.world.phys.shapes.CollisionContext context) {
        var shape = getShape(state, level, pos, context);
        return state.getValue(CONNECTOR) ? net.minecraft.world.phys.shapes.Shapes.or(shape, CastingFootprint.collision(CastingFootprint.owner(state, pos), pos)) : shape;
    }
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction in = context.getClickedFace().getOpposite(); if (in == Direction.DOWN) in = context.getHorizontalDirection().getOpposite();
        Direction out = context.getPlayer() != null && context.getPlayer().isShiftKeyDown() ? Direction.DOWN : in == Direction.UP ? context.getHorizontalDirection() : in.getOpposite();
        BlockState previous = context.getLevel().getBlockState(context.getClickedPos());
        BlockState result = defaultBlockState().setValue(IN, in).setValue(OUT, out);
        BlockPos sourcePos=context.getClickedPos().relative(in);
        var source=CastingWorldContextV009.binding(context.getLevel(),sourcePos);
        if(source!=null && sourcePos.equals(CastingLowAdapterV018.output(source.owner,source.layout,source.tank))
            && in==source.layout.role(CastingStructureV009.Role.OUTLET).facing().getOpposite())result=result.setValue(OUT,Direction.DOWN);
        BlockState upstream=context.getLevel().getBlockState(sourcePos);
        if(in==Direction.UP && upstream.is(CastingRegistry.PIPE.get()) && valid(upstream) && upstream.getValue(OUT)==Direction.DOWN)
            result=result.setValue(OUT,Direction.DOWN);
        if (previous.is(CastingRegistry.RESERVATION.get())) {
            BlockPos lower = CastingFootprint.owner(previous, context.getClickedPos()); Direction facing = previous.getValue(CastingMachineBlock.FACING);
            if (!context.getClickedPos().equals(CastingFootprint.connector(lower, facing))) return null;
            in = facing; out = context.getPlayer() != null && context.getPlayer().isShiftKeyDown() ? Direction.DOWN : facing.getOpposite();
            result = result.setValue(IN, in).setValue(OUT, out).setValue(CONNECTOR, true).setValue(FURNACE_FACING, facing);
        }
        return result;
    }
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (state.getValue(CONNECTOR)) {
            BlockPos lower = CastingFootprint.owner(state, pos);
            var point = hit.getLocation(); var bounds = CastingFootprint.bounds(lower);
            boolean bodyHit = point.x >= bounds.minX - .0001 && point.x <= bounds.maxX + .0001 && point.z >= bounds.minZ - .0001 && point.z <= bounds.maxZ + .0001;
            if (bodyHit && level.hasChunkAt(lower) && CastingFootprint.source(level, lower)) return ((CastingMachineBlock)CastingRegistry.FURNACE.get()).useOwned(level.getBlockState(lower), level, lower, pos, player, hand, hit);
        }
        if (!player.getItemInHand(hand).isEmpty()) return InteractionResult.PASS;
        if (!player.mayBuild() || !level.mayInteract(player, pos) || !player.mayUseItemAt(pos, hit.getDirection(), player.getItemInHand(hand))) return InteractionResult.FAIL;
        if (!level.isClientSide) {
            DirectionProperty property = player.isShiftKeyDown() ? IN : OUT, other = player.isShiftKeyDown() ? OUT : IN;
            List<Direction> choices = player.isShiftKeyDown() ? INPUTS : OUTPUTS;
            int index = choices.indexOf(state.getValue(property));
            for (int step = 1; step <= choices.size(); step++) { Direction next = choices.get(Math.floorMod(index + step, choices.size())); if (next != state.getValue(other)) { state = state.setValue(property, next); break; } }
            level.setBlock(pos, state, 3);

        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    private BlockState reservationAfterRemoval(BlockState state, Level level, BlockPos pos) {
        if (level.isClientSide || level.captureBlockSnapshots || level.restoringBlockSnapshots || !state.getValue(CONNECTOR)) return null;
        BlockPos lower = CastingFootprint.owner(state, pos);
        Direction facing = state.getValue(FURNACE_FACING);
        if (CastingFootprint.mutating(level, lower) || !CastingMachineBlock.validPair(level, lower)
                || level.getBlockState(lower).getValue(CastingMachineBlock.FACING) != facing
                || !pos.equals(CastingFootprint.connector(lower, facing))
                || !(level.getBlockEntity(lower) instanceof CastingMachineEntity machine) || machine.dropClaimed) return null;
        return CastingFootprint.reservation(lower, pos, facing);
    }
    @Override
    public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player, boolean willHarvest, net.minecraft.world.level.material.FluidState fluid) {
        BlockState next = reservationAfterRemoval(state, level, pos);
        if (next == null) return super.onDestroyedByPlayer(state, level, pos, player, willHarvest, fluid);
        if (!level.getBlockState(pos).equals(state)) return false;
        playerWillDestroy(level, pos, state, player);
        next = reservationAfterRemoval(state, level, pos);
        // GameMode harvests the original pipe when this succeeds; never emit a second drop here.
        return next != null && level.getBlockState(pos).equals(state) && level.setBlock(pos, next, 3);
    }
    @Override
    public void onBlockExploded(BlockState state, Level level, BlockPos pos, net.minecraft.world.level.Explosion explosion) {
        if (!level.getBlockState(pos).equals(state)) return;
        BlockState next = reservationAfterRemoval(state, level, pos);
        if (next == null) { super.onBlockExploded(state, level, pos, explosion); return; }
        // Explosion already evaluated pipe loot. Replace its cell, not the paid source.
        level.setBlock(pos, next, 3);
        wasExploded(level, pos, explosion);
    }
    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        super.onRemove(state, level, pos, next, moved);
        if (!moved && next.isAir() && level.getBlockState(pos).equals(next)) {
            BlockState reservation = reservationAfterRemoval(state, level, pos);
            // LevelChunk stores AIR before this callback; it never writes it again afterward.
            if (reservation != null) level.setBlock(pos, reservation, 3);
        }
    }
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) { if (!level.isClientSide && state.getValue(CONNECTOR)) level.scheduleTick(pos, this, 20); }
    public void tick(BlockState state, net.minecraft.server.level.ServerLevel level, BlockPos pos, net.minecraft.util.RandomSource random) {
        if (!state.getValue(CONNECTOR)) return;
        BlockPos lower = CastingFootprint.owner(state, pos);
        if (!level.captureBlockSnapshots && !level.restoringBlockSnapshots && level.hasChunkAt(lower) && (!CastingFootprint.source(level, lower) || level.getBlockState(lower).getValue(CastingMachineBlock.FACING) != state.getValue(FURNACE_FACING))) { level.setBlock(pos, state.setValue(CONNECTOR, false), 3); return; }
        level.scheduleTick(pos, this, 20);
    }
}
