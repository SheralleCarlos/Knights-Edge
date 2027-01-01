package com.sheralle.knightsedge.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.KnightsEdge;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/** Native Blockbench world samples. No replay of rejected or missing legacy clips. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class SpearOrdinaryAnimation {
    private static final ResourceLocation RESOURCE = new ResourceLocation(KnightsEdge.MOD_ID,
            "animations/spear_actions.world.json");
    static final String SOURCE_SHA = "6109DAF983B4192DC81F08EE55E8DC7EFD4E9E607EE299D9426EB5C07A9BC803";
    static final String EXPORT_SHA = "863AA23A3E0D5865EDA6792B2FA57C2ED58D68FD1C11D930B9377BD8BB3732E2";
    private static final String[] NAMES = {"idle", "walk", "sprint", "crouch_idle", "crouch_walk",
            "attack", "crouch_attack", "thrust", "hold", "walk_two_hand", "retract", "crouch_thrust",
            "crouch_hold", "crouch_walk_two_hand", "crouch_retract", "elytra_flight",
            "elytra_attack_start", "elytra_attack_hold", "elytra_attack_end", "mounted_attack_start",
            "mounted_attack_hold", "mounted_attack_end", "mounted_charge", "sprint_two_hand",
            "shield_attack_first", "shield_attack"};
    private static final String[] BONES = {"player_root", "waist", "body", "head", "right_arm",
            "left_arm", "right_leg", "left_leg", "spear"};
    private static final Matrix4f BASIS = new Matrix4f().translation(0, 24, 0).scale(-1, -1, 1);
    private static Map<String, Clip> clips = Map.of();
    private static boolean loaded;

    private SpearOrdinaryAnimation() { }

    @SubscribeEvent
    public static void registerReload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) SpearOrdinaryAnimation::reload);
    }

    private static void reload(ResourceManager manager) {
        clips = Map.of();
        loaded = true;
        if (manager.getResource(RESOURCE).isEmpty()) return;
        try (var stream = manager.getResourceOrThrow(RESOURCE).open()) {
            byte[] bytes = stream.readAllBytes();
            if (!EXPORT_SHA.equalsIgnoreCase(java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("SHA-256").digest(bytes)))) {
                throw new IllegalArgumentException("Wrong full animation export hash");
            }
            JsonObject root = JsonParser.parseString(new String(bytes, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            if (!"spear_world_samples_v1".equals(root.get("schema").getAsString())
                    || !SOURCE_SHA.equalsIgnoreCase(root.get("source_sha256").getAsString())
                    || !"blockbench_world".equals(root.get("coordinate_space").getAsString())
                    || root.get("sample_rate").getAsInt() != 120) throw new IllegalArgumentException("Wrong native export contract");
            JsonObject data = root.getAsJsonObject("clips");
            if (data.size() != NAMES.length) throw new IllegalArgumentException("Expected twenty-six clips");
            Map<String, Vector3f> origins = new HashMap<>();
            for (String name : BONES) origins.put(name, vector(root.getAsJsonObject("bind_origins").getAsJsonArray(name)));
            JsonObject flightZero = data.getAsJsonObject("spear.elytra_flight").getAsJsonArray("frames")
                    .get(0).getAsJsonObject().getAsJsonObject("bones");
            Vector3f rootOrigin = origins.get("player_root");
            Matrix4f previewInverse = matrix(flightZero.getAsJsonArray("player_root"))
                    .translate(-rootOrigin.x, -rootOrigin.y, -rootOrigin.z).invert();
            Map<String, Clip> result = new HashMap<>();
            for (String name : NAMES) {
                JsonObject clip = data.getAsJsonObject("spear." + name);
                float length = finite(clip.get("length"));
                String loop = clip.get("loop").getAsString();
                if (length <= 0 || !(loop.equals("loop") || loop.equals("hold") || loop.equals("once"))) {
                    throw new IllegalArgumentException("Invalid length/loop for " + name);
                }
                NavigableMap<Float, SpearAnimationSamples.Sample> frames = new TreeMap<>();
                float previous = -1;
                for (JsonElement entry : clip.getAsJsonArray("frames")) {
                    JsonObject frame = entry.getAsJsonObject();
                    float time = finite(frame.get("time"));
                    // A native key and the grid can round to the same float; the later sample wins.
                    if (time < 0 || time > length + 0.0001F || time < previous) throw new IllegalArgumentException("Invalid frame order");
                    previous = time;
                    Map<String, Matrix4f> bones = new HashMap<>();
                    for (String bone : BONES) {
                        Matrix4f world = matrix(frame.getAsJsonObject("bones").getAsJsonArray(bone));
                        if (name.startsWith("elytra_")) world = new Matrix4f(previewInverse).mul(world);
                        Vector3f origin = origins.get(bone);
                        bones.put(bone, new Matrix4f(BASIS).mul(world)
                                .translate(-origin.x, -origin.y, -origin.z).mul(BASIS));
                    }
                    frames.put(time, pose(bones, origins));
                }
                if (frames.size() < 2 || frames.firstKey() != 0 || Math.abs(frames.lastKey() - length) > 0.0001F) {
                    throw new IllegalArgumentException("Missing animation endpoints");
                }
                result.put(name, new Clip(length, loop.equals("loop"), frames));
            }
            clips = Map.copyOf(result);
        } catch (Exception exception) {
            LogUtils.getLogger().warn("Native spear world samples unavailable; retaining vanilla rendering", exception);
        }
    }

    static SpearAnimationSamples.Sample pose(Map<String, Matrix4f> bones, Map<String, Vector3f> origins) {
        SpearAnimationSamples.Part right = part(bones.get("right_arm"), new Vector3f(-5, 2, 0));
        SpearAnimationSamples.Part left = part(bones.get("left_arm"), new Vector3f(5, 2, 0));
        Vector3f weaponOrigin = new Matrix4f(BASIS).transformPosition(new Vector3f(origins.get("spear")));
        SpearAnimationSamples.Part weapon = part(bones.get("spear"), new Vector3f(weaponOrigin));
        return new SpearAnimationSamples.Sample(right.rotation(), left.rotation(), weapon.rotation(),
                new Vector3f(weapon.position()).sub(weaponOrigin).div(16), right.position(), left.position(),
                part(bones.get("body"), new Vector3f()), part(bones.get("head"), new Vector3f()),
                part(bones.get("right_leg"), new Vector3f(-1.9F, 12, 0)),
                part(bones.get("left_leg"), new Vector3f(1.9F, 12, 0)));
    }

    static SpearAnimationSamples.Part part(Matrix4f affine, Vector3f bindOrigin) {
        return new SpearAnimationSamples.Part(affine.getUnnormalizedRotation(new Quaternionf()).normalize(),
                affine.transformPosition(bindOrigin));
    }

    static Matrix4f matrix(JsonArray values) {
        if (values.size() != 16) throw new IllegalArgumentException("Expected column-major 4x4");
        float[] elements = new float[16];
        for (int i = 0; i < elements.length; i++) elements[i] = finite(values.get(i));
        Matrix4f matrix = new Matrix4f().set(elements);
        Vector3f scale = matrix.getScale(new Vector3f());
        if (Math.abs(scale.x - 1) > 0.0001F || Math.abs(scale.y - 1) > 0.0001F || Math.abs(scale.z - 1) > 0.0001F
                || Math.abs(matrix.determinant() - 1) > 0.0002F
                || Math.abs(matrix.m03()) + Math.abs(matrix.m13()) + Math.abs(matrix.m23()) > 0.0001F
                || Math.abs(matrix.m33() - 1) > 0.0001F) throw new IllegalArgumentException("Non-rigid sample");
        return matrix;
    }

    static Vector3f vector(JsonArray values) {
        if (values.size() != 3) throw new IllegalArgumentException("Expected origin triple");
        return new Vector3f(finite(values.get(0)), finite(values.get(1)), finite(values.get(2)));
    }

    private static float finite(JsonElement value) {
        float number = value.getAsFloat();
        if (!Float.isFinite(number)) throw new IllegalArgumentException("Non-finite sample");
        return number;
    }

    public static boolean available() {
        if (!loaded) reload(Minecraft.getInstance().getResourceManager());
        return !clips.isEmpty();
    }

    public static float length(String name) { return clips.get(name).length; }

    public static SpearAnimationSamples.Sample sample(String name, float seconds) {
        Clip clip = clips.get(name);
        if (clip == null) throw new IllegalStateException("Missing world clip: " + name);
        float time = clip.loop ? Math.max(0, seconds) % clip.length : Mth.clamp(seconds, 0, clip.length);
        var before = clip.frames.floorEntry(time);
        var after = clip.frames.ceilingEntry(time);
        if (before == null) return clip.frames.firstEntry().getValue();
        if (after == null || before.getKey().equals(after.getKey())) return before.getValue();
        return before.getValue().blend(after.getValue(), (time - before.getKey()) / (after.getKey() - before.getKey()));
    }

    private record Clip(float length, boolean loop, NavigableMap<Float, SpearAnimationSamples.Sample> frames) { }
}
