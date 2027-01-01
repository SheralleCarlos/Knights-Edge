package com.sheralle.knightsedge.item;

import com.google.common.collect.ImmutableMultimap;
import com.google.common.collect.Multimap;
import com.sheralle.knightsedge.config.KnightsEdgeConfig;
import com.sheralle.knightsedge.registry.ModEnchantments;
import com.sheralle.knightsedge.casting.AlloyReinforcement;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.ForgeMod;

import java.text.DecimalFormat;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class SpearItem extends Item {
    private static final UUID ATTACK_DAMAGE_MODIFIER_ID = UUID.fromString("0e5fd532-56cb-49c1-bff2-7da196ee83d0");
    private static final UUID ATTACK_SPEED_MODIFIER_ID = UUID.fromString("7a5e5b63-5486-413f-b9f1-d0862ceb3f34");
    private static final UUID ENTITY_REACH_MODIFIER_ID = UUID.fromString("3704b98f-0855-4cf0-929a-7d7ceaf8cfb0");
    private static final UUID MOVEMENT_SPEED_MODIFIER_ID = UUID.fromString("20a0d62a-6a41-41c1-9a89-13eea5ae7369");

    private static final double ATTACK_REACH_BONUS = 3.0D;
    private static final double ATTACK_REACH_VALUE = 6.0D;
    private static final double HELD_SPEED_PENALTY = -0.10D;
    private static final double ATTACK_SPEED = -2.9D;
    private static final String POISON_AMOUNT_TAG = "PoisonAmount";
    private static final DecimalFormat ONE_DECIMAL = new DecimalFormat("0.0");
    private static final DecimalFormat DAMAGE_FORMAT = new DecimalFormat("0.0#");
    private static final DecimalFormat PERCENT_FORMAT = new DecimalFormat("0");

    private final double baseDamage;
    private final int poisonCapacity;
    private final int spearDurability;
    private final Multimap<Attribute, AttributeModifier> defaultModifiers;
    private final Multimap<Attribute, AttributeModifier> lightweightModifiers;

    public SpearItem(double baseDamage, int poisonCapacity, int durability, Properties properties) {
        super(properties.durability(durability));
        this.baseDamage = baseDamage;
        this.poisonCapacity = poisonCapacity;
        this.spearDurability = durability;
        this.defaultModifiers = ImmutableMultimap.<Attribute, AttributeModifier>builder()
                .put(Attributes.ATTACK_DAMAGE, new AttributeModifier(
                        ATTACK_DAMAGE_MODIFIER_ID,
                        "Spear attack damage",
                        baseDamage,
                        AttributeModifier.Operation.ADDITION
                ))
                .put(Attributes.ATTACK_SPEED, new AttributeModifier(
                        ATTACK_SPEED_MODIFIER_ID,
                        "Spear attack speed",
                        ATTACK_SPEED,
                        AttributeModifier.Operation.ADDITION
                ))
                .put(ForgeMod.ENTITY_REACH.get(), new AttributeModifier(
                        ENTITY_REACH_MODIFIER_ID,
                        "Spear entity reach",
                        ATTACK_REACH_BONUS,
                        AttributeModifier.Operation.ADDITION
                ))
                .put(Attributes.MOVEMENT_SPEED, new AttributeModifier(
                        MOVEMENT_SPEED_MODIFIER_ID,
                        "Spear held speed",
                        HELD_SPEED_PENALTY,
                        AttributeModifier.Operation.MULTIPLY_TOTAL
                ))
                .build();
        this.lightweightModifiers = ImmutableMultimap.<Attribute, AttributeModifier>builder()
                .put(Attributes.ATTACK_DAMAGE, new AttributeModifier(
                        ATTACK_DAMAGE_MODIFIER_ID,
                        "Spear attack damage",
                        baseDamage,
                        AttributeModifier.Operation.ADDITION
                ))
                .put(Attributes.ATTACK_SPEED, new AttributeModifier(
                        ATTACK_SPEED_MODIFIER_ID,
                        "Spear attack speed",
                        ATTACK_SPEED,
                        AttributeModifier.Operation.ADDITION
                ))
                .put(ForgeMod.ENTITY_REACH.get(), new AttributeModifier(
                        ENTITY_REACH_MODIFIER_ID,
                        "Spear entity reach",
                        ATTACK_REACH_BONUS,
                        AttributeModifier.Operation.ADDITION
                ))
                .build();
    }

    @Override
    public Multimap<Attribute, AttributeModifier> getDefaultAttributeModifiers(EquipmentSlot slot) {
        return slot == EquipmentSlot.MAINHAND ? defaultModifiers : super.getDefaultAttributeModifiers(slot);
    }

    @Override
    public Multimap<Attribute, AttributeModifier> getAttributeModifiers(EquipmentSlot slot, ItemStack stack) {
        if (slot != EquipmentSlot.MAINHAND) {
            return super.getAttributeModifiers(slot, stack);
        }

        boolean lightweight = hasLightweight(stack);
        boolean reinforced = AlloyReinforcement.isReinforcedSpear(stack);
        double reachBonus = KnightsEdgeConfig.COMMON_SPEC.isLoaded()
                ? Math.max(0.0D, KnightsEdgeConfig.SPEAR_REACH_DISTANCE.get() - 3.0D) : ATTACK_REACH_BONUS;
        double movePenalty = KnightsEdgeConfig.COMMON_SPEC.isLoaded()
                ? -Math.abs(KnightsEdgeConfig.SPEAR_HELD_MOVEMENT_PENALTY.get()) : HELD_SPEED_PENALTY;
        boolean defaultConfig = Math.abs(reachBonus - ATTACK_REACH_BONUS) < 1.0E-9D
                && Math.abs(movePenalty - HELD_SPEED_PENALTY) < 1.0E-9D;
        Multimap<Attribute, AttributeModifier> modifiers = lightweight ? lightweightModifiers : defaultModifiers;
        if (!reinforced && defaultConfig) return modifiers;
        ImmutableMultimap.Builder<Attribute, AttributeModifier> out = ImmutableMultimap.builder();
        for (Map.Entry<Attribute, AttributeModifier> entry : modifiers.entries()) {
            AttributeModifier modifier = entry.getValue();
            if (reinforced && entry.getKey() == Attributes.ATTACK_DAMAGE && modifier.getId().equals(ATTACK_DAMAGE_MODIFIER_ID)) {
                modifier = new AttributeModifier(modifier.getId(), modifier.getName(), getBaseDamage(stack), modifier.getOperation());
            } else if (!defaultConfig && entry.getKey() == ForgeMod.ENTITY_REACH.get() && modifier.getId().equals(ENTITY_REACH_MODIFIER_ID)) {
                modifier = new AttributeModifier(modifier.getId(), modifier.getName(), reachBonus, modifier.getOperation());
            } else if (!defaultConfig && entry.getKey() == Attributes.MOVEMENT_SPEED && modifier.getId().equals(MOVEMENT_SPEED_MODIFIER_ID)) {
                modifier = new AttributeModifier(modifier.getId(), modifier.getName(), movePenalty, modifier.getOperation());
            }
            out.put(entry.getKey(), modifier);
        }
        return out.build();
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return AlloyReinforcement.isReinforcedSpear(stack) || super.isFoil(stack);
    }

    @Override
    public boolean isValidRepairItem(ItemStack stack, ItemStack repairCandidate) {
        return (stack.is(com.sheralle.knightsedge.registry.ModItems.WOODEN_SPEAR.get())
                        && repairCandidate.is(com.sheralle.knightsedge.registry.ModItems.WOODEN_SPEAR_SHAFT.get()))
                || (stack.is(com.sheralle.knightsedge.registry.ModItems.STONE_SPEAR.get())
                        && repairCandidate.is(com.sheralle.knightsedge.registry.ModItems.STONE_SPEAR_SHAFT.get()))
                || (stack.is(com.sheralle.knightsedge.registry.ModItems.IRON_SPEAR.get())
                        && repairCandidate.is(com.sheralle.knightsedge.registry.ModItems.IRON_SPEAR_SHAFT.get()))
                || (stack.is(com.sheralle.knightsedge.registry.ModItems.DIAMOND_SPEAR.get())
                        && repairCandidate.is(com.sheralle.knightsedge.registry.ModItems.DIAMOND_SPEAR_SHAFT.get()))
                || (stack.is(com.sheralle.knightsedge.registry.ModItems.NETHERITE_SPEAR.get())
                        && repairCandidate.is(com.sheralle.knightsedge.registry.ModItems.NETHERITE_SPEAR_SHAFT.get()));
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltipComponents, TooltipFlag isAdvanced) {
        tooltipComponents.add(makeTooltipLine("tooltip.knights_edge.base_damage", formatDamage(getBaseDamage(stack)), ChatFormatting.GRAY));
        if (AlloyReinforcement.isReinforcedSpear(stack)) {
            tooltipComponents.add(Component.translatable("tooltip.knights_edge.alloy_reinforced").withStyle(ChatFormatting.GOLD));
            tooltipComponents.add(makeTooltipLine("tooltip.knights_edge.alloy_max_durability", Integer.toString(getMaxDamage(stack)), ChatFormatting.GRAY));
        }
        if (hasVenomous(stack)) {
            int currentPoison = getCurrentPoisonAmount(stack);
            int effectivePoisonCapacity = getEffectivePoisonCapacity(stack);
            int poisonPercent = getPoisonPercent(stack, currentPoison);

            tooltipComponents.add(makeTooltipLine(
                    "tooltip.knights_edge.poison_capacity",
                    currentPoison + "/" + effectivePoisonCapacity + "(" + poisonPercent + "%)",
                    ChatFormatting.GRAY
            ));
        }
        double cfgReach = KnightsEdgeConfig.COMMON_SPEC.isLoaded()
                ? KnightsEdgeConfig.SPEAR_REACH_DISTANCE.get() : ATTACK_REACH_VALUE;
        double cfgPenalty = KnightsEdgeConfig.COMMON_SPEC.isLoaded()
                ? -Math.abs(KnightsEdgeConfig.SPEAR_HELD_MOVEMENT_PENALTY.get()) : HELD_SPEED_PENALTY;
        tooltipComponents.add(makeTooltipLine("tooltip.knights_edge.attack_reach", formatDecimal(cfgReach), ChatFormatting.DARK_GRAY));
        if (!hasLightweight(stack)) {
            tooltipComponents.add(makeTooltipLine("tooltip.knights_edge.held_speed", formatSignedPercent(cfgPenalty), ChatFormatting.DARK_GRAY));
        }
    }

    @Override
    public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        com.sheralle.knightsedge.event.CombatEnchantmentEvents.hurtEnemy(stack, target, attacker);
        return true;
    }

    public double getBaseDamage() {
        return baseDamage;
    }

    public double getBaseDamage(ItemStack stack) {
        return AlloyReinforcement.attackDamage(baseDamage, AlloyReinforcement.isReinforcedSpear(stack));
    }

    @Override
    public int getMaxDamage(ItemStack stack) {
        return AlloyReinforcement.maxDurability(spearDurability, AlloyReinforcement.isReinforcedSpear(stack));
    }

    public int getSpearDurability(ItemStack stack) {
        return getMaxDamage(stack);
    }

    public int getPoisonCapacity() {
        return poisonCapacity;
    }

    public int getBasePoisonCapacity() {
        return poisonCapacity;
    }

    public int getSpearDurability() {
        return spearDurability;
    }

    public int getVenomousLevel(ItemStack stack) {
        for (Map.Entry<Enchantment, Integer> entry : EnchantmentHelper.getEnchantments(stack).entrySet()) {
            if (entry.getKey() == ModEnchantments.VENOMOUS.get()) {
                return entry.getValue();
            }
        }

        return 0;
    }

    public boolean hasVenomous(ItemStack stack) {
        return getVenomousLevel(stack) > 0;
    }

    public boolean hasLightweight(ItemStack stack) {
        return EnchantmentHelper.getItemEnchantmentLevel(ModEnchantments.LIGHTWEIGHT.get(), stack) > 0;
    }

    public int getEffectivePoisonCapacity(ItemStack stack) {
        int venomousLevel = getVenomousLevel(stack);
        if (venomousLevel <= 0 || poisonCapacity <= 0) {
            return 0;
        }

        if (venomousLevel == 1) {
            return poisonCapacity;
        }

        double mult = com.sheralle.knightsedge.config.KnightsEdgeConfig.COMMON_SPEC.isLoaded()
                ? com.sheralle.knightsedge.config.KnightsEdgeConfig.VENOMOUS_II_CAPACITY_MULTIPLIER.get()
                : 1.20D;
        return (int) Math.ceil(poisonCapacity * mult);
    }

    public int getCurrentPoisonAmount(ItemStack stack) {
        int effectivePoisonCapacity = getEffectivePoisonCapacity(stack);
        if (effectivePoisonCapacity <= 0) {
            return 0;
        }

        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(POISON_AMOUNT_TAG)) {
            return 0;
        }

        return clampPoisonAmount(tag.getInt(POISON_AMOUNT_TAG), effectivePoisonCapacity);
    }

    public boolean hasPoisonAmountTag(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag != null && tag.contains(POISON_AMOUNT_TAG);
    }

    public int setCurrentPoisonAmount(ItemStack stack, int poisonAmount) {
        int effectivePoisonCapacity = getEffectivePoisonCapacity(stack);
        if (effectivePoisonCapacity <= 0) {
            return 0;
        }

        int clampedPoisonAmount = clampPoisonAmount(poisonAmount, effectivePoisonCapacity);

        stack.getOrCreateTag().putInt(POISON_AMOUNT_TAG, clampedPoisonAmount);
        return clampedPoisonAmount;
    }

    public int consumePoison(ItemStack stack, int amount) {
        if (amount <= 0) {
            return getCurrentPoisonAmount(stack);
        }

        int currentPoison = getCurrentPoisonAmount(stack);
        if (currentPoison <= 0) {
            return setCurrentPoisonAmount(stack, 0);
        }

        return setCurrentPoisonAmount(stack, currentPoison - amount);
    }

    public int getPoisonRefillAmount() {
        if (poisonCapacity <= 0) {
            return 0;
        }

        return Math.max(1, (int) Math.ceil(poisonCapacity * 0.25D));
    }

    public int getPoisonRefillAmount(ItemStack stack) {
        int effectivePoisonCapacity = getEffectivePoisonCapacity(stack);
        if (effectivePoisonCapacity <= 0) {
            return 0;
        }

        return Math.max(1, (int) Math.ceil(effectivePoisonCapacity * 0.25D));
    }

    public int refillPoison(ItemStack stack, int amount) {
        if (amount <= 0 || poisonCapacity <= 0) {
            return getCurrentPoisonAmount(stack);
        }

        int currentPoison = getCurrentPoisonAmount(stack);
        return setCurrentPoisonAmount(stack, currentPoison + amount);
    }

    public boolean isPoisonFull(ItemStack stack) {
        int effectivePoisonCapacity = getEffectivePoisonCapacity(stack);
        return effectivePoisonCapacity > 0 && getCurrentPoisonAmount(stack) >= effectivePoisonCapacity;
    }

    public String formatPoisonStatus(ItemStack stack) {
        int currentPoison = getCurrentPoisonAmount(stack);
        return String.format(Locale.ROOT, "%d/%d", currentPoison, getEffectivePoisonCapacity(stack));
    }

    public int getPoisonPercent(ItemStack stack, int currentPoison) {
        int effectivePoisonCapacity = getEffectivePoisonCapacity(stack);
        if (effectivePoisonCapacity <= 0) {
            return 0;
        }

        return clampPoisonAmount(currentPoison, effectivePoisonCapacity) * 100 / effectivePoisonCapacity;
    }

    private static MutableComponent makeTooltipLine(String labelKey, String value, ChatFormatting formatting) {
        return Component.translatable(labelKey)
                .append(Component.literal(": " + value))
                .withStyle(formatting);
    }

    private static String formatDamage(double value) {
        synchronized (DAMAGE_FORMAT) {
            return DAMAGE_FORMAT.format(value);
        }
    }

    private static String formatDecimal(double value) {
        synchronized (ONE_DECIMAL) {
            return ONE_DECIMAL.format(value);
        }
    }

    private static String formatSignedPercent(double value) {
        synchronized (PERCENT_FORMAT) {
            return PERCENT_FORMAT.format(value * 100.0D) + "%";
        }
    }

    private static int clampPoisonAmount(int poisonAmount, int maxPoisonAmount) {
        return Math.max(0, Math.min(maxPoisonAmount, poisonAmount));
    }

    @Override
    public int getEnchantmentValue() {
        // Match actual ModItems Spear/Ge durabilities: 280 / 485 / 745 / 1715 / 2235
        if (spearDurability <= 350) return 15;   // Wood (280)
        if (spearDurability <= 600) return 5;    // Stone (485)
        if (spearDurability <= 1000) return 14;  // Iron (745)
        if (spearDurability <= 1900) return 10;  // Diamond (1715)
        return 15;                               // Netherite (2235)
    }

    @Override
    public int getUseDuration(ItemStack stack) {
        return !(this instanceof GeItem) ? 72000 : super.getUseDuration(stack);
    }

    @Override
    public net.minecraft.world.item.UseAnim getUseAnimation(ItemStack stack) {
        return net.minecraft.world.item.UseAnim.NONE;
    }

    @Override
    public net.minecraft.world.InteractionResultHolder<ItemStack> use(Level level,
                                                                       net.minecraft.world.entity.player.Player player,
                                                                       net.minecraft.world.InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (hand == net.minecraft.world.InteractionHand.MAIN_HAND
                && !(this instanceof GeItem) && player.isFallFlying()) {
            player.startUsingItem(hand);
            return net.minecraft.world.InteractionResultHolder.consume(stack);
        }
        return super.use(level, player, hand);
    }

    @Override
    public void initializeClient(java.util.function.Consumer<net.minecraftforge.client.extensions.common.IClientItemExtensions> consumer) {
        // Forge Item.initClient invokes this only on the physical client, excluding datagen.
        consumer.accept(new com.sheralle.knightsedge.client.StanceClientActions());
    }
}
