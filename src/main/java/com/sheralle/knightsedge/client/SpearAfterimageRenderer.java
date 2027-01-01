package com.sheralle.knightsedge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 * Forward-piercing AXIAL 3D spear afterimages ("戳出残影", NOT swinging fan trails!).
 * Captures strictly ONE clean peak thrust pose per beat (1, 2, 3) during forward burst windows ONLY,
 * and projects 3 luminous cyan-silver echoes straight backward along the spear's own shaft axis (-Y).
 * Zero echoes are spawned during side transitions, coils, or retract back to upright carry!
 */
final class SpearAfterimageRenderer {
    private static final int BEATS = 3;
    private static final double ECHO_LIFE_TICKS = 5.4D;
    // Project piercing echoes FORWARD (+Y along shaft tip!) + tight orthogonal spread so they NEVER hide
    // inside the opaque spear shaft ("戳出三道清晰的青银突刺虚影", zero swinging/wiper arc!).
    private static final float[] ECHO_FWD_BLOCKS = {0.28F, 0.56F, 0.86F};
    private static final float[] ECHO_SIDE_X = {-0.18F, +0.18F, 0.00F};
    private static final float[] ECHO_SIDE_Z = {-0.10F, +0.12F, +0.18F};
    private static final float[] ECHO_ALPHA_SCALE = {0.72F, 0.52F, 0.34F};
    private static final RenderType GHOST_TYPE = RenderType.entityTranslucentEmissive(InventoryMenu.BLOCK_ATLAS, false);
    private static final Map<String, BeatEchoes> ECHOES = new HashMap<>();
    private static ClientLevel world;

    private static boolean irisChecked;
    private static Object irisInstance;
    private static Method irisShadowMethod;

    private SpearAfterimageRenderer() { }

    private static boolean isShadowPass() {
        if (!irisChecked) {
            irisChecked = true;
            try {
                Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                irisInstance = api.getMethod("getInstance").invoke(null);
                irisShadowMethod = api.getMethod("isRenderingShadowPass");
            } catch (Throwable ignored) {
                irisInstance = null;
                irisShadowMethod = null;
            }
        }
        if (irisInstance == null || irisShadowMethod == null) return false;
        try {
            return Boolean.TRUE.equals(irisShadowMethod.invoke(irisInstance));
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean hasTrail(LivingEntity entity, String channel) {
        if (entity == null) return false;
        ensureWorld();
        if (PhantomFlurryClientActions.active(entity)) return true;
        BeatEchoes b = ECHOES.get(key(entity, channel));
        return b != null && b.hasLive(nowTicks(entity));
    }

    static void recordAndRender(LivingEntity entity, String channel, ItemStack stack,
                                PoseStack livePose, MultiBufferSource buffers, int light,
                                ItemInHandRenderer handRenderer) {
        if (entity == null || stack == null || stack.isEmpty() || isShadowPass()) return;
        ensureWorld();
        float partial = Minecraft.getInstance().getFrameTime();
        int beat = PhantomFlurryClientActions.activeBurstBeat(entity, partial);
        String k = key(entity, channel);
        BeatEchoes b = ECHOES.get(k);
        double now = nowTicks(entity);
        if (beat == 0 && (b == null || !b.hasLive(now))) {
            if (b != null) ECHOES.remove(k);
            return;
        }
        if (b == null) {
            b = new BeatEchoes();
            ECHOES.put(k, b);
        }
        if (beat >= 1 && beat <= BEATS) {
            int bi = beat - 1;
            // New combo cycle guard: clear stale echoes if Beat 1 restarted.
            if (bi == 0 && b.valid[0] && (now < b.time[0] || now - b.time[0] > 7.0D)) {
                b.clearAll();
            }
            // Refresh forward pose strictly during THIS beat's forward burst/impact peak (never on retract!).
            b.poses[bi].set(livePose.last().pose());
            b.normals[bi].set(livePose.last().normal());
            b.time[bi] = now;
            b.valid[bi] = true;
        }
        // Render locked forward-piercing axial echoes oldest-to-newest with NO depth write.
        for (int bi = 0; bi < BEATS; bi++) {
            if (!b.valid[bi]) continue;
            double age = now - b.time[bi];
            if (age < 0.0D || age > ECHO_LIFE_TICKS) continue;
            float u = (float) (age / ECHO_LIFE_TICKS);
            float fade = (float) Math.pow(1.0F - u, 1.35D);
            boolean isCurrentBeat = (beat == bi + 1);
            // Current beat projects 3 depth-stacked axial piercing spears shooting forward;
            // previous beats linger cleanly as 2 tight fading thrust ghosts ("百裂戳刺"!).
            int count = isCurrentBeat ? 3 : 2;
            for (int e = count - 1; e >= 0; e--) {
                float alpha = ECHO_ALPHA_SCALE[e] * fade * (isCurrentBeat ? 1.0F : 0.82F);
                if (alpha < 0.04F) continue;
                float fwd = ECHO_FWD_BLOCKS[e] + (float) (age * 0.045D);
                float ox = ECHO_SIDE_X[e] * (bi == 1 ? -1.0F : 1.0F);
                float oz = ECHO_SIDE_Z[e] * (bi == 0 ? 1.0F : (bi == 1 ? -1.0F : 0.6F));
                GhostBuffers ghost = new GhostBuffers(buffers, alpha);
                PoseStack copy = new PoseStack();
                copy.last().pose().set(b.poses[bi]);
                copy.last().normal().set(b.normals[bi]);
                // Shoot forward along local +Y shaft axis with tight parallel offset around the target!
                copy.translate(ox, fwd, oz);
                handRenderer.renderItem(entity, stack, ItemDisplayContext.NONE, false, copy, ghost, LightTexture.FULL_BRIGHT);
            }
        }
        if (beat == 0 && !b.hasLive(now)) {
            ECHOES.remove(k);
        }
    }

    static void clear() { ECHOES.clear(); }

    private static void ensureWorld() {
        ClientLevel next = Minecraft.getInstance().level;
        if (next != world) {
            ECHOES.clear();
            world = next;
        }
    }

    private static double nowTicks(LivingEntity entity) {
        return entity.tickCount + (double) Minecraft.getInstance().getFrameTime();
    }

    private static String key(LivingEntity entity, String channel) {
        return entity.getId() + ":" + channel;
    }

    private static final class BeatEchoes {
        final Matrix4f[] poses = new Matrix4f[BEATS];
        final Matrix3f[] normals = new Matrix3f[BEATS];
        final double[] time = new double[BEATS];
        final boolean[] valid = new boolean[BEATS];

        BeatEchoes() {
            for (int i = 0; i < BEATS; i++) {
                poses[i] = new Matrix4f();
                normals[i] = new Matrix3f();
            }
        }

        void clearAll() {
            for (int i = 0; i < BEATS; i++) valid[i] = false;
        }

        boolean hasLive(double now) {
            for (int i = 0; i < BEATS; i++) {
                if (valid[i]) {
                    double age = now - time[i];
                    if (age >= 0.0D && age <= ECHO_LIFE_TICKS) return true;
                }
            }
            return false;
        }
    }

    private static final class GhostBuffers implements MultiBufferSource {
        private final MultiBufferSource delegate;
        private final float alpha;

        GhostBuffers(MultiBufferSource delegate, float alpha) {
            this.delegate = delegate;
            this.alpha = alpha;
        }

        @Override
        public VertexConsumer getBuffer(RenderType type) {
            if (type.toString().contains("glint")) return DISCARD;
            return new TintedConsumer(delegate.getBuffer(GHOST_TYPE), alpha);
        }
    }

    private static final class TintedConsumer implements VertexConsumer {
        private final VertexConsumer out;
        private final float alpha;

        TintedConsumer(VertexConsumer out, float alpha) {
            this.out = out;
            this.alpha = alpha;
        }

        @Override public VertexConsumer vertex(double x, double y, double z) { return out.vertex(x, y, z); }
        @Override public VertexConsumer color(int r, int g, int b, int a) {
            // Grounded forged-steel silver-white persistence-of-vision afterimage (zero magic cyan glow).
            int nr = Math.min(255, Math.max(0, Math.round(r * 0.38F + 232.0F * 0.62F)));
            int ng = Math.min(255, Math.max(0, Math.round(g * 0.38F + 236.0F * 0.62F)));
            int nb = Math.min(255, Math.max(0, Math.round(b * 0.38F + 242.0F * 0.62F)));
            int na = Math.min(255, Math.max(0, Math.round(a * alpha * 0.88F)));
            return out.color(nr, ng, nb, na);
        }
        @Override public VertexConsumer uv(float u, float v) { return out.uv(u, v); }
        @Override public VertexConsumer uv2(int u, int v) { return out.uv2(u, v); }
        @Override public VertexConsumer overlayCoords(int u, int v) { return out.overlayCoords(u, v); }
        @Override public VertexConsumer normal(float x, float y, float z) { return out.normal(x, y, z); }
        @Override public void defaultColor(int r, int g, int b, int a) { out.defaultColor(r, g, b, a); }
        @Override public void unsetDefaultColor() { out.unsetDefaultColor(); }
        @Override public void endVertex() { out.endVertex(); }
    }

    private static final VertexConsumer DISCARD = new VertexConsumer() {
        @Override public VertexConsumer vertex(double x, double y, double z) { return this; }
        @Override public VertexConsumer color(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer uv(float u, float v) { return this; }
        @Override public VertexConsumer uv2(int u, int v) { return this; }
        @Override public VertexConsumer overlayCoords(int u, int v) { return this; }
        @Override public VertexConsumer normal(float x, float y, float z) { return this; }
        @Override public void defaultColor(int r, int g, int b, int a) { }
        @Override public void unsetDefaultColor() { }
        @Override public void endVertex() { }
    };
}
