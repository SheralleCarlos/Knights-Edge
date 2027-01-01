package com.sheralle.knightsedge.registry;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.enchantment.DoubleEdgedEnchantment;
import com.sheralle.knightsedge.enchantment.StanceEnchantment;
import com.sheralle.knightsedge.enchantment.WarSpiritEnchantment;
import com.sheralle.knightsedge.enchantment.FayuEnchantment;
import com.sheralle.knightsedge.enchantment.BalanceEnchantment;
import com.sheralle.knightsedge.enchantment.RidingSurgeEnchantment;
import com.sheralle.knightsedge.enchantment.LightweightEnchantment;
import com.sheralle.knightsedge.enchantment.UndeadRepairEnchantment;
import com.sheralle.knightsedge.enchantment.VenomousEnchantment;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModEnchantments {
    public static final DeferredRegister<Enchantment> ENCHANTMENTS =
            DeferredRegister.create(ForgeRegistries.ENCHANTMENTS, KnightsEdge.MOD_ID);

    public static final RegistryObject<Enchantment> UNDEAD_REPAIR = ENCHANTMENTS.register(
            "undead_repair",
            UndeadRepairEnchantment::new
    );

    public static final RegistryObject<Enchantment> VENOMOUS = ENCHANTMENTS.register(
            "venomous",
            VenomousEnchantment::new
    );

    public static final RegistryObject<Enchantment> LIGHTWEIGHT = ENCHANTMENTS.register(
            "lightweight",
            LightweightEnchantment::new
    );

    public static final RegistryObject<Enchantment> DOUBLE_EDGED = ENCHANTMENTS.register(
            "double_edged",
            DoubleEdgedEnchantment::new
    );

    public static final RegistryObject<Enchantment> STANCE = ENCHANTMENTS.register("stance", StanceEnchantment::new);
    public static final RegistryObject<Enchantment> WAR_SPIRIT = ENCHANTMENTS.register("war_spirit", WarSpiritEnchantment::new);
    public static final RegistryObject<Enchantment> FAYU = ENCHANTMENTS.register("fayu", FayuEnchantment::new);
    public static final RegistryObject<Enchantment> BALANCE = ENCHANTMENTS.register("balance", BalanceEnchantment::new);
    public static final RegistryObject<Enchantment> RIDING_SURGE = ENCHANTMENTS.register("riding_surge", RidingSurgeEnchantment::new);

    private ModEnchantments() {
    }

    public static void register(IEventBus eventBus) {
        ENCHANTMENTS.register(eventBus);
    }
}
