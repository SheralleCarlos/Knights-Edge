package com.sheralle.knightsedge.casting;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import java.util.UUID;

/** Controller address only. A removed/replaced module cannot carry a second paid payload. */
public final class CastingModuleEntity extends BlockEntity {
    public BlockPos owner;
    public UUID assembly;
    // Missing field on historical paid casings means the original stone-brick refund.
    boolean deepslateFiller;
    private boolean fuelV009;
    public CastingModuleEntity(BlockPos pos,BlockState state){super(CastingRegistry.MODULE_ENTITY.get(),pos,state);}
    public CastingMachineEntity controller(){
        if(fuelV009)return null;
        if(level==null || owner==null || assembly==null || Math.abs((long)owner.getX()-worldPosition.getX())>2 || Math.abs((long)owner.getZ()-worldPosition.getZ())>2 || owner.getY()>worldPosition.getY() || (long)worldPosition.getY()-owner.getY()>3 || !level.hasChunkAt(owner) || !(level.getBlockEntity(owner) instanceof CastingMachineEntity machine) || !machine.multiblock() || !assembly.equals(machine.assemblyId))return null;
        var plan=CastingAssembly.plan(machine);
        if(plan==null || !(getBlockState().getBlock() instanceof CastingModuleBlock block))return null;
        var expected=plan.cells().stream().filter(c->c.role()==block.role && CastingAssembly.cell(machine,c.offset()).equals(worldPosition)).findFirst().orElse(null);
        return expected!=null && CastingAssembly.cell(machine,expected.offset()).equals(worldPosition) && getBlockState().getValue(CastingModuleBlock.FACING)==CastingAssembly.facing(expected.facing(),machine.getBlockState().getValue(CastingMachineBlock.FACING))?machine:null;
    }
    public void bind(CastingMachineEntity machine){
        fuelV009=false;
        owner=machine.getBlockPos().immutable();assembly=machine.assemblyId;setChanged();
        if(level!=null && !level.isClientSide && !level.captureBlockSnapshots){
            var state=getBlockState();
            var yaw=machine.getBlockState().getValue(CastingMachineBlock.FACING);
            if(state.getValue(CastingModuleBlock.ORIENTATION)!=yaw)level.setBlock(worldPosition,state.setValue(CastingModuleBlock.ORIENTATION,yaw),2);
            level.sendBlockUpdated(worldPosition,state,getBlockState(),2);
        }
    }
    public void unbind(){if(level!=null && !level.isClientSide)CastingStructureCacheV009.invalidate(level,worldPosition);CastingProjection.standalone(level,worldPosition);fuelV009=false;owner=null;assembly=null;setChanged();if(level!=null && !level.isClientSide && !level.captureBlockSnapshots)level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);}
    public void onLoad(){super.onLoad();CastingProjection.standalone(level,worldPosition);CastingWorldContextV009.memberChanged(level,worldPosition);if(level!=null && !level.isClientSide)level.scheduleTick(worldPosition,getBlockState().getBlock(),1);}
    public void clearKnownOrphan(){
        if(level==null || level.isClientSide || level.captureBlockSnapshots || level.restoringBlockSnapshots || owner==null || !level.hasChunkAt(owner))return;
        if(fuelV009){if(!(level.getBlockEntity(owner) instanceof CastingFuelEntityV009 fuel) || !assembly.equals(fuel.assemblyId()) || !fuel.ownsAddress(this))unbind();return;}
        if(!level.getBlockState(owner).is(CastingRegistry.FURNACE.get()))unbind();
        else if(level.getBlockEntity(owner) instanceof CastingMachineEntity machine && (!machine.multiblock() || !assembly.equals(machine.assemblyId)))unbind();
    }
    protected void saveAdditional(CompoundTag tag){super.saveAdditional(tag);if(fuelV009)tag.putBoolean("FuelOwnerV009",true);if(getBlockState().is(CastingRegistry.CASING.get()))tag.putBoolean("FillerDeepslateV006",deepslateFiller);if(owner!=null && assembly!=null){tag.putLong("Controller",owner.asLong());tag.putUUID("Assembly",assembly);}}
    public void load(CompoundTag tag){super.load(tag);fuelV009=tag.getBoolean("FuelOwnerV009");deepslateFiller=tag.getBoolean("FillerDeepslateV006");owner=tag.contains("Controller",4)?BlockPos.of(tag.getLong("Controller")):null;assembly=tag.hasUUID("Assembly")?tag.getUUID("Assembly"):null;if(owner==null || assembly==null){owner=null;assembly=null;fuelV009=false;}CastingWorldContextV009.memberChanged(level,worldPosition);}
    public boolean v009() { return fuelV009; }
    public CastingFuelEntityV009 fuelController() {
        if (!fuelV009 || level == null || owner == null || assembly == null
            || Math.abs((long)owner.getX() - worldPosition.getX()) > 2 || Math.abs((long)owner.getZ() - worldPosition.getZ()) > 2
            || owner.getY() > worldPosition.getY() || (long)worldPosition.getY() - owner.getY() > 3 || !level.hasChunkAt(owner)
            || !(level.getBlockEntity(owner) instanceof CastingFuelEntityV009 fuel) || !assembly.equals(fuel.assemblyId())
            || !fuel.ownsAddress(this)) return null;
        return fuel;
    }
    public boolean canBindV009(CastingFuelEntityV009 fuel) {
        if (getBlockState().hasProperty(CastingHollow.HOLLOW) && getBlockState().getValue(CastingHollow.HOLLOW)) return false;
        if (owner == null && assembly == null) return true;
        if (owner == null || assembly == null || level == null || !level.hasChunkAt(owner)) return false;
        if (owner.equals(fuel.getBlockPos()) && fuelV009 && assembly.equals(fuel.assemblyId())) return true;
        var old = level.getBlockEntity(owner);
        if (old instanceof CastingFuelEntityV009 existing) return !assembly.equals(existing.assemblyId());
        if (old instanceof CastingMachineEntity existing) return !assembly.equals(existing.assemblyId);
        return true;
    }
    public void bindV009(CastingFuelEntityV009 fuel) {
        if (fuelV009 && fuel.getBlockPos().equals(owner) && fuel.assemblyId().equals(assembly)) return;
        fuelV009 = true; owner = fuel.getBlockPos().immutable(); assembly = fuel.assemblyId(); setChanged();
        if (level != null && !level.isClientSide && !level.captureBlockSnapshots)
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }
    public CompoundTag getUpdateTag(){return saveWithoutMetadata();}
    public net.minecraft.network.protocol.Packet<net.minecraft.network.protocol.game.ClientGamePacketListener> getUpdatePacket(){return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);}
    public void onDataPacket(net.minecraft.network.Connection connection,net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket packet){if(packet.getTag()!=null)load(packet.getTag());}
}
