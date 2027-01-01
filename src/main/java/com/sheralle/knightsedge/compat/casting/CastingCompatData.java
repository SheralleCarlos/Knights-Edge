package com.sheralle.knightsedge.compat.casting;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.casting.AlloyReinforcement;
import com.sheralle.knightsedge.casting.CastingAssemblyLayout;
import com.sheralle.knightsedge.casting.CastingHeat;
import com.sheralle.knightsedge.casting.CastingRecipe;
import com.sheralle.knightsedge.casting.CastingRegistry;
import com.sheralle.knightsedge.casting.CountedShapedRecipe;
import com.sheralle.knightsedge.registry.ModItems;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure Minecraft/Forge data model & shared schematic drawing helpers for Knight's Edge
 * casting & alloy-tempering recipes. Completely free of JEI/EMI/REI class references so
 * the mod runs identically whether 0, 1, 2, or all 3 recipe viewers are installed.
 */
public final class CastingCompatData {
    public static final ResourceLocation MOLD_SHAPING_ID = new ResourceLocation(KnightsEdge.MOD_ID, "mold_shaping");
    public static final ResourceLocation FOUNDRY_CASTING_ID = new ResourceLocation(KnightsEdge.MOD_ID, "foundry_casting");
    public static final ResourceLocation ALLOY_TEMPERING_ID = new ResourceLocation(KnightsEdge.MOD_ID, "alloy_tempering");

    public static final int HAMMER_HITS_REQUIRED = 3;

    public record MoldShapingEntry(
            ResourceLocation id,
            Ingredient basePlate,
            ItemStack hammerTool,
            ItemStack moldOutput,
            ResourceLocation moldType,
            int[] outlinePoints,
            int hammerHits
    ) {}

    public record FoundryCastingEntry(
            ResourceLocation id,
            Ingredient rawIngredient,
            int rawCount,
            ResourceLocation contentId,
            int naturalTempC,
            int fluxTempC,
            boolean fluxRequired,
            int meltAmountMb,
            int meltTicks,
            int coolingTicks,
            ItemStack moldCatalyst,
            ItemStack result,
            boolean alloyReinforced
    ) {
        public int effectiveMinTempC() {
            return fluxRequired ? fluxTempC : naturalTempC;
        }

        public int meltSeconds() {
            return Math.max(1, Math.round((meltTicks * rawCount) / 20.0F));
        }

        public float coolingSeconds() {
            return coolingTicks / 20.0F;
        }

        public List<ItemStack> scaledRawStacks() {
            ItemStack[] items = rawIngredient.getItems();
            List<ItemStack> out = new ArrayList<>(Math.max(1, items.length));
            for (ItemStack st : items) {
                if (!st.isEmpty()) {
                    out.add(st.copyWithCount(rawCount));
                }
            }
            return out;
        }
    }

    public record AlloyTemperingEntry(
            ResourceLocation id,
            String kindKey,
            ItemStack slotA,
            ItemStack slotB,
            ItemStack slotC, // optional tool / empty
            boolean slotCCatalyst,
            ItemStack workstation,
            ItemStack result
    ) {}

    private CastingCompatData() {}

    public static ItemStack moldStack(ResourceLocation moldType, boolean alloyReinforced) {
        ItemStack stack = new ItemStack(CastingRegistry.MOLD.get());
        stack.getOrCreateTag().putString("MoldType", moldType.toString());
        if (alloyReinforced) {
            stack.getOrCreateTag().putBoolean(AlloyReinforcement.FLAG, true);
        }
        return stack;
    }

    public static ItemStack reinforcedStack(Item item) {
        ItemStack stack = new ItemStack(item);
        stack.getOrCreateTag().putBoolean(AlloyReinforcement.FLAG, true);
        return stack;
    }

    public static List<ItemStack> extraVariantStacks() {
        return List.of(
                moldStack(CastingRegistry.id("spearhead"), false),
                moldStack(CastingRegistry.id("gehead"), false),
                moldStack(CastingRegistry.id("spearhead"), true),
                moldStack(CastingRegistry.id("gehead"), true),
                reinforcedStack(CastingRegistry.HEADS.get("netherite").get()),
                reinforcedStack(CastingRegistry.GE_HEADS.get("netherite").get()),
                reinforcedStack(ModItems.NETHERITE_SPEAR.get()),
                reinforcedStack(ModItems.NETHERITE_GE.get())
        );
    }

    public static List<ItemStack> foundryWorkstations() {
        return List.of(
                new ItemStack(CastingRegistry.FUEL_PORT.get()),
                new ItemStack(CastingRegistry.MODULES.get(CastingAssemblyLayout.Role.MATERIAL).get()),
                new ItemStack(CastingRegistry.MODULES.get(CastingAssemblyLayout.Role.FLUX).get()),
                new ItemStack(CastingRegistry.MODULES.get(CastingAssemblyLayout.Role.BELLOWS).get()),
                new ItemStack(CastingRegistry.TABLE.get()),
                new ItemStack(CastingRegistry.PIPE.get()),
                new ItemStack(CastingRegistry.VALVE.get())
        );
    }

    public static List<MoldShapingEntry> buildMoldEntries(RecipeManager manager) {
        List<CastingRecipe> molds = new ArrayList<>(
                manager.getAllRecipesFor(CastingRegistry.RECIPE.get(CastingRecipe.Operation.MOLD).get()));
        molds.sort(Comparator.comparing(r -> r.getId().toString()));
        List<MoldShapingEntry> out = new ArrayList<>(molds.size());
        ItemStack hammer = new ItemStack(CastingRegistry.HAMMER.get());
        for (CastingRecipe r : molds) {
            out.add(new MoldShapingEntry(
                    r.getId(),
                    r.ingredient,
                    hammer.copy(),
                    r.output(),
                    r.moldType,
                    r.outline != null ? r.outline.clone() : new int[0],
                    HAMMER_HITS_REQUIRED
            ));
        }
        return out;
    }

    public static List<FoundryCastingEntry> buildFoundryEntries(RecipeManager manager) {
        Map<ResourceLocation, CastingRecipe> meltByContent = new LinkedHashMap<>();
        for (CastingRecipe melt : manager.getAllRecipesFor(CastingRegistry.RECIPE.get(CastingRecipe.Operation.MELT).get())) {
            meltByContent.put(melt.content, melt);
        }

        List<CastingRecipe> pours = new ArrayList<>(
                manager.getAllRecipesFor(CastingRegistry.RECIPE.get(CastingRecipe.Operation.POUR).get()));
        // Order logically by tier (wooden -> stone -> iron -> diamond -> netherite) then spearhead -> gehead
        pours.sort(Comparator
                .comparingInt((CastingRecipe r) -> tierOrder(r.content))
                .thenComparingInt(r -> CastingRegistry.id("spearhead").equals(r.moldType) ? 0 : 1)
                .thenComparing(r -> r.getId().toString()));

        List<FoundryCastingEntry> out = new ArrayList<>();
        for (CastingRecipe pour : pours) {
            CastingRecipe melt = meltByContent.get(pour.content);
            if (melt == null) continue;
            int rawCount = Math.max(1, (pour.amount + Math.max(1, melt.resultAmount) - 1) / Math.max(1, melt.resultAmount));
            int naturalTemp = melt.temperature;
            int fluxTemp = melt.fluxTemperature();
            boolean fluxRequired = naturalTemp > CastingHeat.MAX_TEMPERATURE;

            ItemStack normalMold = moldStack(pour.moldType, false);
            out.add(new FoundryCastingEntry(
                    pour.getId(),
                    melt.ingredient,
                    rawCount,
                    pour.content,
                    naturalTemp,
                    fluxTemp,
                    fluxRequired,
                    pour.amount,
                    melt.processingTicks,
                    pour.coolingTicks,
                    normalMold,
                    pour.output(),
                    false
            ));

            // Alloy-Reinforced Netherite Spearhead & Gehead variant (cast using Alloy-Reinforced Mold!)
            if (CastingRegistry.id("netherite").equals(pour.content)
                    && (CastingRegistry.id("spearhead").equals(pour.moldType)
                    || CastingRegistry.id("gehead").equals(pour.moldType))) {
                ItemStack alloyMold = moldStack(pour.moldType, true);
                ItemStack alloyHead = AlloyReinforcement.castingOutput(pour, alloyMold);
                ResourceLocation alloyId = new ResourceLocation(pour.getId().getNamespace(), pour.getId().getPath() + "_alloy");
                out.add(new FoundryCastingEntry(
                        alloyId,
                        melt.ingredient,
                        rawCount,
                        pour.content,
                        naturalTemp,
                        fluxTemp,
                        fluxRequired,
                        pour.amount,
                        melt.processingTicks,
                        pour.coolingTicks,
                        alloyMold,
                        alloyHead,
                        true
                ));
            }
        }
        return out;
    }

    public static List<AlloyTemperingEntry> buildAlloyTemperingEntries() {
        List<AlloyTemperingEntry> out = new ArrayList<>();
        ItemStack template = new ItemStack(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE);
        ItemStack smithingTable = new ItemStack(Items.SMITHING_TABLE);
        ItemStack craftingTable = new ItemStack(Items.CRAFTING_TABLE);

        // 1. Alloy Mold Upgrades (Smithing Table: Netherite Upgrade Template + Mold -> Alloy-Reinforced Mold)
        out.add(new AlloyTemperingEntry(
                new ResourceLocation(KnightsEdge.MOD_ID, "compat_alloy_mold_spearhead"),
                "compat.knights_edge.alloy.kind.mold_smithing",
                template.copy(),
                moldStack(CastingRegistry.id("spearhead"), false),
                ItemStack.EMPTY,
                false,
                smithingTable.copy(),
                moldStack(CastingRegistry.id("spearhead"), true)
        ));
        out.add(new AlloyTemperingEntry(
                new ResourceLocation(KnightsEdge.MOD_ID, "compat_alloy_mold_gehead"),
                "compat.knights_edge.alloy.kind.mold_smithing",
                template.copy(),
                moldStack(CastingRegistry.id("gehead"), false),
                ItemStack.EMPTY,
                false,
                smithingTable.copy(),
                moldStack(CastingRegistry.id("gehead"), true)
        ));

        // 2. Alloy-Reinforced Netherite Weapon Assembly (Crafting Table: Reinforced Head + Netherite Shaft -> Reinforced Weapon)
        out.add(new AlloyTemperingEntry(
                new ResourceLocation(KnightsEdge.MOD_ID, "compat_alloy_spear_assembly"),
                "compat.knights_edge.alloy.kind.weapon_assembly",
                reinforcedStack(CastingRegistry.HEADS.get("netherite").get()),
                new ItemStack(ModItems.NETHERITE_SPEAR_SHAFT.get()),
                ItemStack.EMPTY,
                false,
                craftingTable.copy(),
                reinforcedStack(ModItems.NETHERITE_SPEAR.get())
        ));
        out.add(new AlloyTemperingEntry(
                new ResourceLocation(KnightsEdge.MOD_ID, "compat_alloy_ge_assembly"),
                "compat.knights_edge.alloy.kind.weapon_assembly",
                reinforcedStack(CastingRegistry.GE_HEADS.get("netherite").get()),
                new ItemStack(ModItems.NETHERITE_SPEAR_SHAFT.get()),
                ItemStack.EMPTY,
                false,
                craftingTable.copy(),
                reinforcedStack(ModItems.NETHERITE_GE.get())
        ));

        return out;
    }

    public static List<CountedShapedRecipe> collectCountedShapedRecipes(RecipeManager manager) {
        List<CountedShapedRecipe> out = new ArrayList<>();
        for (var r : manager.getAllRecipesFor(RecipeType.CRAFTING)) {
            if (r instanceof CountedShapedRecipe csr) {
                out.add(csr);
            }
        }
        return out;
    }

    public static List<ItemStack> countedSlotStacks(CountedShapedRecipe recipe, int slot) {
        Ingredient ing = recipe.getIngredients().get(slot);
        int req = recipe.requiredCount(slot);
        if (ing.isEmpty() || req <= 0) return List.of();
        ItemStack[] raw = ing.getItems();
        List<ItemStack> out = new ArrayList<>(raw.length);
        for (ItemStack st : raw) {
            if (!st.isEmpty()) out.add(st.copyWithCount(req));
        }
        return out;
    }

    public static String subtypeKey(ItemStack stack) {
        if (stack.isEmpty() || !stack.hasTag()) return "";
        StringBuilder sb = new StringBuilder();
        if (stack.getTag().contains("MoldType")) {
            sb.append("mold=").append(stack.getTag().getString("MoldType"));
        }
        if (AlloyReinforcement.hasFlag(stack)) {
            if (!sb.isEmpty()) sb.append('|');
            sb.append("alloy=1");
        }
        return sb.toString();
    }

    public static int moltenColor(ResourceLocation contentId) {
        if (contentId == null) return 0xFFE69128;
        return switch (contentId.getPath()) {
            case "wooden" -> 0xFFB87E46;
            case "stone" -> 0xFF91969E;
            case "iron" -> 0xFFE5A446;
            case "diamond" -> 0xFF39C4CB;
            case "netherite" -> 0xFFD94A38;
            default -> 0xFFE69128;
        };
    }

    public static Component temperatureLine(FoundryCastingEntry entry) {
        if (entry.fluxRequired()) {
            return Component.translatable("compat.knights_edge.foundry.temp_flux_required",
                    entry.fluxTempC(), entry.naturalTempC());
        }
        return Component.translatable("compat.knights_edge.foundry.temp_dual",
                entry.naturalTempC(), entry.fluxTempC());
    }

    public static Component volumeCoolLine(FoundryCastingEntry entry) {
        return Component.translatable("compat.knights_edge.foundry.volume_cool",
                entry.meltAmountMb(), entry.meltSeconds(), String.format(java.util.Locale.ROOT, "%.1f", entry.coolingSeconds()));
    }

    public static void drawMoldOutlineCard(GuiGraphics g, int[] outline, int x, int y, int size, int accentCol) {
        g.fill(x, y, x + size, y + size, 0xFF2B282A);
        g.fill(x + 1, y + 1, x + size - 1, y + size - 1, 0xFF3C383B);
        if (outline == null || outline.length < 4) return;
        float scale = (size - 4) / 32.0F;
        for (int i = 0; i + 3 < outline.length; i += 2) {
            int x0 = x + 2 + Math.round(outline[i] * scale);
            int y0 = y + 2 + Math.round(outline[i + 1] * scale);
            int x1 = x + 2 + Math.round(outline[i + 2] * scale);
            int y1 = y + 2 + Math.round(outline[i + 3] * scale);
            drawPixelLine(g, x0, y0, x1, y1, accentCol);
        }
    }

    public static void drawPixelLine(GuiGraphics g, int x0, int y0, int x1, int y1, int color) {
        int dx = Math.abs(x1 - x0), dy = Math.abs(y1 - y0);
        int sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1;
        int err = dx - dy;
        int steps = 0;
        while (steps++ < 96) {
            g.fill(x0, y0, x0 + 1, y0 + 1, color);
            if (x0 == x1 && y0 == y1) break;
            int e2 = 2 * err;
            if (e2 > -dy) { err -= dy; x0 += sx; }
            if (e2 < dx) { err += dx; y0 += sy; }
        }
    }

    public static void drawRightArrow(GuiGraphics g, int x, int y, int len, int color) {
        g.fill(x, y + 2, x + Math.max(4, len - 3), y + 4, color);
        int tip = x + len;
        g.fill(tip - 4, y, tip - 3, y + 6, color);
        g.fill(tip - 3, y + 1, tip - 2, y + 5, color);
        g.fill(tip - 2, y + 2, tip, y + 4, color);
    }

    private static int tierOrder(ResourceLocation content) {
        if (content == null) return 99;
        return switch (content.getPath()) {
            case "wooden" -> 0;
            case "stone" -> 1;
            case "iron" -> 2;
            case "diamond" -> 3;
            case "netherite" -> 4;
            default -> 50;
        };
    }
}
