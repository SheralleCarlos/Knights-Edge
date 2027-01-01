package com.sheralle.knightsedge.client.casting;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.casting.CastingStructureV009;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.slf4j.Logger;

/**
 * Queues manometer 3D water-chamber quads during BER pass and flushes them in
 * AFTER_TRANSLUCENT_BLOCKS under Oculus/Iris TERRAIN_TRANSLUCENT with mc_Entity = Blocks.WATER
 * and FLUID_RENDER_TYPE so shaderpacks (Complementary/BSL/Bliss/MakeUp) shade genuine water
 * reflections, refractions, Fresnel specular, and ripples. Falls back seamlessly when Oculus
 * is absent or shaders are disabled.
 */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CastingShaderWaterV001 {
    record WaterQuad(
            float nx, float ny, float nz,
            float ax, float ay, float az, float au, float av,
            float bx, float by, float bz, float bu, float bv,
            float cx, float cy, float cz, float cu, float cv,
            float dx, float dy, float dz, float du, float dv,
            int color, int alpha, int light
    ) {}

    private record Entry(BlockPos pos, CastingStructureV009.Layout plan, List<WaterQuad> quads) {}

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final List<Entry> QUEUE = new ArrayList<>();
    private static boolean initAttempted, available, loggedActive;
    private static Method getPipelineManager, getPipelineNullable, isPackInUseQuick, getPhase, setPhase, beginBlock, endBlock;
    private static Method getBlockStateIds, getIntId, getShaderMap, shaderMapGet;
    private static Object terrainTranslucentPhase, terrainTranslucentKey;
    private static Class<?> blockSensitiveClass;
    private static Field fluidRenderTypeField;
    private static Object worldSettingsInstance;
    private static short cachedWaterId = -1;
    private static Object cachedMapRef;
    private static short fluidTypeVal = 1;

    private CastingShaderWaterV001() {}

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static boolean init() {
        if (initAttempted) return available;
        initAttempted = true;
        if (!ModList.get().isLoaded("oculus")) return false;
        try {
            Class<?> iris = Class.forName("net.irisshaders.iris.Iris");
            isPackInUseQuick = iris.getMethod("isPackInUseQuick");
            getPipelineManager = iris.getMethod("getPipelineManager");
            Class<?> mgr = Class.forName("net.irisshaders.iris.pipeline.PipelineManager");
            getPipelineNullable = mgr.getMethod("getPipelineNullable");
            Class<?> pipeline = Class.forName("net.irisshaders.iris.pipeline.WorldRenderingPipeline");
            Class<?> phaseEnum = Class.forName("net.irisshaders.iris.pipeline.WorldRenderingPhase");
            getPhase = pipeline.getMethod("getPhase");
            setPhase = pipeline.getMethod("setPhase", phaseEnum);
            terrainTranslucentPhase = Enum.valueOf((Class<Enum>) phaseEnum, "TERRAIN_TRANSLUCENT");
            Class<?> srp = Class.forName("net.irisshaders.iris.pipeline.ShaderRenderingPipeline");
            getShaderMap = srp.getMethod("getShaderMap");
            Class<?> shaderKeyEnum = Class.forName("net.irisshaders.iris.pipeline.programs.ShaderKey");
            terrainTranslucentKey = Enum.valueOf((Class<Enum>) shaderKeyEnum, "TERRAIN_TRANSLUCENT");
            Class<?> shaderMap = Class.forName("net.irisshaders.iris.pipeline.programs.ShaderMap");
            shaderMapGet = shaderMap.getMethod("getShader", shaderKeyEnum);
            blockSensitiveClass = Class.forName("net.irisshaders.iris.vertices.BlockSensitiveBufferBuilder");
            beginBlock = blockSensitiveClass.getMethod("beginBlock", short.class, short.class, int.class, int.class, int.class);
            endBlock = blockSensitiveClass.getMethod("endBlock");
            Class<?> wrs = Class.forName("net.irisshaders.iris.shaderpack.materialmap.WorldRenderingSettings");
            worldSettingsInstance = wrs.getField("INSTANCE").get(null);
            getBlockStateIds = wrs.getMethod("getBlockStateIds");
            Class<?> edh = Class.forName("net.irisshaders.iris.vertices.ExtendedDataHelper");
            fluidRenderTypeField = edh.getField("FLUID_RENDER_TYPE");
            fluidTypeVal = fluidRenderTypeField.getShort(null);
            available = true;
            LOGGER.info("CastingShaderWaterV001 initialized Oculus hooks successfully (fluidRenderType={})", fluidTypeVal);
        } catch (Throwable t) {
            available = false;
            LOGGER.warn("CastingShaderWaterV001 failed to initialize Oculus hooks: {}", t.toString());
        }
        return available;
    }

    static boolean shaderWaterActive() {
        if (!init()) return false;
        try {
            if (!((boolean) isPackInUseQuick.invoke(null))) return false;
            Object mgr = getPipelineManager.invoke(null);
            Object pipe = mgr == null ? null : getPipelineNullable.invoke(mgr);
            return pipe != null && resolveWaterId() >= 0;
        } catch (Throwable t) {
            LOGGER.warn("CastingShaderWaterV001 active check error: {}", t.toString());
            return false;
        }
    }

    private static short resolveWaterId() {
        try {
            Object map = getBlockStateIds.invoke(worldSettingsInstance);
            if (map == null) return -1;
            if (map == cachedMapRef && cachedWaterId >= 0) return cachedWaterId;
            if (getIntId == null) getIntId = map.getClass().getMethod("getInt", Object.class);
            BlockState water = Blocks.WATER.defaultBlockState();
            int id = (int) getIntId.invoke(map, water);
            cachedMapRef = map;
            cachedWaterId = id > 0 ? (short) id : -1;
            return cachedWaterId;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    static void enqueue(BlockPos pos, CastingStructureV009.Layout plan, List<WaterQuad> quads) {
        if (quads.isEmpty() || QUEUE.size() > 64) return;
        QUEUE.add(new Entry(pos.immutable(), plan, quads));
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            QUEUE.clear();
            cachedMapRef = null;
            cachedWaterId = -1;
        }
    }

    @SubscribeEvent
    public static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            QUEUE.clear();
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || QUEUE.isEmpty()) return;
        List<Entry> entries = new ArrayList<>(QUEUE);
        QUEUE.clear();
        if (!init()) return;
        Object mgr, pipe, prevPhase = null;
        boolean changedPhase = false, setupDone = false;
        ShaderInstance prevShader = RenderSystem.getShader();
        RenderType rt = RenderType.translucent();
        try {
            if (!((boolean) isPackInUseQuick.invoke(null))) return;
            mgr = getPipelineManager.invoke(null);
            pipe = mgr == null ? null : getPipelineNullable.invoke(mgr);
            if (pipe == null) return;
            short waterId = resolveWaterId();
            if (waterId < 0) return;

            ShaderInstance waterShader = null;
            if (getShaderMap.getDeclaringClass().isInstance(pipe)) {
                Object sm = getShaderMap.invoke(pipe);
                if (sm != null) {
                    Object s = shaderMapGet.invoke(sm, terrainTranslucentKey);
                    if (s instanceof ShaderInstance si) waterShader = si;
                }
            }

            Vec3 cam = event.getCamera().getPosition();
            rt.setupRenderState();
            setupDone = true;
            prevPhase = getPhase.invoke(pipe);
            setPhase.invoke(pipe, terrainTranslucentPhase);
            changedPhase = true;
            if (waterShader != null) {
                ShaderInstance finalWater = waterShader;
                var chunkOff = finalWater.getUniform("ChunkOffset");
                if (chunkOff != null) chunkOff.set(0.0F, 0.0F, 0.0F);
                RenderSystem.setShader(() -> finalWater);
            }

            BufferBuilder bb = Tesselator.getInstance().getBuilder();
            bb.begin(rt.mode(), rt.format());
            boolean sensitive = blockSensitiveClass.isInstance(bb);
            PoseStack pose = new PoseStack();
            pose.mulPoseMatrix(event.getPoseStack().last().pose());

            for (Entry e : entries) {
                if (sensitive) {
                    beginBlock.invoke(bb, waterId, fluidTypeVal,
                            e.pos().getX() & 15, e.pos().getY() & 15, e.pos().getZ() & 15);
                }
                pose.pushPose();
                pose.translate(e.pos().getX() - cam.x, e.pos().getY() - cam.y, e.pos().getZ() - cam.z);
                CastingFurnaceRendererV009.canonical(pose, e.plan());
                pose.translate(-16.0 / 16.0, 0.0, -32.0 / 16.0);
                Matrix4f mat = pose.last().pose();
                Matrix3f nmat = pose.last().normal();
                for (WaterQuad q : e.quads()) {
                    emit(bb, mat, nmat, q);
                }
                pose.popPose();
                if (sensitive) endBlock.invoke(bb);
            }
            BufferUploader.drawWithShader(bb.end());
            if (!loggedActive) {
                loggedActive = true;
                LOGGER.info("CastingShaderWaterV001 active: waterId={} sensitive={} shader={}",
                        waterId, sensitive, waterShader != null ? waterShader.getName() : "default-translucent");
            }
        } catch (Throwable t) {
            available = false;
            LOGGER.warn("CastingShaderWaterV001 disabled after render error: {}", t.toString());
        } finally {
            if (setupDone) rt.clearRenderState();
            RenderSystem.setShader(() -> prevShader);
            if (changedPhase && prevPhase != null) {
                try {
                    Object mgr2 = getPipelineManager.invoke(null);
                    Object pipe2 = mgr2 == null ? null : getPipelineNullable.invoke(mgr2);
                    if (pipe2 != null) setPhase.invoke(pipe2, prevPhase);
                } catch (Throwable ignored) {}
            }
        }
    }

    private static void emit(VertexConsumer out, Matrix4f m, Matrix3f n, WaterQuad q) {
        int r = (q.color() >> 16) & 255, g = (q.color() >> 8) & 255, b = q.color() & 255, a = q.alpha();
        out.vertex(m, q.ax() / 16F, q.ay() / 16F, q.az() / 16F).color(r, g, b, a).uv(q.au(), q.av()).uv2(q.light()).normal(n, q.nx(), q.ny(), q.nz()).endVertex();
        out.vertex(m, q.bx() / 16F, q.by() / 16F, q.bz() / 16F).color(r, g, b, a).uv(q.bu(), q.bv()).uv2(q.light()).normal(n, q.nx(), q.ny(), q.nz()).endVertex();
        out.vertex(m, q.cx() / 16F, q.cy() / 16F, q.cz() / 16F).color(r, g, b, a).uv(q.cu(), q.cv()).uv2(q.light()).normal(n, q.nx(), q.ny(), q.nz()).endVertex();
        out.vertex(m, q.dx() / 16F, q.dy() / 16F, q.dz() / 16F).color(r, g, b, a).uv(q.du(), q.dv()).uv2(q.light()).normal(n, q.nx(), q.ny(), q.nz()).endVertex();
    }
}
