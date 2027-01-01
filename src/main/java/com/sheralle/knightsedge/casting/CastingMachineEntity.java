package com.sheralle.knightsedge.casting;

import com.sheralle.knightsedge.registry.ModSounds;
import com.sheralle.knightsedge.util.ActionSoundGate;
import com.sheralle.knightsedge.util.ActionSoundGate.Action;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import java.util.*;

public final class CastingMachineEntity extends BlockEntity implements Container, MenuProvider {
    public final CastingRegistry.Kind kind;
    private NonNullList<ItemStack> items = NonNullList.withSize(4, ItemStack.EMPTY);
    private CompoundTag benchClient,publishedBench;
    private CompoundTag benchOutputMaterial=new CompoundTag();

    /** Projection of the sole paid workpiece/output; never loaded into client inventory slots. */
    static CompoundTag benchDisplay(CompoundTag input,CompoundTag paid,CompoundTag output,int hits,long hammerTick){
        CompoundTag tag=new CompoundTag();tag.putInt("Version",1);tag.putInt("Hits",hits);tag.putLong("HammerTick",hammerTick);
        CompoundTag work=(hits>0?paid:input).copy(),ready=output.copy();
        // Project one real unit, even when a container/older save legally retains a full stack.
        if(!work.isEmpty())work.putByte("Count",(byte)1);if(!ready.isEmpty())ready.putByte("Count",(byte)1);
        tag.put("Input",work);tag.put("Output",ready);return tag;
    }
    private CompoundTag benchPresentation(){
        CompoundTag tag=benchDisplay(CastingVisualState.displayStack(items.get(0)),CastingVisualState.displayStack(escrow),
            CastingVisualState.displayStack(items.get(2)),hits,nextHammerTick>=Action.HAMMER.ticks()?nextHammerTick-Action.HAMMER.ticks():Long.MIN_VALUE);
        if(!items.get(2).isEmpty() && !benchOutputMaterial.isEmpty())tag.put("OutputMaterial",benchOutputMaterial.copy());
        tag.putLong("Owner",worldPosition.asLong());tag.putUUID("Epoch",visualEpoch);tag.putLong("Sequence",visualSequence);
        tag.putLong("Tick",level==null?0:level.getGameTime());tag.putBoolean("Invalid",invalid);return tag;
    }
    public CompoundTag benchVisual(){return kind!=CastingRegistry.Kind.BENCH?new CompoundTag():level!=null && level.isClientSide?
        benchClient==null?new CompoundTag():benchClient.copy():benchPresentation();}
    public static boolean validBenchVisual(CompoundTag tag,BlockPos owner){
        if(tag.sizeInBytes()>50000 || !tag.contains("Version",3)||tag.getInt("Version")!=1 || !tag.contains("Owner",4)||tag.getLong("Owner")!=owner.asLong()
            || !tag.hasUUID("Epoch") || !tag.contains("Sequence",4)||tag.getLong("Sequence")<0 || !tag.contains("Tick",4)||tag.getLong("Tick")<0
            || !tag.contains("Invalid",1)||!tag.contains("Hits",3)||tag.getInt("Hits")<0||tag.getInt("Hits")>2 || !tag.contains("HammerTick",4)
            || tag.getLong("HammerTick")>tag.getLong("Tick"))return false;
        if(!tag.contains("Input",10) || !validBenchStack(tag.getCompound("Input"),"minecraft:deepslate")
            || !tag.contains("Output",10) || !validBenchStack(tag.getCompound("Output"),"knights_edge:spearhead_mold"))return false;
        if(tag.contains("OutputMaterial") && (!tag.contains("OutputMaterial",10) || tag.getCompound("Output").isEmpty()
            || tag.getCompound("OutputMaterial").isEmpty() || !validBenchStack(tag.getCompound("OutputMaterial"),"minecraft:deepslate")))return false;
        return tag.getInt("Hits")==0 || !tag.getCompound("Input").isEmpty();
    }
    private static boolean validBenchStack(CompoundTag stack,String id){
        return stack.sizeInBytes()<=16384 && (stack.isEmpty() || stack.contains("id",8) && stack.getString("id").equals(id)
            && stack.contains("Count",1) && stack.getByte("Count")==1);
    }
    private CompoundTag displayPacket(CastingVisualState state){
        CompoundTag tag=state.tag();if(kind==CastingRegistry.Kind.BENCH)tag.put("Bench",benchPresentation());return tag;
    }

    private CastingMoldCastingV009 tableCasting = new CastingMoldCastingV009();
    private CompoundTag tableClient, tablePublished;
    private long tableReceiptTick = Long.MIN_VALUE;
    private int tableCommitAmount;
    public long tablePresentationSequence(){return tableClient==null?-1:tableClient.getLong("Sequence");}
    public UUID tablePresentationEpoch(){return tableClient==null?new UUID(0,0):tableClient.getUUID("Epoch");}
    /** Read-only presentation, not a hydration path for paid inventories. */
    public CompoundTag tableVisual() {
        return level != null && level.isClientSide ? tableClient == null ? new CompoundTag() : tableClient.copy() : tablePresentation();
    }
    /** Safe read-only mold lookup for dynamic hollow collision shapes (no chunk loads or mutations). */
    public ResourceLocation installedMoldType() {
        if (kind != CastingRegistry.Kind.TABLE) return null;
        ItemStack mold;
        if (level != null && level.isClientSide) {
            mold = tableClient != null && tableClient.contains("Mold", 10) ? ItemStack.of(tableClient.getCompound("Mold")) : ItemStack.EMPTY;
        } else {
            mold = tableCasting.mold();
        }
        return mold.isEmpty() ? null : CastingMoldItem.type(mold);
    }
    private void syncTable() {
        if (kind != CastingRegistry.Kind.TABLE) return;
        items.set(0,tableCasting.mold());items.set(1,tableCasting.ready());
        items.set(2,ItemStack.EMPTY);items.set(3,ItemStack.EMPTY);
        amount=tableCasting.amount();progress=tableCasting.progress();pending=tableCasting.pending();
        content=tableCasting.content()==null?"":tableCasting.content().toString();
        recipeId=tableCasting.pinnedRecipe()==null?"":tableCasting.pinnedRecipe().toString();
        pinnedMold=tableCasting.pinnedMold()==null?"":tableCasting.pinnedMold().toString();
    }
    private ItemStack removeTable(int slot,int count) {
        if(invalid || count<1 || slot<0 || slot>1)return ItemStack.EMPTY;
        ItemStack result=slot==0?tableCasting.takeMold():tableCasting.takeReady(count);
        if(!result.isEmpty()){syncTable();changed(true);}return result;
    }
    int receiveFromV009(CastingProcessV009 source,long tick) {
        if(level==null || level.isClientSide || kind!=CastingRegistry.Kind.TABLE || invalid || isRemoved()
            || level.getBlockEntity(worldPosition)!=this || !getBlockState().is(CastingRegistry.TABLE.get()) || level.captureBlockSnapshots || level.restoringBlockSnapshots)return 0;
        int moved=tableCasting.receiveFrom(level,source,true,true,tick);
        if(moved>0){syncTable();changed(true);}return moved;
    }
    void receiptV009(BlockPos source,UUID epoch,long tick,int moved,int remaining) {
        receiptSource=source.immutable();receiptSourceEpoch=epoch;tableReceiptTick=tick;
        tableCommitAmount=moved;receiptSourceAmount=remaining;setChanged();publishVisual();
    }
    private boolean receiveLegacySource(CastingMachineEntity source) {
        if(kind!=CastingRegistry.Kind.TABLE || invalid || level==null || level.isClientSide
            || tableCasting.requiredAmount()-tableCasting.amount()<20 || source.amount<20 || source.batchInput.isEmpty() || source.batchInput.getCount()!=1)return false;
        ResourceLocation type=ResourceLocation.tryParse(source.content);if(type==null)return false;
        CastingReservoirV009 adapter=new CastingReservoirV009(100);
        CastingReservoirV009.Identity identity;
        try {identity=new CastingReservoirV009.Identity(type,source.batchInput,source.threshold);}
        catch(IllegalArgumentException badIdentity){return false;}
        if(!adapter.accept(identity,source.amount))return false;
        int moved=tableCasting.receiveFrom(level,adapter,level.getGameTime());
        if(moved!=0 && moved!=20)throw new IllegalStateException("Legacy source quantum changed");
        if(moved==0)return false;
        syncTable();return true;
    }
    private CompoundTag tablePresentation() {
        CompoundTag tag=new CompoundTag();tag.putInt("TableVisualVersion",1);tag.putLong("Owner",worldPosition.asLong());
        tag.putUUID("Epoch",visualEpoch);tag.putLong("Sequence",visualSequence);
        tag.putLong("Tick",level==null?0:level.getGameTime());tag.putBoolean("Invalid",invalid);
        tag.putBoolean("Legacy100",tableCasting.legacy());tag.putInt("Amount",tableCasting.amount());
        tag.putInt("RequiredAmount",tableCasting.requiredAmount());tag.putInt("Progress",tableCasting.progress());
        tag.putString("Content",tableCasting.content()==null?"":tableCasting.content().toString());
        tag.put("Mold",CastingVisualState.displayStack(tableCasting.mold()));
        tag.put("Pending",CastingVisualState.displayStack(tableCasting.pending()));
        tag.put("Ready",CastingVisualState.displayStack(tableCasting.ready()));
        var identity=tableCasting.castIdentity();tag.put("Raw",CastingVisualState.displayStack(identity==null?ItemStack.EMPTY:identity.raw()));
        tag.putLong("ReceiptTick",tableReceiptTick);tag.putInt("Committed",level!=null && tableReceiptTick>=0 && level.getGameTime()>=tableReceiptTick && level.getGameTime()-tableReceiptTick<=2?tableCommitAmount:0);tag.putInt("SourceAmount",receiptSourceAmount);
        if(receiptSource!=null && receiptSourceEpoch!=null){tag.putLong("Source",receiptSource.asLong());tag.putUUID("SourceEpoch",receiptSourceEpoch);}
        return tag;
    }
    private void readTableVisual(CompoundTag tag) {
        if(tag.sizeInBytes()>70000 || !tag.contains("TableVisualVersion",3) || tag.getInt("TableVisualVersion")!=1
            || !tag.contains("Owner",4) || tag.getLong("Owner")!=worldPosition.asLong() || !tag.hasUUID("Epoch")
            || !tag.contains("Sequence",4) || tag.getLong("Sequence")<0 || !tag.contains("Tick",4)
            || !tag.contains("Invalid",1) || !tag.contains("Legacy100",1) || !tag.contains("Amount",3)
            || !tag.contains("RequiredAmount",3) || tag.getInt("RequiredAmount")!=(tag.getBoolean("Legacy100")?100:200)
            || tag.getInt("Amount")<0 || tag.getInt("Amount")>tag.getInt("RequiredAmount")
            || !tag.contains("Progress",3) || tag.getInt("Progress")<0 || tag.getInt("Progress")>60
            || tag.getInt("Progress")>0 && tag.getInt("Amount")!=tag.getInt("RequiredAmount")
            || !tag.contains("ReceiptTick",4) || !tag.contains("Committed",3) || tag.getInt("Committed")<0 || tag.getInt("Committed")>20
            || !tag.contains("SourceAmount",3) || tag.getInt("SourceAmount")<0 || tag.getInt("SourceAmount")>600
            || !tag.contains("Content",8) || !tag.getString("Content").isEmpty() && CastingVisualState.material(tag.getString("Content"))==0)return;
        for(String name:new String[]{"Mold","Pending","Ready","Raw"})
            if(!tag.contains(name,10) || tag.getCompound(name).sizeInBytes()>16384)return;
        if(tag.contains("Source")){
            if(!tag.contains("Source",4) || !tag.hasUUID("SourceEpoch"))return;
            BlockPos source=BlockPos.of(tag.getLong("Source"));
            if(Math.abs((long)source.getX()-worldPosition.getX())>20 || Math.abs((long)source.getY()-worldPosition.getY())>20
                || Math.abs((long)source.getZ()-worldPosition.getZ())>20)return;
        }else if(tag.getInt("Committed")>0)return;
        UUID epoch=tag.getUUID("Epoch");if(retiredVisualEpochs.contains(epoch))return;
        if(tableClient!=null){
            UUID before=tableClient.getUUID("Epoch");
            if(before.equals(epoch) && tag.getLong("Sequence")<=tableClient.getLong("Sequence"))return;
            if(!before.equals(epoch)){
                if(tag.getLong("Tick")<tableClient.getLong("Tick"))return;
                retiredVisualEpochs.add(before);if(retiredVisualEpochs.size()>8)retiredVisualEpochs.remove(retiredVisualEpochs.iterator().next());
            }
        }
        tableClient=tag.copy();clientReceiptTick=level.getGameTime();
    }
    private void loadTableV009(CompoundTag tag) {
        tableCasting=new CastingMoldCastingV009();invalidPayload=null;invalid=false;items=NonNullList.withSize(4,ItemStack.EMPTY);
        revision=0;amount=progress=0;dropClaimed=false;lastDirectTick=tag.contains("LastDirectTick",4)?tag.getLong("LastDirectTick"):Long.MIN_VALUE;
        visualEpoch=UUID.randomUUID();visualSequence=0;tableClient=tablePublished=null;retiredVisualEpochs.clear();
        tableReceiptTick=Long.MIN_VALUE;tableCommitAmount=receiptSourceAmount=0;receiptSource=null;receiptSourceEpoch=null;
        try{
            if(!tag.contains("Version",3) || tag.getInt("Version")!=2 || !tag.contains("Kind",8) || !kind.name().equals(tag.getString("Kind"))
                || tag.contains("Invalid") && !tag.contains("Invalid",1)
                || !tag.contains("MoldCasting",10) || !tag.contains("Revision",3) || tag.getInt("Revision")<0)
                throw new IllegalArgumentException("Invalid table storage");
            CompoundTag receiver=tag.getCompound("MoldCasting");
            CastingMoldCastingV009 parsed=CastingMoldCastingV009.load(receiver);
            if(tag.getBoolean("Invalid") && !recoverableIdleTable(tag,receiver,parsed,worldPosition))
                throw new IllegalArgumentException("Quarantined table is not canonical nullable-ID failure");
            tableCasting=parsed;revision=tag.getInt("Revision");syncTable();
        }catch(RuntimeException badPayload){invalid=true;invalidPayload=tag.copy();status=5;}
    }

    /** No fluid/output or additional inventory can be recovered by this narrow migration. */
    static boolean recoverableIdleTable(CompoundTag tag,CompoundTag receiver,CastingMoldCastingV009 parsed,BlockPos position) {
        return recoverableIdleHeader(tag,position) && receiver.equals(tag.getCompound("MoldCasting"))
            && CastingMoldCastingV009.recoverableIdle(receiver,parsed);
    }
    static boolean recoverableIdleHeader(CompoundTag tag,BlockPos position) {
        if(!tag.contains("Version",3) || tag.getInt("Version")!=2 || !tag.contains("Kind",8) || !tag.getString("Kind").equals("TABLE")
            || !tag.contains("Invalid",1) || tag.getByte("Invalid")!=1 || !tag.contains("Revision",3) || tag.getInt("Revision")<0
            || !tag.contains("LastDirectTick",4) || !tag.contains("MoldCasting",10))return false;
        Set<String> allowed=Set.of("Version","Kind","Revision","LastDirectTick","MoldCasting","Invalid","id","x","y","z","keepPacked");
        if(!allowed.containsAll(tag.getAllKeys()) || tag.contains("keepPacked") && (!tag.contains("keepPacked",1) || tag.getBoolean("keepPacked")))return false;
        if(tag.contains("id") && (!tag.contains("id",8) || !tag.getString("id").equals("knights_edge:casting_table")))return false;
        if(tag.contains("x") || tag.contains("y") || tag.contains("z"))
            return tag.contains("x",3) && tag.contains("y",3) && tag.contains("z",3)
                && tag.getInt("x")==position.getX() && tag.getInt("y")==position.getY() && tag.getInt("z")==position.getZ();
        return true;
    }

    public int temperature, fuel, amount, progress, hits, selection, mode, revision, status;
    private int pendingHammerFeedback = -1;
    private UUID pendingHammerFeedbackPlayer;
    private long pendingHammerFeedbackTick = Long.MIN_VALUE;
    public final CastingHeat heat = new CastingHeat();
    public UUID assemblyId = UUID.randomUUID();
    public int assemblyHeight = 2;
    private long bellowsSequence,bellowsStart=Long.MIN_VALUE,bellowsUntil=Long.MIN_VALUE;
    private double bellowsFrom;
    private final List<ItemStack> fuelQueue = new ArrayList<>();
    private UUID hammerOwner;
    private boolean heldHammerWork;
    private long lastDirectTick = -1, lastExtensionTick = -1;
    public boolean multiblock() { return kind == CastingRegistry.Kind.FURNACE && getBlockState().hasProperty(CastingMachineBlock.LEGACY) && !getBlockState().getValue(CastingMachineBlock.LEGACY); }
    public boolean enabled, invalid, dropClaimed;
    public boolean footprintAuthorized;
    public int footprintReason = CastingFootprint.LEGACY;
    public String content = "", recipeId = "", pinnedMold = "";
    public int threshold = 20;
    public long nextHammerTick = -1, lastReceiveTick = -1, fullReceiptTick = -1;
    public ItemStack escrow = ItemStack.EMPTY, fluxEscrow = ItemStack.EMPTY, pending = ItemStack.EMPTY, lockedHammer = ItemStack.EMPTY;
    private CompoundTag invalidPayload;
    private CompoundTag placementRollbackTag,placementRollbackBefore;
    private UUID visualEpoch = UUID.randomUUID(), receiptSourceEpoch;
    private long visualSequence, lastCommitTick = -1, receiptTick = -1, clientReceiptTick = -1;
    private int lastCommitMaterial;
    // Presentation identity only, not an extra ingredient/inventory/refund entitlement.
    private ItemStack batchInput = ItemStack.EMPTY;
    private UUID displayBatch;
    private UUID lastCommitBatch;
    private int receiptSourceAmount;
    private boolean burnedThisTick;
    private BlockPos receiptSource;
    private boolean ticking;
    private CastingPath.Trace lastTrace = new CastingPath.Trace(List.of(), null);
    private CastingVisualState publishedVisual, clientVisual;
    private final LinkedHashSet<UUID> retiredVisualEpochs = new LinkedHashSet<>();
    public final ContainerData data = new ContainerData() {
        public int get(int i) { return switch (i) {
            case 0 -> temperature; case 1 -> fuel; case 2 -> amount; case 3 -> progress;
            case 4 -> hits; case 5 -> selection; case 6 -> mode; case 7 -> revision & 65535;
            case 8 -> revision >>> 16; case 9 -> status; case 10 -> enabled ? 1 : 0;
            case 11 -> threshold; case 12 -> footprintReason; default -> 0;
        }; }
        public void set(int i, int v) { switch (i) {
            case 0 -> temperature = v; case 1 -> fuel = v; case 2 -> amount = v; case 3 -> progress = v;
            case 4 -> hits = v; case 5 -> selection = v; case 6 -> mode = v;
            case 7 -> revision = (revision & 0xffff0000) | (v & 65535);
            case 8 -> revision = (revision & 65535) | ((v & 65535) << 16);
            case 9 -> status = v; case 10 -> enabled = v != 0; case 11 -> threshold = v; case 12 -> footprintReason = v;
        } }
        public int getCount() { return 13; }
    };
    public CastingMachineEntity(CastingRegistry.Kind kind, BlockPos pos, BlockState state) { super(CastingRegistry.BE.get(kind).get(), pos, state); this.kind = kind; }
    public Component getDisplayName() { return Component.translatable("block.knights_edge." + CastingRegistry.name(kind)); }
    public AbstractContainerMenu createMenu(int id, Inventory inv, Player player) { return new CastingMenu(id, inv, this); }
    public int getContainerSize() { return 4; }
    public boolean isEmpty() { return items.stream().allMatch(ItemStack::isEmpty); }
    public ItemStack getItem(int slot) { return kind==CastingRegistry.Kind.TABLE ? items.get(slot).copy() : items.get(slot); }
    public boolean locked() { return !escrow.isEmpty() || (kind == CastingRegistry.Kind.TABLE && (amount > 0 || !tableCasting.ready().isEmpty())); }
    public boolean canTake(int slot) { if(kind==CastingRegistry.Kind.TABLE)return false; return !invalid && !(kind == CastingRegistry.Kind.BENCH && hits > 0 && slot == 1) && !(kind == CastingRegistry.Kind.TABLE && amount > 0 && slot == 0); }
    public boolean canTakeItem(Container target, int slot, ItemStack stack) { return canTake(slot); }
    public ItemStack removeItem(int slot, int count) { if(kind==CastingRegistry.Kind.TABLE)return removeTable(slot,count); if (!canTake(slot)) return ItemStack.EMPTY; ItemStack out = ContainerHelper.removeItem(items, slot, count); if (!out.isEmpty()) changed(true); return out; }
    public ItemStack removeItemNoUpdate(int slot) { if(kind==CastingRegistry.Kind.TABLE)return removeTable(slot,Integer.MAX_VALUE); if (!canTake(slot)) return ItemStack.EMPTY; ItemStack out = items.get(slot); items.set(slot, ItemStack.EMPTY); changed(true); return out; }
    public void setItem(int slot, ItemStack stack) { if(kind==CastingRegistry.Kind.TABLE)return; if (!canTake(slot)) return; items.set(slot, stack); if (stack.getCount() > stack.getMaxStackSize()) stack.setCount(stack.getMaxStackSize()); changed(true); }
    public void clearContent() { if(kind==CastingRegistry.Kind.TABLE)return; if (locked()) return; items.clear(); changed(true); }
    public boolean stillValid(Player player) { return level != null && level == player.level() && !isRemoved() && level.getBlockEntity(worldPosition) == this && player.distanceToSqr(worldPosition.getX() + .5, worldPosition.getY() + .5, worldPosition.getZ() + .5) <= 64 && (kind != CastingRegistry.Kind.FURNACE || CastingMachineBlock.validPair(level, worldPosition)); }
    public boolean canPlaceItem(int slot, ItemStack stack) {
        if (invalid || level == null || !canTake(slot)) return false;
        return switch (kind) {
            case BENCH -> slot == 0 ? (!locked() && items.get(2).isEmpty() && stack.is(Items.DEEPSLATE) && CastingRecipe.all(level, CastingRecipe.Operation.MOLD).stream().anyMatch(r -> r.ingredient.test(stack))) : slot == 1 && stack.is(CastingRegistry.HAMMER.get());
            case TABLE -> false;
            case FURNACE -> slot >= 0 && slot <= 2 && inputDenial(slot, stack).isEmpty();
        };
    }
    public void changed(boolean actionRevision) {
        if (actionRevision) revision++;
        setChanged();
        if (!ticking) publishVisual();
    }
    private boolean outputFits(int slot, ItemStack result) { ItemStack current = items.get(slot); return !result.isEmpty() && (current.isEmpty() || ItemStack.isSameItemSameTags(current, result) && current.getCount() + result.getCount() <= Math.min(current.getMaxStackSize(), getMaxStackSize())); }
    private void output(int slot, ItemStack result) { if (items.get(slot).isEmpty()) items.set(slot, result.copy()); else items.get(slot).grow(result.getCount()); }
    public CastingRecipe benchRecipe() {
        if (level == null) return null;
        List<CastingRecipe> recipes = CastingRecipe.all(level, CastingRecipe.Operation.MOLD);
        return recipes.isEmpty() ? null : recipes.get(Math.floorMod(selection, recipes.size()));
    }
    public ItemStack preview() { if (!pending.isEmpty()) return pending.copy(); if (kind != CastingRegistry.Kind.BENCH) return ItemStack.EMPTY; CastingRecipe recipe = benchRecipe(); return recipe == null ? ItemStack.EMPTY : recipe.output(); }
    private CastingRecipe melting(ItemStack input) { return CastingRecipe.unique(level, CastingRecipe.Operation.MELT, r -> r.ingredient.test(input)); }
    private int physicalReason() {
        if (kind != CastingRegistry.Kind.FURNACE) return CastingFootprint.READY;
        if (level == null) return CastingFootprint.UNLOADED;
        if (multiblock()) return footprintAuthorized ? CastingAssembly.readiness(this,false) : CastingFootprint.LEGACY;
        int actual = CastingFootprint.readiness(level, worldPosition);
        if (footprintAuthorized && actual == CastingFootprint.READY || actual == CastingFootprint.UNLOADED || actual == CastingFootprint.BOUNDARY || actual == CastingFootprint.INCOMPLETE) return actual;
        int candidate = CastingFootprint.preflight(level, worldPosition, getBlockState().getValue(CastingMachineBlock.FACING), null, ItemStack.EMPTY, Direction.UP, true);
        if (candidate != CastingFootprint.READY) return candidate;
        return footprintReason == CastingFootprint.DENIED ? CastingFootprint.DENIED : footprintAuthorized ? actual : CastingFootprint.LEGACY;
    }
    public boolean footprintReady() {
        if(kind!=CastingRegistry.Kind.FURNACE)return true;
        if(level==null)return false;
        if(multiblock())return footprintAuthorized && CastingAssembly.readiness(this,false)==CastingFootprint.READY;
        return (level.isClientSide?footprintReason==CastingFootprint.READY:footprintAuthorized) && CastingFootprint.readiness(level,worldPosition)==CastingFootprint.READY;
    }
    private String inputDenial(int slot, ItemStack stack) {
        if (kind != CastingRegistry.Kind.FURNACE || invalid || level == null || !CastingMachineBlock.validPair(level, worldPosition)) return "casting.knights_edge.msg.m_invalid";
        if (!footprintReady()) return "casting.knights_edge.msg.m_blocked";
        if(slot==2 && storedFuelPortions()>=fuelCapacity())return "casting.knights_edge.msg.m_fuel_queue_full";
        if (slot == 0) {
            CastingRecipe recipe = melting(stack);
            if (recipe == null) return "casting.knights_edge.msg.m_not_processable";
            if (!escrow.isEmpty() || amount != 0) return "casting.knights_edge.msg.m_busy_or_liquid";
            if (temperature < recipe.temperature) return "casting.knights_edge.msg.m_heat_first";
        } else if (slot == 1 && !stack.is(CastingRegistry.FLUX.get()) || slot == 2 && CastingHeat.burnTime(stack) == 0) return "casting.knights_edge.msg.m_port_rejects";
        return "";
    }
    public boolean insertHeld(ServerPlayer player, InteractionHand hand, CastingPorts.Port port, int expectedRevision) {
        ItemStack held = player.getItemInHand(hand);
        if (level == null || level.isClientSide) return false;
        if (expectedRevision != revision || !stillValid(player) || CastingHollow.busy(level,worldPosition) || invalid || !player.mayBuild() || !level.mayInteract(player, worldPosition)) {
            player.displayClientMessage(Component.translatable("casting.knights_edge.msg.m_state_changed"), true); return false;
        }
        int slot = port == CastingPorts.Port.FUEL && CastingHeat.burnTime(held) > 0 ? 2 : held.is(CastingRegistry.FLUX.get()) ? 1 : 0;
        CastingPorts.Port expected = slot == 2 ? CastingPorts.Port.FUEL : slot == 1 ? CastingPorts.Port.FLUX : CastingPorts.Port.MATERIAL;
        String denial = port != expected ? "casting.knights_edge.msg.m_port_mismatch" : inputDenial(slot, held);
        if (denial.isEmpty() && (held.isEmpty() || held.getCount() > held.getMaxStackSize())) denial = "casting.knights_edge.msg.m_bad_stack";
        if (denial.isEmpty() && slot == 2 && held.is(Items.LAVA_BUCKET) && (heat.remaining != 0 || !items.get(2).isEmpty() || !fuelQueue.isEmpty())) denial = "casting.knights_edge.msg.m_fuel_present";
        if (denial.isEmpty() && slot == 2 && !held.is(Items.LAVA_BUCKET) && storedFuelPortions() >= fuelCapacity()) denial = "casting.knights_edge.msg.m_fuel_full";
        if (denial.isEmpty() && slot != 2 && !outputFits(slot, held.copyWithCount(1))) denial = "casting.knights_edge.msg.m_input_full";
        if (!denial.isEmpty()) { player.displayClientMessage(Component.translatable(denial), true); return false; }
        Action soundAction = slot == 2 ? held.is(Items.LAVA_BUCKET) ? Action.LAVA : Action.SOLID_FUEL
                : slot == 0 ? ModSounds.materialAction(held) : null;
        if (soundAction != null && !ActionSoundGate.ready(level,worldPosition,level.getGameTime())) return false;
        ItemStack inserted = held.copyWithCount(1);
        if (slot == 2) {
            if (inserted.is(Items.LAVA_BUCKET)) {
                if (!heat.start(inserted)) return false;
                fuel = heat.displayFuel();
                if (!player.isCreative()) player.setItemInHand(hand, new ItemStack(Items.BUCKET));
            } else {
                queueFuel(inserted);
                if (!player.isCreative()) held.shrink(1);
            }
        } else {
            output(slot, inserted);
            if (!player.isCreative()) held.shrink(1);
        }
        if (soundAction != null) ActionSoundGate.succeeded(level,worldPosition,level.getGameTime(),soundAction);
        if (slot == 2) ModSounds.play(level, worldPosition,
                inserted.is(Items.LAVA_BUCKET) ? ModSounds.FUEL_LAVA_POUR : ModSounds.FUEL_SOLID_INSERT);
        else if (slot == 0) ModSounds.playMaterialDrop(level, worldPosition, inserted);
        changed(true); return true;
    }
    // H2/H3/H4 hold2/3/4 single-item portions INCLUDING the active firebox portion.
    public int fuelCapacity() { return assemblyHeight; }
    private int storedFuelPortions(){return queuedFuelUnits()+(heat.remaining>0?1:0);}
    private int queuedFuelUnits() { return items.get(2).getCount() + fuelQueue.stream().mapToInt(ItemStack::getCount).sum(); }
    private void queueFuel(ItemStack unit) {
        if(items.get(2).isEmpty()){items.set(2,unit);return;}
        if(ItemStack.isSameItemSameTags(items.get(2),unit) && items.get(2).getCount()<items.get(2).getMaxStackSize()){items.get(2).grow(1);return;}
        for(ItemStack stack:fuelQueue)if(ItemStack.isSameItemSameTags(stack,unit) && stack.getCount()<stack.getMaxStackSize()){stack.grow(1);return;}
        fuelQueue.add(unit);
    }
    public boolean blow(ServerPlayer player,int expectedRevision) {
        if(level==null || level.isClientSide)return false;
        String denial=null;
        if(kind!=CastingRegistry.Kind.FURNACE || invalid || !stillValid(player))denial="casting.knights_edge.msg.m_bellows_bad_furnace";
        else if(!player.mayBuild() || !level.mayInteract(player,worldPosition))denial="casting.knights_edge.msg.m_bellows_no_perm";
        else if(CastingHollow.busy(level,worldPosition) || level.captureBlockSnapshots || level.restoringBlockSnapshots)denial="casting.knights_edge.msg.m_furnace_changing";
        else if(expectedRevision!=revision)denial="casting.knights_edge.msg.m_bellows_changed";
        else if(!footprintReady())denial="casting.knights_edge.msg.m_incomplete_unowned";
        else if(lastDirectTick==level.getGameTime())denial="casting.knights_edge.msg.m_tick_busy";
        if(denial!=null){player.displayClientMessage(Component.translatable(denial),true);return false;}
        CastingHollow.rememberBellows(this);
        bellowsFrom=bellowsPull(0);bellowsStart=level.getGameTime();bellowsUntil=bellowsStart+CastingBellowsV009.DURATION;bellowsSequence++;
        CastingHollow.rememberBellows(this);
        lastDirectTick=level.getGameTime();heat.refreshBlow();changed(true);

        return true;
    }
    public double bellowsPull(float partialTick){
        if(level==null)return 0;long start=bellowsStart,until=bellowsUntil;double from=bellowsFrom;
        if(level.isClientSide){
            var state=visual();if(state==null || Math.abs(level.getGameTime()-state.tick())>2)return 0;
            var f=state.furnace();start=f.getLong("BellowsStart");until=f.getLong("BellowsUntil");from=f.getDouble("BellowsFrom");
        }
        return bellowsPose(start,until,from,(double)level.getGameTime()+(Float.isFinite(partialTick)?Math.max(0,Math.min(1,partialTick)):0));
    }
    BellowsMotion bellowsMotion(){return new BellowsMotion(bellowsStart,bellowsUntil,bellowsFrom);}
    record BellowsMotion(long start,long until,double from){
        double pull(double tick){return bellowsPose(start,until,from,tick);}
    }
    private static double bellowsPose(long start,long until,double from,double tick){
        double age=tick-start;if(start==Long.MIN_VALUE || until!=start+CastingBellowsV009.DURATION)return 0;
        return CastingBellowsV009.pull(age,from);
    }
    private static double smooth(double t){return t*t*t*(t*(t*6-15)+10);}
    public boolean extend(ServerPlayer player,InteractionHand hand,BlockPos clicked) {
        if(level==null || CastingHollow.busy(level,worldPosition) || lastExtensionTick==level.getGameTime())return false;
        lastExtensionTick=level.getGameTime();
        boolean result=CastingAssembly.extend(this,player,hand,clicked);
        if(!result)player.displayClientMessage(Component.translatable("casting.knights_edge.msg.m_extend_failed"),true);
        return result;
    }
    private void give(ServerPlayer player,int slot) {
        ItemStack stack=items.get(slot);if(stack.isEmpty())return;
        items.set(slot,ItemStack.EMPTY);
        if(kind==CastingRegistry.Kind.FURNACE && slot==2 && !fuelQueue.isEmpty())items.set(2,fuelQueue.remove(0));
        changed(true);
        player.getInventory().add(stack);if(!stack.isEmpty())player.drop(stack,false);
    }
    public boolean directUse(ServerPlayer player,InteractionHand hand,CastingPorts.Port port,int expectedRevision) {
        if(level==null || level.isClientSide || level.captureBlockSnapshots || level.restoringBlockSnapshots || CastingHollow.busy(level,worldPosition) || invalid || revision!=expectedRevision || !stillValid(player) || !player.mayBuild() || !level.mayInteract(player,worldPosition) || lastDirectTick==level.getGameTime())return false;
        lastDirectTick=level.getGameTime();ItemStack held=player.getItemInHand(hand);
        if(kind==CastingRegistry.Kind.FURNACE){
            if(held.isEmpty()){
                if(player.isShiftKeyDown()){
                    int slot=port==CastingPorts.Port.FLUX?1:port==CastingPorts.Port.FUEL?2:0;
                    if(slot==2 && items.get(2).isEmpty())slot=3;
                    if(canTake(slot))give(player,slot);
                    return true;
                }
                boolean forming=multiblock() && !footprintReady();
                if(forming && !CastingAssembly.form(this,player)){player.displayClientMessage(Component.translatable("casting.knights_edge.msg.m_form_failed"),true);return false;}
                enabled=forming || !enabled;changed(true);return true;
            }
            return insertHeld(player,hand,port,expectedRevision);
        }
        if(kind==CastingRegistry.Kind.TABLE){
            if(held.isEmpty()){
                ItemStack result=removeTable(player.isShiftKeyDown()?0:1,Integer.MAX_VALUE);
                if(result.isEmpty())return false;
                if(!player.getInventory().add(result))player.drop(result,false);return true;
            }
            if(!tableCasting.installMold(held,player.isCreative()))return false;
            syncTable();changed(true);return true;
        }
        if(held.is(CastingRegistry.HAMMER.get())){
            if(!player.isShiftKeyDown() || hits!=0)return false;
            mode=1;List<CastingRecipe> choices=CastingRecipe.all(level,CastingRecipe.Operation.MOLD);
            if(!choices.isEmpty())selection=(selection+1)%choices.size();changed(true);
            var chosen=benchRecipe();
            if(chosen==null)player.displayClientMessage(Component.translatable("casting.knights_edge.msg.m_no_mold_recipe"),true);
            else {
                String key=CastingRegistry.id("gehead").equals(chosen.moldType)
                    ?"casting.knights_edge.msg.mold_selected_ge":"casting.knights_edge.msg.mold_selected_spear";
                player.displayClientMessage(Component.translatable(key),true);
                level.playSound(null,worldPosition,net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(),net.minecraft.sounds.SoundSource.BLOCKS,0.45F,1.25F);
            }
            return true;
        }
        if(held.isEmpty()){if(player.isShiftKeyDown() && hits==0)give(player,0);else give(player,2);return true;}
        if(hits!=0 || !items.get(0).isEmpty())return false;
        if(!items.get(2).isEmpty()){
            player.displayClientMessage(Component.translatable("casting.knights_edge.msg.bench_remove_mold_first"),true);
            return false;
        }
        if(!held.is(Items.DEEPSLATE) || CastingRecipe.all(level,CastingRecipe.Operation.MOLD).stream().noneMatch(r->r.ingredient.test(held)))return false;
        if(!ActionSoundGate.ready(level,worldPosition,level.getGameTime()))return false;
        mode=1;ItemStack inserted=held.copyWithCount(1);items.set(0,inserted);if(!player.isCreative())held.shrink(1);changed(true);
        ActionSoundGate.succeeded(level,worldPosition,level.getGameTime(),Action.STONE);
        ModSounds.playMaterialDrop(level,worldPosition,inserted);return true;
    }
    public boolean hammerHeld(ServerPlayer player,int expectedRevision) {
        if(kind!=CastingRegistry.Kind.BENCH || level==null || level.isClientSide || level.captureBlockSnapshots || level.restoringBlockSnapshots || invalid || revision!=expectedRevision || !stillValid(player) || !player.mayBuild() || !level.mayInteract(player,worldPosition) || !player.mayUseItemAt(worldPosition,Direction.UP,player.getMainHandItem()) || level.getGameTime()<nextHammerTick)return false;
        ItemStack hammer=player.getMainHandItem();
        if(!hammer.is(CastingRegistry.HAMMER.get()) || hammer.getCount()!=1 || hammer.getDamageValue()>=hammer.getMaxDamage())return false;
        if(!ActionSoundGate.ready(level,worldPosition,level.getGameTime()))return false;
        if(hits==0){
            if(!items.get(2).isEmpty()){
                player.displayClientMessage(Component.translatable("casting.knights_edge.msg.bench_remove_mold_first"),true);
                return false;
            }
            CastingRecipe recipe=benchRecipe();if(recipe==null || !items.get(0).is(Items.DEEPSLATE) || !recipe.ingredient.test(items.get(0)) || !outputFits(2,recipe.output()))return false;
            escrow=items.get(0).split(1);pending=recipe.output();recipeId=recipe.getId().toString();lockedHammer=hammer.copy();hammerOwner=player.getUUID();heldHammerWork=true;
        }else{
            if(!heldHammerWork){
                // A saved pre-direct bench has a paid hammer still in slot1. Hand it back first;
                // ownership conversion never consumes/refunds the already reserved iron.
                if(!items.get(1).isEmpty()){heldHammerWork=true;hammerOwner=player.getUUID();give(player,1);return false;}
                heldHammerWork=true;hammerOwner=player.getUUID();
            }
            // Work belongs to the bench. Any authorized player may continue with a real
            // usable held hammer; only the completing player's hammer wears once.
            lockedHammer=hammer.copy();hammerOwner=player.getUUID();
        }
        if(hits==2 && !outputFits(2,pending))return false;
        hits++;nextHammerTick=level.getGameTime()+Action.HAMMER.ticks();
        pendingHammerFeedback = hits;
        pendingHammerFeedbackPlayer = player.getUUID();
        pendingHammerFeedbackTick = level.getGameTime();
        if(hits==3){
            benchOutputMaterial=CastingVisualState.displayStack(escrow);
            output(2,pending);hammer.setDamageValue(hammer.getDamageValue()+1);
            if(hammer.getDamageValue()>=hammer.getMaxDamage()){hammer.shrink(1);player.broadcastBreakEvent(InteractionHand.MAIN_HAND);}
            hits=0;escrow=pending=lockedHammer=ItemStack.EMPTY;recipeId="";hammerOwner=null;heldHammerWork=false;
        }
        ActionSoundGate.succeeded(level,worldPosition,level.getGameTime(),Action.HAMMER);
        status=0;changed(true);ModSounds.play(level,worldPosition,ModSounds.HAMMER_DEEPSLATE);return true;
    }
    public void action(ServerPlayer player, int action, int expectedRevision) {
        // Kept for registered packet compatibility; direct native world interactions replace menus.
    }
    public void onLoad(){super.onLoad();if(kind==CastingRegistry.Kind.FURNACE)CastingProjection.standalone(level,worldPosition);}
    public static void tick(Level level, BlockPos pos, BlockState state, CastingMachineEntity machine) {
        if (level.isClientSide) return;
        machine.ticking = true;
        machine.burnedThisTick = false;
        try {
            if (CastingHollow.busy(level,pos)) return;
            if (machine.invalid) { CastingProjection.refresh(machine,false,null); machine.lastTrace = new CastingPath.Trace(List.of(), null); return; }
            if (machine.kind == CastingRegistry.Kind.FURNACE) {
                if(machine.multiblock())CastingAssembly.repairBindings(machine);
                if (!CastingMachineBlock.validPair(level, pos)) { machine.lastTrace = new CastingPath.Trace(List.of(), null); level.scheduleTick(pos, state.getBlock(), 1); return; }
                int reason = machine.physicalReason();
                CastingProjection.refresh(machine,reason==CastingFootprint.READY,null);
                if (!machine.multiblock() && machine.footprintAuthorized && reason == CastingFootprint.CONFLICT && level.getGameTime() % 20 == 0 && CastingFootprint.repair(level, pos, null, Direction.UP)) reason = CastingFootprint.READY;
                if (machine.footprintReason != reason) { machine.footprintReason = reason; machine.changed(true); }
                if (reason != CastingFootprint.READY) { machine.heat.tick(machine.enabled,false);machine.temperature=(int)Math.floor(machine.heat.degrees);machine.fuel=machine.heat.displayFuel();machine.setChanged();machine.lastTrace = new CastingPath.Trace(List.of(), null); machine.lastCommitTick = -1; machine.status = 3; return; }
                machine.furnaceTick();
            } else if (machine.kind == CastingRegistry.Kind.TABLE) machine.tableTick();
            if(machine.pendingHammerFeedback >= 0 && machine.pendingHammerFeedbackTick < level.getGameTime()) {
                ServerPlayer target = level.getServer().getPlayerList().getPlayer(machine.pendingHammerFeedbackPlayer);
                if(target != null && target.isAlive() && target.serverLevel().getBlockEntity(machine.worldPosition) == machine)
                    target.connection.send(new ClientboundSystemChatPacket(Component.literal(machine.pendingHammerFeedback+"/3"), true));
                machine.pendingHammerFeedback = -1;
                machine.pendingHammerFeedbackPlayer = null;
                machine.pendingHammerFeedbackTick = Long.MIN_VALUE;
            }
        } finally { machine.ticking = false; if(machine.kind==CastingRegistry.Kind.FURNACE && machine.footprintReason==CastingFootprint.READY)CastingHollow.rememberBellows(machine); machine.publishVisual(); }
    }
    private void furnaceTick() {
        int oldTemp = temperature, oldFuel = fuel;
        if(items.get(2).isEmpty() && !fuelQueue.isEmpty())items.set(2,fuelQueue.remove(0));
        if(enabled && heat.remaining==0 && !items.get(2).isEmpty()){
            ItemStack unit=items.get(2).copyWithCount(1);ItemStack remainder=unit.getCraftingRemainingItem();
            if((remainder.isEmpty() || outputFits(3,remainder)) && heat.start(unit)){items.get(2).shrink(1);if(!remainder.isEmpty())output(3,remainder);changed(true);}
        }
        burnedThisTick=heat.tick(enabled,true);temperature=(int)Math.floor(heat.degrees);fuel=heat.displayFuel();
        if (temperature != oldTemp || fuel != oldFuel || burnedThisTick) setChanged();
        status = 0;
        if (enabled && escrow.isEmpty() && amount == 0) {
            CastingRecipe recipe = melting(items.get(0));
            if (recipe != null) {
                threshold = recipe.temperature;
                if (temperature < threshold) status = 1;
                else if (!items.get(1).is(CastingRegistry.FLUX.get())) status = 2;
                else {
                    escrow = items.get(0).split(1); batchInput = escrow.copy(); displayBatch = UUID.randomUUID(); fluxEscrow = items.get(1).split(1); recipeId = recipe.getId().toString(); content = recipe.content.toString(); threshold = recipe.temperature; progress = 0; changed(true);
                }
            }
        }
        if (enabled && !escrow.isEmpty()) {
            if (temperature >= threshold) progress++; else status = 1;
            if (progress >= 100) { amount = 100; escrow = fluxEscrow = ItemStack.EMPTY; progress = 0; changed(true); }
        }
        if (enabled && amount > 0 || lastTrace == null || Math.floorMod(level.getGameTime(), 20) == 0)
            lastTrace = CastingPath.trace(level, worldPosition);
        if (enabled && amount > 0) {
            CastingMachineEntity target = lastTrace.table();
            if (target != null && target.receiveLegacySource(this)) {
                // Neither owner emits callbacks until both balances are committed.
                lastCommitMaterial = CastingVisualState.material(content); lastCommitTick = level.getGameTime();
                target.receiptSource = worldPosition.immutable(); target.receiptSourceEpoch = visualEpoch; target.receiptTick = lastCommitTick;
                target.tableReceiptTick=lastCommitTick;target.tableCommitAmount=20;
                target.batchInput = batchInput.copy();
                if (displayBatch == null) displayBatch = UUID.randomUUID();
                target.displayBatch = displayBatch;
                lastCommitBatch = displayBatch;
                amount -= 20; if (amount == 0) { content = recipeId = ""; }
                target.receiptSourceAmount = amount;
                revision++; target.revision++; setChanged(); target.setChanged();
                changed(false); target.changed(false);
            }
            else status = 3;
        }
        if (oldTemp != temperature || oldFuel != fuel || !escrow.isEmpty()) changed(false);
    }
    private void tableTick() {
        int before=tableCasting.amount(),ticks=tableCasting.progress();ItemStack output=tableCasting.ready();
        tableCasting.tick(level.getGameTime());syncTable();
        if(before!=amount || ticks!=progress || !ItemStack.matches(output,tableCasting.ready()))changed(true);
    }
    public ItemStack claimDrop() {
        if (dropClaimed || CastingHollow.busy(level,worldPosition)) return ItemStack.EMPTY;
        ItemStack stack = dropSnapshot(); dropClaimed = true; return stack;
    }
    public ItemStack dropSnapshot() {
        if (dropClaimed || CastingHollow.busy(level,worldPosition)) return ItemStack.EMPTY;
        ItemStack stack = new ItemStack(CastingRegistry.block(kind).get());
        stack.getOrCreateTag().put("CastingPayload", saveWithoutMetadata());
        return stack;
    }
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        if(kind==CastingRegistry.Kind.TABLE && invalidPayload==null){
            tag.putInt("Version",2);tag.putString("Kind",kind.name());tag.putInt("Revision",revision);
            tag.putLong("LastDirectTick",lastDirectTick);tag.put("MoldCasting",tableCasting.save());return;
        }
        if (invalidPayload != null) { tag.merge(invalidPayload.copy()); tag.putBoolean("Invalid", true); return; }
        tag.putInt("Version", 1); tag.putString("Kind", kind.name()); ContainerHelper.saveAllItems(tag, items);
        tag.putInt("Temperature", temperature); tag.putInt("Fuel", fuel); tag.putInt("Amount", amount); tag.putInt("Progress", progress);
        tag.putInt("Hits", hits); tag.putInt("Selection", selection); tag.putInt("Mode", mode); tag.putInt("Revision", revision);
        tag.putInt("Threshold", threshold); tag.putBoolean("Enabled", enabled); tag.putBoolean("Invalid", invalid);
        if (kind == CastingRegistry.Kind.FURNACE) tag.putBoolean("FootprintV005", footprintAuthorized);
        tag.putString("Content", content); tag.putString("Recipe", recipeId); tag.putString("Mold", pinnedMold);
        tag.putLong("NextHammerTick", nextHammerTick); tag.putLong("FullReceiptTick", fullReceiptTick); tag.putLong("LastReceiveTick", lastReceiveTick);
        tag.put("Escrow", escrow.save(new CompoundTag())); tag.put("FluxEscrow", fluxEscrow.save(new CompoundTag()));
        tag.put("Pending", pending.save(new CompoundTag())); tag.put("LockedHammer", lockedHammer.save(new CompoundTag()));
        if(kind==CastingRegistry.Kind.BENCH && !items.get(2).isEmpty() && !benchOutputMaterial.isEmpty())tag.put("BenchOutputMaterial",benchOutputMaterial.copy());
        if (!batchInput.isEmpty()) tag.put("DisplayInput", batchInput.save(new CompoundTag()));
        if (displayBatch != null) tag.putUUID("DisplayBatch", displayBatch);
        if(kind==CastingRegistry.Kind.FURNACE){
            tag.put("HeatV003",heat.save());tag.putUUID("Assembly",assemblyId);tag.putInt("AssemblyHeight",assemblyHeight);
            net.minecraft.nbt.ListTag queue=new net.minecraft.nbt.ListTag();for(ItemStack stack:fuelQueue)queue.add(stack.save(new CompoundTag()));tag.put("FuelQueue",queue);
        }
        tag.putBoolean("HeldHammerWork",heldHammerWork);if(hammerOwner!=null)tag.putUUID("HammerOwner",hammerOwner);
    }
    // Only the native placement rollback's exact tag may preserve this live ledger.
    // No controller data is changed before rebuild accepts; event-authored changes stay live.
    void withPlacementRollbackTag(CompoundTag tag,CompoundTag before,Runnable restore) {
        CompoundTag previous=placementRollbackTag,previousBefore=placementRollbackBefore;
        placementRollbackTag=tag;placementRollbackBefore=before;
        try { restore.run(); } finally { placementRollbackTag=previous;placementRollbackBefore=previousBefore; }
    }
    public void load(CompoundTag tag) {
        if(tag!=null && tag==placementRollbackTag && level!=null && !level.isClientSide
            && level.restoringBlockSnapshots && CastingHollow.busy(level,worldPosition)
            && !isRemoved() && level.getBlockEntity(worldPosition)==this){
            // Recheck at the actual load, after native setBlock callbacks. Event-edited tags must load.
            CompoundTag data=tag.copy();data.remove("id");data.remove("x");data.remove("y");data.remove("z");
            if(placementRollbackBefore!=null && placementRollbackBefore.equals(data))return;
        }
        CastingHollow.forgetPoses(this);
        super.load(tag);
        if(kind==CastingRegistry.Kind.TABLE && tag.getInt("Version")!=1){loadTableV009(tag);return;}
        tableCasting=new CastingMoldCastingV009();tableClient=tablePublished=null;tableReceiptTick=Long.MIN_VALUE;tableCommitAmount=0;
        bellowsSequence=0;bellowsStart=Long.MIN_VALUE;bellowsUntil=Long.MIN_VALUE;bellowsFrom=0;
        items = NonNullList.withSize(4, ItemStack.EMPTY); ContainerHelper.loadAllItems(tag, items);
        CompoundTag savedSlate=tag.getCompound("BenchOutputMaterial");
        benchOutputMaterial=kind==CastingRegistry.Kind.BENCH && !items.get(2).isEmpty() && validBenchStack(savedSlate,"minecraft:deepslate")
            ? savedSlate.copy() : new CompoundTag();
        temperature = tag.getInt("Temperature"); fuel = tag.getInt("Fuel"); amount = tag.getInt("Amount"); progress = tag.getInt("Progress");
        hits = tag.getInt("Hits"); selection = tag.getInt("Selection"); mode = tag.getInt("Mode"); revision = tag.getInt("Revision"); threshold = tag.getInt("Threshold"); enabled = tag.getBoolean("Enabled");
        footprintAuthorized = tag.contains("FootprintV005", 1) && tag.getBoolean("FootprintV005"); footprintReason = CastingFootprint.LEGACY;
        content = tag.getString("Content"); recipeId = tag.getString("Recipe"); pinnedMold = tag.getString("Mold");
        nextHammerTick = tag.getLong("NextHammerTick"); fullReceiptTick = tag.getLong("FullReceiptTick"); lastReceiveTick = tag.getLong("LastReceiveTick");
        escrow = ItemStack.of(tag.getCompound("Escrow")); fluxEscrow = ItemStack.of(tag.getCompound("FluxEscrow")); pending = ItemStack.of(tag.getCompound("Pending")); lockedHammer = ItemStack.of(tag.getCompound("LockedHammer"));
        batchInput = ItemStack.of(tag.getCompound("DisplayInput"));
        displayBatch = tag.hasUUID("DisplayBatch") ? tag.getUUID("DisplayBatch") : null;
        if (!batchInput.isEmpty()) batchInput.setCount(1);
        if (batchInput.isEmpty() && !escrow.isEmpty()) batchInput = escrow.copy();
        burnedThisTick = false;
        assemblyId=tag.hasUUID("Assembly")?tag.getUUID("Assembly"):UUID.randomUUID();assemblyHeight=tag.contains("AssemblyHeight",3)?tag.getInt("AssemblyHeight"):2;
        fuelQueue.clear();boolean heatInvalid=false;
        if(kind==CastingRegistry.Kind.FURNACE){
            if(tag.contains("HeatV003"))heatInvalid=!tag.contains("HeatV003",10) || !heat.load(tag.getCompound("HeatV003"));
            else heat.loadLegacy(temperature,fuel);
            if(tag.contains("FuelQueue")){
                if(!tag.contains("FuelQueue",9))heatInvalid=true;
                else {var raw=(net.minecraft.nbt.ListTag)tag.get("FuelQueue");var queue=tag.getList("FuelQueue",10);if(!raw.isEmpty() && raw.getElementType()!=10 || raw.size()>192)heatInvalid=true;else for(int i=0;i<queue.size();i++){ItemStack stack=ItemStack.of(queue.getCompound(i));if(stack.isEmpty() || stack.getCount()>stack.getMaxStackSize())heatInvalid=true;else fuelQueue.add(stack);}}
            }
            if(assemblyHeight<2 || assemblyHeight>4 || storedFuelPortions()>fuelCapacity())heatInvalid=true;
            if(!heatInvalid){temperature=(int)Math.floor(heat.degrees);fuel=heat.displayFuel();}
        }
        heldHammerWork=tag.getBoolean("HeldHammerWork");hammerOwner=tag.hasUUID("HammerOwner")?tag.getUUID("HammerOwner"):null;
        lastDirectTick=lastExtensionTick=-1;
        invalid = heatInvalid || tag.getBoolean("Invalid") || tag.getInt("Version") != 1 || !kind.name().equals(tag.getString("Kind")) || temperature < 0 || temperature > 1600 || fuel < 0 || fuel > 1000 || amount < 0 || amount > 100 || amount % 20 != 0 || hits < 0 || hits > 2 || mode < 0 || mode > 1 || selection < 0 || progress < 0 || progress > (kind == CastingRegistry.Kind.FURNACE ? 99 : 60);
        if (items.stream().anyMatch(stack -> !stack.isEmpty() && (stack.getCount() < 1 || stack.getCount() > stack.getMaxStackSize()))) invalid = true;
        if (kind == CastingRegistry.Kind.BENCH && !items.get(3).isEmpty() || kind == CastingRegistry.Kind.TABLE && (!items.get(2).isEmpty() || !items.get(3).isEmpty())) invalid = true;
        if (!pending.isEmpty() && pending.getCount() != 1) invalid = true;
        if (kind == CastingRegistry.Kind.BENCH && (amount != 0 || progress != 0 || hits > 0 && (escrow.getCount() != 1 || pending.isEmpty() || !lockedHammer.is(CastingRegistry.HAMMER.get()) || (heldHammerWork ? hammerOwner==null : !ItemStack.matches(lockedHammer, items.get(1))) || ResourceLocation.tryParse(recipeId) == null) || hits == 0 && (!escrow.isEmpty() || !pending.isEmpty() || !lockedHammer.isEmpty() || heldHammerWork))) invalid = true;
        if (kind == CastingRegistry.Kind.FURNACE && (!escrow.isEmpty() && (escrow.getCount() != 1 || fluxEscrow.getCount() != 1 || !fluxEscrow.is(CastingRegistry.FLUX.get()) || amount != 0) || (amount > 0 || !escrow.isEmpty()) && (ResourceLocation.tryParse(content) == null || threshold < 200 || threshold > 1500))) invalid = true;
        if (kind == CastingRegistry.Kind.TABLE && amount > 0 && (pending.isEmpty() || ResourceLocation.tryParse(content) == null || !Objects.equals(CastingMoldItem.type(items.get(0)), ResourceLocation.tryParse(pinnedMold)))) invalid = true;
        if (kind == CastingRegistry.Kind.FURNACE && (hits != 0 || !pending.isEmpty() || escrow.isEmpty() && !fluxEscrow.isEmpty() || progress != 0 && escrow.isEmpty())) invalid = true;
        if (kind == CastingRegistry.Kind.TABLE && (hits != 0 || !escrow.isEmpty() || !fluxEscrow.isEmpty() || amount < 100 && progress != 0 || amount == 0 && !pending.isEmpty())) invalid = true;
        if (kind == CastingRegistry.Kind.FURNACE && (amount > 0 || !escrow.isEmpty())) {
            ResourceLocation type = ResourceLocation.tryParse(content);
            int expected = type == null ? -1 : switch (type.getPath()) { case "wooden" -> 200; case "stone" -> 500; case "iron" -> 900; case "diamond" -> 1200; case "netherite" -> 1500; default -> -1; };
            if (type == null || !type.getNamespace().equals("knights_edge") || threshold != expected || ResourceLocation.tryParse(recipeId) == null) invalid = true;
        }
        if(kind==CastingRegistry.Kind.TABLE && !invalid){
            try{tableCasting=CastingMoldCastingV009.fromLegacy(items.get(0),items.get(1),amount,progress,content,recipeId,pending,lastReceiveTick,fullReceiptTick);syncTable();}
            catch(RuntimeException badLegacy){invalid=true;}
        }
        invalidPayload = invalid ? tag.copy() : null; if (invalid) status = 5;
        dropClaimed = false;
        visualEpoch = UUID.randomUUID(); visualSequence = 0; publishedVisual = clientVisual = null;benchClient=publishedBench=null;
        lastCommitTick = receiptTick = clientReceiptTick = -1; lastCommitMaterial = 0; receiptSource = null; receiptSourceEpoch = null;
        receiptSourceAmount = 0;
        lastCommitBatch = null;
        lastTrace = new CastingPath.Trace(List.of(), null); retiredVisualEpochs.clear();
    }
    private static String itemId(ItemStack stack) { return stack.isEmpty() ? "" : net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(stack.getItem()).toString(); }
    private boolean flowDestinationValid() {
        CastingMachineEntity table = lastTrace.table();
        return table != null && !table.invalid && table.amount > 0 && Objects.equals(CastingMoldItem.type(table.items.get(0)), ResourceLocation.tryParse(table.pinnedMold)) && table.outputFits(1, table.pending);
    }
    private CastingVisualState view(boolean allowFlow, long sequence) {
        long now = level == null ? 0 : level.getGameTime();
        int physicalReason = physicalReason();
        boolean physicalReady = physicalReason == CastingFootprint.READY;
        boolean routeValid = kind == CastingRegistry.Kind.FURNACE && physicalReady && !invalid && lastTrace.valid();
        boolean tableDisplayValid = kind == CastingRegistry.Kind.TABLE && amount > 0 && outputFits(1, pending) && Objects.equals(CastingMoldItem.type(items.get(0)), ResourceLocation.tryParse(pinnedMold));
        boolean committed = allowFlow && !invalid && (kind == CastingRegistry.Kind.FURNACE ? enabled && routeValid && status != 3 && lastCommitBatch != null && lastCommitBatch.equals(displayBatch) && lastCommitTick >= 0 && now >= lastCommitTick && now - lastCommitTick <= 1 && flowDestinationValid() : tableDisplayValid && receiptTick >= 0 && now >= receiptTick && now - receiptTick <= 1);
        int palette = CastingVisualState.material(content);
        if (committed && kind == CastingRegistry.Kind.FURNACE) palette = lastCommitMaterial;
        ItemStack input = kind == CastingRegistry.Kind.FURNACE && (!escrow.isEmpty() || amount > 0 || committed) ? batchInput : items.get(0);
        // Legacy tag recipes cannot identify one wood species; never invent an oak identity.
        if (kind == CastingRegistry.Kind.FURNACE && input.isEmpty() && amount > 0 && level != null && ResourceLocation.tryParse(recipeId) != null) {
            var legacy = level.getRecipeManager().byKey(ResourceLocation.tryParse(recipeId));
            if (legacy.orElse(null) instanceof CastingRecipe recipe && recipe.ingredient.getItems().length == 1) input = recipe.ingredient.getItems()[0];
        }
        if (palette == 0 && kind == CastingRegistry.Kind.FURNACE && level != null && !input.isEmpty()) { CastingRecipe recipe = melting(input); if (recipe != null) palette = CastingVisualState.material(recipe.content.toString()); }
        CastingVisualState.Phase phase = CastingVisualState.Phase.IDLE;
        if (invalid) phase = CastingVisualState.Phase.INVALID;
        else if (!physicalReady) phase = CastingVisualState.Phase.STALLED;
        else if (committed) phase = kind == CastingRegistry.Kind.FURNACE ? CastingVisualState.Phase.TRANSFER : CastingVisualState.Phase.FILLING;
        else if (kind == CastingRegistry.Kind.FURNACE) {
            if (amount > 0) phase = status == 3 ? CastingVisualState.Phase.STALLED : CastingVisualState.Phase.MOLTEN;
            else if (!escrow.isEmpty()) phase = enabled && temperature >= threshold ? CastingVisualState.Phase.MELTING : CastingVisualState.Phase.PAUSED;
            else if (enabled && fuel > 0) phase = CastingVisualState.Phase.HEATING;
        } else if (kind == CastingRegistry.Kind.TABLE) {
            if (amount > 0 && !tableDisplayValid) phase = CastingVisualState.Phase.STALLED;
            else if (amount == 100) phase = status == 4 ? CastingVisualState.Phase.STALLED : CastingVisualState.Phase.COOLING;
            else if (amount > 0) phase = CastingVisualState.Phase.FILLING;
            else if (!items.get(1).isEmpty()) phase = CastingVisualState.Phase.READY;
        }
        int visualStatus = invalid ? 5 : Math.max(0, Math.min(7, status));
        int maximumProgress = kind == CastingRegistry.Kind.FURNACE ? 99 : kind == CastingRegistry.Kind.TABLE ? 60 : 0;
        int visualAmount = Math.max(0, Math.min(100, amount)) / 20 * 20;
        int visualFlux = kind == CastingRegistry.Kind.FURNACE ? Math.max(0, Math.min(64, items.get(1).getCount())) : 0;
        CastingMachineEntity destination = routeValid ? lastTrace.table() : null;
        boolean ribbonPaused = allowFlow && !committed && routeValid && status == 3 && amount > 0 && lastCommitTick >= 0 && destination != null && !destination.invalid && destination.amount > 0 && amount + destination.amount <= 100 && lastCommitMaterial == palette && worldPosition.equals(destination.receiptSource) && visualEpoch.equals(destination.receiptSourceEpoch);
        return new CastingVisualState(visualEpoch, sequence, now, kind, worldPosition, Math.max(0, Math.min(1600, temperature)), Math.max(0, Math.min(1000, fuel)), Math.max(0, Math.min(maximumProgress, progress)), visualAmount, visualStatus, palette, visualFlux, enabled, kind == CastingRegistry.Kind.FURNACE && physicalReady && burnedThisTick && enabled, kind == CastingRegistry.Kind.FURNACE && (!items.get(2).isEmpty() || !fuelQueue.isEmpty()), phase, kind == CastingRegistry.Kind.FURNACE ? itemId(input) : "", kind == CastingRegistry.Kind.TABLE ? itemId(items.get(0)) : "", kind == CastingRegistry.Kind.TABLE ? itemId(items.get(1)) : "", routeValid, committed, kind == CastingRegistry.Kind.FURNACE ? lastCommitTick : receiptTick, routeValid ? lastTrace.segments() : List.of(), routeValid ? lastTrace.table().getBlockPos() : null, receiptSource, receiptSourceEpoch, physicalReady, physicalReason, kind == CastingRegistry.Kind.FURNACE && items.get(0).isEmpty() && escrow.isEmpty() && amount == 0, CastingVisualState.displayStack(kind == CastingRegistry.Kind.FURNACE ? input : batchInput), routeValid ? Math.max(0, Math.min(100, lastTrace.table().amount)) : 0, ribbonPaused, displayBatch, kind == CastingRegistry.Kind.TABLE ? receiptSourceAmount : 0, furnaceVisual(), CastingVisualState.displayStack(kind==CastingRegistry.Kind.TABLE?items.get(0):ItemStack.EMPTY), CastingVisualState.displayStack(kind==CastingRegistry.Kind.TABLE?items.get(1):ItemStack.EMPTY));
    }
    private CompoundTag furnaceVisual(){
        CompoundTag tag=new CompoundTag();if(kind!=CastingRegistry.Kind.FURNACE)return tag;
        int visualTemperature=Math.max(0,Math.min(1600,temperature));
        double degrees=Double.isFinite(heat.degrees) && (int)Math.floor(heat.degrees)==visualTemperature?heat.degrees:visualTemperature;
        int duration=Math.max(0,heat.duration),remaining=Math.max(0,Math.min(duration,heat.remaining));
        ItemStack active=invalid?ItemStack.EMPTY:heat.burningInput.copyWithCount(1);
        if(active.isEmpty())remaining=0;
        tag.putBoolean("Multiblock",multiblock());tag.putInt("Height",Math.max(2,Math.min(4,assemblyHeight)));tag.putInt("Remaining",remaining);tag.putInt("Duration",duration);
        tag.putUUID("Assembly",assemblyId);
        tag.putBoolean("Hollow",CastingHollow.is(this));tag.putLong("BellowsSequence",bellowsSequence);tag.putLong("BellowsStart",bellowsStart);tag.putLong("BellowsUntil",bellowsUntil);tag.putDouble("BellowsFrom",bellowsFrom);
        tag.putBoolean("Lava",active.is(Items.LAVA_BUCKET));tag.putInt("Blow",Math.max(0,Math.min(60,heat.blowTicks)));tag.putDouble("Degrees",degrees);
        tag.putDouble("Target",Double.isFinite(heat.raisedTarget)?Math.max(0,Math.min(1595,heat.raisedTarget)):0);
        tag.put("BurningInput",CastingVisualState.displayStack(active));
        tag.putInt("QueuedPortions",Math.max(0,Math.min(Math.max(2,Math.min(4,assemblyHeight)),queuedFuelUnits())));tag.putInt("CapacityPortions",Math.max(2,Math.min(4,fuelCapacity())));
        BlockPos outlet=multiblock()?CastingAssembly.outlet(this):worldPosition.above();
        if(outlet!=null){tag.putLong("Outlet",outlet.asLong());tag.putInt("OutletDirection",(multiblock()?CastingAssembly.outletFacing(this):getBlockState().getValue(CastingMachineBlock.FACING).getOpposite()).get3DDataValue());}
        return tag;
    }
    private void publishVisual() {
        if (level == null || level.isClientSide || level.captureBlockSnapshots || level.restoringBlockSnapshots || isRemoved()) return;
        if(kind==CastingRegistry.Kind.TABLE){
            CompoundTag next=tablePresentation(),compare=next.copy();compare.remove("Sequence");compare.remove("Tick");
            if(tablePublished!=null && tablePublished.equals(compare))return;
            tablePublished=compare;visualSequence++;level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);return;
        }
        CastingVisualState next = view(true, visualSequence + 1);
        CompoundTag bench=kind==CastingRegistry.Kind.BENCH?benchPresentation():null;
        if(bench!=null){bench.remove("Tick");bench.remove("Sequence");}
        if (next.sameState(publishedVisual) && Objects.equals(bench,publishedBench)) return;
        publishedBench=bench;
        visualSequence++; publishedVisual = next;
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }
    public CastingVisualState visual() { if(kind==CastingRegistry.Kind.TABLE)return null; return level != null && level.isClientSide ? clientVisual : view(true, visualSequence); }
    public boolean visualFlowActive() {
        return visualRibbonValid(false);
    }
    public boolean visualRibbonRetained() { return visualRibbonValid(true); }
    private boolean visualRibbonValid(boolean includePaused) {
        if (level == null || !level.isClientSide || isRemoved() || level.getBlockEntity(worldPosition) != this || clientVisual == null || !clientVisual.committed() && !(includePaused && (clientVisual.ribbonPaused() || kind == CastingRegistry.Kind.TABLE && clientVisual.source() != null))) return false;
        long now = level.getGameTime();
        if (!includePaused && (now < clientReceiptTick || now - clientReceiptTick > 1 || now - clientVisual.tick() > 2 || clientVisual.tick() - now > 2 || now - clientVisual.commitTick() > 1 || clientVisual.commitTick() - now > 1)) return false;
        if (kind == CastingRegistry.Kind.FURNACE) {
            if (!clientVisual.matchesRoute(level) || !(level.getBlockEntity(clientVisual.table()) instanceof CastingMachineEntity target)) return false;
            CastingVisualState table = target.visual();
            return table != null && clientVisual.batch() != null && clientVisual.batch().equals(table.batch()) && table.amount() == clientVisual.targetAmount() && table.commitTick() == clientVisual.commitTick() && table.material() == clientVisual.material() && table.phase() != CastingVisualState.Phase.INVALID && (includePaused || table.phase() != CastingVisualState.Phase.STALLED) && worldPosition.equals(table.source()) && clientVisual.epoch().equals(table.sourceEpoch());
        }
        if (kind != CastingRegistry.Kind.TABLE || clientVisual.source() == null || !level.hasChunkAt(clientVisual.source()) || !(level.getBlockEntity(clientVisual.source()) instanceof CastingMachineEntity source)) return false;
        CastingVisualState state = source.visual();
        return state != null && state.epoch().equals(clientVisual.sourceEpoch()) && worldPosition.equals(state.table()) && (includePaused ? source.visualRibbonValid(true) : source.visualFlowActive());
    }
    public CompoundTag getUpdateTag() { return kind==CastingRegistry.Kind.TABLE?tablePresentation():displayPacket(view(false, visualSequence)); }
    public void handleUpdateTag(CompoundTag tag) {
        if (level == null || !level.isClientSide) return;
        if(kind==CastingRegistry.Kind.TABLE){readTableVisual(tag);return;}
        CastingVisualState next = CastingVisualState.read(tag, kind, worldPosition);
        if (next == null || retiredVisualEpochs.contains(next.epoch())) return;
        CompoundTag bench=null;
        if(kind==CastingRegistry.Kind.BENCH && tag.contains("Bench")){
            if(!tag.contains("Bench",10))return;bench=tag.getCompound("Bench");
            if(!validBenchVisual(bench,worldPosition)||!bench.getUUID("Epoch").equals(next.epoch())||bench.getLong("Sequence")!=next.sequence())return;
        }
        if (clientVisual != null && clientVisual.epoch().equals(next.epoch()) && next.sequence() <= clientVisual.sequence()) return;
        if (clientVisual != null && !clientVisual.epoch().equals(next.epoch())) {
            retiredVisualEpochs.add(clientVisual.epoch());
            if (retiredVisualEpochs.size() > 8) retiredVisualEpochs.remove(retiredVisualEpochs.iterator().next());
        }
        clientVisual = next;benchClient=bench==null?null:bench.copy();temperature = next.temperature(); clientReceiptTick = level.getGameTime();
        if(kind==CastingRegistry.Kind.FURNACE){CompoundTag furnace=next.furnace();assemblyHeight=furnace.getInt("Height");assemblyId=furnace.getUUID("Assembly");footprintAuthorized=next.footprintReady();footprintReason=next.footprintReason();}
    }
    public Packet<ClientGamePacketListener> getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this, entity -> kind==CastingRegistry.Kind.TABLE?tablePresentation():displayPacket(publishedVisual == null ? view(false, visualSequence) : publishedVisual)); }
    public void onDataPacket(net.minecraft.network.Connection connection, ClientboundBlockEntityDataPacket packet) { if (packet.getTag() != null) handleUpdateTag(packet.getTag()); }
    public AABB getRenderBoundingBox() {
        var plan=multiblock()?CastingAssembly.plan(this):null;
        AABB bounds = plan!=null?CastingAssembly.bounds(this,plan):kind == CastingRegistry.Kind.FURNACE ? CastingFootprint.bounds(worldPosition) : new AABB(worldPosition);
        if(CastingHollow.is(this) && level!=null){
            var art=CastingHollow.binding(level.isClientSide).art();
            if(art!=null){
                var bellows=art.getAsJsonObject("bellows");double[] low=CastingHollow.vector(bellows.getAsJsonObject("swept_local_aabb").getAsJsonArray("min")),high=CastingHollow.vector(bellows.getAsJsonObject("swept_local_aabb").getAsJsonArray("max"));
                var facing=getBlockState().getValue(CastingMachineBlock.FACING);
                net.minecraft.world.phys.Vec3 a=CastingHollow.rotate(new net.minecraft.world.phys.Vec3(low[0],low[1],low[2]),facing).scale(1.0/16),b=CastingHollow.rotate(new net.minecraft.world.phys.Vec3(high[0],high[1],high[2]),facing).scale(1.0/16);
                double[] offset=CastingHollow.vector(bellows.getAsJsonArray("cell"));BlockPos cell=CastingAssembly.cell(this,new BlockPos((int)offset[0],(int)offset[1],(int)offset[2]));
                bounds=bounds.minmax(new AABB(a,b).move(cell.getX(),cell.getY(),cell.getZ()));
            }
        }
        CastingVisualState state = visual();
        if (state != null && state.validRoute()) { for (CastingPath.Segment segment : state.route()) bounds = bounds.minmax(new AABB(segment.pos())); if (state.table() != null) bounds = bounds.minmax(new AABB(state.table())); }
        return bounds.inflate(.25);
    }
}
