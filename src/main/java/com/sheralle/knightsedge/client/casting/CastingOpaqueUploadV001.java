package com.sheralle.knightsedge.client.casting;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import com.sheralle.knightsedge.client.mixin.CastingUploadMixinPluginV001;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

/** Changes only the storage upload at the original opaque furnace atlas draw position. */
@Mod.EventBusSubscriber(modid = "knights_edge", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CastingOpaqueUploadV001 {
    private static final int MAX_UPLOAD = 64 * 1024 * 1024;
    private static final long MAX_FRAME = 256L * 1024 * 1024;
    private static final ThreadLocal<Context> ACTIVE = new ThreadLocal<>();
    private static boolean initialized, disabledForSession, frameStarted, pairReady;
    private static boolean cachedPackChecked, cachedPackValid;
    private static int furnacePasses;
    private static long frameBytes;
    private static Class<?> wrappable;
    private static MethodHandle unwrapMH, segmentTypeMH, packNameMH, shadowMH, entityFormatMH, vertexIdMH, nativeFormatMH;
    private static WeakReference<VertexFormat> checkedFormat = new WeakReference<>(null);
    private static WeakReference<VertexBuffer> pairedOwner = new WeakReference<>(null);
    private static WeakReference<VertexFormat> pairedFormat = new WeakReference<>(null);
    private static WeakReference<VertexBuffer> unsafeOwner = new WeakReference<>(null);

    // QA changes these only by reflection; production defaults use the guarded mapped path.
    private static boolean diagnosticForceBaseline, diagnosticTimings;
    private static long contextHits, markerHits, uploadHookHits, drawHookHits, qualifiedUploads;
    private static long baselineUploads, mappedUploads, handshakes, repairs, repairFailures, skippedDraws;
    private static long orphanNanos, mapNanos, copyNanos, unmapNanos;

    private static final class Context {
        final int pass;
        VertexBuffer pending;
        VertexFormat format;
        boolean originalSucceeded;
        Context(int pass) { this.pass = pass; }
    }

    private CastingOpaqueUploadV001() {}

    @SubscribeEvent
    public static void frame(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            furnacePasses = 0;
            frameBytes = 0;
            frameStarted = true;
            cachedPackChecked = false;
            cachedPackValid = false;
        }
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide()) return;
        ACTIVE.remove();
        furnacePasses = 0;
        frameBytes = 0;
        frameStarted = false;
        cachedPackChecked = false;
        cachedPackValid = false;
        pairReady = false;
        pairedOwner.clear();
        pairedFormat.clear();
        checkedFormat.clear();
        // An unverified native store stays quarantined until a later upload repairs it.
        // No engine VBO, VAO or driver mapping is owned or deleted by this helper.
    }

    private static Field field(Class<?> type, String name, String srg) throws Exception {
        Field result;
        try { result = type.getDeclaredField(name); }
        catch (NoSuchFieldException missing) { result = type.getDeclaredField(srg); }
        result.setAccessible(true);
        return result;
    }

    private static boolean initialize() {
        if (disabledForSession) return false;
        if (initialized) return true;
        if (!CastingUploadMixinPluginV001.supported()) return false;
        try {
            var lookup = MethodHandles.lookup();
            wrappable = Class.forName("net.irisshaders.batchedentityrendering.impl.WrappableRenderType");
            unwrapMH = lookup.unreflect(wrappable.getMethod("unwrap"))
                    .asType(MethodType.methodType(Object.class, Object.class));
            segmentTypeMH = lookup.unreflect(Class.forName("net.irisshaders.batchedentityrendering.impl.BufferSegment").getMethod("type"))
                    .asType(MethodType.methodType(Object.class, Object.class));
            shadowMH = lookup.unreflectGetter(Class.forName("net.irisshaders.iris.shadows.ShadowRenderer").getField("ACTIVE"))
                    .asType(MethodType.methodType(boolean.class));
            entityFormatMH = lookup.unreflectGetter(Class.forName("net.irisshaders.iris.vertices.IrisVertexFormats").getField("ENTITY"))
                    .asType(MethodType.methodType(Object.class));
            packNameMH = lookup.unreflect(Class.forName("net.irisshaders.iris.Iris").getMethod("getCurrentPackName"))
                    .asType(MethodType.methodType(Object.class));
            vertexIdMH = lookup.unreflectGetter(field(VertexBuffer.class, "vertexBufferId", "f_231217_"))
                    .asType(MethodType.methodType(int.class, VertexBuffer.class));
            nativeFormatMH = lookup.unreflectGetter(field(VertexBuffer.class, "format", "f_85917_"))
                    .asType(MethodType.methodType(Object.class, VertexBuffer.class));
            initialized = true;
            return true;
        } catch (Throwable unsupported) {
            disabledForSession = true;
            return false;
        }
    }

    /** Called only after the BER has a valid formed furnace and an accepted bank model. */
    public static void markFurnaceRendered() {
        if (!frameStarted || !initialize()) return;
        try {
            furnacePasses |= ((boolean) shadowMH.invokeExact()) ? 2 : 1;
            markerHits++;
        } catch (Throwable unsupported) {
            disabledForSession = true;
        }
    }

    /** Token is scoped around the one original BufferUploader call, including its exceptions. */
    public static Object enterSegment(Object segment) {
        Context previous = ACTIVE.get();
        ACTIVE.remove();
        if (previous != null || !frameStarted || !initialize()) return previous;
        try {
            Object type = segmentTypeMH.invokeExact(segment);
            for (int depth = 0; wrappable.isInstance(type); depth++) {
                if (depth == 16) return previous;
                type = unwrapMH.invokeExact(type);
            }
            if (type != RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_BLOCKS)) return previous;
            int pass = ((boolean) shadowMH.invokeExact()) ? 2 : 1;
            if ((furnacePasses & pass) == 0) return previous;
            var shader = RenderSystem.getShader();
            String role = pass == 2 ? "shadow_entities_cutout" : "block_entity_diffuse";
            if (!cachedPackChecked) {
                cachedPackValid = String.valueOf(packNameMH.invokeExact()).startsWith("Bliss_v2.1.2");
                cachedPackChecked = true;
            }
            if (shader == null || !role.equals(shader.getName()) || !cachedPackValid) return previous;
            ACTIVE.set(new Context(pass));
            contextHits++;
        } catch (Throwable unsupported) {
            disabledForSession = true;
        }
        return previous;
    }

    public static void leaveSegment(Object previous) {
        if (previous instanceof Context context) ACTIVE.set(context);
        else ACTIVE.remove();
    }

    private static boolean knownFormat(VertexFormat format) throws Throwable {
        if (format != entityFormatMH.invokeExact() || format.getVertexSize() != 56) return false;
        if (checkedFormat.get() == format) return true;
        String[] names = {"Position", "Color", "UV0", "UV1", "UV2", "Normal", "Padding",
                "iris_Entity", "mc_midTexCoord", "at_tangent", "Padding2"};
        int[] offsets = {0, 12, 16, 24, 28, 32, 35, 36, 42, 50, 54};
        int[] sizes = {12, 4, 8, 4, 4, 3, 1, 6, 8, 4, 2};
        VertexFormatElement.Type[] types = {VertexFormatElement.Type.FLOAT, VertexFormatElement.Type.UBYTE,
                VertexFormatElement.Type.FLOAT, VertexFormatElement.Type.SHORT, VertexFormatElement.Type.SHORT,
                VertexFormatElement.Type.BYTE, null, VertexFormatElement.Type.USHORT,
                VertexFormatElement.Type.FLOAT, VertexFormatElement.Type.BYTE, null};
        int index = 0, offset = 0;
        for (var attribute : format.getElementMapping().entrySet()) {
            var element = attribute.getValue();
            if (index == names.length || !names[index].equals(attribute.getKey())
                    || offset != offsets[index] || element.getByteSize() != sizes[index]
                    || types[index] != null && element.getType() != types[index]) return false;
            offset += sizes[index++];
        }
        if (index != names.length) return false;
        checkedFormat = new WeakReference<>(format);
        return true;
    }

    public static void upload(VertexBuffer owner, BufferBuilder.DrawState state, ByteBuffer data,
                              ByteBuffer originalData, int target, int usage) {
        uploadHookHits++;
        if (unsafeOwner.get() == owner) {
            if (repair(owner, target, data)) unsafeOwner.clear();
            return;
        }
        Context context = ACTIVE.get();
        boolean qualified = false;
        try {
            qualified = !disabledForSession && context != null && initialized
                    && target == GL15.GL_ARRAY_BUFFER && usage == GL15.GL_DYNAMIC_DRAW
                    && data == originalData && data.isDirect() && !state.indexOnly()
                    && state.mode() == VertexFormat.Mode.QUADS && knownFormat(state.format())
                    && data.remaining() > 0 && data.remaining() <= MAX_UPLOAD
                    && data.remaining() == state.vertexCount() * 56L
                    && frameBytes + data.remaining() <= MAX_FRAME;
        } catch (Throwable unsupported) {
            disabledForSession = true;
        }
        if (!qualified) {
            RenderSystem.glBufferData(target, data, usage);
            return;
        }
        qualifiedUploads++;
        frameBytes += data.remaining();
        context.pending = owner;
        context.format = state.format();
        if (pairedOwner.get() != owner || pairedFormat.get() != state.format()) {
            pairReady = false;
            pairedOwner = new WeakReference<>(owner);
            pairedFormat = new WeakReference<>(state.format());
        }
        if (!pairReady || diagnosticForceBaseline) {
            RenderSystem.glBufferData(target, data, usage);
            context.originalSucceeded = true;
            baselineUploads++;
            return;
        }

        int position = data.position(), limit = data.limit();
        boolean activeMapping = false;
        Throwable failure = null;
        long begin = diagnosticTimings ? System.nanoTime() : 0, orphan = 0, mapped = 0, copied = 0, unmapped = 0;
        try {
            GL15.glBufferData(target, (long) data.remaining(), GL15.GL_DYNAMIC_DRAW);
            if (diagnosticTimings) orphan = System.nanoTime();
            ByteBuffer destination = mapRange(target, data.remaining());
            if (diagnosticTimings) mapped = System.nanoTime();
            if (destination == null) throw new IllegalStateException("Temporary vertex map returned null");
            activeMapping = true;
            copy(data, destination);
            if (diagnosticTimings) copied = System.nanoTime();
            boolean valid = unmap(target);
            activeMapping = false;
            if (diagnosticTimings) unmapped = System.nanoTime();
            if (!valid) throw new IllegalStateException("Temporary vertex unmap returned false");
            if (data.position() != position || data.limit() != limit)
                throw new IllegalStateException("Vertex source position/limit changed");
            mappedUploads++;
            if (diagnosticTimings) {
                orphanNanos += orphan - begin;
                mapNanos += mapped - orphan;
                copyNanos += copied - mapped;
                unmapNanos += unmapped - copied;
            }
        } catch (Throwable error) {
            failure = error;
        } finally {
            if (activeMapping) {
                try { GL15.glUnmapBuffer(target); }
                catch (Throwable cleanup) {
                    if (failure == null) failure = cleanup;
                    else failure.addSuppressed(cleanup);
                }
            }
            // destination is driver-owned; it must never be passed to MemoryUtil.memFree.
        }
        if (failure != null) {
            disabledForSession = true;
            pairReady = false;
            data.limit(limit).position(position);
            if (!repair(owner, target, data)) unsafeOwner = new WeakReference<>(owner);
            System.getLogger("KnightsEdge.casting.upload").log(System.Logger.Level.WARNING,
                    "Mapped vertex upload disabled; original upload recovery attempted", failure);
        }
    }

    private static ByteBuffer mapRange(int target, int bytes) {
        return GL30.glMapBufferRange(target, 0L, bytes, GL30.GL_MAP_WRITE_BIT);
    }

    private static void copy(ByteBuffer source, ByteBuffer destination) {
        MemoryUtil.memCopy(MemoryUtil.memAddress(source), MemoryUtil.memAddress(destination), source.remaining());
    }

    private static boolean unmap(int target) { return GL15.glUnmapBuffer(target); }

    /** Runs only after a failed map, or for the single quarantined native owner. */
    private static boolean repair(VertexBuffer owner, int target, ByteBuffer source) {
        repairs++;
        try {
            if (target != GL15.GL_ARRAY_BUFFER || source.remaining() > MAX_UPLOAD
                    || GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING) != (int) vertexIdMH.invokeExact(owner))
                throw new IllegalStateException("Cannot verify recovery target");
            if (GL15.glGetBufferParameteri(target, GL15.GL_BUFFER_MAPPED) != 0) GL15.glUnmapBuffer(target);
            if (GL15.glGetBufferParameteri(target, GL15.GL_BUFFER_MAPPED) != 0)
                throw new IllegalStateException("Native vertex buffer still mapped");
            for (int i = 0; i < 16 && GL11.glGetError() != GL11.GL_NO_ERROR; i++) {}
            RenderSystem.glBufferData(target, source, GL15.GL_DYNAMIC_DRAW);
            if (GL11.glGetError() != GL11.GL_NO_ERROR || !verify(target, source))
                throw new IllegalStateException("Original vertex recovery unverified");
            return true;
        } catch (Throwable unverified) {
            repairFailures++;
            unsafeOwner = new WeakReference<>(owner);
            return false;
        }
    }

    private static boolean verify(int target, ByteBuffer source) throws Exception {
        ByteBuffer readback = MemoryUtil.memAlloc(source.remaining());
        try {
            GL15.glGetBufferSubData(target, 0L, readback);
            if (GL11.glGetError() != GL11.GL_NO_ERROR) return false;
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            hash.update(source.duplicate());
            byte[] expected = hash.digest();
            hash.update(readback);
            return MessageDigest.isEqual(expected, hash.digest());
        } finally {
            MemoryUtil.memFree(readback); // application-owned readback only
        }
    }

    public static void draw(VertexBuffer owner, int mode, int count, int type) {
        drawHookHits++;
        if (unsafeOwner.get() == owner) {
            skippedDraws++;
            return;
        }
        RenderSystem.drawElements(mode, count, type);
        Context context = ACTIVE.get();
        if (!pairReady && context != null && context.pending == owner && context.originalSucceeded) {
            try {
                if (nativeFormatMH.invokeExact(owner) == context.format) {
                    pairReady = true;
                    handshakes++;
                }
            } catch (Throwable unsupported) {
                disabledForSession = true;
            }
        }
    }

    /** Bounded, read-only counters for owned candidate QA; never a user-visible settings flow. */
    public static Map<String, Long> diagnosticSnapshot() {
        Map<String, Long> result = new LinkedHashMap<>();
        result.put("contexts", contextHits); result.put("markers", markerHits);
        result.put("uploadHooks", uploadHookHits); result.put("drawHooks", drawHookHits);
        result.put("qualified", qualifiedUploads); result.put("baseline", baselineUploads);
        result.put("mapped", mappedUploads); result.put("handshakes", handshakes);
        result.put("repairs", repairs); result.put("repairFailures", repairFailures);
        result.put("skipped", skippedDraws); result.put("disabled", disabledForSession ? 1L : 0L);
        result.put("pairReady", pairReady ? 1L : 0L);
        result.put("orphanNanos", orphanNanos); result.put("mapNanos", mapNanos);
        result.put("copyNanos", copyNanos); result.put("unmapNanos", unmapNanos);
        return result;
    }
}
