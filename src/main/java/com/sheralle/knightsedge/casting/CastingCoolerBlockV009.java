package com.sheralle.knightsedge.casting;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.ClipContext;

/** Functional registration only; approved cooler geometry is bound separately. */
public final class CastingCoolerBlockV009 extends BaseEntityBlock {
    // The nine authored cooler body cubes; leave the bowl aperture open to native rays.
    private static final net.minecraft.world.phys.shapes.VoxelShape BODY = net.minecraft.world.phys.shapes.Shapes.or(
        Block.box(1,7.8,1,15,9,15),Block.box(1,9,1,4,13,15),Block.box(12,9,1,15,13,15),
        Block.box(4,9,1,12,13,4),Block.box(4,9,12,12,13,15),Block.box(2,0,2,4,7.8,4),
        Block.box(2,0,12,4,7.8,14),Block.box(12,0,2,14,7.8,4),Block.box(12,0,12,14,7.8,14));
    @Override public net.minecraft.world.phys.shapes.VoxelShape getShape(BlockState state,net.minecraft.world.level.BlockGetter level,BlockPos pos,net.minecraft.world.phys.shapes.CollisionContext context){return BODY;}
    public CastingCoolerBlockV009(Properties properties) { super(properties); }
    public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new CastingCoolerEntityV009(pos, state); }
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, CastingRegistry.COOLER_ENTITY.get(), CastingCoolerEntityV009::tick);
    }
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!player.getItemInHand(hand).isEmpty()) return InteractionResult.PASS;
        if (hit.getType() != HitResult.Type.BLOCK || !pos.equals(hit.getBlockPos()) || !player.mayBuild() || !level.mayInteract(player, pos)
            || !player.mayUseItemAt(pos, hit.getDirection(), player.getItemInHand(hand))) {
            if (!level.isClientSide) player.displayClientMessage(net.minecraft.network.chat.Component.translatable("casting.knights_edge.msg.cooler_bad_hit"), true);
            return InteractionResult.FAIL;
        }
        if (level.isClientSide) return InteractionResult.CONSUME;
        if (!(player instanceof ServerPlayer server)) return InteractionResult.FAIL;
        if (!reachable(level, pos, server, hit)) {
            server.displayClientMessage(net.minecraft.network.chat.Component.translatable("casting.knights_edge.msg.cooler_unreachable"), true);
            return InteractionResult.CONSUME;
        }
        if (!(level.getBlockEntity(pos) instanceof CastingCoolerEntityV009 cooler)) {
            server.displayClientMessage(net.minecraft.network.chat.Component.translatable("casting.knights_edge.msg.cooler_unavailable"), true);
            return InteractionResult.CONSUME;
        }
        boolean taken = cooler.takeReady(server);
        if (!taken) server.displayClientMessage(net.minecraft.network.chat.Component.translatable("casting.knights_edge.msg.cooler_empty"), true);
        return taken ? InteractionResult.SUCCESS : InteractionResult.CONSUME;
    }
    private static boolean reachable(Level level, BlockPos pos, ServerPlayer player, BlockHitResult supplied) {
        Vec3 start = player.getEyePosition(), point = supplied.getLocation(), travel = point.subtract(start);
        double reach = player.getBlockReach();
        if (!Double.isFinite(start.x) || !Double.isFinite(start.y) || !Double.isFinite(start.z)
            || !Double.isFinite(point.x) || !Double.isFinite(point.y) || !Double.isFinite(point.z)
            || !Double.isFinite(reach) || reach <= 0 || travel.lengthSqr() < 1e-12 || travel.lengthSqr() > reach * reach) return false;
        // Validate the native packet surface from the server eye, not an independently timed yaw.
        Vec3 end = start.add(travel.normalize().scale(reach));
        for (BlockPos cell : BlockPos.betweenClosed(BlockPos.containing(start), BlockPos.containing(end)))
            if (!level.hasChunkAt(cell)) return false;
        BlockHitResult actual = level.clip(new ClipContext(start, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        return actual.getType() == HitResult.Type.BLOCK && actual.getBlockPos().equals(pos)
            && actual.getDirection() == supplied.getDirection() && actual.getLocation().distanceToSqr(point) <= 1e-8;
    }
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity entity, ItemStack stack) {
        if (level.isClientSide || !(level.getBlockEntity(pos) instanceof CastingCoolerEntityV009 cooler)) return;
        if (stack.hasTag() && stack.getTag().contains("CastingPayload", 10)) {
            cooler.load(stack.getTag().getCompound("CastingPayload").copy());
            // Forge restores the original held tag if the captured native placement is canceled.
            stack.getTag().remove("CastingPayload");
        }
        cooler.placed();
    }
    public List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
        BlockEntity supplied = builder.getOptionalParameter(LootContextParams.BLOCK_ENTITY);
        return supplied instanceof CastingCoolerEntityV009 cooler ? List.of(cooler.dropSnapshot()) : List.of();
    }
}

