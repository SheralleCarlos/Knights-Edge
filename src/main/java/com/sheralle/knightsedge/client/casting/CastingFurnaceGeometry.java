package com.sheralle.knightsedge.client.casting;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.model.*;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraftforge.client.model.geometry.*;
import net.minecraftforge.client.model.pipeline.QuadBakingVertexConsumer;
import org.joml.*;
import java.io.*;
import java.util.*;
import java.util.function.Function;

/** The same native baked-quads path completes world and every vanilla item display. */
public final class CastingFurnaceGeometry implements IUnbakedGeometry<CastingFurnaceGeometry> {
    public static final ResourceLocation MESH = new ResourceLocation("knights_edge", "casting/furnace-static-mesh.json");
    private final BlockModel body;
    private final JsonArray meshes;
    private final boolean itemSpace;
    private CastingFurnaceGeometry(BlockModel body, JsonArray meshes, boolean itemSpace) { this.body = body; this.meshes = meshes; this.itemSpace = itemSpace; }
    public static final class Loader implements IGeometryLoader<CastingFurnaceGeometry> {
        public CastingFurnaceGeometry read(JsonObject json, JsonDeserializationContext context) {
            if(json.has("casting_functional_module") && json.get("casting_functional_module").getAsBoolean()){
                JsonObject placeholder=new JsonObject();placeholder.addProperty("parent","minecraft:block/stone_bricks");
                return new CastingFurnaceGeometry(context.deserialize(placeholder,BlockModel.class),new JsonArray(),true);
            }
            String space = json.get("casting_mesh_space").getAsString();
            if (!space.equals("lower") && !space.equals("item")) throw new JsonParseException("Invalid casting mesh space");
            JsonObject vanilla = json.deepCopy(); vanilla.remove("loader"); vanilla.remove("casting_mesh_space");
            BlockModel body = context.deserialize(vanilla, BlockModel.class);
            try (Reader reader = Minecraft.getInstance().getResourceManager().openAsReader(MESH)) {
                JsonObject mesh = JsonParser.parseReader(reader).getAsJsonObject();
                if (!mesh.get("schema").getAsString().equals("casting_static_mesh_v2")) throw new JsonParseException("Invalid casting mesh schema");
                JsonArray meshes = mesh.getAsJsonArray("meshes");
                if (meshes.size() != 40) throw new JsonParseException("Casting furnace requires forty sealed static meshes");
                for (JsonElement element : meshes) if (element.getAsJsonObject().getAsJsonObject("faces").size() != 6) throw new JsonParseException("Casting furnace requires 240 static quads");
                return new CastingFurnaceGeometry(body, meshes, space.equals("item"));
            } catch (IOException | IllegalStateException | NullPointerException failure) { throw new JsonParseException("Incomplete casting furnace mesh", failure); }
        }
    }
    public void resolveParents(Function<ResourceLocation, UnbakedModel> getter, IGeometryBakingContext context) { body.resolveParents(getter); }
    private static Vector3f vector(JsonArray array) {
        if (array == null || array.size() != 3) throw new JsonParseException("Invalid casting mesh vector");
        Vector3f result = new Vector3f(array.get(0).getAsFloat(), array.get(1).getAsFloat(), array.get(2).getAsFloat());
        if (!Float.isFinite(result.x) || !Float.isFinite(result.y) || !Float.isFinite(result.z)) throw new JsonParseException("Nonfinite casting mesh vector");
        return result;
    }
    public BakedModel bake(IGeometryBakingContext context, ModelBaker baker, Function<Material, TextureAtlasSprite> sprites, ModelState state, ItemOverrides overrides, ResourceLocation location) {
        ModelState effective = UnbakedGeometryHelper.composeRootTransformIntoModelState(state, context.getRootTransform());
        BakedModel base = body.bake(baker, sprites, effective, location);
        SimpleBakedModel.Builder builder = new SimpleBakedModel.Builder(context.useAmbientOcclusion(), context.useBlockLight(), context.isGui3d(), context.getTransforms(), overrides).particle(base.getParticleIcon());
        RandomSource random = RandomSource.create(0);
        for (BakedQuad quad : base.getQuads(null, null, random)) builder.addUnculledFace(quad);
        for (Direction side : Direction.values()) for (BakedQuad quad : base.getQuads(null, side, random)) builder.addCulledFace(side, quad);
        Matrix4f rotation = new Matrix4f().translation(.5F, .5F, .5F).mul(effective.getRotation().getMatrix()).translate(-.5F, -.5F, -.5F);
        Matrix3f normals = new Matrix3f(rotation).invert().transpose();
        for (JsonElement element : meshes) {
            JsonObject mesh = element.getAsJsonObject();
            // Item vertices already include the supplied half-scale/about-XZ-center matrix.
            JsonObject vertices = mesh.getAsJsonObject(itemSpace ? "item_vertices_model_units" : "vertices");
            for (var entry : mesh.getAsJsonObject("faces").entrySet()) {
                JsonObject face = entry.getValue().getAsJsonObject(); JsonArray order = face.getAsJsonArray("vertices");
                if (order.size() != 4) throw new JsonParseException("Invalid casting mesh quad");
                TextureAtlasSprite sprite = sprites.apply(new Material(TextureAtlas.LOCATION_BLOCKS, new ResourceLocation(face.get("texture").getAsString())));
                Vector3f normal = vector(face.getAsJsonArray("normal")).mul(normals).normalize();
                QuadBakingVertexConsumer out = new QuadBakingVertexConsumer(builder::addUnculledFace);
                out.setSprite(sprite); out.setDirection(Direction.getNearest(normal.x, normal.y, normal.z)); out.setShade(true); out.setHasAmbientOcclusion(context.useAmbientOcclusion());
                for (JsonElement key : order) {
                    String id = key.getAsString(); Vector3f p = vector(vertices.getAsJsonArray(id)).div(16).mulPosition(rotation);
                    Vector3f n = vector(face.getAsJsonObject("vertex_normals").getAsJsonArray(id)).mul(normals).normalize();
                    JsonArray uv = face.getAsJsonObject("uv").getAsJsonArray(id);
                    if (uv.size() != 2 || !Float.isFinite(uv.get(0).getAsFloat()) || !Float.isFinite(uv.get(1).getAsFloat())) throw new JsonParseException("Invalid casting mesh UV");
                    out.vertex(p.x, p.y, p.z).color(255, 255, 255, 255).uv(sprite.getU(uv.get(0).getAsFloat() * 16), sprite.getV(uv.get(1).getAsFloat() * 16)).overlayCoords(0, 0).uv2(0, 0).normal(n.x, n.y, n.z).endVertex();
                }
            }
        }
        return context.getRenderTypeHint() == null ? builder.build() : builder.build(context.getRenderType(context.getRenderTypeHint()));
    }
}
