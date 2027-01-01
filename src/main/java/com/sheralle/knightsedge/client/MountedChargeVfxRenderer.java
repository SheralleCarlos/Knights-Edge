package com.sheralle.knightsedge.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.network.MountedChargeNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * v68 RESTRAINED, grounded ZERO-vanilla-particle procedural 3D speed & inertia VFX for mounted Spear RMB charge.
 * Oculus 1.8.0 safe (skips shadow pass; AFTER_ENTITIES only; zero ParticleTypes/addParticle!).
 * Subtle low-profile wind-ribbon charge visuals:
 *  - NO giant neon blue shock-ring tunnel or body-wrapping Mach cones!
 *  - Thin pale-silver aerodynamic slipstream ribbons trailing closely along horse flanks & lance tip.
 *  - Subtle decelerating wind wisps drifting gently FORWARD past the horse nose during RECOVER (inertia!).
 *  - Faint ultra-clean outer peripheral speed lines in 1P (r>=0.74, pure silver, zero crosshair clutter).
 */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, value = Dist.CLIENT)
public final class MountedChargeVfxRenderer {
    private static final int MAX_RIBBONS = 64;

    private static final List<AirRibbon> RIBBONS = new ArrayList<>();
    private static final Map<UUID, RiderTrack> TRACKS = new HashMap<>();
    private static ClientLevel world;
    private static long vfxSeed = 1337L;

    private static ResourceLocation whiteTexId;
    private static RenderType vfxRenderType;
    private static boolean irisChecked;
    private static Object irisInstance;
    private static Method irisShadowMethod;

    private MountedChargeVfxRenderer() { }

    private static boolean isShadowPass() {
        if (!irisChecked) {
            irisChecked = true;
            try {
                Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                irisInstance = api.getMethod("getInstance").invoke(null);
                irisShadowMethod = api.getMethod("isRenderingShadowPass");
            } catch (Throwable ignored) {
                irisInstance = null;
                irisShadowMethod = null;
            }
        }
        if (irisInstance == null || irisShadowMethod == null) return false;
        try {
            return Boolean.TRUE.equals(irisShadowMethod.invoke(irisInstance));
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static RenderType getVfxType() {
        if (vfxRenderType == null) {
            NativeImage img = new NativeImage(4, 4, false);
            for (int y = 0; y < 4; y++) {
                for (int x = 0; x < 4; x++) {
                    img.setPixelRGBA(x, y, 0xFFFFFFFF);
                }
            }
            DynamicTexture tex = new DynamicTexture(img);
            whiteTexId = Minecraft.getInstance().getTextureManager().register("ke_charge_vfx_white", tex);
            vfxRenderType = RenderType.entityTranslucentEmissive(whiteTexId, false);
        }
        return vfxRenderType;
    }

    private static void ensureWorld() {
        ClientLevel next = Minecraft.getInstance().level;
        if (next != world) {
            RIBBONS.clear();
            TRACKS.clear();
            world = next;
        }
    }

    private static float nextFloat() {
        vfxSeed = vfxSeed * 6364136223846793005L + 1442695040888963407L;
        return ((vfxSeed >>> 40) & 0xFFFFFF) / (float) 0x1000000;
    }

    private static Vec3 horizForward(Entity e) {
        Vec3 d = e.getLookAngle();
        double len = Math.sqrt(d.x * d.x + d.z * d.z);
        return len > 1.0E-4D ? new Vec3(d.x / len, 0.0D, d.z / len) : new Vec3(0.0D, 0.0D, -1.0D);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        ensureWorld();
        Minecraft mc = Minecraft.getInstance();
        if (world == null || mc.isPaused()) return;

        for (Iterator<AirRibbon> it = RIBBONS.iterator(); it.hasNext(); ) {
            AirRibbon b = it.next();
            b.age++;
            b.pos = b.pos.add(b.vel);
            b.vel = b.vel.scale(b.drag).add(0.0D, b.lift, 0.0D);
            if (b.age >= b.life) it.remove();
        }

        for (Player player : world.players()) {
            MountedChargeNetwork.Phase phase = MountedSpearClientActions.chargePhase(player);
            if (phase == null || !player.isPassenger() || player.getVehicle() == null) {
                TRACKS.remove(player.getUUID());
                continue;
            }
            Entity mount = player.getVehicle();
            Vec3 mPos = mount.position().add(0.0D, 1.15D, 0.0D);
            Vec3 fwd = horizForward(mount);
            Vec3 right = new Vec3(-fwd.z, 0.0D, fwd.x);
            long seq = MountedSpearClientActions.chargeSequence(player);

            RiderTrack tr = TRACKS.get(player.getUUID());
            if (tr == null || tr.seq != seq) {
                tr = new RiderTrack(seq, mPos, fwd);
                TRACKS.put(player.getUUID(), tr);
            }
            Vec3 move = mPos.subtract(tr.lastPos);
            double stepDist = Math.sqrt(move.x * move.x + move.z * move.z);
            Vec3 dir = stepDist > 0.12D ? new Vec3(move.x / stepDist, 0.0D, move.z / stepDist) : fwd;

            if (phase == MountedChargeNetwork.Phase.CHARGE_UP && tr.lastPhase != phase) {
                tr.thrustBursted = false;
                tr.recoverBursted = false;
            }

            if (phase == MountedChargeNetwork.Phase.CHARGE_UP) {
                // Gentle wind pull-in along the lance flank while coiling.
                if (nextFloat() < 0.50F) {
                    double side = (nextFloat() - 0.5D) * 1.45D;
                    Vec3 p = mPos.add(fwd.scale(1.3D + nextFloat() * 1.0D)).add(right.scale(side)).add(0.0D, (nextFloat() - 0.3D) * 0.7D, 0.0D);
                    Vec3 v = fwd.scale(-0.20D - nextFloat() * 0.08D);
                    spawnRibbon(p, v, fwd, 1.05F + nextFloat() * 0.45F, 0.042F, 7, 0.90D, 0.0D, 0.42F, 0.62F, 0.71F, 0.82F);
                }
            } else if (phase == MountedChargeNetwork.Phase.DASH || (stepDist > 0.35D && !tr.recoverBursted)) {
                // v71: Burst lance-tip air shear threads IMMEDIATELY on DASH eruption in lockstep with instant snap-thrust!
                if (!tr.thrustBursted) {
                    tr.thrustBursted = true;
                    Vec3 lanceTip = mPos.add(fwd.scale(1.95D)).add(right.scale(0.38D)).add(0.0D, 0.25D, 0.0D);
                    for (int i = 0; i < 8; i++) {
                        double ang = (i / 8.0D) * Math.PI * 2.0D;
                        double rad = 0.12D + nextFloat() * 0.28D;
                        Vec3 off = right.scale(Math.cos(ang) * rad).add(0.0D, Math.sin(ang) * rad, 0.0D);
                        Vec3 v = fwd.scale(0.36D + nextFloat() * 0.18D).add(off.scale(0.05D));
                        boolean bright = (i & 1) == 0;
                        spawnRibbon(lanceTip.add(off), v, fwd, 2.30F + nextFloat() * 1.00F, 0.048F + nextFloat() * 0.018F, 11,
                                0.85D, 0.0D, bright ? 0.68F : 0.74F, bright ? 0.96F : 0.62F, bright ? 0.98F : 0.71F, bright ? 1.00F : 0.83F);
                    }
                }
                // Crisp restrained steel-silver slipstream streaks hugging flanks & hooves across the full 7.5-block run.
                int strips = Math.max(6, Math.min(10, 4 + (int) (stepDist * 2.0D)));
                for (int i = 0; i < strips; i++) {
                    double f = nextFloat();
                    double side = (nextFloat() < 0.5D ? -1.0D : 1.0D) * (0.50D + nextFloat() * 0.95D);
                    double dy = -0.80D + nextFloat() * 1.65D;
                    Vec3 p = tr.lastPos.lerp(mPos, f).add(right.scale(side)).add(0.0D, dy, 0.0D);
                    Vec3 v = dir.scale(-0.08D - nextFloat() * 0.12D).add(right.scale(side * 0.015D));
                    boolean bright = (i & 1) == 0;
                    float cr = bright ? 0.94F : 0.60F;
                    float cg = bright ? 0.97F : 0.69F;
                    float cb = bright ? 1.00F : 0.80F;
                    spawnRibbon(p, v, dir, 2.40F + nextFloat() * 1.50F, 0.048F + nextFloat() * 0.028F,
                            10 + (int) (nextFloat() * 5), 0.86D, 0.003D, bright ? 0.56F : 0.68F, cr, cg, cb);
                }
            } else if ((phase == MountedChargeNetwork.Phase.THRUST_DELAY || phase == MountedChargeNetwork.Phase.THRUST)
                    && !tr.thrustBursted) {
                tr.thrustBursted = true;
                // Sleek tight lance-tip air shear threads piercing straight ahead (zero giant cones/rings!).
                Vec3 lanceTip = mPos.add(fwd.scale(1.85D)).add(right.scale(0.42D)).add(0.0D, 0.25D, 0.0D);
                for (int i = 0; i < 8; i++) {
                    double ang = (i / 8.0D) * Math.PI * 2.0D;
                    double rad = 0.12D + nextFloat() * 0.28D;
                    Vec3 off = right.scale(Math.cos(ang) * rad).add(0.0D, Math.sin(ang) * rad, 0.0D);
                    Vec3 v = fwd.scale(0.32D + nextFloat() * 0.18D).add(off.scale(0.05D));
                    boolean bright = (i & 1) == 0;
                    spawnRibbon(lanceTip.add(off), v, fwd, 2.10F + nextFloat() * 0.95F, 0.045F + nextFloat() * 0.018F, 11,
                            0.85D, 0.0D, bright ? 0.66F : 0.72F, bright ? 0.96F : 0.62F, bright ? 0.98F : 0.71F, bright ? 1.00F : 0.83F);
                }
            } else if (phase == MountedChargeNetwork.Phase.RECOVER && !tr.recoverBursted) {
                // Restrained inertia overshoot wisps drifting softly FORWARD past the horse nose as it brakes.
                tr.recoverBursted = true;
                for (int i = 0; i < 10; i++) {
                    double side = (nextFloat() < 0.5D ? -1.0D : 1.0D) * (0.38D + nextFloat() * 0.95D);
                    double dy = -0.55D + nextFloat() * 1.35D;
                    Vec3 p = mPos.add(fwd.scale(-0.3D + nextFloat() * 1.3D)).add(right.scale(side)).add(0.0D, dy, 0.0D);
                    Vec3 v = fwd.scale(0.22D + nextFloat() * 0.16D).add(right.scale(side * 0.05D));
                    boolean bright = (i & 1) == 0;
                    spawnRibbon(p, v, fwd, 1.85F + nextFloat() * 1.15F, 0.040F + nextFloat() * 0.018F, 12 + (int) (nextFloat() * 4),
                            0.82D, 0.008D, bright ? 0.44F : 0.54F, bright ? 0.92F : 0.64F, bright ? 0.95F : 0.73F, bright ? 0.99F : 0.84F);
                }
            }

            tr.lastPos = mPos;
            tr.lastPhase = phase;
        }
        TRACKS.keySet().removeIf(id -> world.getPlayerByUUID(id) == null);
    }

    private static void spawnRibbon(Vec3 pos, Vec3 vel, Vec3 axis, float len, float halfW, int life,
                                    double drag, double lift, float alpha, float r, float g, float b) {
        if (RIBBONS.size() >= MAX_RIBBONS) RIBBONS.remove(0);
        RIBBONS.add(new AirRibbon(pos, vel, axis, len, halfW, life, drag, lift, alpha, r, g, b));
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || isShadowPass()) return;
        ensureWorld();
        Minecraft mc = Minecraft.getInstance();
        if (world == null || mc.player == null || RIBBONS.isEmpty()) return;

        float partial = mc.isPaused() ? 0.0F : event.getPartialTick();
        Vec3 cam = event.getCamera().getPosition();
        Vector3f camLookF = event.getCamera().getLookVector();
        Vec3 camLook = new Vec3(camLookF.x, camLookF.y, camLookF.z);
        boolean localFirstPersonCharging = mc.options.getCameraType().isFirstPerson()
                && mc.player.isPassenger()
                && MountedSpearClientActions.chargePhase(mc.player) != null;

        PoseStack pose = event.getPoseStack();
        VertexConsumer out = mc.renderBuffers().bufferSource().getBuffer(getVfxType());
        Matrix4f mat = pose.last().pose();
        Matrix3f nrm = pose.last().normal();

        for (AirRibbon b : RIBBONS) {
            float u = (b.age + partial) / b.life;
            if (u < 0.0F || u >= 1.0F) continue;
            Vec3 p = b.pos.add(b.vel.scale(partial));
            float a = b.alpha * (float) Math.pow(1.0F - u, 1.30D);
            if (localFirstPersonCharging) {
                Vec3 rel = p.subtract(cam);
                double dist = rel.length();
                if (dist < 1.9D || rel.dot(camLook) < 0.4D) continue;
                a *= Mth.clamp((float) ((dist - 1.9D) / 1.6D), 0.0F, 1.0F) * 0.55F;
            }
            float len = b.len * Mth.lerp(u, 1.0F, 0.65F);
            float hw = b.halfW * Mth.lerp(u, 1.0F, 0.35F);
            drawRibbon(out, mat, nrm, p, b.axis, cam, len, hw, a, b.r, b.g, b.b);
        }
        mc.renderBuffers().bufferSource().endBatch(getVfxType());
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiOverlayEvent.Post event) {
        if (!event.getOverlay().id().equals(VanillaGuiOverlay.CROSSHAIR.id())) return;
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || !mc.options.getCameraType().isFirstPerson() || !player.isPassenger()) return;
        float sec = MountedSpearClientActions.chargeSeconds(player, event.getPartialTick());
        if (sec < 0.59F || sec > 1.25F) return;

        float intensity;
        if (sec < 0.61F) intensity = (sec - 0.59F) / 0.02F * 0.5F;
        else if (sec <= 0.95F) intensity = 1.0F;
        else intensity = (float) Math.pow(1.0F - (sec - 0.95F) / 0.30F, 1.5D);
        if (intensity < 0.02F) return;

        int sw = event.getWindow().getGuiScaledWidth();
        int sh = event.getWindow().getGuiScaledHeight();
        float cx = sw * 0.5F, cy = sh * 0.5F;
        float maxR = (float) Math.hypot(cx, cy);
        float t = (player.tickCount + event.getPartialTick()) * 1.4F;

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        Matrix4f m = event.getGuiGraphics().pose().last().pose();

        int lines = 14;
        for (int i = 0; i < lines; i++) {
            float ang = (float) (i * Math.PI * 2.0D / lines) + 0.12F * (float) Math.sin(i * 3.1F);
            float pulse = ((i * 0.37F + t * 0.16F) % 1.0F);
            float rIn = maxR * Mth.lerp(pulse, 0.74F, 0.86F);
            float rOut = maxR * 1.04F;
            float dx = (float) Math.cos(ang), dy = (float) Math.sin(ang);
            float px = -dy, py = dx;
            float hw = 2.0F * intensity;
            float a = 0.40F * intensity * (0.55F + 0.45F * (1.0F - pulse));

            buf.vertex(m, cx + dx * rIn, cy + dy * rIn, 0.0F).color(0.76F, 0.84F, 0.94F, 0.0F).endVertex();
            buf.vertex(m, cx + dx * rOut - px * hw, cy + dy * rOut - py * hw, 0.0F).color(0.76F, 0.84F, 0.94F, a).endVertex();
            buf.vertex(m, cx + dx * rOut + px * hw, cy + dy * rOut + py * hw, 0.0F).color(0.76F, 0.84F, 0.94F, a).endVertex();
            buf.vertex(m, cx + dx * rIn, cy + dy * rIn, 0.0F).color(0.76F, 0.84F, 0.94F, 0.0F).endVertex();
        }
        tess.end();
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();
    }

    private static void drawRibbon(VertexConsumer out, Matrix4f mat, Matrix3f nrm, Vec3 pos, Vec3 axis, Vec3 cam,
                                   float len, float hw, float alpha, float r, float g, float b) {
        if (alpha < 0.02F) return;
        Vec3 toCam = cam.subtract(pos);
        Vec3 side = axis.cross(toCam);
        if (side.lengthSqr() < 1.0E-5D) side = new Vec3(0, 1, 0);
        else side = side.normalize();
        Vec3 head = pos.add(axis.scale(len * 0.5D));
        Vec3 tail = pos.subtract(axis.scale(len * 0.5D));
        Vec3 mid0 = pos.add(side.scale(hw));
        Vec3 mid1 = pos.subtract(side.scale(hw));
        int ri = Mth.clamp(Math.round(r * 255.0F), 0, 255);
        int gi = Mth.clamp(Math.round(g * 255.0F), 0, 255);
        int bi = Mth.clamp(Math.round(b * 255.0F), 0, 255);
        int ai1 = Mth.clamp(Math.round(alpha * 255.0F), 0, 255);
        Vector3f n = new Vector3f(0, 1, 0);
        out.vertex(mat, (float) (head.x - cam.x), (float) (head.y - cam.y), (float) (head.z - cam.z))
                .color(ri, gi, bi, 0).uv(0.5F, 0.5F).overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(LightTexture.FULL_BRIGHT).normal(nrm, n.x, n.y, n.z).endVertex();
        out.vertex(mat, (float) (mid0.x - cam.x), (float) (mid0.y - cam.y), (float) (mid0.z - cam.z))
                .color(ri, gi, bi, ai1).uv(0.5F, 0.5F).overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(LightTexture.FULL_BRIGHT).normal(nrm, n.x, n.y, n.z).endVertex();
        out.vertex(mat, (float) (tail.x - cam.x), (float) (tail.y - cam.y), (float) (tail.z - cam.z))
                .color(ri, gi, bi, 0).uv(0.5F, 0.5F).overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(LightTexture.FULL_BRIGHT).normal(nrm, n.x, n.y, n.z).endVertex();
        out.vertex(mat, (float) (mid1.x - cam.x), (float) (mid1.y - cam.y), (float) (mid1.z - cam.z))
                .color(ri, gi, bi, ai1).uv(0.5F, 0.5F).overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(LightTexture.FULL_BRIGHT).normal(nrm, n.x, n.y, n.z).endVertex();
    }

    private static final class RiderTrack {
        final long seq;
        Vec3 lastPos;
        MountedChargeNetwork.Phase lastPhase;
        boolean thrustBursted;
        boolean recoverBursted;

        RiderTrack(long seq, Vec3 lastPos, Vec3 lastDir) {
            this.seq = seq;
            this.lastPos = lastPos;
        }
    }

    private static final class AirRibbon {
        Vec3 pos, vel;
        final Vec3 axis;
        final float len, halfW, alpha, r, g, b;
        final double drag, lift;
        final int life;
        int age;

        AirRibbon(Vec3 pos, Vec3 vel, Vec3 axis, float len, float halfW, int life,
                  double drag, double lift, float alpha, float r, float g, float b) {
            this.pos = pos; this.vel = vel; this.axis = axis; this.len = len; this.halfW = halfW;
            this.life = life; this.drag = drag; this.lift = lift; this.alpha = alpha;
            this.r = r; this.g = g; this.b = b;
        }
    }
}
