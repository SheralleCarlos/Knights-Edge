package com.sheralle.knightsedge.casting;

import java.util.List;
import net.minecraft.core.*;
import net.minecraft.world.*;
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
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;

/** Independent optional module; cached narrow swept collision and current-pose exact wheel picking. */
public final class CastingValveModuleBlockV035 extends BaseEntityBlock {
    public static final DirectionProperty FACING=BlockStateProperties.HORIZONTAL_FACING;
    public static final IntegerProperty POSE=IntegerProperty.create("pose",0,32);
    private record PickPose(BlockGetter getter,BlockPos pos,int step){}
    private static final ThreadLocal<PickPose> PICK_POSE=new ThreadLocal<>();
    public static final BooleanProperty MIRRORED=BooleanProperty.create("mirrored");
    public CastingValveModuleBlockV035(Properties props){super(props);registerDefaultState(stateDefinition.any().setValue(FACING,Direction.SOUTH).setValue(MIRRORED,false).setValue(POSE,1));}
    protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b){b.add(FACING,MIRRORED,POSE);}
    static BlockPos position(CastingFuelEntityV009 fuel){var p=fuel.layout();return fuel.getBlockPos().offset(CastingStructureV009.transform(new BlockPos(-2,0,-2),p.front(),p.mirrored()));}
    static BlockPos backing(CastingFuelEntityV009 fuel){var p=fuel.layout();return fuel.getBlockPos().offset(CastingStructureV009.transform(new BlockPos(-1,0,-2),p.front(),p.mirrored()));}
    private static CastingFuelEntityV009 candidate(Level level,BlockPos pos){
        CastingFuelEntityV009 found=null;
        for(Direction front:Direction.Plane.HORIZONTAL)for(boolean mirror:new boolean[]{false,true}){
            BlockPos root=pos.subtract(CastingStructureV009.transform(new BlockPos(-2,0,-2),front,mirror));
            if(!level.hasChunkAt(root) || !(level.getBlockEntity(root) instanceof CastingFuelEntityV009 fuel) || !fuel.formed())continue;
            var plan=fuel.layout();if(plan.front()!=front || plan.mirrored()!=mirror || !position(fuel).equals(pos))continue;
            BlockPos back=backing(fuel);if(!level.hasChunkAt(back) || !level.getBlockState(back).is(Blocks.DEEPSLATE_BRICKS))continue;
            var proof=CastingWorldContextV009.binding(level,back);
            if(proof==null || !proof.owner.equals(root) || !proof.assembly.equals(fuel.assemblyId()))continue;
            if(found!=null && found!=fuel)return null;found=fuel;
        }
        return found;
    }
    public BlockState getStateForPlacement(BlockPlaceContext context){
        Level level=context.getLevel();BlockPos pos=context.getClickedPos();var border=level.getWorldBorder();
        if(!level.hasChunkAt(pos) || level.isOutsideBuildHeight(pos) || pos.getX()<border.getMinX() || pos.getX()+1>border.getMaxX()
            || pos.getZ()<border.getMinZ() || pos.getZ()+1>border.getMaxZ())return null;
        ItemStack held=context.getItemInHand();
        if(held.hasTag() && held.getTag().contains("ValveMechanism")){
            if(!held.getTag().contains("ValveMechanism",10))return null;
            try{CastingValveControlV032.read(held.getTag().getCompound("ValveMechanism"));}catch(IllegalArgumentException invalid){return null;}
        }
        var fuel=candidate(level,pos);if(fuel==null)return null;
        if(context.getPlayer()==null || !context.getPlayer().mayBuild() || !level.mayInteract(context.getPlayer(),fuel.getBlockPos())
            || !level.mayInteract(context.getPlayer(),backing(fuel))
            || !context.getPlayer().mayUseItemAt(fuel.getBlockPos(),context.getClickedFace(),context.getItemInHand())
            || !context.getPlayer().mayUseItemAt(backing(fuel),context.getClickedFace(),context.getItemInHand()))return null;
        return defaultBlockState().setValue(FACING,fuel.layout().front()).setValue(MIRRORED,fuel.layout().mirrored());
    }
    public void setPlacedBy(Level level,BlockPos pos,BlockState state,LivingEntity placer,ItemStack stack){
        if(level.isClientSide)return;
        var fuel=candidate(level,pos);
        if(fuel!=null && level.getBlockEntity(pos) instanceof CastingValveModuleEntityV035 module)module.install(fuel,stack);
    }
    public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return new CastingValveModuleEntityV035(pos,state);}
    public RenderShape getRenderShape(BlockState state){return RenderShape.ENTITYBLOCK_ANIMATED;}
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level,BlockState state,BlockEntityType<T> type){
        return level.isClientSide?null:createTickerHelper(type,CastingRegistry.VALVE_ENTITY.get(),CastingValveModuleEntityV035::tick);
    }
    public VoxelShape getShape(BlockState state,BlockGetter getter,BlockPos pos,CollisionContext context){
        var selected=PICK_POSE.get();int step=selected!=null && selected.getter()==getter && selected.pos().equals(pos)?selected.step():state.getValue(POSE)-1;
        return CastingValveModuleGeometryV039.shape(state.getValue(FACING),state.getValue(MIRRORED),step);
    }
    public VoxelShape getCollisionShape(BlockState state,BlockGetter getter,BlockPos pos,CollisionContext context){
        return CastingValveModuleGeometryV039.collision(state.getValue(FACING),state.getValue(MIRRORED));
    }
    public InteractionResult use(BlockState state,Level level,BlockPos pos,Player player,InteractionHand hand,BlockHitResult hit){
        if(!player.getItemInHand(hand).isEmpty() || hand==InteractionHand.OFF_HAND && !player.getMainHandItem().isEmpty())return InteractionResult.PASS;
        if(!level.hasChunkAt(pos))return InteractionResult.CONSUME;
        if(!(level.getBlockEntity(pos) instanceof CastingValveModuleEntityV035 module))return InteractionResult.CONSUME;
        var fuel=module.fuel();
        if(fuel==null){
            if(!level.isClientSide)player.displayClientMessage(net.minecraft.network.chat.Component.translatable("casting.knights_edge.valve.unavailable"),true);
            return InteractionResult.CONSUME;
        }
        if(hit.getType()!=HitResult.Type.BLOCK || !hit.getBlockPos().equals(pos))return InteractionResult.PASS;
        if(level.isClientSide)return InteractionResult.CONSUME;
        double reach=player.getAttributeValue(net.minecraftforge.common.ForgeMod.BLOCK_REACH.get());
        Vec3 eye=player.getEyePosition(),end=CastingNativeV009.bellowsEnd(eye,hit.getLocation(),reach);
        if(end==null || !player.mayBuild() || !level.mayInteract(player,pos) || !level.mayInteract(player,fuel.getBlockPos())
            || !level.mayInteract(player,backing(fuel))
            || !player.mayUseItemAt(fuel.getBlockPos(),hit.getDirection(),player.getItemInHand(hand))
            || !player.mayUseItemAt(pos,hit.getDirection(),player.getItemInHand(hand)))return rejected(player);
        boolean proven=false;
        if(PICK_POSE.get()!=null)return InteractionResult.CONSUME;
        try{
            for(int step:module.publishedSteps(level.getGameTime())){
                PICK_POSE.set(new PickPose(level,pos.immutable(),step));
                var wheel=CastingValveModuleGeometryV039.shape(state.getValue(FACING),state.getValue(MIRRORED),step).clip(eye,end,pos);
                if(!CastingNativeV009.sameSurface(wheel,hit))continue;
                var actual=level.clip(new ClipContext(eye,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player));
                if(CastingNativeV009.sameSurface(actual,hit) && module.fuel()==fuel){proven=true;break;}
            }
        }finally{PICK_POSE.remove();}
        if(!proven)return rejected(player);
        int direction;
        try{direction=CastingValveControlV032.direction(player.getYRot(),fuel.layout().front());}
        catch(IllegalArgumentException invalid){return rejected(player);}
        module.adjust(direction,level.getGameTime());
        return InteractionResult.CONSUME;
    }
    private static InteractionResult rejected(Player player){
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable("casting.knights_edge.valve.rejected"),true);return InteractionResult.CONSUME;
    }
    public void neighborChanged(BlockState state,Level level,BlockPos pos,Block block,BlockPos changed,boolean moved){
        if(!level.isClientSide && level.getBlockEntity(pos) instanceof CastingValveModuleEntityV035 module){var fuel=module.fuel();if(fuel!=null)fuel.optionalValveChanged();}
    }
    public void onRemove(BlockState state,Level level,BlockPos pos,BlockState next,boolean moved){
        if(state.getBlock()!=next.getBlock() && level.getBlockEntity(pos) instanceof CastingValveModuleEntityV035 module)module.removing();
        super.onRemove(state,level,pos,next,moved);
    }
    public List<ItemStack> getDrops(BlockState state,LootParams.Builder builder){
        var entity=builder.getOptionalParameter(LootContextParams.BLOCK_ENTITY);
        return entity instanceof CastingValveModuleEntityV035 module?List.of(module.dropSnapshot()):List.of();
    }
}
