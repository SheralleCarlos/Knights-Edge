package com.sheralle.knightsedge.casting;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.*;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.*;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.fml.common.Mod;

/** Native H3/H4 and tank transactions. No proxy blocks, forced chunks or extra ingredients. */
@Mod.EventBusSubscriber(modid="knights_edge")
public final class CastingGrowthV009 {
    private record Placement(UUID player,UUID assembly,int height,long tick,BlockPos pos,BlockEvent.EntityPlaceEvent event) {}
    // Only native accepted placement intents; consumed once by the existing owner tick.
    private static final Map<CastingFuelEntityV009,Placement> PLACEMENTS=new WeakHashMap<>();
    @SubscribeEvent public static void unload(LevelEvent.Unload event){
        if(!(event.getLevel() instanceof Level level) || level.isClientSide)return;
        PLACEMENTS.keySet().removeIf(fuel->fuel.getLevel()==event.getLevel());
    }
    @SubscribeEvent public static void unloadChunk(ChunkEvent.Unload event){
        if(!(event.getLevel() instanceof Level level) || level.isClientSide)return;
        var chunk=event.getChunk().getPos();
        PLACEMENTS.keySet().removeIf(fuel->fuel.getLevel()==event.getLevel()
            && fuel.getBlockPos().getX()>>4==chunk.x && fuel.getBlockPos().getZ()>>4==chunk.z);
    }
    private static CastingFuelEntityV009 find(Level level,BlockPos picked,boolean center) {
        CastingFuelEntityV009 found=null;
        for(BlockPos pos:BlockPos.betweenClosed(picked.offset(-2,-4,-2),picked.offset(2,0,2))) {
            if(!level.hasChunkAt(pos) || !(level.getBlockEntity(pos) instanceof CastingFuelEntityV009 fuel))continue;
            boolean matches=center ? picked.getX()==fuel.tankAnchor().getX() && picked.getZ()==fuel.tankAnchor().getZ()
                && picked.getY()>=fuel.tankAnchor().getY() && picked.getY()<fuel.getBlockPos().getY()+fuel.processHeight()
                : fuel.processHeight()<4 && inNewLayer(fuel,picked);
            if(matches){if(found!=null)return null;found=fuel;}
        }
        return found;
    }
    private static boolean nativeTarget(ServerPlayer player,BlockPos picked,Direction face) {
        Vec3 eye=player.getEyePosition(),end=eye.add(player.getLookAngle().scale(player.getBlockReach()));
        var hit=player.level().clip(new ClipContext(eye,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player));
        return hit.getType()==HitResult.Type.BLOCK && hit.getBlockPos().equals(picked) && (face==null || hit.getDirection()==face);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void placed(BlockEvent.EntityPlaceEvent event) {
        if(!(event.getLevel() instanceof Level level) || level.isClientSide || !(event.getEntity() instanceof ServerPlayer player)
            || !event.getPlacedBlock().is(Blocks.DEEPSLATE_BRICKS))return;
        if(level.restoringBlockSnapshots || event instanceof BlockEvent.EntityMultiPlaceEvent
            || !event.getBlockSnapshot().getReplacedBlock().isAir())return;
        var fuel=find(level,event.getPos(),false);
        if(fuel==null || fuel.transactionActive())return;
        fuel.noteBuilder(player);
        if(!player.isShiftKeyDown() && missingBricks(fuel)==8 && canPayBricks(player,9))PLACEMENTS.put(fuel,new Placement(player.getUUID(),fuel.assemblyId(),
            fuel.processHeight(),level.getGameTime(),event.getPos().immutable(),event));
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void tankBreak(BlockEvent.BreakEvent event) {
        if(!(event.getLevel() instanceof Level level) || !event.getState().is(CastingRegistry.TANK.get())
            || !(level.getBlockEntity(event.getPos()) instanceof CastingTankEntityV009 tank) || tank.canDetach())return;
        event.setCanceled(true);
        if(event.getPlayer() instanceof ServerPlayer player)CastingNativeV009.message(player,"casting.knights_edge.msg.tank_owner_unloaded");
    }
    public static boolean interact(PlayerInteractEvent.RightClickBlock event) {
        if(event.getUseBlock()==Event.Result.DENY || event.getUseItem()==Event.Result.DENY)return false;
        var held=event.getItemStack();boolean tank=held.is(CastingRegistry.TANK.get().asItem());
        // Resolve the same target cell as native BlockItem, including roof edges and side clicks.
        if(!tank && (!held.is(Blocks.DEEPSLATE_BRICKS.asItem()) || event.getEntity().isShiftKeyDown()))return false;
        BlockPos target=tank?event.getPos():new BlockPlaceContext(event.getEntity(),event.getHand(),held,event.getHitVec()).getClickedPos();
        var fuel=find(event.getLevel(),target,tank);if(fuel==null)return false;
        int missing=tank?0:missingBricks(fuel);
        if(!tank && (missing!=9 || !canPayBricks(event.getEntity(),9)))return false;
        if(event.getLevel().isClientSide) {
            if(!fuel.formed())return false;
            event.setCanceled(true);event.setCancellationResult(InteractionResult.CONSUME);return true;
        }
        if(!(event.getEntity() instanceof ServerPlayer player) || !nativeTarget(player,event.getPos(),event.getFace()))return false;
        if(!tank && !fuel.refreshStructure(true))return false;
        if(tank && fuel.processHeight()<3)return false;
        boolean changed=tank?install(fuel,player,event.getHand()):grow(fuel,player,event.getHand(),false);
        event.setCanceled(true);event.setCancellationResult(changed?InteractionResult.SUCCESS:InteractionResult.CONSUME);
        if(!changed)CastingNativeV009.message(player,"casting.knights_edge.msg.growth_denied");
        return true;
    }
    private record BrickDebit(int slot,int count) {}
    private static List<BrickDebit> brickDebit(net.minecraft.world.entity.player.Player player,int count){
        List<BrickDebit> result=new ArrayList<>();var inventory=player.getInventory();int selected=inventory.selected;
        for(int order=-1;order<inventory.getContainerSize() && count>0;order++){
            int slot=order<0?selected:order;if(order==selected)continue;
            ItemStack stack=inventory.getItem(slot);if(!stack.is(Blocks.DEEPSLATE_BRICKS.asItem()))continue;
            int take=Math.min(count,stack.getCount());if(take>0){result.add(new BrickDebit(slot,take));count-=take;}
        }
        return count==0?List.copyOf(result):List.of();
    }
    private static boolean canPayBricks(net.minecraft.world.entity.player.Player player,int count){
        return count==0 || player.isCreative() || !brickDebit(player,count).isEmpty();
    }
    private static List<ItemStack> inventoryCopy(ServerPlayer player){
        List<ItemStack> result=new ArrayList<>();
        for(int slot=0;slot<player.getInventory().getContainerSize();slot++)result.add(player.getInventory().getItem(slot).copy());
        return List.copyOf(result);
    }
    private static boolean sameInventory(ServerPlayer player,List<ItemStack> before){
        if(player.getInventory().getContainerSize()!=before.size())return false;
        for(int slot=0;slot<before.size();slot++)if(!ItemStack.matches(player.getInventory().getItem(slot),before.get(slot)))return false;
        return true;
    }
    private static boolean inNewLayer(CastingFuelEntityV009 fuel,BlockPos pos) {
        var plan=CastingStructureV009.layout(fuel.processHeight()+1,fuel.layout().front(),fuel.layout().mirrored());
        return plan.cells().stream().anyMatch(cell->cell.offset().getY()==fuel.processHeight() && plan.at(fuel.getBlockPos(),cell).equals(pos));
    }
    private static int missingBricks(CastingFuelEntityV009 fuel) {
        if(fuel.getLevel()==null || fuel.processHeight()>=4)return -1;
        var plan=CastingStructureV009.layout(fuel.processHeight()+1,fuel.layout().front(),fuel.layout().mirrored());
        int missing=0;
        for(var cell:plan.cells())if(cell.offset().getY()==fuel.processHeight()){
            BlockPos pos=plan.at(fuel.getBlockPos(),cell);
            if(!fuel.getLevel().hasChunkAt(pos) || fuel.getLevel().isOutsideBuildHeight(pos))return -1;
            BlockState state=fuel.getLevel().getBlockState(pos);
            if(state.isAir())missing++;else if(!state.is(Blocks.DEEPSLATE_BRICKS))return -1;
        }
        return missing;
    }
    static boolean manual(CastingFuelEntityV009 fuel) {
        Placement placed=PLACEMENTS.remove(fuel);int missing=missingBricks(fuel);
        if(missing<0)return true;
        if(missing==0){
            // A complete paid layer needs no installer/builder state, nor another nine items.
            return grow(fuel,null,InteractionHand.MAIN_HAND,true);
        }
        if(missing!=8 || placed==null || placed.event().isCanceled() || !fuel.assemblyId().equals(placed.assembly())
            || fuel.processHeight()!=placed.height() || fuel.getLevel().getGameTime()<placed.tick()
            || fuel.getLevel().getGameTime()-placed.tick()>2
            || !fuel.getLevel().getBlockState(placed.pos()).is(Blocks.DEEPSLATE_BRICKS))return true;
        var entity=fuel.getLevel().getPlayerByUUID(placed.player());
        if(!(entity instanceof ServerPlayer player) || !player.isAlive() || player.isShiftKeyDown()
            || new AABB(placed.pos()).distanceToSqr(player.getEyePosition())>Math.pow(player.getBlockReach(),2)
            || !canPayBricks(player,missing))return true;
        // Forge's place hook restores the BEFORE stack during dispatch. Pay only the missing
        // cells here, after native acceptance and its one-item debit, never inside that event.
        grow(fuel,player,InteractionHand.MAIN_HAND,true);
        return true;
    }
    private static boolean grow(CastingFuelEntityV009 fuel,ServerPlayer player,InteractionHand hand,boolean nativePlaced) {
        if(!fuel.mutationAvailable() || !fuel.refreshStructure(true))return false;
        Level level=fuel.getLevel();int missing=missingBricks(fuel);if(missing<0 || player==null && missing!=0)return false;
        ItemStack held=player==null?ItemStack.EMPTY:player.getItemInHand(hand);
        if(player!=null && ((!nativePlaced && missing!=9 || nativePlaced && missing!=0 && missing!=8)
            || player.isShiftKeyDown() || !canPayBricks(player,missing)
            || !nativePlaced && !held.is(Blocks.DEEPSLATE_BRICKS.asItem())))return false;
        int nextHeight=fuel.processHeight()+1;
        var next=CastingStructureV009.layout(nextHeight,fuel.layout().front(),fuel.layout().mirrored());
        CastingProcessV009 candidate=fuel.processCopy();candidate.commitHeight(nextHeight);
        Map<BlockPos,BlockState> changes=new LinkedHashMap<>();
        for(var cell:next.cells())if(cell.offset().getY()==nextHeight-1)
            changes.put(next.at(fuel.getBlockPos(),cell),Blocks.DEEPSLATE_BRICKS.defaultBlockState());
        for(var role:List.of(CastingStructureV009.Role.MATERIAL,CastingStructureV009.Role.FLUX)){
            BlockPos old=fuel.layout().at(fuel.getBlockPos(),fuel.layout().role(role));
            changes.put(next.at(fuel.getBlockPos(),next.role(role)),level.getBlockState(old));
            changes.put(old,Blocks.DEEPSLATE_BRICKS.defaultBlockState());
        }
        UUID tankId=fuel.tankId();
        if(candidate.tank()!=null)changes.put(fuel.tankAnchor().above(),CastingRegistry.TANK.get().defaultBlockState().setValue(CastingTankBlockV009.HALF,DoubleBlockHalf.UPPER));
        return transact(fuel,player,hand,next,changes,candidate,tankId,missing,true,ItemStack.EMPTY);
    }
    private static boolean install(CastingFuelEntityV009 fuel,ServerPlayer player,InteractionHand hand) {
        if(!fuel.mutationAvailable() || fuel.processHeight()<3)return false;
        var held=player.getItemInHand(hand);if(!held.is(CastingRegistry.TANK.get().asItem()) || held.getCount()!=1)return false;
        var plan=fuel.layout();var level=fuel.getLevel();
        var assessment=CastingStructureV009.inspect(level,fuel.getBlockPos(),plan,pos->pos.equals(fuel.getBlockPos())
            || level.getBlockEntity(pos) instanceof CastingModuleEntity member && member.canBindV009(fuel));
        if(assessment.reason()!=CastingStructureV009.Reason.READY || assessment.tankCapacity()!=0)return false;
        CastingProcessV009 next=fuel.processCopy();
        CastingReservoirV009 incoming=new CastingReservoirV009((fuel.processHeight()-2)*200);
        if(held.hasTag() && held.getTag().contains("CastingTankPayload",10)){
            CompoundTag payload=held.getTag().getCompound("CastingTankPayload");
            if(!payload.contains("Version",3) || payload.getInt("Version")!=1 || !payload.contains("Liquid",10))return false;
            try{var raw=payload.getCompound("Liquid");incoming=new CastingReservoirV009(raw.getInt("Capacity"));incoming.load(raw);}
            catch(RuntimeException invalid){return false;}
        }
        if(next.tank()!=null){if(incoming.snapshot().amount()!=0)return false;}
        else if(!next.attachTank(incoming.save()))return false;
        if(incoming.snapshot().capacity()!=200 && incoming.snapshot().capacity()!=400)return false;
        Map<BlockPos,BlockState> changes=new LinkedHashMap<>();int count=fuel.processHeight()-2;
        for(int i=0;i<count;i++)changes.put(fuel.tankAnchor().above(i),CastingRegistry.TANK.get().defaultBlockState()
            .setValue(CastingTankBlockV009.HALF,i==0?DoubleBlockHalf.LOWER:DoubleBlockHalf.UPPER));
        return transact(fuel,player,hand,plan,changes,next,UUID.randomUUID(),player.isCreative()?0:1,false,ItemStack.EMPTY);
    }
    private static boolean permitted(Level level,ServerPlayer player,BlockPos pos,ItemStack held) {
        return level.hasChunkAt(pos) && !level.isOutsideBuildHeight(pos)
            && (player==null || player.mayBuild() && level.mayInteract(player,pos) && player.mayUseItemAt(pos,Direction.UP,held));
    }
    private static boolean clear(Level level,BlockPos pos,Set<BlockPos> replaced) {
        AABB box=new AABB(pos);
        for(var shape:level.getEntityCollisions(null,box))if(!shape.isEmpty())return false;
        var blocks=new BlockCollisions<BlockPos>(level,null,box,false,(origin,shape)->origin.immutable());
        while(blocks.hasNext())if(!replaced.contains(blocks.next()))return false;
        return true;
    }
    private static boolean transact(CastingFuelEntityV009 fuel,ServerPlayer player,InteractionHand hand,CastingStructureV009.Layout plan,
            Map<BlockPos,BlockState> changes,CastingProcessV009 next,UUID nextTank,int debit,boolean growth,ItemStack refund) {
        return transact(fuel,player,hand,plan,changes,next,nextTank,debit,growth,refund,null);
    }
    private static boolean transact(CastingFuelEntityV009 fuel,ServerPlayer player,InteractionHand hand,CastingStructureV009.Layout plan,
            Map<BlockPos,BlockState> changes,CastingProcessV009 next,UUID nextTank,int debit,boolean growth,ItemStack refund,List<ItemStack> exchange) {
        return transact(fuel,player,hand,plan,changes,next,nextTank,debit,growth,refund,exchange,false);
    }
    /** Same snapshot/permission/rollback path, with an already simulated no-drop inventory exchange. */
    private static boolean transact(CastingFuelEntityV009 fuel,ServerPlayer player,InteractionHand hand,CastingStructureV009.Layout plan,
            Map<BlockPos,BlockState> changes,CastingProcessV009 next,UUID nextTank,int debit,boolean growth,ItemStack refund,List<ItemStack> exchange,boolean debitCarried) {
        Level level=fuel.getLevel();if(level==null || level.isClientSide || level.captureBlockSnapshots || level.restoringBlockSnapshots || fuel.transactionActive())return false;
        var box=plan.bounds(fuel.getBlockPos());var border=level.getWorldBorder();
        if(box.minY<level.getMinBuildHeight() || box.maxY>level.getMaxBuildHeight() || box.minX<border.getMinX() || box.maxX>border.getMaxX()
            || box.minZ<border.getMinZ() || box.maxZ>border.getMaxZ() || !CastingStructureCacheV009.available(fuel,plan))return false;
        if(player==null && (!growth || debit!=0 || !refund.isEmpty() || debitCarried))return false;
        ItemStack beforeHand=player==null?ItemStack.EMPTY:player.getItemInHand(hand).copy();boolean creative=player!=null && player.isCreative();
        ItemStack beforeCarried=debitCarried&&player!=null?player.containerMenu.getCarried().copy():ItemStack.EMPTY;
        if(debitCarried && (!beforeCarried.is(CastingRegistry.TANK.get().asItem()) || beforeCarried.getCount()!=1))return false;
        List<BrickDebit> payment=growth && !creative && debit>0?brickDebit(player,debit):List.of();
        List<ItemStack> beforeInventory=exchange!=null||debitCarried||!payment.isEmpty()?inventoryCopy(player):List.of();
        if(!creative && (growth?debit>0 && payment.isEmpty():!debitCarried && beforeHand.getCount()<debit))return false;
        ItemStack permissionItem=growth?new ItemStack(Blocks.DEEPSLATE_BRICKS):debitCarried?beforeCarried:beforeHand;
        for(var cell:plan.cells())if(!permitted(level,player,plan.at(fuel.getBlockPos(),cell),permissionItem))return false;
        Map<BlockPos,CompoundTag> beforeEntities=new HashMap<>();
        for(var change:changes.entrySet()){
            if(!clear(level,change.getKey(),changes.keySet()))return false;
            var entity=level.getBlockEntity(change.getKey());if(entity!=null)beforeEntities.put(change.getKey(),entity.saveWithoutMetadata());
        }
        CompoundTag beforeFuel=fuel.saveWithoutMetadata();long revision=fuel.revision();UUID assembly=fuel.assemblyId();
        int start=level.capturedBlockSnapshots.size();List<BlockSnapshot> captured=new ArrayList<>();boolean committed=false,inventoryPaid=false;fuel.beginTransaction();
        try{
            level.captureBlockSnapshots=true;
            for(var change:changes.entrySet())if(!level.getBlockState(change.getKey()).equals(change.getValue())
                && !level.setBlock(change.getKey(),change.getValue(),3))return false;
            captured.addAll(level.capturedBlockSnapshots.subList(start,level.capturedBlockSnapshots.size()));level.captureBlockSnapshots=false;
            List<BlockSnapshot> inspection=new ArrayList<>();
            for(var cell:plan.cells()){
                BlockPos pos=plan.at(fuel.getBlockPos(),cell);
                inspection.add(captured.stream().filter(s->s.getPos().equals(pos)).findFirst().orElseGet(()->BlockSnapshot.create(level.dimension(),level,pos)));
            }
            if(ForgeEventFactory.onMultiBlockPlace(player,inspection,Direction.UP) || fuel.revision()!=revision || !fuel.assemblyId().equals(assembly)
                || level.getBlockEntity(fuel.getBlockPos())!=fuel || player!=null && (creative!=player.isCreative() || !ItemStack.matches(player.getItemInHand(hand),beforeHand)
                    || debitCarried && !ItemStack.matches(player.containerMenu.getCarried(),beforeCarried)
                    || !beforeInventory.isEmpty() && !sameInventory(player,beforeInventory)))return false;
            for(var change:changes.entrySet())if(!level.getBlockState(change.getKey()).equals(change.getValue())
                || !clear(level,change.getKey(),changes.keySet()))return false;
            for(var cell:plan.cells())if(!permitted(level,player,plan.at(fuel.getBlockPos(),cell),permissionItem))return false;
            var verified=CastingStructureV009.inspect(level,fuel.getBlockPos(),plan,pos->pos.equals(fuel.getBlockPos())
                || level.getBlockEntity(pos) instanceof CastingModuleEntity member && member.canBindV009(fuel)
                || level.getBlockEntity(pos) instanceof CastingTankEntityV009);
            if(exchange==null || next.tank()!=null){
                if(verified.reason()!=CastingStructureV009.Reason.READY || verified.tankCapacity()!=(next.tank()==null?0:next.tank().capacity()))return false;
            }else if(!panelShell(fuel,false))return false;
            fuel.commitTransaction(next,nextTank,growth);
            for(var cell:plan.cells())if(cell.role()!=null && cell.role().module())
                ((CastingModuleEntity)level.getBlockEntity(plan.at(fuel.getBlockPos(),cell))).bindV009(fuel);
            if(nextTank!=null)for(int i=0;i<plan.height()-2;i++)
                ((CastingTankEntityV009)level.getBlockEntity(fuel.tankAnchor().above(i))).bind(fuel,fuel.tankAnchor(),nextTank);
            if(exchange!=null){
                if(!sameInventory(player,beforeInventory) || debitCarried && !ItemStack.matches(player.containerMenu.getCarried(),beforeCarried))return false;
                inventoryPaid=true;for(int i=0;i<exchange.size();i++)player.getInventory().setItem(i,exchange.get(i).copy());player.getInventory().setChanged();
                if(debitCarried)player.containerMenu.setCarried(ItemStack.EMPTY);
            }else if(!payment.isEmpty()){
                if(!sameInventory(player,beforeInventory))return false;
                inventoryPaid=true;
                for(BrickDebit part:payment)player.getInventory().getItem(part.slot()).shrink(part.count());
                player.getInventory().setChanged();
            }else if(!creative && debit>0)player.getItemInHand(hand).shrink(debit);
            if(exchange==null && !debitCarried && !growth && player.getItemInHand(hand).hasTag())player.getItemInHand(hand).getTag().remove("CastingTankPayload");
            committed=true;
            if(!refund.isEmpty() && !player.getInventory().add(refund))player.drop(refund,false);
            for(BlockSnapshot snapshot:captured){
                BlockPos pos=snapshot.getPos();level.sendBlockUpdated(pos,snapshot.getReplacedBlock(),level.getBlockState(pos),3);
                level.updateNeighborsAt(pos,level.getBlockState(pos).getBlock());
            }
            return true;
        }finally{
            if(captured.isEmpty())captured.addAll(level.capturedBlockSnapshots.subList(start,level.capturedBlockSnapshots.size()));
            level.captureBlockSnapshots=false;level.capturedBlockSnapshots.subList(start,level.capturedBlockSnapshots.size()).clear();
            if(!committed){
                level.restoringBlockSnapshots=true;
                try{
                    for(int i=captured.size()-1;i>=0;i--)captured.get(i).restore(true,false);
                    for(var saved:beforeEntities.entrySet()){BlockEntity entity=level.getBlockEntity(saved.getKey());if(entity!=null)entity.load(saved.getValue());}
                    if(level.getBlockEntity(fuel.getBlockPos())==fuel)fuel.restoreTransaction(beforeFuel);
                    if(inventoryPaid){if(exchange!=null)for(int i=0;i<exchange.size();i++)player.getInventory().setItem(i,beforeInventory.get(i).copy());
                        else for(BrickDebit part:payment)player.getInventory().setItem(part.slot(),beforeInventory.get(part.slot()).copy());
                        if(debitCarried)player.containerMenu.setCarried(beforeCarried.copy());}
                    if(player!=null)player.setItemInHand(hand,beforeHand);
                }finally{level.restoringBlockSnapshots=false;}
            }
            fuel.endTransaction();fuel.invalidateStructure();
        }
    }
    /** Only the two exact optional tank cells may be empty after ordinary dismantling. */
    static boolean panelShell(CastingFuelEntityV009 fuel){
        var level=fuel.getLevel();if(level==null||level.isClientSide||fuel.transactionActive())return false;
        return panelShell(fuel,false);
    }
    private static boolean panelShell(CastingFuelEntityV009 fuel,boolean unused){
        var level=fuel.getLevel();var plan=fuel.layout();
        for(var cell:plan.cells()){
            var pos=plan.at(fuel.getBlockPos(),cell);if(!level.hasChunkAt(pos))return false;var s=level.getBlockState(pos);
            if(cell.tankCandidate()){
                if(s.isAir()||s.is(Blocks.DEEPSLATE_BRICKS))continue;
                if(s.is(CastingRegistry.TANK.get())&&level.getBlockEntity(pos) instanceof CastingTankEntityV009 t&&t.compatible(fuel,fuel.tankAnchor()))continue;
                return false;
            }
            if(cell.role()==null||cell.role()==CastingStructureV009.Role.OUTLET){if(!s.is(Blocks.DEEPSLATE_BRICKS))return false;continue;}
            if(!cell.role().id.equals(net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(s.getBlock())))return false;
            var facing=s.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING)?s.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING):s.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING)?s.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING):null;
            if(facing!=cell.facing()||cell.role().module()&&(!(level.getBlockEntity(pos) instanceof CastingModuleEntity member)||!member.canBindV009(fuel)))return false;
        }
        return level.getBlockEntity(fuel.getBlockPos())==fuel;
    }
    static boolean panelTankFromCursor(CastingFuelEntityV009 fuel,ServerPlayer player){
        if(!fuel.mutationAvailable()||fuel.processHeight()<3||!panelShell(fuel)||fuel.tankPayload()!=null)return false;
        var stack=player.containerMenu.getCarried();
        if(!stack.is(CastingRegistry.TANK.get().asItem())||stack.getCount()!=1)return false;
        var level=fuel.getLevel();var plan=fuel.layout();var next=fuel.processCopy();var inventory=inventoryCopy(player);
        List<ItemStack> exchange=new ArrayList<>();for(var item:inventory)exchange.add(item.copy());
        Map<BlockPos,BlockState> changes=new LinkedHashMap<>();
        CompoundTag paid=new CastingReservoirV009((fuel.processHeight()-2)*200).save();
        if(stack.hasTag()&&stack.getTag().contains("CastingTankPayload")){
            if(!stack.getTag().contains("CastingTankPayload",10))return false;var cargo=stack.getTag().getCompound("CastingTankPayload");
            if(!cargo.contains("Version",3)||cargo.getInt("Version")!=1||!cargo.contains("Liquid",10))return false;
            paid=cargo.getCompound("Liquid").copy();
        }
        if((paid.getInt("Capacity")!=200&&paid.getInt("Capacity")!=400)||paid.getInt("Capacity")>(fuel.processHeight()-2)*200)return false;
        try{if(!next.attachTank(paid))return false;}catch(RuntimeException invalid){return false;}
        for(int i=0;i<fuel.processHeight()-2;i++){
            var pos=fuel.tankAnchor().above(i);var old=level.getBlockState(pos);if(!old.is(Blocks.DEEPSLATE_BRICKS)&&!old.isAir())return false;
            changes.put(pos,CastingRegistry.TANK.get().defaultBlockState().setValue(CastingTankBlockV009.HALF,i==0?DoubleBlockHalf.LOWER:DoubleBlockHalf.UPPER));
        }
        return transact(fuel,player,InteractionHand.MAIN_HAND,plan,changes,next,UUID.randomUUID(),0,false,ItemStack.EMPTY,exchange,true);
    }
    static boolean panelTank(CastingFuelEntityV009 fuel,ServerPlayer player,boolean install,int slot){
        if(!fuel.mutationAvailable()||fuel.processHeight()<3||!panelShell(fuel))return false;
        var level=fuel.getLevel();var plan=fuel.layout();var next=fuel.processCopy();var inventory=inventoryCopy(player);
        List<ItemStack> exchange=new ArrayList<>();for(var item:inventory)exchange.add(item.copy());
        Map<BlockPos,BlockState> changes=new LinkedHashMap<>();UUID id=null;
        if(install){
            if(slot<0||slot>=exchange.size()||slot>=36&&slot!=40||fuel.tankPayload()!=null)return false;var stack=exchange.get(slot);
            if(!stack.is(CastingRegistry.TANK.get().asItem())||stack.getCount()!=1)return false;
            CompoundTag paid=new CastingReservoirV009((fuel.processHeight()-2)*200).save();
            if(stack.hasTag()&&stack.getTag().contains("CastingTankPayload")){
                if(!stack.getTag().contains("CastingTankPayload",10))return false;var cargo=stack.getTag().getCompound("CastingTankPayload");
                if(!cargo.contains("Version",3)||cargo.getInt("Version")!=1||!cargo.contains("Liquid",10))return false;
                paid=cargo.getCompound("Liquid").copy();
            }
            // Reject incompatible capacity before attachTank's legacy overflow migration can move paid liquid.
            if((paid.getInt("Capacity")!=200&&paid.getInt("Capacity")!=400)||paid.getInt("Capacity")>(fuel.processHeight()-2)*200)return false;
            try{if(!next.attachTank(paid))return false;}catch(RuntimeException invalid){return false;}
            for(int i=0;i<fuel.processHeight()-2;i++){
                var pos=fuel.tankAnchor().above(i);var old=level.getBlockState(pos);if(!old.is(Blocks.DEEPSLATE_BRICKS)&&!old.isAir())return false;
                changes.put(pos,CastingRegistry.TANK.get().defaultBlockState().setValue(CastingTankBlockV009.HALF,i==0?DoubleBlockHalf.LOWER:DoubleBlockHalf.UPPER));
            }
            stack.shrink(1);id=UUID.randomUUID();
        }else{
            if(fuel.tankId()==null||!fuel.physicalTank())return false;var paid=next.detachTank();if(paid==null)return false;
            CompoundTag cargo=new CompoundTag();cargo.putInt("Version",1);cargo.put("Liquid",paid);var stack=new ItemStack(CastingRegistry.TANK.get());stack.getOrCreateTag().put("CastingTankPayload",cargo);
            if(!putInventory(exchange.subList(0,36),stack))return false;
            for(int i=0;i<fuel.processHeight()-2;i++){
                var pos=fuel.tankAnchor().above(i);var event=new BlockEvent.BreakEvent(level,pos,level.getBlockState(pos),player);
                if(net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(event))return false;changes.put(pos,Blocks.DEEPSLATE_BRICKS.defaultBlockState());
            }
        }
        return transact(fuel,player,InteractionHand.MAIN_HAND,plan,changes,next,id,0,false,ItemStack.EMPTY,exchange);
    }
    static boolean putInventory(List<ItemStack> slots,ItemStack input){
        var remaining=input.copy();for(var stack:slots)if(!stack.isEmpty()&&ItemStack.isSameItemSameTags(stack,remaining)){
            int n=Math.min(remaining.getCount(),Math.max(0,Math.min(64,stack.getMaxStackSize())-stack.getCount()));stack.grow(n);remaining.shrink(n);if(remaining.isEmpty())return true;
        }
        for(int i=0;i<slots.size();i++)if(slots.get(i).isEmpty()){int n=Math.min(remaining.getCount(),Math.min(64,remaining.getMaxStackSize()));slots.set(i,remaining.copyWithCount(n));remaining.shrink(n);if(remaining.isEmpty())return true;}
        return false;
    }
    private CastingGrowthV009(){}
}
