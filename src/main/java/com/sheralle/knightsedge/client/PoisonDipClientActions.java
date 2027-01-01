package com.sheralle.knightsedge.client;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.network.PoisonDipNetwork;
import com.sheralle.knightsedge.util.PoisonDipTimeline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.sheralle.knightsedge.util.PoisonDipInbox;
import net.minecraft.network.Connection;
import net.minecraft.client.multiplayer.ClientPacketListener;

/** World anchored real-stack drawing; receive ordering is owned by the bounded pure inbox. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, value = Dist.CLIENT)
public final class PoisonDipClientActions {
    private static final Map<UUID, Visual> VISUALS = new HashMap<>();
    private static final Map<UUID, Applied> APPLIED = new java.util.LinkedHashMap<>();
    private static final PoisonDipInbox INBOX = new PoisonDipInbox();
    private static ClientLevel world;
    private static ClientPacketListener connection;
    private static volatile Object receiveEpoch = new Object();
    private static long clock, clientWorldEpoch;
    private PoisonDipClientActions() { }

    @Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Registration {
        @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
            PoisonDipNetwork.setClientReceiver(PoisonDipClientActions::receive, () -> receiveEpoch);
        }
    }
    private static void ensureWorld() {
        Minecraft mc = Minecraft.getInstance();
        ClientPacketListener next = mc.getConnection();
        if (connection != next || world != mc.level) {
            if (connection != next) INBOX.resetConnection();
            else INBOX.resetWorld();
            VISUALS.clear(); APPLIED.clear(); clock = 0;
            connection = next; world = mc.level; receiveEpoch = new Object(); clientWorldEpoch++;
        }
    }
    private static void receive(PoisonDipNetwork.Status packet, Connection source, Object queuedEpoch) {
        ensureWorld();
        if (queuedEpoch != receiveEpoch || world == null || connection == null || source == null
                || source != connection.getConnection() || !source.isConnected()
                || !world.dimension().location().equals(packet.dimension())
                || packet.cauldron() == null || packet.direction() == null) return;
        if (packet.active() && (packet.stack().isEmpty() || !(packet.stack().getItem() instanceof SpearItem))) return;
        PoisonDipInbox.Result accepted = INBOX.accept(new PoisonDipInbox.Message(packet.stream(), packet.owner(),
                packet.session(), packet.sequence(), packet.messageSequence(), packet.startTick(), packet.serverTick(),
                packet.active(), packet.cauldron().asLong(), packet.direction().ordinal()), clock);
        if (accepted == PoisonDipInbox.Result.REJECT) return;
        // One owner has at most one visual; a new generation retires its former custody atomically.
        VISUALS.values().removeIf(v -> v.packet.owner().equals(packet.owner()));
        if (accepted == PoisonDipInbox.Result.ACTIVE) VISUALS.put(packet.session(), new Visual(packet, clock));
        VISUALS.values().removeIf(v -> !INBOX.active(v.packet.owner(), v.packet.session(), clock));
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        ensureWorld();
        if (Minecraft.getInstance().isPaused()) return;
        clock++;
        INBOX.expire(clock);
        VISUALS.values().removeIf(v -> !INBOX.active(v.packet.owner(), v.packet.session(), clock));
    }
    private static double elapsed(Visual visual, float partial) {
        double elapsed = INBOX.elapsed(visual.packet.owner(), visual.packet.session(), clock, partial);
        return Double.isFinite(elapsed) ? elapsed : PoisonDipTimeline.DURATION_TICKS;
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        ensureWorld();
        Minecraft mc = Minecraft.getInstance();
        if (world == null || mc.player == null || VISUALS.isEmpty()) return;
        // Submission only: Forge's later normal/Fabulous drains consume this same source.
        // Oculus owns its readyUp/opaque/translucent drain sequence after AFTER_ENTITIES.
        // Never flush, finish or free an engine-owned queue from this event handler.
        var buffers = mc.renderBuffers().bufferSource();
        var camera = event.getCamera().getPosition();
        float partial = mc.isPaused() ? 0 : event.getPartialTick();
        for (Visual visual : VISUALS.values()) {
            var packet = visual.packet;
            if (clock - visual.received > 30 || !world.isLoaded(packet.cauldron())) continue;
            double elapsed = elapsed(visual, partial);
            if (elapsed >= PoisonDipTimeline.DURATION_TICKS || elapsed < 0) continue;
            double x = packet.cauldron().getX() + .5D;
            double y = packet.cauldron().getY() + .5D;
            double z = packet.cauldron().getZ() + .5D;
            if (mc.player.distanceToSqr(x, y, z) > 64 * 64) continue;
            // Current supplied spear geometry: all five materials share this blade-tip marker.
            var tip = new org.joml.Vector3f(4F, 22.8678F, 4F);
            var frame = PoisonDipTimeline.frame(elapsed, packet.direction());
            var sample = PoisonDipAnimation.sample(frame);
            if (sample == null) continue;
            var pose = event.getPoseStack();
            pose.pushPose();
            try {
                // block_anchor is the UNROTATED block centre, applied exactly once.
                pose.translate(x - camera.x, y - camera.y, z - camera.z);
                pose.translate(sample.positionBlocks().x, sample.positionBlocks().y, sample.positionBlocks().z);
                pose.mulPose(sample.rotation());
                // NONE applies the model's 2x root transform after this pose. Anchor the authored
                // tip in pre-transform coordinates so the rendered weapon stays centered on the track.
                pose.translate(.5D - tip.x / 8D, .5D - tip.y / 8D, .5D - tip.z / 8D);
                mc.getItemRenderer().renderStatic(packet.stack(), ItemDisplayContext.NONE,
                        LevelRenderer.getLightColor(world, packet.cauldron().above()), OverlayTexture.NO_OVERLAY,
                        pose, buffers, world, 0);
                Applied applied = APPLIED.get(packet.owner());
                if (applied == null || !applied.packet.session().equals(packet.session())) {
                    applied = new Applied(); applied.packet = packet; APPLIED.put(packet.owner(), applied);
                }
                applied.packet = packet; applied.frame = frame; applied.elapsed = elapsed; applied.clock = clock;
                applied.tipX = x + sample.positionBlocks().x; applied.tipY = y + sample.positionBlocks().y;
                applied.tipZ = z + sample.positionBlocks().z; applied.applications++; applied.renderTick = world.getGameTime();
                while (APPLIED.size() > 128) APPLIED.remove(APPLIED.keySet().iterator().next());
            } finally { pose.popPose(); }
        }
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        VISUALS.clear(); APPLIED.clear(); INBOX.resetConnection(); world = null; connection = null; clock = 0;
        receiveEpoch = new Object(); clientWorldEpoch++;
    }
    /** Bounded read-only SceneProbe; received expectations and render-submitted evidence stay separate. */
    public static Map<String, Object> diagnosticSnapshot() {
        var player = Minecraft.getInstance().player;
        if (player == null) return Map.of("schemaVersion", 1, "side", "client", "active", false,
                "actualRenderApplications", 0L);
        return diagnosticSnapshot(player.getUUID());
    }
    public static Map<String, Object> diagnosticSnapshot(UUID owner) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.isSameThread()) return Map.of("schemaVersion", 1, "side", "client", "status", "WRONG_THREAD");
        Map<String, Object> root = new java.util.LinkedHashMap<>();
        root.put("schemaVersion", 1); root.put("side", "client"); root.put("ownerUUID", owner.toString());
        root.put("clientWorldEpoch", clientWorldEpoch); root.put("ownerHighWaterEntries", INBOX.ownerCount());
        root.put("retiredMessageFloor", INBOX.replayFloor());
        root.put("product", Map.of("codeSource", String.valueOf(PoisonDipClientActions.class.getProtectionDomain().getCodeSource().getLocation()),
                "sha256", "QA_MUST_HASH_ACTUAL_LOADED_JAR"));
        Visual received = null;
        for (Visual value : VISUALS.values()) if (value.packet.owner().equals(owner)) { received = value; break; }
        if (received != null) root.put("received", Map.of("sessionUUID", received.packet.session().toString(),
                "active", true, "direction", received.packet.direction().suffix, "startTick", received.packet.startTick(),
                "serverTick", received.packet.serverTick(), "receivedClock", received.received,
                "streamEpoch", received.packet.stream().toString(), "messageSequence", received.packet.messageSequence()));
        else root.put("received", Map.of("active", false));
        root.put("active", received != null);
        if (received != null) {
            root.put("sessionId", received.packet.session().toString()); root.put("sequence", received.packet.sequence());
            root.put("direction", received.packet.direction().suffix);
            root.put("streamEpoch", received.packet.stream().toString()); root.put("messageSequence", received.packet.messageSequence());
        }
        Applied applied = APPLIED.get(owner);
        if (applied != null) {
            Map<String, Object> draw = new java.util.LinkedHashMap<>();
            draw.put("sessionUUID", applied.packet.session().toString()); draw.put("custodyUUID", applied.packet.session().toString());
            draw.put("sequence", applied.packet.sequence());
            draw.put("streamEpoch", applied.packet.stream().toString()); draw.put("messageSequence", applied.packet.messageSequence());
            draw.put("assetSHA256", "36DB268E27C14368E63824CB5105A019F3CD0665B28B4B6882F1D9C85EB89A11");
            draw.put("clip", applied.frame.clip()); draw.put("clipSeconds", applied.frame.seconds());
            draw.put("phase", applied.frame.clip().split("[._]")[1]); draw.put("direction", applied.packet.direction().suffix);
            draw.put("startTick", applied.packet.startTick()); draw.put("appliedClock", applied.clock);
            draw.put("serverTickAtSnapshot", applied.packet.serverTick()); draw.put("elapsedTicksApplied", applied.elapsed);
            draw.put("anchor", java.util.List.of(applied.packet.cauldron().getX() + .5D, applied.packet.cauldron().getY() + .5D, applied.packet.cauldron().getZ() + .5D));
            draw.put("actualRenderedStackNBT", applied.packet.stack().save(new net.minecraft.nbt.CompoundTag()).toString());
            draw.put("renderStaticSubmitted", true); draw.put("gpuPixelsVerified", false);
            draw.put("ageTicks", Math.max(0, clock - applied.clock)); root.put("applied", draw);
            root.put("lastAppliedPhase", draw.get("phase")); root.put("lastAppliedClip", applied.frame.clip());
            root.put("lastAppliedTipAnchor", java.util.List.of(applied.tipX, applied.tipY, applied.tipZ));
            root.put("actualRenderApplications", applied.applications); root.put("lastRenderTick", applied.renderTick);
        } else {
            root.put("applied", Map.of("renderStaticSubmitted", false, "gpuPixelsVerified", false));
            root.put("actualRenderApplications", 0L); root.put("lastRenderTick", -1L);
            root.put("lastAppliedPhase", "none"); root.put("lastAppliedClip", "none");
            root.put("lastAppliedTipAnchor", java.util.List.of());
        }
        return root;
    }

    private static final class Applied {
        PoisonDipNetwork.Status packet;
        PoisonDipTimeline.Frame frame;
        double elapsed, tipX, tipY, tipZ;
        long clock, applications, renderTick;
    }
    private record Visual(PoisonDipNetwork.Status packet, long received) { }
}
