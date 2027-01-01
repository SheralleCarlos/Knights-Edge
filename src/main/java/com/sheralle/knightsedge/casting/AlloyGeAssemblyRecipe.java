package com.sheralle.knightsedge.casting;

import com.sheralle.knightsedge.registry.ModItems;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

/** Preserves an alloy marker when a netherite Ge blade is assembled with its shaft. */
public final class AlloyGeAssemblyRecipe extends CustomRecipe {
    public AlloyGeAssemblyRecipe(ResourceLocation id, CraftingBookCategory category) {
        super(id, category);
    }

    private static ItemStack head(CraftingContainer inventory) {
        ItemStack head = ItemStack.EMPTY;
        boolean shaft = false;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack input = inventory.getItem(slot);
            if (input.isEmpty()) continue;
            if (input.is(CastingRegistry.GE_HEADS.get("netherite").get()) && head.isEmpty()) head = input;
            else if (input.is(ModItems.NETHERITE_SPEAR_SHAFT.get()) && !shaft) shaft = true;
            else return ItemStack.EMPTY;
        }
        return shaft ? head : ItemStack.EMPTY;
    }

    @Override
    public NonNullList<Ingredient> getIngredients() {
        return NonNullList.of(Ingredient.EMPTY,
                Ingredient.of(CastingRegistry.GE_HEADS.get("netherite").get()),
                Ingredient.of(ModItems.NETHERITE_SPEAR_SHAFT.get()));
    }

    @Override
    public boolean isSpecial() {
        return false;
    }

    @Override
    public boolean matches(CraftingContainer inventory, Level level) {
        return !head(inventory).isEmpty();
    }

    @Override
    public ItemStack assemble(CraftingContainer inventory, RegistryAccess access) {
        ItemStack head = head(inventory);
        if (head.isEmpty()) return ItemStack.EMPTY;
        ItemStack output = new ItemStack(ModItems.NETHERITE_GE.get());
        if (head.hasTag()) output.setTag(head.getTag().copy());
        return output;
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width > 0 && height > 0 && (long) width * height >= 2;
    }

    @Override
    public ItemStack getResultItem(RegistryAccess access) {
        return new ItemStack(ModItems.NETHERITE_GE.get());
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return CastingRegistry.ALLOY_GE_ASSEMBLY.get();
    }
}
