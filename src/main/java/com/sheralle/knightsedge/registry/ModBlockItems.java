package com.sheralle.knightsedge.registry;

import com.sheralle.knightsedge.KnightsEdge;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;

public final class ModBlockItems {
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, KnightsEdge.MOD_ID);

    static {
        ITEMS.register("poison_cauldron",
                () -> new BlockItem(ModBlocks.POISON_CAULDRON.get(), new Item.Properties()));
    }

    private ModBlockItems() {
    }

    public static void register(IEventBus eventBus) {
        ITEMS.register(eventBus);
    }
}
