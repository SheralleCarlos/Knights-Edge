package com.sheralle.knightsedge.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.util.PoisonDipTimeline;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/** Numeric original-package tracks; NOT a procedural substitute or a demo clip. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class PoisonDipAnimation {
    private static final ResourceLocation RESOURCE = new ResourceLocation(KnightsEdge.MOD_ID,
            "animations/spear_poison_dip.animation.json");
    private static final String SHA = "36DB268E27C14368E63824CB5105A019F3CD0665B28B4B6882F1D9C85EB89A11";
    private static Map<String, Clip> clips = Map.of();
    private static boolean loaded;
    private PoisonDipAnimation() { }

    @SubscribeEvent public static void register(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) PoisonDipAnimation::reload);
    }

    private static void reload(ResourceManager resources) {
        clips = Map.of();
        loaded = true;
        try (var input = resources.open(RESOURCE)) {
            byte[] bytes = input.readAllBytes();
            if (!SHA.equalsIgnoreCase(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))))
                throw new IllegalArgumentException("Wrong original poison package SHA");
            JsonObject root = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            if (!"1.8.0".equals(root.get("format_version").getAsString())) throw new IllegalArgumentException("Poison format");
            JsonObject data = root.getAsJsonObject("animations");
            if (data.size() != 13) throw new IllegalArgumentException("Expected original thirteen clips");
            Map<String, Clip> result = new HashMap<>();
            readClip(data, result, "poison.dip", .9F, false);
            for (PoisonDipTimeline.Direction direction : PoisonDipTimeline.Direction.values()) {
                readClip(data, result, "poison.fall_" + direction.suffix, .8F, false);
                readClip(data, result, "poison.soak_" + direction.suffix, 1.6F, true);
                readClip(data, result, "poison.withdraw_" + direction.suffix, 1.35F, false);
            }
            clips = Map.copyOf(result);
        } catch (Exception error) {
            LogUtils.getLogger().error("Original poison-dip animation unavailable; no fabricated pose fallback", error);
        }
    }

    private static void readClip(JsonObject data, Map<String, Clip> result, String name, float length, boolean loop) {
        JsonObject clip = data.getAsJsonObject(name);
        if (Math.abs(clip.get("animation_length").getAsFloat() - length) > .00001F
                || (loop ? !clip.get("loop").getAsBoolean() : !"hold_on_last_frame".equals(clip.get("loop").getAsString())))
            throw new IllegalArgumentException("Original clip contract: " + name);
        JsonObject bones = clip.getAsJsonObject("bones");
        if (bones.size() != 1 || !bones.has("spear")) throw new IllegalArgumentException("Poison bone mapping");
        JsonObject spear = bones.getAsJsonObject("spear");
        result.put(name, new Clip(length, loop, track(spear.getAsJsonObject("position"), length),
                track(spear.getAsJsonObject("rotation"), length)));
    }

    private static NavigableMap<Float, Vector3f> track(JsonObject data, float length) {
        NavigableMap<Float, Vector3f> keys = new TreeMap<>();
        for (var entry : data.entrySet()) {
            float time = Float.parseFloat(entry.getKey());
            var values = entry.getValue().getAsJsonArray();
            if (!Float.isFinite(time) || time < 0 || time > length + .00001F || values.size() != 3)
                throw new IllegalArgumentException("Invalid poison key");
            Vector3f value = new Vector3f(values.get(0).getAsFloat(), values.get(1).getAsFloat(), values.get(2).getAsFloat());
            if (!Float.isFinite(value.x) || !Float.isFinite(value.y) || !Float.isFinite(value.z))
                throw new IllegalArgumentException("Non-finite poison track");
            keys.put(time, value);
        }
        if (keys.size() < 2 || keys.firstKey() != 0 || Math.abs(keys.lastKey() - length) > .00001F)
            throw new IllegalArgumentException("Missing poison endpoints");
        return keys;
    }

    public static Pose sample(PoisonDipTimeline.Frame frame) {
        if (!loaded) reload(Minecraft.getInstance().getResourceManager());
        Clip clip = clips.get(frame.clip());
        if (clip == null) return null;
        float seconds = (float) frame.seconds();
        float time = clip.loop ? Math.max(0, seconds) % clip.length : Math.max(0, Math.min(clip.length, seconds));
        Vector3f position = at(clip.position, time);
        Vector3f rotation = at(clip.rotation, time);
        // Bedrock exchange negated BB position X and BB rotation X/Y on export.
        // Undo that ONCE to recover the original block-centred, Y-up, east/south world basis.
        position.x = -position.x;
        rotation.mul((float) Math.PI / 180);
        Quaternionf quaternion = new Quaternionf().rotationZYX(rotation.z, -rotation.y, -rotation.x);
        return new Pose(position.div(16), quaternion);
    }

    private static Vector3f at(NavigableMap<Float, Vector3f> keys, float time) {
        var before = keys.floorEntry(time);
        var after = keys.ceilingEntry(time);
        if (before == null) return new Vector3f(keys.firstEntry().getValue());
        if (after == null || before.getKey().equals(after.getKey())) return new Vector3f(before.getValue());
        return new Vector3f(before.getValue()).lerp(after.getValue(), (time - before.getKey()) / (after.getKey() - before.getKey()));
    }

    public record Pose(Vector3f positionBlocks, Quaternionf rotation) { }
    private record Clip(float length, boolean loop, NavigableMap<Float, Vector3f> position,
                        NavigableMap<Float, Vector3f> rotation) { }
}
