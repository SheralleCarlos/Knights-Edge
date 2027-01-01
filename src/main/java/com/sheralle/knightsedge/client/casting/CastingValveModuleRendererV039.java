package com.sheralle.knightsedge.client.casting;

import com.mojang.blaze3d.vertex.PoseStack;
import com.sheralle.knightsedge.casting.*;
import java.util.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.block.model.*;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.*;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.model.BakedModelWrapper;
import org.joml.Quaternionf;

/** Actual copper mesh, UV wear and marker. D4/reload baking once; real blockstate pose only. */
public final class CastingValveModuleRendererV039 implements BlockEntityRenderer<CastingValveModuleEntityV035> {
    private record Key(Direction front,boolean mirror){}
    private record Posed(List<BakedQuad> quads,Vec3 pivot,List<Quaternionf> rotations){}
    private static volatile Map<Key,Posed> WORLD=Map.of();
    public static ResourceLocation model(int index){return new ResourceLocation("knights_edge","block/casting/valve_pose_"+index);}
    public CastingValveModuleRendererV039(BlockEntityRendererProvider.Context context){}
    public static void install(Map<ResourceLocation,BakedModel> models){
        List<BakedModel> items=new ArrayList<>();
        for(int i=0;i<4;i++){var m=models.get(model(i));if(m==null)throw new IllegalStateException("Missing authored optional valve model");items.add(m);}
        List<BakedQuad> closed=new ArrayList<>(items.get(0).getQuads(null,null,RandomSource.create(0)));
        for(Direction side:Direction.values())closed.addAll(items.get(0).getQuads(null,side,RandomSource.create(0)));
        Map<Key,Posed> world=new HashMap<>();
        Vec3 pivot=CastingValveModuleGeometryV039.pivot(),axis=CastingValveModuleGeometryV039.axis();
        for(Direction front:Direction.Plane.HORIZONTAL)for(boolean mirror:new boolean[]{false,true}){
            List<BakedQuad> quads=new ArrayList<>();for(var q:closed)quads.add(CastingFurnaceModelsV009.transform(q,front,mirror));
            Vec3 p=CastingWallDataV009.point(pivot,front,mirror);
            Vec3 a=CastingWallDataV009.point(axis,front,mirror).subtract(CastingWallDataV009.point(Vec3.ZERO,front,mirror)).scale(mirror?-1:1);
            List<Quaternionf> rotations=new ArrayList<>();for(int step=-1;step<=31;step++)rotations.add(new Quaternionf().rotationAxis((float)(step*Math.PI/60),(float)a.x,(float)a.y,(float)a.z));
            world.put(new Key(front,mirror),new Posed(List.copyOf(quads),p,List.copyOf(rotations)));
        }
        WORLD=Map.copyOf(world);
        var base=items.get(0);
        models.put(new ModelResourceLocation(new ResourceLocation("knights_edge","casting_valve"),"inventory"),new BakedModelWrapper<BakedModel>(base){
            private final ItemOverrides overrides=new ItemOverrides(){
                public BakedModel resolve(BakedModel original,ItemStack stack,ClientLevel level,LivingEntity entity,int seed){
                    if(!stack.hasTag() || !stack.getTag().contains("ValveMechanism",10))return base;
                    var tag=stack.getTag().getCompound("ValveMechanism");if(tag.sizeInBytes()>1024)return base;
                    try{return items.get(CastingValveControlV032.read(tag).index());}catch(IllegalArgumentException invalid){return base;}
                }
            };
            public ItemOverrides getOverrides(){return overrides;}
        });
    }
    public void render(CastingValveModuleEntityV035 module,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        var state=module.getBlockState();
        var value=WORLD.get(new Key(state.getValue(CastingValveModuleBlockV035.FACING),state.getValue(CastingValveModuleBlockV035.MIRRORED)));
        if(value==null)return;
        int index=state.getValue(CastingValveModuleBlockV035.POSE);
        pose.pushPose();pose.translate(value.pivot().x,value.pivot().y,value.pivot().z);
        pose.mulPose(value.rotations().get(index));pose.translate(-value.pivot().x,-value.pivot().y,-value.pivot().z);
        var output=buffers.getBuffer(RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_BLOCKS));
        CastingQuadBatchV009.draw(output,pose.last(),value.quads(),light,overlay);
        pose.popPose();
    }
}
