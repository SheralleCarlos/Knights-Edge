package com.sheralle.knightsedge.client;

import com.google.gson.*;
import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.KnightsEdge;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Separate frozen flexible-stance schema; never consumes or rewrites the old26 bundle. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class StanceFlexData {
    private static final String[] LIMBS = {"right_arm", "left_arm", "right_leg", "left_leg"};
    private static Map<String, Clip> clips = Map.of();
    private static int[][][] legIndices;
    private static boolean loaded;
    private StanceFlexData() { }

    @SubscribeEvent public static void register(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) StanceFlexData::reload);
    }
    private static JsonObject read(ResourceManager resources, String name, String hash) throws Exception {
        byte[] bytes;
        try (var input = resources.open(new ResourceLocation(KnightsEdge.MOD_ID, "animations/stance_flex/" + name))) {
            bytes = input.readAllBytes();
        }
        if (!HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).equalsIgnoreCase(hash))
            throw new IllegalArgumentException("Frozen stance resource hash mismatch: " + name);
        return JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
    }
    private static void reload(ResourceManager resources) {
        Minecraft.getInstance().execute(() -> {
            StanceSilhouette.clearMasks();
            StanceFlexClientActions.clear();
        });
        try {
            JsonObject action = read(resources, "stance_flex_action.json", "BE58344FBC90287B67E7CEA948508F5D084344FF8BD161196AB3626466279CFD");
            JsonObject mesh = read(resources, "stance_flex_mesh.json", "9ED3349C266568C4F201DCE503EC2130EE21C2EF06CFB0234ABA666B94501150");
            if (!action.get("schema").getAsString().equals("stance_flex_action_v1_candidate")) throw new IllegalArgumentException("Stance schema");
            int[][][] indices = new int[2][25][4];
            for (int leg = 0; leg < 2; leg++) {
                for (int[] ring : indices[leg]) Arrays.fill(ring, -1);
                JsonArray vertices = mesh.getAsJsonObject("meshes").getAsJsonObject(LIMBS[leg + 2]).getAsJsonArray("vertices");
                for (int i = 0; i < vertices.size(); i++) {
                    float[] v = array(vertices.get(i), 3);
                    int y = Math.round(v[1] * 2);
                    int corner = (v[0] > 0 ? 1 : 0) + (v[2] > 0 ? 2 : 0);
                    if (y >= 0 && y <= 24) indices[leg][y][corner] = i;
                }
                for (int[] ring : indices[leg]) for (int i : ring) if (i < 0) throw new IllegalArgumentException("Missing leg ring");
            }
            Map<String, Clip> result = new HashMap<>();
            int total = 0;
            for (String name : List.of("prepare", "charge", "release", "cancel")) {
                JsonObject c = action.getAsJsonObject("clips").getAsJsonObject("spear.stance_" + name);
                List<Frame> frames = new ArrayList<>();
                for (JsonElement value : c.getAsJsonArray("frames")) {
                    JsonObject f = value.getAsJsonObject();
                    float[][] matrices = new float[4][];
                    float[] angles = new float[4];
                    float[][][] legs = new float[2][][];
                    for (int i = 0; i < 4; i++) {
                        JsonObject limb = f.getAsJsonObject("limbs").getAsJsonObject(LIMBS[i]);
                        matrices[i] = array(limb.get("matrix_world_bb"), 16);
                        angles[i] = number(limb.get("angle"));
                        if (i >= 2) {
                            JsonArray vertices = limb.getAsJsonArray("world_vertices");
                            legs[i - 2] = new float[vertices.size()][];
                            for (int v = 0; v < vertices.size(); v++) legs[i - 2][v] = array(vertices.get(v), 3);
                        }
                    }
                    frames.add(new Frame(number(f.get("time")), array(f.get("body_world_bb"), 16),
                            array(f.get("weapon_world_bb"), 16), array(f.get("head_position_bb"), 3), matrices, angles, legs));
                }
                total += frames.size();
                result.put(name, new Clip(number(c.get("length")), List.copyOf(frames)));
            }
            if (total != 685) throw new IllegalArgumentException("Frozen frame count");
            legIndices = indices; clips = Map.copyOf(result);
        } catch (Exception error) {
            clips = Map.of();
            LogUtils.getLogger().error("Flexible stance unavailable; preserving previous animation fallback", error);
        }
        loaded = true;
    }
    private static float number(JsonElement v) {
        float n = v.getAsFloat();
        if (!Float.isFinite(n)) throw new IllegalArgumentException("Non-finite stance sample");
        return n;
    }
    private static float[] array(JsonElement element, int size) {
        JsonArray a = element.getAsJsonArray();
        if (a.size() != size) throw new IllegalArgumentException("Stance vector size");
        float[] result = new float[size];
        for (int i = 0; i < size; i++) result[i] = number(a.get(i));
        return result;
    }
    static boolean available() { if (!loaded) reload(Minecraft.getInstance().getResourceManager()); return !clips.isEmpty(); }
    static float length(String name) { return clips.get(name).length; }
    static Frame sample(String name, float seconds) {
        Clip clip = clips.get(name);
        float t = Math.max(0, Math.min(clip.length, seconds));
        int low = 0, high = clip.frames.size() - 1;
        while (high - low > 1) { int mid = (low + high) / 2; if (clip.frames.get(mid).time <= t) low = mid; else high = mid; }
        Frame a = clip.frames.get(low), b = clip.frames.get(high);
        return mix(a, b, b.time == a.time ? 0 : (t - a.time) / (b.time - a.time));
    }
    private static final class MixScratch {
        final Matrix4f a = new Matrix4f(), b = new Matrix4f(), out = new Matrix4f();
        final Vector3f posA = new Vector3f(), posB = new Vector3f(), sclA = new Vector3f(), sclB = new Vector3f();
        final org.joml.Quaternionf rotA = new org.joml.Quaternionf(), rotB = new org.joml.Quaternionf();
    }
    private static final ThreadLocal<MixScratch> MIX_SCRATCH = ThreadLocal.withInitial(MixScratch::new);
    private static float[] mix(float[] a, float[] b, float t) {
        float[] result = new float[a.length];
        for (int i = 0; i < a.length; i++) result[i] = a[i] + (b[i] - a[i]) * t;
        return result;
    }
    private static float[] mixMatrix(float[] a, float[] b, float t) {
        float[] out = new float[16];
        if (t <= 0) { System.arraycopy(a, 0, out, 0, 16); return out; }
        if (t >= 1) { System.arraycopy(b, 0, out, 0, 16); return out; }
        MixScratch s = MIX_SCRATCH.get();
        s.a.set(a); s.b.set(b);
        blendTransformInto(s.a, s.b, t, s, s.out);
        return s.out.get(out);
    }
    private static Matrix4f blendTransformInto(Matrix4f start, Matrix4f end, float t, MixScratch s, Matrix4f dest) {
        boolean reflected = start.determinant3x3() < 0;
        if (reflected != (end.determinant3x3() < 0)) return start.lerp(end, t, dest);
        if (reflected) { start.scale(-1,1,1); end.scale(-1,1,1); }
        start.getTranslation(s.posA).lerp(end.getTranslation(s.posB), t);
        start.getScale(s.sclA).lerp(end.getScale(s.sclB), t);
        start.getUnnormalizedRotation(s.rotA).slerp(end.getUnnormalizedRotation(s.rotB), t);
        dest.translationRotateScale(s.posA, s.rotA, s.sclA);
        return reflected ? dest.scale(-1,1,1) : dest;
    }
    static Matrix4f blendTransform(Matrix4f a, Matrix4f b, float t) {
        if (t <= 0) return new Matrix4f(a);
        if (t >= 1) return new Matrix4f(b);
        MixScratch s = MIX_SCRATCH.get();
        s.a.set(a); s.b.set(b);
        return blendTransformInto(s.a, s.b, t, s, new Matrix4f());
    }
    static Frame mix(Frame a, Frame b, float t) {
        t = Math.max(0, Math.min(1, t));
        float[][] matrices = new float[4][];
        float[][][] legs = new float[2][][];
        for (int i = 0; i < 4; i++) matrices[i] = mixMatrix(a.limbs[i], b.limbs[i], t);
        for (int i = 0; i < 2; i++) {
            legs[i] = new float[a.legs[i].length][];
            for (int v = 0; v < legs[i].length; v++) legs[i][v] = mix(a.legs[i][v], b.legs[i][v], t);
        }
        return new Frame(a.time + (b.time - a.time) * t, mixMatrix(a.body, b.body, t), mixMatrix(a.weapon, b.weapon, t),
                mix(a.head, b.head, t), matrices, mix(a.angles, b.angles, t), legs);
    }
    static Vector3f[][] legEnds(Frame f, int leg) {
        Vector3f[][] ends = new Vector3f[2][4];
        for (int i = 0; i < 4; i++) {
            float[] h = f.legs[leg][legIndices[leg][0][i]];
            float[] t = f.legs[leg][legIndices[leg][24][i]];
            ends[0][i] = new Vector3f(h[0], h[1], h[2]);
            ends[1][i] = new Vector3f(t[0], t[1], t[2]);
        }
        return ends;
    }
    static Vector3f leg(Frame f, int leg, float x, float y, float z) {
        return leg(f, leg, x, y, z, new Vector3f());
    }
    static Vector3f leg(Frame f, int leg, float x, float y, float z, Vector3f out) {
        int ring = Math.max(0, Math.min(23, (int) Math.floor(y * 2)));
        float t = y * 2 - ring;
        float u = (x + 2) * 0.25F, v = (z + 2) * 0.25F;
        int[] r0 = legIndices[leg][ring], r1 = legIndices[leg][ring + 1];
        float[][] verts = f.legs[leg];
        float[] a0 = verts[r0[0]], b0 = verts[r1[0]];
        float[] a1 = verts[r0[1]], b1 = verts[r1[1]];
        float[] a2 = verts[r0[2]], b2 = verts[r1[2]];
        float[] a3 = verts[r0[3]], b3 = verts[r1[3]];
        float c0x = a0[0] + (b0[0] - a0[0]) * t, c0y = a0[1] + (b0[1] - a0[1]) * t, c0z = a0[2] + (b0[2] - a0[2]) * t;
        float c1x = a1[0] + (b1[0] - a1[0]) * t, c1y = a1[1] + (b1[1] - a1[1]) * t, c1z = a1[2] + (b1[2] - a1[2]) * t;
        float c2x = a2[0] + (b2[0] - a2[0]) * t, c2y = a2[1] + (b2[1] - a2[1]) * t, c2z = a2[2] + (b2[2] - a2[2]) * t;
        float c3x = a3[0] + (b3[0] - a3[0]) * t, c3y = a3[1] + (b3[1] - a3[1]) * t, c3z = a3[2] + (b3[2] - a3[2]) * t;
        float p0x = c0x + (c1x - c0x) * u, p0y = c0y + (c1y - c0y) * u, p0z = c0z + (c1z - c0z) * u;
        float p1x = c2x + (c3x - c2x) * u, p1y = c2y + (c3y - c2y) * u, p1z = c2z + (c3z - c2z) * u;
        return out.set(p0x + (p1x - p0x) * v, p0y + (p1y - p0y) * v, p0z + (p1z - p0z) * v);
    }
    static Vector3f javaPosition(Vector3f bb) { return new Vector3f(-bb.x, 24 - bb.y, bb.z); }
    static Matrix4f matrix(float[] values) { return new Matrix4f().set(values); }
    record Frame(float time, float[] body, float[] weapon, float[] head, float[][] limbs, float[] angles, float[][][] legs) { }
    private record Clip(float length, List<Frame> frames) { }
}
