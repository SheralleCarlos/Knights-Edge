package com.sheralle.knightsedge.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.util.GeAttackContract;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/** Independent frozen loader for the approved GE-ATTACK-FLEX-V002 production copy. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class GeAttackFlexData {
    private static final String ACTION_HASH = "BE29149A42636A5073A738B5EC23D55B3E17143D4317112FC22B629C47CAFE85";
    private static final String MESH_HASH = "9ED3349C266568C4F201DCE503EC2130EE21C2EF06CFB0234ABA666B94501150";
    private static final String FULL_CLIP = "ge.overhead_hook_attack";
    private static final String HEAVY_CLIP = "ge.heavy_smash";
    private static final String[] LIMBS = {"right_arm", "left_arm", "right_leg", "left_leg"};
    private static final Map<String, ExpectedClip> EXPECTED = Map.of(
            FULL_CLIP, new ExpectedClip(1.25F, 301),
            HEAVY_CLIP, new ExpectedClip(1.80F, 433),
            "ge.attack_prepare", new ExpectedClip(0.24F, 58),
            "ge.attack_smash_hook", new ExpectedClip(0.66F, 159),
            "ge.attack_recover", new ExpectedClip(0.35F, 85));

    private static Map<String, Clip> clips = Map.of();
    private static int[][][] legIndices;
    private static float[][][] restLegs;
    private static boolean loaded;

    private GeAttackFlexData() { }

    @SubscribeEvent
    public static void register(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) GeAttackFlexData::reload);
    }

    private static JsonObject read(ResourceManager resources, String path, String hash) throws Exception {
        byte[] bytes;
        try (var input = resources.open(new ResourceLocation(KnightsEdge.MOD_ID, path))) {
            bytes = input.readAllBytes();
        }
        String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        if (!actual.equalsIgnoreCase(hash)) throw new IllegalArgumentException("Frozen Ge resource hash mismatch: " + path);
        return JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static void reload(ResourceManager resources) {
        Minecraft.getInstance().execute(GeAttackFlexClientActions::clear);
        try {
            JsonObject action = read(resources, "animations/ge_attack/ge_attack_flex_action.json", ACTION_HASH);
            JsonObject mesh = read(resources, "animations/stance_flex/stance_flex_mesh.json", MESH_HASH);
            if (!"stance_flex_action_v1_candidate".equals(action.get("schema").getAsString())
                    || !GeAttackContract.REVISION.equals(action.get("revision").getAsString())
                    || action.get("sample_rate").getAsInt() != 240)
                throw new IllegalArgumentException("Ge attack contract metadata");

            int[][][] indices = legIndices(mesh);
            float[][][] neutralLegs = restLegs(mesh);
            Map<String, Clip> result = new HashMap<>();
            int total = 0;
            JsonObject sourceClips = action.getAsJsonObject("clips");
            if (!sourceClips.keySet().equals(EXPECTED.keySet())) throw new IllegalArgumentException("Ge attack clip set");
            for (Map.Entry<String, ExpectedClip> expectedEntry : EXPECTED.entrySet()) {
                String name = expectedEntry.getKey();
                ExpectedClip expected = expectedEntry.getValue();
                JsonObject source = sourceClips.getAsJsonObject(name);
                float length = number(source.get("length"));
                JsonArray sourceFrames = source.getAsJsonArray("frames");
                if (Math.abs(length - expected.length) > 1.0E-5F || sourceFrames.size() != expected.frames)
                    throw new IllegalArgumentException("Ge attack frozen clip mismatch: " + name);
                List<StanceFlexData.Frame> frames = new ArrayList<>(sourceFrames.size());
                for (JsonElement value : sourceFrames) frames.add(frame(value.getAsJsonObject()));
                total += frames.size();
                result.put(name, new Clip(length, List.copyOf(frames)));
            }
            if (total != 1036) throw new IllegalArgumentException("Ge attack frozen frame count");
            legIndices = indices;
            restLegs = neutralLegs;
            clips = Map.copyOf(result);
        } catch (Exception error) {
            clips = Map.of();
            legIndices = null;
            restLegs = null;
            LogUtils.getLogger().error("GE-ATTACK-FLEX-V002 unavailable; no spear animation fallback will be used", error);
        }
        loaded = true;
    }

    private static int[][][] legIndices(JsonObject mesh) {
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
            for (int[] ring : indices[leg]) for (int i : ring)
                if (i < 0) throw new IllegalArgumentException("Missing Ge leg ring");
        }
        return indices;
    }

    private static float[][][] restLegs(JsonObject mesh) {
        float[][][] result = new float[2][][];
        for (int leg = 0; leg < 2; leg++) {
            JsonArray vertices = mesh.getAsJsonObject("meshes").getAsJsonObject(LIMBS[leg + 2]).getAsJsonArray("vertices");
            result[leg] = new float[vertices.size()][];
            for (int i = 0; i < vertices.size(); i++) result[leg][i] = array(vertices.get(i), 3);
        }
        return result;
    }

    static float[][] restLeg(int leg) {
        return restLegs == null ? null : restLegs[leg];
    }

    private static StanceFlexData.Frame frame(JsonObject frame) {
        float[][] matrices = new float[4][];
        float[] angles = new float[4];
        float[][][] legs = new float[2][][];
        JsonObject limbs = frame.getAsJsonObject("limbs");
        for (int i = 0; i < LIMBS.length; i++) {
            JsonObject limb = limbs.getAsJsonObject(LIMBS[i]);
            matrices[i] = array(limb.get("matrix_world_bb"), 16);
            angles[i] = number(limb.get("angle"));
            if (i >= 2) {
                JsonArray vertices = limb.getAsJsonArray("world_vertices");
                legs[i - 2] = new float[vertices.size()][];
                for (int v = 0; v < vertices.size(); v++) legs[i - 2][v] = array(vertices.get(v), 3);
            }
        }
        return new StanceFlexData.Frame(number(frame.get("time")), array(frame.get("body_world_bb"), 16),
                array(frame.get("weapon_world_bb"), 16), array(frame.get("head_position_bb"), 3),
                matrices, angles, legs);
    }

    private static float number(JsonElement value) {
        float number = value.getAsFloat();
        if (!Float.isFinite(number)) throw new IllegalArgumentException("Non-finite Ge attack sample");
        return number;
    }

    private static float[] array(JsonElement element, int size) {
        JsonArray values = element.getAsJsonArray();
        if (values.size() != size) throw new IllegalArgumentException("Ge attack vector size");
        float[] result = new float[size];
        for (int i = 0; i < size; i++) result[i] = number(values.get(i));
        return result;
    }

    static boolean available() {
        if (!loaded) reload(Minecraft.getInstance().getResourceManager());
        return !clips.isEmpty();
    }

    static float length() {
        return clips.get(FULL_CLIP).length;
    }

    static float heavyLength() {
        return clips.get(HEAVY_CLIP).length;
    }

    static StanceFlexData.Frame sample(float seconds) {
        return sampleClip(FULL_CLIP, seconds);
    }

    static StanceFlexData.Frame sampleHeavy(float seconds) {
        return sampleClip(HEAVY_CLIP, seconds);
    }

    private static StanceFlexData.Frame sampleClip(String clipName, float seconds) {
        Clip clip = clips.get(clipName);
        float time = Math.max(0, Math.min(clip.length, seconds));
        int low = 0, high = clip.frames.size() - 1;
        while (high - low > 1) {
            int middle = (low + high) / 2;
            if (clip.frames.get(middle).time() <= time) low = middle;
            else high = middle;
        }
        StanceFlexData.Frame a = clip.frames.get(low), b = clip.frames.get(high);
        float amount = b.time() == a.time() ? 0 : (time - a.time()) / (b.time() - a.time());
        return StanceFlexData.mix(a, b, amount);
    }

    static org.joml.Vector3f leg(StanceFlexData.Frame frame, int leg, float x, float y, float z) {
        return leg(frame, leg, x, y, z, new org.joml.Vector3f());
    }

    static org.joml.Vector3f leg(StanceFlexData.Frame frame, int leg, float x, float y, float z,
                                         org.joml.Vector3f result) {
        int ring = Math.max(0, Math.min(23, (int) Math.floor(y * 2)));
        float amount = y * 2 - ring;
        float u = (x + 2) / 4, v = (z + 2) / 4;
        float[] a0 = frame.legs()[leg][legIndices[leg][ring][0]], b0 = frame.legs()[leg][legIndices[leg][ring + 1][0]];
        float[] a1 = frame.legs()[leg][legIndices[leg][ring][1]], b1 = frame.legs()[leg][legIndices[leg][ring + 1][1]];
        float[] a2 = frame.legs()[leg][legIndices[leg][ring][2]], b2 = frame.legs()[leg][legIndices[leg][ring + 1][2]];
        float[] a3 = frame.legs()[leg][legIndices[leg][ring][3]], b3 = frame.legs()[leg][legIndices[leg][ring + 1][3]];
        float px0 = a0[0] + (b0[0] - a0[0]) * amount, py0 = a0[1] + (b0[1] - a0[1]) * amount, pz0 = a0[2] + (b0[2] - a0[2]) * amount;
        float px1 = a1[0] + (b1[0] - a1[0]) * amount, py1 = a1[1] + (b1[1] - a1[1]) * amount, pz1 = a1[2] + (b1[2] - a1[2]) * amount;
        float px2 = a2[0] + (b2[0] - a2[0]) * amount, py2 = a2[1] + (b2[1] - a2[1]) * amount, pz2 = a2[2] + (b2[2] - a2[2]) * amount;
        float px3 = a3[0] + (b3[0] - a3[0]) * amount, py3 = a3[1] + (b3[1] - a3[1]) * amount, pz3 = a3[2] + (b3[2] - a3[2]) * amount;
        float x0 = px0 + (px1 - px0) * u, y0 = py0 + (py1 - py0) * u, z0 = pz0 + (pz1 - pz0) * u;
        float x1 = px2 + (px3 - px2) * u, y1 = py2 + (py3 - py2) * u, z1 = pz2 + (pz3 - pz2) * u;
        return result.set(x0 + (x1 - x0) * v, y0 + (y1 - y0) * v, z0 + (z1 - z0) * v);
    }

    private record ExpectedClip(float length, int frames) { }
    private record Clip(float length, List<StanceFlexData.Frame> frames) { }
}
