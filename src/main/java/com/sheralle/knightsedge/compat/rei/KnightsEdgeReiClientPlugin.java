package com.sheralle.knightsedge.compat.rei;

import com.sheralle.knightsedge.casting.CastingRegistry;
import com.sheralle.knightsedge.casting.CountedShapedRecipe;
import com.sheralle.knightsedge.compat.casting.CastingCompatData;
import com.sheralle.knightsedge.compat.casting.CastingCompatData.AlloyTemperingEntry;
import com.sheralle.knightsedge.compat.casting.CastingCompatData.FoundryCastingEntry;
import com.sheralle.knightsedge.compat.casting.CastingCompatData.MoldShapingEntry;
import me.shedaniel.math.Point;
import me.shedaniel.math.Rectangle;
import me.shedaniel.rei.api.client.gui.Renderer;
import me.shedaniel.rei.api.client.gui.widgets.Widget;
import me.shedaniel.rei.api.client.gui.widgets.Widgets;
import me.shedaniel.rei.api.client.plugins.REIClientPlugin;
import me.shedaniel.rei.api.client.registry.category.CategoryRegistry;
import me.shedaniel.rei.api.client.registry.display.DisplayCategory;
import me.shedaniel.rei.api.client.registry.display.DisplayRegistry;
import me.shedaniel.rei.api.client.registry.entry.EntryRegistry;
import me.shedaniel.rei.api.common.category.CategoryIdentifier;
import me.shedaniel.rei.api.common.display.basic.BasicDisplay;
import me.shedaniel.rei.api.common.entry.EntryIngredient;
import me.shedaniel.rei.api.common.util.EntryIngredients;
import me.shedaniel.rei.api.common.util.EntryStacks;
import me.shedaniel.rei.forge.REIPluginClient;
import me.shedaniel.rei.plugin.common.displays.crafting.DefaultCustomShapedDisplay;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Optional REI (Roughly Enough Items) integration for Knight's Edge casting & alloy-tempering workflow.
 * Discovered via {@link REIPluginClient} only when REI is present at runtime.
 */
@REIPluginClient
public final class KnightsEdgeReiClientPlugin implements REIClientPlugin {
    public static final CategoryIdentifier<MoldShapingDisplay> MOLD_SHAPING_CAT =
            CategoryIdentifier.of(CastingCompatData.MOLD_SHAPING_ID);
    public static final CategoryIdentifier<FoundryCastingDisplay> FOUNDRY_CASTING_CAT =
            CategoryIdentifier.of(CastingCompatData.FOUNDRY_CASTING_ID);
    public static final CategoryIdentifier<AlloyTemperingDisplay> ALLOY_TEMPERING_CAT =
            CategoryIdentifier.of(CastingCompatData.ALLOY_TEMPERING_ID);

    @Override
    public void registerEntries(EntryRegistry registry) {
        for (ItemStack extra : CastingCompatData.extraVariantStacks()) {
            registry.addEntry(EntryStacks.of(extra));
        }
    }

    @Override
    public void registerCategories(CategoryRegistry registry) {
        registry.add(new MoldShapingCategory());
        registry.addWorkstations(MOLD_SHAPING_CAT,
                EntryStacks.of(CastingRegistry.BENCH.get()),
                EntryStacks.of(CastingRegistry.HAMMER.get()));

        registry.add(new FoundryCastingCategory());
        for (ItemStack station : CastingCompatData.foundryWorkstations()) {
            registry.addWorkstations(FOUNDRY_CASTING_CAT, EntryStacks.of(station));
        }

        registry.add(new AlloyTemperingCategory());
        registry.addWorkstations(ALLOY_TEMPERING_CAT,
                EntryStacks.of(Items.SMITHING_TABLE),
                EntryStacks.of(Items.CRAFTING_TABLE),
                EntryStacks.of(CastingRegistry.HAMMER.get()));
    }

    @Override
    public void registerDisplays(DisplayRegistry registry) {
        RecipeManager manager = registry.getRecipeManager();
        for (MoldShapingEntry entry : CastingCompatData.buildMoldEntries(manager)) {
            registry.add(new MoldShapingDisplay(entry));
        }
        for (FoundryCastingEntry entry : CastingCompatData.buildFoundryEntries(manager)) {
            registry.add(new FoundryCastingDisplay(entry));
        }
        for (AlloyTemperingEntry entry : CastingCompatData.buildAlloyTemperingEntries()) {
            registry.add(new AlloyTemperingDisplay(entry));
        }

        // Accurate counted slot stacks for CountedShapedRecipe furnace machine blocks
        RegistryAccess access = Minecraft.getInstance().level != null
                ? Minecraft.getInstance().level.registryAccess() : RegistryAccess.EMPTY;
        registry.registerFiller(CountedShapedRecipe.class, csr -> {
            List<EntryIngredient> inputs = new ArrayList<>(csr.getIngredients().size());
            for (int slot = 0; slot < csr.getIngredients().size(); slot++) {
                List<ItemStack> counted = CastingCompatData.countedSlotStacks(csr, slot);
                inputs.add(counted.isEmpty() ? EntryIngredient.empty() : EntryIngredients.ofItemStacks(counted));
            }
            return new DefaultCustomShapedDisplay(csr, inputs,
                    List.of(EntryIngredients.of(csr.getResultItem(access))),
                    csr.getRecipeWidth(), csr.getRecipeHeight());
        });
    }

    // ==================== DISPLAYS ====================
    public static final class MoldShapingDisplay extends BasicDisplay {
        final MoldShapingEntry entry;

        MoldShapingDisplay(MoldShapingEntry entry) {
            super(List.of(
                            EntryIngredients.ofIngredient(entry.basePlate()),
                            EntryIngredients.of(entry.hammerTool())),
                    List.of(EntryIngredients.of(entry.moldOutput())),
                    Optional.of(entry.id()));
            this.entry = entry;
        }

        @Override
        public CategoryIdentifier<?> getCategoryIdentifier() {
            return MOLD_SHAPING_CAT;
        }
    }

    public static final class FoundryCastingDisplay extends BasicDisplay {
        final FoundryCastingEntry entry;
        final EntryIngredient rawEntries;
        final EntryIngredient fluxEntries;
        final EntryIngredient moldEntries;

        FoundryCastingDisplay(FoundryCastingEntry entry) {
            super(buildInputs(entry),
                    List.of(EntryIngredients.of(entry.result())),
                    Optional.of(entry.id()));
            this.entry = entry;
            this.rawEntries = EntryIngredients.ofItemStacks(entry.scaledRawStacks());
            this.fluxEntries = EntryIngredients.of(new ItemStack(CastingRegistry.FLUX.get(), entry.rawCount()));
            this.moldEntries = EntryIngredients.of(entry.moldCatalyst());
        }

        private static List<EntryIngredient> buildInputs(FoundryCastingEntry entry) {
            return List.of(
                    EntryIngredients.ofItemStacks(entry.scaledRawStacks()),
                    EntryIngredients.of(new ItemStack(CastingRegistry.FLUX.get(), entry.rawCount())),
                    EntryIngredients.of(entry.moldCatalyst())
            );
        }

        @Override
        public CategoryIdentifier<?> getCategoryIdentifier() {
            return FOUNDRY_CASTING_CAT;
        }
    }

    public static final class AlloyTemperingDisplay extends BasicDisplay {
        final AlloyTemperingEntry entry;

        AlloyTemperingDisplay(AlloyTemperingEntry entry) {
            super(buildInputs(entry),
                    List.of(EntryIngredients.of(entry.result())),
                    Optional.of(entry.id()));
            this.entry = entry;
        }

        private static List<EntryIngredient> buildInputs(AlloyTemperingEntry entry) {
            List<EntryIngredient> list = new ArrayList<>();
            list.add(EntryIngredients.of(entry.slotA()));
            list.add(EntryIngredients.of(entry.slotB()));
            if (!entry.slotC().isEmpty()) {
                list.add(EntryIngredients.of(entry.slotC()));
            }
            return list;
        }

        @Override
        public CategoryIdentifier<?> getCategoryIdentifier() {
            return ALLOY_TEMPERING_CAT;
        }
    }

    // ==================== CATEGORIES ====================
    private static final class MoldShapingCategory implements DisplayCategory<MoldShapingDisplay> {
        @Override public CategoryIdentifier<? extends MoldShapingDisplay> getCategoryIdentifier() { return MOLD_SHAPING_CAT; }
        @Override public Component getTitle() { return Component.translatable("compat.knights_edge.category.mold_shaping"); }
        @Override public Renderer getIcon() { return EntryStacks.of(CastingRegistry.BENCH.get()); }
        @Override public int getDisplayWidth(MoldShapingDisplay d) { return 174; }
        @Override public int getDisplayHeight() { return 74; }

        @Override
        public List<Widget> setupDisplay(MoldShapingDisplay display, Rectangle bounds) {
            MoldShapingEntry entry = display.entry;
            int x = bounds.x + 4;
            int y = bounds.y + 4;
            List<Widget> widgets = new ArrayList<>();
            widgets.add(Widgets.createRecipeBase(bounds));
            widgets.add(Widgets.createDrawableWidget((g, mx, my, delta) -> {
                g.fill(x, y, x + 166, y + 13, 0x268C5314);
                CastingCompatData.drawMoldOutlineCard(g, entry.outlinePoints(), x + 62, y + 16, 36, 0xFFE5A438);
            }));
            widgets.add(Widgets.createLabel(new Point(x + 4, y + 3),
                    Component.translatable("compat.knights_edge.mold.step_header")).leftAligned().noShadow().color(0xFF6B3E10));

            widgets.add(Widgets.createSlot(new Point(x + 10, y + 20))
                    .entries(display.getInputEntries().get(0)).markInput());
            widgets.add(Widgets.createLabel(new Point(x + 31, y + 24), Component.literal("+")).noShadow().color(0xFF554433));
            widgets.add(Widgets.withTooltip(
                    Widgets.createSlot(new Point(x + 37, y + 20)).entries(display.getInputEntries().get(1)).markInput(),
                    Component.translatable("compat.knights_edge.mold.hammer_tip", entry.hammerHits()).withStyle(ChatFormatting.GOLD)));

            widgets.add(Widgets.createArrow(new Point(x + 104, y + 20)).animationDurationMS(2000));
            widgets.add(Widgets.createResultSlotBackground(new Point(x + 140, y + 20)));
            widgets.add(Widgets.createSlot(new Point(x + 140, y + 20))
                    .entries(display.getOutputEntries().get(0)).disableBackground().markOutput());

            widgets.add(Widgets.createLabel(new Point(x + 6, y + 56),
                    Component.translatable("compat.knights_edge.mold.hits_label", entry.hammerHits()))
                    .leftAligned().noShadow().color(0xFF4A3A28));
            return widgets;
        }
    }

    private static final class FoundryCastingCategory implements DisplayCategory<FoundryCastingDisplay> {
        @Override public CategoryIdentifier<? extends FoundryCastingDisplay> getCategoryIdentifier() { return FOUNDRY_CASTING_CAT; }
        @Override public Component getTitle() { return Component.translatable("compat.knights_edge.category.foundry_casting"); }
        @Override public Renderer getIcon() { return EntryStacks.of(CastingRegistry.FUEL_PORT.get()); }
        @Override public int getDisplayWidth(FoundryCastingDisplay d) { return 204; }
        @Override public int getDisplayHeight() { return 96; }

        @Override
        public List<Widget> setupDisplay(FoundryCastingDisplay display, Rectangle bounds) {
            FoundryCastingEntry entry = display.entry;
            int x = bounds.x + 4;
            int y = bounds.y + 4;
            int liquidCol = CastingCompatData.moltenColor(entry.contentId());

            List<Widget> widgets = new ArrayList<>();
            widgets.add(Widgets.createRecipeBase(bounds));
            widgets.add(Widgets.createDrawableWidget((g, mx, my, delta) -> {
                g.fill(x, y, x + 196, y + 13, entry.alloyReinforced() ? 0x33A85A14 : 0x268C5314);
                g.fill(x + 54, y + 37, x + 94, y + 41, 0xFF2B231D);
                g.fill(x + 55, y + 38, x + 93, y + 40, liquidCol);
                CastingCompatData.drawRightArrow(g, x + 80, y + 23, 16, liquidCol);
                g.fill(x + 4, y + 44, x + 192, y + 45, 0x448C6A3C);
            }));

            widgets.add(Widgets.createLabel(new Point(x + 4, y + 3),
                    Component.translatable("compat.knights_edge.foundry.stage_smelt")).leftAligned().noShadow().color(0xFF7A3E0A));
            widgets.add(Widgets.createLabel(new Point(x + 100, y + 3),
                    Component.translatable("compat.knights_edge.foundry.stage_pour")).leftAligned().noShadow().color(0xFF285F4B));

            widgets.add(Widgets.createSlot(new Point(x + 8, y + 18)).entries(display.rawEntries).markInput());
            widgets.add(Widgets.withTooltip(
                    Widgets.createSlot(new Point(x + 30, y + 18)).entries(display.fluxEntries).markInput(),
                    Component.translatable(entry.fluxRequired()
                            ? "compat.knights_edge.foundry.flux_required_tip"
                            : "compat.knights_edge.foundry.flux_optional_tip", entry.fluxTempC())
                            .withStyle(entry.fluxRequired() ? ChatFormatting.GOLD : ChatFormatting.AQUA)));

            widgets.add(Widgets.createBurningFire(new Point(x + 59, y + 19)).animationDurationMS(3000));
            widgets.add(Widgets.withTooltip(
                    Widgets.createSlot(new Point(x + 102, y + 18)).entries(display.moldEntries).markInput(),
                    Component.translatable("compat.knights_edge.foundry.mold_reusable_tip").withStyle(ChatFormatting.GREEN)));

            widgets.add(Widgets.createArrow(new Point(x + 128, y + 19)).animationDurationMS(3000));
            widgets.add(Widgets.createResultSlotBackground(new Point(x + 164, y + 18)));
            widgets.add(Widgets.createSlot(new Point(x + 164, y + 18))
                    .entries(display.getOutputEntries().get(0)).disableBackground().markOutput());

            int tempColor = entry.fluxRequired() ? 0xFFA42E1B : 0xFF7D4812;
            widgets.add(Widgets.createLabel(new Point(x + 6, y + 48), CastingCompatData.temperatureLine(entry))
                    .leftAligned().noShadow().color(tempColor));
            widgets.add(Widgets.createLabel(new Point(x + 6, y + 60), CastingCompatData.volumeCoolLine(entry))
                    .leftAligned().noShadow().color(0xFF3A3530));
            widgets.add(Widgets.createLabel(new Point(x + 6, y + 72),
                    Component.translatable("compat.knights_edge.foundry.bellows_note"))
                    .leftAligned().noShadow().color(0xFF5D5042));
            return widgets;
        }
    }

    private static final class AlloyTemperingCategory implements DisplayCategory<AlloyTemperingDisplay> {
        @Override public CategoryIdentifier<? extends AlloyTemperingDisplay> getCategoryIdentifier() { return ALLOY_TEMPERING_CAT; }
        @Override public Component getTitle() { return Component.translatable("compat.knights_edge.category.alloy_tempering"); }
        @Override public Renderer getIcon() { return EntryStacks.of(CastingCompatData.moldStack(CastingRegistry.id("spearhead"), true)); }
        @Override public int getDisplayWidth(AlloyTemperingDisplay d) { return 194; }
        @Override public int getDisplayHeight() { return 70; }

        @Override
        public List<Widget> setupDisplay(AlloyTemperingDisplay display, Rectangle bounds) {
            AlloyTemperingEntry entry = display.entry;
            int x = bounds.x + 4;
            int y = bounds.y + 4;
            List<Widget> widgets = new ArrayList<>();
            widgets.add(Widgets.createRecipeBase(bounds));
            widgets.add(Widgets.createDrawableWidget((g, mx, my, delta) ->
                    g.fill(x, y, x + 186, y + 13, 0x30A66316)));
            widgets.add(Widgets.createLabel(new Point(x + 4, y + 3),
                    Component.translatable(entry.kindKey())).leftAligned().noShadow().color(0xFF7B430C));

            widgets.add(Widgets.createSlot(new Point(x + 10, y + 22)).entry(EntryStacks.of(entry.slotA())).markInput());
            widgets.add(Widgets.createSlot(new Point(x + 34, y + 22)).entry(EntryStacks.of(entry.slotB())).markInput());
            if (!entry.slotC().isEmpty()) {
                widgets.add(Widgets.createSlot(new Point(x + 58, y + 22)).entry(EntryStacks.of(entry.slotC())).markInput());
            }
            widgets.add(Widgets.createSlot(new Point(x + 94, y + 22)).entry(EntryStacks.of(entry.workstation())));
            widgets.add(Widgets.createArrow(new Point(x + 121, y + 22)).animationDurationMS(2000));
            widgets.add(Widgets.createResultSlotBackground(new Point(x + 156, y + 22)));
            widgets.add(Widgets.createSlot(new Point(x + 156, y + 22))
                    .entries(display.getOutputEntries().get(0)).disableBackground().markOutput());

            widgets.add(Widgets.createLabel(new Point(x + 6, y + 51),
                    Component.translatable("compat.knights_edge.alloy.bonus_note"))
                    .leftAligned().noShadow().color(0xFF5D462B));
            return widgets;
        }
    }
}
