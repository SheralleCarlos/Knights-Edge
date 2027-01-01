package com.sheralle.knightsedge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.SimpleAnimatedParticle;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Actual-player charge-only cosmetics. No gameplay state, preview data or shader overrides. */
public final class StanceChargeEffects {
    private static final Map<UUID, Charge> CHARGES = new HashMap<>();
    private static ClientLevel world;
    private static long clock;
    private static final int DELAY = 4, LIFE = 12, MAX_PLAYERS = 16, MAX_PARTICLES = 96;
    private StanceChargeEffects() { }

    private static String key(Player player) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || player.level() != mc.level || mc.player == null
                || !player.isAlive() || player.isSpectator() || player.isInvisible()
                || player.isPassenger() || player.isFallFlying() || player.isSleeping()
                || player.distanceToSqr(mc.player) > 32 * 32) return null;
        if (player == mc.player && (mc.screen != null || !mc.isWindowActive()
                || !mc.options.keyAttack.isDown() || player.containerMenu != player.inventoryMenu)) return null;
        String shield = ShieldSpearClientActions.chargeVfxKey(player);
        return shield != null ? shield : StanceClientActions.chargeVfxKey(player);
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (world != mc.level) { clear(); world = mc.level; }
        if (world == null || mc.player == null) { clear(); return; }
        if (mc.isPaused()) return;
        clock++;
        for (Iterator<Map.Entry<UUID, Charge>> it = CHARGES.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            Player player = world.getPlayerByUUID(entry.getKey());
            if (player == null || !entry.getValue().matches(player, key(player))) {
                entry.getValue().clear(); it.remove();
            }
        }
        for (Player player : world.players()) {
            String key = key(player);
            if (key != null && !CHARGES.containsKey(player.getUUID()) && CHARGES.size() < MAX_PLAYERS) {
                CHARGES.put(player.getUUID(), new Charge(player, key));
            }
        }
        int budget = MAX_PARTICLES - CHARGES.values().stream().mapToInt(c -> c.motes.size()).sum();
        for (var entry : CHARGES.entrySet()) {
            Player player = world.getPlayerByUUID(entry.getKey());
            if (player != null) budget -= entry.getValue().tick(mc, player, Math.max(0, budget));
        }
    }

    public static void stop(UUID player) {
        Charge charge = CHARGES.remove(player);
        if (charge != null) charge.clear();
    }

    public static void clear() {
        CHARGES.values().forEach(Charge::clear);
        CHARGES.clear();
        StanceSilhouette.clearMasks();
    }

    private static Charge active(Player player) {
        Charge charge = CHARGES.get(player.getUUID());
        if (charge != null && !charge.matches(player, key(player))) { stop(player.getUUID()); return null; }
        return charge;
    }

    private static void remove(Particle particle) { particle.scale(0); particle.remove(); }

    public static void captureRoot(Player player, PoseStack pose) {
        Charge charge = active(player);
        if (charge != null) charge.renderRootInverse = new Matrix4f(pose.last().pose()).invert();
    }

    static void posedTorso(Player player, PoseStack pose, Vector3f point) {
        Charge charge = active(player);
        if (charge == null || charge.renderRootInverse == null) return;
        Vector3f offset = new Matrix4f(charge.renderRootInverse).mul(pose.last().pose()).transformPosition(point);
        if (Float.isFinite(offset.x) && Float.isFinite(offset.y) && Float.isFinite(offset.z) && offset.lengthSquared() < 16) {
            charge.torsoOffset = new Vec3(offset.x,offset.y,offset.z); charge.torsoTick = clock;
        }
    }

    private static final class Charge {
        final String key;
        final int slot, entityId;
        final Item item;
        final long born = clock;
        final List<Mote> motes = new ArrayList<>();
        Matrix4f renderRootInverse;
        Vec3 torsoOffset;
        long torsoTick = Long.MIN_VALUE;
        Charge(Player player, String key) {
            this.key = key; slot = player.getInventory().selected; entityId = player.getId();
            item = player.getMainHandItem().getItem();
        }
        boolean matches(Player player, String current) {
            return key.equals(current) && entityId == player.getId()
                    && slot == player.getInventory().selected && item == player.getMainHandItem().getItem();
        }
        void clear() { motes.forEach(m -> remove(m.particle)); motes.clear(); }
        int tick(Minecraft mc, Player player, int budget) {
            // Prefer the actual rendered body affine. First-person/unrendered players
            // fall back to their current pose height without retaining a stale model pose.
            Vec3 center = player.position().add(torsoOffset != null && clock - torsoTick <= 2
                    ? torsoOffset : new Vec3(0, player.getBbHeight() * 0.55, 0));
            for (Iterator<Mote> it = motes.iterator(); it.hasNext();) {
                Mote mote = it.next();
                int age = (int) (clock - mote.born);
                if (age >= LIFE || !mote.particle.isAlive()) { remove(mote.particle); it.remove(); continue; }
                // Rebase to today's body center: its relative radius only decreases.
                Vec3 point = center.add(mote.offset.scale(1 - (double) age / LIFE));
                mote.particle.setParticleSpeed(0, 0, 0);
                mote.particle.setPos(point.x, point.y, point.z);
                float size = age <= 6 ? 1 : (LIFE - age) / 6F;
                mote.particle.scale(size / mote.size); mote.size = size;
            }
            return 0;
        }
    }

    private static final class Mote {
        final Particle particle;
        final Vec3 offset;
        final long born = clock;
        float size = 1;
        Mote(Particle particle, Vec3 offset) { this.particle = particle; this.offset = offset; }
    }

    static float silhouetteBrightness(Player player, float partial) {
        // Keep charge rendering subtle without full-screen white strobe flash.
        return -1;
    }
}
