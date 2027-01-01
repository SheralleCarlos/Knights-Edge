package com.sheralle.knightsedge.client.casting;

import com.sheralle.knightsedge.casting.*;
import java.util.*;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.*;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.data.*;

/** Pure metadata ModelData selection; chunk workers never request a world chunk or block entity. */
final class CastingLowAdapterModelsV018 {
    private static final ModelProperty<Projection> PROJECTION=new ModelProperty<>();
    private record Projection(CastingWorldContextV009.Binding binding,int slot){}
    private static final class Wrapper extends BakedModelWrapper<BakedModel>{
        private final CastingFurnaceModelsV009.Bank bank;
        Wrapper(BakedModel source,CastingFurnaceModelsV009.Bank bank){super(source);this.bank=bank;}
        public ModelData getModelData(BlockAndTintGetter getter,BlockPos pos,BlockState state,ModelData data){
            ModelData inherited=super.getModelData(getter,pos,state,data);
            var binding=CastingWorldContextV009.binding(getter,pos);
            int slot=binding==null || binding.adapter==null?-1:binding.adapter.slot(pos);
            return slot<0?inherited:inherited.derive().with(PROJECTION,new Projection(binding,slot)).build();
        }
        public List<BakedQuad> getQuads(BlockState state,Direction side,RandomSource random,ModelData data,RenderType layer){
            var projection=data.get(PROJECTION);
            if(projection==null || !projection.binding().active())return super.getQuads(state,side,random,data,layer);
            if(side!=null)return List.of();var b=projection.binding();
            return bank.group(b.layout.height(),b.tank,b.layout.front(),b.layout.mirrored(),"low_"+b.adapter.kind()+"_"+projection.slot());
        }
    }
    static void install(Map<ResourceLocation,BakedModel> models){
        if(!(models.get(CastingFurnaceModelsV009.BANK) instanceof CastingFurnaceModelsV009.Bank bank))throw new IllegalStateException("Missing low adapter bank");
        for(var entry:List.copyOf(models.entrySet()))if(entry.getKey() instanceof ModelResourceLocation key && key.getNamespace().equals("knights_edge")
            && key.getPath().equals("casting_pipe") && !key.getVariant().equals("inventory"))models.put(entry.getKey(),new Wrapper(entry.getValue(),bank));
    }
    private CastingLowAdapterModelsV018(){}
}
