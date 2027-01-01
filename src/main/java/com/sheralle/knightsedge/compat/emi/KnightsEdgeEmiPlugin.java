package com.sheralle.knightsedge.compat.emi;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.casting.CastingRegistry;
import com.sheralle.knightsedge.casting.CountedShapedRecipe;
import com.sheralle.knightsedge.compat.casting.CastingCompatData;
import com.sheralle.knightsedge.compat.casting.CastingCompatData.AlloyTemperingEntry;
import com.sheralle.knightsedge.compat.casting.CastingCompatData.FoundryCastingEntry;
import com.sheralle.knightsedge.compat.casting.CastingCompatData.MoldShapingEntry;
import com.sheralle.knightsedge.registry.ModItems;
import dev.emi.emi.api.EmiEntrypoint;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.recipe.BasicEmiRecipe;
import dev.emi.emi.api.recipe.EmiCraftingRecipe;
import dev.emi.emi.api.recipe.EmiRecipeCategory;
import dev.emi.emi.api.render.EmiRenderable;
import dev.emi.emi.api.render.EmiTexture;
import dev.emi.emi.api.stack.Comparison;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.widget.WidgetHolder;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Optional EMI integration for Knight's Edge casting & alloy-tempering workflow.
 * Supports EMI's full Recipe Tree so players can trace forged weapons from raw ingots & deepslate
 * through stoneplate mold carving, foundry smelting/pouring, and final weapon assembly.
 */
@EmiEntrypoint
public final class KnightsEdgeEmiPlugin implements EmiPlugin {
    public static final EmiRecipeCategory MOLD_SHAPING_CATEGORY = new NamedCategory(
            CastingCompatData.MOLD_SHAPING_ID,
            EmiStack.of(CastingRegistry.BENCH.get()),
            "compat.knights_edge.category.mold_shaping");

    public static final EmiRecipeCategory FOUNDRY_CASTING_CATEGORY = new NamedCategory(
            CastingCompatData.FOUNDRY_CASTING_ID,
            EmiStack.of(CastingRegistry.FUEL_PORT.get()),
            "compat.knights_edge.category.foundry_casting");

    public static final EmiRecipeCategory ALLOY_TEMPERING_CATEGORY = new NamedCategory(
            CastingCompatData.ALLOY_TEMPERING_ID,
            EmiStack.of(CastingCompatData.moldStack(CastingRegistry.id("spearhead"), true)),
            "compat.knights_edge.category.alloy_tempering");

    @Override
    public void register(EmiRegistry registry) {
        // Distinguish molds & alloy-reinforced variants by NBT so EMI's Recipe Tree resolves them cleanly
        Comparison nbtCmp = Comparison.compareNbt();
        Item[] nbtItems = {
                CastingRegistry.MOLD.get(),
                CastingRegistry.HEADS.get("netherite").get(),
                CastingRegistry.GE_HEADS.get("netherite").get(),
                ModItems.NETHERITE_SPEAR.get(),
                ModItems.NETHERITE_GE.get()
        };
        for (Item item : nbtItems) {
            registry.setDefaultComparison(item, nbtCmp);
        }
        for (ItemStack extra : CastingCompatData.extraVariantStacks()) {
            registry.addEmiStack(EmiStack.of(extra));
        }

        // Categories & Workstations
        registry.addCategory(MOLD_SHAPING_CATEGORY);
        registry.addWorkstation(MOLD_SHAPING_CATEGORY, EmiStack.of(CastingRegistry.BENCH.get()));
        registry.addWorkstation(MOLD_SHAPING_CATEGORY, EmiStack.of(CastingRegistry.HAMMER.get()));

        registry.addCategory(FOUNDRY_CASTING_CATEGORY);
        for (ItemStack station : CastingCompatData.foundryWorkstations()) {
            registry.addWorkstation(FOUNDRY_CASTING_CATEGORY, EmiStack.of(station));
        }

        registry.addCategory(ALLOY_TEMPERING_CATEGORY);
        registry.addWorkstation(ALLOY_TEMPERING_CATEGORY, EmiStack.of(Items.SMITHING_TABLE));
        registry.addWorkstation(ALLOY_TEMPERING_CATEGORY, EmiStack.of(Items.CRAFTING_TABLE));
        registry.addWorkstation(ALLOY_TEMPERING_CATEGORY, EmiStack.of(CastingRegistry.HAMMER.get()));

        RecipeManager manager = registry.getRecipeManager();
        for (MoldShapingEntry entry : CastingCompatData.buildMoldEntries(manager)) {
            registry.addRecipe(new MoldShapingEmiRecipe(entry));
        }
        for (FoundryCastingEntry entry : CastingCompatData.buildFoundryEntries(manager)) {
            registry.addRecipe(new FoundryCastingEmiRecipe(entry));
        }
        for (AlloyTemperingEntry entry : CastingCompatData.buildAlloyTemperingEntries()) {
            registry.addRecipe(new AlloyTemperingEmiRecipe(entry));
        }

        // Replace auto-imported CountedShapedRecipe entries with exact counted slot stacks
        RegistryAccess access = Minecraft.getInstance().level != null
                ? Minecraft.getInstance().level.registryAccess() : RegistryAccess.EMPTY;
        for (CountedShapedRecipe csr : CastingCompatData.collectCountedShapedRecipes(manager)) {
            registry.removeRecipes(csr.getId());
            List<EmiIngredient> grid = new ArrayList<>(9);
            for (int y = 0; y < 3; y++) {
                for (int x = 0; x < 3; x++) {
                    if (x < csr.getRecipeWidth() && y < csr.getRecipeHeight()) {
                        int slot = x + y * csr.getRecipeWidth();
                        int req = csr.requiredCount(slot);
                        grid.add(req > 0 ? EmiIngredient.of(csr.getIngredients().get(slot), req) : EmiStack.EMPTY);
                    } else {
                        grid.add(EmiStack.EMPTY);
                    }
                }
            }
            ResourceLocation emiId = new ResourceLocation(KnightsEdge.MOD_ID, "/counted/" + csr.getId().getPath());
            registry.addRecipe(new EmiCraftingRecipe(grid, EmiStack.of(csr.getResultItem(access)), emiId, false));
        }
    }

    private static final class NamedCategory extends EmiRecipeCategory {
        private final String titleKey;

        NamedCategory(ResourceLocation id, EmiRenderable icon, String titleKey) {
            super(id, icon);
            this.titleKey = titleKey;
        }

        @Override
        public Component getName() {
            return Component.translatable(titleKey);
        }
    }

    private static final class MoldShapingEmiRecipe extends BasicEmiRecipe {
        private final MoldShapingEntry entry;

        MoldShapingEmiRecipe(MoldShapingEntry entry) {
            super(MOLD_SHAPING_CATEGORY,
                    new ResourceLocation(KnightsEdge.MOD_ID, "/mold/" + entry.id().getPath()),
                    166, 68);
            this.entry = entry;
            this.inputs.add(EmiIngredient.of(entry.basePlate()));
            this.catalysts.add(EmiStack.of(entry.hammerTool()));
            this.outputs.add(EmiStack.of(entry.moldOutput()));
        }

        @Override
        public void addWidgets(WidgetHolder widgets) {
            widgets.addDrawable(0, 0, getDisplayWidth(), getDisplayHeight(), (g, mx, my, delta) -> {
                g.fill(0, 0, getDisplayWidth(), 13, 0x268C5314);
                CastingCompatData.drawMoldOutlineCard(g, entry.outlinePoints(), 62, 16, 36, 0xFFE5A438);
            });
            widgets.addText(Component.translatable("compat.knights_edge.mold.step_header"), 4, 3, 0xFF6B3E10, false);
            widgets.addSlot(inputs.get(0), 10, 20);
            widgets.addText(Component.literal("+"), 29, 25, 0xFF554433, false);
            widgets.addSlot(catalysts.get(0), 36, 20)
                    .catalyst(true)
                    .appendTooltip(Component.translatable("compat.knights_edge.mold.hammer_tip", entry.hammerHits())
                            .withStyle(ChatFormatting.GOLD));
            widgets.addFillingArrow(104, 21, 2000);
            widgets.addSlot(outputs.get(0), 138, 20).recipeContext(this);
            widgets.addText(Component.translatable("compat.knights_edge.mold.hits_label", entry.hammerHits()),
                    6, getDisplayHeight() - 11, 0xFF4A3A28, false);
        }
    }

    private static final class FoundryCastingEmiRecipe extends BasicEmiRecipe {
        private final FoundryCastingEntry entry;
        private final EmiIngredient fluxIngredient;

        FoundryCastingEmiRecipe(FoundryCastingEntry entry) {
            super(FOUNDRY_CASTING_CATEGORY,
                    new ResourceLocation(KnightsEdge.MOD_ID, "/foundry/" + entry.id().getPath()),
                    196, 90);
            this.entry = entry;
            this.inputs.add(EmiIngredient.of(entry.rawIngredient(), entry.rawCount()));
            this.fluxIngredient = EmiStack.of(CastingRegistry.FLUX.get(), entry.rawCount());
            if (entry.fluxRequired()) {
                this.inputs.add(this.fluxIngredient);
            } else {
                this.catalysts.add(this.fluxIngredient);
            }
            this.catalysts.add(EmiStack.of(entry.moldCatalyst()));
            this.outputs.add(EmiStack.of(entry.result()));
        }

        @Override
        public void addWidgets(WidgetHolder widgets) {
            int liquidCol = CastingCompatData.moltenColor(entry.contentId());
            widgets.addDrawable(0, 0, getDisplayWidth(), getDisplayHeight(), (g, mx, my, delta) -> {
                g.fill(0, 0, getDisplayWidth(), 13, entry.alloyReinforced() ? 0x33A85A14 : 0x268C5314);
                g.fill(54, 37, 94, 41, 0xFF2B231D);
                g.fill(55, 38, 93, 40, liquidCol);
                CastingCompatData.drawRightArrow(g, 80, 23, 16, liquidCol);
                g.fill(4, 44, getDisplayWidth() - 4, 45, 0x448C6A3C);
            });

            widgets.addText(Component.translatable("compat.knights_edge.foundry.stage_smelt"), 4, 3, 0xFF7A3E0A, false);
            widgets.addText(Component.translatable("compat.knights_edge.foundry.stage_pour"), 100, 3, 0xFF285F4B, false);

            widgets.addSlot(inputs.get(0), 8, 18);
            widgets.addSlot(fluxIngredient, 30, 18)
                    .catalyst(!entry.fluxRequired())
                    .appendTooltip(Component.translatable(entry.fluxRequired()
                            ? "compat.knights_edge.foundry.flux_required_tip"
                            : "compat.knights_edge.foundry.flux_optional_tip", entry.fluxTempC())
                            .withStyle(entry.fluxRequired() ? ChatFormatting.GOLD : ChatFormatting.AQUA));

            widgets.addAnimatedTexture(EmiTexture.FULL_FLAME, 59, 19, 3000, false, true, true);
            widgets.addSlot(EmiStack.of(entry.moldCatalyst()), 102, 18)
                    .catalyst(true)
                    .appendTooltip(Component.translatable("compat.knights_edge.foundry.mold_reusable_tip")
                            .withStyle(ChatFormatting.GREEN));
            widgets.addFillingArrow(128, 19, 3000);
            widgets.addSlot(outputs.get(0), 162, 18).recipeContext(this);

            int tempColor = entry.fluxRequired() ? 0xFFA42E1B : 0xFF7D4812;
            widgets.addText(CastingCompatData.temperatureLine(entry), 6, 48, tempColor, false);
            widgets.addText(CastingCompatData.volumeCoolLine(entry), 6, 60, 0xFF3A3530, false);
            widgets.addText(Component.translatable("compat.knights_edge.foundry.bellows_note"), 6, 72, 0xFF5D5042, false);
        }
    }

    private static final class AlloyTemperingEmiRecipe extends BasicEmiRecipe {
        private final AlloyTemperingEntry entry;

        AlloyTemperingEmiRecipe(AlloyTemperingEntry entry) {
            super(ALLOY_TEMPERING_CATEGORY,
                    new ResourceLocation(KnightsEdge.MOD_ID, "/alloy/" + entry.id().getPath()),
                    186, 64);
            this.entry = entry;
            this.inputs.add(EmiStack.of(entry.slotA()));
            this.inputs.add(EmiStack.of(entry.slotB()));
            if (!entry.slotC().isEmpty()) {
                if (entry.slotCCatalyst()) this.catalysts.add(EmiStack.of(entry.slotC()));
                else this.inputs.add(EmiStack.of(entry.slotC()));
            }
            this.catalysts.add(EmiStack.of(entry.workstation()));
            this.outputs.add(EmiStack.of(entry.result()));
        }

        @Override
        public void addWidgets(WidgetHolder widgets) {
            widgets.addDrawable(0, 0, getDisplayWidth(), getDisplayHeight(), (g, mx, my, delta) ->
                    g.fill(0, 0, getDisplayWidth(), 13, 0x30A66316));
            widgets.addText(Component.translatable(entry.kindKey()), 4, 3, 0xFF7B430C, false);
            widgets.addSlot(EmiStack.of(entry.slotA()), 10, 22);
            widgets.addSlot(EmiStack.of(entry.slotB()), 34, 22);
            if (!entry.slotC().isEmpty()) {
                widgets.addSlot(EmiStack.of(entry.slotC()), 58, 22).catalyst(entry.slotCCatalyst());
            }
            widgets.addSlot(EmiStack.of(entry.workstation()), 94, 22).catalyst(true);
            widgets.addFillingArrow(121, 23, 2000);
            widgets.addSlot(outputs.get(0), 154, 22).recipeContext(this);
            widgets.addText(Component.translatable("compat.knights_edge.alloy.bonus_note"),
                    6, getDisplayHeight() - 12, 0xFF5D462B, false);
        }
    }
}
