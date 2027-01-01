package com.sheralle.knightsedge.client.prototype;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.SimpleAnimatedParticle;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Owned exclusively by a dev preview session, never a gameplay or global particle effect. */
final class StanceFlexChargeEffects {
    static final int CHARGE_TICKS = 30;
    private static final int LIFE = 12;
    private final List<Mote> motes = new ArrayList<>();
    private long lastTick = Long.MIN_VALUE;

    void tick(Minecraft mc, Vec3 center, long now, long elapsed) {
        if (now == lastTick) return;
        lastTick = now;
        if (elapsed < 0 || elapsed >= CHARGE_TICKS) { clear(); return; }
        for (Iterator<Mote> it = motes.iterator(); it.hasNext();) {
            Mote mote = it.next();
            int age = (int) (now - mote.born);
            if (!mote.particle.isAlive() || age >= LIFE) {
                mote.particle.scale(0);
                mote.particle.remove();
                it.remove();
                continue;
            }
            double t = Math.max(0, (double) age / LIFE);
            // Absolute positions guarantee inward motion even though END_ROD applies gravity.
            Vec3 point = center.add(mote.offset.scale(1 - t));
            mote.particle.setParticleSpeed(0, 0, 0);
            mote.particle.setPos(point.x, point.y, point.z);
            float size = age <= 6 ? 1 : Math.max(0.01F, (LIFE - age) / 6F);
            mote.particle.scale(size / mote.size);
            mote.size = size;
        }
        // Stop early enough for every natural tail to disappear before charge ends.
        if (elapsed % 2 != 0 || elapsed >= CHARGE_TICKS - LIFE) return;
        for (int i = 0; i < 2 && motes.size() < 12; i++) {
            double phi = elapsed * 2.399963229728653 + i * Math.PI;
            Vec3 offset = new Vec3(Math.cos(phi) * 1.25,
                    0.65 * Math.sin(phi * 1.7), Math.sin(phi) * 1.25);
            Vec3 start = center.add(offset);
            Particle particle = mc.particleEngine.createParticle(ParticleTypes.END_ROD,
                    start.x, start.y, start.z, 0, 0, 0);
            if (particle == null) continue;
            particle.setColor(1, 1, 1);
            if (particle instanceof SimpleAnimatedParticle animated) animated.setFadeColor(0xFFFFFF);
            particle.setLifetime(LIFE);
            particle.scale(0.45F);
            motes.add(new Mote(particle, offset, now));
        }
    }

    void clear() {
        for (Mote mote : motes) {
            // Also hide particles still waiting in ParticleEngine's insertion queue.
            mote.particle.scale(0);
            mote.particle.remove();
        }
        motes.clear();
    }

    private static final class Mote {
        final Particle particle;
        final Vec3 offset;
        final long born;
        float size = 1;
        Mote(Particle particle, Vec3 offset, long born) {
            this.particle = particle; this.offset = offset; this.born = born;
        }
    }

    /** White full-bright overlay using the same evaluated surface and a tiny normal offset. */
    static VertexConsumer surface(VertexConsumer output, float alpha) {
        return new VertexConsumer() {
            double x, y, z;
            float nx, ny, nz;
            @Override public VertexConsumer vertex(double x, double y, double z) {
                this.x = x; this.y = y; this.z = z; return this;
            }
            @Override public VertexConsumer normal(float x, float y, float z) {
                nx = x; ny = y; nz = z; return this;
            }
            @Override public VertexConsumer color(int r, int g, int b, int a) { return this; }
            @Override public VertexConsumer uv(float u, float v) { return this; }
            @Override public VertexConsumer uv2(int u, int v) { return this; }
            @Override public VertexConsumer overlayCoords(int u, int v) { return this; }
            @Override public void defaultColor(int r, int g, int b, int a) { }
            @Override public void unsetDefaultColor() { }
            @Override public void endVertex() {
                output.vertex(x + nx * 0.0008, y + ny * 0.0008, z + nz * 0.0008)
                        .color(255, 255, 255, Math.round(255 * alpha)).uv(0.5F, 0.5F)
                        .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                        .normal(nx, ny, nz).endVertex();
            }
        };
    }
}
