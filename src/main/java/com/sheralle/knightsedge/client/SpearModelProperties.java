package com.sheralle.knightsedge.client;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.registry.ModItems;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class SpearModelProperties {
    private static final ResourceLocation POISON_STAGE = new ResourceLocation(KnightsEdge.MOD_ID, "poison_stage");

    private SpearModelProperties() {
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            register(ModItems.WOODEN_SPEAR.get());
            register(ModItems.STONE_SPEAR.get());
            register(ModItems.IRON_SPEAR.get());
            register(ModItems.DIAMOND_SPEAR.get());
            register(ModItems.NETHERITE_SPEAR.get());
        });
    }

    private static void register(Item item) {
        ItemProperties.register(item, POISON_STAGE,
                (stack, level, entity, seed) -> poisonStage(stack));
    }

    private static float poisonStage(ItemStack stack) {
        if (!(stack.getItem() instanceof SpearItem spear)) {
            return 0.0F;
        }
        int capacity = spear.getEffectivePoisonCapacity(stack);
        int amount = spear.getCurrentPoisonAmount(stack);
        if (capacity <= 0 || amount <= 0) {
            return 0.0F;
        }

        // Exact inclusive thirds; long multiplication avoids overflow and rounding.
        // Stage codes stay within [0, 1] for clamped item property functions.
        long scaledAmount = 3L * amount;
        if (scaledAmount <= capacity) {
            return 0.25F;
        }
        if (scaledAmount <= 2L * capacity) {
            return 0.5F;
        }
        return 0.75F;
    }
}
