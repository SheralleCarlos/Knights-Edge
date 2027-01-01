package com.sheralle.knightsedge.casting;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/** Authoritative R009 fuel-port process. World transactions own installation and publication. */
public final class CastingProcessV009 {
    public enum Denial { NONE, STRUCTURE, MATERIAL, TEMPERATURE, CAPACITY, BUSY, FLUX, FUEL, LAVA_ACTIVE }
    public record FuelOffer(Denial denial, ItemStack handRemainder, int accepted) {
        FuelOffer(Denial denial,ItemStack remainder){this(denial,remainder,0);}
    }
    public record GasGeometry(double cavityM3, double displacedM3, double openingExchange,
                              double burningMolesPerTick, double bellowsMolesPerUse) {
        public GasGeometry {
            if (!Double.isFinite(cavityM3) || cavityM3 <= 0 || cavityM3 > 36
                || !Double.isFinite(displacedM3) || displacedM3 < 0 || displacedM3 >= cavityM3
                || !Double.isFinite(openingExchange) || openingExchange < 0 || openingExchange > 1
                || !Double.isFinite(burningMolesPerTick) || burningMolesPerTick < 0 || burningMolesPerTick > 1
                || !Double.isFinite(bellowsMolesPerUse) || bellowsMolesPerUse < 0 || bellowsMolesPerUse > 1)
                throw new IllegalArgumentException("Invalid authoritative gas geometry/source binding");
        }
        public double freeVolumeM3() { return cavityM3 - displacedM3; }
    }
    public final CastingHeat heat = new CastingHeat();
    private final CastingGasState gas = new CastingGasState();
    private final CastingVacuumV046 vacuum = new CastingVacuumV046();
    private Object gasProjectionKey;
    private CastingGasBindingV009.VacuumProjection cachedVacuumProjection;
    CastingGasBindingV009.VacuumProjection cachedVacuum(Object key){return key.equals(gasProjectionKey)?cachedVacuumProjection:null;}
    CastingGasBindingV009.VacuumProjection cacheVacuum(Object key,CastingGasBindingV009.VacuumProjection value){
        gasProjectionKey=key;cachedVacuumProjection=value;return value;
    }
    public CastingVacuumV046 vacuum(){return vacuum;}
    public void bindVacuum(CastingVacuumV046.Geometry geometry,boolean loaded,boolean intact){
        vacuum.bind(geometry,loaded,intact);vacuum.atmosphericMelt(atmosphericMelt(),heat.degrees);
    }
    private boolean measurementInitialized;
    private double measurementVolume;
    public double measurementVolumeUnits(){return measurementInitialized?measurementVolume:0;}
    public boolean calibrateMeasurement(CastingManometerV009.Geometry geometry) {
        if(measurementInitialized)return false;
        measurementVolume=geometry.fixedVolume();measurementInitialized=true;return true;
    }
    public CompoundTag measurementSnapshot(){
        CompoundTag tag=new CompoundTag();tag.putInt("Version",1);tag.putBoolean("Initialized",measurementInitialized);tag.putDouble("VolumeUnits",measurementVolume);return tag;
    }
    public static boolean validMeasurement(CompoundTag tag){
        return tag.contains("Version",3) && tag.getInt("Version")==1 && tag.contains("Initialized",1) && tag.contains("VolumeUnits",6)
            && Double.isFinite(tag.getDouble("VolumeUnits")) && (tag.getBoolean("Initialized")?tag.getDouble("VolumeUnits")>0 && tag.getDouble("VolumeUnits")<=200000:tag.getDouble("VolumeUnits")==0);
    }
    private CastingReservoirV009 crucible = new CastingReservoirV009(200), tank;
    private NonNullList<ItemStack> inputs = NonNullList.withSize(3, ItemStack.EMPTY);
    private final List<ItemStack> fuelSlots = new ArrayList<>();
    private int pendingLavaDuration;
    private ItemStack paidRaw = ItemStack.EMPTY, paidFlux = ItemStack.EMPTY;
    private CastingReservoirV009.Identity pendingIdentity;
    private String pendingRecipe = "";
    private int progress, height = 2;
    private int internalMoved;
    private long internalMoveTick=Long.MIN_VALUE;
    public int internalMoved(){return internalMoved;}
    public long internalMoveTick(){return internalMoveTick;}
    // Retain the old embedded control payload unchanged; live output comes from the optional module.
    private CastingValveControlV032 valve = CastingValveControlV032.load(null,true);
    private CastingValveControlV032.Motion externalControl=CastingValveControlV032.legacy(true);
    private boolean burning, enabled;
    void externalControl(CastingValveControlV032.Motion installed,boolean available){
        externalControl=available?(installed==null?CastingValveControlV032.legacy(true):installed):CastingValveControlV032.legacy(false);
    }
    private long lastTick = Long.MIN_VALUE, lastOutputTick = Long.MIN_VALUE;
    private long lastValveTick = Long.MIN_VALUE, lastBlowTick = Long.MIN_VALUE, lastEnabledTick = Long.MIN_VALUE;
    private double pendingBlowMoles, bellowsFrom;
    private long bellowsSequence, lastGasTick = Long.MIN_VALUE;

    public int height() { return height; }
    public boolean hasPaidFlux() { return !paidFlux.isEmpty(); }
    public boolean hasPaidRaw() { return !paidRaw.isEmpty(); }
    public int queuedRawCount() { return inputs.get(0).getCount(); }
    public int queuedFluxCount() { return inputs.get(1).getCount(); }
    public int fuelSlotCount() { return fuelSlots.size(); }
    public int solidFuelCapacity() { return height*8; }
    public int solidFuelCount() {
        return fuelSlots.stream().mapToInt(ItemStack::getCount).sum()
            +(heat.remaining>0 && !heat.lava?1:0);
    }
    public int lavaStatus() { return heat.remaining>0 && heat.lava?2:pendingLavaDuration>0?1:0; }
    public boolean storedLava(){return pendingLavaDuration>0;}
    public double lavaPoolFraction(){return pendingLavaDuration>0?1:heat.lava && heat.remaining>0 && heat.duration>0?Math.min(1,Math.max(0,heat.remainingUnits()/heat.duration)):0;}
    public int rawRole() { return !paidRaw.isEmpty()?1:!inputs.get(0).isEmpty()?2:outputIdentity()==null?0:3; }
    public ItemStack presentationRaw() {
        if(!paidRaw.isEmpty())return paidRaw.copyWithCount(1);
        if(!inputs.get(0).isEmpty())return inputs.get(0).copyWithCount(1);
        var identity=outputIdentity();return identity==null?ItemStack.EMPTY:identity.raw();
    }
    public String content() {
        var identity=pendingIdentity!=null?pendingIdentity:outputIdentity();
        return identity==null?"":identity.content().toString();
    }
    public boolean grilleOpen() {
        return vacuum.loadingOuter(false) || paidRaw.isEmpty() && inputs.get(0).isEmpty() && inputs.get(1).isEmpty() && crucible.snapshot().amount()==0;
    }
    /** The tank has its own isolated gas; only actual molten crucible contents close this boundary. */
    public boolean atmosphericMelt(){return crucible.snapshot().amount()==0 || crucible.snapshot().phase()!=CastingReservoirV009.Phase.LIQUID;}
    public long bellowsSequence() { return bellowsSequence; }
    public long bellowsStart() { return bellowsSequence==0?Long.MIN_VALUE:lastBlowTick; }
    public double bellowsFrom() { return bellowsFrom; }
    public double bellowsPull(long tick) {
        if(bellowsSequence==0 || tick<lastBlowTick || lastBlowTick>Long.MAX_VALUE-CastingBellowsV009.DURATION)return 0;
        return CastingBellowsV009.pull(tick-lastBlowTick,bellowsFrom);
    }
    public void accountGas(GasGeometry geometry,long serverTick){
        if(geometry==null || serverTick==lastGasTick)return;
        gas.tick(heat.degrees,geometry.freeVolumeM3(),(burning?geometry.burningMolesPerTick():0)+pendingBlowMoles,geometry.openingExchange());
        pendingBlowMoles=0;lastGasTick=serverTick;
    }
    public int totalAmount() { return crucible.snapshot().amount() + (tank == null ? 0 : tank.snapshot().amount()); }
    public int capacity() { return 200 + (tank == null ? 0 : tank.snapshot().capacity()); }
    public int progress() { return progress; }
    public CastingReservoirV009.Identity outputIdentity() {
        return tank != null && tank.snapshot().amount() > 0 ? tank.snapshot().identity() : crucible.snapshot().identity();
    }
    public boolean burning() { return burning; }
    public boolean enabled() { return enabled; }
    public boolean toggleEnabled(long serverTick) {
        if (serverTick == lastEnabledTick) return false;
        enabled = !enabled; lastEnabledTick = serverTick;
        if (!enabled) burning = false;
        return true;
    }
    public boolean valveOpen() { return externalControl.rate()>0; }
    public int valveRate(){return externalControl.rate();}
    public int valveIndex(){return externalControl.index();}
    public CastingValveControlV032.Motion valveMotion(){return externalControl;}
    public ItemStack actualPaidRaw() { return paidRaw.copy(); }
    public CastingReservoirV009.Snapshot crucible() { return crucible.snapshot(); }
    public CastingReservoirV009.Snapshot tank() { return tank == null ? null : tank.snapshot(); }
    public ItemStack input(int slot) { return inputs.get(slot).copy(); }
    public List<ItemStack> fuelQueue() { return fuelSlots.stream().map(ItemStack::copy).toList(); }
    public CastingGasState.Snapshot gas(GasGeometry geometry) { return gas.snapshot(heat.degrees, geometry.freeVolumeM3()); }

    public Denial insertMaterial(Level level, ItemStack held, boolean creative, boolean formed) {
        if (level == null || level.isClientSide) throw new IllegalArgumentException("Server level required");
        if (!formed) return Denial.STRUCTURE;
        CastingRecipe recipe = CastingRecipe.unique(level, CastingRecipe.Operation.MELT, r -> r.ingredient.test(held));
        if (recipe == null || held.isEmpty()) return Denial.MATERIAL;
        CastingReservoirV009.Identity next = new CastingReservoirV009.Identity(recipe.content, held.copyWithCount(1), recipe.temperature);
        if (!matches(next) || !inputs.get(0).isEmpty() && !ItemStack.isSameItemSameTags(inputs.get(0), held)) return Denial.MATERIAL;
        int reserved = inputs.get(0).getCount() * 100 + (paidRaw.isEmpty() ? 0 : 100);
        if (capacity() - totalAmount() - reserved < 100) return Denial.CAPACITY;
        if (!inputs.get(0).isEmpty() || !vacuum.canLoad(false) || !putInput(0, held.copyWithCount(1))) return Denial.BUSY;
        vacuum.requestLoad(false,level.getGameTime());
        if (!creative) held.shrink(1);
        return Denial.NONE;
    }
    public Denial insertFlux(ItemStack held, boolean creative) {
        return insertFlux(held,creative,lastTick==Long.MIN_VALUE?0:lastTick);
    }
    public Denial insertFlux(ItemStack held, boolean creative,long tick) {
        if (!held.is(CastingRegistry.FLUX.get())) return Denial.FLUX;
        if (!inputs.get(1).isEmpty() || !vacuum.canLoad(true) || !putInput(1, held.copyWithCount(1))) return Denial.BUSY;
        vacuum.requestLoad(true,tick);
        if (!creative) held.shrink(1);
        return Denial.NONE;
    }
    private void applyPaidFlux() {
        pendingIdentity = new CastingReservoirV009.Identity(pendingIdentity.content(), paidRaw,
            CastingReservoirV009.Identity.fluxTemperature(pendingIdentity.content()));
    }
    public int meltingThreshold(Level level) {
        if (pendingIdentity != null) return pendingIdentity.threshold();
        if (!inputs.get(0).isEmpty() && level != null) {
            CastingRecipe recipe = CastingRecipe.unique(level, CastingRecipe.Operation.MELT, r -> r.ingredient.test(inputs.get(0)));
            if (recipe != null) return inputs.get(1).is(CastingRegistry.FLUX.get()) ? recipe.fluxTemperature() : recipe.temperature;
        }
        var identity = outputIdentity();
        return identity == null ? 0 : identity.threshold();
    }
    public FuelOffer insertFuel(ItemStack held, boolean creative, boolean formed) {
        if (!formed) return new FuelOffer(Denial.STRUCTURE, ItemStack.EMPTY);
        if (CastingHeat.burnTime(held) <= 0) return new FuelOffer(Denial.FUEL, ItemStack.EMPTY);
        if (held.is(Items.LAVA_BUCKET)) {
            if (lavaStatus()!=0)
                return new FuelOffer(Denial.LAVA_ACTIVE, ItemStack.EMPTY);
            if (held.getCount() != 1) return new FuelOffer(Denial.FUEL, ItemStack.EMPTY);
            if(heat.remaining==0){if(!heat.start(held))return new FuelOffer(Denial.FUEL,ItemStack.EMPTY);}
            else pendingLavaDuration=CastingHeat.burnTime(held);
            if (!creative) held.shrink(1);
            return new FuelOffer(Denial.NONE, creative ? ItemStack.EMPTY : new ItemStack(Items.BUCKET),1);
        }
        int accepted=Math.min(16,Math.min(held.getCount(),solidFuelCapacity()-solidFuelCount()));
        if(accepted<=0)return new FuelOffer(Denial.CAPACITY,ItemStack.EMPTY);
        int left=accepted;
        for(var queued:fuelSlots)if(ItemStack.isSameItemSameTags(queued,held)){
            int moved=Math.min(left,queued.getMaxStackSize()-queued.getCount());queued.grow(moved);left-=moved;if(left==0)break;
        }
        while(left>0){int moved=Math.min(left,held.getMaxStackSize());fuelSlots.add(held.copyWithCount(moved));left-=moved;}
        if(!creative)held.shrink(accepted);
        return new FuelOffer(Denial.NONE,ItemStack.EMPTY,accepted);
    }
    public boolean blow(boolean formed, long serverTick, GasGeometry geometry) {
        if (!formed || serverTick == lastBlowTick) return false;
        bellowsFrom=bellowsPull(serverTick);
        if(bellowsSequence<Long.MAX_VALUE)bellowsSequence++;
        heat.refreshBlow(); lastBlowTick = serverTick;
        // Admit only the remaining real stroke; refreshing a fully extended handle is not extra gas.
        if (geometry != null) gas.tick(heat.degrees,geometry.freeVolumeM3(),geometry.bellowsMolesPerUse()*(2.5-bellowsFrom)/2.5,0);
        return true;
    }
    public CastingValveControlV032.Result adjustValve(int direction,long serverTick) {
        if(serverTick==lastValveTick)return CastingValveControlV032.Result.DUPLICATE;
        var result=valve.adjust(direction,serverTick);
        if(result!=CastingValveControlV032.Result.DUPLICATE)lastValveTick=serverTick;
        return result;
    }
    public void commitHeight(int nextHeight) {
        if (nextHeight < 2 || nextHeight > 4 || nextHeight < height)
            throw new IllegalArgumentException("Height commit must not truncate paid storage");
        if (tank != null && !tank.resize((nextHeight - 2) * 200))
            throw new IllegalStateException("Tank growth rejected without changing paid material");
        height = nextHeight;
    }
    public boolean attachTank(CompoundTag payload) {
        if (tank != null || height < 3 || vacuum.outletAllocation()>0) return false;
        int savedCapacity = payload.getInt("Capacity");
        CastingReservoirV009 incoming = new CastingReservoirV009(savedCapacity); incoming.load(payload);
        if (incoming.snapshot().identity() != null && !matches(incoming.snapshot().identity())) return false;
        int nextCapacity = (height - 2) * 200;
        CastingReservoirV009 nextCrucible = new CastingReservoirV009(200); nextCrucible.load(crucible.save());
        int overflow = Math.max(0, incoming.snapshot().amount() - nextCapacity);
        if (overflow > 0 && !incoming.moveOwnedTo(nextCrucible, overflow) || !incoming.resize(nextCapacity)) return false;
        CastingGasState checkedGas=new CastingGasState();
        if(payload.contains("VacuumGas")){
            if(!payload.contains("VacuumGas",10))throw new IllegalArgumentException("Tank gas type");
            checkedGas.load(payload.getCompound("VacuumGas"));
        }
        crucible = nextCrucible; tank = incoming;if(payload.contains("VacuumGas"))vacuum.attachTankGas(checkedGas.save());return true;
    }
    public CompoundTag tankPayload() {
        if(tank==null)return null;CompoundTag tag=tank.save();tag.put("VacuumGas",vacuum.tank().save());return tag;
    }
    /** World transaction must move this one payload into the sole tank drop, or restore on rejection. */
    public CompoundTag detachTank() {
        if (tank == null) return null;
        CompoundTag paid = tank.save();paid.put("VacuumGas",vacuum.detachTankGas());tank = null; return paid;
    }
    public void tick(Level level, boolean formed, long serverTick, boolean actualInternalGravityRoute, GasGeometry geometry) {
        if (level == null || level.isClientSide) throw new IllegalArgumentException("Server level required");
        if (serverTick == lastTick) return;
        lastTick = serverTick;internalMoved=0;internalMoveTick=Long.MIN_VALUE;
        if(formed && enabled && heat.remaining==0 && pendingLavaDuration>0){
            if(heat.startStoredLava(pendingLavaDuration))pendingLavaDuration=0;
        }
        if (formed && enabled && heat.remaining == 0 && !fuelSlots.isEmpty()) {
            ItemStack unit = fuelSlots.get(0).copyWithCount(1), remainder = unit.getCraftingRemainingItem();
            if (fitsInput(2, remainder) && heat.start(unit)) {
                fuelSlots.get(0).shrink(1); if (fuelSlots.get(0).isEmpty()) fuelSlots.remove(0);
                if (!remainder.isEmpty()) putInput(2, remainder);
            }
        }
        burning = heat.tick(enabled, formed);
        crucible.tickTemperature(heat.degrees); if (tank != null) tank.tickTemperature(heat.degrees);
        if(formed)accountGas(geometry,serverTick);
        vacuum.atmosphericMelt(atmosphericMelt(),heat.degrees);
        CastingRecipe queuedRecipe=paidRaw.isEmpty() && !inputs.get(0).isEmpty()?CastingRecipe.unique(level,CastingRecipe.Operation.MELT,r->r.ingredient.test(inputs.get(0))):null;
        boolean rawDestinationReady=queuedRecipe!=null && matches(new CastingReservoirV009.Identity(queuedRecipe.content,inputs.get(0).copyWithCount(1),queuedRecipe.temperature))
            && crucible.canAccept(new CastingReservoirV009.Identity(queuedRecipe.content,inputs.get(0).copyWithCount(1),queuedRecipe.temperature),100);
        vacuum.tick(heat.degrees,burning,serverTick,!inputs.get(0).isEmpty(),!inputs.get(1).isEmpty(),grilleOpen(),rawDestinationReady,
            paidFlux.isEmpty() && (!paidRaw.isEmpty() || rawDestinationReady));
        if (!formed) return;
        if (tank != null && actualInternalGravityRoute && crucible.snapshot().phase()==CastingReservoirV009.Phase.LIQUID) {
            int limit=Math.min(20,Math.min(crucible.snapshot().amount(),tank.snapshot().capacity()-tank.snapshot().amount()));
            if(tank.canAccept(crucible.snapshot().identity(),limit)){
                int qualified=vacuum.prepare(true,false,crucible.snapshot().amount(),limit,heat.degrees,CastingArtDataV009.data().unitsPerMB(),serverTick);
                internalMoved=crucible.transferTo(tank,serverTick,qualified);
                if(internalMoved>0){vacuum.committed(true,internalMoved,heat.degrees,CastingArtDataV009.data().unitsPerMB(),serverTick);internalMoveTick=serverTick;}
                else vacuum.cancelPrepared(true,serverTick);
            }
        }
        if (!paidRaw.isEmpty() && paidFlux.isEmpty() && inputs.get(1).is(CastingRegistry.FLUX.get()) && vacuum.loadReady(true)) {
            paidFlux = inputs.get(1).split(1);
            applyPaidFlux();closeLoadedGate(true);
        }
        if (paidRaw.isEmpty() && !inputs.get(0).isEmpty() && vacuum.loadReady(false)) {
            CastingRecipe recipe = CastingRecipe.unique(level, CastingRecipe.Operation.MELT, r -> r.ingredient.test(inputs.get(0)));
            boolean useFlux = inputs.get(1).is(CastingRegistry.FLUX.get()) && vacuum.loadReady(true);
            int threshold = recipe == null ? Integer.MAX_VALUE : useFlux ? recipe.fluxTemperature() : recipe.temperature;
            if (recipe != null) {
                var identity = new CastingReservoirV009.Identity(recipe.content, inputs.get(0).copyWithCount(1), threshold);
                if (matches(identity) && crucible.canAccept(identity, 100)) {
                    paidRaw = inputs.get(0).split(1); paidFlux = useFlux ? inputs.get(1).split(1) : ItemStack.EMPTY;
                    pendingIdentity = identity; pendingRecipe = recipe.getId().toString(); progress = 0;
                    closeLoadedGate(false);if(useFlux)closeLoadedGate(true);
                }
            }
        }
        // Admission and pumping alter free volume/moles: qualify against the coupled current state.
        var currentGas=CastingGasBindingV009.vacuum(this,tank!=null);
        if(currentGas!=null)bindVacuum(currentGas.geometry(),vacuum.available(),vacuum.sealed());
        if (!paidRaw.isEmpty() && heat.degrees >= pendingIdentity.threshold() && vacuum.meltReady(heat.degrees)) {
            if (progress < 100) progress++;
            if (progress == 100 && crucible.accept(pendingIdentity, 100)) {
                paidRaw = paidFlux = ItemStack.EMPTY; pendingIdentity = null; pendingRecipe = ""; progress = 0;
            }
        }
    }
    private void closeLoadedGate(boolean flux){
        var current=CastingGasBindingV009.vacuum(this,tank!=null);
        if(current==null)throw new IllegalStateException("Missing geometry during accepted loading handoff");
        vacuum.loaded(flux,current.geometry(),heat.degrees);
        vacuum.atmosphericMelt(atmosphericMelt(),heat.degrees);
    }
    public int transferTo(CastingReservoirV009 target, boolean formed, boolean actualRoute, long serverTick) {
        if (target == null || !formed || !actualRoute || !valveOpen() || serverTick == lastOutputTick) return 0;
        CastingReservoirV009 source = tank != null ? tank : crucible;
        int limit=Math.min(valveRate(),Math.min(source.snapshot().amount(),target.snapshot().capacity()-target.snapshot().amount()));
        if(source.snapshot().phase()!=CastingReservoirV009.Phase.LIQUID || !target.canAccept(source.snapshot().identity(),limit))return 0;
        int qualified=vacuum.prepare(false,tank!=null,source.snapshot().amount(),limit,heat.degrees,CastingArtDataV009.data().unitsPerMB(),serverTick);
        int moved = source.transferTo(target, serverTick,qualified);
        if (moved > 0) {vacuum.committed(false,moved,heat.degrees,CastingArtDataV009.data().unitsPerMB(),serverTick);lastOutputTick = serverTick;}
        if(moved==0)vacuum.cancelPrepared(false,serverTick);
        return moved;
    }
    public int transferTo(CastingCoolingV009 target, boolean formed, boolean actualRoute, long serverTick) {
        if (target == null || !formed || !actualRoute || !valveOpen() || serverTick == lastOutputTick) return 0;
        CastingReservoirV009 source = tank != null ? tank : crucible;
        int limit=Math.min(valveRate(),Math.min(source.snapshot().amount(),target.liquid().capacity()-target.liquid().amount()));
        if(source.snapshot().phase()!=CastingReservoirV009.Phase.LIQUID || !target.output().isEmpty()
            || target.liquid().phase()!=CastingReservoirV009.Phase.LIQUID || limit<=0
            || target.liquid().identity()!=null && !target.liquid().identity().matches(source.snapshot().identity()))return 0;
        int qualified=vacuum.prepare(false,tank!=null,source.snapshot().amount(),limit,heat.degrees,CastingArtDataV009.data().unitsPerMB(),serverTick);
        int moved = target.receiveFrom(source, serverTick,qualified);
        if (moved > 0) {vacuum.committed(false,moved,heat.degrees,CastingArtDataV009.data().unitsPerMB(),serverTick);lastOutputTick = serverTick;}
        if(moved==0)vacuum.cancelPrepared(false,serverTick);
        return moved;
    }
    int spill(boolean formed,boolean actualOpenEnd,long serverTick) {
        if(!formed || !actualOpenEnd || !valveOpen() || serverTick==lastOutputTick)return 0;
        CastingReservoirV009 source=tank!=null?tank:crucible;
        if(source.snapshot().phase()!=CastingReservoirV009.Phase.LIQUID)return 0;
        int qualified=vacuum.prepare(false,tank!=null,source.snapshot().amount(),valveRate(),heat.degrees,CastingArtDataV009.data().unitsPerMB(),serverTick);
        int wasted=source.spill(serverTick,qualified);
        if(wasted>0){vacuum.committed(false,wasted,heat.degrees,CastingArtDataV009.data().unitsPerMB(),serverTick);lastOutputTick=serverTick;}
        else vacuum.cancelPrepared(false,serverTick);return wasted;
    }
    public ItemStack takeQueuedFuel() {
        if (!fuelSlots.isEmpty()) return fuelSlots.remove(0);
        return takeUnpaidInput(2);
    }
    public ItemStack takeUnpaidInput(int slot) {
        if (slot < 0 || slot >= inputs.size()) return ItemStack.EMPTY;
        ItemStack taken = inputs.get(slot);
        if(!taken.isEmpty() && slot<2)vacuum.withdrawUnpaid(slot==1);
        inputs.set(slot, ItemStack.EMPTY); return taken;
    }
    private boolean matches(CastingReservoirV009.Identity next) {
        return (inputs.get(0).isEmpty() || ItemStack.isSameItemSameTags(inputs.get(0), next.raw()))
            && (crucible.snapshot().identity() == null || crucible.snapshot().identity().matches(next))
            && (tank == null || tank.snapshot().identity() == null || tank.snapshot().identity().matches(next))
            && (pendingIdentity == null || pendingIdentity.matches(next));
    }
    private boolean fitsInput(int slot, ItemStack stack) {
        ItemStack current = inputs.get(slot);
        return stack.isEmpty() || current.isEmpty() && stack.getCount() <= stack.getMaxStackSize()
            || ItemStack.isSameItemSameTags(current, stack) && current.getCount() + stack.getCount() <= current.getMaxStackSize();
    }
    private boolean putInput(int slot, ItemStack stack) {
        if (!fitsInput(slot, stack)) return false;
        if (inputs.get(slot).isEmpty()) inputs.set(slot, stack.copy()); else inputs.get(slot).grow(stack.getCount());
        return true;
    }
    public CompoundTag save() {
        CompoundTag tag = new CompoundTag(); tag.putInt("Version", 4); tag.putInt("Height", height);
        tag.putInt("PendingLavaDuration",pendingLavaDuration);
        tag.put("Heat", heat.save()); tag.put("Gas", gas.save());tag.put("Vacuum",vacuum.save()); tag.put("Crucible", crucible.save());
        tag.put("MeasurementLiquid",measurementSnapshot());
        if (tank != null) tag.put("Tank", tank.save());
        ContainerHelper.saveAllItems(tag, inputs); ListTag queue = new ListTag();
        for (ItemStack item : fuelSlots) queue.add(item.save(new CompoundTag())); tag.put("FuelSlots", queue);
        tag.put("PaidRaw", paidRaw.save(new CompoundTag())); tag.put("PaidFlux", paidFlux.save(new CompoundTag()));
        tag.putBoolean("PaidFluxUsed", !paidFlux.isEmpty());
        if (pendingIdentity != null) tag.put("PendingIdentity", pendingIdentity.save());
        tag.putString("PendingRecipe", pendingRecipe); tag.putInt("Progress", progress); tag.putBoolean("ValveOpen", valve.rate()>0); tag.put("ValveControl",valve.motion().save());
        tag.putLong("LastTick", lastTick); tag.putLong("LastOutputTick", lastOutputTick);
        tag.putBoolean("Enabled", enabled); tag.putLong("LastEnabledTick", lastEnabledTick);
        tag.putLong("LastValveTick", lastValveTick); tag.putLong("LastBlowTick", lastBlowTick);
        tag.putDouble("PendingBlowMoles", pendingBlowMoles);
        tag.putDouble("BellowsFrom",bellowsFrom);tag.putLong("BellowsSequence",bellowsSequence);
        tag.putLong("LastGasTick",lastGasTick);return tag;
    }
    /** Decode into a new object; callers quarantine original payload bytes on any rejection. */
    public static CastingProcessV009 load(CompoundTag tag) {
        CastingProcessV009 next = new CastingProcessV009();
        if (!tag.contains("Version", 3) || tag.getInt("Version") < 1 || tag.getInt("Version") > 4 || !tag.contains("Height", 3)
            || tag.getInt("Height") < 2 || tag.getInt("Height") > 4 || !tag.contains("Heat", 10)
            || !tag.contains("Gas", 10) || !tag.contains("Crucible", 10) || !tag.contains("FuelSlots", 9)
            || !tag.contains("Progress", 3) || !tag.contains("ValveOpen", 1) || !tag.contains("PendingBlowMoles", 6))
            throw new IllegalArgumentException("Incomplete R009 fuel ledger");
        for (String key : new String[]{"LastTick", "LastOutputTick", "LastValveTick", "LastBlowTick"})
            if (!tag.contains(key, 4)) throw new IllegalArgumentException("Missing process tick: " + key);
        if (!tag.contains("PaidRaw", 10) || !tag.contains("PaidFlux", 10) || !tag.contains("PendingRecipe", 8))
            throw new IllegalArgumentException("Missing paid reservation fields");
        next.height = tag.getInt("Height"); if (!next.heat.load(tag.getCompound("Heat"))) throw new IllegalArgumentException("Invalid heat");
        if(tag.getInt("Version")>=4){
            if(!tag.contains("PendingLavaDuration",3)||tag.getInt("PendingLavaDuration")<0)throw new IllegalArgumentException("Invalid stored lava charge");
            next.pendingLavaDuration=tag.getInt("PendingLavaDuration");
            if(next.pendingLavaDuration>0 && next.heat.lava && next.heat.remaining>0)throw new IllegalArgumentException("Duplicate lava charge");
        }
        next.gas.load(tag.getCompound("Gas")); next.crucible.load(tag.getCompound("Crucible"));
        if(tag.contains("MeasurementLiquid")){
            if(!tag.contains("MeasurementLiquid",10) || !validMeasurement(tag.getCompound("MeasurementLiquid")))
                throw new IllegalArgumentException("Invalid independent measurement liquid");
            next.measurementInitialized=tag.getCompound("MeasurementLiquid").getBoolean("Initialized");
            next.measurementVolume=tag.getCompound("MeasurementLiquid").getDouble("VolumeUnits");
        }
        if (tag.contains("Tank")) {
            if (!tag.contains("Tank", 10) || next.height < 3 || !next.attachTank(tag.getCompound("Tank")))
                throw new IllegalArgumentException("Invalid installed tank");
        }
        // Restore the paid tank before gas address allocations; normal attachment still rejects occupied lanes.
        if(tag.getInt("Version")>=3){
            if(!tag.contains("Vacuum",10))throw new IllegalArgumentException("Missing isolated vacuum state");
            next.vacuum.load(tag.getCompound("Vacuum"));
        }
        ContainerHelper.loadAllItems(tag, next.inputs);
        for (ItemStack item : next.inputs) if (!item.isEmpty() && item.getCount() > item.getMaxStackSize())
            throw new IllegalArgumentException("Overfilled process input");
        if (!next.inputs.get(1).isEmpty() && !next.inputs.get(1).is(CastingRegistry.FLUX.get()))
            throw new IllegalArgumentException("Invalid queued flux");
        ListTag raw = (ListTag)tag.get("FuelSlots");
        // Old valid stacks can exceed the new total capacity: retain every paid item,
        // including after re-save. insertFuel alone controls all new admissions.
        if ((!raw.isEmpty() && raw.getElementType() != 10) || raw.size() > (tag.getInt("Version")>=4?next.solidFuelCapacity():next.height)) throw new IllegalArgumentException("Invalid fuel slots");
        for (int i = 0; i < raw.size(); i++) {
            ItemStack stack = ItemStack.of(raw.getCompound(i));
            if (stack.isEmpty() || stack.getCount() > stack.getMaxStackSize() || CastingHeat.burnTime(stack) <= 0 || stack.is(Items.LAVA_BUCKET))
                throw new IllegalArgumentException("Invalid queued solid fuel");
            next.fuelSlots.add(stack);
        }
        next.paidRaw = ItemStack.of(tag.getCompound("PaidRaw")); next.paidFlux = ItemStack.of(tag.getCompound("PaidFlux"));
        next.progress = tag.getInt("Progress"); next.pendingRecipe = tag.getString("PendingRecipe");
        next.pendingIdentity = tag.contains("PendingIdentity", 10) ? CastingReservoirV009.Identity.load(tag.getCompound("PendingIdentity")) : null;
        boolean fluxUsed = !next.paidFlux.isEmpty();
        if (tag.getInt("Version") >= 2 && (!tag.contains("PaidFluxUsed", 1) || tag.getBoolean("PaidFluxUsed") != fluxUsed)
            || tag.getInt("Version") == 1 && next.paidRaw.isEmpty() != next.paidFlux.isEmpty()
            || next.progress < 0 || next.progress > 100
            || next.paidRaw.isEmpty() != (next.pendingIdentity == null)
            || next.paidRaw.isEmpty() && (fluxUsed || next.progress != 0 || !next.pendingRecipe.isEmpty())
            || !next.paidRaw.isEmpty() && (next.paidRaw.getCount() != 1
                || fluxUsed && (next.paidFlux.getCount() != 1 || !next.paidFlux.is(CastingRegistry.FLUX.get()))
                || !ItemStack.isSameItemSameTags(next.paidRaw, next.pendingIdentity.raw())
                || fluxUsed && !CastingReservoirV009.Identity.fluxThreshold(next.pendingIdentity.content(), next.pendingIdentity.threshold())
                || !fluxUsed && next.pendingIdentity.threshold() != CastingReservoirV009.Identity.naturalTemperature(next.pendingIdentity.content())
                || ResourceLocation.tryParse(next.pendingRecipe) == null || !next.matches(next.pendingIdentity)))
            throw new IllegalArgumentException("Invalid reserved paid material");
        if(tag.contains("BellowsSequence") || tag.contains("BellowsFrom") || tag.contains("LastGasTick")){
            if(!tag.contains("BellowsSequence",4) || !tag.contains("BellowsFrom",6) || !tag.contains("LastGasTick",4)
                || tag.getLong("BellowsSequence")<0 || !Double.isFinite(tag.getDouble("BellowsFrom"))
                || tag.getDouble("BellowsFrom")<0 || tag.getDouble("BellowsFrom")>2.5)
                throw new IllegalArgumentException("Invalid physical bellows/gas lifecycle");
            next.bellowsSequence=tag.getLong("BellowsSequence");next.bellowsFrom=tag.getDouble("BellowsFrom");next.lastGasTick=tag.getLong("LastGasTick");
        }
        next.pendingBlowMoles = tag.getDouble("PendingBlowMoles");
        if (!Double.isFinite(next.pendingBlowMoles) || next.pendingBlowMoles < 0 || next.pendingBlowMoles > 1_000_000)
            throw new IllegalArgumentException("Invalid pending gas");
        if(tag.contains("ValveControl") && !tag.contains("ValveControl",10))throw new IllegalArgumentException("Valve control type");
        next.valve=CastingValveControlV032.load(tag.contains("ValveControl",10)?tag.getCompound("ValveControl"):null,tag.getBoolean("ValveOpen"));
        next.lastTick = tag.getLong("LastTick");
        next.lastOutputTick = tag.getLong("LastOutputTick"); next.lastValveTick = tag.getLong("LastValveTick");
        if(next.valve.motion().turnStart()>next.lastValveTick || next.valve.motion().shakeStart()>next.lastValveTick)
            throw new IllegalArgumentException("Future valve motion");
        if (tag.contains("Enabled") && !tag.contains("Enabled", 1)
            || tag.contains("LastEnabledTick") && !tag.contains("LastEnabledTick", 4))
            throw new IllegalArgumentException("Invalid enable state");
        // Pre-integration WIP payloads lacked a switch; safely resume solids stopped.
        next.enabled = tag.getBoolean("Enabled");
        next.lastEnabledTick = tag.contains("LastEnabledTick", 4) ? tag.getLong("LastEnabledTick") : Long.MIN_VALUE;
        next.lastBlowTick = tag.getLong("LastBlowTick");
        if(next.bellowsSequence==0 && next.bellowsFrom!=0 || next.bellowsSequence>0
            && (next.lastBlowTick==Long.MIN_VALUE || next.lastBlowTick>Long.MAX_VALUE-CastingBellowsV009.DURATION))
            throw new IllegalArgumentException("Invalid persisted bellows epoch");
        if(tag.getCompound("Heat").getInt("Version")<3){
            long age=next.lastBlowTick==Long.MIN_VALUE?Long.MAX_VALUE:Math.max(0,next.lastTick-next.lastBlowTick);
            next.heat.blowTicks=(int)Math.min(next.heat.blowTicks,Math.max(0,CastingBellowsV009.DURATION-Math.min(age,CastingBellowsV009.DURATION)));
        }
        if(next.vacuum.entryAllocation()>next.crucible.snapshot().amount()
            || next.vacuum.outletAllocation()>(next.vacuum.outletFromTank() && next.tank!=null?next.tank.snapshot().amount():next.crucible.snapshot().amount())
            || next.vacuum.outletFromTank() && next.tank==null && next.vacuum.outletAllocation()>0)
            throw new IllegalArgumentException("Vacuum transit without paid source");
        return next;
    }
}
