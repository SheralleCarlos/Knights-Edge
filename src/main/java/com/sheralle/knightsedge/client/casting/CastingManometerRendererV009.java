package com.sheralle.knightsedge.client.casting;

import com.mojang.blaze3d.vertex.PoseStack;
import com.sheralle.knightsedge.casting.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.Util;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/** Only accepted gas pressure and the separate factory charge drive these two communicating limbs. */
final class CastingManometerRendererV009 {
    private static final int MASK_UP = 1, MASK_DOWN = 2, MASK_NORTH = 4, MASK_SOUTH = 8, MASK_WEST = 16, MASK_EAST = 32;
    private static final int ALL_FACES = MASK_UP | MASK_DOWN | MASK_NORTH | MASK_SOUTH | MASK_WEST | MASK_EAST;

    private record Key(int height,double pressure,double referencePressure,double volume) {}
    private static final class SmoothedFill {
        double value;
        long lastMs;
        SmoothedFill(double initial,long nowMs){value=initial;lastMs=nowMs;}
    }
    private static final Map<Key,CastingManometerV009.Reading> CACHE=new LinkedHashMap<>(64,.75F,true){
        protected boolean removeEldestEntry(Map.Entry<Key,CastingManometerV009.Reading> e){return size()>64;}
    };
    private static final Map<Long,SmoothedFill> FILL_STATE=new LinkedHashMap<>(128,.75F,true){
        protected boolean removeEldestEntry(Map.Entry<Long,SmoothedFill> e){return size()>128;}
    };
    private static double smoothFill(long posKey,double target){
        long now=Util.getMillis();
        SmoothedFill state=FILL_STATE.get(posKey);
        if(state==null){
            state=new SmoothedFill(target,now);
            FILL_STATE.put(posKey,state);
            return target;
        }
        double dt=Math.max(0.0,Math.min(0.25,(now-state.lastMs)/1000.0));
        state.lastMs=now;
        double delta=target-state.value;
        if(Math.abs(delta)<0.001){
            state.value=target;
        }else{
            double maxStep=Math.max(0.002,dt*0.72);
            double ease=delta*(1.0-Math.exp(-dt*3.8));
            double step=Math.abs(ease)>maxStep?Math.copySign(maxStep,delta):ease;
            if(Math.abs(step)>=Math.abs(delta))state.value=target;
            else state.value+=step;
        }
        return Math.max(0.0,Math.min(1.0,state.value));
    }
    static CastingManometerV009.Reading reading(CompoundTag view,int height){
        var meter=CastingArtDataV009.data().presentation().manometers().get(height);
        var gas=view.getCompound("Gas");var charge=gas.getCompound("MeasurementLiquid");
        if(meter==null || !view.getBoolean("GasBound") || !CastingProcessV009.validMeasurement(charge) || !charge.getBoolean("Initialized"))return null;
        Key key=new Key(height,gas.getDouble("AbsoluteKPa"),gas.getInt("Version")>=2?gas.getDouble("ReferenceKPa"):CastingManometerV009.REFERENCE_KPA,charge.getDouble("VolumeUnits"));
        return CACHE.computeIfAbsent(key,k->CastingManometerV009.solve(meter.geometry(),k.pressure(),k.referencePressure(),k.volume()));
    }
    static void draw(CompoundTag view,int height,PoseStack pose,MultiBufferSource buffers,int light){
        draw(null,0L,null,view,height,pose,buffers,light);
    }
    static void draw(long posKey,CompoundTag view,int height,PoseStack pose,MultiBufferSource buffers,int light){
        draw(null,posKey,null,view,height,pose,buffers,light);
    }
    static void draw(CastingFuelEntityV009 owner,long posKey,CastingStructureV009.Layout plan,CompoundTag view,int height,PoseStack pose,MultiBufferSource buffers,int light){
        var meter=CastingArtDataV009.data().presentation().manometers().get(height);
        if(meter==null || view.getBoolean("Invalid"))return;
        var sight=meter.reference().stream().max(java.util.Comparator.comparingDouble(b->b.maxZ)).orElseThrow();
        var side=meter.reference().stream().min(java.util.Comparator.comparingDouble(b->b.minX)).orElse(null);
        var read=reading(view,height);
        if(read!=null && read.range()!=CastingManometerV009.Range.CHARGE_INCOMPATIBLE){
            for(AABB box:meter.well())water(box,read.wellY(),pose,buffers,light);
            for(AABB box:meter.connectors())water(box,box.maxY,pose,buffers,light);
        }
        double amount=Math.max(0.0,view.getInt("Amount"));
        double capacity=Math.max(1.0,view.getInt("Capacity"));
        double targetFill=Math.max(0.0,Math.min(1.0,amount/capacity));
        double fill=smoothFill(posKey,targetFill);
        if(fill<=0.002)return;

        int activePhase=(view.getInt("CrucibleAmount")<=0 && view.getInt("TankAmount")>0)
                ?view.getInt("TankPhase"):view.getInt("Phase");
        boolean solid=activePhase==CastingReservoirV009.Phase.SOLID.ordinal();
        int biomeWater=0x3f76e4;
        if(!solid && owner!=null && owner.getLevel()!=null){
            Level lvl=owner.getLevel();
            BlockPos bp=owner.getBlockPos();
            biomeWater=BiomeColors.getAverageWaterColor(lvl,bp);
        }
        int bodyColor=solid?0x506887:biomeWater;
        int bodyAlpha=solid?228:172;
        int colLight=solid?light:Math.max(light,LightTexture.pack(6,LightTexture.sky(light)));

        // Also route well/connectors cleanly when shaders are inactive; note display chamber water uses full 3D L-volume.
        // display[2] (inner body X=[5.0..11.0], Z=[43.0..47.0]), and display[1] (sight X=[5.0..11.0], Z=[47.0..47.5])
        // with internal coplanar seams omitted so translucent water shows zero alpha artifacts from any angle.
        double minY=sight.minY;
        double maxTop=Math.max(minY+0.1,sight.maxY-0.02);
        double span=maxTop-minY;
        double y=Math.min(maxTop,minY+Math.max(span*fill,Math.min(span,0.4)));
        double ox0=side!=null?side.minX+0.02:0.52;
        double oz0=side!=null?side.minZ+0.02:37.02;
        double oz1=side!=null?side.maxZ-0.02:42.98;
        double fx0=sight.minX+0.02,fx1=sight.maxX-0.02,fz1=sight.maxZ-0.02;

        // Split L-volume into 3 non-overlapping axis-aligned boxes sharing only masked internal seams:
        //  westWing:   [ox0..fx0, minY..y, oz0..oz1]  (omit EAST seam at fx0)
        //  corner:     [fx0..fx1, minY..y, oz0..oz1]  (omit WEST seam at fx0, SOUTH seam at oz1)
        //  frontWing:  [fx0..fx1, minY..y, oz1..fz1]  (omit NORTH seam at oz1)
        AABB westWing=new AABB(ox0,minY,oz0,fx0,y,oz1);
        AABB corner=new AABB(fx0,minY,oz0,fx1,y,oz1);
        AABB frontWing=new AABB(fx0,minY,oz1,fx1,y,fz1);

        boolean useShader=!solid && owner!=null && plan!=null && CastingShaderWaterV001.shaderWaterActive();
        if(useShader){
            List<CastingShaderWaterV001.WaterQuad> quads=new ArrayList<>(18);
            CastingFurnaceRendererV009.collectWaterQuads(quads,westWing,bodyColor,bodyAlpha,colLight,ALL_FACES & ~MASK_EAST);
            CastingFurnaceRendererV009.collectWaterQuads(quads,corner,bodyColor,bodyAlpha,colLight,ALL_FACES & ~(MASK_WEST | MASK_SOUTH));
            CastingFurnaceRendererV009.collectWaterQuads(quads,frontWing,bodyColor,bodyAlpha,colLight,ALL_FACES & ~MASK_NORTH);
            CastingShaderWaterV001.enqueue(owner.getBlockPos(),plan,quads);
        }else{
            CastingFurnaceRendererV009.waterBoxMasked(pose,buffers,westWing,bodyColor,bodyAlpha,colLight,OverlayTexture.NO_OVERLAY,ALL_FACES & ~MASK_EAST);
            CastingFurnaceRendererV009.waterBoxMasked(pose,buffers,corner,bodyColor,bodyAlpha,colLight,OverlayTexture.NO_OVERLAY,ALL_FACES & ~(MASK_WEST | MASK_SOUTH));
            CastingFurnaceRendererV009.waterBoxMasked(pose,buffers,frontWing,bodyColor,bodyAlpha,colLight,OverlayTexture.NO_OVERLAY,ALL_FACES & ~MASK_NORTH);
        }
    }
    private static void water(AABB box,double surface,PoseStack pose,MultiBufferSource buffers,int light){
        if(surface<=box.minY)return;
        CastingFurnaceRendererV009.waterBox(pose,buffers,new AABB(box.minX,box.minY,box.minZ,box.maxX,Math.min(surface,box.maxY),box.maxZ),
            0x3f84e5,180,light,OverlayTexture.NO_OVERLAY);
        if(surface<box.maxY)CastingFurnaceRendererV009.waterBox(pose,buffers,new AABB(box.minX,Math.max(box.minY,surface-.22),box.minZ,box.maxX,surface,box.maxZ),0xa6eeff,220,light,OverlayTexture.NO_OVERLAY);
    }
    private CastingManometerRendererV009(){}
}
