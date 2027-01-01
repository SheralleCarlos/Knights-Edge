package com.sheralle.knightsedge.casting;

import net.minecraft.core.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.phys.BlockHitResult;
import java.util.List;

/** Independent paid module block; binding contains no inventory or furnace entitlement. */
public class CastingModuleBlock extends BaseEntityBlock {
    public static final net.minecraft.world.level.block.state.properties.DirectionProperty FACING = net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING;
    public static final net.minecraft.world.level.block.state.properties.DirectionProperty ORIENTATION = net.minecraft.world.level.block.state.properties.DirectionProperty.create("orientation",Direction.Plane.HORIZONTAL);
    public final CastingAssemblyLayout.Role role;
    public CastingModuleBlock(CastingAssemblyLayout.Role role,Properties properties) {
        super(properties);this.role=role;
        registerDefaultState(stateDefinition.any().setValue(FACING,role==CastingAssemblyLayout.Role.FLUX?Direction.UP:Direction.NORTH).setValue(ORIENTATION,Direction.NORTH).setValue(CastingHollow.HOLLOW,false).setValue(CastingHollow.HEIGHT,2).setValue(CastingHollow.CELL,0).setValue(CastingProjection.ASSEMBLED,false));
    }
    protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) { builder.add(FACING,ORIENTATION,CastingHollow.HOLLOW,CastingHollow.HEIGHT,CastingHollow.CELL,CastingProjection.ASSEMBLED); }
    public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    public net.minecraft.world.phys.shapes.VoxelShape getShape(BlockState state,BlockGetter getter,BlockPos pos,net.minecraft.world.phys.shapes.CollisionContext context){return state.getValue(CastingHollow.HOLLOW)?CastingHollow.shape(state,getter,pos,true):net.minecraft.world.phys.shapes.Shapes.block();}
    public net.minecraft.world.phys.shapes.VoxelShape getCollisionShape(BlockState state,BlockGetter getter,BlockPos pos,net.minecraft.world.phys.shapes.CollisionContext context){return state.getValue(CastingHollow.HOLLOW)?CastingHollow.shape(state,getter,pos,false):net.minecraft.world.phys.shapes.Shapes.block();}
    public net.minecraft.world.phys.shapes.VoxelShape getOcclusionShape(BlockState state,BlockGetter getter,BlockPos pos){return state.getValue(CastingHollow.HOLLOW)?CastingHollow.shape(state,getter,pos,false):net.minecraft.world.phys.shapes.Shapes.block();}
    public boolean propagatesSkylightDown(BlockState state,BlockGetter getter,BlockPos pos){return state.getValue(CastingHollow.HOLLOW);}
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction normal=context.getHorizontalDirection().getOpposite();
        Direction yaw=normal;
        return defaultBlockState().setValue(FACING,role==CastingAssemblyLayout.Role.FLUX?Direction.UP:normal).setValue(ORIENTATION,yaw);
    }
    public BlockEntity newBlockEntity(BlockPos pos,BlockState state) { return new CastingModuleEntity(pos,state); }
    public void tick(BlockState state,net.minecraft.server.level.ServerLevel level,BlockPos pos,net.minecraft.util.RandomSource random){if(level.getBlockEntity(pos) instanceof CastingModuleEntity module)module.clearKnownOrphan();}
    public InteractionResult use(BlockState state,Level level,BlockPos pos,Player player,InteractionHand hand,BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof CastingModuleEntity module)){
            if(role==CastingAssemblyLayout.Role.BELLOWS && !level.isClientSide)player.displayClientMessage(net.minecraft.network.chat.Component.translatable("casting.knights_edge.msg.mod_bellows_unloaded"),true);
            return InteractionResult.FAIL;
        }
        InteractionResult nativeV009=CastingNativeV009.module(level,pos,role,player,hand,hit,module);
        if(nativeV009!=null)return nativeV009;
        if (level.isClientSide){
            if(role!=CastingAssemblyLayout.Role.BELLOWS)return predictUse(state,level,pos,player,hand,hit,module);
            var owner=module.controller();
            return owner!=null && owner.footprintReady() && player.mayBuild() && level.mayInteract(player,pos)
                && level.mayInteract(player,owner.getBlockPos()) && player.mayUseItemAt(pos,hit.getDirection(),player.getItemInHand(hand))
                && player.mayUseItemAt(owner.getBlockPos(),hit.getDirection(),player.getItemInHand(hand))
                && owner.stillValid(player) && CastingHollow.bellowsHit(owner,pos,hit,player)?InteractionResult.SUCCESS:InteractionResult.PASS;
        }
        if (!(player instanceof ServerPlayer server) || !(role==CastingAssemblyLayout.Role.BELLOWS?hit.getType()==net.minecraft.world.phys.HitResult.Type.BLOCK && pos.equals(hit.getBlockPos()):state.getValue(CastingHollow.HOLLOW)?CastingHollow.validHit(state,level,pos,hit):CastingPorts.validHit(pos,hit)) || !level.mayInteract(player,pos) || !player.mayBuild() || !player.mayUseItemAt(pos,hit.getDirection(),player.getItemInHand(hand)) || player.distanceToSqr(pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5)>64){
            if(role==CastingAssemblyLayout.Role.BELLOWS)player.displayClientMessage(net.minecraft.network.chat.Component.translatable("casting.knights_edge.msg.mod_bellows_bad_hit"),true);
            return InteractionResult.FAIL;
        }
        if(role==CastingAssemblyLayout.Role.OUTLET)return InteractionResult.PASS;
        CastingMachineEntity controller=module.controller();
        if(controller!=null && CastingHollow.is(controller) && CastingHollow.gaugeUpperHit(controller,pos,hit) && player.getItemInHand(hand).isEmpty()){return InteractionResult.SUCCESS;}
        if(role==null){
            // A real ray through the open fuel aperture first reaches the owned rear wall.
            // Other casing clicks remain PASS; never infer a port from the held item.
            if(controller!=null && CastingHollow.is(controller) && controller.footprintReady()
                && CastingPorts.frontFuelHit(controller,pos,hit,server,hand))
                return controller.directUse(server,hand,CastingPorts.Port.FUEL,controller.revision)?InteractionResult.SUCCESS:InteractionResult.CONSUME;
            return InteractionResult.PASS;
        }
        if(controller!=null && role==CastingAssemblyLayout.Role.GAUGE && player.getItemInHand(hand).isEmpty() && !player.isShiftKeyDown() && !controller.footprintReady() && CastingPorts.frontFuelHit(controller,pos,hit,server,hand) && CastingAssembly.readiness(controller,CastingHollow.is(controller))==CastingFootprint.READY){
            // Initial enabling is reachable at the owner-bound front gauge. The complete
            // structure's tick establishes ownership; this native use never guesses a neighbor.
            return controller.directUse(server,hand,CastingPorts.Port.FUEL,controller.revision)?InteractionResult.SUCCESS:InteractionResult.CONSUME;
        }
        if (controller==null || !controller.footprintReady() && !(player.isShiftKeyDown() && player.getItemInHand(hand).isEmpty() && (role==CastingAssemblyLayout.Role.MATERIAL || role==CastingAssemblyLayout.Role.FLUX))) { server.displayClientMessage(net.minecraft.network.chat.Component.translatable("casting.knights_edge.msg.m_incomplete_unowned"),true);return InteractionResult.FAIL; }
        if(role==CastingAssemblyLayout.Role.GAUGE){
            if(CastingPorts.frontFuelHit(controller,pos,hit,server,hand)){
                if(!CastingAssembly.frontFuelReady(controller,pos))return InteractionResult.FAIL;
                // Forward the verified hand/port to the single adjacent ledger. The gauge-local
                // hit is never fabricated as a controller-world hit or a client result payload.
                return controller.directUse(server,hand,CastingPorts.Port.FUEL,controller.revision)?InteractionResult.SUCCESS:InteractionResult.CONSUME;
            }
            if(player.getItemInHand(hand).isEmpty() && CastingPorts.gaugeReadHit(controller,pos,hit)){
                return InteractionResult.SUCCESS;
            }
            if(CastingHeat.burnTime(player.getItemInHand(hand))>0)server.displayClientMessage(net.minecraft.network.chat.Component.translatable("casting.knights_edge.msg.mod_use_front_fuel"),true);
            return InteractionResult.PASS;
        }
        if(role==CastingAssemblyLayout.Role.BELLOWS){
            if(!CastingHollow.bellowsHit(controller,pos,hit,player)){
                server.displayClientMessage(net.minecraft.network.chat.Component.translatable("casting.knights_edge.msg.mod_bellows_direct"),true);
                return InteractionResult.FAIL;
            }
            if(!level.mayInteract(player,controller.getBlockPos()) || !player.mayUseItemAt(controller.getBlockPos(),hit.getDirection(),player.getItemInHand(hand))){
                server.displayClientMessage(net.minecraft.network.chat.Component.translatable("casting.knights_edge.msg.mod_bellows_no_perm"),true);
                return InteractionResult.FAIL;
            }
            // A verified bellows action must not fall through to held-item use on refusal.
            return controller.blow(server,controller.revision)?InteractionResult.SUCCESS:InteractionResult.CONSUME;
        }
        CastingPorts.Port port=switch(role){case MATERIAL->CastingPorts.Port.MATERIAL;case FLUX->CastingPorts.Port.FLUX;default->CastingPorts.Port.NONE;};
        if(!CastingHollow.moduleHit(controller,role,pos,hit) && (CastingHollow.is(controller) || !player.getItemInHand(hand).isEmpty())){
            server.displayClientMessage(net.minecraft.network.chat.Component.translatable("casting.knights_edge.msg.mod_use_matching_port"),true);return InteractionResult.PASS;
        }
        // A verified port refusal is handled, not permission to use the held item on the world.
        return controller.directUse(server,hand,port,controller.revision)?InteractionResult.SUCCESS:InteractionResult.CONSUME;
    }
    private InteractionResult predictUse(BlockState state,Level level,BlockPos pos,Player player,InteractionHand hand,BlockHitResult hit,CastingModuleEntity module){
        if(role==CastingAssemblyLayout.Role.OUTLET)return InteractionResult.PASS;
        if(!(state.getValue(CastingHollow.HOLLOW)?CastingHollow.validHit(state,level,pos,hit):CastingPorts.validHit(pos,hit))
            || !player.mayBuild() || !level.mayInteract(player,pos)
            || !player.mayUseItemAt(pos,hit.getDirection(),player.getItemInHand(hand))
            || player.distanceToSqr(pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5)>64)return InteractionResult.PASS;
        var owner=module.controller();if(owner==null)return InteractionResult.PASS;
        boolean empty=player.getItemInHand(hand).isEmpty();
        if(CastingHollow.is(owner) && empty && CastingHollow.gaugeUpperHit(owner,pos,hit))return InteractionResult.CONSUME;
        if(role==null)return owner.footprintReady() && CastingPorts.frontFuelHit(owner,pos,hit,player,hand)?InteractionResult.CONSUME:InteractionResult.PASS;
        if(!owner.footprintReady()){
            if(role==CastingAssemblyLayout.Role.GAUGE && empty && !player.isShiftKeyDown()
                && CastingPorts.frontFuelHit(owner,pos,hit,player,hand)
                && CastingAssembly.readiness(owner,CastingHollow.is(owner))==CastingFootprint.READY)return InteractionResult.CONSUME;
            if(!player.isShiftKeyDown() || !empty || role!=CastingAssemblyLayout.Role.MATERIAL && role!=CastingAssemblyLayout.Role.FLUX)return InteractionResult.PASS;
        }
        if(role==CastingAssemblyLayout.Role.GAUGE){
            if(CastingPorts.frontFuelHit(owner,pos,hit,player,hand) && CastingAssembly.frontFuelReady(owner,pos))return InteractionResult.CONSUME;
            return empty && CastingPorts.gaugeReadHit(owner,pos,hit)?InteractionResult.CONSUME:InteractionResult.PASS;
        }
        if(!CastingHollow.moduleHit(owner,role,pos,hit) && (CastingHollow.is(owner) || !empty))return InteractionResult.PASS;
        // A real material/flux port owns business refusal too (cold/full/busy/wrong ingredient).
        return InteractionResult.CONSUME;
    }
    public void onPlace(BlockState state,Level level,BlockPos pos,BlockState old,boolean moved){super.onPlace(state,level,pos,old,moved);CastingStructureCacheV009.invalidate(level,pos);}
    public void neighborChanged(BlockState state,Level level,BlockPos pos,Block block,BlockPos changed,boolean moved){CastingStructureCacheV009.invalidate(level,pos);}
    public void onRemove(BlockState state,Level level,BlockPos pos,BlockState next,boolean moved){
        if(state.getBlock()!=next.getBlock())CastingStructureCacheV009.invalidate(level,pos);
        if(state.getBlock()!=next.getBlock() && level.getBlockEntity(pos) instanceof CastingModuleEntity member){
            CastingMachineEntity owner=member.controller();
            if(owner!=null)CastingProjection.refresh(owner,false,pos);
        }
        super.onRemove(state,level,pos,next,moved);
    }
    public List<ItemStack> getDrops(BlockState state,net.minecraft.world.level.storage.loot.LootParams.Builder builder){return CastingHollow.busy(builder.getLevel(),BlockPos.containing(builder.getParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.ORIGIN)))?List.of():List.of(new ItemStack(this));}
}
