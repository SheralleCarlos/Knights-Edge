package com.sheralle.knightsedge.casting;

import com.google.gson.*;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.*;

public final class CastingRecipe implements Recipe<Container> {
    public enum Operation {
        MOLD("mold_shaping"), MELT("casting_melting"), POUR("casting_pouring");
        public final String id; Operation(String id) { this.id = id; }
    }
    public final Operation operation;
    public final Ingredient ingredient;
    public final ResourceLocation content, moldType;
    public final int temperature;
    public final int amount, resultAmount, processingTicks, coolingTicks;
    private final ResourceLocation id;
    private final ItemStack result;
    public int[] outline = new int[0];
    public CastingRecipe(ResourceLocation id, Operation op, Ingredient ingredient, ResourceLocation content, ResourceLocation mold, int temperature, ItemStack result) {
        this.id = id; operation = op; this.ingredient = ingredient; this.content = content; moldType = mold; this.temperature = temperature; this.result = result.copy();
        amount = op == Operation.POUR ? 200 : 0;
        resultAmount = op == Operation.MELT ? 100 : 0;
        processingTicks = op == Operation.MELT ? 100 : 0;
        coolingTicks = op == Operation.POUR ? 60 : 0;
    }
    public int fluxTemperature() { return CastingReservoirV009.Identity.fluxTemperature(content); }
    public ItemStack output() { ItemStack out = result.copy(); if (operation == Operation.MOLD) out.getOrCreateTag().putString("MoldType", moldType.toString()); return out; }
    public boolean matches(Container inv, Level level) { return ingredient.test(inv.getItem(0)); }
    public ItemStack assemble(Container inv, RegistryAccess access) { return output(); }
    public boolean canCraftInDimensions(int width, int height) { return true; }
    public ItemStack getResultItem(RegistryAccess access) { return output(); }
    public ResourceLocation getId() { return id; }
    public RecipeSerializer<?> getSerializer() { return CastingRegistry.SERIALIZERS.getEntries().stream().filter(r -> r.getId().getPath().equals(operation.id)).findFirst().orElseThrow().get(); }
    public RecipeType<?> getType() { return CastingRegistry.RECIPE.get(operation).get(); }
    public boolean isSpecial() { return true; }
    private static final ResourceLocation DEFAULT_MOLD_RECIPE = CastingRegistry.id("casting/mold_shaping/spearhead");

    public static List<CastingRecipe> all(Level level, Operation operation) {
        Comparator<CastingRecipe> order = Comparator.comparing(r -> r.getId().toString());
        if (operation == Operation.MOLD) {
            // Saved bench selection 0 refers to the original spearhead recipe.
            order = Comparator.comparing((CastingRecipe r) -> !r.getId().equals(DEFAULT_MOLD_RECIPE)).thenComparing(order);
        }
        return level.getRecipeManager().getAllRecipesFor(CastingRegistry.RECIPE.get(operation).get()).stream().sorted(order).toList();
    }
    public static CastingRecipe unique(Level level, Operation operation, java.util.function.Predicate<CastingRecipe> match) {
        List<CastingRecipe> found = all(level, operation).stream().filter(match).toList(); return found.size() == 1 ? found.get(0) : null;
    }
    public static final class Serializer implements RecipeSerializer<CastingRecipe> {
        private final Operation op;
        public Serializer(Operation op) { this.op = op; }
        public CastingRecipe fromJson(ResourceLocation id, JsonObject json) {
            Ingredient ingredient = json.has("ingredient") ? Ingredient.fromJson(json.get("ingredient")) : Ingredient.EMPTY;
            ResourceLocation content = json.has("content") ? new ResourceLocation(json.get("content").getAsString()) : CastingRegistry.id("none");
            ResourceLocation mold = json.has("mold_type") ? new ResourceLocation(json.get("mold_type").getAsString()) : CastingRegistry.id("none");
            int temp = op == Operation.MELT || json.has("minimum_temperature") ? integer(json.get("minimum_temperature"), "minimum_temperature", 20, op == Operation.MELT ? CastingReservoirV009.MAX_MELTING_POINT : CastingHeat.MAX_TEMPERATURE) : 20;
            fixed(json, "result_amount", op == Operation.MELT, 100);
            fixed(json, "processing_ticks", op == Operation.MELT, 100);
            fixed(json, "amount", op == Operation.POUR, 200);
            fixed(json, "cooling_ticks", op == Operation.POUR, 60);
            ItemStack result = ItemStack.EMPTY;
            if (json.has("result")) {
                if (!json.get("result").isJsonObject()) throw new JsonParseException("result must be an object");
                JsonObject resultJson = json.getAsJsonObject("result").deepCopy();
                // Vanilla count is optional, but its coercing parser must never see
                // unchecked data. Normalize only after exact numeric validation.
                int count = resultJson.has("count") ? integer(resultJson.get("count"), "result.count", 1, 1) : 1;
                resultJson.addProperty("count", count);
                result = ShapedRecipe.itemStackFromJson(resultJson);
            }
            if (op != Operation.POUR && ingredient.isEmpty()) throw new JsonParseException("Missing ingredient: " + id);
            if (op != Operation.MELT && (result.isEmpty() || result.getCount() != 1)) throw new JsonParseException("Result must be one item: " + id);
            if ((op == Operation.MOLD || op == Operation.POUR) && mold.equals(CastingRegistry.id("none"))) throw new JsonParseException("Missing mold type");
            if (op == Operation.MOLD && !result.is(CastingRegistry.MOLD.get())) throw new JsonParseException("Mold recipe must create reusable mold item");
            if (op == Operation.MELT) {
                if (temp != CastingReservoirV009.Identity.naturalTemperature(content))
                    throw new JsonParseException("Invalid approved natural melt parameters");

            }
            CastingRecipe recipe = new CastingRecipe(id, op, ingredient, content, mold, temp, result);
            if (json.has("outline_points")) {
                if (!json.get("outline_points").isJsonArray()) throw new JsonParseException("outline_points must be an array");
                JsonArray points = json.getAsJsonArray("outline_points");
                if (points.size() > 64 || points.size() % 2 != 0) throw new JsonParseException("Invalid outline");
                recipe.outline = new int[points.size()];
                for (int i = 0; i < points.size(); i++) recipe.outline[i] = integer(points.get(i), "outline_points[" + i + "]", 0, 32);
            }
            validateOutline(recipe);
            return recipe;
        }
        private static int integer(JsonElement element, String field, int minimum, int maximum) {
            if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) throw new JsonParseException(field + " must be a JSON number");
            final int value;
            try {
                // BigDecimal preserves the JSON value: no truncation, wrapping,
                // double rounding or acceptance of numeric strings/booleans.
                value = element.getAsBigDecimal().intValueExact();
            } catch (ArithmeticException | NumberFormatException failure) {
                throw new JsonParseException(field + " must be a finite exact int", failure);
            }
            if (value < minimum || value > maximum) throw new JsonParseException(field + " must be within " + minimum + ".." + maximum);
            return value;
        }
        private static void fixed(JsonObject json, String field, boolean required, int value) {
            if (required || json.has(field)) integer(json.get(field), field, value, value);
        }
        private static void validateOutline(CastingRecipe recipe) {
            if (recipe.outline.length > 64 || recipe.outline.length % 2 != 0) throw new JsonParseException("Invalid outline");
            if (recipe.operation == Operation.MOLD && recipe.outline.length < 6) throw new JsonParseException("Mold recipe requires an outline preview");
            for (int value : recipe.outline) if (value < 0 || value > 32) throw new JsonParseException("Outline outside 32-unit preview");
        }
        public CastingRecipe fromNetwork(ResourceLocation id, FriendlyByteBuf buf) {
            CastingRecipe recipe = new CastingRecipe(id, op, Ingredient.fromNetwork(buf), buf.readResourceLocation(), buf.readResourceLocation(), buf.readVarInt(), buf.readItem());
            recipe.outline = buf.readVarIntArray(64);
            if (buf.readVarInt() != recipe.amount || buf.readVarInt() != recipe.resultAmount
                || buf.readVarInt() != recipe.processingTicks || buf.readVarInt() != recipe.coolingTicks)
                throw new JsonParseException("Invalid R009 network processing parameters");
            validateOutline(recipe);
            if (recipe.temperature < 20 || recipe.temperature > (op == Operation.MELT ? CastingReservoirV009.MAX_MELTING_POINT : CastingHeat.MAX_TEMPERATURE)
                || op == Operation.MELT && recipe.temperature != CastingReservoirV009.Identity.naturalTemperature(recipe.content)
                || op != Operation.MELT && recipe.result.getCount() != 1) throw new JsonParseException("Invalid network recipe bounds");
            return recipe;
        }
        public void toNetwork(FriendlyByteBuf buf, CastingRecipe recipe) { recipe.ingredient.toNetwork(buf); buf.writeResourceLocation(recipe.content); buf.writeResourceLocation(recipe.moldType); buf.writeVarInt(recipe.temperature); buf.writeItem(recipe.result); buf.writeVarIntArray(recipe.outline); buf.writeVarInt(recipe.amount); buf.writeVarInt(recipe.resultAmount); buf.writeVarInt(recipe.processingTicks); buf.writeVarInt(recipe.coolingTicks); }
    }
}
