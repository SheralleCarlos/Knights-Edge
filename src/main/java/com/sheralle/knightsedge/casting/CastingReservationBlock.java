package com.sheralle.knightsedge.casting;

import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;
import java.util.List;

/** Unobtainable, inventory-free native collision and interaction owner proxy. */
public final class CastingReservationBlock extends Block {
    // IntegerProperty cannot represent negative values; store offset + 1.
    public static final IntegerProperty X = IntegerProperty.create("owner_x", 0, 2), Z = IntegerProperty.create("owner_z", 0, 2);
    public CastingReservationBlock(Properties properties) { super(properties); registerDefaultState(stateDefinition.any().setValue(X, 1).setValue(Z, 1).setValue(CastingMachineBlock.HALF, DoubleBlockHalf.LOWER).setValue(CastingMachineBlock.FACING, Direction.NORTH)); }
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(X, Z, CastingMachineBlock.HALF, CastingMachineBlock.FACING); }
    public RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) { return CastingFootprint.collision(CastingFootprint.owner(state, pos), pos); }
    public VoxelShape getShape(BlockState state, BlockGetter getter, BlockPos pos, CollisionContext context) {
        BlockPos lower = CastingFootprint.owner(state, pos);
        return CastingFootprint.selection(lower, pos, state.getValue(CastingMachineBlock.FACING), getter instanceof Level level && level.hasChunkAt(lower) && CastingFootprint.grilleOpen(level, lower));
    }
    public boolean canBeReplaced(BlockState state, BlockPlaceContext context) {
        BlockPos lower = CastingFootprint.owner(state, context.getClickedPos());
        return context.getItemInHand().is(CastingRegistry.PIPE.get().asItem()) && context.getClickedPos().equals(CastingFootprint.connector(lower, state.getValue(CastingMachineBlock.FACING))) && context.getLevel().hasChunkAt(lower) && CastingFootprint.source(context.getLevel(), lower);
    }
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        BlockPos lower = CastingFootprint.owner(state, pos);
        if (!level.hasChunkAt(lower) || !CastingFootprint.source(level, lower)) return InteractionResult.FAIL;
        return ((CastingMachineBlock)CastingRegistry.FURNACE.get()).useOwned(level.getBlockState(lower), level, lower, pos, player, hand, hit);
    }
    public ItemStack getCloneItemStack(BlockGetter level, BlockPos pos, BlockState state) { return ItemStack.EMPTY; }
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) { if (!level.isClientSide) level.scheduleTick(pos, this, 20); }
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        BlockPos lower = CastingFootprint.owner(state, pos);
        if (!level.restoringBlockSnapshots && !level.captureBlockSnapshots && level.hasChunkAt(lower) && (!CastingFootprint.source(level, lower) || level.getBlockState(lower).getValue(CastingMachineBlock.FACING) != state.getValue(CastingMachineBlock.FACING))) { level.removeBlock(pos, false); return; }
        level.scheduleTick(pos, this, 20);
    }
    public void playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        BlockPos lower = CastingFootprint.owner(state, pos);
        if (!level.isClientSide && level.hasChunkAt(lower) && level.getBlockEntity(lower) instanceof CastingMachineEntity machine) {
            if (player.isCreative()) machine.dropClaimed = true;
            else { ItemStack payload = machine.claimDrop(); if (!payload.isEmpty()) popResource(level, lower, payload); }
            CastingFootprint.remove(level, lower, state.getValue(CastingMachineBlock.FACING));
        }
        super.playerWillDestroy(level, pos, state, player);
    }
    public List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
        BlockPos lower = CastingFootprint.owner(state, BlockPos.containing(builder.getParameter(LootContextParams.ORIGIN)));
        if (!builder.getLevel().hasChunkAt(lower) || !(builder.getLevel().getBlockEntity(lower) instanceof CastingMachineEntity machine)) return List.of();
        ItemStack payload = machine.dropSnapshot(); return payload.isEmpty() ? List.of() : List.of(payload);
    }
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        BlockPos lower = CastingFootprint.owner(state, pos);
        boolean connectorReplacement = next.is(CastingRegistry.PIPE.get()) && pos.equals(CastingFootprint.connector(lower, state.getValue(CastingMachineBlock.FACING)));
        if (!next.is(this) && !connectorReplacement && !level.isClientSide && !level.captureBlockSnapshots && !level.restoringBlockSnapshots && !CastingFootprint.mutating(level, lower)) CastingFootprint.remove(level, lower, state.getValue(CastingMachineBlock.FACING));
        super.onRemove(state, level, pos, next, moved);
    }
}
