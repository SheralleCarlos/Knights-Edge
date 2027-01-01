package com.sheralle.knightsedge.client;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** One transition's quaternion lift: moving endpoints must not reselect the shortest arc each frame. */
final class ContinuousAffineBlend {
    private Quaternionf previousStart;
    private Quaternionf previousEnd;
    private Quaternionf previousTangent;
    private boolean reflected;

    void reset() {
        previousStart = null;
        previousEnd = null;
        previousTangent = null;
    }

    Matrix4f blend(Matrix4f from, Matrix4f to, float amount) {
        float t = Math.max(0, Math.min(1, amount));
        // Reset hemisphere anchor at exact endpoints (0 or 1) so exiting an action after a >180-deg spin/cleave
        // ALWAYS takes the true shortest-path arc back to idle instead of unwinding 300+ deg backwards!
        if (t <= 1.0E-5F) {
            reset();
            return new Matrix4f(from);
        }
        if (t >= 1.0F - 1.0E-5F) {
            reset();
            return new Matrix4f(to);
        }
        boolean mirror = from.determinant3x3() < 0;
        if (mirror != (to.determinant3x3() < 0)) return StanceFlexData.blendTransform(from, to, t);
        Matrix4f a = new Matrix4f(from), b = new Matrix4f(to);
        if (mirror) { a.scale(-1, 1, 1); b.scale(-1, 1, 1); }
        Quaternionf start = a.getUnnormalizedRotation(new Quaternionf()).normalize();
        Quaternionf end = b.getUnnormalizedRotation(new Quaternionf()).normalize();
        if (previousStart == null || reflected != mirror) {
            if (dot(start, end) < 0) negate(end);
            previousTangent = null;
        } else {
            if (dot(start, previousStart) < 0) negate(start);
            if (dot(end, previousEnd) < 0) negate(end);
        }
        reflected = mirror;
        previousStart = new Quaternionf(start);
        previousEnd = new Quaternionf(end);
        Quaternionf rotation = interpolate(start, end, t);
        Vector3f position = a.getTranslation(new Vector3f()).lerp(b.getTranslation(new Vector3f()), t);
        Vector3f scale = a.getScale(new Vector3f()).lerp(b.getScale(new Vector3f()), t);
        Matrix4f result = new Matrix4f().translationRotateScale(position, rotation, scale);
        return mirror ? result.scale(-1, 1, 1) : result;
    }

    private Quaternionf interpolate(Quaternionf a, Quaternionf b, float t) {
        float cosine = Math.max(-1, Math.min(1, dot(a, b)));
        if (cosine > 0.999999F) return new Quaternionf(
                a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t,
                a.z + (b.z - a.z) * t, a.w + (b.w - a.w) * t).normalize();
        Quaternionf tangent = new Quaternionf(b.x - cosine * a.x, b.y - cosine * a.y,
                b.z - cosine * a.z, b.w - cosine * a.w);
        float lengthSquared = dot(tangent, tangent);
        if (lengthSquared < 1.0E-10F) {
            // At the antipode, continue the last rotation plane instead of inventing a new arc.
            tangent = previousTangent == null ? orthogonal(a) : new Quaternionf(previousTangent);
            float projection = dot(tangent, a);
            tangent.set(tangent.x - projection * a.x, tangent.y - projection * a.y,
                    tangent.z - projection * a.z, tangent.w - projection * a.w);
            if (dot(tangent, tangent) < 1.0E-10F) tangent = orthogonal(a);
        }
        tangent.normalize();
        previousTangent = new Quaternionf(tangent);
        double angle = Math.acos(cosine) * t;
        float c = (float) Math.cos(angle), s = (float) Math.sin(angle);
        return new Quaternionf(a.x * c + tangent.x * s, a.y * c + tangent.y * s,
                a.z * c + tangent.z * s, a.w * c + tangent.w * s).normalize();
    }

    private static Quaternionf orthogonal(Quaternionf a) {
        float[] values = {a.x, a.y, a.z, a.w};
        int smallest = 0;
        for (int i = 1; i < values.length; i++) if (Math.abs(values[i]) < Math.abs(values[smallest])) smallest = i;
        float projection = values[smallest];
        float[] result = {-projection * a.x, -projection * a.y, -projection * a.z, -projection * a.w};
        result[smallest] += 1;
        return new Quaternionf(result[0], result[1], result[2], result[3]).normalize();
    }

    private static float dot(Quaternionf a, Quaternionf b) {
        return a.x * b.x + a.y * b.y + a.z * b.z + a.w * b.w;
    }

    private static void negate(Quaternionf q) { q.set(-q.x, -q.y, -q.z, -q.w); }
}
