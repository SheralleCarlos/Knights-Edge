package com.sheralle.knightsedge.casting;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.Level;
import java.util.List;

public final class CastingMachineItem extends BlockItem {
    public CastingMachineItem(Block block) { super(block, new Item.Properties().stacksTo(1)); }
    public InteractionResult place(BlockPlaceContext context) {
        if (context.getItemInHand().hasTag() && context.getItemInHand().getTag().contains("BlockStateTag", 10)) {
            String half = context.getItemInHand().getTag().getCompound("BlockStateTag").getString("half");
            if (!half.isEmpty() && !half.equals("lower")) return InteractionResult.FAIL;
            if (getBlock() instanceof CastingMachineBlock furnace && furnace.kind == CastingRegistry.Kind.FURNACE) {
                if(context.getItemInHand().getTag().getCompound("BlockStateTag").contains("legacy"))return InteractionResult.FAIL;
                String facing = context.getItemInHand().getTag().getCompound("BlockStateTag").getString("facing");
                if (!facing.isEmpty() && !facing.equals(context.getHorizontalDirection().getOpposite().getName())) return InteractionResult.FAIL;
            }
        }
        if (getBlock() instanceof CastingMachineBlock block && block.kind == CastingRegistry.Kind.FURNACE && !context.getLevel().isClientSide) {
            BlockPos pos = context.getClickedPos();
            // Forge's normal item-use transaction captures BOTH setBlock calls and
            // posts EntityMultiPlaceEvent; direct unchecked place calls fail closed.
            if (!context.getLevel().captureBlockSnapshots || context.getPlayer() == null || !context.getLevel().mayInteract(context.getPlayer(), pos) || !context.getPlayer().mayUseItemAt(pos, context.getClickedFace(), context.getItemInHand())) return InteractionResult.FAIL;
        }
        return super.place(context);
    }
    protected boolean placeBlock(BlockPlaceContext context, net.minecraft.world.level.block.state.BlockState state) {
        return getBlock() instanceof CastingMachineBlock block && block.kind == CastingRegistry.Kind.FURNACE && state.getValue(CastingMachineBlock.LEGACY) ? CastingFootprint.placeCaptured(context, state) : super.placeBlock(context, state);
    }
    public void appendHoverText(ItemStack stack, Level level, List<Component> lines, TooltipFlag flag) {
        super.appendHoverText(stack, level, lines, flag);
        if (stack.hasTag() && stack.getTag().contains("CastingPayload")) lines.add(Component.translatable("casting.knights_edge.saved"));
    }
}
