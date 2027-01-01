package com.sheralle.knightsedge.casting;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/** Installed parts are addresses only. Detached/standalone cargo has one local entitlement. */
public final class CastingTankEntityV009 extends BlockEntity {
    private BlockPos owner, anchor;
    private UUID assembly, tankId=UUID.randomUUID();
    private CastingReservoirV009 cargo=new CastingReservoirV009(200);
    private CompoundTag detachedVacuumGas=new CastingGasState().save();
    private CompoundTag quarantine, clientVisual, pendingVisual;
    private static final int VISUAL_MEMORY_LIMIT=2048;
    private boolean suppressed, removing;

    public CastingTankEntityV009(BlockPos pos,BlockState state) { super(CastingRegistry.TANK_ENTITY.get(),pos,state); anchor=pos.immutable(); }
    public UUID tankId() { return tankId; }
    public boolean projectionOwner(CastingFuelEntityV009 fuel) {
        if(level==null || !level.isClientSide)return fuel()==fuel;
        return clientVisual!=null && !clientVisual.getBoolean("Invalid")
            && clientVisual.contains("Owner",4) && clientVisual.getLong("Owner")==fuel.getBlockPos().asLong()
            && clientVisual.hasUUID("Assembly") && clientVisual.getUUID("Assembly").equals(fuel.assemblyId())
            && clientVisual.getUUID("TankId").equals(fuel.tankId())
            && clientVisual.getLong("Anchor")==fuel.tankAnchor().asLong();
    }
    public CastingFuelEntityV009 fuel() {
        if (owner==null || assembly==null || level==null || !level.hasChunkAt(owner)
            || Math.abs((long)owner.getX()-worldPosition.getX())>2 || Math.abs((long)owner.getZ()-worldPosition.getZ())>2
            || (long)worldPosition.getY()-owner.getY()<2 || (long)worldPosition.getY()-owner.getY()>3
            || !(level.getBlockEntity(owner) instanceof CastingFuelEntityV009 fuel)
            || !assembly.equals(fuel.assemblyId()) || !tankId.equals(fuel.tankId())) return null;
        return fuel;
    }
    public boolean compatible(CastingFuelEntityV009 fuel,BlockPos expectedAnchor) {
        if (quarantine!=null || !anchor.equals(expectedAnchor) || !tankId.equals(fuel.tankId())
            || cargo.snapshot().amount()!=0 || getBlockState().getValue(CastingTankBlockV009.HALF)
                !=(worldPosition.equals(anchor)?DoubleBlockHalf.LOWER:DoubleBlockHalf.UPPER)) return false;
        if (owner==null && assembly==null) return true;
        return owner!=null && owner.equals(fuel.getBlockPos()) && assembly!=null && assembly.equals(fuel.assemblyId());
    }
    public void bind(CastingFuelEntityV009 fuel,BlockPos primary,UUID id) {
        if(owner!=null && owner.equals(fuel.getBlockPos()) && assembly!=null && assembly.equals(fuel.assemblyId())
            && anchor.equals(primary) && tankId.equals(id) && quarantine==null)return;
        owner=fuel.getBlockPos().immutable(); assembly=fuel.assemblyId(); anchor=primary.immutable(); tankId=id;
        cargo=new CastingReservoirV009((fuel.processHeight()-2)*200); quarantine=null; suppressed=false;
        setChanged(); if (level!=null && !level.isClientSide && !level.captureBlockSnapshots)
            level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);
    }
    public void clearOwner(CastingFuelEntityV009 fuel) {
        if (owner!=null && owner.equals(fuel.getBlockPos()) && assembly!=null && assembly.equals(fuel.assemblyId())) {
            owner=null; assembly=null; cargo=new CastingReservoirV009(Math.max(200,(fuel.processHeight()-2)*200)); setChanged();
            if(level!=null && !level.isClientSide && !level.captureBlockSnapshots)level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);
        }
    }
    public boolean canDetach() {
        if (owner==null) return true;
        CastingFuelEntityV009 fuel=fuel(); return fuel!=null && !fuel.transactionActive();
    }
    private CastingTankEntityV009 primary() {
        return level!=null && level.hasChunkAt(anchor) && level.getBlockEntity(anchor) instanceof CastingTankEntityV009 tank
            && tank.tankId.equals(tankId)?tank:null;
    }
    public void removing() {
        if (level==null || level.isClientSide || removing || suppressed || level.captureBlockSnapshots || level.restoringBlockSnapshots) return;
        removing=true;
        CastingFuelEntityV009 fuel=fuel();
        if (fuel!=null && fuel.transactionActive()) { removing=false; return; }
        CompoundTag paid=fuel==null?null:fuel.detachTank(tankId);
        if (paid!=null) {
            cargo=new CastingReservoirV009(paid.getInt("Capacity"));cargo.load(paid);detachedVacuumGas=paid.getCompound("VacuumGas").copy();owner=null;assembly=null;
        } else if (owner==null) {
            CastingTankEntityV009 primary=primary();
            if (primary!=null && primary!=this) {
                cargo=new CastingReservoirV009(primary.cargo.snapshot().capacity());cargo.load(primary.cargo.save());
                detachedVacuumGas=primary.detachedVacuumGas.copy();
                quarantine=primary.quarantine==null?null:primary.quarantine.copy();
            }
        }
        // Unknown/unloaded owners retain paid storage in the fuel; never invent a local refund.
        if (owner!=null) { CastingStructureCacheV009.invalidate(level,worldPosition); return; }
        for (BlockPos pos:new BlockPos[]{anchor,anchor.above()}) if (!pos.equals(worldPosition) && level.hasChunkAt(pos)
            && level.getBlockEntity(pos) instanceof CastingTankEntityV009 other && tankId.equals(other.tankId)) {
            other.suppressed=true;level.removeBlock(pos,false);
        }
        CastingStructureCacheV009.invalidate(level,worldPosition);
    }
    public CompoundTag cargoSnapshot() {
        if (quarantine!=null) { CompoundTag tag=new CompoundTag();tag.put("QuarantinedPayload",quarantine.copy());return tag; }
        CastingFuelEntityV009 fuel=fuel();
        if(fuel!=null && fuel.transactionActive())return null;
        if(owner==null && !worldPosition.equals(anchor) && !removing){
            CastingTankEntityV009 primary=primary();if(primary!=null)return primary.cargoSnapshot();
        }
        CompoundTag liquid=fuel==null?cargo.save():fuel.tankPayload();
        if(fuel==null)liquid.put("VacuumGas",detachedVacuumGas.copy());
        if (liquid==null || owner!=null && fuel==null) return null;
        CompoundTag tag=new CompoundTag();tag.putInt("Version",1);tag.put("Liquid",liquid);return tag;
    }
    public void loadCargo(CompoundTag tag) {
        owner=null;assembly=null;anchor=worldPosition.immutable();tankId=UUID.randomUUID();
        cargo=new CastingReservoirV009(200);quarantine=null;detachedVacuumGas=new CastingGasState().save();
        if (tag.contains("QuarantinedPayload",10)) { quarantine=tag.getCompound("QuarantinedPayload").copy();return; }
        try {
            if (!tag.contains("Version",3) || tag.getInt("Version")!=1 || !tag.contains("Liquid",10)) throw new IllegalArgumentException("Invalid tank cargo");
            var raw=tag.getCompound("Liquid");CastingReservoirV009 checked=new CastingReservoirV009(raw.getInt("Capacity"));checked.load(raw);
            if (checked.snapshot().capacity()!=200 && checked.snapshot().capacity()!=400) throw new IllegalArgumentException("Invalid tank capacity");
            CastingGasState checkedGas=new CastingGasState();
            if(raw.contains("VacuumGas")){
                if(!raw.contains("VacuumGas",10))throw new IllegalArgumentException("Tank gas payload type");
                checkedGas.load(raw.getCompound("VacuumGas"));
            }
            cargo=checked;detachedVacuumGas=checkedGas.save();
        } catch (RuntimeException invalid) { quarantine=tag.copy(); }
    }
    public ItemStack dropSnapshot() {
        if (suppressed) return ItemStack.EMPTY;
        CompoundTag payload=cargoSnapshot();if(payload==null)return ItemStack.EMPTY;
        ItemStack item=new ItemStack(CastingRegistry.TANK.get());item.getOrCreateTag().put("CastingTankPayload",payload);return item;
    }
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);tag.putInt("TankStorageVersion",1);tag.putLong("Anchor",anchor.asLong());tag.putUUID("TankId",tankId);
        if (owner!=null && assembly!=null) { tag.putLong("Owner",owner.asLong());tag.putUUID("Assembly",assembly); }
        else { CompoundTag local=cargoSnapshot();if(local!=null)tag.put("Cargo",local); }
    }
    public void load(CompoundTag tag) {
        // Network projections are never interpreted as persisted paid cargo, including before setLevel.
        if((level==null || level.isClientSide) && tag.contains("TankVisualVersion")
            && !tag.contains("TankStorageVersion")) {handleUpdateTag(tag);return;}
        pendingVisual=null;
        if(level!=null)CastingWorldContextV009.invalidate(level,worldPosition);
        super.load(tag);if(level!=null && level.isClientSide)return;
        suppressed=removing=false;
        if (!tag.contains("TankStorageVersion",3) || tag.getInt("TankStorageVersion")!=1
            || !tag.contains("Anchor",4) || !tag.hasUUID("TankId")) { loadCargo(tag);return; }
        anchor=BlockPos.of(tag.getLong("Anchor"));tankId=tag.getUUID("TankId");
        owner=tag.contains("Owner",4)?BlockPos.of(tag.getLong("Owner")):null;assembly=tag.hasUUID("Assembly")?tag.getUUID("Assembly"):null;
        cargo=new CastingReservoirV009(200);quarantine=null;
        if(owner==null || assembly==null) {
            BlockPos savedAnchor=anchor;UUID savedId=tankId;loadCargo(tag.getCompound("Cargo"));anchor=savedAnchor;tankId=savedId;
        }
    }
    public CompoundTag getUpdateTag() {
        CompoundTag tag=new CompoundTag();tag.putInt("TankVisualVersion",1);tag.putLong("Position",worldPosition.asLong());tag.putLong("Anchor",anchor.asLong());tag.putUUID("TankId",tankId);
        if(owner!=null){tag.putLong("Owner",owner.asLong());if(assembly!=null)tag.putUUID("Assembly",assembly);}
        tag.putBoolean("Invalid",quarantine!=null);
        tag.putLong("VisualTick",level==null?0:level.getGameTime());
        if(owner==null && worldPosition.equals(anchor) && quarantine==null) {
            var local=cargo.snapshot();tag.putInt("DisplayAmount",local.amount());tag.putInt("DisplayCapacity",local.capacity());
            tag.putInt("DisplayPhase",local.phase().ordinal());tag.putInt("DisplayRemelt",local.remeltTicks());
            tag.putString("DisplayContent",local.identity()==null?"":local.identity().content().toString());
        }
        return tag;
    }
    /** Bounded readonly decoder, independent of Level/registries/paid storage. sizeInBytes is memory, not wire bytes. */
    static CompoundTag checkedVisual(CompoundTag tag,BlockPos position) {
        if(tag==null || tag.sizeInBytes()>VISUAL_MEMORY_LIMIT || !tag.contains("TankVisualVersion",3)
            || tag.getInt("TankVisualVersion")!=1 || !tag.contains("Position",4) || tag.getLong("Position")!=position.asLong()
            || !tag.contains("Anchor",4) || !tag.hasUUID("TankId")
            || !tag.contains("Invalid",1) || !tag.contains("VisualTick",4))return null;
        BlockPos anchor=BlockPos.of(tag.getLong("Anchor"));
        if(anchor.getX()!=position.getX() || anchor.getZ()!=position.getZ()
            || (long)position.getY()-anchor.getY()<0 || (long)position.getY()-anchor.getY()>1)return null;
        if(tag.contains("Owner") || tag.contains("Assembly")){
            if(!tag.contains("Owner",4) || !tag.hasUUID("Assembly"))return null;
            BlockPos owner=BlockPos.of(tag.getLong("Owner"));
            if(Math.abs((long)owner.getX()-position.getX())>2 || Math.abs((long)owner.getZ()-position.getZ())>2
                || (long)position.getY()-owner.getY()<2 || (long)position.getY()-owner.getY()>3
                || tag.contains("DisplayAmount"))return null;
        }
        boolean display=tag.contains("DisplayAmount") || tag.contains("DisplayCapacity") || tag.contains("DisplayPhase")
            || tag.contains("DisplayRemelt") || tag.contains("DisplayContent");
        if(display && !tag.contains("DisplayAmount"))return null;
        if(tag.contains("DisplayAmount")) {
            if(!tag.contains("DisplayAmount",3) || !tag.contains("DisplayCapacity",3) || !tag.contains("DisplayPhase",3)
                || !tag.contains("DisplayRemelt",3) || !tag.contains("DisplayContent",8) || !tag.contains("VisualTick",4)
                || tag.getInt("DisplayAmount")<0 || tag.getInt("DisplayAmount")>tag.getInt("DisplayCapacity")
                || tag.getInt("DisplayCapacity")!=200 && tag.getInt("DisplayCapacity")!=400
                || tag.getInt("DisplayPhase")<0 || tag.getInt("DisplayPhase")>1 || tag.getInt("DisplayRemelt")<0 || tag.getInt("DisplayRemelt")>100
                || tag.getString("DisplayContent").length()>256
                || tag.getInt("DisplayAmount")>0 && CastingVisualState.material(tag.getString("DisplayContent"))==0)return null;
        }
        CompoundTag result=new CompoundTag();
        for(String key:new String[]{"TankVisualVersion","Position","Anchor","TankId","Invalid","VisualTick","Owner","Assembly",
            "DisplayAmount","DisplayCapacity","DisplayPhase","DisplayRemelt","DisplayContent"})
            if(tag.contains(key))result.put(key,tag.get(key).copy());
        return result;
    }
    public void handleUpdateTag(CompoundTag tag) {
        if(level!=null && !level.isClientSide)return;
        CompoundTag checked=checkedVisual(tag,worldPosition);if(checked==null)return;
        long tick=checked.getLong("VisualTick");
        if(clientVisual!=null && tick<clientVisual.getLong("VisualTick")
            || pendingVisual!=null && tick<pendingVisual.getLong("VisualTick"))return;
        if(level==null){pendingVisual=checked;return;}
        pendingVisual=null;clientVisual=checked;
        CastingWorldContextV009.memberChanged(level,worldPosition);
    }
    public void onLoad() {
        super.onLoad();
        if(level==null)return;
        CompoundTag deferred=pendingVisual;pendingVisual=null;
        if(level!=null && level.isClientSide){
            if(deferred!=null)handleUpdateTag(deferred);
            else if(clientVisual!=null)CastingWorldContextV009.memberChanged(level,worldPosition);
        }else if(deferred!=null)quarantine=deferred;
    }
    public void setRemoved(){pendingVisual=null;clientVisual=null;super.setRemoved();}
    public CompoundTag visual() { return clientVisual==null?new CompoundTag():clientVisual.copy(); }
    public Packet<ClientGamePacketListener> getUpdatePacket(){return ClientboundBlockEntityDataPacket.create(this);}
    public void onDataPacket(Connection connection,ClientboundBlockEntityDataPacket packet){if(packet.getTag()!=null)handleUpdateTag(packet.getTag());}
}
