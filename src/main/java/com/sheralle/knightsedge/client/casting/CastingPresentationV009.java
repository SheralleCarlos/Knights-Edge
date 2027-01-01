package com.sheralle.knightsedge.client.casting;

import com.google.gson.*;
import com.sheralle.knightsedge.casting.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.*;

/** Client-only receipt allocation: stream is an alias of target ownership, never pipe inventory. */
public final class CastingPresentationV009 {
    record Route(List<Vec3> points,double length,int amount,BlockPos target,UUID targetEpoch,String content,boolean spilled) {
        Route(List<Vec3> points,double length,int amount,BlockPos target,UUID targetEpoch,String content){this(points,length,amount,target,targetEpoch,content,false);}
        static final Route NONE=new Route(List.of(),0,0,BlockPos.ZERO,new UUID(0,0),"");
    }
    record Fuel(net.minecraft.world.item.ItemStack stack,int units,boolean active,double fraction){}
    private record Frame(long tick,long sequence,UUID epoch,CompoundTag view,Route route,Route internal,net.minecraft.world.item.ItemStack raw,net.minecraft.world.item.ItemStack fuel,List<Fuel> fuels) {}
    private static final Map<CastingFuelEntityV009,Frame> FRAMES=new WeakHashMap<>();
    private record Receipt(long sequence,UUID epoch,CompoundTag view,net.minecraft.world.item.ItemStack mold,net.minecraft.world.item.ItemStack ready) {}
    private static final Map<BlockEntity,Receipt> RECEIPTS=new WeakHashMap<>();
    private static Receipt receipt(BlockEntity entity) {
        long sequence;UUID epoch;CompoundTag tag;
        if(entity instanceof CastingMachineEntity table){sequence=table.tablePresentationSequence();epoch=table.tablePresentationEpoch();}
        else if(entity instanceof CastingCoolerEntityV009 cooler){var visual=cooler.clientVisual();sequence=visual==null?-1:visual.sequence();epoch=visual==null?new UUID(0,0):visual.epoch();}
        else throw new IllegalArgumentException("Not a casting receiver");
        Receipt previous=RECEIPTS.get(entity);if(previous!=null && previous.sequence()==sequence && previous.epoch().equals(epoch))return previous;
        tag=entity instanceof CastingMachineEntity table?table.tableVisual():((CastingCoolerEntityV009)entity).receiptVisual();
        Receipt next=new Receipt(sequence,epoch,tag,net.minecraft.world.item.ItemStack.of(tag.getCompound("Mold")),net.minecraft.world.item.ItemStack.of(tag.getCompound("Ready")));
        RECEIPTS.put(entity,next);return next;
    }
    static CompoundTag receiptView(BlockEntity entity){return receipt(entity).view();}
    static net.minecraft.world.item.ItemStack mold(BlockEntity entity){return receipt(entity).mold();}
    static net.minecraft.world.item.ItemStack ready(BlockEntity entity){return receipt(entity).ready();}
    private static final Map<net.minecraft.world.level.Level,Map<BlockPos,List<java.lang.ref.WeakReference<CastingFuelEntityV009>>>> WATCHES=new WeakHashMap<>();
    private static final Map<CastingFuelEntityV009,Set<BlockPos>> OWN_WATCHES=new WeakHashMap<>();
    static void clear(){FRAMES.clear();WATCHES.clear();OWN_WATCHES.clear();RECEIPTS.clear();}
    static void forget(CastingFuelEntityV009 fuel) {
        if(fuel.getLevel()==null || !fuel.getLevel().isClientSide)return;
        FRAMES.remove(fuel);Set<BlockPos> old=OWN_WATCHES.remove(fuel);var cells=WATCHES.get(fuel.getLevel());
        if(old!=null && cells!=null)for(BlockPos pos:old){var refs=cells.get(pos);if(refs!=null){refs.removeIf(ref->ref.get()==null || ref.get()==fuel);if(refs.isEmpty())cells.remove(pos);}}
    }
    static void invalidate(net.minecraft.world.level.Level level,BlockPos pos) {
        if(!level.isClientSide)return;
        var cells=WATCHES.get(level);if(cells==null)return;
        var owners=cells.get(pos);if(owners==null)return;
        owners.removeIf(ref->{var owner=ref.get();if(owner==null || owner.isRemoved())return true;FRAMES.remove(owner);return false;});
    }
    private static void watch(CastingFuelEntityV009 fuel,CompoundTag view) {
        var level=fuel.getLevel();if(level==null)return;
        Set<BlockPos> next=new HashSet<>();next.add(fuel.getBlockPos());
        for(long packed:view.getCompound("Flow").getLongArray("Route")) {
            BlockPos pos=BlockPos.of(packed);next.add(pos);for(Direction side:Direction.values())next.add(pos.relative(side));
        }
        if(view.getCompound("Flow").contains("Target",4))next.add(BlockPos.of(view.getCompound("Flow").getLong("Target")));
        if(view.getCompound("Flow").contains("Terminal",4)){var terminal=BlockPos.of(view.getCompound("Flow").getLong("Terminal"));next.add(terminal);for(Direction side:Direction.values())next.add(terminal.relative(side));}
        if(next.equals(OWN_WATCHES.get(fuel)))return;
        var cells=WATCHES.computeIfAbsent(level,k->new HashMap<>());Set<BlockPos> old=OWN_WATCHES.put(fuel,Set.copyOf(next));
        if(old!=null)for(BlockPos pos:old){var refs=cells.get(pos);if(refs!=null){refs.removeIf(ref->ref.get()==null || ref.get()==fuel);if(refs.isEmpty())cells.remove(pos);}}
        for(BlockPos pos:next)cells.computeIfAbsent(pos,k->new ArrayList<>()).add(new java.lang.ref.WeakReference<>(fuel));
    }
    private static final class Data {
        static final JsonObject CONTRACT=CastingArtDataV009.fixed("multiblock-contract.json",CastingArtDataV009.CONTRACT_SHA,
            Set.of("ports","tank","gauge","pressure_window","fuel","crucible"));
        static final Map<String,List<Vec3>> INTERNAL=internal();
        static final Map<Integer,AABB> TANKS=tanks();
        static final Temperature TEMPERATURE=temperature();
        private static Map<Integer,AABB> tanks(){
            Map<Integer,AABB> result=new HashMap<>();
            for(int h=3;h<=4;h++){
                var inner=CONTRACT.getAsJsonObject("tank").getAsJsonObject("actual_by_H").getAsJsonObject("H"+h).getAsJsonObject("inner");
                result.put(h,new AABB(CastingLowAdapterV018.vector(inner.getAsJsonArray("min")),CastingLowAdapterV018.vector(inner.getAsJsonArray("max"))));
            }
            return Map.copyOf(result);
        }
        private static Temperature temperature(){
            var dial=CastingArtDataV009.fixed("multiblock-geometry.json",CastingArtDataV009.GEOMETRY_SHA,Set.of("temperature_dial")).getAsJsonObject("temperature_dial");
            return new Temperature(CastingLowAdapterV018.vector(dial.getAsJsonArray("pivot")),dial.get("needle_length").getAsDouble(),dial.get("needle_half_thickness").getAsDouble(),dial.get("rivet_front").getAsDouble());
        }
        private static Map<String,List<Vec3>> internal(){
            Map<String,List<Vec3>> result=new HashMap<>();
            for(int h=2;h<=4;h++) {
                List<Vec3> route=points(CONTRACT.getAsJsonObject("ports").getAsJsonObject("outlet").getAsJsonArray("actual_centerline_H2"),16*(h-2)-1);
                result.put(h+":false",route);
                if(h>2) {
                    var tank=CONTRACT.getAsJsonObject("tank").getAsJsonObject("actual_by_H").getAsJsonObject("H"+h);
                    result.put(h+":true",points(tank.getAsJsonArray("outlet_centerline"),-1));
                    result.put(h+":inlet",CastingLowAdapterV018.grounded(tank.getAsJsonArray("inlet_centerline")));
                }
            }
            return Map.copyOf(result);
        }
    }
    record Temperature(Vec3 pivot,double length,double halfThickness,double front) {}
    static void prepare(){Data.INTERNAL.size();Data.TANKS.size();Data.TEMPERATURE.pivot();CastingLowAdapterV018.prepare();}
    static Temperature temperature(){return Data.TEMPERATURE;}
    static AABB tankBounds(int height){return Data.TANKS.get(height);}
    static AABB tankPool(int height,int amount){
        AABB b=tankBounds(height);double y=b.minY+amount*CastingArtDataV009.data().unitsPerMB()/(b.getXsize()*b.getZsize());
        if(amount<0 || y>b.maxY)throw new IllegalArgumentException("Tank presentation capacity");
        return new AABB(b.minX,b.minY,b.minZ,b.maxX,y,b.maxZ);
    }
    static AABB itemTankPool(int amount){return tankPool(3,amount).move(-16,-32,-16);}
    static List<Vec3> internal(int height,boolean tank){return Data.INTERNAL.get(height+":"+tank);}
    static List<Vec3> inlet(int height){return Data.INTERNAL.getOrDefault(height+":inlet",List.of());}
    static JsonObject contract(){return Data.CONTRACT;}
    private static List<Vec3> points(JsonArray raw,double dy){
        List<Vec3> result=new ArrayList<>();for(JsonElement p:raw){var a=p.getAsJsonArray();result.add(new Vec3(a.get(0).getAsDouble(),a.get(1).getAsDouble()+dy,a.get(2).getAsDouble()));}
        if(result.size()<2 || result.size()>16)throw new IllegalStateException("Frozen route bounds");
        return List.copyOf(result);
    }
    static CompoundTag view(CastingFuelEntityV009 fuel){return frame(fuel).view();}
    static net.minecraft.world.item.ItemStack raw(CastingFuelEntityV009 fuel){return frame(fuel).raw();}
    static net.minecraft.world.item.ItemStack burning(CastingFuelEntityV009 fuel){return frame(fuel).fuel();}
    static List<Fuel> fuels(CastingFuelEntityV009 fuel){return frame(fuel).fuels();}
    static Route route(CastingFuelEntityV009 fuel){
        return route(fuel,frame(fuel));
    }
    private static Route route(CastingFuelEntityV009 fuel,Frame frame){
        var level=fuel.getLevel();
        if(level==null || CastingWorldContextV009.binding(level,fuel.getBlockPos())==null || !level.hasChunkAt(frame.route().target()))return Route.NONE;
        for(long packed:frame.view().getCompound("Flow").getLongArray("Route"))if(!level.hasChunkAt(BlockPos.of(packed)))return Route.NONE;
        return CastingStreamMeshV009.available(fuel,frame.route())?frame.route():Route.NONE;
    }
    static Route tankRoute(CastingFuelEntityV009 fuel){
        if(fuel.getLevel()==null || CastingWorldContextV009.binding(fuel.getLevel(),fuel.getBlockPos())==null)return Route.NONE;
        Route route=frame(fuel).internal();return CastingStreamMeshV009.available(fuel,route)?route:Route.NONE;
    }
    static int tankDebit(CastingFuelEntityV009 fuel){return tankRoute(fuel).amount();}
    private static Frame frame(CastingFuelEntityV009 fuel) {
        long tick=fuel.getLevel()==null?Long.MIN_VALUE:fuel.getLevel().getGameTime();
        Frame previous=FRAMES.get(fuel);long sequence=fuel.presentationSequence();UUID epoch=fuel.presentationEpoch();
        if(previous!=null && previous.sequence()==sequence && previous.epoch().equals(epoch)
            && (previous.tick()==tick || previous.route()==Route.NONE && previous.internal()==Route.NONE))return previous;
        CompoundTag view=fuel.visual();watch(fuel,view);
        Route output=build(fuel,view),internal=internalRoute(fuel,view);
        var raw=previous!=null && previous.view().getCompound("Raw").equals(view.getCompound("Raw"))?previous.raw():net.minecraft.world.item.ItemStack.of(view.getCompound("Raw"));
        var burning=previous!=null && previous.view().getCompound("BurningInput").equals(view.getCompound("BurningInput"))?previous.fuel():net.minecraft.world.item.ItemStack.of(view.getCompound("BurningInput"));
        List<Fuel> fuels=new ArrayList<>();
        if(view.getInt("VisualVersion")>=10)for(var tag:view.getList("FuelDisplay",10)){
            var entry=(CompoundTag)tag;fuels.add(new Fuel(net.minecraft.world.item.ItemStack.of(entry.getCompound("Stack")),entry.getInt("Units"),entry.getBoolean("Active"),entry.getDouble("Fraction")));
        }else if(!burning.isEmpty()&&!view.getBoolean("Lava"))fuels.add(new Fuel(burning,1,true,view.getInt("Duration")>0?view.getDouble("RemainingUnits")/view.getInt("Duration"):0));
        Frame next=new Frame(tick,sequence,epoch,view,output,internal,raw,burning,List.copyOf(fuels));FRAMES.put(fuel,next);return next;
    }
    private static Route internalRoute(CastingFuelEntityV009 fuel,CompoundTag view) {
        var level=fuel.getLevel();int amount=Math.min(view.getInt("InternalCommitted"),view.getInt("TankAmount"));
        if(level==null || amount<=0 || view.getBoolean("RetainedTank") || !view.hasUUID("TankId") || !view.hasUUID("Epoch")
            || level.getGameTime()<view.getLong("InternalTick") || level.getGameTime()-view.getLong("InternalTick")>2
            || CastingWorldContextV009.binding(level,fuel.getBlockPos())==null)return Route.NONE;
        List<Vec3> points=new ArrayList<>();
        double top=16*(view.getInt("Height")-1);
        points.add(world(fuel,new Vec3(24,top+6.5,32)));
        // Frozen inlet bore center is +1.0 above its physical floor, not a pump.
        for(Vec3 p:inlet(view.getInt("Height")))points.add(world(fuel,p));
        AABB pool=tankPool(view.getInt("Height"),view.getInt("TankAmount")-amount);
        Vec3 end=inlet(view.getInt("Height")).get(inlet(view.getInt("Height")).size()-1);
        points.add(world(fuel,new Vec3(end.x,pool.maxY,end.z)));
        double length=0;for(int i=1;i<points.size();i++)length+=points.get(i).distanceTo(points.get(i-1));
        return new Route(List.copyOf(points),length,amount,fuel.tankAnchor(),view.getUUID("Epoch"),view.getString("Content"));
    }
    private static Route build(CastingFuelEntityV009 fuel,CompoundTag view) {
        var level=fuel.getLevel();var flow=view.getCompound("Flow");
        if(flow.getInt("Version")==3 && flow.getByte("Disposition")==2)return spill(fuel,view);
        if(level==null || view.getBoolean("Invalid") || !view.getBoolean("ValveOpen")
            || CastingWorldContextV009.binding(level,fuel.getBlockPos())==null
            || flow.getInt("Status")!=CastingPath.FlowStatus.VALID.ordinal() || flow.getInt("StreamAllocation")<=0
            || level.getGameTime()<flow.getLong("CommitTick") || level.getGameTime()-flow.getLong("CommitTick")>2
            || !flow.hasUUID("TargetEpoch") || !view.hasUUID("Epoch"))return Route.NONE;
        BlockPos target=BlockPos.of(flow.getLong("Target"));if(!level.hasChunkAt(target))return Route.NONE;
        BlockEntity receiver=level.getBlockEntity(target);CompoundTag receipt;
        int amount;
        if(receiver instanceof CastingMachineEntity table && table.kind==CastingRegistry.Kind.TABLE) {
            receipt=receiptView(table);amount=receipt.getInt("Amount");
        }else if(receiver instanceof CastingCoolerEntityV009 cooler) {
            receipt=receiptView(cooler);amount=cooler.clientVisual()==null?0:cooler.clientVisual().amount();
        }else return Route.NONE;
        if(!receipt.hasUUID("Epoch") || !receipt.getUUID("Epoch").equals(flow.getUUID("TargetEpoch"))
            || !receipt.hasUUID("SourceEpoch") || !receipt.getUUID("SourceEpoch").equals(view.getUUID("Epoch"))
            || receipt.getLong("Source")!=fuel.getBlockPos().asLong()
            || receipt.getLong("ReceiptTick")!=flow.getLong("CommitTick")
            || receipt.getInt("Committed")!=flow.getInt("StreamAllocation") || amount<flow.getInt("StreamAllocation"))return Route.NONE;
        long[] positions=flow.getLongArray("Route");int[] dirs=flow.getIntArray("Directions");
        if(positions.length==0 || positions.length>16 || dirs.length!=positions.length*2)return Route.NONE;
        List<Vec3> world=new ArrayList<>();
        // When a real internal commit is immediately forwarded, one shared ribbon includes both paths.
        // It is still exclusively debited from the receiver, not duplicated in an empty tank.
        if(flow.getBoolean("FromTank") && view.getInt("TankAmount")==0 && !view.getBoolean("RetainedTank")
            && view.getInt("InternalCommitted")>=flow.getInt("StreamAllocation")
            && view.getLong("InternalTick")==flow.getLong("CommitTick")) {
            world.add(world(fuel,new Vec3(24,16*(view.getInt("Height")-1)+6.5,32)));
            for(Vec3 p:inlet(view.getInt("Height")))world.add(world(fuel,p));
            var last=inlet(view.getInt("Height")).get(inlet(view.getInt("Height")).size()-1);
            world.add(world(fuel,new Vec3(last.x,tankBounds(view.getInt("Height")).minY,last.z)));
        }
        for(Vec3 p:internal(view.getInt("Height"),flow.getBoolean("FromTank")))world.add(world(fuel,p));
        var binding=CastingWorldContextV009.binding(level,fuel.getBlockPos());
        var adapter=binding==null || binding.adapter==null || !binding.adapter.complete()?null:binding.adapter;
        if(flow.getBoolean("FromTank") && adapter==null)return Route.NONE;
        int prefix=adapter==null?0:adapter.cells().size();
        if(adapter!=null)for(Vec3 p:CastingLowAdapterV018.path(view.getInt("Height"),binding.tank,adapter.kind()))world.add(world(fuel,p));
        BlockPos previous=planOutlet(fuel);
        for(int i=0;i<positions.length;i++) {
            BlockPos pos=BlockPos.of(positions[i]);if(!level.hasChunkAt(pos))return Route.NONE;
            var state=level.getBlockState(pos);
            if(!state.is(CastingRegistry.PIPE.get()) || !CastingPipeBlock.valid(state)
                || state.getValue(CastingPipeBlock.IN).get3DDataValue()!=dirs[i*2]
                || state.getValue(CastingPipeBlock.OUT).get3DDataValue()!=dirs[i*2+1])return Route.NONE;
            Direction in=Direction.from3DDataValue(dirs[i*2]),out=Direction.from3DDataValue(dirs[i*2+1]);
            BlockPos next=pos.relative(out);int neighbors=0;
            for(Direction side:Direction.values()) {
                BlockPos adjacent=pos.relative(side);if(!level.hasChunkAt(adjacent))return Route.NONE;
                var block=level.getBlockState(adjacent);
                boolean device=adjacent.equals(previous) && previous.equals(planOutlet(fuel)) || block.is(CastingRegistry.PIPE.get()) || block.is(CastingRegistry.TABLE.get()) || block.is(CastingRegistry.COOLER.get())
                    || CastingPath.isOutputCell(level,adjacent);
                if(device){neighbors++;if(!adjacent.equals(previous) && !adjacent.equals(next))return Route.NONE;}
            }
            if(neighbors!=2)return Route.NONE;
            previous=pos;
            if(i<prefix && !pos.equals(adapter.cells().get(i)))return Route.NONE;
            if(i>=prefix){
                world.add(port(pos,in));world.add(new Vec3(pos.getX()+.5,pos.getY()+1.3/16,pos.getZ()+.5));
                if(i<positions.length-1)world.add(port(pos,out));
            }
        }
        if(adapter!=null && positions.length==prefix){
            if(adapter.kind().equals("mold"))world.add(world(fuel,CastingLowAdapterV018.topEntry()));
            else for(Vec3 p:CastingLowAdapterV018.receiverTail(adapter.kind())){
                Vec3 next=world(fuel,p);
                if(next.y<=world.get(world.size()-1).y+1e-7)world.add(next);
            }
        }
        if(receiver instanceof CastingMachineEntity table) {
            // The shared contact column lies on X/Z8 after insertion; use its actual current surface.
            double y=CastingReceiverRendererV009.contactHeight(amount-flow.getInt("StreamAllocation"));
            world.add(new Vec3(target.getX()+.5,target.getY()+y/16,target.getZ()+.5));
        }else world.add(new Vec3(target.getX()+.5,target.getY()+(9+(amount-flow.getInt("StreamAllocation"))*CastingArtDataV009.data().unitsPerMB()/64)/16,target.getZ()+.5));
        double length=0;
        for(int i=1;i<world.size();i++){
            if(world.get(i).y>world.get(i-1).y+1e-7)return Route.NONE;
            length+=world.get(i).distanceTo(world.get(i-1));
        }
        if(length<=0 || length>40)return Route.NONE;
        return new Route(List.copyOf(world),length,flow.getInt("StreamAllocation"),target,flow.getUUID("TargetEpoch"),flow.getString("Content"));
    }
    private static Route spill(CastingFuelEntityV009 fuel,CompoundTag view){
        var level=fuel.getLevel();var flow=view.getCompound("Flow");
        if(level==null || view.getBoolean("Invalid") || !view.getBoolean("ValveOpen")
            || !CastingFlowV035.valid(flow,fuel.getBlockPos()) || flow.getInt("Wasted")<=0
            || level.getGameTime()<flow.getLong("CommitTick") || level.getGameTime()-flow.getLong("CommitTick")>2
            || CastingWorldContextV009.binding(level,fuel.getBlockPos())==null)return Route.NONE;
        BlockPos terminal=BlockPos.of(flow.getLong("Terminal"));
        if(!level.hasChunkAt(terminal) || !level.getBlockState(terminal).isAir() || !level.getFluidState(terminal).isEmpty())return Route.NONE;
        BlockPos previous=planOutlet(fuel);if(!previous.equals(BlockPos.of(flow.getLong("Outlet"))))return Route.NONE;
        List<Vec3> points=new ArrayList<>();for(Vec3 p:internal(view.getInt("Height"),flow.getBoolean("FromTank")))points.add(world(fuel,p));
        var proof=CastingWorldContextV009.binding(level,fuel.getBlockPos());var adapter=proof==null?null:proof.adapter;
        if(flow.getBoolean("FromTank") && (adapter==null || !adapter.complete()))return Route.NONE;
        int prefix=adapter==null?0:adapter.cells().size();
        if(adapter!=null)for(Vec3 p:CastingLowAdapterV018.visiblePath(view.getInt("Height"),proof.tank,adapter))points.add(world(fuel,p));
        long[] route=flow.getLongArray("Route");int[] dirs=flow.getIntArray("Directions");
        for(int i=0;i<route.length;i++){
            BlockPos pos=BlockPos.of(route[i]);if(!level.hasChunkAt(pos))return Route.NONE;
            var state=level.getBlockState(pos);Direction in=Direction.from3DDataValue(dirs[i*2]),out=Direction.from3DDataValue(dirs[i*2+1]);
            if(!state.is(CastingRegistry.PIPE.get()) || !CastingPipeBlock.valid(state) || state.getValue(CastingPipeBlock.IN)!=in || state.getValue(CastingPipeBlock.OUT)!=out
                || !pos.relative(in).equals(previous))return Route.NONE;
            BlockPos next=pos.relative(out);int neighbors=0;
            for(Direction side:Direction.values()){
                BlockPos adjacent=pos.relative(side);if(!level.hasChunkAt(adjacent))return Route.NONE;
                var s=level.getBlockState(adjacent);boolean device=adjacent.equals(previous) || s.is(CastingRegistry.PIPE.get()) || s.is(CastingRegistry.TABLE.get()) || s.is(CastingRegistry.COOLER.get())
                    || CastingPath.isOutputCell(level,adjacent);
                if(device){neighbors++;if(!adjacent.equals(previous) && !adjacent.equals(next))return Route.NONE;}
            }
            if(neighbors!=(i==route.length-1?1:2))return Route.NONE;
            if(i<prefix && !pos.equals(adapter.cells().get(i)))return Route.NONE;
            if(i>=prefix){points.add(port(pos,in));points.add(new Vec3(pos.getX()+.5,pos.getY()+1.3/16,pos.getZ()+.5));points.add(port(pos,out));}
            previous=pos;
        }
        Direction exit=Direction.from3DDataValue(flow.getInt("TerminalDirection"));
        if(!previous.relative(exit).equals(terminal))return Route.NONE;
        Vec3 entry=port(terminal,exit.getOpposite());points.add(entry);
        Vec3 center=new Vec3(terminal.getX()+.5,entry.y,terminal.getZ()+.5);points.add(center);
        double floorY=terminal.getY()+.025;BlockPos scan=terminal.below();boolean supported=false;
        for(int depth=0;depth<20;depth++){
            if(!level.hasChunkAt(scan))return Route.NONE;
            if(!level.getBlockState(scan).isAir() || !level.getFluidState(scan).isEmpty()){supported=true;break;}
            floorY=scan.getY()+.025;scan=scan.below();
        }
        if(!supported)return Route.NONE;
        points.add(new Vec3(center.x,floorY,center.z));
        double length=0;for(int i=1;i<points.size();i++){if(points.get(i).y>points.get(i-1).y+1e-7)return Route.NONE;length+=points.get(i).distanceTo(points.get(i-1));}
        if(length<=0 || length>40)return Route.NONE;
        return new Route(List.copyOf(points),length,flow.getInt("Wasted"),terminal,null,flow.getString("Content"),true);
    }
    private static BlockPos planOutlet(CastingFuelEntityV009 fuel){return fuel.outputCell();}
    static Vec3 world(CastingFuelEntityV009 fuel,Vec3 canonical) {
        Vec3 local=canonical.subtract(16,0,32).scale(1.0/16);
        var plan=fuel.layout();
        return CastingWallDataV009.point(local,plan.front(),plan.mirrored()).add(fuel.getBlockPos().getX(),fuel.getBlockPos().getY(),fuel.getBlockPos().getZ());
    }
    private static Vec3 port(BlockPos pos,Direction face) {
        return new Vec3(pos.getX()+.5+face.getStepX()*.5,pos.getY()+(face==Direction.UP?1:face==Direction.DOWN?0:1.3/16),pos.getZ()+.5+face.getStepZ()*.5);
    }
    static int debit(BlockEntity receiver,CompoundTag receipt) {
        var level=receiver.getLevel();
        if(level==null || !receipt.contains("Source",4) || !level.hasChunkAt(BlockPos.of(receipt.getLong("Source"))))return 0;
        if(!(level.getBlockEntity(BlockPos.of(receipt.getLong("Source"))) instanceof CastingFuelEntityV009 fuel))return 0;
        Frame frame=frame(fuel);
        return debit(receiver.getBlockPos(),receipt,frame.view(),route(fuel,frame));
    }
    /** Read one presentation snapshot; absent or malformed sync fields cannot allocate a stream. */
    static int debit(BlockPos receiver,CompoundTag receipt,CompoundTag view,Route route) {
        if(!receipt.hasUUID("SourceEpoch") || !receipt.hasUUID("Epoch") || !receipt.contains("ReceiptTick",4)
            || !view.hasUUID("Epoch") || !view.contains("Flow",10))return 0;
        CompoundTag flow=view.getCompound("Flow");
        if(!flow.contains("CommitTick",4) || !receipt.getUUID("SourceEpoch").equals(view.getUUID("Epoch"))
            || receipt.getLong("ReceiptTick")!=flow.getLong("CommitTick"))return 0;
        return route!=null && route.amount()>0 && !route.spilled() && route.targetEpoch()!=null
            && route.target().equals(receiver) && route.targetEpoch().equals(receipt.getUUID("Epoch"))?route.amount():0;
    }
    private CastingPresentationV009(){}
}
