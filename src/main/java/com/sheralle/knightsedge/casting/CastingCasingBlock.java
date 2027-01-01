package com.sheralle.knightsedge.casting;

import net.minecraft.world.item.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import java.util.List;

/** A real paid hollow wall/support, not a hidden vanilla filler or extra inventory. */
public final class CastingCasingBlock extends CastingModuleBlock {
    public CastingCasingBlock(Properties properties){super(null,properties);}
    public List<ItemStack> getDrops(BlockState state,LootParams.Builder builder){
        if(CastingHollow.busy(builder.getLevel(),net.minecraft.core.BlockPos.containing(builder.getParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.ORIGIN))))return List.of();
        var entity=builder.getOptionalParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.BLOCK_ENTITY);
        boolean deepslate=entity instanceof CastingModuleEntity member && member.deepslateFiller;
        return List.of(new ItemStack(deepslate?net.minecraft.world.level.block.Blocks.DEEPSLATE_BRICKS:net.minecraft.world.level.block.Blocks.STONE_BRICKS));
    }
}
