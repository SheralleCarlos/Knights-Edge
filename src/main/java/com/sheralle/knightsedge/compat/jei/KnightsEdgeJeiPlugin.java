package com.sheralle.knightsedge.compat.jei;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.casting.CastingRegistry;
import com.sheralle.knightsedge.casting.CountedShapedRecipe;
import com.sheralle.knightsedge.compat.casting.CastingCompatData;
import com.sheralle.knightsedge.compat.casting.CastingCompatData.AlloyTemperingEntry;
import com.sheralle.knightsedge.compat.casting.CastingCompatData.FoundryCastingEntry;
import com.sheralle.knightsedge.compat.casting.CastingCompatData.MoldShapingEntry;
import com.sheralle.knightsedge.registry.ModItems;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.drawable.IDrawableAnimated;
import mezz.jei.api.gui.ingredient.ICraftingGridHelper;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.ingredients.subtypes.IIngredientSubtypeInterpreter;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.recipe.category.extensions.vanilla.crafting.ICraftingCategoryExtension;
import mezz.jei.api.registration.IExtraIngredientRegistration;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import mezz.jei.api.registration.ISubtypeRegistration;
import mezz.jei.api.registration.IVanillaCategoryExtensionRegistration;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Optional JEI integration for Knight's Edge casting & alloy-tempering workflow.
 * Discovered by JEI via {@link JeiPlugin} only when JEI is present at runtime.
 */
@JeiPlugin
public final class KnightsEdgeJeiPlugin implements IModPlugin {
    public static final ResourceLocation UID = new ResourceLocation(KnightsEdge.MOD_ID, "jei_plugin");
    private static volatile mezz.jei.api.runtime.IJeiRuntime runtime;

    public static mezz.jei.api.runtime.IJeiRuntime runtime() {
        return runtime;
    }

    @Override
    public void onRuntimeAvailable(mezz.jei.api.runtime.IJeiRuntime jeiRuntime) {
        runtime = jeiRuntime;
    }

    @Override
    public void onRuntimeUnavailable() {
        runtime = null;
    }

    public static final RecipeType<MoldShapingEntry> MOLD_SHAPING_TYPE =
            RecipeType.create(KnightsEdge.MOD_ID, "mold_shaping", MoldShapingEntry.class);
    public static final RecipeType<FoundryCastingEntry> FOUNDRY_CASTING_TYPE =
            RecipeType.create(KnightsEdge.MOD_ID, "foundry_casting", FoundryCastingEntry.class);
    public static final RecipeType<AlloyTemperingEntry> ALLOY_TEMPERING_TYPE =
            RecipeType.create(KnightsEdge.MOD_ID, "alloy_tempering", AlloyTemperingEntry.class);

    @Override
    public ResourceLocation getPluginUid() {
        return UID;
    }

    @Override
    public void registerItemSubtypes(ISubtypeRegistration registration) {
        IIngredientSubtypeInterpreter<ItemStack> interpreter = (ingredient, context) ->
                CastingCompatData.subtypeKey(ingredient);
        Item[] items = {
                CastingRegistry.MOLD.get(),
                CastingRegistry.HEADS.get("netherite").get(),
                CastingRegistry.GE_HEADS.get("netherite").get(),
                ModItems.NETHERITE_SPEAR.get(),
                ModItems.NETHERITE_GE.get()
        };
        for (Item item : items) {
            registration.registerSubtypeInterpreter(item, interpreter);
        }
    }

    @Override
    public void registerExtraIngredients(IExtraIngredientRegistration registration) {
        registration.addExtraItemStacks(CastingCompatData.extraVariantStacks());
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        IGuiHelper gui = registration.getJeiHelpers().getGuiHelper();
        registration.addRecipeCategories(
                new MoldShapingCategory(gui),
                new FoundryCastingCategory(gui),
                new AlloyTemperingCategory(gui)
        );
    }

    @Override
    public void registerVanillaCategoryExtensions(IVanillaCategoryExtensionRegistration registration) {
        registration.getCraftingCategory().addCategoryExtension(CountedShapedRecipe.class, CountedShapedExtension::new);
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        RecipeManager manager = mc.level.getRecipeManager();

        registration.addRecipes(MOLD_SHAPING_TYPE, CastingCompatData.buildMoldEntries(manager));
        registration.addRecipes(FOUNDRY_CASTING_TYPE, CastingCompatData.buildFoundryEntries(manager));
        registration.addRecipes(ALLOY_TEMPERING_TYPE, CastingCompatData.buildAlloyTemperingEntries());
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        registration.addRecipeCatalyst(new ItemStack(CastingRegistry.BENCH.get()), MOLD_SHAPING_TYPE);
        registration.addRecipeCatalyst(new ItemStack(CastingRegistry.HAMMER.get()), MOLD_SHAPING_TYPE);

        for (ItemStack station : CastingCompatData.foundryWorkstations()) {
            registration.addRecipeCatalyst(station, FOUNDRY_CASTING_TYPE);
        }

        registration.addRecipeCatalyst(new ItemStack(Items.SMITHING_TABLE), ALLOY_TEMPERING_TYPE);
        registration.addRecipeCatalyst(new ItemStack(Items.CRAFTING_TABLE), ALLOY_TEMPERING_TYPE);
        registration.addRecipeCatalyst(new ItemStack(CastingRegistry.HAMMER.get()), ALLOY_TEMPERING_TYPE);
    }

    private record CountedShapedExtension(CountedShapedRecipe recipe) implements ICraftingCategoryExtension {
        @Override
        public void setRecipe(IRecipeLayoutBuilder builder, ICraftingGridHelper helper, IFocusGroup focuses) {
            List<List<ItemStack>> inputs = new ArrayList<>(recipe.getIngredients().size());
            for (int slot = 0; slot < recipe.getIngredients().size(); slot++) {
                inputs.add(CastingCompatData.countedSlotStacks(recipe, slot));
            }
            helper.createAndSetInputs(builder, VanillaTypes.ITEM_STACK, inputs, getWidth(), getHeight());
            helper.createAndSetOutputs(builder, VanillaTypes.ITEM_STACK,
                    List.of(recipe.getResultItem(Minecraft.getInstance().level != null
                            ? Minecraft.getInstance().level.registryAccess() : net.minecraft.core.RegistryAccess.EMPTY)));
        }

        @Override
        public ResourceLocation getRegistryName() {
            return recipe.getId();
        }

        @Override
        public int getWidth() {
            return recipe.getRecipeWidth();
        }

        @Override
        public int getHeight() {
            return recipe.getRecipeHeight();
        }
    }

    // ==================== CATEGORY 1: STONEPLATE MOLD CARVING ====================
    private static final class MoldShapingCategory implements IRecipeCategory<MoldShapingEntry> {
        private static final int W = 166;
        private static final int H = 68;
        private final IDrawable bg;
        private final IDrawable icon;
        private final IDrawable slotBg;
        private final IDrawableAnimated arrow;

        MoldShapingCategory(IGuiHelper gui) {
            this.bg = gui.createBlankDrawable(W, H);
            this.icon = gui.createDrawableItemStack(new ItemStack(CastingRegistry.BENCH.get()));
            this.slotBg = gui.getSlotDrawable();
            this.arrow = gui.createAnimatedRecipeArrow(40);
        }

        @Override public RecipeType<MoldShapingEntry> getRecipeType() { return MOLD_SHAPING_TYPE; }
        @Override public Component getTitle() { return Component.translatable("compat.knights_edge.category.mold_shaping"); }
        @Override public IDrawable getBackground() { return bg; }
        @Override public int getWidth() { return W; }
        @Override public int getHeight() { return H; }
        @Override public IDrawable getIcon() { return icon; }
        @Override public ResourceLocation getRegistryName(MoldShapingEntry recipe) { return recipe.id(); }

        @Override
        public void setRecipe(IRecipeLayoutBuilder builder, MoldShapingEntry entry, IFocusGroup focuses) {
            builder.addSlot(RecipeIngredientRole.INPUT, 10, 20)
                    .setBackground(slotBg, -1, -1)
                    .addIngredients(entry.basePlate());

            builder.addSlot(RecipeIngredientRole.CATALYST, 36, 20)
                    .setBackground(slotBg, -1, -1)
                    .addItemStack(entry.hammerTool())
                    .addTooltipCallback((view, tooltip) ->
                            tooltip.add(Component.translatable("compat.knights_edge.mold.hammer_tip", entry.hammerHits())
                                    .withStyle(ChatFormatting.GOLD)));

            builder.addSlot(RecipeIngredientRole.OUTPUT, 138, 20)
                    .setBackground(slotBg, -1, -1)
                    .addItemStack(entry.moldOutput());
        }

        @Override
        public void draw(MoldShapingEntry entry, IRecipeSlotsView view, GuiGraphics g, double mouseX, double mouseY) {
            Font font = Minecraft.getInstance().font;
            // Warm bronze top badge
            g.fill(0, 0, W, 13, 0x268C5314);
            g.drawString(font, Component.translatable("compat.knights_edge.mold.step_header"), 4, 3, 0xFF6B3E10, false);

            // '+' sign between Deepslate & Forge Hammer
            g.drawString(font, "+", 28, 24, 0xFF554433, false);

            // Carved stoneplate outline preview card
            CastingCompatData.drawMoldOutlineCard(g, entry.outlinePoints(), 62, 16, 36, 0xFFE5A438);

            // Animated arrow into output Mold
            arrow.draw(g, 105, 21);

            // Bottom instruction strip
            Component hint = Component.translatable("compat.knights_edge.mold.hits_label", entry.hammerHits());
            g.drawString(font, hint, 6, H - 11, 0xFF4A3A28, false);
        }
    }

    // ==================== CATEGORY 2: FOUNDRY SMELTING & POURING ====================
    private static final class FoundryCastingCategory implements IRecipeCategory<FoundryCastingEntry> {
        private static final int W = 196;
        private static final int H = 90;
        private final IDrawable bg;
        private final IDrawable icon;
        private final IDrawable slotBg;
        private final IDrawableAnimated arrow;
        private final IDrawableAnimated flame;

        FoundryCastingCategory(IGuiHelper gui) {
            this.bg = gui.createBlankDrawable(W, H);
            this.icon = gui.createDrawableItemStack(new ItemStack(CastingRegistry.FUEL_PORT.get()));
            this.slotBg = gui.getSlotDrawable();
            this.arrow = gui.createAnimatedRecipeArrow(50);
            this.flame = gui.createAnimatedRecipeFlame(60);
        }

        @Override public RecipeType<FoundryCastingEntry> getRecipeType() { return FOUNDRY_CASTING_TYPE; }
        @Override public Component getTitle() { return Component.translatable("compat.knights_edge.category.foundry_casting"); }
        @Override public IDrawable getBackground() { return bg; }
        @Override public int getWidth() { return W; }
        @Override public int getHeight() { return H; }
        @Override public IDrawable getIcon() { return icon; }
        @Override public ResourceLocation getRegistryName(FoundryCastingEntry recipe) { return recipe.id(); }

        @Override
        public void setRecipe(IRecipeLayoutBuilder builder, FoundryCastingEntry entry, IFocusGroup focuses) {
            // Raw material (e.g. 2x Iron Ingot -> 200 mB molten metal)
            builder.addSlot(RecipeIngredientRole.INPUT, 8, 18)
                    .setBackground(slotBg, -1, -1)
                    .addItemStacks(entry.scaledRawStacks());

            // Casting Flux (required for Diamond/Netherite, optional 50% melt-temp discount for lower tiers)
            ItemStack fluxStack = new ItemStack(CastingRegistry.FLUX.get(), entry.rawCount());
            RecipeIngredientRole fluxRole = entry.fluxRequired() ? RecipeIngredientRole.INPUT : RecipeIngredientRole.CATALYST;
            builder.addSlot(fluxRole, 30, 18)
                    .setBackground(slotBg, -1, -1)
                    .addItemStack(fluxStack)
                    .addTooltipCallback((view, tooltip) -> tooltip.add(
                            Component.translatable(entry.fluxRequired()
                                    ? "compat.knights_edge.foundry.flux_required_tip"
                                    : "compat.knights_edge.foundry.flux_optional_tip", entry.fluxTempC())
                                    .withStyle(entry.fluxRequired() ? ChatFormatting.GOLD : ChatFormatting.AQUA)));

            builder.addSlot(RecipeIngredientRole.CATALYST, 102, 18)
                    .setBackground(slotBg, -1, -1)
                    .addItemStack(entry.moldCatalyst())
                    .addTooltipCallback((view, tooltip) -> tooltip.add(
                            Component.translatable("compat.knights_edge.foundry.mold_reusable_tip")
                                    .withStyle(ChatFormatting.GREEN)));

            // Output Cast Weapon Head
            builder.addSlot(RecipeIngredientRole.OUTPUT, 162, 18)
                    .setBackground(slotBg, -1, -1)
                    .addItemStack(entry.result());
        }

        @Override
        public void draw(FoundryCastingEntry entry, IRecipeSlotsView view, GuiGraphics g, double mouseX, double mouseY) {
            Font font = Minecraft.getInstance().font;
            int liquidCol = CastingCompatData.moltenColor(entry.contentId());

            // Header bar with stage labels: ① 炉膛熔炼  →  ② 铸台浇注
            g.fill(0, 0, W, 13, entry.alloyReinforced() ? 0x33A85A14 : 0x268C5314);
            g.drawString(font, Component.translatable("compat.knights_edge.foundry.stage_smelt"), 4, 3, 0xFF7A3E0A, false);
            g.drawString(font, Component.translatable("compat.knights_edge.foundry.stage_pour"), 100, 3, 0xFF285F4B, false);

            // Animated furnace flame + molten liquid transfer bar between Smelt & Casting Table
            flame.draw(g, 60, 19);
            g.fill(54, 37, 94, 41, 0xFF2B231D);
            g.fill(55, 38, 93, 40, liquidCol);
            CastingCompatData.drawRightArrow(g, 80, 23, 16, liquidCol);

            // Animated pouring/cooling arrow from Mold -> Output Weapon Head
            arrow.draw(g, 128, 19);

            // Divider hairline
            g.fill(4, 44, W - 4, 45, 0x448C6A3C);

            // Readout lines: Melt Temp (+ Flux), Volume & Cooling, Furnace/Bellows note
            int tempColor = entry.fluxRequired() ? 0xFFA42E1B : 0xFF7D4812;
            g.drawString(font, CastingCompatData.temperatureLine(entry), 6, 48, tempColor, false);
            g.drawString(font, CastingCompatData.volumeCoolLine(entry), 6, 60, 0xFF3A3530, false);
            g.drawString(font, Component.translatable("compat.knights_edge.foundry.bellows_note"), 6, 72, 0xFF5D5042, false);
        }
    }

    // ==================== CATEGORY 3: ALLOY TEMPERING & REINFORCEMENT ====================
    private static final class AlloyTemperingCategory implements IRecipeCategory<AlloyTemperingEntry> {
        private static final int W = 186;
        private static final int H = 64;
        private final IDrawable bg;
        private final IDrawable icon;
        private final IDrawable slotBg;
        private final IDrawableAnimated arrow;

        AlloyTemperingCategory(IGuiHelper gui) {
            this.bg = gui.createBlankDrawable(W, H);
            this.icon = gui.createDrawableItemStack(CastingCompatData.moldStack(CastingRegistry.id("spearhead"), true));
            this.slotBg = gui.getSlotDrawable();
            this.arrow = gui.createAnimatedRecipeArrow(40);
        }

        @Override public RecipeType<AlloyTemperingEntry> getRecipeType() { return ALLOY_TEMPERING_TYPE; }
        @Override public Component getTitle() { return Component.translatable("compat.knights_edge.category.alloy_tempering"); }
        @Override public IDrawable getBackground() { return bg; }
        @Override public int getWidth() { return W; }
        @Override public int getHeight() { return H; }
        @Override public IDrawable getIcon() { return icon; }
        @Override public ResourceLocation getRegistryName(AlloyTemperingEntry recipe) { return recipe.id(); }

        @Override
        public void setRecipe(IRecipeLayoutBuilder builder, AlloyTemperingEntry entry, IFocusGroup focuses) {
            builder.addSlot(RecipeIngredientRole.INPUT, 10, 22)
                    .setBackground(slotBg, -1, -1)
                    .addItemStack(entry.slotA());

            builder.addSlot(RecipeIngredientRole.INPUT, 34, 22)
                    .setBackground(slotBg, -1, -1)
                    .addItemStack(entry.slotB());

            if (!entry.slotC().isEmpty()) {
                builder.addSlot(entry.slotCCatalyst() ? RecipeIngredientRole.CATALYST : RecipeIngredientRole.INPUT, 58, 22)
                        .setBackground(slotBg, -1, -1)
                        .addItemStack(entry.slotC());
            }

            builder.addSlot(RecipeIngredientRole.CATALYST, 94, 22)
                    .setBackground(slotBg, -1, -1)
                    .addItemStack(entry.workstation());

            builder.addSlot(RecipeIngredientRole.OUTPUT, 154, 22)
                    .setBackground(slotBg, -1, -1)
                    .addItemStack(entry.result());
        }

        @Override
        public void draw(AlloyTemperingEntry entry, IRecipeSlotsView view, GuiGraphics g, double mouseX, double mouseY) {
            Font font = Minecraft.getInstance().font;
            g.fill(0, 0, W, 13, 0x30A66316);
            g.drawString(font, Component.translatable(entry.kindKey()), 4, 3, 0xFF7B430C, false);
            arrow.draw(g, 121, 23);
            g.drawString(font, Component.translatable("compat.knights_edge.alloy.bonus_note"), 6, H - 12, 0xFF5D462B, false);
        }
    }
}
