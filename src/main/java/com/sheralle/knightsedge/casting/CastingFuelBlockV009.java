package com.sheralle.knightsedge.casting;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;

/** New sole ledger block; legacy casting_furnace is not converted or recreated. */
public final class CastingFuelBlockV009 extends BaseEntityBlock {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public CastingFuelBlockV009(Properties properties) {
        super(properties); registerDefaultState(stateDefinition.any().setValue(FACING, Direction.SOUTH));
    }
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(FACING); }
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        var level = context.getLevel(); var pos = context.getClickedPos(); var border = level.getWorldBorder();
        if (level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos) || pos.getX() < border.getMinX()
            || pos.getX() + 1 > border.getMaxX() || pos.getZ() < border.getMinZ() || pos.getZ() + 1 > border.getMaxZ()) return null;
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }
    public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new CastingFuelEntityV009(pos, state); }
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, CastingRegistry.FUEL_ENTITY.get(), CastingFuelEntityV009::tick);
    }
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        return CastingNativeV009.use(level, pos, CastingStructureV009.Role.FUEL, player, hand, hit,
            level.getBlockEntity(pos) instanceof CastingFuelEntityV009 fuel ? fuel : null);
    }
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity entity, ItemStack stack) {
        if (level.isClientSide || !(level.getBlockEntity(pos) instanceof CastingFuelEntityV009 fuel)) return;
        if (stack.hasTag() && stack.getTag().contains("CastingPayload", 10)) {
            fuel.load(stack.getTag().getCompound("CastingPayload").copy());
            // Native Forge cancellation restores this original held NBT with the captured blocks.
            stack.getTag().remove("CastingPayload");
        }
        fuel.installer(entity instanceof net.minecraft.server.level.ServerPlayer player?player.getUUID():null);
        fuel.placed();
    }
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos changed, boolean moved) {
        if (level.getBlockEntity(pos) instanceof CastingFuelEntityV009 fuel) fuel.invalidateStructure();
    }
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        if (state.getBlock() != next.getBlock() && !level.isClientSide
            && level.getBlockEntity(pos) instanceof CastingFuelEntityV009 fuel) fuel.detach();
        super.onRemove(state, level, pos, next, moved);
    }
    public List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
        BlockEntity supplied = builder.getOptionalParameter(LootContextParams.BLOCK_ENTITY);
        return supplied instanceof CastingFuelEntityV009 fuel ? List.of(fuel.dropSnapshot()) : List.of();
    }
}
