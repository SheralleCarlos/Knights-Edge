package com.sheralle.knightsedge.casting;

import net.minecraft.core.*;
import net.minecraft.server.level.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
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
import net.minecraft.world.phys.*;
import net.minecraftforge.network.NetworkHooks;
import java.util.List;

public final class CastingMachineBlock extends BaseEntityBlock {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final EnumProperty<DoubleBlockHalf> HALF = BlockStateProperties.DOUBLE_BLOCK_HALF;
    public static final BooleanProperty LEGACY = BooleanProperty.create("legacy");
    public final CastingRegistry.Kind kind;
    public CastingMachineBlock(CastingRegistry.Kind kind, Properties props) {
        super(props); this.kind = kind;
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(HALF, DoubleBlockHalf.LOWER).setValue(LEGACY,true).setValue(CastingHollow.HOLLOW,false).setValue(CastingHollow.HEIGHT,2).setValue(CastingHollow.CELL,4).setValue(CastingProjection.ASSEMBLED,false));
    }
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(FACING, HALF, LEGACY,CastingHollow.HOLLOW,CastingHollow.HEIGHT,CastingHollow.CELL,CastingProjection.ASSEMBLED); }
    public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    public net.minecraft.world.phys.shapes.VoxelShape getShape(BlockState state, BlockGetter getter, BlockPos pos, net.minecraft.world.phys.shapes.CollisionContext context) {
        if (kind == CastingRegistry.Kind.FURNACE) {
            return state.getValue(LEGACY) ? CastingFootprint.selection(lower(pos, state), pos, state.getValue(FACING), getter instanceof Level level && CastingFootprint.grilleOpen(level, lower(pos, state))) : state.getValue(CastingHollow.HOLLOW) ? CastingHollow.shape(state, getter, pos, true) : net.minecraft.world.phys.shapes.Shapes.block();
        }
        if (kind == CastingRegistry.Kind.BENCH) return CastingHollowShapesV064.bench(state.getValue(FACING));
        net.minecraft.resources.ResourceLocation moldType = getter.getBlockEntity(pos) instanceof CastingMachineEntity m ? m.installedMoldType() : null;
        return CastingHollowShapesV064.table(state.getValue(FACING), moldType);
    }
    public net.minecraft.world.phys.shapes.VoxelShape getCollisionShape(BlockState state, BlockGetter getter, BlockPos pos, net.minecraft.world.phys.shapes.CollisionContext context) {
        return kind == CastingRegistry.Kind.FURNACE ? state.getValue(LEGACY) ? CastingFootprint.collision(lower(pos, state), pos) : state.getValue(CastingHollow.HOLLOW) ? CastingHollow.shape(state, getter, pos, false) : net.minecraft.world.phys.shapes.Shapes.block() : getShape(state, getter, pos, context);
    }
    public net.minecraft.world.phys.shapes.VoxelShape getOcclusionShape(BlockState state,BlockGetter level,BlockPos pos) { return kind==CastingRegistry.Kind.FURNACE && !state.getValue(LEGACY)?state.getValue(CastingHollow.HOLLOW)?CastingHollow.shape(state,level,pos,false):net.minecraft.world.phys.shapes.Shapes.block():net.minecraft.world.phys.shapes.Shapes.empty(); }
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return kind == CastingRegistry.Kind.FURNACE && state.getValue(HALF) == DoubleBlockHalf.UPPER ? null : new CastingMachineEntity(kind, pos, state); }
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide || state.getValue(HALF) == DoubleBlockHalf.UPPER ? null : createTickerHelper(type, CastingRegistry.BE.get(kind).get(), CastingMachineEntity::tick);
    }
    public static BlockPos lower(BlockPos pos, BlockState state) { return state.getValue(HALF) == DoubleBlockHalf.UPPER ? pos.below() : pos; }
    public static boolean validPair(Level level, BlockPos lower) {
        if(level.hasChunkAt(lower)){BlockState root=level.getBlockState(lower);if(root.is(CastingRegistry.FURNACE.get()) && !root.getValue(LEGACY))return root.getValue(HALF)==DoubleBlockHalf.LOWER && level.getBlockEntity(lower) instanceof CastingMachineEntity;}
        if (!level.hasChunkAt(lower) || !level.hasChunkAt(lower.above())) return false;
        BlockState a = level.getBlockState(lower), b = level.getBlockState(lower.above());
        return a.is(CastingRegistry.FURNACE.get()) && b.is(a.getBlock()) && a.getValue(HALF) == DoubleBlockHalf.LOWER && b.getValue(HALF) == DoubleBlockHalf.UPPER && a.getValue(FACING) == b.getValue(FACING);
    }
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Level level = context.getLevel(); BlockPos pos = context.getClickedPos();
        var border=level.getWorldBorder();
        if(kind==CastingRegistry.Kind.FURNACE && (level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos) || pos.getX()<border.getMinX() || pos.getX()+1>border.getMaxX() || pos.getZ()<border.getMinZ() || pos.getZ()+1>border.getMaxZ()))return null;
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite()).setValue(LEGACY,kind!=CastingRegistry.Kind.FURNACE).setValue(CastingHollow.HOLLOW,kind==CastingRegistry.Kind.FURNACE);
    }
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity entity, ItemStack stack) {
        if (level.isClientSide || !(level.getBlockEntity(pos) instanceof CastingMachineEntity machine)) return;
        boolean hasPayload = stack.hasTag() && stack.getTag().contains("CastingPayload", 10);
        if (hasPayload) machine.load(stack.getTag().getCompound("CastingPayload").copy());
        // Accepted native placement transfers the one paid table payload, also in creative.
        // Forge restores the original held NBT when its captured placement is canceled.
        if (hasPayload && kind == CastingRegistry.Kind.TABLE) stack.getTag().remove("CastingPayload");
        if(kind==CastingRegistry.Kind.FURNACE && state.getValue(CastingHollow.HOLLOW) && machine.assemblyHeight>=2 && machine.assemblyHeight<=4)level.setBlock(pos,state.setValue(CastingHollow.HEIGHT,machine.assemblyHeight),2);
        if (kind == CastingRegistry.Kind.FURNACE) { machine.footprintAuthorized = state.getValue(LEGACY); machine.footprintReason = state.getValue(LEGACY)?CastingFootprint.readiness(level, pos):CastingFootprint.LEGACY; }
        if (hasPayload || kind == CastingRegistry.Kind.FURNACE) machine.changed(true);
    }
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!level.isClientSide && kind == CastingRegistry.Kind.FURNACE) level.scheduleTick(pos, this, 1);
        return useOwned(state, level, kind == CastingRegistry.Kind.FURNACE ? lower(pos, state) : pos, pos, player, hand, hit);
    }
    public InteractionResult useOwned(BlockState state, Level level, BlockPos pos, BlockPos clicked, Player player, InteractionHand hand, BlockHitResult hit) {
        if(kind!=CastingRegistry.Kind.FURNACE || !state.getValue(LEGACY)){
            if(!(kind==CastingRegistry.Kind.FURNACE && state.getValue(CastingHollow.HOLLOW)?CastingHollow.validHit(state,level,clicked,hit):CastingPorts.validHit(clicked,hit)))return InteractionResult.FAIL;
            if(!level.mayInteract(player,clicked) || !player.mayUseItemAt(clicked,hit.getDirection(),player.getItemInHand(hand)) || !(level.getBlockEntity(pos) instanceof CastingMachineEntity machine))return InteractionResult.FAIL;
            CastingPorts.Port direct=kind==CastingRegistry.Kind.FURNACE && !state.getValue(CastingHollow.HOLLOW) && CastingPorts.moduleHit(CastingAssemblyLayout.Role.CONTROLLER,clicked,state.getValue(FACING),hit)?CastingPorts.Port.FUEL:CastingPorts.Port.NONE;
            if(kind==CastingRegistry.Kind.FURNACE && (state.getValue(CastingHollow.HOLLOW) || !player.getItemInHand(hand).isEmpty() && direct==CastingPorts.Port.NONE))return InteractionResult.PASS;
            ItemStack held=player.getItemInHand(hand);
            boolean machineAction=kind==CastingRegistry.Kind.FURNACE || held.isEmpty()
                || kind==CastingRegistry.Kind.TABLE && CastingMoldItem.type(held)!=null
                || kind==CastingRegistry.Kind.BENCH && (held.is(CastingRegistry.HAMMER.get()) || held.is(net.minecraft.world.item.Items.DEEPSLATE));
            // Predict only the classified operation; unrelated held blocks retain native placement.
            if(level.isClientSide)return machineAction?InteractionResult.CONSUME:InteractionResult.PASS;
            if(!(player instanceof ServerPlayer server))return InteractionResult.FAIL;
            return machine.directUse(server,hand,direct,machine.revision)?InteractionResult.SUCCESS:machineAction?InteractionResult.CONSUME:InteractionResult.FAIL;
        }
        if (kind == CastingRegistry.Kind.FURNACE && (!level.hasChunkAt(pos) || !CastingFootprint.source(level, pos) || !pos.equals(CastingFootprint.owner(level.getBlockState(clicked), clicked)))) return InteractionResult.FAIL;
        ItemStack held = player.getItemInHand(hand);
        if (held.isEmpty()) {
            if (!level.isClientSide && player instanceof ServerPlayer server && CastingPorts.validHit(clicked, hit) && level.getBlockEntity(pos) instanceof CastingMachineEntity machine && machine.stillValid(player) && level.mayInteract(player, clicked) && level.mayInteract(player, pos)) {
                if (kind == CastingRegistry.Kind.FURNACE && !machine.footprintReady()) CastingFootprint.repair(level, pos, player, hit.getDirection());
                machine.directUse(server,hand,CastingPorts.port(pos,state.getValue(FACING),hit),machine.revision);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (kind != CastingRegistry.Kind.FURNACE) return InteractionResult.PASS;
        CastingPorts.Port port = CastingPorts.port(pos, state.getValue(FACING), hit);
        boolean known = CastingHeat.burnTime(held)>0 || held.is(CastingRegistry.FLUX.get()) || CastingRecipe.all(level, CastingRecipe.Operation.MELT).stream().anyMatch(r -> r.ingredient.test(held));
        // In particular, the rear outlet must not swallow a pipe BlockItem's use.
        if (!known && (held.getItem() instanceof net.minecraft.world.item.BlockItem || port == CastingPorts.Port.NONE || port == CastingPorts.Port.OUTLET)) return InteractionResult.PASS;
        if (!level.isClientSide && player instanceof ServerPlayer server) {
            if (!CastingPorts.validHit(clicked, hit) || !player.mayBuild() || !level.mayInteract(player, clicked) || !level.mayInteract(player, pos) || !player.mayUseItemAt(clicked, hit.getDirection(), held) || !(level.getBlockEntity(pos) instanceof CastingMachineEntity machine) || !machine.stillValid(player)) {
                server.displayClientMessage(net.minecraft.network.chat.Component.translatable("casting.knights_edge.msg.machine_denied"), true);
            } else machine.directUse(server, hand, port, machine.revision);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) { super.onPlace(state, level, pos, old, moved); if (!level.isClientSide && kind == CastingRegistry.Kind.FURNACE) level.scheduleTick(pos, this, 2); }
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos from, boolean moved) { if (!level.isClientSide && kind == CastingRegistry.Kind.FURNACE && !level.restoringBlockSnapshots) level.scheduleTick(pos, this, 2); }
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (kind != CastingRegistry.Kind.FURNACE || !state.getValue(LEGACY) || level.restoringBlockSnapshots || level.captureBlockSnapshots) return;
        BlockPos base = lower(pos, state);
        if (!level.hasChunkAt(base) || !level.hasChunkAt(base.above()) || validPair(level, base)) return;
        if (state.getValue(HALF) == DoubleBlockHalf.LOWER && level.getBlockEntity(pos) instanceof CastingMachineEntity machine) { ItemStack drop = machine.claimDrop(); if (!drop.isEmpty()) popResource(level, pos, drop); }
        level.removeBlock(pos, false);
    }
    public void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) { tick(state, level, pos, random); }
    public void playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide && kind == CastingRegistry.Kind.FURNACE && state.getValue(HALF) == DoubleBlockHalf.UPPER) {
            BlockPos base = pos.below();
            if (validPair(level, base) && level.getBlockEntity(base) instanceof CastingMachineEntity machine) {
                if (!player.isCreative()) { ItemStack drop = machine.claimDrop(); if (!drop.isEmpty()) popResource(level, base, drop); }
                else machine.dropClaimed = true;
            }
        }
        super.playerWillDestroy(level, pos, state, player);
    }
    public List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
        BlockEntity supplied = builder.getOptionalParameter(LootContextParams.BLOCK_ENTITY);
        BlockPos pos = BlockPos.containing(builder.getParameter(LootContextParams.ORIGIN));
        CastingMachineEntity machine = supplied instanceof CastingMachineEntity m ? m : null;
        if (machine == null && kind == CastingRegistry.Kind.FURNACE && state.getValue(HALF) == DoubleBlockHalf.UPPER) {
            BlockPos base = pos.below(); if (validPair(builder.getLevel(), base) && builder.getLevel().getBlockEntity(base) instanceof CastingMachineEntity m) machine = m;
        }
        if (machine == null) return List.of(); ItemStack drop = machine.dropSnapshot(); return drop.isEmpty() ? List.of() : List.of(drop);
    }
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        if(state.getBlock()!=next.getBlock() && kind==CastingRegistry.Kind.FURNACE && !state.getValue(LEGACY) && level.getBlockEntity(pos) instanceof CastingMachineEntity machine)CastingAssembly.detach(machine);
        if (state.getBlock() != next.getBlock() && kind == CastingRegistry.Kind.FURNACE && state.getValue(LEGACY) && !level.isClientSide) CastingFootprint.remove(level, lower(pos, state), state.getValue(FACING));
        super.onRemove(state, level, pos, next, moved);
    }
}
