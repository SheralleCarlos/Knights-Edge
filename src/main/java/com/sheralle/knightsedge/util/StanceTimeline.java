package com.sheralle.knightsedge.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Shared server/visual sampling of the production clip, without physical-client dependencies. */
public final class StanceTimeline {
    public static final double SWEEP_START_SECONDS = 0.72D;
    public static final double SWEEP_END_SECONDS = 1.168D;
    public static final double RECOVER_START_SECONDS = 1.768D;
    public static final double RELEASE_SECONDS = 2.768D;
    public static final int RECOVER_START_TICKS = 36;
    public static final int RELEASE_TICKS = 56;
    public static final int RIGID_BLEND_TICKS = 4;
    public static final int ACTION_TAIL_TICKS = RELEASE_TICKS + RIGID_BLEND_TICKS;
    // Piecewise runtime speed-warp (keeps SHA-locked stance_flex_action.json untouched while sharpening spin!).
    private static final double WINDUP_SPEED = 2.0D;
    private static final double SWEEP_SPEED = 2.3D;
    private static final double BRAKE_SPEED = 2.0D;
    private static final double RECOVER_SPEED = 1.45D;
    public static final double REAL_SWEEP_START_SECONDS = SWEEP_START_SECONDS / WINDUP_SPEED;
    public static final double REAL_SWEEP_END_SECONDS = REAL_SWEEP_START_SECONDS
            + (SWEEP_END_SECONDS - SWEEP_START_SECONDS) / SWEEP_SPEED;
    public static final double REAL_RECOVER_START_SECONDS = REAL_SWEEP_END_SECONDS
            + (RECOVER_START_SECONDS - SWEEP_END_SECONDS) / BRAKE_SPEED;
    public static final double REAL_RELEASE_SECONDS = REAL_RECOVER_START_SECONDS
            + (RELEASE_SECONDS - RECOVER_START_SECONDS) / RECOVER_SPEED;
    public static final int RECOVER_START_REAL_TICKS = (int) Math.ceil(REAL_RECOVER_START_SECONDS * 20.0D);
    public static final int RELEASE_REAL_TICKS = (int) Math.ceil(REAL_RELEASE_SECONDS * 20.0D);
    public static final int ACTION_TAIL_REAL_TICKS = RELEASE_REAL_TICKS + RIGID_BLEND_TICKS;
    private static final String RESOURCE = "/assets/knights_edge/animations/stance_flex/stance_flex_action.json";

    private StanceTimeline() { }

    public static double clipSecondsFromReal(double realSeconds) {
        if (!Double.isFinite(realSeconds) || realSeconds <= 0.0D) return 0.0D;
        if (realSeconds < REAL_SWEEP_START_SECONDS) return realSeconds * WINDUP_SPEED;
        if (realSeconds < REAL_SWEEP_END_SECONDS) {
            return SWEEP_START_SECONDS + (realSeconds - REAL_SWEEP_START_SECONDS) * SWEEP_SPEED;
        }
        if (realSeconds < REAL_RECOVER_START_SECONDS) {
            return SWEEP_END_SECONDS + (realSeconds - REAL_SWEEP_END_SECONDS) * BRAKE_SPEED;
        }
        return Math.min(RELEASE_SECONDS,
                RECOVER_START_SECONDS + (realSeconds - REAL_RECOVER_START_SECONDS) * RECOVER_SPEED);
    }

    public static void requireAvailable() { directionAt(0, false, 0); }

    /** Weapon's +Y shaft/tip axis; renderer's two X/Y reflections cancel before body yaw. */
    public static Vec3 directionAt(float baseYaw, boolean mirrored, double seconds) {
        Sample[] frames = Samples.FRAMES;
        int lo = 0, hi = frames.length - 1;
        double t = Math.max(0, Math.min(RELEASE_SECONDS, seconds));
        while (lo + 1 < hi) {
            int middle = (lo + hi) >>> 1;
            if (frames[middle].time <= t) lo = middle;
            else hi = middle;
        }
        Sample a = frames[lo], b = frames[hi];
        float ratio = (float) Math.max(0, Math.min(1, (t - a.time) / (b.time - a.time)));
        Vector3f shaft = new Quaternionf(a.rotation).slerp(b.rotation, ratio).transform(new Vector3f(0, 1, 0));
        double x = mirrored ? -shaft.x : shaft.x;
        double angle = Math.toRadians(180.0D - baseYaw);
        return new Vec3(Math.cos(angle) * x + Math.sin(angle) * shaft.z, shaft.y,
                -Math.sin(angle) * x + Math.cos(angle) * shaft.z).normalize();
    }

    public static float yaw(Vec3 direction, float fallback) {
        return direction.horizontalDistanceSqr() < 1.0E-8D ? fallback
                : (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
    }

    private record Sample(double time, Quaternionf rotation) { }

    private static final class Samples {
        private static final Sample[] FRAMES = load();

        private static Sample[] load() {
            try (InputStream stream = StanceTimeline.class.getResourceAsStream(RESOURCE)) {
                if (stream == null) throw new IllegalStateException("Missing stance authority clip " + RESOURCE);
                JsonObject root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
                JsonObject release = root.getAsJsonObject("clips").getAsJsonObject("spear.stance_release");
                JsonObject mapping = root.getAsJsonObject("phase_mapping").getAsJsonObject("release");
                check(release.get("length").getAsDouble(), RELEASE_SECONDS);
                check(mapping.getAsJsonArray("pivot_sweep").get(0).getAsDouble(), SWEEP_START_SECONDS);
                check(mapping.getAsJsonArray("pivot_sweep").get(1).getAsDouble(), SWEEP_END_SECONDS);
                check(mapping.getAsJsonArray("recover").get(0).getAsDouble(), RECOVER_START_SECONDS);
                JsonArray data = release.getAsJsonArray("frames");
                if (data.size() < 2) throw new IllegalStateException("Empty stance authority clip");
                Sample[] frames = new Sample[data.size()];
                for (int i = 0; i < frames.length; i++) {
                    JsonObject frame = data.get(i).getAsJsonObject();
                    JsonArray matrix = frame.getAsJsonArray("weapon_world_bb");
                    float[] values = new float[16];
                    for (int j = 0; j < 16; j++) {
                        values[j] = matrix.get(j).getAsFloat();
                        if (!Float.isFinite(values[j])) throw new IllegalStateException("Non-finite stance matrix");
                    }
                    double time = frame.get("time").getAsDouble();
                    if (!Double.isFinite(time) || i > 0 && time <= frames[i - 1].time)
                        throw new IllegalStateException("Unordered stance frame times");
                    // Match the visual transform sampler: discard matrix scale before slerp.
                    Quaternionf rotation = new Matrix4f().set(values).getUnnormalizedRotation(new Quaternionf()).normalize();
                    if (!Float.isFinite(rotation.x) || !Float.isFinite(rotation.y)
                            || !Float.isFinite(rotation.z) || !Float.isFinite(rotation.w))
                        throw new IllegalStateException("Invalid stance rotation");
                    frames[i] = new Sample(time, rotation);
                }
                return frames;
            } catch (Exception error) {
                throw new IllegalStateException("Cannot load stance authority timeline", error);
            }
        }

        private static void check(double actual, double expected) {
            if (!Double.isFinite(actual) || Math.abs(actual - expected) > 1.0E-5D)
                throw new IllegalStateException("Stance authority clip changed; update common timeline contract");
        }
    }
}
