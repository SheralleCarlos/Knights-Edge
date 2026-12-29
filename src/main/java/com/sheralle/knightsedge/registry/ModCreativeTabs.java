package com.sheralle.knightsedge.registry;

import com.sheralle.knightsedge.KnightsEdge;
import net.minecraft.world.item.Item;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

public final class ModCreativeTabs {
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, KnightsEdge.MOD_ID);

    public static final RegistryObject<CreativeModeTab> MAIN_TAB = CREATIVE_MODE_TABS.register("main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.knights_edge.main"))
                    .withTabsBefore(CreativeModeTabs.COMBAT)
                    .icon(() -> ModItems.IRON_SPEAR.get().getDefaultInstance())
                    .displayItems((parameters, output) -> {
                        output.accept(ModItems.KNIGHTS_HANDBOOK.get());
                        output.accept(ModItems.WOODEN_SPEAR.get());
                        output.accept(ModItems.STONE_SPEAR.get());
                        output.accept(ModItems.IRON_SPEAR.get());
                        output.accept(ModItems.DIAMOND_SPEAR.get());
                        output.accept(ModItems.NETHERITE_SPEAR.get());
                        output.accept(ModItems.WOODEN_GE.get());
                        output.accept(ModItems.STONE_GE.get());
                        output.accept(ModItems.IRON_GE.get());
                        output.accept(ModItems.DIAMOND_GE.get());
                        output.accept(ModItems.NETHERITE_GE.get());
                        output.accept(ModItems.WOODEN_SPEAR_SHAFT.get());
                        output.accept(ModItems.STONE_SPEAR_SHAFT.get());
                        output.accept(ModItems.IRON_SPEAR_SHAFT.get());
                        output.accept(ModItems.DIAMOND_SPEAR_SHAFT.get());
                        output.accept(ModItems.NETHERITE_SPEAR_SHAFT.get());
                        Item poisonCauldronItem = ForgeRegistries.ITEMS.getValue(new ResourceLocation(KnightsEdge.MOD_ID, "poison_cauldron"));
                        if (poisonCauldronItem != null) {
                            output.accept(poisonCauldronItem);
                        }
                        com.sheralle.knightsedge.casting.CastingRegistry.ITEMS.getEntries().forEach(item -> {
                            String id = item.getId().getPath();
                            if (id.equals("casting_furnace") || id.equals("casting_temperature_gauge")) return;
                            net.minecraft.world.item.ItemStack stack = item.get().getDefaultInstance();
                            if (stack.is(com.sheralle.knightsedge.casting.CastingRegistry.MOLD.get())) {
                                stack.getOrCreateTag().putString("MoldType", "knights_edge:spearhead");
                            }
                            output.accept(stack);
                        });
                        net.minecraft.world.item.ItemStack geMold = new net.minecraft.world.item.ItemStack(
                                com.sheralle.knightsedge.casting.CastingRegistry.MOLD.get());
                        geMold.getOrCreateTag().putString("MoldType", "knights_edge:gehead");
                        output.accept(geMold);
                        for (int lvl : new int[]{1, 3}) {
                            output.accept(net.minecraft.world.item.EnchantedBookItem.createForEnchantment(
                                    new net.minecraft.world.item.enchantment.EnchantmentInstance(
                                            ModEnchantments.RIDING_SURGE.get(), lvl)));
                        }
                    })
                    .build());

    private ModCreativeTabs() {
    }

    public static void register(IEventBus eventBus) {
        CREATIVE_MODE_TABS.register(eventBus);
    }
}
