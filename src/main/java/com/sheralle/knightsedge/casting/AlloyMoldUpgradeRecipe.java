package com.sheralle.knightsedge.casting;

import com.google.gson.JsonObject;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.level.Level;

/** Vanilla smithing menu owns taking the result and consuming exactly one template and one mold (no ingot). */
public final class AlloyMoldUpgradeRecipe implements SmithingRecipe {
    private final ResourceLocation id;

    public AlloyMoldUpgradeRecipe(ResourceLocation id) { this.id = id; }

    @Override
    public boolean isTemplateIngredient(ItemStack stack) {
        return stack.is(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE);
    }

    @Override
    public boolean isBaseIngredient(ItemStack stack) {
        ResourceLocation moldType = CastingMoldItem.type(stack);
        return stack.getCount() == 1
                && (CastingRegistry.id("spearhead").equals(moldType)
                || CastingRegistry.id("gehead").equals(moldType))
                && !AlloyReinforcement.hasFlag(stack);
    }

    @Override
    public boolean isAdditionIngredient(ItemStack stack) { return false; }

    @Override
    public boolean matches(Container inventory, Level level) {
        return inventory.getContainerSize() == 3
                && isTemplateIngredient(inventory.getItem(0))
                && isBaseIngredient(inventory.getItem(1))
                && inventory.getItem(2).isEmpty();
    }

    @Override
    public ItemStack assemble(Container inventory, RegistryAccess access) {
        if (!matches(inventory, null)) return ItemStack.EMPTY;
        ItemStack output = inventory.getItem(1).copyWithCount(1);
        output.getOrCreateTag().putBoolean(AlloyReinforcement.FLAG, true);
        return output;
    }

    @Override
    public ItemStack getResultItem(RegistryAccess access) {
        ItemStack output = new ItemStack(CastingRegistry.MOLD.get());
        output.getOrCreateTag().putString("MoldType", CastingRegistry.id("spearhead").toString());
        output.getOrCreateTag().putBoolean(AlloyReinforcement.FLAG, true);
        return output;
    }

    @Override
    public ResourceLocation getId() { return id; }

    @Override
    public RecipeSerializer<?> getSerializer() { return CastingRegistry.ALLOY_MOLD_UPGRADE.get(); }

    public static final class Serializer implements RecipeSerializer<AlloyMoldUpgradeRecipe> {
        @Override
        public AlloyMoldUpgradeRecipe fromJson(ResourceLocation id, JsonObject json) {
            return new AlloyMoldUpgradeRecipe(id);
        }
        @Override
        public AlloyMoldUpgradeRecipe fromNetwork(ResourceLocation id, FriendlyByteBuf buffer) {
            return new AlloyMoldUpgradeRecipe(id);
        }
        @Override
        public void toNetwork(FriendlyByteBuf buffer, AlloyMoldUpgradeRecipe recipe) {}
    }
}
