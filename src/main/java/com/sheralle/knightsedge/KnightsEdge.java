package com.sheralle.knightsedge;

import com.sheralle.knightsedge.client.KnightsEdgeClient;
import com.sheralle.knightsedge.config.KnightsEdgeConfig;
import com.sheralle.knightsedge.event.AcidCorrosionEvents;
import com.sheralle.knightsedge.event.CausticSelfTrialAdvancementEvents;
import com.sheralle.knightsedge.event.CausticPoisonPotionEvents;
import com.sheralle.knightsedge.event.DoubleEdgedEvents;
import com.sheralle.knightsedge.event.CombatEnchantmentEvents;
import com.sheralle.knightsedge.event.StanceEvents;
import com.sheralle.knightsedge.event.SpearActiveSkillEvents;
import com.sheralle.knightsedge.event.KnightsEdgeCommandEvents;
import com.sheralle.knightsedge.event.KnightsHandbookEvents;
import com.sheralle.knightsedge.event.SpearCombatEvents;
import com.sheralle.knightsedge.event.PoisonCauldronEvents;
import com.sheralle.knightsedge.event.PoisonCauldronItemEntityEvents;
import com.sheralle.knightsedge.event.SpearPoisonEvents;
import com.sheralle.knightsedge.event.SpearPoisonRefillEvents;
import com.sheralle.knightsedge.event.SpearVenomTemperingEvents;
import com.sheralle.knightsedge.event.UndeadRepairEvents;
import com.sheralle.knightsedge.network.GeHeavySmashNetwork;
import com.sheralle.knightsedge.network.KnightsEdgeNetwork;
import com.sheralle.knightsedge.network.StanceNetwork;
import com.sheralle.knightsedge.network.PhalanxNetwork;
import com.sheralle.knightsedge.network.ShieldSpearNetwork;
import com.sheralle.knightsedge.network.SpearThrustNetwork;
import com.sheralle.knightsedge.event.GeHeavySmashEvents;
import com.sheralle.knightsedge.event.PhantomFlurryEvents;
import com.sheralle.knightsedge.event.RidingSurgeEvents;
import com.sheralle.knightsedge.event.SpearThrustEvents;
import com.sheralle.knightsedge.network.PhantomFlurryNetwork;
import com.sheralle.knightsedge.network.RidingSurgeNetwork;
import com.sheralle.knightsedge.registry.ModBlockItems;
import com.sheralle.knightsedge.registry.ModBlocks;
import com.sheralle.knightsedge.registry.ModEnchantments;
import com.sheralle.knightsedge.registry.ModCreativeTabs;
import com.sheralle.knightsedge.registry.ModItems;
import com.sheralle.knightsedge.registry.ModMobEffects;
import com.sheralle.knightsedge.registry.ModPotions;
import com.sheralle.knightsedge.registry.ModSounds;
import net.minecraftforge.common.MinecraftForge;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(KnightsEdge.MOD_ID)
public class KnightsEdge {
    public static final String MOD_ID = "knights_edge";

    public KnightsEdge(FMLJavaModLoadingContext context) {
        KnightsEdgeNetwork.register();
        StanceNetwork.register();
        PhalanxNetwork.register();
        ShieldSpearNetwork.register();
        SpearThrustNetwork.register();
        SpearThrustNetwork.setServerReceiver(SpearThrustEvents::handleInput);
        GeHeavySmashNetwork.register();
        GeHeavySmashNetwork.setServerReceiver(GeHeavySmashEvents::handleInput);
        RidingSurgeNetwork.register();
        RidingSurgeEvents ridingSurgeEvents = new RidingSurgeEvents();
        RidingSurgeNetwork.setServerReceiver(ridingSurgeEvents::handleCast);
        PhantomFlurryNetwork.register();
        PhantomFlurryEvents phantomFlurryEvents = new PhantomFlurryEvents();
        PhantomFlurryNetwork.setServerReceiver(phantomFlurryEvents::handleCast);
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> KnightsEdgeClient::init);
        IEventBus modEventBus = context.getModEventBus();
        com.sheralle.knightsedge.casting.CastingRegistry.register(modEventBus);
        ModBlocks.register(modEventBus);
        ModBlockItems.register(modEventBus);
        ModItems.register(modEventBus);
        ModEnchantments.register(modEventBus);
        ModMobEffects.register(modEventBus);
        ModPotions.register(modEventBus);
        ModSounds.register(modEventBus);
        ModCreativeTabs.register(modEventBus);
        context.registerConfig(ModConfig.Type.COMMON, KnightsEdgeConfig.COMMON_SPEC, KnightsEdgeConfig.COMMON_CONFIG_FILE_NAME);
        MinecraftForge.EVENT_BUS.register(new AcidCorrosionEvents());
        MinecraftForge.EVENT_BUS.register(new CausticSelfTrialAdvancementEvents());
        MinecraftForge.EVENT_BUS.register(new CausticPoisonPotionEvents());
        MinecraftForge.EVENT_BUS.register(new DoubleEdgedEvents());
        MinecraftForge.EVENT_BUS.register(new CombatEnchantmentEvents());
        MinecraftForge.EVENT_BUS.register(new StanceEvents());
        MinecraftForge.EVENT_BUS.register(new SpearActiveSkillEvents(
                player -> !StanceEvents.blocksOtherSkills(player),
                stack -> EnchantmentHelper.getItemEnchantmentLevel(ModEnchantments.BALANCE.get(), stack)));
        MinecraftForge.EVENT_BUS.register(new KnightsEdgeCommandEvents());
        MinecraftForge.EVENT_BUS.register(new KnightsHandbookEvents());
        MinecraftForge.EVENT_BUS.register(new SpearCombatEvents());
        MinecraftForge.EVENT_BUS.register(new PoisonCauldronEvents());
        MinecraftForge.EVENT_BUS.register(new PoisonCauldronItemEntityEvents());
        MinecraftForge.EVENT_BUS.register(new SpearPoisonEvents());
        MinecraftForge.EVENT_BUS.register(new SpearPoisonRefillEvents());
        MinecraftForge.EVENT_BUS.register(new SpearVenomTemperingEvents());
        MinecraftForge.EVENT_BUS.register(new UndeadRepairEvents());
        MinecraftForge.EVENT_BUS.register(ridingSurgeEvents);
        MinecraftForge.EVENT_BUS.register(phantomFlurryEvents);
    }
}
