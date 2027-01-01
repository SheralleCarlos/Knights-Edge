package com.sheralle.knightsedge.event;

import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.network.PoisonDipNetwork;
import com.sheralle.knightsedge.registry.ModSounds;
import com.sheralle.knightsedge.util.PoisonDipTimeline;
import com.sheralle.knightsedge.util.PoisonTemperingLease;
import com.sheralle.knightsedge.util.PolearmReturn;
import net.minecraft.advancements.Advancement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import com.sheralle.knightsedge.block.PoisonCauldronBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Existing refill transaction, now exposing the original package's thirteen-clip visual session. */
public class SpearVenomTemperingEvents {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int TEMPERING_DURATION_TICKS = PoisonDipTimeline.DURATION_TICKS;
    private static final double MAX_CANCEL_DISTANCE_SQR = 16.0D;
    private static final ResourceLocation VENOM_TEMPERING_ADVANCEMENT_ID =
            new ResourceLocation(KnightsEdge.MOD_ID, "venom_tempering");
    private static long nextSequence, nextMessageSequence;
    private static net.minecraft.server.MinecraftServer streamServer;
    private static UUID streamEpoch;
    private static final Map<UUID, TemperingSession> RECENT = new java.util.LinkedHashMap<>();
    private static final Map<UUID, TemperingSession> SESSIONS_BY_PLAYER = new HashMap<>();
    private static final Map<CauldronKey, UUID> CAULDRON_OCCUPANCY = new HashMap<>();

    public static void tryStartTempering(ServerPlayer player, ServerLevel level, BlockPos pos,
                                         BlockState state, ItemStack stack, SpearItem weapon) {
        if (player.serverLevel() != level || player.getMainHandItem() != stack || stack.isEmpty() || stack.getItem() != weapon
                || !(stack.getItem() instanceof SpearItem) || !player.isAlive() || player.isSpectator()
                || !(state.getBlock() instanceof PoisonCauldronBlock)
                || !PoisonCauldronBlock.hasLiquid(state)
                || !PoisonCauldronEvents.isPoisonCauldron(level, pos)
                || SpearPoisonRefillEvents.getRefillState(stack, weapon) != SpearPoisonRefillEvents.RefillState.READY) return;
        UUID owner = player.getUUID();
        CauldronKey key = new CauldronKey(level.dimension().location(), pos.asLong());
        if (SESSIONS_BY_PLAYER.containsKey(owner) || CAULDRON_OCCUPANCY.containsKey(key)) return;
        ItemStack stored = stack.copy();
        // One server-owned, equal-probability choice for this ENTIRE operation.
        PoisonDipTimeline.Direction direction = PoisonDipTimeline.Direction.values()[level.random.nextInt(4)];
        ensureStream(level.getServer());
        TemperingSession session = new TemperingSession(player, level, pos.immutable(), stored,
                level.getGameTime(), direction);
        player.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        player.containerMenu.broadcastChanges();
        SESSIONS_BY_PLAYER.put(owner, session);
        CAULDRON_OCCUPANCY.put(key, owner);
        sync(session, true);
        ModSounds.play(level, pos, ModSounds.VENOM_TEMPER_START);
        LOGGER.info("Venom tempering started | player={} | pos={} | durationTicks={} | direction={} | animation={} | spearRemoved=true",
                player.getScoreboardName(), pos, TEMPERING_DURATION_TICKS, direction, session.animationId);
    }

    @SubscribeEvent public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        for (TemperingSession session : new ArrayList<>(SESSIONS_BY_PLAYER.values())) {
            if (session.lease.isClosed()) continue;
            if (session.returnPending) {
                ServerPlayer present = event.getServer().getPlayerList().getPlayer(session.owner.getUUID());
                finishReturn(session, present == null ? session.owner : present);
                continue;
            }
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(session.owner.getUUID());
            if (player == null) { cancelSession(session, session.owner, "owner_absent"); continue; }
            if (player.level() != session.level) { cancelSession(session, player, "wrong_dimension"); continue; }
            if (!valid(player, session)) continue;
            long elapsed = session.level.getGameTime() - session.startGameTime;
            if (elapsed < 0) { cancelSession(session, player, "clock_reversed"); continue; }
            emitTemperingParticles(session.level, session, elapsed); // Existing particles, unchanged.
            if (elapsed >= TEMPERING_DURATION_TICKS) completeSession(session, player);
            else if (elapsed % 10 == 0 || elapsed == PoisonDipTimeline.FALL_START
                    || elapsed == PoisonDipTimeline.SOAK_START || elapsed == PoisonDipTimeline.WITHDRAW_START) sync(session, true);
        }
    }

    private static boolean valid(ServerPlayer player, TemperingSession session) {
        BlockState state = session.level.getBlockState(session.cauldronPos);
        if (!PoisonCauldronEvents.isPoisonCauldron(session.level, session.cauldronPos)
                || !(state.getBlock() instanceof PoisonCauldronBlock)
                || !PoisonCauldronBlock.hasLiquid(state)) {
            cancelSession(session, player, "cauldron_missing_or_invalid"); return false;
        }
        if (player.isSpectator() || !player.isAlive() || player.isRemoved()) {
            cancelSession(session, player, "player_invalid_state"); return false;
        }
        if (player.distanceToSqr(session.cauldronPos.getX() + .5D, session.cauldronPos.getY() + .5D,
                session.cauldronPos.getZ() + .5D) > MAX_CANCEL_DISTANCE_SQR) {
            cancelSession(session, player, "player_too_far"); return false;
        }
        if (!(session.storedSpear.getItem() instanceof SpearItem weapon)
                || SpearPoisonRefillEvents.getRefillState(session.storedSpear, weapon) != SpearPoisonRefillEvents.RefillState.READY) {
            cancelSession(session, player, "refill_state_changed"); return false;
        }
        return true;
    }

    private static void emitTemperingParticles(ServerLevel level, TemperingSession session, long elapsedTicks) {
        if (elapsedTicks % 10L != 0L) return;
        double centerX = session.cauldronPos.getX() + .5D;
        double centerY = session.cauldronPos.getY() + .75D;
        double centerZ = session.cauldronPos.getZ() + .5D;
        level.sendParticles(ParticleTypes.POOF, centerX, centerY, centerZ, 2, .12D, .02D, .12D, .002D);
        level.sendParticles(new ItemParticleOption(ParticleTypes.ITEM, new ItemStack(Items.FERMENTED_SPIDER_EYE)),
                centerX, centerY + .08D, centerZ, 1, .08D, .03D, .08D, 0);
    }

    private static void completeSession(TemperingSession session, ServerPlayer player) {
        if (!session.lease.claimCommit()) return;
        if (!(session.storedSpear.getItem() instanceof SpearItem weapon)
                || !SpearPoisonRefillEvents.completeRefillAfterAnimation(player, session.level,
                session.cauldronPos, session.storedSpear, weapon)) {
            cancelSession(session, player, "completion_validation_failed"); return;
        }
        session.completionTick = session.level.getGameTime();
        session.endReason = "completed";
        session.returnPending = true;
        finishReturn(session, player);
    }
    private static void finishReturn(TemperingSession session, ServerPlayer player) {
        if (!returnOnce(session, player, session.endReason)) {
            // Keep custody and the occupancy lease. No re-charge, close, discard or fake success.
            if (!session.visualEnded) { sync(session, false); session.visualEnded = true; }
            return;
        }
        try {
            if (session.completionTick >= 0 && !session.completionFeedbackGiven) {
                session.completionFeedbackGiven = true;
                session.level.playSound(null, session.cauldronPos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, .45F, 1.15F);
                awardAdvancement(player);
            }
        } finally { cleanupSession(session); }
    }

    /** Lifecycle cancellation only; no new player gesture. Does not refill or consume a cauldron layer. */
    public static void cancelTempering(ServerPlayer player) {
        TemperingSession session = SESSIONS_BY_PLAYER.get(player.getUUID());
        if (session != null) cancelSession(session, player, "cancelled");
    }
    private static void cancelSession(TemperingSession session, ServerPlayer player, String reason) {
        if (session.lease.isClosed()) return;
        session.lease.cancelCommit();
        if (session.completionTick < 0) session.endReason = reason;
        session.returnPending = true;
        finishReturn(session, player == null ? session.owner : player);
    }
    private static boolean returnOnce(TemperingSession session, ServerPlayer player, String reason) {
        if (session.lease.isReturned()) return true;
        if (!session.lease.claimReturn()) return false;
        // Diagnostic copy only: never put this copy in an inventory or in the world.
        ItemStack returnedSnapshot = session.storedSpear.copy();
        PolearmReturn.Destination destination;
        try { destination = PolearmReturn.transfer(player, session.storedSpear); }
        catch (RuntimeException error) {
            // Unknown side-effect state: keep the reservation, never blindly retry and duplicate.
            session.returnRoute = "TRANSFER_EXCEPTION_UNCERTAIN";
            throw error;
        }
        if (destination == PolearmReturn.Destination.RETAINED) {
            session.lease.releaseUntransferredReturn(); return false;
        }
        session.lease.confirmReturn();
        session.returnTick = session.level.getGameTime(); session.returnCount++;
        session.returnStack = returnedSnapshot; session.returnRoute = destination.name(); session.returnPending = false;
        player.containerMenu.broadcastChanges();
        LOGGER.info("Venom tempering spear returned | player={} | method={} | reason={}",
                player.getScoreboardName(), destination, reason);
        return true;
    }
    private static void cleanupSession(TemperingSession session) {
        if (!session.lease.isReturned() || !session.lease.close()) return;
        session.terminalTick = session.level.getGameTime();
        remember(session);
        SESSIONS_BY_PLAYER.remove(session.owner.getUUID(), session);
        CAULDRON_OCCUPANCY.remove(new CauldronKey(session.level.dimension().location(), session.cauldronPos.asLong()), session.owner.getUUID());
        sync(session, false);
    }
    private static void sync(TemperingSession session, boolean active) {
        session.lastMessageSequence = ++nextMessageSequence;
        PoisonDipNetwork.Status snapshot = new PoisonDipNetwork.Status(session.stream, session.animationId, session.owner.getUUID(), session.sequence, session.lastMessageSequence,
                session.level.dimension().location(), session.cauldronPos, session.direction, session.startGameTime,
                session.level.getGameTime(), active, active ? session.storedSpear.copy() : ItemStack.EMPTY);
        // Entire dimension receives the small heartbeat so late observers join the CURRENT phase.
        for (ServerPlayer viewer : session.level.players()) {
            try { PoisonDipNetwork.send(viewer, snapshot); }
            catch (RuntimeException error) { LOGGER.warn("Poison animation sync failed for {}", viewer.getUUID(), error); }
        }
    }
    private static void awardAdvancement(ServerPlayer player) {
        Advancement advancement = player.server.getAdvancements().getAdvancement(VENOM_TEMPERING_ADVANCEMENT_ID);
        if (advancement == null) { LOGGER.warn("Venom tempering advancement missing | id={}", VENOM_TEMPERING_ADVANCEMENT_ID); return; }
        var progress = player.getAdvancements().getOrStartProgress(advancement);
        for (String criterion : progress.getRemainingCriteria()) player.getAdvancements().award(advancement, criterion);
    }

    @SubscribeEvent public void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) cancelTempering(player);
    }
    @SubscribeEvent public void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) cancelTempering(player);
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) cancelTempering(player);
    }
    @SubscribeEvent public void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) cancelTempering(player);
    }
    @SubscribeEvent public void onStopping(ServerStoppingEvent event) {
        try {
            for (TemperingSession session : new ArrayList<>(SESSIONS_BY_PLAYER.values())) {
                ServerPlayer player = event.getServer().getPlayerList().getPlayer(session.owner.getUUID());
                try { cancelSession(session, player == null ? session.owner : player, "server_stopping"); }
                catch (RuntimeException error) { LOGGER.error("Tempering shutdown return failed", error); }
            }
        } finally { RECENT.clear(); /* Untransferred custody is deliberately NOT discarded. */ }
    }

    /** Read-only SceneProbe. Invoke on the owning server thread; never mutates a session. */
    public static Map<String, Object> diagnosticSnapshot(ServerPlayer player) {
        return diagnosticSnapshot(player.getUUID());
    }
    public static Map<String, Object> diagnosticSnapshot(UUID owner) {
        TemperingSession session = SESSIONS_BY_PLAYER.get(owner);
        if (session == null) session = RECENT.get(owner);
        if (session == null) return Map.of("schemaVersion", 1, "side", "server", "active", false, "ownerUUID", owner.toString());
        if (!session.level.getServer().isSameThread())
            return Map.of("schemaVersion", 1, "side", "server", "status", "WRONG_THREAD");
        Map<String, Object> root = new java.util.LinkedHashMap<>();
        root.put("schemaVersion", 1); root.put("side", "server");
        root.put("product", Map.of("codeSource", String.valueOf(SpearVenomTemperingEvents.class.getProtectionDomain().getCodeSource().getLocation()),
                "sha256", "QA_MUST_HASH_ACTUAL_LOADED_JAR"));
        root.put("sessionUUID", session.animationId.toString()); root.put("custodyUUID", session.animationId.toString());
        root.put("ownerUUID", owner.toString()); root.put("sequence", session.sequence);
        root.put("streamEpoch", session.stream.toString()); root.put("messageSequence", session.lastMessageSequence);
        root.put("active", !session.lease.isClosed() && !session.returnPending); root.put("sessionId", session.animationId.toString());
        root.put("custodyId", session.animationId.toString()); root.put("startTick", session.startGameTime);
        root.put("direction", session.direction.suffix);
        long tick = session.level.getGameTime();
        long animationTick = session.lease.isClosed() ? session.terminalTick : tick;
        var frame = PoisonDipTimeline.frame(Math.max(0, animationTick - session.startGameTime), session.direction);
        root.put("animation", Map.of("assetSHA256", "36DB268E27C14368E63824CB5105A019F3CD0665B28B4B6882F1D9C85EB89A11",
                "sourceArchiveSHA256", "EA69B31918864862F012A88156077000A57F6517CF305C6DC410AEC885026227",
                "clip", frame.clip(), "phase", session.lease.isClosed() ? session.endReason : frame.clip().split("[._]")[1],
                "direction", session.direction.suffix, "active", !session.lease.isClosed() && !session.returnPending, "startTick", session.startGameTime,
                "serverTick", tick, "anchor", java.util.List.of(session.cauldronPos.getX() + .5D, session.cauldronPos.getY() + .5D, session.cauldronPos.getZ() + .5D),
                "evidence", "SERVER_STATE_NOT_CLIENT_APPLIED"));
        Map<String, Object> poison = new java.util.LinkedHashMap<>();
        poison.put("originalWeaponNBT", session.originalStack.save(new net.minecraft.nbt.CompoundTag()).toString());
        poison.put("currentCustodyNBT", session.storedSpear.save(new net.minecraft.nbt.CompoundTag()).toString());
        poison.put("returnedWeaponNBT", session.returnStack.save(new net.minecraft.nbt.CompoundTag()).toString());
        ItemStack observed = session.lease.isReturned() ? session.returnStack : session.storedSpear;
        poison.put("amount", observed.getItem() instanceof SpearItem weapon ? weapon.getCurrentPoisonAmount(observed) : 0);
        poison.put("cauldronPos", java.util.List.of(session.cauldronPos.getX(), session.cauldronPos.getY(), session.cauldronPos.getZ()));
        poison.put("dimension", session.level.dimension().location().toString());
        poison.put("initialCauldronLevel", session.initialCauldronLevel);
        if (session.level.isLoaded(session.cauldronPos)) {
            BlockState state = session.level.getBlockState(session.cauldronPos);
            poison.put("currentCauldronLevel", state.hasProperty(PoisonCauldronBlock.LEVEL) ? state.getValue(PoisonCauldronBlock.LEVEL) : 0);
        } else poison.put("currentCauldronLevel", "UNLOADED");
        poison.put("returnTick", session.returnTick); poison.put("completionTick", session.completionTick);
        poison.put("terminalTick", session.terminalTick); poison.put("sequence", session.sequence);
        poison.put("returned", session.lease.isReturned()); poison.put("completed", session.completionTick >= 0);
        poison.put("endReason", session.endReason); root.put("poison", poison);
        root.put("phase", session.lease.isClosed() ? session.endReason : frame.clip().split("[._]")[1]);
        root.put("anchor", Map.of("pos", poison.get("cauldronPos"), "level", poison.get("currentCauldronLevel"),
                "center", java.util.List.of(session.cauldronPos.getX() + .5D, session.cauldronPos.getY() + .5D, session.cauldronPos.getZ() + .5D)));
        root.put("originalItemSNBT", poison.get("originalWeaponNBT"));
        root.put("itemId", String.valueOf(net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(session.originalStack.getItem())));
        root.put("PoisonAmount", poison.get("amount")); root.put("returnTick", session.returnTick);
        root.put("finishTick", session.completionTick); root.put("cancelTick", session.completionTick < 0 ? session.terminalTick : -1);
        root.put("returnCount", session.returnCount); root.put("returnPending", session.returnPending);
        root.put("returnRoute", session.returnRoute);
        return root;
    }
    private static void remember(TemperingSession session) {
        RECENT.put(session.owner.getUUID(), session);
        while (RECENT.size() > 128) RECENT.remove(RECENT.keySet().iterator().next());
    }

    private static void ensureStream(net.minecraft.server.MinecraftServer server) {
        if (streamServer == server) return;
        // A different logical server gets a different stream, independently of custody generations.
        streamServer = server; streamEpoch = UUID.randomUUID(); nextSequence = nextMessageSequence = 0;
    }

    private record CauldronKey(ResourceLocation dimension, long pos) { }
    private static final class TemperingSession {
        final UUID stream = streamEpoch;
        final UUID animationId = UUID.randomUUID();
        final long sequence = ++nextSequence;
        final ServerPlayer owner;
        final ServerLevel level;
        final BlockPos cauldronPos;
        final ItemStack storedSpear;
        final ItemStack originalStack;
        ItemStack returnStack = ItemStack.EMPTY;
        final int initialCauldronLevel;
        int returnCount;
        boolean returnPending, visualEnded, completionFeedbackGiven;
        String returnRoute = "CUSTODY";
        long lastMessageSequence;
        long completionTick = -1, returnTick = -1, terminalTick = -1;
        String endReason = "active";
        final long startGameTime;
        final PoisonDipTimeline.Direction direction;
        final PoisonTemperingLease lease = new PoisonTemperingLease();
        TemperingSession(ServerPlayer owner, ServerLevel level, BlockPos cauldronPos, ItemStack storedSpear,
                         long startGameTime, PoisonDipTimeline.Direction direction) {
            this.owner = owner; this.level = level; this.cauldronPos = cauldronPos;
            this.storedSpear = storedSpear; this.originalStack = storedSpear.copy();
            this.initialCauldronLevel = PoisonCauldronBlock.getPoisonLevel(level.getBlockState(cauldronPos));
            this.startGameTime = startGameTime; this.direction = direction;
        }
    }
}
