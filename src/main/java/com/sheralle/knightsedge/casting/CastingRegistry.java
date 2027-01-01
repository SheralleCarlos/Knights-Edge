package com.sheralle.knightsedge.casting;

import com.sheralle.knightsedge.KnightsEdge;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.material.PushReaction;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.*;
import java.util.*;

public final class CastingRegistry {
    public enum Kind { BENCH, FURNACE, TABLE }
    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, KnightsEdge.MOD_ID);
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, KnightsEdge.MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, KnightsEdge.MOD_ID);
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(ForgeRegistries.MENU_TYPES, KnightsEdge.MOD_ID);
    public static final DeferredRegister<RecipeType<?>> TYPES = DeferredRegister.create(Registries.RECIPE_TYPE, KnightsEdge.MOD_ID);
    public static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS = DeferredRegister.create(ForgeRegistries.RECIPE_SERIALIZERS, KnightsEdge.MOD_ID);
    public static final RegistryObject<Block> BENCH = machine("stoneplate_workbench", Kind.BENCH);
    public static final RegistryObject<Block> FURNACE = machine("casting_furnace", Kind.FURNACE);
    public static final RegistryObject<Block> TABLE = machine("casting_table", Kind.TABLE);
    public static final RegistryObject<Block> FUEL_PORT = BLOCKS.register("casting_fuel_port", () -> new CastingFuelBlockV009(Block.Properties.of().strength(3.5F).dynamicShape().noOcclusion().pushReaction(PushReaction.BLOCK)));
    public static final RegistryObject<BlockEntityType<CastingFuelEntityV009>> FUEL_ENTITY = ENTITIES.register("casting_fuel_port", () -> BlockEntityType.Builder.of(CastingFuelEntityV009::new, FUEL_PORT.get()).build(null));
    public static final RegistryObject<Block> TANK = BLOCKS.register("casting_tank", () -> new CastingTankBlockV009(Block.Properties.of().strength(3.5F).dynamicShape().noOcclusion().pushReaction(PushReaction.BLOCK)));
    public static final RegistryObject<BlockEntityType<CastingTankEntityV009>> TANK_ENTITY = ENTITIES.register("casting_tank", () -> BlockEntityType.Builder.of(CastingTankEntityV009::new, TANK.get()).build(null));
    public static final RegistryObject<Block> COOLER = BLOCKS.register("casting_cooler", () -> new CastingCoolerBlockV009(Block.Properties.of().strength(3.5F).noOcclusion()));
    public static final RegistryObject<BlockEntityType<CastingCoolerEntityV009>> COOLER_ENTITY = ENTITIES.register("casting_cooler", () -> BlockEntityType.Builder.of(CastingCoolerEntityV009::new, COOLER.get()).build(null));
    public static final RegistryObject<Block> VALVE = BLOCKS.register("casting_valve",()->new CastingValveModuleBlockV035(Block.Properties.copy(Blocks.COPPER_BLOCK).strength(2).noOcclusion().pushReaction(PushReaction.BLOCK)));
    public static final RegistryObject<BlockEntityType<CastingValveModuleEntityV035>> VALVE_ENTITY = ENTITIES.register("casting_valve",()->BlockEntityType.Builder.of(CastingValveModuleEntityV035::new,VALVE.get()).build(null));
    public static final RegistryObject<Block> PIPE = BLOCKS.register("casting_pipe", () -> new CastingPipeBlock(Block.Properties.copy(Blocks.IRON_BLOCK).strength(2)));
    public static final RegistryObject<Block> CASING = BLOCKS.register("casting_casing", () -> new CastingCasingBlock(Block.Properties.of().strength(3.5F).dynamicShape().noOcclusion().pushReaction(PushReaction.BLOCK)));
    public static final RegistryObject<Block> RESERVATION = BLOCKS.register("casting_furnace_reservation", () -> new CastingReservationBlock(Block.Properties.of().strength(3.5F).noOcclusion().pushReaction(PushReaction.BLOCK)));
    public static final Map<CastingAssemblyLayout.Role,RegistryObject<Block>> MODULES = new EnumMap<>(CastingAssemblyLayout.Role.class);
    public static final RegistryObject<BlockEntityType<CastingModuleEntity>> MODULE_ENTITY;
    public static final RegistryObject<Item> FLUX = item("casting_flux", new Item.Properties());
    public static final RegistryObject<Item> MOLD = ITEMS.register("spearhead_mold", CastingMoldItem::new);
    public static final RegistryObject<Item> HAMMER = item("forge_hammer", new Item.Properties().durability(128));
    public static final Map<String, RegistryObject<Item>> HEADS = new LinkedHashMap<>();
    public static final Map<String, RegistryObject<Item>> GE_HEADS = new LinkedHashMap<>();
    public static final Map<Kind, RegistryObject<BlockEntityType<CastingMachineEntity>>> BE = new EnumMap<>(Kind.class);
    public static final Map<Kind, RegistryObject<MenuType<CastingMenu>>> MENU = new EnumMap<>(Kind.class);
    public static final RegistryObject<MenuType<CastingFurnacePanelV052>> FURNACE_PANEL=MENUS.register("casting_furnace_panel",()->IForgeMenuType.create(CastingFurnacePanelV052::new));
    public static final Map<CastingRecipe.Operation, RegistryObject<RecipeType<CastingRecipe>>> RECIPE = new EnumMap<>(CastingRecipe.Operation.class);
    public static final RegistryObject<RecipeSerializer<CountedShapedRecipe>> COUNTED_SHAPED =
        SERIALIZERS.register("counted_shaped", CountedShapedRecipe.Serializer::new);
    public static final RegistryObject<RecipeSerializer<AlloyMoldUpgradeRecipe>> ALLOY_MOLD_UPGRADE =
        SERIALIZERS.register("alloy_mold_upgrade", AlloyMoldUpgradeRecipe.Serializer::new);
    public static final RegistryObject<RecipeSerializer<AlloySpearAssemblyRecipe>> ALLOY_SPEAR_ASSEMBLY =
        SERIALIZERS.register("alloy_spear_assembly", () -> new SimpleCraftingRecipeSerializer<>(AlloySpearAssemblyRecipe::new));
    public static final RegistryObject<RecipeSerializer<AlloyGeAssemblyRecipe>> ALLOY_GE_ASSEMBLY =
        SERIALIZERS.register("alloy_ge_assembly", () -> new SimpleCraftingRecipeSerializer<>(AlloyGeAssemblyRecipe::new));
    static {
        for (CastingAssemblyLayout.Role role : CastingAssemblyLayout.Role.values()) {
            if(role==CastingAssemblyLayout.Role.CONTROLLER || role==CastingAssemblyLayout.Role.OUTLET)continue;
            String id="casting_"+switch(role){case MATERIAL->"material_port";case FLUX->"flux_port";case BELLOWS->"bellows";case GAUGE->"temperature_gauge";default->throw new IllegalStateException();};
            RegistryObject<Block> module=BLOCKS.register(id,()->new CastingModuleBlock(role,Block.Properties.copy(Blocks.STONE_BRICKS).dynamicShape().noOcclusion()));
            MODULES.put(role,module);ITEMS.register(id,()->new BlockItem(module.get(),new Item.Properties()));
        }
        MODULE_ENTITY=ENTITIES.register("casting_module",()->BlockEntityType.Builder.of(CastingModuleEntity::new,java.util.stream.Stream.concat(MODULES.values().stream().map(RegistryObject::get),java.util.stream.Stream.of(CASING.get())).toArray(Block[]::new)).build(null));
        for (String tier : List.of("wooden", "stone", "iron", "diamond", "netherite")) HEADS.put(tier, item(tier + "_spearhead", tier.equals("netherite") ? new Item.Properties().fireResistant() : new Item.Properties()));
        for (String tier : List.of("wooden", "stone", "iron", "diamond", "netherite")) GE_HEADS.put(tier, item(tier + "_gehead", tier.equals("netherite") ? new Item.Properties().fireResistant() : new Item.Properties()));
        for (Kind kind : Kind.values()) {
            String name = name(kind);
            RegistryObject<Block> block = block(kind);
            ITEMS.register(name, () -> new CastingMachineItem(block.get()));
            BE.put(kind, ENTITIES.register(name, () -> BlockEntityType.Builder.of((pos, state) -> new CastingMachineEntity(kind, pos, state), block.get()).build(null)));
            MENU.put(kind, MENUS.register(name, () -> IForgeMenuType.create((id, inventory, buf) -> new CastingMenu(id, inventory, kind, buf.readBlockPos()))));
        }
        ITEMS.register("casting_valve",()->new BlockItem(VALVE.get(),new Item.Properties().stacksTo(1)));
        ITEMS.register("casting_pipe", () -> new CastingPipeItem(PIPE.get(), new Item.Properties()));
        ITEMS.register("casting_fuel_port", () -> new BlockItem(FUEL_PORT.get(), new Item.Properties().stacksTo(1)));
        ITEMS.register("casting_tank", () -> new BlockItem(TANK.get(), new Item.Properties().stacksTo(1)));
        ITEMS.register("casting_cooler", () -> new BlockItem(COOLER.get(), new Item.Properties().stacksTo(1)));
        for (CastingRecipe.Operation op : CastingRecipe.Operation.values()) {
            RECIPE.put(op, TYPES.register(op.id, () -> new RecipeType<CastingRecipe>() { public String toString() { return "knights_edge:" + op.id; } }));
            SERIALIZERS.register(op.id, () -> new CastingRecipe.Serializer(op));
        }
    }
    private static RegistryObject<Block> machine(String id, Kind kind) {
        return BLOCKS.register(id, () -> {
            // Survival dismantling must retain the payload even without a pickaxe.
            Block.Properties props = Block.Properties.of().mapColor(net.minecraft.world.level.material.MapColor.STONE).strength(3.5F).noOcclusion().pushReaction(PushReaction.BLOCK);
            if (kind == Kind.TABLE) props = props.dynamicShape();
            if (kind == Kind.FURNACE) props = Block.Properties.of().mapColor(net.minecraft.world.level.material.MapColor.STONE).strength(3.5F).dynamicShape().noOcclusion().pushReaction(PushReaction.BLOCK).randomTicks();
            return new CastingMachineBlock(kind, props);
        });
    }
    private static RegistryObject<Item> item(String id, Item.Properties props) { return ITEMS.register(id, () -> new Item(props)); }
    public static RegistryObject<Block> block(Kind kind) { return switch (kind) { case BENCH -> BENCH; case FURNACE -> FURNACE; case TABLE -> TABLE; }; }
    public static String name(Kind kind) { return switch (kind) { case BENCH -> "stoneplate_workbench"; case FURNACE -> "casting_furnace"; case TABLE -> "casting_table"; }; }
    public static ResourceLocation id(String name) { return new ResourceLocation(KnightsEdge.MOD_ID, name); }
    public static void register(IEventBus bus) { BLOCKS.register(bus); ITEMS.register(bus); ENTITIES.register(bus); MENUS.register(bus); TYPES.register(bus); SERIALIZERS.register(bus); CastingNetwork.register(); bus.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, CastingRegistry::legacyAliases); }
    private static void legacyAliases(RegisterEvent event) {
        if (!event.getRegistryKey().equals(ForgeRegistries.Keys.ITEMS)) return;
        // Lookup-only migration, not an item entry: also covers old stacks imported into fresh worlds.
        ((ForgeRegistry<Item>) ForgeRegistries.ITEMS).addAlias(id("iron_plate"), new ResourceLocation("minecraft", "iron_ingot"));
    }
    private CastingRegistry() {}
}
