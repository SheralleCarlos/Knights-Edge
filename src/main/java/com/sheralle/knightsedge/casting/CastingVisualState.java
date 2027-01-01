package com.sheralle.knightsedge.casting;

import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import java.util.*;

/** Read-only, bounded S2C presentation. Never loaded into machine inventories. */
public record CastingVisualState(UUID epoch, long sequence, long tick, CastingRegistry.Kind kind,
        BlockPos owner, int temperature, int fuel, int progress, int amount, int status, int material,
        int fluxCount, boolean enabled, boolean burning, boolean queuedFuel, Phase phase,
        String inputItem, String moldItem, String readyItem, boolean validRoute, boolean committed,
        long commitTick, List<CastingPath.Segment> route, BlockPos table, BlockPos source, UUID sourceEpoch,
        boolean footprintReady, int footprintReason, boolean grilleOpen, CompoundTag inputStack, int targetAmount, boolean ribbonPaused, UUID batch, int sourceAmount, CompoundTag furnace, CompoundTag moldStack, CompoundTag readyStack) {
    public enum Phase { IDLE, HEATING, MELTING, PAUSED, MOLTEN, TRANSFER, FILLING, COOLING, READY, STALLED, INVALID }
    public static final int VERSION = 5;
    public CastingVisualState { owner = owner.immutable(); route = List.copyOf(route); inputStack = inputStack.copy(); furnace=furnace.copy();moldStack=moldStack.copy();readyStack=readyStack.copy(); }
    public CompoundTag moldStack(){return moldStack.copy();}
    public CompoundTag readyStack(){return readyStack.copy();}
    public CompoundTag furnace(){return furnace.copy();}
    public CompoundTag inputStack() { return inputStack.copy(); }
    public static CompoundTag displayStack(ItemStack stack) {
        if (stack.isEmpty()) return new CompoundTag();
        CompoundTag result = stack.save(new CompoundTag());
        // Preserve actual item/state/tint metadata within a fixed S2C budget.
        if (result.sizeInBytes() > 16384) {
            CompoundTag state = stack.hasTag() ? stack.getTag().getCompound("BlockStateTag") : new CompoundTag();
            result = new CompoundTag();
            result.putString("id", net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(stack.getItem()).toString());
            result.putByte("Count", (byte)stack.getCount());
            if (!state.isEmpty() && state.sizeInBytes() <= 8192) { CompoundTag metadata = new CompoundTag(); metadata.put("BlockStateTag", state.copy()); result.put("tag", metadata); }
            result.putBoolean("DisplayTruncated", true);
        }
        return result;
    }
    public static int material(String content) {
        return switch (content) { case "knights_edge:wooden" -> 1; case "knights_edge:stone" -> 2; case "knights_edge:iron" -> 3; case "knights_edge:diamond" -> 4; case "knights_edge:netherite" -> 5; default -> 0; };
    }
    public boolean sameState(CastingVisualState other) {
        return other != null && epoch.equals(other.epoch) && temperature == other.temperature && fuel == other.fuel && progress == other.progress && amount == other.amount && status == other.status && material == other.material && fluxCount == other.fluxCount && enabled == other.enabled && burning == other.burning && queuedFuel == other.queuedFuel && phase == other.phase && inputItem.equals(other.inputItem) && moldItem.equals(other.moldItem) && readyItem.equals(other.readyItem) && validRoute == other.validRoute && committed == other.committed && commitTick == other.commitTick && route.equals(other.route) && Objects.equals(table, other.table) && Objects.equals(source, other.source) && Objects.equals(sourceEpoch, other.sourceEpoch) && footprintReady == other.footprintReady && footprintReason == other.footprintReason && grilleOpen == other.grilleOpen && inputStack.equals(other.inputStack) && targetAmount == other.targetAmount && ribbonPaused == other.ribbonPaused && Objects.equals(batch,other.batch) && sourceAmount == other.sourceAmount && furnace.equals(other.furnace) && moldStack.equals(other.moldStack) && readyStack.equals(other.readyStack);
    }
    public CompoundTag tag() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("VisualVersion", VERSION); tag.putUUID("Epoch", epoch); tag.putLong("Sequence", sequence); tag.putLong("Tick", tick);
        tag.putInt("Kind", kind.ordinal()); tag.putLong("Owner", owner.asLong()); tag.putInt("Temperature", temperature);
        tag.putInt("Fuel", fuel); tag.putInt("Progress", progress); tag.putInt("Amount", amount); tag.putInt("Status", status); tag.putInt("Material", material); tag.putInt("Flux", fluxCount);
        tag.putBoolean("Enabled", enabled); tag.putBoolean("Burning", burning); tag.putBoolean("QueuedFuel", queuedFuel); tag.putInt("Phase", phase.ordinal());
        tag.putBoolean("FootprintReady", footprintReady); tag.putInt("FootprintReason", footprintReason); tag.putBoolean("GrilleOpen", grilleOpen);
        tag.putString("Input", inputItem); tag.putString("Mold", moldItem); tag.putString("Ready", readyItem);
        tag.put("InputStack", inputStack.copy()); tag.putInt("TargetAmount", targetAmount);
        tag.putBoolean("RibbonPaused", ribbonPaused);
        if (batch != null) tag.putUUID("Batch", batch);
        tag.putInt("SourceAmount", sourceAmount);
        tag.put("Furnace",furnace.copy());
        tag.put("MoldStack",moldStack.copy());tag.put("ReadyStack",readyStack.copy());
        tag.putBoolean("ValidRoute", validRoute); tag.putBoolean("Committed", committed); tag.putLong("CommitTick", commitTick);
        long[] positions = new long[route.size()]; int[] directions = new int[route.size() * 2];
        for (int i = 0; i < route.size(); i++) { CastingPath.Segment segment = route.get(i); positions[i] = segment.pos().asLong(); directions[i * 2] = segment.in().get3DDataValue(); directions[i * 2 + 1] = segment.out().get3DDataValue(); }
        tag.putLongArray("Route", positions); tag.putIntArray("Directions", directions);
        if (table != null) tag.putLong("Table", table.asLong());
        if (source != null && sourceEpoch != null) { tag.putLong("Source", source.asLong()); tag.putUUID("SourceEpoch", sourceEpoch); }
        return tag;
    }
    public static CastingVisualState read(CompoundTag tag, CastingRegistry.Kind expectedKind, BlockPos expectedOwner) {
        for (String key : List.of("VisualVersion", "Kind", "Temperature", "Fuel", "Progress", "Amount", "Status", "Material", "Flux", "Phase", "FootprintReason", "TargetAmount", "SourceAmount")) if (!tag.contains(key, 3)) return null;
        for (String key : List.of("Sequence", "Tick", "Owner", "CommitTick")) if (!tag.contains(key, 4)) return null;
        for (String key : List.of("Enabled", "Burning", "QueuedFuel", "ValidRoute", "Committed", "FootprintReady", "GrilleOpen", "RibbonPaused")) if (!tag.contains(key, 1)) return null;
        for (String key : List.of("Input", "Mold", "Ready")) if (!tag.contains(key, 8)) return null;
        if (!tag.contains("Route", 12) || !tag.contains("Directions", 11)) return null;
        if (tag.getInt("VisualVersion") != VERSION || !tag.hasUUID("Epoch") || tag.getInt("Kind") != expectedKind.ordinal() || !BlockPos.of(tag.getLong("Owner")).equals(expectedOwner)) return null;
        int temperature = tag.getInt("Temperature"), fuel = tag.getInt("Fuel"), progress = tag.getInt("Progress"), amount = tag.getInt("Amount"), status = tag.getInt("Status"), material = tag.getInt("Material"), flux = tag.getInt("Flux"), phase = tag.getInt("Phase");
        int maximumProgress = expectedKind == CastingRegistry.Kind.FURNACE ? 99 : expectedKind == CastingRegistry.Kind.TABLE ? 60 : 0;
        if (temperature < 0 || temperature > 1600 || fuel < 0 || fuel > 1000 || progress < 0 || progress > maximumProgress || amount < 0 || amount > 100 || amount % 20 != 0 || status < 0 || status > 7 || material < 0 || material > 5 || flux < 0 || flux > 64 || phase < 0 || phase >= Phase.values().length || tag.getLong("Sequence") < 0) return null;
        if(!tag.contains("Furnace",10))return null;
        CompoundTag furnace=tag.getCompound("Furnace");
        if(!validFurnace(furnace,expectedKind,expectedOwner,temperature))return null;
        String input = itemId(tag, "Input"), mold = itemId(tag, "Mold"), ready = itemId(tag, "Ready");
        if (input == null || mold == null || ready == null) return null;
        CompoundTag moldStack=stackTag(tag,"MoldStack",mold),readyStack=stackTag(tag,"ReadyStack",ready);
        if(moldStack==null || readyStack==null || expectedKind!=CastingRegistry.Kind.TABLE && (!moldStack.isEmpty() || !readyStack.isEmpty()))return null;
        if (!tag.contains("InputStack", 10) || tag.getCompound("InputStack").sizeInBytes() > 16384) return null;
        CompoundTag inputStack = tag.getCompound("InputStack");
        if (!inputStack.isEmpty() && (!inputStack.contains("id", 8) || !inputStack.contains("Count", 1))) return null;
        ItemStack actualInput = ItemStack.of(inputStack);
        int targetAmount = tag.getInt("TargetAmount");
        int sourceAmount = tag.getInt("SourceAmount");
        if (sourceAmount < 0 || sourceAmount > 100 || sourceAmount % 20 != 0 || expectedKind != CastingRegistry.Kind.TABLE && sourceAmount != 0) return null;
        if (!inputStack.isEmpty() && (actualInput.isEmpty() || actualInput.getCount() < 1 || actualInput.getCount() > actualInput.getMaxStackSize()) || targetAmount < 0 || targetAmount > 100 || targetAmount % 20 != 0 || expectedKind != CastingRegistry.Kind.FURNACE && targetAmount != 0) return null;
        if (expectedKind == CastingRegistry.Kind.FURNACE && !input.equals(actualInput.isEmpty() ? "" : net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(actualInput.getItem()).toString())) return null;
        long[] positions = tag.getLongArray("Route"); int[] directions = tag.getIntArray("Directions");
        if (positions.length > 16 || directions.length != positions.length * 2) return null;
        List<CastingPath.Segment> route = new ArrayList<>(); Set<BlockPos> seen = new HashSet<>();
        for (int i = 0; i < positions.length; i++) {
            BlockPos pos = BlockPos.of(positions[i]); int in = directions[i * 2], out = directions[i * 2 + 1];
            if (!near(expectedOwner, pos) || !seen.add(pos) || in < 0 || in > 5 || out < 0 || out > 5 || in == out || in == Direction.DOWN.get3DDataValue() || out == Direction.UP.get3DDataValue()) return null;
            route.add(new CastingPath.Segment(pos, Direction.from3DDataValue(in), Direction.from3DDataValue(out)));
        }
        BlockPos table = tag.contains("Table", 4) ? BlockPos.of(tag.getLong("Table")) : null, source = tag.contains("Source", 4) ? BlockPos.of(tag.getLong("Source")) : null;
        if (table != null && !near(expectedOwner, table) || source != null && !near(expectedOwner, source)) return null;
        boolean validRoute = tag.getBoolean("ValidRoute"), committed = tag.getBoolean("Committed");
        boolean footprintReady = tag.getBoolean("FootprintReady"); int footprintReason = tag.getInt("FootprintReason");
        if (footprintReason < 0 || footprintReason > 7 || expectedKind != CastingRegistry.Kind.FURNACE && (!footprintReady || footprintReason != 0 || tag.getBoolean("GrilleOpen")) || expectedKind == CastingRegistry.Kind.FURNACE && footprintReady != (footprintReason == 0) || !footprintReady && (validRoute || committed || tag.getBoolean("Burning")) || tag.getBoolean("GrilleOpen") && (amount > 0 || !input.isEmpty() && phase != Phase.TRANSFER.ordinal())) return null;
        if (validRoute && (route.isEmpty() || table == null || expectedKind != CastingRegistry.Kind.FURNACE) || !validRoute && (!route.isEmpty() || table != null) || committed && (material == 0 || expectedKind == CastingRegistry.Kind.BENCH || tag.getLong("CommitTick") < 0 || tag.getLong("CommitTick") > tag.getLong("Tick") || tag.getLong("Tick") - tag.getLong("CommitTick") > 1)) return null;
        UUID sourceEpoch = source != null && tag.hasUUID("SourceEpoch") ? tag.getUUID("SourceEpoch") : null;
        boolean ribbonPaused = tag.getBoolean("RibbonPaused");
        if (tag.contains("Batch") && !tag.hasUUID("Batch") || (committed || ribbonPaused) && !tag.hasUUID("Batch")) return null;
        if (ribbonPaused && (expectedKind != CastingRegistry.Kind.FURNACE || !validRoute || committed || phase != Phase.STALLED.ordinal() || material == 0 || targetAmount == 0 || amount + targetAmount > 100 || tag.getLong("CommitTick") < 0 || tag.getLong("CommitTick") > tag.getLong("Tick"))) return null;
        if (source != null && sourceEpoch == null || committed && expectedKind == CastingRegistry.Kind.FURNACE && !validRoute || committed && expectedKind == CastingRegistry.Kind.TABLE && source == null) return null;
        if (committed && phase != (expectedKind == CastingRegistry.Kind.FURNACE ? Phase.TRANSFER.ordinal() : Phase.FILLING.ordinal()) || !committed && phase == Phase.TRANSFER.ordinal()) return null;
        if (tag.getBoolean("Burning") && (expectedKind != CastingRegistry.Kind.FURNACE || !tag.getBoolean("Enabled"))) return null;
        return new CastingVisualState(tag.getUUID("Epoch"), tag.getLong("Sequence"), tag.getLong("Tick"), expectedKind, expectedOwner, temperature, fuel, progress, amount, status, material, flux, tag.getBoolean("Enabled"), tag.getBoolean("Burning"), tag.getBoolean("QueuedFuel"), Phase.values()[phase], input, mold, ready, validRoute, committed, tag.getLong("CommitTick"), route, table, source, sourceEpoch, footprintReady, footprintReason, tag.getBoolean("GrilleOpen"), inputStack, targetAmount, ribbonPaused, tag.hasUUID("Batch") ? tag.getUUID("Batch") : null, sourceAmount,furnace,moldStack,readyStack);
    }
    private static CompoundTag stackTag(CompoundTag tag,String key,String item){
        if(!tag.contains(key,10))return null;
        CompoundTag result=tag.getCompound(key);if(result.sizeInBytes()>16384)return null;
        ItemStack stack=ItemStack.of(result);
        if(result.isEmpty())return item.isEmpty()?result:null;
        if(!result.contains("id",8) || !result.contains("Count",1) || stack.isEmpty() || stack.getCount()>stack.getMaxStackSize() || !result.getString("id").equals(item))return null;
        return result;
    }
    private static boolean validFurnace(CompoundTag tag,CastingRegistry.Kind kind,BlockPos owner,int temperature){
        if(kind!=CastingRegistry.Kind.FURNACE)return tag.isEmpty();
        if(tag.sizeInBytes()>20000 || !tag.hasUUID("Assembly"))return false;
        for(String key:List.of("Height","Remaining","Duration","Blow","QueuedPortions","CapacityPortions"))if(!tag.contains(key,3))return false;
        for(String key:List.of("Multiblock","Lava"))if(!tag.contains(key,1))return false;
        if(!tag.contains("Degrees",6) || !tag.contains("Target",6) || !tag.contains("BurningInput",10))return false;
        if(tag.getBoolean("Hollow")){
            for(String key:List.of("BellowsSequence","BellowsStart","BellowsUntil"))if(!tag.contains(key,4))return false;
            if(!tag.contains("BellowsFrom",6) || !Double.isFinite(tag.getDouble("BellowsFrom")) || tag.getDouble("BellowsFrom")<0 || tag.getDouble("BellowsFrom")>2.5 || tag.getLong("BellowsSequence")<0)return false;
            long start=tag.getLong("BellowsStart"),until=tag.getLong("BellowsUntil");
            if(start==Long.MIN_VALUE?until!=Long.MIN_VALUE:start<0 || start>Long.MAX_VALUE-60 || until!=start+60)return false;
        }
        double degrees=tag.getDouble("Degrees"),target=tag.getDouble("Target");int height=tag.getInt("Height"),remaining=tag.getInt("Remaining"),duration=tag.getInt("Duration"),blow=tag.getInt("Blow");
        if(height<2 || height>4 || remaining<0 || duration<0 || remaining>duration || blow<0 || blow>60 || !Double.isFinite(degrees) || degrees<0 || degrees>1600 || (int)Math.floor(degrees)!=temperature || !Double.isFinite(target) || target<0 || target>1595)return false;
        int queued=tag.getInt("QueuedPortions"),capacity=tag.getInt("CapacityPortions");if(capacity!=height || queued<0 || queued+(remaining>0?1:0)>capacity)return false;
        CompoundTag input=tag.getCompound("BurningInput");
        if(input.sizeInBytes()>16384)return false;
        ItemStack stack=ItemStack.of(input);
        if(remaining>0 && (stack.isEmpty() || stack.getCount()!=1) || tag.getBoolean("Lava")!=stack.is(net.minecraft.world.item.Items.LAVA_BUCKET))return false;
        if(tag.contains("Outlet")){
            if(!tag.contains("Outlet",4) || !tag.contains("OutletDirection",3))return false;
            BlockPos outlet=BlockPos.of(tag.getLong("Outlet"));int facing=tag.getInt("OutletDirection");
            if(!near(owner,outlet) || facing<2 || facing>5)return false;
        }
        return true;
    }
    private static String itemId(CompoundTag tag, String key) { String value = tag.getString(key); return value.isEmpty() || value.length() <= 256 && net.minecraft.resources.ResourceLocation.tryParse(value) != null ? value : null; }
    private static boolean near(BlockPos a, BlockPos b) { return Math.abs((long)a.getX() - b.getX()) + Math.abs((long)a.getY() - b.getY()) + Math.abs((long)a.getZ() - b.getZ()) <= 24; }
    public boolean matchesRoute(Level level) {
        if (!validRoute || !footprintReady || !level.hasChunkAt(owner) || !CastingMachineBlock.validPair(level, owner) || !furnace.contains("Outlet",4)) return false;
        if(!(level.getBlockEntity(owner) instanceof CastingMachineEntity machine) || !machine.footprintReady())return false;
        Direction travel = Direction.from3DDataValue(furnace.getInt("OutletDirection"));
        BlockPos previous = BlockPos.of(furnace.getLong("Outlet"));
        for (int i = 0; i < route.size(); i++) {
            CastingPath.Segment segment = route.get(i); BlockPos next = i + 1 < route.size() ? route.get(i + 1).pos() : table;
            if (!previous.relative(travel).equals(segment.pos()) || !level.hasChunkAt(segment.pos())) return false;
            BlockState state = level.getBlockState(segment.pos());
            if (!state.is(CastingRegistry.PIPE.get()) || state.getValue(CastingPipeBlock.IN) != segment.in() || state.getValue(CastingPipeBlock.OUT) != segment.out() || segment.in() != travel.getOpposite() || !segment.pos().relative(segment.out()).equals(next)) return false;
            int neighbors = 0;
            for (Direction side : Direction.values()) {
                BlockPos neighbor = segment.pos().relative(side); if (!level.hasChunkAt(neighbor)) return false;
                BlockState adjacent = level.getBlockState(neighbor);
                boolean device = neighbor.equals(BlockPos.of(furnace.getLong("Outlet"))) || CastingPath.isOutputCell(level,neighbor) || adjacent.is(CastingRegistry.PIPE.get()) || adjacent.is(CastingRegistry.TABLE.get()) || adjacent.is(CastingRegistry.FURNACE.get()) && adjacent.getValue(CastingMachineBlock.LEGACY) && adjacent.getValue(CastingMachineBlock.HALF) == DoubleBlockHalf.UPPER;
                if (device) { if (!neighbor.equals(previous) && !neighbor.equals(next)) return false; neighbors++; }
            }
            if (neighbors != 2) return false; previous = segment.pos(); travel = segment.out();
        }
        return travel == Direction.DOWN && table != null && level.hasChunkAt(table) && level.getBlockState(table).is(CastingRegistry.TABLE.get());
    }
}
