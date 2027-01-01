package com.sheralle.knightsedge.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.util.GeAttackRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Real-time 3D procedural white blade-edge motion trail ("武器锋刃的轨迹的白色影") for Knight's Edge Spear & Ge.
 * Zero vanilla particles, Oculus/Iris 1.8.0 shadow-pass safe, supports both 3P (local & remote PvP players)
 * and 1P views by sampling exact model-space steel cutting-edge anchors (tip & heel) transformed through
 * each frame's true weapon PoseStack and camera inverse view matrix.
 */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, value = Dist.CLIENT)
public final class WeaponBladeTrailRenderer {
    // Exact ItemDisplayContext.NONE model-space blade-edge coordinates:
    // base.transform.scale = [2,2,2] around (0,0,0), followed by ItemRenderer centering (-0.5,-0.5,-0.5)
    // => local = px / 8.0F - 0.5F.
    private static final float SPEAR_TIP_X = 0.0000F;
    private static final float SPEAR_TIP_Y = 30.38F / 8.0F - 0.5F;   // +3.2975 blocks (razor spearhead tip)
    private static final float SPEAR_HEEL_X = 0.0000F;
    private static final float SPEAR_HEEL_Y = 22.00F / 8.0F - 0.5F;  // +2.2500 blocks (steel blade base)

    private static final float GE_TIP_X = 0.21F / 8.0F - 0.5F;       // -0.47375 blocks (yuan_tip_nose)
    private static final float GE_TIP_Y = 30.60F / 8.0F - 0.5F;      // +3.3250 blocks
    private static final float GE_HEEL_X = 3.85F / 8.0F - 0.5F;      // -0.01875 blocks (hu curved blade heel)
    private static final float GE_HEEL_Y = 23.60F / 8.0F - 0.5F;     // +2.4500 blocks

    private static final int MAX_SAMPLES = 56;
    private static final int SPLINE_SUBSTEPS = 4;
    private static final double LIFE_SWING_TICKS = 8.4D;
    private static final double LIFE_THRUST_TICKS = 6.0D;
    private static final double MAX_JUMP_BLOCKS = 3.8D;

    private static final Map<UUID, TrailTrack> THIRD_PERSON = new HashMap<>();
    private static final Map<UUID, TrailTrack> FIRST_PERSON = new HashMap<>();

    private static ClientLevel world;
    private static final Matrix4f FRAME_VIEW = new Matrix4f();
    private static final Matrix4f FRAME_INV_VIEW = new Matrix4f();
    private static Vec3 frameCamPos = Vec3.ZERO;
    private static boolean frameViewValid;

    private static ResourceLocation trailTexId;
    private static RenderType trailRenderType;
    private static boolean irisChecked;
    private static Object irisInstance;
    private static Method irisShadowMethod;

    private WeaponBladeTrailRenderer() { }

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

    private static RenderType getTrailType() {
        if (trailRenderType == null) {
            NativeImage img = new NativeImage(4, 4, false);
            for (int y = 0; y < 4; y++) {
                for (int x = 0; x < 4; x++) {
                    img.setPixelRGBA(x, y, 0xFFFFFFFF);
                }
            }
            DynamicTexture tex = new DynamicTexture(img);
            trailTexId = Minecraft.getInstance().getTextureManager().register("ke_blade_trail_white", tex);
            trailRenderType = RenderType.entityTranslucentEmissive(trailTexId, false);
        }
        return trailRenderType;
    }

    private static void ensureWorld() {
        ClientLevel next = Minecraft.getInstance().level;
        if (next != world) {
            THIRD_PERSON.clear();
            FIRST_PERSON.clear();
            frameViewValid = false;
            world = next;
        }
    }

    static void clear() {
        THIRD_PERSON.clear();
        FIRST_PERSON.clear();
        frameViewValid = false;
    }

    private static double nowTicks(LivingEntity entity, float partial) {
        return entity.tickCount + (double) partial;
    }

    private static Activity classify(Player player, float partial) {
        if (GeAttackFlexClientActions.owns(player)) {
            return GeAttackFlexClientActions.isActiveSwing(player, partial) ? Activity.SWING : Activity.NONE;
        }
        if (MountedSpearClientActions.chargePhase(player) != null
                || (player.isFallFlying() && player.isUsingItem())) {
            return Activity.CHARGE;
        }
        if (StanceFlexClientActions.poseThirdPerson(player, partial) != null
                || (player == Minecraft.getInstance().player && StanceFlexClientActions.pose(player, partial) != null)) {
            if (GeAttackRuntime.isGeItem(player.getMainHandItem()) && (player.isPassenger() || player.isFallFlying())) {
                if (player.isFallFlying()) {
                    boolean activeElytra = RidingSurgeClientActions.active(player)
                            || SpearOrdinaryClientActions.elytraGePulseTicks(player, partial) >= 0.0F;
                    return activeElytra ? Activity.SWING : Activity.NONE;
                }
                // Mounted Ge half-moon (both RMB right & LMB left, local + remote players!):
                // emit crisp white blade trail ONLY during the snappy downward-outward-back slash (0.17..0.52),
                // NEVER during the windup raise or recovery!
                float surgeR = RidingSurgeClientActions.visualProgress(player, partial, false, false);
                float surgeL = RidingSurgeClientActions.visualProgress(player, partial, false, true);
                boolean activeSlash = (surgeR >= 0.17F && surgeR <= 0.52F) || (surgeL >= 0.17F && surgeL <= 0.52F);
                return activeSlash ? Activity.SWING : Activity.NONE;
            }
            if (PhantomFlurryClientActions.active(player)) {
                return Activity.THRUST;
            }
            if (ShieldSpearClientActions.keepVisible(player)
                    || (!StanceClientActions.hasVisual(player) && ShieldSpearClientActions.groundPriority(player))) {
                // Shield-thrust: emit straight horizontal thrust trail ONLY during the forward horizontal stab,
                // never during pure guard, planted hold, initial vertical-to-horizontal lowering, or RMB release fade-out!
                float sp = ShieldSpearClientActions.pokeProgress(player, partial);
                boolean first = ShieldSpearClientActions.isFirstShieldPoke(player);
                boolean stabActive = first ? (sp >= 0.42F && sp <= 0.74F) : (sp >= 0.26F && sp <= 0.66F);
                return stabActive ? Activity.THRUST : Activity.NONE;
            }
            return StanceFlexClientActions.isActiveReleaseSweep(player, partial) ? Activity.SWING : Activity.NONE;
        }
        if (ShieldSpearClientActions.keepVisible(player)) {
            float sp = ShieldSpearClientActions.pokeProgress(player, partial);
            boolean first = ShieldSpearClientActions.isFirstShieldPoke(player);
            boolean stabActive = first ? (sp >= 0.42F && sp <= 0.74F) : (sp >= 0.26F && sp <= 0.66F);
            return stabActive ? Activity.THRUST : Activity.NONE;
        }
        if (PhalanxClientActions.animating(player) || SpearOrdinaryClientActions.active(player)) {
            return Activity.THRUST;
        }
        return Activity.NONE;
    }

    private static Vec3 entityRoot(LivingEntity entity, float partial) {
        return new Vec3(
                Mth.lerp(partial, entity.xo, entity.getX()),
                Mth.lerp(partial, entity.yo, entity.getY()),
                Mth.lerp(partial, entity.zo, entity.getZ())
        );
    }

    /**
     * Called from PhalanxItemLayers.MainHandLayer right after weapon PoseStack is prepared for ItemDisplayContext.NONE.
     * Works identically for both the local player (3P) and all remote PvP players.
     */
    static void recordThirdPerson(LivingEntity entity, ItemStack stack, PoseStack livePose) {
        if (!frameViewValid || isShadowPass() || !(entity instanceof Player player)
                || stack == null || stack.isEmpty() || !(stack.getItem() instanceof SpearItem)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused()) return;
        ensureWorld();
        float partial = mc.getFrameTime();
        Activity act = classify(player, partial);
        TrailTrack track = THIRD_PERSON.computeIfAbsent(player.getUUID(), id -> new TrailTrack());
        double now = nowTicks(player, partial);
        if (act == Activity.NONE) {
            track.markIdle(now);
            return;
        }
        boolean ge = GeAttackRuntime.isGeItem(stack);
        Matrix4f m = livePose.last().pose();
        Vec3 tipW = localToWorld(m, ge ? GE_TIP_X : SPEAR_TIP_X, ge ? GE_TIP_Y : SPEAR_TIP_Y, 0.0F);
        Vec3 heelW = localToWorld(m, ge ? GE_HEEL_X : SPEAR_HEEL_X, ge ? GE_HEEL_Y : SPEAR_HEEL_Y, 0.0F);
        boolean venomous = ((SpearItem) stack.getItem()).getCurrentPoisonAmount(stack) > 0;
        track.pushSample(tipW, heelW, entityRoot(player, partial), now, act, ge, venomous, false);
    }

    /**
     * Called from 1P hand renderers (StanceFlexClientActions & PhalanxClientActions) right after renderItem.
     * Stores samples anchored in world space and renders them directly inside the 1P hand pass for pixel-exact alignment.
     */
    static void recordAndRenderFirstPerson(Player player, ItemStack stack, PoseStack livePose,
                                           MultiBufferSource buffers, float partial) {
        if (!frameViewValid || isShadowPass() || player == null
                || stack == null || stack.isEmpty() || !(stack.getItem() instanceof SpearItem)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ensureWorld();
        double now = nowTicks(player, partial);
        TrailTrack track = FIRST_PERSON.computeIfAbsent(player.getUUID(), id -> new TrailTrack());
        if (!mc.isPaused()) {
            Activity act = classify(player, partial);
            if (act == Activity.NONE) {
                track.markIdle(now);
            } else {
                boolean ge = GeAttackRuntime.isGeItem(stack);
                Matrix4f m = livePose.last().pose();
                Vec3 tipW = localToWorld(m, ge ? GE_TIP_X : SPEAR_TIP_X, ge ? GE_TIP_Y : SPEAR_TIP_Y, 0.0F);
                Vec3 heelW = localToWorld(m, ge ? GE_HEEL_X : SPEAR_HEEL_X, ge ? GE_HEEL_Y : SPEAR_HEEL_Y, 0.0F);
                boolean venomous = ((SpearItem) stack.getItem()).getCurrentPoisonAmount(stack) > 0;
                track.pushSample(tipW, heelW, entityRoot(player, partial), now, act, ge, venomous, true);
            }
        }
        track.prune(now);
        if (track.samples.size() < 2) return;
        VertexConsumer out = buffers.getBuffer(getTrailType());
        Matrix3f identNorm = new Matrix3f();
        renderTrack(track, out, FRAME_VIEW, identNorm, frameCamPos, now, true);
    }

    private static Vec3 localToWorld(Matrix4f poseMat, float lx, float ly, float lz) {
        Vector3f v = new Vector3f(lx, ly, lz);
        poseMat.transformPosition(v);
        FRAME_INV_VIEW.transformPosition(v);
        return new Vec3(v.x + frameCamPos.x, v.y + frameCamPos.y, v.z + frameCamPos.z);
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (isShadowPass()) return;
        ensureWorld();
        Minecraft mc = Minecraft.getInstance();
        if (world == null || mc.player == null) return;

        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            FRAME_VIEW.set(event.getPoseStack().last().pose());
            FRAME_INV_VIEW.set(FRAME_VIEW).invert();
            frameCamPos = event.getCamera().getPosition();
            frameViewValid = true;
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || !frameViewValid) return;
        if (THIRD_PERSON.isEmpty()) return;

        float partial = mc.isPaused() ? 0.0F : event.getPartialTick();
        Vec3 cam = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        Matrix4f mat = pose.last().pose();
        Matrix3f nrm = pose.last().normal();

        VertexConsumer out = null;
        for (Iterator<Map.Entry<UUID, TrailTrack>> it = THIRD_PERSON.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, TrailTrack> entry = it.next();
            Player player = world.getPlayerByUUID(entry.getKey());
            if (player == null || !player.isAlive()) {
                it.remove();
                continue;
            }
            // Don't draw local 3P trail while viewing in 1P (1P uses its own hand-pass channel).
            if (player == mc.player && mc.options.getCameraType().isFirstPerson()) {
                continue;
            }
            double now = nowTicks(player, partial);
            TrailTrack track = entry.getValue();
            track.prune(now);
            if (track.samples.size() < 2) {
                if (track.samples.isEmpty() && now - track.lastSeenTime > 100.0D) it.remove();
                continue;
            }
            if (out == null) {
                out = mc.renderBuffers().bufferSource().getBuffer(getTrailType());
            }
            renderTrack(track, out, mat, nrm, cam, now, false);
        }
        if (out != null) {
            mc.renderBuffers().bufferSource().endBatch(getTrailType());
        }
    }

    private static void renderTrack(TrailTrack track, VertexConsumer out, Matrix4f mat, Matrix3f nrm,
                                    Vec3 cam, double now, boolean firstPerson) {
        List<Sample> list = new ArrayList<>(track.samples);
        int n = list.size();
        int i = 0;
        while (i < n) {
            int j = i + 1;
            int stroke = list.get(i).strokeId;
            while (j < n && list.get(j).strokeId == stroke) j++;
            int count = j - i;
            if (count >= 2) {
                renderStroke(list, i, count, out, mat, nrm, cam, now, firstPerson);
            }
            i = j;
        }
    }

    private static void renderStroke(List<Sample> list, int start, int count, VertexConsumer out,
                                     Matrix4f mat, Matrix3f nrm, Vec3 cam, double now, boolean firstPerson) {
        int totalPts = (count - 1) * SPLINE_SUBSTEPS + 1;
        Vec3[] tips = new Vec3[totalPts];
        Vec3[] heels = new Vec3[totalPts];
        float[] alphas = new float[totalPts];
        boolean[] venoms = new boolean[totalPts];
        boolean[] isGeArr = new boolean[totalPts];

        int idx = 0;
        for (int s = 0; s < count - 1; s++) {
            Sample p0 = list.get(start + Math.max(0, s - 1));
            Sample p1 = list.get(start + s);
            Sample p2 = list.get(start + s + 1);
            Sample p3 = list.get(start + Math.min(count - 1, s + 2));

            int steps = (s == count - 2) ? SPLINE_SUBSTEPS + 1 : SPLINE_SUBSTEPS;
            for (int k = 0; k < steps; k++) {
                float u = k / (float) SPLINE_SUBSTEPS;
                tips[idx] = catmullRom(p0.tip, p1.tip, p2.tip, p3.tip, u);
                heels[idx] = catmullRom(p0.heel, p1.heel, p2.heel, p3.heel, u);
                double tInterp = Mth.lerp(u, p1.time, p2.time);
                double life = Mth.lerp(u, p1.life, p2.life);
                float ageU = (float) Mth.clamp((now - tInterp) / life, 0.0D, 1.0D);
                float ageFade = (float) Math.pow(1.0F - ageU, 1.45D);
                float inten = Mth.lerp(u, p1.intensity, p2.intensity);
                alphas[idx] = ageFade * inten;
                venoms[idx] = p2.venomous;
                isGeArr[idx] = p2.ge;
                idx++;
            }
        }

        // Compute effective inner heel points (blending razor perpendicular width on purely axial spear thrusts
        // so straight lunges never collapse to zero pixel width!).
        Vec3[] effHeels = new Vec3[totalPts];
        Vec3[] mids = new Vec3[totalPts];
        for (int p = 0; p < totalPts; p++) {
            float prog = (float) p / Math.max(1, totalPts - 1); // 0 = oldest tail, 1 = newest blade edge
            float tailTaper = smoothstep(0.0F, 0.22F, prog);
            float headTaper = 1.0F;
            alphas[p] *= tailTaper * headTaper;

            Vec3 prevT = tips[Math.max(0, p - 1)];
            Vec3 nextT = tips[Math.min(totalPts - 1, p + 1)];
            Vec3 tan = nextT.subtract(prevT);
            double tanLen = tan.length();
            Vec3 bladeVec = tips[p].subtract(heels[p]);
            double bladeLen = bladeVec.length();

            Vec3 inner = heels[p];
            if (tanLen > 1.0E-4D && bladeLen > 1.0E-4D) {
                Vec3 tanN = tan.scale(1.0D / tanLen);
                Vec3 bladeN = bladeVec.scale(1.0D / bladeLen);
                float perp = (float) bladeN.cross(tanN).length();
                if (!isGeArr[p] && perp < 0.64F) {
                    // Axial Spear thrust / Shield-Poke / Mounted Joust / Elytra Dive:
                    // smoothly blend slender camera-facing razor width so straight thrusts read as crisp white edge streaks!
                    Vec3 toCam = cam.subtract(tips[p]);
                    Vec3 side = tanN.cross(toCam);
                    if (side.lengthSqr() < 1.0E-5D) side = new Vec3(0.0D, 1.0D, 0.0D);
                    else side = side.normalize();
                    double thrustW = (firstPerson ? 0.16D : 0.28D) * (0.35D + 0.65D * prog);
                    Vec3 axialInner = tips[p].subtract(side.scale(thrustW));
                    float geoBlend = smoothstep(0.18F, 0.64F, perp);
                    inner = axialInner.lerp(heels[p], geoBlend);
                } else {
                    // Gently taper trail width toward oldest tail for crisp crescent silhouette!
                    double widthScale = 0.45D + 0.55D * prog;
                    inner = tips[p].subtract(bladeVec.scale(widthScale));
                }
            }
            effHeels[p] = inner;
            // Bright razor outer band occupies outer 36% of blade width; inner 64% feathers softly to alpha=0.
            mids[p] = inner.lerp(tips[p], 0.64D);
        }

        // Emit 2-band razor white cross-section (inner->mid translucent silver-white, mid->tip brilliant crisp white),
        // double-sided (front + back) so the white blade-edge motion trail is razor-sharp from every angle!
        float fpScale = firstPerson ? 0.94F : 1.0F;
        for (int p = 0; p < totalPts - 1; p++) {
            float a0 = alphas[p] * fpScale;
            float a1 = alphas[p + 1] * fpScale;
            if (a0 < 0.015F && a1 < 0.015F) continue;

            boolean vnm = venoms[p + 1];
            // Outer razor edge: pure crisp cold white (255, 255, 255)
            int outR = 255, outG = 255, outB = 255;
            // Mid blade body: icy silver-white (or faint jade-white whisper if venom-coated)
            int midR = vnm ? 216 : 232;
            int midG = vnm ? 255 : 244;
            int midB = vnm ? 236 : 255;
            // Inner trailing edge: fully transparent fade
            int inR = vnm ? 186 : 208;
            int inG = vnm ? 250 : 232;
            int inB = vnm ? 220 : 255;

            int aOut0 = Mth.clamp(Math.round(a0 * 255.0F), 0, 255);
            int aOut1 = Mth.clamp(Math.round(a1 * 255.0F), 0, 255);
            int aMid0 = Mth.clamp(Math.round(a0 * 172.0F), 0, 255);
            int aMid1 = Mth.clamp(Math.round(a1 * 172.0F), 0, 255);

            // Band 1: razor outer cutting edge (mids -> tips)
            emitDoubleQuad(out, mat, nrm, cam,
                    mids[p], tips[p], tips[p + 1], mids[p + 1],
                    midR, midG, midB, aMid0,
                    outR, outG, outB, aOut0,
                    outR, outG, outB, aOut1,
                    midR, midG, midB, aMid1);

            // Band 2: feathered inner blade shadow (effHeels -> mids)
            emitDoubleQuad(out, mat, nrm, cam,
                    effHeels[p], mids[p], mids[p + 1], effHeels[p + 1],
                    inR, inG, inB, 0,
                    midR, midG, midB, aMid0,
                    midR, midG, midB, aMid1,
                    inR, inG, inB, 0);
        }
    }

    private static void emitDoubleQuad(VertexConsumer out, Matrix4f mat, Matrix3f nrm, Vec3 cam,
                                       Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3,
                                       int r0, int g0, int b0, int a0,
                                       int r1, int g1, int b1, int a1,
                                       int r2, int g2, int b2, int a2,
                                       int r3, int g3, int b3, int a3) {
        float x0 = (float) (p0.x - cam.x), y0 = (float) (p0.y - cam.y), z0 = (float) (p0.z - cam.z);
        float x1 = (float) (p1.x - cam.x), y1 = (float) (p1.y - cam.y), z1 = (float) (p1.z - cam.z);
        float x2 = (float) (p2.x - cam.x), y2 = (float) (p2.y - cam.y), z2 = (float) (p2.z - cam.z);
        float x3 = (float) (p3.x - cam.x), y3 = (float) (p3.y - cam.y), z3 = (float) (p3.z - cam.z);

        // Front face
        emitVert(out, mat, nrm, x0, y0, z0, r0, g0, b0, a0);
        emitVert(out, mat, nrm, x1, y1, z1, r1, g1, b1, a1);
        emitVert(out, mat, nrm, x2, y2, z2, r2, g2, b2, a2);
        emitVert(out, mat, nrm, x3, y3, z3, r3, g3, b3, a3);

        // Back face (reversed winding so trail is equally crisp from both sides under backface culling)
        emitVert(out, mat, nrm, x3, y3, z3, r3, g3, b3, a3);
        emitVert(out, mat, nrm, x2, y2, z2, r2, g2, b2, a2);
        emitVert(out, mat, nrm, x1, y1, z1, r1, g1, b1, a1);
        emitVert(out, mat, nrm, x0, y0, z0, r0, g0, b0, a0);
    }

    private static void emitVert(VertexConsumer out, Matrix4f mat, Matrix3f nrm,
                                 float x, float y, float z, int r, int g, int b, int a) {
        out.vertex(mat, x, y, z)
                .color(r, g, b, a)
                .uv(0.5F, 0.5F)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(LightTexture.FULL_BRIGHT)
                .normal(nrm, 0.0F, 1.0F, 0.0F)
                .endVertex();
    }

    private static Vec3 catmullRom(Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, float t) {
        double t2 = t * t;
        double t3 = t2 * t;
        double x = 0.5D * ((2.0D * p1.x) + (-p0.x + p2.x) * t
                + (2.0D * p0.x - 5.0D * p1.x + 4.0D * p2.x - p3.x) * t2
                + (-p0.x + 3.0D * p1.x - 3.0D * p2.x + p3.x) * t3);
        double y = 0.5D * ((2.0D * p1.y) + (-p0.y + p2.y) * t
                + (2.0D * p0.y - 5.0D * p1.y + 4.0D * p2.y - p3.y) * t2
                + (-p0.y + 3.0D * p1.y - 3.0D * p2.y + p3.y) * t3);
        double z = 0.5D * ((2.0D * p1.z) + (-p0.z + p2.z) * t
                + (2.0D * p0.z - 5.0D * p1.z + 4.0D * p2.z - p3.z) * t2
                + (-p0.z + 3.0D * p1.z - 3.0D * p2.z + p3.z) * t3);
        return new Vec3(x, y, z);
    }

    private static float smoothstep(float e0, float e1, float x) {
        float t = Mth.clamp((x - e0) / Math.max(1.0E-5F, e1 - e0), 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    private enum Activity {
        NONE, SWING, THRUST, CHARGE
    }

    private static final class Sample {
        final Vec3 tip;
        final Vec3 heel;
        final double time;
        final double life;
        final float intensity;
        final int strokeId;
        final boolean ge;
        final boolean venomous;

        Sample(Vec3 tip, Vec3 heel, double time, double life, float intensity,
               int strokeId, boolean ge, boolean venomous) {
            this.tip = tip;
            this.heel = heel;
            this.time = time;
            this.life = life;
            this.intensity = intensity;
            this.strokeId = strokeId;
            this.ge = ge;
            this.venomous = venomous;
        }
    }

    private static final class TrailTrack {
        final ArrayDeque<Sample> samples = new ArrayDeque<>(MAX_SAMPLES);
        Vec3 lastObsTip;
        Vec3 lastObsRoot;
        double lastObsTime = -1.0D;
        double lastSeenTime = -1.0D;
        double lowSpeedSince = -1.0D;
        int strokeId = 1;
        boolean wasIdle = true;

        void markIdle(double now) {
            lastSeenTime = now;
            if (!wasIdle) {
                strokeId++;
                wasIdle = true;
            }
            lastObsTime = -1.0D;
            lowSpeedSince = -1.0D;
            prune(now);
        }

        void pushSample(Vec3 tip, Vec3 heel, Vec3 root, double now, Activity act,
                        boolean ge, boolean venomous, boolean firstPerson) {
            lastSeenTime = now;
            prune(now);
            if (lastObsTime < 0.0D || now < lastObsTime || now - lastObsTime > 2.6D) {
                strokeId++;
                wasIdle = false;
                lastObsTip = tip;
                lastObsRoot = root;
                lastObsTime = now;
                lowSpeedSince = -1.0D;
                return;
            }
            double dt = now - lastObsTime;
            if (dt < 0.08D) return; // Cap sample rate cleanly (~12 samples/tick max)

            double worldMove = tip.distanceTo(lastObsTip);
            if (worldMove > MAX_JUMP_BLOCKS) {
                strokeId++;
                lastObsTip = tip;
                lastObsRoot = root;
                lastObsTime = now;
                return;
            }
            Vec3 relNow = tip.subtract(root);
            Vec3 relPrev = lastObsTip.subtract(lastObsRoot);
            double relMove = relNow.distanceTo(relPrev);
            double relSpeed = relMove / dt;
            double worldSpeed = worldMove / dt;

            lastObsTip = tip;
            lastObsRoot = root;
            lastObsTime = now;
            wasIdle = false;

            float inten;
            if (act == Activity.CHARGE) {
                float iRel = smoothstep(0.08F, 0.24F, (float) relSpeed);
                float iWld = smoothstep(0.28F, 0.62F, (float) worldSpeed);
                inten = Math.max(iRel, iWld * 0.96F);
            } else {
                float lo = firstPerson ? 0.06F : 0.08F;
                float hi = firstPerson ? 0.22F : 0.24F;
                inten = smoothstep(lo, hi, (float) relSpeed);
            }

            if (inten <= 0.03F) {
                if (lowSpeedSince < 0.0D) lowSpeedSince = now;
                if (now - lowSpeedSince > 0.75D) {
                    strokeId++;
                    lowSpeedSince = now;
                }
                return;
            }
            lowSpeedSince = -1.0D;

            // Skip redundant micro-steps so spline tangents stay ultra-smooth
            if (!samples.isEmpty()) {
                Sample last = samples.peekLast();
                if (last.strokeId == strokeId && last.tip.distanceToSqr(tip) < 0.0025D && now - last.time < 0.35D) {
                    return;
                }
            }
            double life = (act == Activity.SWING) ? LIFE_SWING_TICKS : LIFE_THRUST_TICKS;
            if (samples.size() >= MAX_SAMPLES) samples.removeFirst();
            samples.addLast(new Sample(tip, heel, now, life, inten, strokeId, ge, venomous));
        }

        void prune(double now) {
            while (!samples.isEmpty()) {
                Sample head = samples.peekFirst();
                if (now < head.time || now - head.time > head.life) {
                    samples.removeFirst();
                } else {
                    break;
                }
            }
        }
    }
}
