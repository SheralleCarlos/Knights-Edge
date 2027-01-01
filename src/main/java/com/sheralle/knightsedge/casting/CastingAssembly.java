package com.sheralle.knightsedge.casting;

import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.common.util.BlockSnapshot;
import java.util.*;

/** Real blocks only; no oversized root collider or fluid/brick reservations are manufactured. */
public final class CastingAssembly {
    public static CastingAssemblyLayout.Plan plan(CastingMachineEntity machine){return CastingHollow.is(machine)?CastingHollow.plan(machine.assemblyHeight,machine.getLevel()!=null && machine.getLevel().isClientSide):CastingAssemblyLayout.plan(machine.assemblyHeight,machine.getLevel()!=null && machine.getLevel().isClientSide);}
    public static BlockPos cell(CastingMachineEntity machine,BlockPos canonical){
        Direction front=machine.getBlockState().getValue(CastingMachineBlock.FACING);
        int x=canonical.getX(),z=canonical.getZ();
        return machine.getBlockPos().offset(switch(front){case EAST->-z;case SOUTH->-x;case WEST->z;default->x;},canonical.getY(),switch(front){case EAST->x;case SOUTH->-z;case WEST->-x;default->z;});
    }
    public static Direction facing(Direction canonical,Direction front){
        if(!canonical.getAxis().isHorizontal())return canonical;
        for(int i=0;i<CastingPorts.yaw(front)/90;i++)canonical=canonical.getClockWise();
        return canonical;
    }
    private static Block block(CastingAssemblyLayout.Role role){return role==null || role==CastingAssemblyLayout.Role.OUTLET?Blocks.DEEPSLATE_BRICKS:role==CastingAssemblyLayout.Role.CONTROLLER?CastingRegistry.FURNACE.get():CastingRegistry.MODULES.get(role).get();}
    public static AABB bounds(CastingMachineEntity machine,CastingAssemblyLayout.Plan plan){
        BlockPos a=cell(machine,new BlockPos(plan.minX(),0,plan.minZ())),b=cell(machine,new BlockPos(plan.minX()+2,plan.height()-1,plan.minZ()+2));
        return new AABB(Math.min(a.getX(),b.getX()),machine.getBlockPos().getY(),Math.min(a.getZ(),b.getZ()),Math.max(a.getX(),b.getX())+1,machine.getBlockPos().getY()+plan.height(),Math.max(a.getZ(),b.getZ())+1);
    }
    private static int boundsReason(Level level,AABB bounds){
        var border=level.getWorldBorder();
        return bounds.minY<level.getMinBuildHeight() || bounds.maxY>level.getMaxBuildHeight() || bounds.minX<border.getMinX() || bounds.maxX>border.getMaxX() || bounds.minZ<border.getMinZ() || bounds.maxZ>border.getMaxZ()?CastingFootprint.BOUNDARY:CastingFootprint.READY;
    }
    public static int readiness(CastingMachineEntity machine,boolean allowUnbound){
        return readiness(machine,plan(machine),allowUnbound);
    }
    private static int readiness(CastingMachineEntity machine,CastingAssemblyLayout.Plan plan,boolean allowUnbound){
        Level level=machine.getLevel();
        if(level==null)return CastingFootprint.UNLOADED;
        if(plan==null)return CastingFootprint.LEGACY;
        int bounded=boundsReason(level,bounds(machine,plan));if(bounded!=CastingFootprint.READY)return bounded;
        Direction front=machine.getBlockState().getValue(CastingMachineBlock.FACING);
        for(var expected:plan.cells()){
            BlockPos pos=cell(machine,expected.offset());if(!level.isInWorldBounds(pos))return CastingFootprint.BOUNDARY;if(!level.hasChunkAt(pos))return CastingFootprint.UNLOADED;
            BlockState state=level.getBlockState(pos);
            if(expected.role()==CastingAssemblyLayout.Role.OUTLET){
                if(!state.is(Blocks.DEEPSLATE_BRICKS))return CastingFootprint.INCOMPLETE;
                continue;
            }
            if(CastingHollow.is(machine)){
                if(!CastingHollow.matches(machine,expected,state,allowUnbound))return CastingFootprint.INCOMPLETE;
                if(!allowUnbound && (!state.hasProperty(CastingHollow.HOLLOW) || !state.getValue(CastingHollow.HOLLOW) || state.getValue(CastingHollow.CELL)!=CastingHollow.index(expected.offset()) || state.getValue(CastingHollow.HEIGHT)!=plan.height()))return CastingFootprint.CONFLICT;
            }else if(!state.is(block(expected.role())) && !(expected.role()==null && machine.footprintAuthorized && state.is(Blocks.STONE_BRICKS)))return CastingFootprint.INCOMPLETE;
            if(expected.role()==null){
                if(CastingHollow.is(machine) && state.is(CastingRegistry.CASING.get())){
                    if(!(level.getBlockEntity(pos) instanceof CastingModuleEntity casing))return CastingFootprint.CONFLICT;
                    if(casing.owner==null && casing.assembly==null){if(!allowUnbound)return CastingFootprint.CONFLICT;}
                    else if(!machine.getBlockPos().equals(casing.owner) || !machine.assemblyId.equals(casing.assembly))return CastingFootprint.CONFLICT;
                    if(!allowUnbound && (state.getValue(CastingModuleBlock.ORIENTATION)!=front || state.getValue(CastingModuleBlock.FACING)!=front))return CastingFootprint.CONFLICT;
                }
                continue;
            }
            if(state.getValue(expected.role()==CastingAssemblyLayout.Role.CONTROLLER?CastingMachineBlock.FACING:CastingModuleBlock.FACING)!=facing(expected.facing(),front))return CastingFootprint.CONFLICT;
            if(CastingHollow.is(machine) && !allowUnbound && expected.role()!=CastingAssemblyLayout.Role.CONTROLLER && state.getValue(CastingModuleBlock.ORIENTATION)!=front)return CastingFootprint.CONFLICT;
            if(expected.role()==CastingAssemblyLayout.Role.CONTROLLER){
                if(state.getValue(CastingMachineBlock.LEGACY) || state.getValue(CastingMachineBlock.HALF)!=net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER || level.getBlockEntity(pos)!=machine)return CastingFootprint.CONFLICT;
            }else{
                if(!(level.getBlockEntity(pos) instanceof CastingModuleEntity module))return CastingFootprint.INCOMPLETE;
                if(module.owner==null && module.assembly==null && allowUnbound)continue;
                if(!machine.getBlockPos().equals(module.owner) || !machine.assemblyId.equals(module.assembly))return CastingFootprint.CONFLICT;
            }
        }
        return conflict(machine,plan);
    }
    static int conflict(CastingMachineEntity machine,CastingAssemblyLayout.Plan plan){
        Level level=machine.getLevel();AABB bounds=bounds(machine,plan);
        // Fixed bounded search: every possible3x3 controller origin intersecting this footprint.
        BlockPos root=machine.getBlockPos();
        for(int x=-4;x<=4;x++)for(int z=-4;z<=4;z++)for(int y=-3;y<=3;y++){
            BlockPos pos=root.offset(x,y,z);if(!level.hasChunkAt(pos))return CastingFootprint.UNLOADED;
            if(pos.equals(root) || !(level.getBlockEntity(pos) instanceof CastingMachineEntity other) || other.kind!=CastingRegistry.Kind.FURNACE || !other.multiblock())continue;
            var otherPlan=plan(other);
            if(otherPlan!=null && bounds.intersects(bounds(other,otherPlan)))return CastingFootprint.CONFLICT;
        }
        return CastingFootprint.READY;
    }
    public static boolean form(CastingMachineEntity machine,ServerPlayer player){
        if(machine.getLevel()==null || machine.getLevel().isClientSide || machine.getLevel().captureBlockSnapshots || machine.getLevel().restoringBlockSnapshots || !machine.multiblock() || readiness(machine,true)!=CastingFootprint.READY)return false;
        if(CastingHollow.is(machine))return CastingHollow.form(machine,player);
        var plan=plan(machine);
        for(var expected:plan.cells()){
            BlockPos pos=cell(machine,expected.offset());
            if(!permitted(machine.getLevel(),player,pos,Direction.UP,ItemStack.EMPTY))return false;
        }
        for(var expected:plan.cells())if(expected.role()!=null && expected.role()!=CastingAssemblyLayout.Role.OUTLET && expected.role()!=CastingAssemblyLayout.Role.CONTROLLER)((CastingModuleEntity)machine.getLevel().getBlockEntity(cell(machine,expected.offset()))).bind(machine);
        machine.footprintAuthorized=true;machine.footprintReason=CastingFootprint.READY;return true;
    }
    public static BlockPos outlet(CastingMachineEntity machine){
        var plan=plan(machine);return plan==null?null:cell(machine,plan.outlet());
    }
    public static boolean frontFuelReady(CastingMachineEntity machine,BlockPos picked){
        Level level=machine.getLevel();
        if(level==null || !machine.multiblock() || !machine.footprintReady())return false;
        var access=CastingHollow.is(machine)?CastingHollow.frontAccess(level.isClientSide):CastingAssemblyLayout.frontAccess(level.isClientSide);
        if(access==null || !cell(machine,access.module()).equals(picked) || !cell(machine,access.target()).equals(machine.getBlockPos()))return false;
        for(var opening:access.chain()){
            BlockPos pos=cell(machine,opening.cell());if(!level.hasChunkAt(pos))return false;
            if(opening.cell().equals(access.target())){if(level.getBlockEntity(pos)!=machine)return false;}
            else if(!(level.getBlockEntity(pos) instanceof CastingModuleEntity module) || module.controller()!=machine)return false;
        }
        return true;
    }
    public static boolean repairBindings(CastingMachineEntity machine){
        Level level=machine.getLevel();
        // Complete native structure establishes address-only ownership after placement capture
        // ends. This does not authorize/enable heat or provide an unbound interaction fallback.
        if(level==null || level.isClientSide || level.captureBlockSnapshots || level.restoringBlockSnapshots || readiness(machine,true)!=CastingFootprint.READY)return false;
        boolean changed=false;
        for(var c:plan(machine).cells())if(c.role()!=CastingAssemblyLayout.Role.CONTROLLER && c.role()!=CastingAssemblyLayout.Role.OUTLET && (c.role()!=null || level.getBlockState(cell(machine,c.offset())).is(CastingRegistry.CASING.get()))){
            var module=(CastingModuleEntity)level.getBlockEntity(cell(machine,c.offset()));
            if(module.owner==null && module.assembly==null){module.bind(machine);changed=true;}
        }
        if(changed)machine.changed(true);
        return changed;
    }
    public static void detach(CastingMachineEntity machine){
        Level level=machine.getLevel();var plan=plan(machine);
        if(level==null || level.isClientSide || level.captureBlockSnapshots || level.restoringBlockSnapshots || CastingHollow.busy(level,machine.getBlockPos()) || plan==null)return;
        CastingProjection.refresh(machine,false,machine.getBlockPos());
        for(var c:plan.cells())if((c.role()!=null || CastingHollow.is(machine)) && c.role()!=CastingAssemblyLayout.Role.CONTROLLER){
            BlockPos pos=cell(machine,c.offset());
            if(level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof CastingModuleEntity module && machine.getBlockPos().equals(module.owner) && machine.assemblyId.equals(module.assembly))module.unbind();
        }
    }
    public static Direction outletFacing(CastingMachineEntity machine){
        var plan=plan(machine);
        if(plan==null)return Direction.NORTH;
        return facing(plan.cells().stream().filter(c->c.role()==CastingAssemblyLayout.Role.OUTLET).findFirst().orElseThrow().facing(),machine.getBlockState().getValue(CastingMachineBlock.FACING));
    }
    public static CastingMachineEntity controllerAtTop(Level level,BlockPos clicked){
        for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)for(int h=2;h<=4;h++){
            BlockPos root=clicked.offset(x,1-h,z);
            if(!level.hasChunkAt(root) || !(level.getBlockEntity(root) instanceof CastingMachineEntity machine) || !machine.multiblock() || machine.assemblyHeight!=h)continue;
            var plan=plan(machine);if(plan==null)continue;
            for(var c:plan.cells())if(c.offset().getY()==h-1 && cell(machine,c.offset()).equals(clicked))return machine;
        }
        return null;
    }
    private static boolean permitted(Level level,ServerPlayer player,BlockPos pos,Direction face,ItemStack held){
        return level.hasChunkAt(pos) && !level.isOutsideBuildHeight(pos) && player.mayBuild() && level.mayInteract(player,pos) && player.mayUseItemAt(pos,face,held);
    }
    private static boolean clearReplacementSpace(Level level,BlockPos pos){
        AABB bounds=new AABB(pos);
        for(var shape:level.getEntityCollisions(null,bounds))if(!shape.isEmpty())return false;
        // The queried cell's owned block was validated by the current/next plan. Ignore
        // only that origin, not colliding neighbors or entities, before and after capture.
        var blocks=new BlockCollisions<BlockPos>(level,null,bounds,false,(origin,shape)->origin.immutable());
        while(blocks.hasNext())if(!pos.equals(blocks.next()))return false;
        return true;
    }
    public static boolean canExtend(CastingMachineEntity machine,ServerPlayer player,InteractionHand hand,BlockPos clicked){return extend(machine,player,hand,clicked,true);}
    public static boolean extend(CastingMachineEntity machine,ServerPlayer player,InteractionHand hand,BlockPos clicked){return extend(machine,player,hand,clicked,false);}
    private static boolean extend(CastingMachineEntity machine,ServerPlayer player,InteractionHand hand,BlockPos clicked,boolean preview){
        Level level=machine.getLevel();ItemStack held=player.getItemInHand(hand);
        if(level==null || level.isClientSide || level.captureBlockSnapshots || level.restoringBlockSnapshots || !machine.multiblock() || machine.invalid || machine.assemblyHeight>=4 || !machine.stillValid(player) || !held.is(Blocks.DEEPSLATE_BRICKS.asItem()) || !player.isCreative() && held.getCount()<9 || controllerAtTop(level,clicked)!=machine || readiness(machine,false)!=CastingFootprint.READY)return false;
        if(CastingHollow.is(machine))return preview?CastingHollow.canExtend(machine,player,hand):CastingHollow.extend(machine,player,hand);
        var next=CastingAssemblyLayout.plan(machine.assemblyHeight+1);
        if(next==null || boundsReason(level,bounds(machine,next))!=CastingFootprint.READY || conflict(machine,next)!=CastingFootprint.READY)return false;
        Map<BlockPos,BlockState> states=new LinkedHashMap<>();Map<BlockPos,CompoundTag> beforeEntities=new LinkedHashMap<>();
        Direction front=machine.getBlockState().getValue(CastingMachineBlock.FACING);
        for(var c:next.cells()){
            BlockPos pos=cell(machine,c.offset());
            if(!permitted(level,player,pos,Direction.UP,held))return false;
            BlockState current=level.getBlockState(pos);
            if(c.offset().getY()==machine.assemblyHeight && !current.isAir())return false;
            BlockState desired=c.role()==null && c.offset().getY()<machine.assemblyHeight && (current.is(Blocks.STONE_BRICKS) || current.is(Blocks.DEEPSLATE_BRICKS))?current:block(c.role()).defaultBlockState();
            if(c.role()!=null && c.role()!=CastingAssemblyLayout.Role.OUTLET)desired=desired.setValue(c.role()==CastingAssemblyLayout.Role.CONTROLLER?CastingMachineBlock.FACING:CastingModuleBlock.FACING,facing(c.facing(),front));
            if(c.role()!=null && c.role()!=CastingAssemblyLayout.Role.OUTLET && c.role()!=CastingAssemblyLayout.Role.CONTROLLER)desired=desired.setValue(CastingModuleBlock.ORIENTATION,front);
            if(c.role()==CastingAssemblyLayout.Role.CONTROLLER)desired=desired.setValue(CastingMachineBlock.LEGACY,false);
            if(!current.equals(desired)){
                if(!clearReplacementSpace(level,pos))return false;
                states.put(pos,desired);
                BlockEntity entity=level.getBlockEntity(pos);if(entity!=null)beforeEntities.put(pos,entity.saveWithoutMetadata());
            }
        }
        if(preview)return true;
        ItemStack beforeHand=held.copy();List<BlockSnapshot> snapshots=new ArrayList<>();boolean accepted=false;
        int captureStart=level.capturedBlockSnapshots.size();int beforeRevision=machine.revision;boolean creative=player.isCreative();
        try{
            level.captureBlockSnapshots=true;
            for(var change:states.entrySet())if(!level.setBlock(change.getKey(),change.getValue(),3))return false;
            snapshots.addAll(level.capturedBlockSnapshots.subList(captureStart,level.capturedBlockSnapshots.size()));
            level.captureBlockSnapshots=false;
            if(snapshots.isEmpty() || ForgeEventFactory.onMultiBlockPlace(player,List.copyOf(snapshots),Direction.UP) || machine.revision!=beforeRevision || player.isCreative()!=creative || !ItemStack.matches(player.getItemInHand(hand),beforeHand))return false;
            for(var change:states.entrySet())if(!level.getBlockState(change.getKey()).equals(change.getValue()))return false;
            if(readiness(machine,next,true)!=CastingFootprint.READY)return false;
            for(var c:next.cells()){
                BlockPos pos=cell(machine,c.offset());
                if(!permitted(level,player,pos,Direction.UP,held) || states.containsKey(pos) && !clearReplacementSpace(level,pos))return false;
            }
            for(var c:next.cells())if(c.role()!=null && c.role()!=CastingAssemblyLayout.Role.OUTLET && c.role()!=CastingAssemblyLayout.Role.CONTROLLER){if(!(level.getBlockEntity(cell(machine,c.offset())) instanceof CastingModuleEntity module))return false;module.bind(machine);}
            if(!player.isCreative())held.shrink(9);
            machine.assemblyHeight++;machine.footprintAuthorized=true;machine.footprintReason=CastingFootprint.READY;machine.changed(true);accepted=true;
            for(BlockSnapshot snapshot:snapshots){BlockPos pos=snapshot.getPos();level.sendBlockUpdated(pos,snapshot.getReplacedBlock(),level.getBlockState(pos),3);level.updateNeighborsAt(pos,level.getBlockState(pos).getBlock());}
            return true;
        }finally{
            if(snapshots.isEmpty())snapshots.addAll(level.capturedBlockSnapshots.subList(captureStart,level.capturedBlockSnapshots.size()));
            level.captureBlockSnapshots=false;level.capturedBlockSnapshots.subList(captureStart,level.capturedBlockSnapshots.size()).clear();
            if(!accepted){
                level.restoringBlockSnapshots=true;
                try{for(int i=snapshots.size()-1;i>=0;i--)snapshots.get(i).restore(true,false);for(var saved:beforeEntities.entrySet()){BlockEntity entity=level.getBlockEntity(saved.getKey());if(entity!=null)entity.load(saved.getValue());}}
                finally{level.restoringBlockSnapshots=false;}
            }
        }
    }
    private CastingAssembly(){}
}
