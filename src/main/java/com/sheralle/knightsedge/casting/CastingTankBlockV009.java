package com.sheralle.knightsedge.casting;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;

/** Both physical parts have address BEs; exactly one removed part claims the paid drop. */
public final class CastingTankBlockV009 extends BaseEntityBlock {
    public static final EnumProperty<DoubleBlockHalf> HALF = BlockStateProperties.DOUBLE_BLOCK_HALF;
    public CastingTankBlockV009(Properties props) { super(props); registerDefaultState(stateDefinition.any().setValue(HALF,DoubleBlockHalf.LOWER)); }
    protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) { builder.add(HALF); }
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        var stack = context.getItemInHand();
        if (stack.hasTag() && stack.getTag().contains("BlockStateTag",10)) {
            String half = stack.getTag().getCompound("BlockStateTag").getString("half");
            if (!half.isEmpty() && !half.equals("lower")) return null;
        }
        return defaultBlockState();
    }
    public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    public net.minecraft.world.phys.shapes.VoxelShape getShape(BlockState state, BlockGetter getter, BlockPos pos, net.minecraft.world.phys.shapes.CollisionContext context) { return CastingHollowShapesV064.tankHollow(); }
    public net.minecraft.world.phys.shapes.VoxelShape getCollisionShape(BlockState state, BlockGetter getter, BlockPos pos, net.minecraft.world.phys.shapes.CollisionContext context) { return CastingHollowShapesV064.tankHollow(); }
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new CastingTankEntityV009(pos,state); }
    public InteractionResult use(BlockState state,Level level,BlockPos pos,Player player,InteractionHand hand,BlockHitResult hit) {
        return InteractionResult.PASS;
    }
    public void setPlacedBy(Level level,BlockPos pos,BlockState state,LivingEntity entity,ItemStack stack) {
        if (level.isClientSide || !(level.getBlockEntity(pos) instanceof CastingTankEntityV009 tank)) return;
        if (stack.hasTag() && stack.getTag().contains("CastingTankPayload",10)) {
            tank.loadCargo(stack.getTag().getCompound("CastingTankPayload").copy());
            stack.getTag().remove("CastingTankPayload");
        }
        tank.setChanged(); CastingStructureCacheV009.invalidate(level,pos);
    }
    public void onRemove(BlockState state,Level level,BlockPos pos,BlockState next,boolean moved) {
        if (state.getBlock()!=next.getBlock() && !level.isClientSide
            && level.getBlockEntity(pos) instanceof CastingTankEntityV009 tank) tank.removing();
        super.onRemove(state,level,pos,next,moved);
    }
    public List<ItemStack> getDrops(BlockState state,LootParams.Builder builder) {
        var supplied=builder.getOptionalParameter(LootContextParams.BLOCK_ENTITY);
        ItemStack item=supplied instanceof CastingTankEntityV009 tank?tank.dropSnapshot():ItemStack.EMPTY;
        return item.isEmpty()?List.of():List.of(item);
    }
    public void onBlockExploded(BlockState state,Level level,BlockPos pos,Explosion explosion) {
        if (level.getBlockEntity(pos) instanceof CastingTankEntityV009 tank && !tank.canDetach()) return;
        super.onBlockExploded(state,level,pos,explosion);
    }
}

