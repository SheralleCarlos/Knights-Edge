package com.sheralle.knightsedge.client.casting;

import com.mojang.blaze3d.vertex.PoseStack;
import com.sheralle.knightsedge.casting.*;
import java.util.*;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.block.model.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.model.*;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.data.ModelData;
import org.joml.Vector3f;

/** Native item-only cargo projection. Never constructs, loads, or changes a paid ledger/BE. */
public final class CastingTankItemModelsV009 {
    private record View(int amount,int capacity,boolean solid,int cold,int remelt,int material,CompoundTag identity) {}
    private record Read(CompoundTag payload,View view) {}
    private static final Map<ItemStack,Read> READS=new WeakHashMap<>();
    private static final RenderType LIQUID=RenderType.entityTranslucent(TextureAtlas.LOCATION_BLOCKS);
    private static final int TINT=779;
    public static void install(Map<ResourceLocation,BakedModel> models) {
        READS.clear();
        var key=new ModelResourceLocation(new ResourceLocation("knights_edge","casting_tank"),"inventory");
        var whiteKey=new ModelResourceLocation(new ResourceLocation("minecraft","white_concrete"),"inventory");
        BakedModel shell=models.get(key),white=models.get(whiteKey);
        if(shell==null || white==null)throw new IllegalStateException("Missing native tank item/white atlas model");
        models.put(key,new Shell(shell,white.getParticleIcon()));
    }
    public static int tint(ItemStack stack,int index) {
        if(index!=TINT)return -1;
        View view=read(stack);if(view==null)return -1;
        int color=CastingRenderGeometry.palette(view.material());
        return view.solid()?CastingRenderGeometry.shade(color,.35F+.65F*view.remelt()/100F):color;
    }
    private static View read(ItemStack stack) {
        CompoundTag tag=stack.getTag();
        if(tag==null || !tag.contains("CastingTankPayload",10))return null;
        CompoundTag payload=tag.getCompound("CastingTankPayload");
        // Bounds apply to the readonly payload, not unrelated item metadata.
        if(payload.sizeInBytes()>32768)return null;
        Read previous=READS.get(stack);
        if(previous!=null && previous.payload().equals(payload))return previous.view();
        View view;
        try{view=parse(payload);}catch(RuntimeException malformed){view=null;}
        if(READS.size()>=256){var keys=READS.keySet().iterator();if(keys.hasNext()){keys.next();keys.remove();}}
        READS.put(stack,new Read(payload.copy(),view));return view;
    }
    private static View parse(CompoundTag payload) {
        if(!payload.contains("Version",3) || payload.getInt("Version")!=1
            || payload.contains("QuarantinedPayload") || !payload.contains("Liquid",10))return null;
        CompoundTag liquid=payload.getCompound("Liquid");
        for(String key:new String[]{"Version","Capacity","Amount","ColdTicks","RemeltTicks"})
            if(!liquid.contains(key,3))return null;
        if(liquid.getInt("Version")!=1 || !liquid.contains("Phase",8)
            || !liquid.contains("LastSentTick",4) || !liquid.contains("LastReceivedTick",4))return null;
        int capacity=liquid.getInt("Capacity"),amount=liquid.getInt("Amount");
        int cold=liquid.getInt("ColdTicks"),remelt=liquid.getInt("RemeltTicks");
        String phase=liquid.getString("Phase");boolean solid=phase.equals("SOLID");
        if(capacity!=200 && capacity!=400 || amount<0 || amount>capacity || cold<0 || cold>600
            || remelt<0 || remelt>=100 || !solid && !phase.equals("LIQUID")
            || !solid && (cold>=600 || remelt!=0))return null;
        if(amount==0)return null; // Empty cargo has no fluid geometry.
        if(!liquid.contains("Identity",10))return null;
        CompoundTag identity=liquid.getCompound("Identity");
        if(!identity.contains("Content",8) || !identity.contains("ActualRaw",10) || !identity.contains("Threshold",3))return null;
        int material=CastingVisualState.material(identity.getString("Content"));
        int threshold=switch(material){case 1->200;case 2->500;case 3->900;case 4->1200;case 5->1500;default->-1;};
        CompoundTag raw=identity.getCompound("ActualRaw");
        if(material==0 || identity.getInt("Threshold")!=threshold || raw.sizeInBytes()>16384
            || !raw.contains("id",8) || !raw.contains("Count",1) || raw.getByte("Count")!=1)return null;
        ItemStack actual=ItemStack.of(raw);if(actual.isEmpty() || actual.getCount()!=1)return null;
        return new View(amount,capacity,solid,cold,remelt,material,identity.copy());
    }
    private static final class Shell extends BakedModelWrapper<BakedModel> {
        private final ItemOverrides overrides;
        Shell(BakedModel original,TextureAtlasSprite sprite) {
            super(original);
            overrides=new ItemOverrides() {
                private final Map<View,BakedModel> cache=new LinkedHashMap<>(32,.75F,true) {
                    protected boolean removeEldestEntry(Map.Entry<View,BakedModel> entry){return size()>128;}
                };
                public BakedModel resolve(BakedModel model,ItemStack stack,ClientLevel level,LivingEntity entity,int seed) {
                    View view=read(stack);if(view==null)return Shell.this;
                    return cache.computeIfAbsent(view,key->new Combined(originalModel,fluid(sprite,key)));
                }
            };
        }
        public ItemOverrides getOverrides(){return overrides;}
        public BakedModel applyTransform(ItemDisplayContext context,PoseStack pose,boolean left) {
            originalModel.applyTransform(context,pose,left);return this;
        }
    }
    private static BakedModel fluid(TextureAtlasSprite sprite,View view) {
        var result=new SimpleBakedModel.Builder(false,true,true,ItemTransforms.NO_TRANSFORMS,ItemOverrides.EMPTY).particle(sprite);
        var bounds=CastingPresentationV009.itemTankPool(view.amount());
        FaceBakery bakery=new FaceBakery();
        for(Direction face:Direction.values()) {
            BakedQuad quad=bakery.bakeQuad(new Vector3f((float)bounds.minX,(float)bounds.minY,(float)bounds.minZ),new Vector3f((float)bounds.maxX,(float)bounds.maxY,(float)bounds.maxZ),
                new BlockElementFace(null,TINT,"cargo",new BlockFaceUV(new float[]{0,0,16,16},0)),
                sprite,face,BlockModelRotation.X0_Y0,null,view.solid(),new ResourceLocation("knights_edge","casting_tank"));
            if(!view.solid()) {
                int[] vertices=quad.getVertices().clone();int stride=vertices.length/4;
                for(int i=0;i<4;i++)vertices[i*stride+6]=LightTexture.FULL_BRIGHT;
                quad=new BakedQuad(vertices,TINT,face,sprite,false,quad.hasAmbientOcclusion());
            }
            result.addUnculledFace(quad);
        }
        return new Fluid(result.build());
    }
    private static final class Fluid extends BakedModelWrapper<BakedModel> {
        Fluid(BakedModel original){super(original);}
        public List<RenderType> getRenderTypes(ItemStack stack,boolean fabulous){return List.of(LIQUID);}
        public List<BakedModel> getRenderPasses(ItemStack stack,boolean fabulous){return List.of(this);}
    }
    private static final class Combined extends BakedModelWrapper<BakedModel> {
        private final BakedModel fluid;
        Combined(BakedModel shell,BakedModel fluid){super(shell);this.fluid=fluid;}
        public BakedModel applyTransform(ItemDisplayContext context,PoseStack pose,boolean left) {
            originalModel.applyTransform(context,pose,left);return this;
        }
        public ItemOverrides getOverrides(){return ItemOverrides.EMPTY;}
        public List<BakedModel> getRenderPasses(ItemStack stack,boolean fabulous) {
            List<BakedModel> passes=new ArrayList<>(originalModel.getRenderPasses(stack,fabulous));
            passes.add(fluid);return List.copyOf(passes);
        }
        public List<BakedQuad> getQuads(BlockState state,Direction side,RandomSource random) {
            List<BakedQuad> quads=new ArrayList<>(originalModel.getQuads(state,side,random));
            quads.addAll(fluid.getQuads(state,side,random));return List.copyOf(quads);
        }
        public List<BakedQuad> getQuads(BlockState state,Direction side,RandomSource random,ModelData data,RenderType type) {
            List<BakedQuad> quads=new ArrayList<>(originalModel.getQuads(state,side,random,data,type));
            if(type==null || type==LIQUID)quads.addAll(fluid.getQuads(state,side,random,data,type));return List.copyOf(quads);
        }
    }
    private CastingTankItemModelsV009(){}
}
