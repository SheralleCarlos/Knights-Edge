package com.sheralle.knightsedge.casting;

import java.util.ArrayDeque;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Sole cooler entitlement; presentation packets never hydrate the paid ledger. */
public final class CastingCoolerEntityV009 extends BlockEntity {
    public record Visual(UUID epoch, long sequence, long tick, int amount, int progress,
                         String content, CompoundTag raw, CompoundTag ready, boolean invalid) {
        public Visual { raw = raw.copy(); ready = ready.copy(); }
        public CompoundTag raw() { return raw.copy(); }
        public CompoundTag ready() { return ready.copy(); }
    }

    private BlockPos receiptSource;
    private UUID receiptEpoch;
    private long receiptTick = Long.MIN_VALUE;
    private int receiptAmount, sourceAmount;
    public int amount() { return cooling.liquid().amount(); }
    void receiptV009(BlockPos source,UUID epoch,long tick,int moved,int remaining) {
        receiptSource=source.immutable();receiptEpoch=epoch;receiptTick=tick;receiptAmount=moved;sourceAmount=remaining;
        changed();
    }

    private CastingCoolingV009 cooling = new CastingCoolingV009();
    private CompoundTag quarantined;
    private long revision, sequence;
    private UUID epoch = UUID.randomUUID();
    private Visual clientVisual;
    private CompoundTag clientFlow;
    public CompoundTag receiptVisual() { return clientFlow==null?new CompoundTag():clientFlow.copy(); }
    private final ArrayDeque<UUID> retiredEpochs = new ArrayDeque<>();

    public CastingCoolerEntityV009(BlockPos pos, BlockState state) { super(CastingRegistry.COOLER_ENTITY.get(), pos, state); }
    public void setRemoved() {
        clientFlow=null;clientVisual = null; retiredEpochs.clear();
        super.setRemoved();
    }
    public long revision() { return revision; }
    public Visual clientVisual() { return clientVisual; }
    public int receiveFrom(CastingProcessV009 source, boolean formed, boolean actualRoute, long serverTick) {
        if (level == null || level.isClientSide || quarantined != null || source == null || isRemoved()
            || level.getBlockEntity(worldPosition)!=this || !getBlockState().is(CastingRegistry.COOLER.get())
            || level.captureBlockSnapshots || level.restoringBlockSnapshots || serverTick != level.getGameTime()) return 0;
        int moved = source.transferTo(cooling, formed, actualRoute, serverTick);
        if (moved > 0) changed();
        return moved;
    }
    public static void tick(Level level, BlockPos pos, BlockState state, CastingCoolerEntityV009 cooler) {
        if (level.isClientSide || cooler.quarantined != null) return;
        int before = cooler.cooling.progress(), amount = cooler.cooling.liquid().amount();
        cooler.cooling.tick(level.getGameTime());
        boolean expired=cooler.receiptAmount>0 && level.getGameTime()>cooler.receiptTick;
        if(expired)cooler.receiptAmount=0;
        if (expired || before != cooler.cooling.progress() || amount != cooler.cooling.liquid().amount()) cooler.changed();
    }
    public boolean takeReady(ServerPlayer player) {
        if (level == null || level.isClientSide || player.level() != level || quarantined != null) return false;
        ItemStack result = cooling.takeOutput();
        if (result.isEmpty()) return false;
        changed();
        if (!player.getInventory().add(result)) player.drop(result, false);
        return true;
    }
    public void placed() { changed(); }
    private void changed() {
        revision = Math.min(Long.MAX_VALUE, revision + (revision == Long.MAX_VALUE ? 0 : 1));
        sequence = Math.min(Long.MAX_VALUE, sequence + (sequence == Long.MAX_VALUE ? 0 : 1));
        setChanged();
        if (level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        if (quarantined != null) { tag.put("QuarantinedPayload", quarantined.copy()); return; }
        tag.putInt("StorageVersion", 1); tag.putLong("Revision", revision); tag.put("Cooling", cooling.save());
    }
    public void load(CompoundTag tag) {
        super.load(tag);
        if (level != null && level.isClientSide) return;
        receiptSource=null;receiptEpoch=null;receiptTick=Long.MIN_VALUE;receiptAmount=sourceAmount=0;
        cooling = new CastingCoolingV009(); quarantined = null; revision = sequence = 0;
        epoch = UUID.randomUUID(); clientVisual = null; clientFlow=null; retiredEpochs.clear();
        if (tag.contains("QuarantinedPayload", 10)) { quarantined = tag.getCompound("QuarantinedPayload").copy(); return; }
        try {
            if (!tag.contains("StorageVersion", 3) || tag.getInt("StorageVersion") != 1
                || !tag.contains("Revision", 4) || tag.getLong("Revision") < 0 || !tag.contains("Cooling", 10))
                throw new IllegalArgumentException("Invalid cooler storage");
            CastingCoolingV009 checked = new CastingCoolingV009(); checked.load(tag.getCompound("Cooling"));
            cooling = checked; revision = tag.getLong("Revision");
        } catch (RuntimeException invalid) { quarantined = tag.copy(); }
    }
    public ItemStack dropSnapshot() {
        ItemStack result = new ItemStack(CastingRegistry.COOLER.get());
        CompoundTag paid = new CompoundTag(); saveAdditional(paid);
        result.getOrCreateTag().put("CastingPayload", paid); return result;
    }
    public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag(); tag.putInt("VisualVersion", 2); tag.putLong("Owner", worldPosition.asLong());
        tag.putUUID("Epoch", epoch); tag.putLong("Sequence", sequence); tag.putLong("Tick", level == null ? 0 : level.getGameTime());
        var liquid = cooling.liquid(); var identity = liquid.identity();
        tag.putInt("Amount", liquid.amount()); tag.putInt("Progress", cooling.progress());
        tag.putString("Content", identity == null ? "" : identity.content().toString());
        tag.put("Raw", CastingVisualState.displayStack(identity == null ? ItemStack.EMPTY : identity.raw()));
        tag.put("Ready", CastingVisualState.displayStack(cooling.output())); tag.putBoolean("Invalid", quarantined != null);
        tag.putLong("ReceiptTick",receiptTick);tag.putInt("Committed",level!=null && level.getGameTime()==receiptTick?receiptAmount:0);
        tag.putInt("SourceAmount",sourceAmount);
        if(receiptSource!=null && receiptEpoch!=null){tag.putLong("Source",receiptSource.asLong());tag.putUUID("SourceEpoch",receiptEpoch);}
        return tag;
    }
    public void handleUpdateTag(CompoundTag tag) {
        if (level == null || !level.isClientSide) return;
        if (tag.sizeInBytes() > 34000 || !tag.contains("VisualVersion", 3) || tag.getInt("VisualVersion") != 2
            || !tag.contains("Owner", 4) || tag.getLong("Owner") != worldPosition.asLong() || !tag.hasUUID("Epoch")
            || !tag.contains("Sequence", 4) || tag.getLong("Sequence") < 0 || !tag.contains("Tick", 4)
            || !tag.contains("Amount", 3) || tag.getInt("Amount") < 0 || tag.getInt("Amount") > 100
            || !tag.contains("Progress", 3) || tag.getInt("Progress") < 0 || tag.getInt("Progress") >= 60
            || !tag.contains("Content", 8) || !tag.contains("Raw", 10) || !tag.contains("Ready", 10) || !tag.contains("Invalid", 1)) return;
        String content = tag.getString("Content");
        if (!content.isEmpty() && CastingVisualState.material(content) == 0
            || tag.getInt("Amount") > 0 && content.isEmpty()
            || tag.getInt("Progress") > 0 && tag.getInt("Amount") != 100
            || tag.getCompound("Raw").sizeInBytes() > 16384 || tag.getCompound("Ready").sizeInBytes() > 16384) return;
        if(!tag.contains("ReceiptTick",4) || !tag.contains("Committed",3) || tag.getInt("Committed")<0 || tag.getInt("Committed")>20
            || !tag.contains("SourceAmount",3) || tag.getInt("SourceAmount")<0 || tag.getInt("SourceAmount")>600)return;
        if(tag.contains("Source")){
            if(!tag.contains("Source",4) || !tag.hasUUID("SourceEpoch"))return;
            BlockPos source=BlockPos.of(tag.getLong("Source"));
            if(Math.abs((long)source.getX()-worldPosition.getX())>20 || Math.abs((long)source.getY()-worldPosition.getY())>20
                || Math.abs((long)source.getZ()-worldPosition.getZ())>20)return;
        }else if(tag.getInt("Committed")>0)return;
        UUID incoming = tag.getUUID("Epoch"); long incomingSequence = tag.getLong("Sequence"), tick = tag.getLong("Tick");
        if (retiredEpochs.contains(incoming)) return;
        if (clientVisual != null) {
            if (incoming.equals(clientVisual.epoch())) { if (incomingSequence <= clientVisual.sequence()) return; }
            else {
                if (tick < clientVisual.tick()) return;
                retiredEpochs.addLast(clientVisual.epoch()); if (retiredEpochs.size() > 8) retiredEpochs.removeFirst();
            }
        }
        clientFlow=tag.copy();
        clientVisual = new Visual(incoming, incomingSequence, tick, tag.getInt("Amount"), tag.getInt("Progress"),
            content, tag.getCompound("Raw"), tag.getCompound("Ready"), tag.getBoolean("Invalid"));
    }
    public Packet<ClientGamePacketListener> getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
    public void onDataPacket(Connection connection, ClientboundBlockEntityDataPacket packet) {
        if (packet.getTag() != null) handleUpdateTag(packet.getTag());
    }
}
