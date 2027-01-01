package com.sheralle.knightsedge.casting;

import com.sheralle.knightsedge.registry.ModSounds;
import com.sheralle.knightsedge.util.ActionSoundGate;
import com.sheralle.knightsedge.util.ActionSoundGate.Action;
import java.util.UUID;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Mechanical-only cargo. All paid inventory remains in the existing fuel owner. */
public final class CastingValveModuleEntityV035 extends BlockEntity {
    private BlockPos owner;
    private UUID assembly;
    private CastingValveControlV032 control=CastingValveControlV032.load(null,false);
    private CompoundTag quarantine;
    private long lastUse=Long.MIN_VALUE,sequence;
    private boolean detaching;
    private record PoseWindow(int step,long since,long until){}
    private final java.util.ArrayDeque<PoseWindow> poses=new java.util.ArrayDeque<>();
    private long poseSince=Long.MIN_VALUE;
    private int publishedPose=0;
    java.util.Set<Integer> publishedSteps(long tick){
        java.util.Set<Integer> steps=new java.util.LinkedHashSet<>();steps.add(getBlockState().getValue(CastingValveModuleBlockV035.POSE)-1);
        for(var p:poses)if(p.until()>=tick-4)steps.add(p.step());return java.util.Set.copyOf(steps);
    }
    private void publishPose(){
        if(level==null || level.isClientSide || level.captureBlockSnapshots || level.restoringBlockSnapshots)return;
        long now=level.getGameTime();int next=motion().step(now),before=getBlockState().getValue(CastingValveModuleBlockV035.POSE)-1;
        if(poseSince==Long.MIN_VALUE){poseSince=now;publishedPose=before;}
        if(next!=before){
            if(now>poseSince)poses.addFirst(new PoseWindow(publishedPose,poseSince,now-1));
            while(!poses.isEmpty() && (poses.size()>4 || poses.peekLast().until()<now-4))poses.removeLast();
            poseSince=now;publishedPose=next;
            level.setBlock(worldPosition,getBlockState().setValue(CastingValveModuleBlockV035.POSE,next+1),2);
        }
    }
    public static void tick(net.minecraft.world.level.Level level,BlockPos pos,BlockState state,CastingValveModuleEntityV035 module){
        if(level.isClientSide || level.captureBlockSnapshots || level.restoringBlockSnapshots || module.detaching || module.quarantine!=null)return;
        module.publishPose();
    }
    public CastingValveModuleEntityV035(BlockPos pos,BlockState state){super(CastingRegistry.VALVE_ENTITY.get(),pos,state);}
    public CastingValveControlV032.Motion motion(){return control.motion();}
    public CastingFuelEntityV009 fuel(){
        if(level==null || owner==null || assembly==null || quarantine!=null || detaching || !level.hasChunkAt(owner))return null;
        if(!(level.getBlockEntity(owner) instanceof CastingFuelEntityV009 fuel) || !fuel.formed()
            || !assembly.equals(fuel.assemblyId()) || !CastingValveModuleBlockV035.position(fuel).equals(worldPosition))return null;
        var backing=CastingValveModuleBlockV035.backing(fuel);
        if(!level.hasChunkAt(backing))return null;
        var proof=CastingWorldContextV009.binding(level,backing);
        return proof!=null && proof.owner.equals(owner) && proof.assembly.equals(assembly)
            && level.getBlockState(backing).is(net.minecraft.world.level.block.Blocks.DEEPSLATE_BRICKS)?fuel:null;
    }
    void install(CastingFuelEntityV009 fuel,ItemStack held){
        owner=fuel.getBlockPos().immutable();assembly=fuel.assemblyId();
        if(held.hasTag() && held.getTag().contains("ValveMechanism",10)){
            try{var tag=held.getTag().getCompound("ValveMechanism");var m=CastingValveControlV032.read(tag);
                // Preserve the exact detent, not old-world transient animation clocks.
                control=CastingValveControlV032.load(new CastingValveControlV032.Motion(m.index(),0,Long.MIN_VALUE,m.index()*10,Long.MIN_VALUE).save(),m.rate()>0);
            }catch(RuntimeException invalid){quarantine=held.getTag().getCompound("ValveMechanism").copy();}
        }
        changed();fuel.optionalValveChanged();
    }
    CastingValveControlV032.Result adjust(int direction,long tick){
        if(level==null || level.isClientSide || tick==lastUse
            || !ActionSoundGate.ready(level,worldPosition,tick))return CastingValveControlV032.Result.DUPLICATE;
        var result=control.adjust(direction,tick);
        if(result==CastingValveControlV032.Result.LIMIT || result==CastingValveControlV032.Result.DUPLICATE)return result;
        lastUse=tick;changed();
        if(result==CastingValveControlV032.Result.CHANGED || result==CastingValveControlV032.Result.NEUTRAL){
            ActionSoundGate.succeeded(level,worldPosition,tick,Action.VALVE);
            ModSounds.play(level,worldPosition,result==CastingValveControlV032.Result.NEUTRAL
                ?ModSounds.VALVE_COPPER_SHAKE:ModSounds.VALVE_COPPER_TURN);
        }
        var fuel=fuel();if(fuel!=null)fuel.optionalValveChanged();return result;
    }
    void removing(){
        if(level==null || level.isClientSide || level.captureBlockSnapshots || level.restoringBlockSnapshots)return;
        detaching=true;
        if(owner!=null && level.hasChunkAt(owner) && level.getBlockEntity(owner) instanceof CastingFuelEntityV009 fuel)fuel.optionalValveChanged();
    }
    private void changed(){
        publishPose();setChanged();if(sequence<Long.MAX_VALUE)sequence++;
        if(level!=null && !level.isClientSide && !level.captureBlockSnapshots && !level.restoringBlockSnapshots)
            level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),3);
    }
    public ItemStack dropSnapshot(){
        ItemStack stack=new ItemStack(CastingRegistry.VALVE.get());
        var m=motion();stack.getOrCreateTag().put("ValveMechanism",quarantine!=null?quarantine.copy():
            new CastingValveControlV032.Motion(m.index(),0,Long.MIN_VALUE,m.index()*10,Long.MIN_VALUE).save());
        return stack;
    }
    protected void saveAdditional(CompoundTag tag){
        super.saveAdditional(tag);tag.putInt("ModuleVersion",1);tag.put("Control",motion().save());
        if(owner!=null)tag.putLong("Owner",owner.asLong());if(assembly!=null)tag.putUUID("Assembly",assembly);
        tag.putLong("LastUse",lastUse);tag.putLong("Sequence",sequence);if(quarantine!=null)tag.put("Quarantine",quarantine.copy());
    }
    public void load(CompoundTag tag){
        super.load(tag);owner=null;assembly=null;quarantine=null;detaching=false;poses.clear();poseSince=Long.MIN_VALUE;publishedPose=getBlockState().getValue(CastingValveModuleBlockV035.POSE)-1;
        try{
            if(!tag.contains("ModuleVersion",3) || tag.getInt("ModuleVersion")!=1 || !tag.contains("Control",10)
                || !tag.contains("LastUse",4) || !tag.contains("Sequence",4) || tag.getLong("Sequence")<0
                || !tag.contains("Owner",4) || !tag.hasUUID("Assembly"))throw new IllegalArgumentException("Invalid valve module");
            var m=CastingValveControlV032.read(tag.getCompound("Control"));
            control=CastingValveControlV032.load(m.save(),m.rate()>0);owner=BlockPos.of(tag.getLong("Owner"));assembly=tag.getUUID("Assembly");
            lastUse=tag.getLong("LastUse");sequence=tag.getLong("Sequence");
            if(tag.contains("Quarantine",10))quarantine=tag.getCompound("Quarantine").copy();
        }catch(RuntimeException invalid){quarantine=tag.copy();}
    }
    public CompoundTag getUpdateTag(){CompoundTag tag=new CompoundTag();saveAdditional(tag);return tag;}
    public Packet<ClientGamePacketListener> getUpdatePacket(){return ClientboundBlockEntityDataPacket.create(this);}
    public void onDataPacket(Connection connection,ClientboundBlockEntityDataPacket packet){if(packet.getTag()!=null)handleUpdateTag(packet.getTag());}
    public void handleUpdateTag(CompoundTag tag){
        if(level==null || !level.isClientSide || tag.sizeInBytes()>4096 || !tag.contains("Sequence",4)
            || tag.getLong("Sequence")<sequence)return;
        if(assembly!=null && (!tag.hasUUID("Assembly") || !assembly.equals(tag.getUUID("Assembly"))))return;
        load(tag);
    }
}
