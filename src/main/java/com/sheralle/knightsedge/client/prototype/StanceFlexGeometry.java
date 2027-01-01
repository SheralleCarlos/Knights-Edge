package com.sheralle.knightsedge.client.prototype;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** Prototype-only continuous beam bend. Input/output positions are Java model units. */
public final class StanceFlexGeometry {
    private static final int STRIPS = 24;
    private StanceFlexGeometry() { }

    public static Vector3f position(float x, float y, float z, float offset, float angle) {
        float s = y + offset;
        float t = Math.max(0, Math.min(6, s - 3));
        float k = angle / 6;
        float theta = k * t;
        float cy;
        float cz;
        if (Math.abs(k) < 1.0E-6F) {
            cy = s;
            cz = 0;
        } else if (s <= 3) {
            cy = s;
            cz = 0;
        } else {
            cy = 3 + (float) Math.sin(theta) / k;
            cz = (1 - (float) Math.cos(theta)) / k;
            if (s > 9) {
                cy += (s - 9) * (float) Math.cos(angle);
                cz += (s - 9) * (float) Math.sin(angle);
            }
        }
        return new Vector3f(x, cy - offset - z * (float) Math.sin(theta),
                cz + z * (float) Math.cos(theta));
    }

    private static Vector3f normal(Vertex v, float offset, float angle) {
        float s = v.y + offset;
        float theta = angle * Math.max(0, Math.min(1, (s - 3) / 6));
        float curvature = s > 3 && s < 9 ? angle / 6 : 0;
        // Inverse-transpose of the bend Jacobian, not just a rotated face normal.
        float ny = v.ny / (1 - v.z * curvature);
        return new Vector3f(v.nx,
                ny * (float) Math.cos(theta) - v.nz * (float) Math.sin(theta),
                ny * (float) Math.sin(theta) + v.nz * (float) Math.cos(theta)).normalize();
    }

    public static Mesh capture(ModelPart part) {
        Capture capture = new Capture();
        PoseStack identity = new PoseStack();
        // Cube.compile exposes the actual vanilla UV/mirror layout without reflection.
        // These leaf limb parts have no child transform; the part pose is applied at draw time.
        part.visit(identity, (pose, path, index, cube) ->
                cube.compile(new PoseStack().last(), capture, 0, OverlayTexture.NO_OVERLAY, 1, 1, 1, 1));
        return new Mesh(List.copyOf(capture.faces));
    }

    public record Mesh(List<Vertex[]> faces) {
        public void render(PoseStack pose, VertexConsumer output, int light, float offset, float angle) {
            for (Vertex[] q : faces) {
                int nu = Math.abs(q[1].y - q[0].y) > 0.01F ? STRIPS : 1;
                int nv = Math.abs(q[3].y - q[0].y) > 0.01F ? STRIPS : 1;
                for (int u = 0; u < nu; u++) {
                    for (int v = 0; v < nv; v++) {
                        emit(pose, output, light, q, (float) u / nu, (float) v / nv, offset, angle);
                        emit(pose, output, light, q, (float) (u + 1) / nu, (float) v / nv, offset, angle);
                        emit(pose, output, light, q, (float) (u + 1) / nu, (float) (v + 1) / nv, offset, angle);
                        emit(pose, output, light, q, (float) u / nu, (float) (v + 1) / nv, offset, angle);
                    }
                }
            }
        }
    }

    private static void emit(PoseStack pose, VertexConsumer out, int light, Vertex[] q,
                             float u, float v, float offset, float angle) {
        Vertex p = mix(mix(q[0], q[1], u), mix(q[3], q[2], u), v);
        Vector3f position = position(p.x, p.y, p.z, offset, angle);
        Vector3f normal = normal(p, offset, angle);
        out.vertex(pose.last().pose(), position.x / 16, position.y / 16, position.z / 16)
                .color(255, 255, 255, 255).uv(p.u, p.v).overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(light).normal(pose.last().normal(), normal.x, normal.y, normal.z).endVertex();
    }

    private static Vertex mix(Vertex a, Vertex b, float t) {
        float s = 1 - t;
        return new Vertex(a.x * s + b.x * t, a.y * s + b.y * t, a.z * s + b.z * t,
                a.u * s + b.u * t, a.v * s + b.v * t,
                a.nx * s + b.nx * t, a.ny * s + b.ny * t, a.nz * s + b.nz * t);
    }

    public record Vertex(float x, float y, float z, float u, float v, float nx, float ny, float nz) { }

    private static final class Capture implements VertexConsumer {
        private final List<Vertex[]> faces = new ArrayList<>();
        private Vertex[] quad = new Vertex[4];
        private int index;
        private float x, y, z, u, v, nx, ny, nz;
        @Override public VertexConsumer vertex(double x, double y, double z) {
            this.x = (float) x * 16; this.y = (float) y * 16; this.z = (float) z * 16;
            return this;
        }
        @Override public VertexConsumer uv(float u, float v) { this.u = u; this.v = v; return this; }
        @Override public VertexConsumer normal(float x, float y, float z) {
            nx = x; ny = y; nz = z; return this;
        }
        @Override public VertexConsumer color(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer overlayCoords(int u, int v) { return this; }
        @Override public VertexConsumer uv2(int u, int v) { return this; }
        @Override public void defaultColor(int r, int g, int b, int a) { }
        @Override public void unsetDefaultColor() { }
        @Override public void endVertex() {
            quad[index++] = new Vertex(x, y, z, u, v, nx, ny, nz);
            if (index == 4) { faces.add(quad); quad = new Vertex[4]; index = 0; }
        }
    }
}
