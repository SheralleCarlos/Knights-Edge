package com.sheralle.knightsedge.casting;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Cancel vanilla mining for actual bench hammer hits, without touching spear/player action code. */
@Mod.EventBusSubscriber(modid="knights_edge")
public final class CastingDirectEvents {
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.LOWEST) public static void furnacePanel(PlayerInteractEvent.RightClickBlock event){CastingFurnacePanelV052.open(event);}
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.LOWEST) public static void hammer(PlayerInteractEvent.LeftClickBlock event) {
        var state = event.getLevel().getBlockState(event.getPos());
        if (!state.is(CastingRegistry.BENCH.get()) || !event.getItemStack().is(CastingRegistry.HAMMER.get())) return;
        boolean denied=event.getUseBlock()==net.minecraftforge.eventbus.api.Event.Result.DENY || event.getUseItem()==net.minecraftforge.eventbus.api.Event.Result.DENY;
        // Forge cancellation itself sets both fields to DENY; keep prior external decisions.
        event.setCanceled(true);
        if(denied)return;
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (event.getLevel().getBlockEntity(event.getPos()) instanceof CastingMachineEntity machine) machine.hammerHeld(player, machine.revision);
    }
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.LOWEST) public static void adapterPlacement(net.minecraftforge.event.level.BlockEvent.EntityPlaceEvent event){
        if(!(event.getLevel() instanceof net.minecraft.world.level.Level level) || level.isClientSide || level.captureBlockSnapshots || level.restoringBlockSnapshots)return;
        var placed=event.getPlacedBlock();if(!placed.is(CastingRegistry.PIPE.get()) && !placed.is(CastingRegistry.TABLE.get()) && !placed.is(CastingRegistry.COOLER.get()))return;
        CastingWorldContextV009.reconcilePlacement(level,event.getPos());var binding=CastingWorldContextV009.binding(level,event.getPos());
        if(binding==null || binding.adapter==null)return;
        for(var pos:binding.adapter.cells()){
            var shape=level.getBlockState(pos).getCollisionShape(level,pos,net.minecraft.world.phys.shapes.CollisionContext.empty());
            if(!level.isUnobstructed(null,shape.move(pos.getX(),pos.getY(),pos.getZ()))){event.setCanceled(true);return;}
        }
    }
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.LOWEST) public static void valveSurface(PlayerInteractEvent.RightClickBlock event){
        if(!event.getItemStack().isEmpty() || event.getHand()==net.minecraft.world.InteractionHand.OFF_HAND && !event.getEntity().getMainHandItem().isEmpty()
            || event.getUseBlock()==net.minecraftforge.eventbus.api.Event.Result.DENY || event.getUseItem()==net.minecraftforge.eventbus.api.Event.Result.DENY)return;
        var binding=CastingWorldContextV009.binding(event.getLevel(),event.getPos());
        if(binding==null || !CastingWorldShapesV009.valveOperationHit(event.getLevel(),event.getPos(),event.getHitVec())
            || !(event.getLevel().getBlockEntity(binding.owner) instanceof CastingFuelEntityV009 fuel))return;
        InteractionResult result=CastingNativeV009.use(event.getLevel(),event.getPos(),CastingStructureV009.Role.OUTLET,event.getEntity(),event.getHand(),event.getHitVec(),fuel);
        if(result!=InteractionResult.PASS){event.setCanceled(true);event.setCancellationResult(result);}
    }
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.LOWEST) public static void extension(PlayerInteractEvent.RightClickBlock event) {
        if(CastingGrowthV009.interact(event))return;
        if(CastingStructureCacheV009.claimed(event.getLevel(),event.getPos()))return;
        if(event.getUseBlock()==net.minecraftforge.eventbus.api.Event.Result.DENY || event.getUseItem()==net.minecraftforge.eventbus.api.Event.Result.DENY)return;
        if (event.getLevel().isClientSide || !(event.getEntity() instanceof ServerPlayer player) || !event.getItemStack().is(net.minecraft.world.level.block.Blocks.DEEPSLATE_BRICKS.asItem()) || event.getFace() != net.minecraft.core.Direction.UP) return;
        CastingMachineEntity controller = CastingAssembly.controllerAtTop(event.getLevel(),event.getPos());
        if (controller == null || !CastingAssembly.canExtend(controller,player,event.getHand(),event.getPos())) return;
        // Only an executable upgrade claims this click; ordinary construction retains item use.
        event.setCanceled(true);
        event.setCancellationResult(controller.extend(player,event.getHand(),event.getPos()) ? InteractionResult.SUCCESS : InteractionResult.FAIL);
    }
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.LOWEST) public static void secondary(PlayerInteractEvent.RightClickBlock event){
        if(!event.getEntity().isShiftKeyDown() || event.getUseBlock()==net.minecraftforge.eventbus.api.Event.Result.DENY || event.getUseItem()==net.minecraftforge.eventbus.api.Event.Result.DENY)return;
        var state=event.getLevel().getBlockState(event.getPos());
        boolean hammer=state.is(CastingRegistry.BENCH.get()) && event.getItemStack().is(CastingRegistry.HAMMER.get());
        boolean empty=event.getItemStack().isEmpty() && (state.getBlock() instanceof CastingMachineBlock || state.getBlock() instanceof CastingModuleBlock || state.getBlock() instanceof CastingReservationBlock || state.getBlock() instanceof CastingFuelBlockV009 || state.getBlock() instanceof CastingCoolerBlockV009 || state.getBlock() instanceof CastingValveModuleBlockV035);
        if(!hammer && !empty)return;
        // Vanilla secondary use with a held hammer/off-hand item bypasses Block.use.
        // Re-enter that genuine native hit path once, never accepting a client result payload.
        InteractionResult result=state.use(event.getLevel(),event.getEntity(),event.getHand(),event.getHitVec());
        if(result!=InteractionResult.PASS){event.setCanceled(true);event.setCancellationResult(result);}
    }
    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.LOWEST) public static void formation(PlayerInteractEvent.RightClickBlock event) {
        if(CastingStructureCacheV009.claimed(event.getLevel(),event.getPos()))return;
        if(event.getUseBlock()==net.minecraftforge.eventbus.api.Event.Result.DENY || event.getUseItem()==net.minecraftforge.eventbus.api.Event.Result.DENY
            || event.getLevel().isClientSide || !(event.getEntity() instanceof ServerPlayer player)
            || !event.getItemStack().isEmpty() || player.isShiftKeyDown())return;
        var picked=event.getLevel().getBlockState(event.getPos());
        if(!picked.is(net.minecraft.world.level.block.Blocks.DEEPSLATE_BRICKS)
            && !(picked.getBlock() instanceof CastingModuleBlock module && (module.role==null || module.role==CastingAssemblyLayout.Role.GAUGE)))return;
        // Raw filler and surviving owned inlet/wall members share the same exact formation ray.
        // Only a complete, uniquely matched assembly may claim its actual closest surface.
        CastingMachineEntity match=null;
        for(var root:net.minecraft.core.BlockPos.betweenClosed(event.getPos().offset(-2,-3,-2),event.getPos().offset(2,0,2))){
            if(!event.getLevel().hasChunkAt(root)
                || !(event.getLevel().getBlockEntity(root) instanceof CastingMachineEntity candidate)
                || !CastingPorts.formationFuelHit(candidate,event.getPos(),event.getHitVec(),player,event.getHand()))continue;
            if(match!=null)return;
            match=candidate;
        }
        if(match==null)return;
        event.setCanceled(true);
        event.setCancellationResult(match.directUse(player,event.getHand(),CastingPorts.Port.FUEL,match.revision)?InteractionResult.SUCCESS:InteractionResult.CONSUME);
    }
    @SubscribeEvent public static void missingItems(net.minecraftforge.registries.MissingMappingsEvent event) {
        for (var mapping : event.getMappings(net.minecraftforge.registries.ForgeRegistries.Keys.ITEMS, "knights_edge")) {
            if (mapping.getKey().equals(CastingRegistry.id("iron_plate"))) mapping.remap(net.minecraft.world.item.Items.IRON_INGOT);
        }
    }
    private CastingDirectEvents() {}
}
