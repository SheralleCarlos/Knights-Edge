package com.sheralle.knightsedge.client;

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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/** Shield tracks from the same frozen full bundle as locomotion; no legacy additive override. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ShieldSpearAnimation {
    private static final ResourceLocation RESOURCE = new ResourceLocation(KnightsEdge.MOD_ID,
            "animations/spear_actions.world.json");
    private static final String SOURCE_SHA = SpearOrdinaryAnimation.SOURCE_SHA;
    private static final String EXPORT_SHA = SpearOrdinaryAnimation.EXPORT_SHA;
    private static final String[] BONES = {"player_root", "waist", "body", "head", "right_arm",
            "left_arm", "right_leg", "left_leg", "spear", "shield"};
    private static final Matrix4f BASIS = new Matrix4f().translation(0, 24, 0).scale(-1, -1, 1);
    private static Map<String, Clip> clips = Map.of();
    private static boolean loaded;

    private ShieldSpearAnimation() { }

    @SubscribeEvent
    public static void registerReload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) ShieldSpearAnimation::reload);
    }

    private static void reload(ResourceManager manager) {
        clips = Map.of();
        loaded = true;
        try (var stream = manager.getResourceOrThrow(RESOURCE).open()) {
            byte[] bytes = stream.readAllBytes();
            if (!EXPORT_SHA.equalsIgnoreCase(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)))) {
                throw new IllegalArgumentException("Unapproved shield export hash");
            }
            var root = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            if (!SOURCE_SHA.equalsIgnoreCase(root.get("source_sha256").getAsString())
                    || !"spear_world_samples_v1".equals(root.get("schema").getAsString())
                    || !"blockbench_world".equals(root.get("coordinate_space").getAsString())
                    || root.get("sample_rate").getAsInt() != 120 || root.getAsJsonObject("clips").size() != 26) {
                throw new IllegalArgumentException("Wrong shield export contract");
            }
            Map<String, Vector3f> origins = new HashMap<>();
            for (String name : BONES) origins.put(name,
                    SpearOrdinaryAnimation.vector(root.getAsJsonObject("bind_origins").getAsJsonArray(name)));
            Map<String, Clip> result = new HashMap<>();
            for (String name : new String[]{"shield_attack_first", "shield_attack"}) {
                var clip = root.getAsJsonObject("clips").getAsJsonObject("spear." + name);
                float length = clip.get("length").getAsFloat();
                if (!Float.isFinite(length) || length <= 0 || !"once".equals(clip.get("loop").getAsString())) {
                    throw new IllegalArgumentException("Invalid shield clip");
                }
                NavigableMap<Float, Frame> frames = new TreeMap<>();
                for (var entry : clip.getAsJsonArray("frames")) {
                    var frame = entry.getAsJsonObject();
                    float time = frame.get("time").getAsFloat();
                    if (!Float.isFinite(time) || time < 0 || time > length + 0.0001F
                            || !frames.isEmpty() && time < frames.lastKey()) throw new IllegalArgumentException("Invalid shield frame");
                    Map<String, Matrix4f> bones = new HashMap<>();
                    for (String bone : BONES) {
                        Vector3f origin = origins.get(bone);
                        bones.put(bone, new Matrix4f(BASIS)
                                .mul(SpearOrdinaryAnimation.matrix(frame.getAsJsonObject("bones").getAsJsonArray(bone)))
                                .translate(-origin.x, -origin.y, -origin.z).mul(BASIS));
                    }
                    Vector3f shieldOrigin = new Matrix4f(BASIS).transformPosition(new Vector3f(origins.get("shield")));
                    frames.put(time, new Frame(SpearOrdinaryAnimation.pose(bones, origins),
                            SpearOrdinaryAnimation.part(bones.get("shield"), shieldOrigin)));
                }
                if (frames.size() < 2 || frames.firstKey() != 0 || Math.abs(frames.lastKey() - length) > 0.0001F) {
                    throw new IllegalArgumentException("Missing shield endpoints");
                }
                result.put(name, new Clip(length, frames));
            }
            clips = Map.copyOf(result);
        } catch (Exception exception) {
            LogUtils.getLogger().warn("Accepted shield samples unavailable; keeping vanilla shield", exception);
        }
    }

    public static boolean available() {
        if (!loaded) reload(Minecraft.getInstance().getResourceManager());
        return clips.size() == 2;
    }

    public static Frame sample(boolean first, float progress) {
        if (!available()) return null;
        Clip clip = clips.get(first ? "shield_attack_first" : "shield_attack");
        float time = Mth.clamp(progress, 0, 1) * clip.length;
        var before = clip.frames.floorEntry(time);
        var after = clip.frames.ceilingEntry(time);
        if (after == null || before.getKey().equals(after.getKey())) return before.getValue();
        float weight = (time - before.getKey()) / (after.getKey() - before.getKey());
        Frame a = before.getValue(), b = after.getValue();
        SpearAnimationSamples.Sample pose = clampShieldTorsoPitch(a.pose.blend(b.pose, weight), 22.0F);
        return new Frame(pose, new SpearAnimationSamples.Part(
                new Quaternionf(a.shield.rotation()).slerp(b.shield.rotation(), weight),
                new Vector3f(a.shield.position()).lerp(b.shield.position(), weight)));
    }

    /** Softly limits extreme torso fold, removes horizontal body drift, and keeps shield spear straight forward! */
    private static SpearAnimationSamples.Sample clampShieldTorsoPitch(SpearAnimationSamples.Sample sample, float maxDeg) {
        if (sample == null) return null;
        Vector3f fwd = sample.body().rotation().transform(new Vector3f(0.0F, 0.0F, -1.0F));
        float pitch = (float) Math.atan2(fwd.y, Math.sqrt(fwd.x * fwd.x + fwd.z * fwd.z));
        float maxRad = (float) Math.toRadians(maxDeg);
        float yaw = (float) Math.atan2(-fwd.x, -fwd.z);
        // Also softly clamp sideways torso twist & plant hips at (0, y, 0) (zero 4px slide!).
        float maxYawRad = (float) Math.toRadians(18.0F);
        float clampedYaw = Mth.clamp(yaw, -maxYawRad, maxYawRad);
        float clampedPitch = Mth.clamp(pitch, -maxRad, maxRad);
        Quaternionf leveled = new Quaternionf().rotationY(clampedYaw).rotateX(clampedPitch).normalize();
        SpearAnimationSamples.Part planted = new SpearAnimationSamples.Part(
                sample.body().rotation(), new Vector3f(0.0F, sample.body().position().y, 0.0F));
        SpearAnimationSamples.Part body = SpearErgonomics.rotateBodyAroundHip(planted, leveled);
        // Keep spear shaft aimed straight forward (within ±8° yaw) instead of swinging 80° sideways on retract!
        Vector3f sUp = sample.weapon().transform(new Vector3f(0.0F, -1.0F, 0.0F)).normalize();
        float sYaw = (float) Math.atan2(sUp.x, -sUp.z);
        float maxSpearYaw = (float) Math.toRadians(8.0F);
        Quaternionf weapon = sample.weapon();
        if (Math.abs(sYaw) > maxSpearYaw && Math.abs(sUp.y) < 0.85F) {
            float diff = Mth.clamp(sYaw, -maxSpearYaw, maxSpearYaw) - sYaw;
            weapon = new Quaternionf().rotationY(-diff).mul(sample.weapon()).normalize();
        }
        return SpearErgonomics.repinSampleToBody(new SpearAnimationSamples.Sample(
                sample.right(), sample.left(), weapon, sample.position(),
                sample.rightPivot(), sample.leftPivot(),
                body, sample.head(), sample.rightLeg(), sample.leftLeg()));
    }

    public record Frame(SpearAnimationSamples.Sample pose, SpearAnimationSamples.Part shield) { }
    private record Clip(float length, NavigableMap<Float, Frame> frames) { }
}
