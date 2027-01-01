package com.sheralle.knightsedge.registry;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.item.GeItem;
import com.sheralle.knightsedge.item.KnightsHandbookItem;
import com.sheralle.knightsedge.item.SpearItem;
import net.minecraft.world.item.Item;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModItems {
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, KnightsEdge.MOD_ID);

    public static final RegistryObject<Item> KNIGHTS_HANDBOOK = ITEMS.register("knights_handbook",
            KnightsHandbookItem::new);

    public static final RegistryObject<Item> WOODEN_SPEAR = ITEMS.register("wooden_spear",
            () -> new SpearItem(3.2D, 128, 280, new Item.Properties()));
    public static final RegistryObject<Item> STONE_SPEAR = ITEMS.register("stone_spear",
            () -> new SpearItem(4.0D, 64, 485, new Item.Properties()));
    public static final RegistryObject<Item> IRON_SPEAR = ITEMS.register("iron_spear",
            () -> new SpearItem(4.8D, 32, 745, new Item.Properties()));
    public static final RegistryObject<Item> DIAMOND_SPEAR = ITEMS.register("diamond_spear",
            () -> new SpearItem(5.6D, 24, 1715, new Item.Properties()));
    public static final RegistryObject<Item> NETHERITE_SPEAR = ITEMS.register("netherite_spear",
            () -> new SpearItem(6.4D, 24, 2235, new Item.Properties().fireResistant()));
    public static final RegistryObject<Item> WOODEN_GE = ITEMS.register("wooden_ge",
            () -> new GeItem(com.sheralle.knightsedge.util.GeCombatMath.geBaseDamage(3.2D), 128, 280, new Item.Properties()));
    public static final RegistryObject<Item> STONE_GE = ITEMS.register("stone_ge",
            () -> new GeItem(com.sheralle.knightsedge.util.GeCombatMath.geBaseDamage(4.0D), 64, 485, new Item.Properties()));
    public static final RegistryObject<Item> IRON_GE = ITEMS.register("iron_ge",
            () -> new GeItem(com.sheralle.knightsedge.util.GeCombatMath.geBaseDamage(4.8D), 32, 745, new Item.Properties()));
    public static final RegistryObject<Item> DIAMOND_GE = ITEMS.register("diamond_ge",
            () -> new GeItem(com.sheralle.knightsedge.util.GeCombatMath.geBaseDamage(5.6D), 24, 1715, new Item.Properties()));
    public static final RegistryObject<Item> NETHERITE_GE = ITEMS.register("netherite_ge",
            () -> new GeItem(com.sheralle.knightsedge.util.GeCombatMath.geBaseDamage(6.4D), 24, 2235, new Item.Properties().fireResistant()));
    public static final RegistryObject<Item> WOODEN_SPEAR_SHAFT = ITEMS.register("wooden_spear_shaft",
            () -> new Item(new Item.Properties()));
    public static final RegistryObject<Item> STONE_SPEAR_SHAFT = ITEMS.register("stone_spear_shaft",
            () -> new Item(new Item.Properties()));
    public static final RegistryObject<Item> IRON_SPEAR_SHAFT = ITEMS.register("iron_spear_shaft",
            () -> new Item(new Item.Properties()));
    public static final RegistryObject<Item> DIAMOND_SPEAR_SHAFT = ITEMS.register("diamond_spear_shaft",
            () -> new Item(new Item.Properties()));
    public static final RegistryObject<Item> NETHERITE_SPEAR_SHAFT = ITEMS.register("netherite_spear_shaft",
            () -> new Item(new Item.Properties()));
    public static final RegistryObject<Item> KE_ADVANCEMENT_EMBLEM = ITEMS.register("ke_advancement_emblem",
            () -> new Item(new Item.Properties()));
    public static final RegistryObject<Item> BREAKING_BAD_ALCHEMIST_EMBLEM = ITEMS.register("breaking_bad_alchemist_emblem",
            () -> new Item(new Item.Properties()));
    public static final RegistryObject<Item> BIOWEAPON_ADVANCEMENT_EMBLEM = ITEMS.register("bioweapon_advancement_emblem",
            () -> new Item(new Item.Properties()));
    public static final RegistryObject<Item> VENOM_TEMPERING_EMBLEM = ITEMS.register("venom_tempering_emblem",
            () -> new Item(new Item.Properties()));

    private ModItems() {
    }

    public static void register(IEventBus eventBus) {
        ITEMS.register(eventBus);
    }
}
