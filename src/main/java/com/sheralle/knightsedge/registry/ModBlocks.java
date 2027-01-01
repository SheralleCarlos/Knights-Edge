package com.sheralle.knightsedge.registry;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.block.PoisonCauldronBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModBlocks {
    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, KnightsEdge.MOD_ID);

    public static final RegistryObject<Block> POISON_CAULDRON = BLOCKS.register("poison_cauldron",
            () -> new PoisonCauldronBlock(Block.Properties.copy(Blocks.CAULDRON)));

    private ModBlocks() {
    }

    public static void register(IEventBus eventBus) {
        BLOCKS.register(eventBus);
    }
}
