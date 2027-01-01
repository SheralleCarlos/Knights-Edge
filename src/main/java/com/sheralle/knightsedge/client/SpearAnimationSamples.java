package com.sheralle.knightsedge.client;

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
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Matrix4f;

import java.io.Reader;
import java.util.HashMap;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/** Numeric, baked Bedrock tracks only. No geometry, Molang, or gameplay state is loaded. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class SpearAnimationSamples {
    private static final ResourceLocation RESOURCE = new ResourceLocation(KnightsEdge.MOD_ID,
            "animations/spear_two_hand_actions.animation.json");
    private static Map<String, Clip> clips = Map.of();
    private static boolean loaded;
    private static Vector3f twoHandWalkBaseline = new Vector3f();
    private static final float RADIANS = (float) Math.PI / 180;

    private SpearAnimationSamples() { }

    @SubscribeEvent
    public static void registerReload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) SpearAnimationSamples::reload);
    }

    private static void reload(ResourceManager manager) {
        Map<String, Clip> replacement = new HashMap<>();
        try (Reader reader = manager.getResourceOrThrow(RESOURCE).openAsReader()) {
            JsonObject animations = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("animations");
            for (String name : new String[]{"thrust", "hold", "retract", "walk_two_hand"}) {
                JsonObject object = animations.getAsJsonObject("spear." + name);
                float length = object.get("animation_length").getAsFloat();
                if (!Float.isFinite(length) || length <= 0) throw new IllegalArgumentException("Invalid clip length");
                Map<String, Track> tracks = new HashMap<>();
                for (var bone : object.getAsJsonObject("bones").entrySet()) {
                    for (var channel : bone.getValue().getAsJsonObject().entrySet()) {
                        NavigableMap<Float, Vector3f> keys = new TreeMap<>();
                        for (var key : channel.getValue().getAsJsonObject().entrySet()) {
                            float time = Float.parseFloat(key.getKey());
                            var values = key.getValue().getAsJsonArray();
                            Vector3f value = new Vector3f(number(values.get(0)), number(values.get(1)), number(values.get(2)));
                            if (!Float.isFinite(time) || time < 0) throw new IllegalArgumentException("Invalid key time");
                            keys.put(time, value);
                        }
                        if (keys.isEmpty()) throw new IllegalArgumentException("Empty track");
                        tracks.put(bone.getKey() + "/" + channel.getKey(), new Track(keys));
                    }
                }
                replacement.put(name, new Clip(length, tracks));
            }
            Clip hold = replacement.get("hold");
            Clip walk = replacement.get("walk_two_hand");
            Vector3f rootDelta = vector(walk, "player_root/position", 0)
                    .sub(vector(hold, "player_root/position", 0));
            Vector3f spearDelta = vector(walk, "spear/position", 0)
                    .sub(vector(hold, "spear/position", 0));
            if (rootDelta.distanceSquared(spearDelta) > 1.0E-6F) {
                throw new IllegalArgumentException("Walk/hold root and spear baselines disagree");
            }
            twoHandWalkBaseline = rootDelta;
            clips = Map.copyOf(replacement);
        } catch (Exception exception) {
            clips = Map.of();
            LogUtils.getLogger().warn("Supplied spear animation unavailable; using original poses", exception);
        }
        loaded = true;
    }

    private static float number(JsonElement element) {
        float result = element.getAsFloat();
        if (!Float.isFinite(result)) throw new IllegalArgumentException("Non-finite animation value");
        return result;
    }

    public static boolean available() {
        if (!loaded) reload(Minecraft.getInstance().getResourceManager());
        return !clips.isEmpty();
    }

    public static boolean hasClip(String name) { return available() && clips.containsKey(name); }

    public static float length(String name) {
        Clip clip = clips.get(name);
        return clip == null ? 0 : clip.length;
    }

    public static Sample sample(String name, float seconds, boolean loop) {
        Clip clip = clips.get(name);
        if (clip == null) return new Sample(new Quaternionf(), new Quaternionf(), new Quaternionf(), new Vector3f(),
                new Vector3f(-5, 2, 0), new Vector3f(5, 2, 0),
                Part.identity(), Part.identity(), new Part(new Quaternionf(), new Vector3f(-1.9F, 12, 0)),
                new Part(new Quaternionf(), new Vector3f(1.9F, 12, 0)));
        float time = loop ? Math.max(0, seconds) % clip.length : Mth.clamp(seconds, 0, clip.length);
        // BB hierarchy: root -> waist -> arms. Spear is a separate scene root.
        // Export already negates BB X/Y rotations; Java ModelPart uses these same Euler signs.
        Quaternionf rootRotation = rotation(clip, "player_root", time);
        Quaternionf waistRotation = rotation(clip, "waist", time);
        Quaternionf parent = new Quaternionf(rootRotation).mul(waistRotation);
        Vector3f rootPosition = vector(clip, "player_root/position", time);
        if (name.equals("walk_two_hand")) rootPosition.sub(twoHandWalkBaseline);
        rootPosition.y = -rootPosition.y;
        Vector3f rootPivot = new Vector3f(0, 24, 0);
        Matrix4f rootMatrix = new Matrix4f().translate(rootPosition).translate(rootPivot)
                .rotate(rootRotation).translate(-rootPivot.x, -rootPivot.y, -rootPivot.z);
        Matrix4f parentMatrix = new Matrix4f(rootMatrix).translate(0, 12, 0)
                .rotate(waistRotation).translate(0, -12, 0);
        Vector3f position = vector(clip, "spear/position", time);
        // Normalize the SAME scene translation before converting weapon model units to blocks.
        if (name.equals("walk_two_hand")) position.sub(twoHandWalkBaseline);
        // Export position has already mirrored X; Java model space also inverts Y.
        position.y = -position.y;
        position.div(16);
        return new Sample(new Quaternionf(parent).mul(rotation(clip, "right_arm", time)),
                new Quaternionf(parent).mul(rotation(clip, "left_arm", time)),
                rotation(clip, "spear", time), position,
                parentMatrix.transformPosition(new Vector3f(-5, 2, 0)),
                parentMatrix.transformPosition(new Vector3f(5, 2, 0)),
                part(clip, "body", time, parentMatrix, parent, new Vector3f(0, 12, 0), new Vector3f()),
                part(clip, "head", time, parentMatrix, parent, new Vector3f(), new Vector3f()),
                part(clip, "right_leg", time, rootMatrix, rootRotation,
                        new Vector3f(-1.9F, 12, 0), new Vector3f(-1.9F, 12, 0)),
                part(clip, "left_leg", time, rootMatrix, rootRotation,
                        new Vector3f(1.9F, 12, 0), new Vector3f(1.9F, 12, 0)));
    }

    private static Part part(Clip clip, String bone, float time, Matrix4f parentMatrix,
                             Quaternionf parentRotation, Vector3f pivot, Vector3f javaOrigin) {
        Vector3f translation = vector(clip, bone + "/position", time);
        translation.y = -translation.y;
        Quaternionf rotation = rotation(clip, bone, time);
        // Pivots are absolute model coordinates: conjugate, do not accumulate origins.
        Matrix4f matrix = new Matrix4f(parentMatrix).translate(translation).translate(pivot)
                .rotate(rotation).translate(-pivot.x, -pivot.y, -pivot.z);
        return new Part(new Quaternionf(parentRotation).mul(rotation), matrix.transformPosition(javaOrigin));
    }

    private static Quaternionf rotation(Clip clip, String bone, float time) {
        Vector3f v = vector(clip, bone + "/rotation", time).mul(RADIANS);
        return new Quaternionf().rotationZYX(v.z, v.y, v.x);
    }

    private static Vector3f vector(Clip clip, String key, float time) {
        Track track = clip.tracks.get(key);
        return track == null ? new Vector3f() : track.at(time);
    }

    public record Sample(Quaternionf right, Quaternionf left, Quaternionf weapon, Vector3f position,
                         Vector3f rightPivot, Vector3f leftPivot, Part body, Part head, Part rightLeg, Part leftLeg) {
        public Sample blend(Sample other, float amount) {
            float t = Mth.clamp(amount, 0, 1);
            return new Sample(new Quaternionf(right).slerp(other.right, t), new Quaternionf(left).slerp(other.left, t),
                    new Quaternionf(weapon).slerp(other.weapon, t), new Vector3f(position).lerp(other.position, t),
                    new Vector3f(rightPivot).lerp(other.rightPivot, t), new Vector3f(leftPivot).lerp(other.leftPivot, t),
                    body.blend(other.body, t), head.blend(other.head, t),
                    rightLeg.blend(other.rightLeg, t), leftLeg.blend(other.leftLeg, t));
        }

        public Quaternionf arm(boolean main) { return new Quaternionf(main ? right : left); }
    }

    public record Part(Quaternionf rotation, Vector3f position) {
        private static Part identity() { return new Part(new Quaternionf(), new Vector3f()); }

        private Part blend(Part other, float amount) {
            return new Part(new Quaternionf(rotation).slerp(other.rotation, amount),
                    new Vector3f(position).lerp(other.position, amount));
        }
    }

    private record Clip(float length, Map<String, Track> tracks) { }

    private record Track(NavigableMap<Float, Vector3f> keys) {
        private Vector3f at(float time) {
            var before = keys.floorEntry(time);
            var after = keys.ceilingEntry(time);
            if (before == null) return new Vector3f(keys.firstEntry().getValue());
            if (after == null || after.getKey().equals(before.getKey())) return new Vector3f(before.getValue());
            return new Vector3f(before.getValue()).lerp(after.getValue(),
                    (time - before.getKey()) / (after.getKey() - before.getKey()));
        }
    }
}
