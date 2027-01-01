package com.sheralle.knightsedge.client.casting;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.casting.*;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class CastingClient {
    @SubscribeEvent public static void geometry(ModelEvent.RegisterGeometryLoaders event) { event.register("casting_furnace_complete", new CastingFurnaceGeometry.Loader());event.register("casting_modular_complete",new CastingModuleGeometry.Loader());event.register("casting_frozen",new CastingFrozenModelsV009.Loader());event.register("casting_world_wall",new CastingWallModelsV009.Loader());event.register("casting_furnace_bank",new CastingFurnaceModelsV009.Loader()); }
    @SubscribeEvent public static void additionalModels(ModelEvent.RegisterAdditional event) {
        CastingReceiverRendererV009.prepare();
        event.register(CastingWallModelsV009.BANK);
        event.register(CastingFurnaceModelsV009.BANK);
        for(int i=0;i<4;i++)event.register(CastingValveModuleRendererV039.model(i));
        CastingPresentationV009.prepare();
        CastingWorldContextV009.presentationListeners(CastingPresentationV009::invalidate,CastingPresentationV009::forget);
        for(String name:java.util.List.of("mold","mold_gehead","mold_alloy_trim","cast_wooden","cast_stone","cast_iron","cast_diamond","cast_netherite","module_bellows","module_material","module_flux"))
            event.register(new net.minecraft.resources.ResourceLocation("knights_edge","block/casting/"+name));
        event.register(new net.minecraft.resources.ResourceLocation("knights_edge", "block/casting_furnace_grate"));
        event.register(new net.minecraft.resources.ResourceLocation("knights_edge", "block/casting_pipe_terminal_spout"));
        for(String name:java.util.List.of("casting_module_grate","casting_module_bellows")){
            if(net.minecraft.client.Minecraft.getInstance().getResourceManager().getResource(new net.minecraft.resources.ResourceLocation("knights_edge","models/block/"+name+".json")).isPresent())event.register(new net.minecraft.resources.ResourceLocation("knights_edge","block/"+name));
        }
    }
    @SubscribeEvent public static void frozenItems(ModelEvent.ModifyBakingResult event) {
        var models=event.getModels();
        CastingWallModelsV009.install(models);
        CastingValveModuleRendererV039.install(models);
        CastingTankItemModelsV009.install(models);
        CastingLowAdapterModelsV018.install(models);
        var aliases=java.util.Map.of(
            "casting_bellows","module_bellows","casting_material_port","module_material",
            "casting_flux_port","module_flux");
        aliases.forEach((item,model)->{
            var baked=models.get(new net.minecraft.resources.ResourceLocation("knights_edge","block/casting/"+model));
            if(baked==null)throw new IllegalStateException("Missing frozen casting item "+model);
            models.put(new net.minecraft.client.resources.model.ModelResourceLocation(new net.minecraft.resources.ResourceLocation("knights_edge",item),"inventory"),baked);
        });
        var moldSpear=models.get(new net.minecraft.resources.ResourceLocation("knights_edge","block/casting/mold"));
        var moldGe=models.get(new net.minecraft.resources.ResourceLocation("knights_edge","block/casting/mold_gehead"));
        var moldAlloyTrim=models.get(new net.minecraft.resources.ResourceLocation("knights_edge","block/casting/mold_alloy_trim"));
        if(moldSpear==null || moldGe==null || moldAlloyTrim==null)throw new IllegalStateException("Missing mold models (spearhead/gehead/alloy_trim)");
        var moldSpearAlloy=compositeMold(moldSpear,moldAlloyTrim);
        var moldGeAlloy=compositeMold(moldGe,moldAlloyTrim);
        models.put(new net.minecraft.client.resources.model.ModelResourceLocation(new net.minecraft.resources.ResourceLocation("knights_edge","spearhead_mold"),"inventory"),
            new net.minecraftforge.client.model.BakedModelWrapper<net.minecraft.client.resources.model.BakedModel>(moldSpear){
                private final net.minecraft.client.renderer.block.model.ItemOverrides overrides=new net.minecraft.client.renderer.block.model.ItemOverrides(){
                    @Override public net.minecraft.client.resources.model.BakedModel resolve(net.minecraft.client.resources.model.BakedModel original,net.minecraft.world.item.ItemStack stack,net.minecraft.client.multiplayer.ClientLevel level,net.minecraft.world.entity.LivingEntity entity,int seed){
                        boolean ge=CastingRegistry.id("gehead").equals(CastingMoldItem.type(stack));
                        boolean alloy=AlloyReinforcement.hasFlag(stack);
                        return ge?(alloy?moldGeAlloy:moldGe):(alloy?moldSpearAlloy:moldSpear);
                    }
                };
                @Override public net.minecraft.client.renderer.block.model.ItemOverrides getOverrides(){return overrides;}
            });
    }
    private static net.minecraft.client.resources.model.BakedModel compositeMold(
            net.minecraft.client.resources.model.BakedModel base,
            net.minecraft.client.resources.model.BakedModel trim){
        return new net.minecraftforge.client.model.BakedModelWrapper<net.minecraft.client.resources.model.BakedModel>(base){
            @Override public net.minecraft.client.resources.model.BakedModel applyTransform(
                    net.minecraft.world.item.ItemDisplayContext ctx,
                    com.mojang.blaze3d.vertex.PoseStack pose,
                    boolean left){
                base.applyTransform(ctx,pose,left);
                return this;
            }
            @Override public java.util.List<net.minecraft.client.resources.model.BakedModel> getRenderPasses(
                    net.minecraft.world.item.ItemStack stack, boolean fabulous){
                return java.util.List.of(this);
            }
            @Override public java.util.List<net.minecraft.client.renderer.block.model.BakedQuad> getQuads(
                    net.minecraft.world.level.block.state.BlockState state,
                    net.minecraft.core.Direction side,
                    net.minecraft.util.RandomSource rand){
                var a=base.getQuads(state,side,rand);
                var b=trim.getQuads(state,side,rand);
                if(b.isEmpty())return a;
                if(a.isEmpty())return b;
                var out=new java.util.ArrayList<net.minecraft.client.renderer.block.model.BakedQuad>(a.size()+b.size());
                out.addAll(a);out.addAll(b);return out;
            }
            @Override public java.util.List<net.minecraft.client.renderer.block.model.BakedQuad> getQuads(
                    net.minecraft.world.level.block.state.BlockState state,
                    net.minecraft.core.Direction side,
                    net.minecraft.util.RandomSource rand,
                    net.minecraftforge.client.model.data.ModelData data,
                    net.minecraft.client.renderer.RenderType renderType){
                var a=base.getQuads(state,side,rand,data,renderType);
                var b=trim.getQuads(state,side,rand,data,renderType);
                if(b.isEmpty())return a;
                if(a.isEmpty())return b;
                var out=new java.util.ArrayList<net.minecraft.client.renderer.block.model.BakedQuad>(a.size()+b.size());
                out.addAll(a);out.addAll(b);return out;
            }
        };
    }
    @SubscribeEvent public static void baked(ModelEvent.BakingCompleted event) { CastingQuadBatchV009.clear(); }
    @SubscribeEvent public static void itemColors(net.minecraftforge.client.event.RegisterColorHandlersEvent.Item event) {
        event.register(CastingTankItemModelsV009::tint,CastingRegistry.TANK.get());
    }
    @SubscribeEvent public static void reload(net.minecraftforge.client.event.RegisterClientReloadListenersEvent event) { event.registerReloadListener(new CastingInputGeometry());event.registerReloadListener(new CastingRawRendererV009());event.registerReloadListener(new CastingAssemblyLayout(true));event.registerReloadListener(new CastingHollow(true));event.registerReloadListener(new CastingModularVisuals()); }
    @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
        CastingWorldContextV009.clientWorldExecutor(action->{
            var client=net.minecraft.client.Minecraft.getInstance();
            if(client.isSameThread())action.run();else client.execute(action);
        });
        event.enqueueWork(() -> {CastingRegistry.MENU.values().forEach(type -> MenuScreens.register(type.get(), CastingScreen::new));MenuScreens.register(CastingRegistry.FURNACE_PANEL.get(),CastingFurnacePanelScreenV052::new);}); }
    @SubscribeEvent public static void renderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(CastingRegistry.BE.get(CastingRegistry.Kind.BENCH).get(), CastingBenchRendererV001::new);
        event.registerBlockEntityRenderer(CastingRegistry.BE.get(CastingRegistry.Kind.FURNACE).get(), CastingNeedleRenderer::new);
        event.registerBlockEntityRenderer(CastingRegistry.BE.get(CastingRegistry.Kind.TABLE).get(), CastingTableRenderer::new);
        event.registerBlockEntityRenderer(CastingRegistry.MODULE_ENTITY.get(), CastingModuleRenderer::new);
        event.registerBlockEntityRenderer(CastingRegistry.COOLER_ENTITY.get(), CastingReceiverRendererV009::new);
        event.registerBlockEntityRenderer(CastingRegistry.FUEL_ENTITY.get(), CastingFurnaceRendererV009::new);
        event.registerBlockEntityRenderer(CastingRegistry.TANK_ENTITY.get(), CastingTankRendererV009::new);
        event.registerBlockEntityRenderer(CastingRegistry.VALVE_ENTITY.get(),CastingValveModuleRendererV039::new);
    }
    @SubscribeEvent public static void overlays(net.minecraftforge.client.event.RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("casting_readout",(gui,graphics,partial,width,height)->CastingReadoutV009.draw(graphics,width,height));
    }
    @SubscribeEvent public static void shaders(net.minecraftforge.client.event.RegisterShadersEvent event) throws java.io.IOException {
        event.registerShader(new net.minecraft.client.renderer.ShaderInstance(
                event.getResourceProvider(),
                new net.minecraft.resources.ResourceLocation(KnightsEdge.MOD_ID, "casting_molten"),
                com.mojang.blaze3d.vertex.DefaultVertexFormat.NEW_ENTITY), CastingMoltenFluidV046::setShader);
    }
    private CastingClient() {}
}
