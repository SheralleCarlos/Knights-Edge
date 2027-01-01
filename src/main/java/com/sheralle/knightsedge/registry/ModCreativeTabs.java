package com.sheralle.knightsedge.registry;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.casting.CastingAssemblyLayout;
import com.sheralle.knightsedge.casting.CastingRegistry;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

import java.util.List;

public final class ModCreativeTabs {
    private static final List<String> TIER_ORDER = List.of("wooden", "stone", "iron", "diamond", "netherite");

    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, KnightsEdge.MOD_ID);

    public static final RegistryObject<CreativeModeTab> MAIN_TAB = CREATIVE_MODE_TABS.register("main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.knights_edge.main"))
                    .withTabsBefore(CreativeModeTabs.COMBAT)
                    .icon(() -> ModItems.IRON_SPEAR.get().getDefaultInstance())
                    .displayItems((parameters, output) -> {
                        // 1. Handbook
                        output.accept(ModItems.KNIGHTS_HANDBOOK.get());

                        // 2. Spears (5 tiers)
                        output.accept(ModItems.WOODEN_SPEAR.get());
                        output.accept(ModItems.STONE_SPEAR.get());
                        output.accept(ModItems.IRON_SPEAR.get());
                        output.accept(ModItems.DIAMOND_SPEAR.get());
                        output.accept(ModItems.NETHERITE_SPEAR.get());

                        // 3. Ge Polearms (5 tiers)
                        output.accept(ModItems.WOODEN_GE.get());
                        output.accept(ModItems.STONE_GE.get());
                        output.accept(ModItems.IRON_GE.get());
                        output.accept(ModItems.DIAMOND_GE.get());
                        output.accept(ModItems.NETHERITE_GE.get());

                        // 4. Polearm Shafts (5 tiers)
                        output.accept(ModItems.WOODEN_SPEAR_SHAFT.get());
                        output.accept(ModItems.STONE_SPEAR_SHAFT.get());
                        output.accept(ModItems.IRON_SPEAR_SHAFT.get());
                        output.accept(ModItems.DIAMOND_SPEAR_SHAFT.get());
                        output.accept(ModItems.NETHERITE_SPEAR_SHAFT.get());

                        // 5. Cast Spearheads (5 tiers)
                        for (String tier : TIER_ORDER) {
                            RegistryObject<Item> head = CastingRegistry.HEADS.get(tier);
                            if (head != null) output.accept(head.get());
                        }

                        // 6. Cast Geheads (5 tiers)
                        for (String tier : TIER_ORDER) {
                            RegistryObject<Item> head = CastingRegistry.GE_HEADS.get(tier);
                            if (head != null) output.accept(head.get());
                        }

                        // 7. Molding Workbench, Forge Hammer, Both Stoneplate Molds Side-by-Side & Flux
                        output.accept(CastingRegistry.BENCH.get());
                        output.accept(CastingRegistry.HAMMER.get());
                        output.accept(moldStack("knights_edge:spearhead"));
                        output.accept(moldStack("knights_edge:gehead"));
                        output.accept(CastingRegistry.FLUX.get());

                        // 8. Multiblock Casting Foundry & Piping (ordered by assembly workflow)
                        output.accept(CastingRegistry.FUEL_PORT.get());
                        output.accept(CastingRegistry.MODULES.get(CastingAssemblyLayout.Role.BELLOWS).get());
                        output.accept(CastingRegistry.MODULES.get(CastingAssemblyLayout.Role.MATERIAL).get());
                        output.accept(CastingRegistry.MODULES.get(CastingAssemblyLayout.Role.FLUX).get());
                        output.accept(CastingRegistry.TANK.get());
                        output.accept(CastingRegistry.VALVE.get());
                        output.accept(CastingRegistry.PIPE.get());
                        output.accept(CastingRegistry.TABLE.get());
                        output.accept(CastingRegistry.COOLER.get());

                        // 9. Venom Tempering Cauldron
                        Item poisonCauldronItem = ForgeRegistries.ITEMS.getValue(new ResourceLocation(KnightsEdge.MOD_ID, "poison_cauldron"));
                        if (poisonCauldronItem != null) {
                            output.accept(poisonCauldronItem);
                        }
                    })
                    .build());

    private static ItemStack moldStack(String moldType) {
        ItemStack stack = new ItemStack(CastingRegistry.MOLD.get());
        stack.getOrCreateTag().putString("MoldType", moldType);
        return stack;
    }

    private ModCreativeTabs() {
    }

    public static void register(IEventBus eventBus) {
        // All Knight's Edge enchanted books populate vanilla's Enchanted Books section
        // (CreativeModeTabs.INGREDIENTS & SEARCH) automatically, keeping MAIN_TAB clean.
        CREATIVE_MODE_TABS.register(eventBus);
    }
}
