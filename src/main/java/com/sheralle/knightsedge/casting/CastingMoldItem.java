package com.sheralle.knightsedge.casting;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import java.util.List;

public final class CastingMoldItem extends Item {
    public CastingMoldItem() { super(new Properties().stacksTo(1)); }
    @Override
    public boolean isFoil(ItemStack stack) {
        return AlloyReinforcement.hasFlag(stack) || super.isFoil(stack);
    }
    public static ResourceLocation type(ItemStack stack) {
        if (!stack.is(CastingRegistry.MOLD.get())) return null;
        return stack.hasTag() ? ResourceLocation.tryParse(stack.getTag().getString("MoldType")) : null;
    }
    public void appendHoverText(ItemStack stack, Level level, List<Component> lines, TooltipFlag flag) {
        ResourceLocation type = type(stack);
        lines.add(Component.translatable(weaponNameKey(type)).withStyle(ChatFormatting.GRAY));
        if (AlloyReinforcement.isReinforcedMold(stack))
            lines.add(Component.translatable("tooltip.knights_edge.alloy_reinforced_mold").withStyle(ChatFormatting.GOLD));
        else if (AlloyReinforcement.isReinforcedGeMold(stack))
            lines.add(Component.translatable("tooltip.knights_edge.alloy_reinforced_ge_mold").withStyle(ChatFormatting.GOLD));
    }
    public static String weaponNameKey(ResourceLocation type) {
        if (type == null) return "casting.knights_edge.mold.unshaped";
        if (type.equals(CastingRegistry.id("spearhead"))) return "casting.knights_edge.mold.weapon.spear";
        if (type.equals(CastingRegistry.id("gehead"))) return "casting.knights_edge.mold.weapon.ge";
        return "casting.knights_edge.mold.unknown_weapon";
    }
}
