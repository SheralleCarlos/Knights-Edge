package com.sheralle.knightsedge.client.casting;

import com.google.gson.*;
import com.mojang.blaze3d.vertex.*;
import com.sheralle.knightsedge.casting.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.*;
import net.minecraft.util.RandomSource;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraftforge.client.model.data.ModelData;
import org.joml.Vector3f;
import java.io.*;
import java.util.*;

/** Geometry is candidate-authored; every material face comes from the live input model/atlas. */
public final class CastingInputGeometry extends SimplePreparableReloadListener<JsonObject> {
    private static final ResourceLocation RESOURCE = new ResourceLocation("knights_edge", "casting/mineral-input-mesh.json");
    private static volatile JsonObject geometry;
    private static final Set<String> reported = new HashSet<>();
    private record Face(BakedQuad quad, RenderType renderType, int color, int light) {}
    protected JsonObject prepare(ResourceManager resources, ProfilerFiller profiler) {
        try (Reader reader = resources.openAsReader(RESOURCE)) {
            JsonObject result = JsonParser.parseReader(reader).getAsJsonObject();
            if (!result.get("schema").getAsString().equals("casting_closed_input_display_v3") || result.getAsJsonArray("minerals").size() != 15) throw new JsonParseException("Incomplete casting input geometry");
            return result;
        } catch (IOException failure) { throw new JsonParseException("Missing casting input geometry", failure); }
    }
    protected void apply(JsonObject result, ResourceManager resources, ProfilerFiller profiler) { geometry = result; reported.clear(); }
    private static void unavailable(ItemStack stack, String reason) {
        String key = stack.getItem() + ":" + reason;
        if (reported.size() < 128 && reported.add(key)) com.mojang.logging.LogUtils.getLogger().warn("Casting input display unavailable for {}: {}", stack, reason);
    }
    private static <T extends Comparable<T>> BlockState property(BlockState state, Property<T> property, String value) {
        return property.getValue(value).map(v -> state.setValue(property, v)).orElse(state);
    }
    private static BlockState state(ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem block)) return null;
        BlockState state = block.getBlock().defaultBlockState();
        if (stack.hasTag()) {
            var properties = stack.getTag().getCompound("BlockStateTag");
            for (String key : properties.getAllKeys()) {
                Property<?> property = block.getBlock().getStateDefinition().getProperty(key);
                if (property != null) state = property(state, property, properties.getString(key));
            }
        }
        return state;
    }
    private static Map<Direction, List<Face>> faces(CastingMachineEntity machine, ItemStack stack, int light) {
        Minecraft mc = Minecraft.getInstance(); BlockState state = state(stack);
        BakedModel model = state == null ? mc.getItemRenderer().getModel(stack, machine.getLevel(), null, 0) : mc.getBlockRenderer().getBlockModel(state);
        if (model.isCustomRenderer()) { unavailable(stack, "custom renderer has no native face extraction"); return Map.of(); }
        Map<Direction, LinkedHashMap<String, Face>> selected = new EnumMap<>(Direction.class);
        if (state == null) {
            for (BakedModel pass : model.getRenderPasses(stack, false)) for (RenderType type : pass.getRenderTypes(stack, false)) collect(selected, pass, null, ModelData.EMPTY, type, stack, machine, light);
        } else {
            // No placed instance of the input exists here; block entity ModelData cannot be invented.
            for (RenderType type : model.getRenderTypes(state, RandomSource.create(0), ModelData.EMPTY)) collect(selected, model, state, ModelData.EMPTY, type, stack, machine, light);
        }
        Map<Direction, List<Face>> result = new EnumMap<>(Direction.class);
        selected.forEach((side, layers) -> result.put(side, List.copyOf(layers.values())));
        if (result.isEmpty()) unavailable(stack, "empty native baked model");
        return result;
    }
    private static void collect(Map<Direction, LinkedHashMap<String, Face>> selected, BakedModel model, BlockState state, ModelData data, RenderType type, ItemStack stack, CastingMachineEntity machine, int light) {
        Minecraft mc = Minecraft.getInstance();
        for (int direction = -1; direction < 6; direction++) {
            Direction side = direction < 0 ? null : Direction.from3DDataValue(direction);
            for (BakedQuad quad : model.getQuads(state, side, RandomSource.create(0), data, state == null ? null : type)) {
                if (quad.getVertices().length != 32) { unavailable(stack, "nonstandard quad vertex layout"); continue; }
                int tint = quad.isTinted() ? state == null ? mc.getItemColors().getColor(stack, quad.getTintIndex()) : mc.getBlockColors().getColor(state, machine.getLevel(), machine.getBlockPos(), quad.getTintIndex()) : 0xffffff;
                if (tint == -1) tint = 0xffffff;
                int packed = quad.getVertices()[3];
                tint = multiply(tint, (packed & 255) << 16 | (packed >> 8 & 255) << 8 | (packed >> 16 & 255));
                int emitting = light;
                for (int i = 0; i < 4; i++) {
                    int vertexLight = quad.getVertices()[i * 8 + 6];
                    emitting = Math.max(emitting & 65535, vertexLight & 65535) | Math.max(emitting >>> 16, vertexLight >>> 16) << 16;
                }
                RenderType actual = state == null ? type : type == RenderType.translucent() ? RenderType.entityTranslucent(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS) : RenderType.entityCutoutNoCull(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS);
                String key = quad.getSprite().contents().name() + ":" + quad.getTintIndex() + ":" + actual;
                var layers = selected.computeIfAbsent(quad.getDirection(), d -> new LinkedHashMap<>());
                Face previous = layers.get(key);
                // Partial/model-internal quads must not replicate one volume-owning chunk.
                if (previous == null || area(quad) > area(previous.quad())) layers.put(key, new Face(quad, actual, tint, emitting));
            }
        }
    }
    private static int multiply(int a, int b) { return ((a >> 16 & 255) * (b >> 16 & 255) / 255) << 16 | ((a >> 8 & 255) * (b >> 8 & 255) / 255) << 8 | (a & 255) * (b & 255) / 255; }
    private static float component(BakedQuad quad, int vertex, int axis) { return Float.intBitsToFloat(quad.getVertices()[vertex * 8 + axis]); }
    private static double area(BakedQuad quad) {
        Vector3f a = new Vector3f(component(quad,1,0),component(quad,1,1),component(quad,1,2)).sub(component(quad,0,0),component(quad,0,1),component(quad,0,2));
        Vector3f b = new Vector3f(component(quad,3,0),component(quad,3,1),component(quad,3,2)).sub(component(quad,0,0),component(quad,0,1),component(quad,0,2));
        return a.cross(b).length();
    }
    private static float[] uv(BakedQuad quad, double u, double v, boolean block) {
        if (!block) return new float[]{quad.getSprite().getU(u * 16), quad.getSprite().getV(v * 16)};
        int ua = quad.getDirection().getAxis() == Direction.Axis.X ? 2 : 0;
        int va = quad.getDirection().getAxis() == Direction.Axis.Y ? 2 : 1;
        float minU = Float.POSITIVE_INFINITY, maxU = Float.NEGATIVE_INFINITY, minV = minU, maxV = maxU;
        for (int i = 0; i < 4; i++) { minU = Math.min(minU, component(quad,i,ua)); maxU = Math.max(maxU, component(quad,i,ua)); minV = Math.min(minV, component(quad,i,va)); maxV = Math.max(maxV, component(quad,i,va)); }
        float outU = 0, outV = 0;
        for (int i = 0; i < 4; i++) {
            double x = (component(quad,i,ua) - minU) / Math.max(1e-8, maxU - minU), y = (component(quad,i,va) - minV) / Math.max(1e-8, maxV - minV);
            double weight = (x > .5 ? u : 1-u) * (y > .5 ? v : 1-v);
            outU += component(quad,i,4) * weight; outV += component(quad,i,5) * weight;
        }
        return new float[]{outU, outV};
    }
    static void render(CastingMachineEntity machine, CastingVisualState state, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        boolean processing=state.phase()==CastingVisualState.Phase.MELTING || state.phase()==CastingVisualState.Phase.PAUSED || state.progress()>0;
        double heightScale=CastingFlowGeometry.batchVolume()/CastingFlowGeometry.BATCH_VOLUME;
        pose.pushPose();pose.translate(0,17.2*(1-heightScale)/16,0);pose.scale(1,(float)heightScale,1);
        renderInternal(machine,state,pose,buffers,light,overlay,processing?CastingFlowGeometry.batchVolume()*state.progress()/100/26.22/heightScale:0);pose.popPose();
    }
    static void renderBound(CastingMachineEntity machine,CastingVisualState state,PoseStack pose,MultiBufferSource buffers,int light,int overlay,double bottom,double area,double volume){
        double scale=Math.cbrt(volume/CastingFlowGeometry.BATCH_VOLUME);
        double pool=state.progress()*volume/100/area;
        pose.pushPose();pose.translate((8-8*scale)/16,(bottom-17.2*scale)/16,(8-9.5*scale)/16);pose.scale((float)scale,(float)scale,(float)scale);
        renderInternal(machine,state,pose,buffers,light,overlay,pool/scale);pose.popPose();
    }
    private static void renderInternal(CastingMachineEntity machine,CastingVisualState state,PoseStack pose,MultiBufferSource buffers,int light,int overlay,double pool){
        JsonObject data = geometry;
        ItemStack stack = ItemStack.of(state.inputStack());
        if (data == null || stack.isEmpty() || state.amount() > 0 || state.phase() == CastingVisualState.Phase.TRANSFER || CastingFlowGeometry.transferAcknowledged(machine)) return;
        boolean processing = state.phase() == CastingVisualState.Phase.MELTING || state.phase() == CastingVisualState.Phase.PAUSED || state.progress() > 0;
        double p = processing ? state.progress() / 100.0 : 0;
        JsonObject mineral = data.getAsJsonArray("minerals").get(state.material() == 1 ? 3 : state.material() == 2 ? 14 : state.material() - 3).getAsJsonObject();
        Map<Direction, List<Face>> materials = faces(machine, stack, light);
        if (materials.isEmpty()) return;
        if (mineral.has("pieces")) {
            for (JsonElement element : mineral.getAsJsonArray("pieces")) {
                JsonObject piece = element.getAsJsonObject();
                double yaw = Math.toRadians(piece.get("yaw_degrees").getAsDouble());
                double[] position = vector(piece.getAsJsonArray("position"));
                JsonArray points = piece.getAsJsonArray("vertices");
                double[][] transformed = new double[points.size()][];
                for (int i = 0; i < points.size(); i++) {
                    double[] v = vector(points.get(i).getAsJsonArray());
                    transformed[i] = new double[]{8 + position[0] + v[0]*Math.cos(yaw) + v[2]*Math.sin(yaw),17.2 + (v[1]+position[1])*(1-p)+pool,9.5+position[2]-v[0]*Math.sin(yaw)+v[2]*Math.cos(yaw)};
                }
                draw(piece, transformed, materials, true, pose, buffers, overlay, stack);
            }
        } else {
            double thickness = mineral.get("thickness").getAsDouble();
            for (JsonElement slot : mineral.getAsJsonArray("slots")) {
                double[] position = vector(slot.getAsJsonArray());
                JsonArray points = mineral.getAsJsonArray("vertices"); double[][] transformed = new double[points.size()][];
                for (int i = 0; i < points.size(); i++) {
                    double[] v = vector(points.get(i).getAsJsonArray());
                    transformed[i] = new double[]{v[0]+position[0],17.2+(v[1]*thickness+position[1]-17.2)*(1-p)+pool,v[2]+position[2]};
                }
                draw(mineral, transformed, materials, false, pose, buffers, overlay, stack);
            }
        }
    }
    private static double[] vector(JsonArray a) { return new double[]{a.get(0).getAsDouble(),a.get(1).getAsDouble(),a.get(2).getAsDouble()}; }
    private static void draw(JsonObject mesh, double[][] points, Map<Direction, List<Face>> materials, boolean block, PoseStack pose, MultiBufferSource buffers, int overlay, ItemStack stack) {
        JsonArray indices = mesh.getAsJsonArray("indices"), tex = mesh.getAsJsonArray("uv");
        for (int i = 0; i < indices.size(); i += 3) {
            int[] triangle = {indices.get(i).getAsInt(),indices.get(i+1).getAsInt(),indices.get(i+2).getAsInt()};
            Vector3f normal = new Vector3f((float)(points[triangle[1]][0]-points[triangle[0]][0]),(float)(points[triangle[1]][1]-points[triangle[0]][1]),(float)(points[triangle[1]][2]-points[triangle[0]][2]));
            normal.cross(new Vector3f((float)(points[triangle[2]][0]-points[triangle[0]][0]),(float)(points[triangle[2]][1]-points[triangle[0]][1]),(float)(points[triangle[2]][2]-points[triangle[0]][2])));
            if (normal.lengthSquared() < 1e-15F) continue;
            normal.normalize();
            Direction source = block ? Direction.byName(mesh.getAsJsonArray("triangle_source_faces").get(i/3).getAsString()) : Direction.getNearest(normal.x, normal.y, normal.z);
            List<Face> layers = materials.get(source);
            if (!block && (layers == null || layers.isEmpty())) layers = materials.get(Direction.SOUTH);
            if (layers == null || layers.isEmpty()) { unavailable(stack, "missing native " + source + " face"); continue; }
            // Normalize after the inverse-transpose pose transform, not before a nonuniform scale.
            Vector3f submittedNormal=pose.last().normal().transform(new Vector3f(normal));
            if(!Float.isFinite(submittedNormal.x) || !Float.isFinite(submittedNormal.y) || !Float.isFinite(submittedNormal.z) || submittedNormal.lengthSquared()<1e-15F)continue;
            submittedNormal.normalize();
            for (Face material : layers) {
                VertexConsumer out = buffers.getBuffer(material.renderType());
                // Native QUADS: triangle repeats its last vertex. Exactly four normals/four vertices.
                for (int corner : new int[]{0,1,2,2}) {
                    int index = triangle[corner]; double[] vertex = points[index]; JsonArray rawUV = tex.get(index).getAsJsonArray();
                    float[] uv = uv(material.quad(),rawUV.get(0).getAsDouble(),rawUV.get(1).getAsDouble(),block);
                    int color = material.color();
                    out.vertex(pose.last().pose(),(float)vertex[0]/16,(float)vertex[1]/16,(float)vertex[2]/16).color(color>>16&255,color>>8&255,color&255,255).uv(uv[0],uv[1]).overlayCoords(overlay).uv2(material.light()).normal(submittedNormal.x,submittedNormal.y,submittedNormal.z).endVertex();
                }
            }
        }
    }
}
