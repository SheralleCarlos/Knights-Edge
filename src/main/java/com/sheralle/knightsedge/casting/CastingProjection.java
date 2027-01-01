package com.sheralle.knightsedge.casting;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Render projection only; HOLLOW and the controller's paid ledger retain their identity. */
@Mod.EventBusSubscriber(modid="knights_edge")
public final class CastingProjection {
    public static final BooleanProperty ASSEMBLED=BooleanProperty.create("casting_assembled");
    public static boolean assembled(BlockState state){return state.hasProperty(ASSEMBLED) && state.getValue(ASSEMBLED);}
    public static boolean formedInstrument(String name){return name.startsWith("r002_temperature_") || name.startsWith("r002_gauge_");}
    static void standalone(Level level,BlockPos pos){
        if(level==null || level.isClientSide || level.captureBlockSnapshots || level.restoringBlockSnapshots || !level.hasChunkAt(pos) || CastingHollow.busy(level,pos))return;
        BlockState state=level.getBlockState(pos);
        if(assembled(state))level.setBlock(pos,state.setValue(ASSEMBLED,false),2);
    }
    static void refresh(CastingMachineEntity machine,boolean formed,BlockPos skip){refresh(machine,formed,skip,null);}
    private static void refresh(CastingMachineEntity machine,boolean formed,BlockPos skip,ChunkPos unloading){
        Level level=machine.getLevel();var plan=CastingAssembly.plan(machine);
        if(level==null || level.isClientSide || level.captureBlockSnapshots || level.restoringBlockSnapshots || !CastingHollow.is(machine) || CastingHollow.busy(level,machine.getBlockPos()) || plan==null)return;
        for(var cell:plan.cells()){
            BlockPos pos=CastingAssembly.cell(machine,cell.offset());
            if(pos.equals(skip) || unloading!=null && new ChunkPos(pos).equals(unloading) || !level.hasChunkAt(pos))continue;
            var entity=level.getBlockEntity(pos);
            if(entity!=machine && !(entity instanceof CastingModuleEntity member && machine.getBlockPos().equals(member.owner) && machine.assemblyId.equals(member.assembly)))continue;
            BlockState state=level.getBlockState(pos);
            if(state.hasProperty(ASSEMBLED) && assembled(state)!=formed)level.setBlock(pos,state.setValue(ASSEMBLED,formed),2);
        }
    }
    @SubscribeEvent public static void unloading(ChunkEvent.Unload event){
        if(!(event.getLevel() instanceof Level level) || level.isClientSide || !(event.getChunk() instanceof LevelChunk chunk))return;
        // No forced chunks or writes to the departing chunk. Loaded survivors restore
        // their independent enclosure immediately; each reloaded member starts unformed.
        for(var entity:java.util.List.copyOf(chunk.getBlockEntities().values())){
            CastingMachineEntity owner=entity instanceof CastingMachineEntity machine?machine:entity instanceof CastingModuleEntity member?member.controller():null;
            if(owner!=null && CastingHollow.is(owner))refresh(owner,false,null,chunk.getPos());
        }
    }
    private CastingProjection(){}
}
