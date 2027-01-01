package com.sheralle.knightsedge.casting;

import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.crafting.IShapedRecipe;

import java.util.HashMap;
import java.util.Map;

/**
 * A shaped crafting recipe whose symbols may require more than one item in each occupied slot.
 * The shape and horizontal mirroring rules intentionally match vanilla shaped recipes.
 */
public final class CountedShapedRecipe implements CraftingRecipe, IShapedRecipe<CraftingContainer> {
    static final int MAX_REQUIRED_COUNT = 64;

    private final ResourceLocation id;
    private final String group;
    private final CraftingBookCategory category;
    private final int width;
    private final int height;
    private final NonNullList<Ingredient> ingredients;
    private final int[] requiredCounts;
    private final ItemStack result;
    private final boolean showNotification;

    CountedShapedRecipe(ResourceLocation id, String group, CraftingBookCategory category,
                        int width, int height, NonNullList<Ingredient> ingredients,
                        int[] requiredCounts, ItemStack result, boolean showNotification) {
        if (width < 1 || width > 3 || height < 1 || height > 3 || ingredients.size() != width * height) {
            throw new IllegalArgumentException("Counted shaped recipe dimensions must be within a 3x3 grid");
        }
        if (requiredCounts.length != ingredients.size()) {
            throw new IllegalArgumentException("Required counts must align with every recipe slot");
        }
        for (int slot = 0; slot < requiredCounts.length; slot++) {
            int count = requiredCounts[slot];
            if (ingredients.get(slot).isEmpty()) {
                if (count != 0) throw new IllegalArgumentException("Empty recipe slots cannot require items");
            } else if (count < 1 || count > MAX_REQUIRED_COUNT) {
                throw new IllegalArgumentException("Required item count must be between 1 and " + MAX_REQUIRED_COUNT);
            }
        }
        this.id = id;
        this.group = group;
        this.category = category;
        this.width = width;
        this.height = height;
        this.ingredients = ingredients;
        this.requiredCounts = requiredCounts.clone();
        this.result = result;
        this.showNotification = showNotification;
    }

    @Override
    public boolean matches(CraftingContainer inventory, Level level) {
        return findMatch(inventory) != null;
    }

    private Match findMatch(CraftingContainer inventory) {
        if (inventory.getWidth() < width || inventory.getHeight() < height) return null;
        for (int offsetX = 0; offsetX <= inventory.getWidth() - width; offsetX++) {
            for (int offsetY = 0; offsetY <= inventory.getHeight() - height; offsetY++) {
                if (matchesAt(inventory, offsetX, offsetY, false)) return new Match(offsetX, offsetY, false);
                if (matchesAt(inventory, offsetX, offsetY, true)) return new Match(offsetX, offsetY, true);
            }
        }
        return null;
    }

    private boolean matchesAt(CraftingContainer inventory, int offsetX, int offsetY, boolean mirrored) {
        for (int x = 0; x < inventory.getWidth(); x++) {
            for (int y = 0; y < inventory.getHeight(); y++) {
                int recipeX = x - offsetX;
                int recipeY = y - offsetY;
                Ingredient ingredient = Ingredient.EMPTY;
                int required = 0;
                if (recipeX >= 0 && recipeY >= 0 && recipeX < width && recipeY < height) {
                    int ingredientX = mirrored ? width - recipeX - 1 : recipeX;
                    int recipeSlot = ingredientX + recipeY * width;
                    ingredient = ingredients.get(recipeSlot);
                    required = requiredCounts[recipeSlot];
                }
                ItemStack stack = inventory.getItem(x + y * inventory.getWidth());
                if (ingredient.isEmpty()) {
                    if (!stack.isEmpty()) return false;
                } else if (!ingredient.test(stack) || stack.getCount() < required) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * ResultSlot always removes one item from every occupied crafting slot. Remove only each
     * slot's additional requirement here, then return one container item per consumed input.
     */
    @Override
    public NonNullList<ItemStack> getRemainingItems(CraftingContainer inventory) {
        Match match = findMatch(inventory);
        NonNullList<ItemStack> remaining = NonNullList.withSize(inventory.getContainerSize(), ItemStack.EMPTY);
        if (match == null) return remaining;

        for (int recipeY = 0; recipeY < height; recipeY++) {
            for (int recipeX = 0; recipeX < width; recipeX++) {
                int ingredientX = match.mirrored ? width - recipeX - 1 : recipeX;
                int recipeSlot = ingredientX + recipeY * width;
                int required = requiredCounts[recipeSlot];
                if (required == 0) continue;

                int inventorySlot = match.offsetX + recipeX
                        + (match.offsetY + recipeY) * inventory.getWidth();
                ItemStack original = inventory.getItem(inventorySlot).copy();
                ItemStack containers = ItemStack.EMPTY;
                for (int consumed = 0; consumed < required; consumed++) {
                    ItemStack next = net.minecraftforge.common.ForgeHooks.getCraftingRemainingItem(original.copyWithCount(1));
                    if (next.isEmpty()) continue;
                    if (containers.isEmpty()) containers = next.copy();
                    else if (ItemStack.isSameItemSameTags(containers, next)) containers.grow(next.getCount());
                    else throw new IllegalStateException("A counted recipe slot produced incompatible remaining items");
                }
                remaining.set(inventorySlot, containers);
                if (required > 1) inventory.removeItem(inventorySlot, required - 1);
            }
        }
        return remaining;
    }

    @Override
    public ItemStack assemble(CraftingContainer inventory, RegistryAccess access) {
        return result.copy();
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width >= this.width && height >= this.height;
    }

    @Override
    public ItemStack getResultItem(RegistryAccess access) {
        return result;
    }

    @Override
    public NonNullList<Ingredient> getIngredients() {
        return ingredients;
    }

    @Override
    public ResourceLocation getId() {
        return id;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return CastingRegistry.COUNTED_SHAPED.get();
    }

    @Override
    public String getGroup() {
        return group;
    }

    @Override
    public CraftingBookCategory category() {
        return category;
    }

    @Override
    public boolean showNotification() {
        return showNotification;
    }

    @Override
    public int getRecipeWidth() {
        return width;
    }

    @Override
    public int getRecipeHeight() {
        return height;
    }

    public int requiredCount(int recipeSlot) {
        return requiredCounts[recipeSlot];
    }

    private record Match(int offsetX, int offsetY, boolean mirrored) {}

    public static final class Serializer implements RecipeSerializer<CountedShapedRecipe> {
        @Override
        public CountedShapedRecipe fromJson(ResourceLocation id, JsonObject json) {
            ShapedRecipe shaped = RecipeSerializer.SHAPED_RECIPE.fromJson(id, json);
            JsonObject countJson = GsonHelper.getAsJsonObject(json, "required_counts", new JsonObject());
            JsonObject keyJson = GsonHelper.getAsJsonObject(json, "key");
            Map<Character, Integer> symbolCounts = new HashMap<>();
            for (String symbolText : countJson.keySet()) {
                if (symbolText.length() != 1 || symbolText.charAt(0) == ' ') {
                    throw new JsonSyntaxException("Required count keys must be one non-space character");
                }
                if (!keyJson.has(symbolText)) {
                    throw new JsonSyntaxException("Required count key '" + symbolText + "' is not defined in key");
                }
                int count = GsonHelper.convertToInt(countJson.get(symbolText), "required_counts." + symbolText);
                if (count < 1 || count > MAX_REQUIRED_COUNT) {
                    throw new JsonSyntaxException("Required count for '" + symbolText + "' must be between 1 and " + MAX_REQUIRED_COUNT);
                }
                symbolCounts.put(symbolText.charAt(0), count);
            }

            String[] pattern = shrinkPattern(GsonHelper.getAsJsonArray(json, "pattern").asList().stream()
                    .map(element -> GsonHelper.convertToString(element, "pattern row"))
                    .toArray(String[]::new));
            if (pattern.length != shaped.getHeight() || pattern[0].length() != shaped.getWidth()) {
                throw new JsonSyntaxException("Counted shaped pattern does not align with parsed recipe dimensions");
            }
            int[] requiredCounts = new int[shaped.getIngredients().size()];
            for (int y = 0; y < pattern.length; y++) {
                for (int x = 0; x < pattern[y].length(); x++) {
                    char symbol = pattern[y].charAt(x);
                    requiredCounts[x + y * shaped.getWidth()] = symbol == ' ' ? 0 : symbolCounts.getOrDefault(symbol, 1);
                }
            }
            return new CountedShapedRecipe(id, shaped.getGroup(), shaped.category(),
                    shaped.getWidth(), shaped.getHeight(), shaped.getIngredients(), requiredCounts,
                    shaped.getResultItem(RegistryAccess.EMPTY).copy(), shaped.showNotification());
        }

        @Override
        public CountedShapedRecipe fromNetwork(ResourceLocation id, FriendlyByteBuf buffer) {
            int width = bounded(buffer.readVarInt(), 1, 3, "width");
            int height = bounded(buffer.readVarInt(), 1, 3, "height");
            String group = buffer.readUtf(32767);
            CraftingBookCategory category = buffer.readEnum(CraftingBookCategory.class);
            boolean showNotification = buffer.readBoolean();
            NonNullList<Ingredient> ingredients = NonNullList.withSize(width * height, Ingredient.EMPTY);
            int[] requiredCounts = new int[ingredients.size()];
            for (int slot = 0; slot < ingredients.size(); slot++) {
                ingredients.set(slot, Ingredient.fromNetwork(buffer));
                int count = buffer.readVarInt();
                requiredCounts[slot] = ingredients.get(slot).isEmpty()
                        ? bounded(count, 0, 0, "empty-slot count")
                        : bounded(count, 1, MAX_REQUIRED_COUNT, "required count");
            }
            ItemStack result = buffer.readItem();
            return new CountedShapedRecipe(id, group, category, width, height, ingredients,
                    requiredCounts, result, showNotification);
        }

        @Override
        public void toNetwork(FriendlyByteBuf buffer, CountedShapedRecipe recipe) {
            buffer.writeVarInt(recipe.width);
            buffer.writeVarInt(recipe.height);
            buffer.writeUtf(recipe.group);
            buffer.writeEnum(recipe.category);
            buffer.writeBoolean(recipe.showNotification);
            for (int slot = 0; slot < recipe.ingredients.size(); slot++) {
                recipe.ingredients.get(slot).toNetwork(buffer);
                buffer.writeVarInt(recipe.requiredCounts[slot]);
            }
            buffer.writeItem(recipe.result);
        }

        private static int bounded(int value, int minimum, int maximum, String field) {
            if (value < minimum || value > maximum) {
                throw new IllegalArgumentException(field + " must be between " + minimum + " and " + maximum);
            }
            return value;
        }

        private static String[] shrinkPattern(String[] pattern) {
            int top = 0;
            int bottom = pattern.length - 1;
            while (top <= bottom && pattern[top].trim().isEmpty()) top++;
            while (bottom >= top && pattern[bottom].trim().isEmpty()) bottom--;
            if (top > bottom) return new String[0];

            int left = Integer.MAX_VALUE;
            int right = -1;
            for (int row = top; row <= bottom; row++) {
                int rowLeft = firstNonSpace(pattern[row]);
                if (rowLeft < 0) continue;
                left = Math.min(left, rowLeft);
                right = Math.max(right, lastNonSpace(pattern[row]));
            }
            String[] shrunk = new String[bottom - top + 1];
            for (int row = top; row <= bottom; row++) {
                shrunk[row - top] = pattern[row].substring(left, right + 1);
            }
            return shrunk;
        }

        private static int firstNonSpace(String row) {
            for (int index = 0; index < row.length(); index++) if (row.charAt(index) != ' ') return index;
            return -1;
        }

        private static int lastNonSpace(String row) {
            for (int index = row.length() - 1; index >= 0; index--) if (row.charAt(index) != ' ') return index;
            return -1;
        }
    }
}
