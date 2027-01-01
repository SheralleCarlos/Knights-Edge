package com.sheralle.knightsedge.client.casting;

import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import com.sheralle.knightsedge.casting.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.*;
import org.joml.Vector3f;

/** One BER per actual fuel owner; world casing is exclusively the S010 native baked projection. */
public final class CastingFurnaceRendererV009 implements BlockEntityRenderer<CastingFuelEntityV009> {
    static final ResourceLocation WHITE=new ResourceLocation("minecraft","textures/block/white_concrete.png");
    private final Font font;
    private record FuelKind(ItemStack stack,double units,String type) {}
    private static final Map<CastingFuelEntityV009,Long> SMOKED=new WeakHashMap<>(),EXHAUSTED=new WeakHashMap<>();
    public CastingFurnaceRendererV009(BlockEntityRendererProvider.Context context){font=context.getFont();}
    // The owner already supplies the full cross-cell body/stream bounds. Use the engine's
    // frustum test instead of submitting every nearby furnace even behind the camera.
    public boolean shouldRenderOffScreen(CastingFuelEntityV009 owner){return false;}
    public int getViewDistance(){return 64;}
    public void render(CastingFuelEntityV009 owner,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        var level=owner.getLevel();if(level==null)return;
        CompoundTag view=CastingPresentationV009.view(owner);
        if(view.isEmpty() || view.getBoolean("Invalid"))return;
        var formedBinding=CastingWorldContextV009.binding(level,owner.getBlockPos());
        boolean formed=formedBinding!=null && view.getBoolean("Formed") && view.hasUUID("Epoch") && formedBinding.epoch.equals(view.getUUID("Epoch"));
        var plan=owner.layout();var motion=owner.geometryPose();
        if(formed) {
            var model=Minecraft.getInstance().getModelManager().getModel(CastingFurnaceModelsV009.BANK);
            if(!(model instanceof CastingFurnaceModelsV009.Bank bank))return;
            CastingOpaqueUploadV001.markFurnaceRendered();
            boolean tank=view.hasUUID("TankId") && !view.getBoolean("RetainedTank");
            draw(bank.group(plan.height(),tank,plan.front(),plan.mirrored(),"fixed"),pose,buffers,light,overlay);
            pose.pushPose();pose.translate(0,2*CastingOutletGateV051.opening(motion.valvePose())/16,0);
            draw(bank.group(plan.height(),tank,plan.front(),plan.mirrored(),"manual_gate"),pose,buffers,light,overlay);pose.popPose();
            var binding=CastingWorldContextV009.binding(level,owner.getBlockPos());
            var vacuum=binding==null?CastingVacuumPoseV046.Signals.CLOSED:binding.motion().vacuum();
            for(var part:bank.vacuum(plan.height(),tank,plan.front(),plan.mirrored()))
                draw(part.poses().get(vacuum.open(part.signal(),level.getGameTime())?1:0),pose,buffers,light,overlay);
            for(var part:bank.valves(plan.height(),tank,plan.front(),plan.mirrored())){
                pose.pushPose();pose.translate(part.pivot().x,part.pivot().y,part.pivot().z);
                pose.mulPose(new org.joml.Quaternionf().rotationAxis((float)Math.toRadians(motion.valveAngle()),(float)part.axis().x,(float)part.axis().y,(float)part.axis().z));
                pose.translate(-part.pivot().x,-part.pivot().y,-part.pivot().z);draw(part.quads(),pose,buffers,light,overlay);pose.popPose();
            }
            delta(pose,plan,0,0,motion.bellowsPull()/16);
            draw(bank.group(plan.height(),tank,plan.front(),plan.mirrored(),"bellows"),pose,buffers,light,overlay);pose.popPose();
            for(int row=0;row<3;row++) {
                delta(pose,plan,0,CastingGasBindingV009.grilleOffset(row,motion.grilleOpen())/16,motion.grilleOpen()?row*.31/16:0);
                draw(bank.group(plan.height(),tank,plan.front(),plan.mirrored(),"grate"+row),pose,buffers,light,overlay);pose.popPose();
            }
            // All remaining values below are in canonical model units, transformed once about the owner cell.
            pose.pushPose();canonical(pose,plan);pose.translate(-16.0/16,0,-32.0/16);
            pools(owner,view,partial,pose,buffers,light,overlay);
            instruments(owner,plan,owner.getBlockPos().asLong(),view,plan.height(),plan.mirrored(),pose,buffers,light);
            smoke(owner,view,plan.height(),pose,buffers,light,overlay);exhaust(owner,view,plan.height());
            pose.popPose();
            var glass=buffers.getBuffer(GlassLayer.TYPE);
            CastingQuadBatchV009.draw(glass,pose.last(),bank.group(plan.height(),tank,plan.front(),plan.mirrored(),"glass"),light,overlay);
            stream(owner,CastingPresentationV009.route(owner),pose,buffers,light,overlay);
            stream(owner,CastingPresentationV009.tankRoute(owner),pose,buffers,light,overlay);
        }
    }
    private static void delta(PoseStack pose,CastingStructureV009.Layout plan,double x,double y,double z) {
        var p=CastingWallDataV009.point(new Vec3(.5+x,y,.5+z),plan.front(),plan.mirrored()).subtract(.5,0,.5);
        pose.pushPose();pose.translate(p.x,p.y,p.z);
    }
    static void canonical(PoseStack pose,CastingStructureV009.Layout plan) {
        pose.translate(.5,0,.5);
        float angle=switch(plan.front()){case SOUTH->0;case WEST->90;case NORTH->180;case EAST->270;default->0;};
        pose.mulPose(Axis.YP.rotationDegrees(-angle));
        if(plan.mirrored())pose.scale(-1,1,1);
        pose.translate(-.5,0,-.5);
    }
    private static void draw(List<net.minecraft.client.renderer.block.model.BakedQuad> quads,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        var out=buffers.getBuffer(RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_BLOCKS));
        CastingQuadBatchV009.draw(out,pose.last(),quads,light,overlay);
    }
    private void pools(CastingFuelEntityV009 owner,CompoundTag v,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        int height=v.getInt("Height"),material=CastingVisualState.material(v.getString("Content"));
        double dy=16*(height-1),unit=CastingArtDataV009.data().unitsPerMB();
        int color=CastingRenderGeometry.palette(material);
        double rawMelt=v.getCompound("Gas").getDouble("RawMeltUnits");
        var locks=v.getCompound("Gas").getCompound("Vacuum");
        double relocated=locks.getInt("EntryAmount")+(locks.getBoolean("OutletFromTank")?0:locks.getInt("OutletAmount"));
        double crucible=(v.getInt("CrucibleAmount")-relocated)*unit+rawMelt;
        if(crucible>0){
            float cHeat=heatFraction(v.getInt("Phase"),v.getInt("ColdTicks"),v.getInt("RemeltTicks"));
            CastingMoltenFluidV046.box(buffers,pose,new AABB(18,dy+6.5,32,30,dy+6.5+crucible/120,42),color,cHeat,v.getInt("Phase")==0?LightTexture.FULL_BRIGHT:light,overlay);
        }
        if(v.getInt("TankAmount")>0 && v.hasUUID("TankId") && !v.getBoolean("RetainedTank")) {
            int tank=Math.max(0,v.getInt("TankAmount")-CastingPresentationV009.tankDebit(owner)-(locks.getBoolean("OutletFromTank")?locks.getInt("OutletAmount"):0));
            float tHeat=heatFraction(v.getInt("TankPhase"),v.getInt("TankCold"),v.getInt("TankRemelt"));
            CastingMoltenFluidV046.box(buffers,pose,CastingPresentationV009.tankPool(height,tank),color,tHeat,v.getInt("TankPhase")==0?LightTexture.FULL_BRIGHT:light,overlay);
        }
        var vacuumGeometry=CastingArtDataV009.data().vacuum(height,v.hasUUID("TankId"));
        if(vacuumGeometry!=null){
            boolean outTank=locks.getBoolean("OutletFromTank");
            int outPhase=outTank?v.getInt("TankPhase"):v.getInt("Phase");
            float outHeat=heatFraction(outPhase,outTank?v.getInt("TankCold"):v.getInt("ColdTicks"),outTank?v.getInt("TankRemelt"):v.getInt("RemeltTicks"));
            var laneViews=locks.getList("OutletLanes",10);
            for(var lane:vacuumGeometry.outletLanes())for(int i=0;i<laneViews.size();i++){
                var laneView=laneViews.getCompound(i);if(!lane.id().equals(laneView.getString("Id")))continue;
                lockPool(lane.liquid(),laneView.getInt("Amount"),pose,buffers,color,outHeat,outPhase==0?LightTexture.FULL_BRIGHT:light,overlay);
            }
            float inHeat=heatFraction(v.getInt("Phase"),v.getInt("ColdTicks"),v.getInt("RemeltTicks"));
            lockPool(vacuumGeometry.entryLiquid(),locks.getInt("EntryAmount"),pose,buffers,color,inHeat,v.getInt("Phase")==0?LightTexture.FULL_BRIGHT:light,overlay);
        }
        ItemStack raw=CastingPresentationV009.raw(owner);
        for(int role=1;role<=2;role++)if(role==1?v.getInt("RawRole")==1:v.getInt("QueuedRaw")>0) {
            double remaining=role==1?1-v.getInt("Progress")/100.0:1;
            int rawMaterial=raw.getItem() instanceof BlockItem?raw.is(net.minecraft.tags.ItemTags.PLANKS)?1:2:raw.is(Items.IRON_INGOT)?3:raw.is(Items.DIAMOND)?4:5;
            // Queued raw belongs to the outer loading lock, never the crucible before paid handoff.
            Vec3 rawAnchor=role==2 && vacuumGeometry!=null?vacuumGeometry.materialLoad():
                new Vec3(24,role==2?dy+7.5:dy+6.5+crucible/120,role==2?48:37);
            if(role==2 && vacuumGeometry!=null)rawAnchor=CastingVacuumPoseV046.loadingPosition(locks,false,rawAnchor,
                new Vec3(24,dy+6.5+crucible/120,37),owner.getLevel().getGameTime(),partial);
            pose.pushPose();pose.translate(rawAnchor.x/16,rawAnchor.y/16,rawAnchor.z/16);
            if(role==2 && vacuumGeometry!=null)
                CastingRawRendererV009.renderLoading(owner,raw,rawMaterial,pose,buffers,light,overlay,
                    new AABB(-5.68/16,.104896/16,-1.7675/16,5.72/16,6.841354/16,1.7675/16));
            else CastingRawRendererV009.render(owner,raw,rawMaterial,remaining,pose,buffers,light,overlay);
            pose.popPose();
        }
        for(boolean paid:new boolean[]{false,true})if(paid?v.getBoolean("PaidFlux"):v.getInt("Flux")>0) {
            Vec3 at=vacuumGeometry==null?new Vec3(40,paid?dy+11:16*height+.1,40):
                paid?vacuumGeometry.paidFlux():vacuumGeometry.fluxLoad();
            if(!paid && vacuumGeometry!=null)at=CastingVacuumPoseV046.loadingPosition(locks,true,at,vacuumGeometry.paidFlux(),owner.getLevel().getGameTime(),partial);
            pose.pushPose();pose.translate(at.x/16,at.y/16,at.z/16);
            CastingRawRendererV009.renderFlux(owner,new ItemStack(CastingRegistry.FLUX.get()),pose,buffers,light,overlay);pose.popPose();
        }
        double lavaRatio=lavaFraction(v);
        var floor=CastingFireboxVisualV052.FLOOR;
        // Confine lava strictly to the lined fuel pit [8,2,24]..[40,3.8,44] so it rises visibly without leaking under curbs.
        double pitSurface=2.02+(3.80-2.02)*lavaRatio;
        if(lavaRatio>0)lava(pose,buffers,new AABB(8.02,2.02,24.02,39.98,pitSurface,43.98),overlay);
        List<FuelKind> kinds=new ArrayList<>();
        for(var fuel:CastingPresentationV009.fuels(owner)){
            double units=fuel.units()*(fuel.active()?fuel.fraction():1);if(units<=0)continue;
            int found=-1;for(int i=0;i<kinds.size();i++)if(ItemStack.isSameItemSameTags(kinds.get(i).stack(),fuel.stack())){found=i;break;}
            if(found<0)kinds.add(new FuelKind(fuel.stack().copy(),units,FuelHeapShapes.fuelType(fuel.stack())));
            else {FuelKind old=kinds.get(found);kinds.set(found,new FuelKind(old.stack(),old.units()+units,old.type()));}
        }
        kinds.sort(Comparator.comparingInt(kind->FuelHeapShapes.priority(kind.type())));
        double totalFuel=kinds.stream().mapToDouble(FuelKind::units).sum();
        if(totalFuel>0){
            var pieces=FuelHeapShapes.forUnits(totalFuel,kinds.stream().map(FuelKind::type).toList(),kinds.stream().map(FuelKind::units).toList());
            // Solid-liquid mixing: anchor mound inside the pit so lower chunks sit partially submerged in lava while upper layers emerge.
            double y=lavaRatio>0?Math.max(floor.minY+0.02,pitSurface-0.85):floor.minY+0.02;
            double minX=Double.POSITIVE_INFINITY,maxX=Double.NEGATIVE_INFINITY,minZ=Double.POSITIVE_INFINITY,maxZ=Double.NEGATIVE_INFINITY,maxY=0;
            for(var piece:pieces){
                AABB b=piece.box();
                if(b.minX<minX)minX=b.minX;if(b.maxX>maxX)maxX=b.maxX;
                if(b.minZ<minZ)minZ=b.minZ;if(b.maxZ>maxZ)maxZ=b.maxZ;
                if(b.maxY>maxY)maxY=b.maxY;
            }
            // Keep rendered heaps strictly inside r002_fuel_pit_* (x=8..40, z=24..43.7 clearing bellows bulkhead)
            // and below the combustion bulkhead (y=18 in H2, 34 in H3, 50 in H4) while preserving FuelHeapShapes.
            double cx=24.0,cz=33.75,sx=1.0,sz=1.0,sy=1.0;
            if(minX<8.1)sx=Math.min(sx,(cx-8.1)/(cx-minX));
            if(maxX>39.9)sx=Math.min(sx,(39.9-cx)/(maxX-cx));
            if(minZ<24.1)sz=Math.min(sz,(cz-24.1)/(cz-minZ));
            if(maxZ>43.65)sz=Math.min(sz,(43.65-cz)/(maxZ-cz));
            double ceilingTop=16.0*(height-1)+1.55;
            double ceiling=ceilingTop-y;
            if(maxY>ceiling && maxY>0)sy=Math.max(0.1,ceiling/maxY);
            boolean mixedFuels=kinds.size()>1;
            double apexX=23.4,apexZ=33.2;
            for(int pieceIndex=0;pieceIndex<pieces.size();pieceIndex++){
                var piece=pieces.get(pieceIndex);
                AABB box=piece.box();FuelKind kind=kinds.get(piece.fuel());
                long seed=splitmix64(((long)pieceIndex+1L)*0x9E3779B97F4A7C15L^((long)kind.type().hashCode()*0xBF58476D1CE4E5B9L));
                double r1=unitSigned(seed);
                double r2=unitSigned(splitmix64(seed+1L));
                double r3=unit01(splitmix64(seed+2L));
                double r4=unitSigned(splitmix64(seed+3L));
                double r5=unitSigned(splitmix64(seed+4L));
                double r6=unit01(splitmix64(seed+5L));
                double r7=unit01(splitmix64(seed+6L));
                double px0=cx+(box.minX-cx)*sx,px1=cx+(box.maxX-cx)*sx;
                double pz0=cz+(box.minZ-cz)*sz,pz1=cz+(box.maxZ-cz)*sz;
                double py0=box.minY*sy+y,py1=box.maxY*sy+y;
                double midX=(px0+px1)*0.5,midZ=(pz0+pz1)*0.5;
                // Break up rigid grid alignment & pull low-tier lumps into a natural dumped mound.
                String type=kind.type();
                boolean lump=type.contains("coal") && !type.contains("block");
                boolean blockLike=kind.stack().getItem() instanceof BlockItem;
                double dx=px1-px0,dyP=py1-py0,dz=pz1-pz0;
                double pull=mixedFuels?0.0:(box.minY<0.8?0.24:0.14);
                double jitterXZ=mixedFuels?0.08:(lump?1.35:0.65);
                midX+=(apexX-midX)*pull+r1*jitterXZ;
                midZ+=(apexZ-midZ)*pull+r2*jitterXZ;
                // Flatten upright black coal pegs into realistic resting coal chunks while keeping tier peaks distinct.
                boolean isPeak=maxY>0 && box.maxY>=maxY-0.25;
                double wScale=lump?(0.92+r6*0.46):(0.94+r6*0.18);
                double dScale=lump?(0.90+r7*0.44):(0.94+r7*0.18);
                double hScale=isPeak?1.0:(lump?(0.48+r3*0.32):(0.78+r3*0.24));
                dx*=wScale;dz*=dScale;dyP*=hScale;
                double yaw=(float)(r3*360.0);
                double tiltMax=blockLike?10.0:(lump?28.0:18.0);
                double pitch=r4*tiltMax,roll=r5*tiltMax;
                double embed=(box.minY>0.5 && !isPeak)?Math.min(0.45,dyP*0.38):0.0;
                double effH=blockLike?dyP:dyP*(2.2/5.0);
                double midY=Math.max(y+effH*0.5,py0+effH*0.5-embed);
                // Exact rotated vertical half-extent so resting chunks kiss the floor without floating or clipping.
                double sinP=Math.abs(Math.sin(Math.toRadians(pitch)));
                double cosP=Math.abs(Math.cos(Math.toRadians(pitch)));
                double sinR=Math.abs(Math.sin(Math.toRadians(roll)));
                double cosR=Math.abs(Math.cos(Math.toRadians(roll)));
                double vertMargin=Math.min(0.5*(sinP*dz+cosP*sinR*dx+cosP*cosR*effH),Math.max(0.1,(ceilingTop-y)*0.48));
                double horizMargin=Math.min(0.5*Math.sqrt(dx*dx+dz*dz),3.6);
                midX=Math.max(8.08+horizMargin,Math.min(39.92-horizMargin,midX));
                midZ=Math.max(24.08+horizMargin,Math.min(43.68-horizMargin,midZ));
                midY=Math.max(y+vertMargin,Math.min(ceilingTop-vertMargin,midY));
                // Avoid intruding into r002_bellows_airway [38.45,5.45,36.95]->[40.0,8.55,44.0].
                if(midX+horizMargin>38.4 && midZ+horizMargin>36.9 && midY+vertMargin>5.4 && midY-vertMargin<8.6){
                    if(38.4-(midX-horizMargin)>36.9-(midZ-horizMargin))midX=Math.max(8.08+horizMargin,38.35-horizMargin);
                    else midZ=Math.max(24.08+horizMargin,36.85-horizMargin);
                }
                pose.pushPose();
                pose.translate(midX/16.0,midY/16.0,midZ/16.0);
                pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees((float)yaw));
                pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees((float)pitch));
                pose.mulPose(com.mojang.math.Axis.ZP.rotationDegrees((float)roll));
                pose.scale((float)(dx/5.0),(float)(dyP/5.0),(float)(dz/5.0));
                CastingRawRendererV009.renderFuelCentered(owner,kind.stack(),1,pose,buffers,LightTexture.FULL_BRIGHT,overlay);
                pose.popPose();
            }
        }
        if(v.getBoolean("Burning") && (!v.getBoolean("Lava") || totalFuel>0)){
            flame(pose,buffers,owner.getLevel().getGameTime(),overlay);
            // Subtle warm emissive firebox throat glow so the sculpted hearth arch reads dramatically at dusk.
            poolAlpha(pose,buffers,new AABB(18.0,4.85,43.8,30.0,10.2,44.4),0xff7a22,48,LightTexture.FULL_BRIGHT,overlay);
        }
    }
    private static long splitmix64(long z){
        z=(z^(z>>>30))*0xBF58476D1CE4E5B9L;
        z=(z^(z>>>27))*0x94D049BB133111EBL;
        return z^(z>>>31);
    }
    private static double unit01(long seed){return (seed>>>11)*0x1.0p-53;}
    private static double unitSigned(long seed){return unit01(seed)*2.0-1.0;}
    static double lavaFraction(CompoundTag v){
        if(v.contains("LavaPoolFraction",6))return v.getDouble("LavaPoolFraction");
        if(v.getInt("LavaStatus")==1)return 1;
        return v.getBoolean("Lava") && v.getInt("Duration")>0?Math.min(1,Math.max(0,(v.contains("RemainingUnits",6)?v.getDouble("RemainingUnits"):v.getInt("Remaining"))/v.getInt("Duration"))):0;
    }
    private static float heatFraction(int phase,int coldTicks,int remeltTicks){
        if(phase==0)return 1.0F-Math.max(0.0F,Math.min(1.0F,coldTicks/600.0F))*0.82F;
        return 0.28F*Math.max(0.0F,Math.min(1.0F,remeltTicks/100.0F));
    }
    private static void lockPool(CastingArtDataV009.LiquidLockShape shape,int amount,PoseStack pose,MultiBufferSource buffers,int color,float heat,int light,int overlay){
        var faces=shape.surfaces().get(amount);
        if(faces==null){for(AABB box:shape.fills().getOrDefault(amount,List.of()))CastingMoltenFluidV046.box(buffers,pose,box,color,heat,light,overlay);return;}
        var out=CastingMoltenFluidV046.buffer(buffers);
        for(var f:faces){
            Vec3 normal=f.get(1).subtract(f.get(0)).cross(f.get(2).subtract(f.get(0))).normalize();
            for(int i=1;i+1<f.size();i++)CastingMoltenFluidV046.quad(out,pose.last(),color,heat,light,overlay,(float)normal.x,(float)normal.y,(float)normal.z,f.get(0),f.get(i),f.get(i+1),f.get(i+1),0F,0F,1F,1F);
        }
    }
    private static void flame(PoseStack pose,MultiBufferSource buffers,long tick,int overlay) {
        var sprite=CastingFurnaceModelsV009.fire();if(sprite==null)return;
        VertexConsumer out=buffers.getBuffer(RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_BLOCKS));
        float top=(float)(8+.4*Math.sin(tick*.7));float[] uv={sprite.getU0(),sprite.getV1(),sprite.getU1(),sprite.getV0()};
        quad(out,pose.last(),0xffffff,255,LightTexture.FULL_BRIGHT,overlay,0,0,1,new Vec3(12,3,34),new Vec3(36,3,34),new Vec3(36,top,34),new Vec3(12,top,34),uv);
        quad(out,pose.last(),0xffffff,255,LightTexture.FULL_BRIGHT,overlay,1,0,0,new Vec3(24,3,24),new Vec3(24,3,42),new Vec3(24,top,42),new Vec3(24,top,24),uv);
    }
    private static void smoke(CastingFuelEntityV009 owner,CompoundTag v,int height,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        long tick=owner.getLevel().getGameTime();
        if(!v.getBoolean("Burning") || tick<v.getLong("Tick") || tick-v.getLong("Tick")>2 || (tick&1)!=0
            || Objects.equals(SMOKED.get(owner),tick))return;
        SMOKED.put(owner,tick);var geometry=CastingArtDataV009.data().vacuum(height,v.hasUUID("TankId") && !v.getBoolean("RetainedTank"));
        Vec3 exhaust=CastingPresentationV009.world(owner,geometry==null?new Vec3(40,16*height,8):geometry.combustionFlue());
        owner.getLevel().addParticle(net.minecraft.core.particles.ParticleTypes.SMOKE,exhaust.x,exhaust.y,exhaust.z,0,.015,0);
    }
    private static void exhaust(CastingFuelEntityV009 owner,CompoundTag v,int height){
        var state=v.getCompound("Gas").getCompound("Vacuum");long sequence=state.getLong("ExtractionSequence"),tick=owner.getLevel().getGameTime();
        if(state.getDouble("ExtractedMoles")<=0 || tick<state.getLong("ExtractionTick") || tick-state.getLong("ExtractionTick")>2
            || Objects.equals(EXHAUSTED.get(owner),sequence))return;
        var geometry=CastingArtDataV009.data().vacuum(height,v.hasUUID("TankId") && !v.getBoolean("RetainedTank"));
        if(geometry==null)return;EXHAUSTED.put(owner,sequence);
        Vec3 at=CastingPresentationV009.world(owner,geometry.pumpExhaust());
        owner.getLevel().addParticle(net.minecraft.core.particles.ParticleTypes.CLOUD,at.x,at.y,at.z,0,.01,0);
        if(v.getInt("RawRole")==1)owner.getLevel().addParticle(net.minecraft.core.particles.ParticleTypes.ASH,at.x,at.y,at.z,0,.005,0);
    }
    private void instruments(CastingFuelEntityV009 owner,CastingStructureV009.Layout plan,long posKey,CompoundTag v,int height,boolean mirror,PoseStack pose,MultiBufferSource buffers,int light) {
        gauge(v,mirror,pose,buffers,light);
        CastingManometerRendererV009.draw(owner,posKey,plan,v,height,pose,buffers,light);
    }
    private static final class GlassLayer extends RenderType {
        private GlassLayer(){super("casting_glass_unused",DefaultVertexFormat.NEW_ENTITY,VertexFormat.Mode.QUADS,256,false,true,()->{},()->{});}
        static final RenderType TYPE=create("casting_sealed_glass",DefaultVertexFormat.NEW_ENTITY,VertexFormat.Mode.QUADS,256,false,true,
            CompositeState.builder().setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_SHADER)
                .setTextureState(new TextureStateShard(TextureAtlas.LOCATION_BLOCKS,false,false))
                .setTransparencyState(TRANSLUCENT_TRANSPARENCY).setCullState(NO_CULL).setLightmapState(LIGHTMAP)
                .setOverlayState(OVERLAY).setWriteMaskState(COLOR_WRITE).createCompositeState(false));
    }
    private void gauge(CompoundTag v,boolean mirror,PoseStack pose,MultiBufferSource buffers,int light) {
        double degrees=v.getDouble("Degrees"),angle=Math.toRadians(60-120*degrees/CastingHeat.MAX_TEMPERATURE);
        var geometry=CastingPresentationV009.temperature();Vec3 pivot=geometry.pivot();
        // A rigid triangular prism, with authored front/back depth rather than a flat old face.
        Vec3[] front=new Vec3[3],back=new Vec3[3];
        double[] xs={-.16,.16,0},ys={0,0,geometry.length()};
        for(int i=0;i<3;i++){
            double x=xs[i]*Math.cos(angle)+ys[i]*Math.sin(angle),y=-xs[i]*Math.sin(angle)+ys[i]*Math.cos(angle);
            front[i]=pivot.add(x,y,geometry.halfThickness());back[i]=pivot.add(x,y,-geometry.halfThickness());
        }
        var out=buffers.getBuffer(RenderType.entityCutoutNoCull(WHITE));
        int needle=LightTexture.FULL_BRIGHT;
        quad(out,pose.last(),0xff4a24,255,needle,OverlayTexture.NO_OVERLAY,0,0,1,front[0],front[1],front[2],front[2],null);
        quad(out,pose.last(),0xc52d1b,255,needle,OverlayTexture.NO_OVERLAY,0,0,-1,back[2],back[1],back[0],back[0],null);
        for(int i=0;i<3;i++){
            int j=(i+1)%3;Vec3 normal=back[i].subtract(front[i]).cross(front[j].subtract(front[i])).normalize();
            quad(out,pose.last(),0xf1e9cb,255,light,OverlayTexture.NO_OVERLAY,(float)normal.x,(float)normal.y,(float)normal.z,front[i],back[i],back[j],front[j],null);
        }
        text(String.format(Locale.ROOT,"%.1f ℃",degrees),pivot.x,11.42,geometry.front()+.04,12,1.12,true,mirror,pose,buffers,LightTexture.FULL_BRIGHT);
    }
    private void text(String value,double x,double y,double z,double width,double height,boolean front,boolean mirror,PoseStack pose,MultiBufferSource buffers,int light) {
        pose.pushPose();pose.translate(x/16,y/16,z/16);
        if(front)pose.mulPose(Axis.YP.rotationDegrees(180));
        float scale=(float)Math.min(width/Math.max(1,font.width(value)),height/9)/16;
        pose.scale(mirror?-scale:scale,-scale,scale);
        font.drawInBatch(value,-font.width(value)/2F,0,0xffeee4ca,false,pose.last().pose(),buffers,Font.DisplayMode.NORMAL,0,light);pose.popPose();
    }
    static void pool(PoseStack pose,MultiBufferSource buffers,AABB b,int color,int light,int overlay){poolAlpha(pose,buffers,b,color,255,light,overlay);}
    static void poolAlpha(PoseStack pose,MultiBufferSource buffers,AABB b,int color,int alpha,int light,int overlay) {
        if(b.getYsize()<=0)return;
        faces(buffers.getBuffer(RenderType.entityTranslucent(WHITE)),pose.last(),b,color,alpha,light,overlay,null);
    }
    /** Shader-pack compatible translucent water column backed by vanilla minecraft:block/water_still atlas sprite. */
    static void waterBox(PoseStack pose,MultiBufferSource buffers,AABB b,int color,int alpha,int light,int overlay) {
        waterBoxMasked(pose,buffers,b,color,alpha,light,overlay,63);
    }
    static void waterBoxMasked(PoseStack pose,MultiBufferSource buffers,AABB b,int color,int alpha,int light,int overlay,int mask) {
        if(b.getYsize()<=0 || b.getXsize()<=0 || b.getZsize()<=0)return;
        var sprite=CastingFurnaceModelsV009.water();
        if(sprite==null){poolAlpha(pose,buffers,b,color,alpha,light,overlay);return;}
        List<CastingShaderWaterV001.WaterQuad> qs=new ArrayList<>(6);
        collectWaterQuads(qs,b,color,alpha,light,mask);
        VertexConsumer out=buffers.getBuffer(RenderType.entityTranslucent(TextureAtlas.LOCATION_BLOCKS));
        PoseStack.Pose p=pose.last();
        var m=p.pose();var nm=p.normal();
        for(var q:qs){
            int r=q.color()>>16&255,g=q.color()>>8&255,bl=q.color()&255,a=q.alpha();
            out.vertex(m,q.ax()/16F,q.ay()/16F,q.az()/16F).color(r,g,bl,a).uv(q.au(),q.av()).overlayCoords(overlay).uv2(q.light()).normal(nm,q.nx(),q.ny(),q.nz()).endVertex();
            out.vertex(m,q.bx()/16F,q.by()/16F,q.bz()/16F).color(r,g,bl,a).uv(q.bu(),q.bv()).overlayCoords(overlay).uv2(q.light()).normal(nm,q.nx(),q.ny(),q.nz()).endVertex();
            out.vertex(m,q.cx()/16F,q.cy()/16F,q.cz()/16F).color(r,g,bl,a).uv(q.cu(),q.cv()).overlayCoords(overlay).uv2(q.light()).normal(nm,q.nx(),q.ny(),q.nz()).endVertex();
            out.vertex(m,q.dx()/16F,q.dy()/16F,q.dz()/16F).color(r,g,bl,a).uv(q.du(),q.dv()).overlayCoords(overlay).uv2(q.light()).normal(nm,q.nx(),q.ny(),q.nz()).endVertex();
        }
    }
    static void collectWaterQuads(List<CastingShaderWaterV001.WaterQuad> out,AABB b,int color,int alpha,int light,int mask) {
        if(b.getYsize()<=0 || b.getXsize()<=0 || b.getZsize()<=0)return;
        var sprite=CastingFurnaceModelsV009.water();
        if(sprite==null)return;
        float u0=sprite.getU0(),du=sprite.getU1()-u0,v0=sprite.getV0(),dv=sprite.getV1()-v0;
        float x0=(float)b.minX,y0=(float)b.minY,z0=(float)b.minZ,x1=(float)b.maxX,y1=(float)b.maxY,z1=(float)b.maxZ;
        float uTopX=Math.min(1F,Math.max(0.1F,(x1-x0)/16F)),vTopZ=Math.min(1F,Math.max(0.1F,(z1-z0)/16F));
        float uSideX=uTopX,uSideZ=vTopZ,vSideY=Math.min(1F,Math.max(0.1F,(y1-y0)/16F));
        float u1x=u0+du*uSideX,u1z=u0+du*uSideZ,v1y=v0+dv*vSideY,v1z=v0+dv*vTopZ;
        if((mask&1)!=0)out.add(new CastingShaderWaterV001.WaterQuad(0,1,0,x0,y1,z0,u0,v1z,x0,y1,z1,u0,v0,x1,y1,z1,u1x,v0,x1,y1,z0,u1x,v1z,color,alpha,light));
        if((mask&2)!=0)out.add(new CastingShaderWaterV001.WaterQuad(0,-1,0,x0,y0,z1,u0,v1z,x0,y0,z0,u0,v0,x1,y0,z0,u1x,v0,x1,y0,z1,u1x,v1z,color,alpha,light));
        if((mask&4)!=0)out.add(new CastingShaderWaterV001.WaterQuad(0,0,-1,x1,y0,z0,u0,v1y,x0,y0,z0,u1x,v1y,x0,y1,z0,u1x,v0,x1,y1,z0,u0,v0,color,alpha,light));
        if((mask&8)!=0)out.add(new CastingShaderWaterV001.WaterQuad(0,0,1,x0,y0,z1,u0,v1y,x1,y0,z1,u1x,v1y,x1,y1,z1,u1x,v0,x0,y1,z1,u0,v0,color,alpha,light));
        if((mask&16)!=0)out.add(new CastingShaderWaterV001.WaterQuad(-1,0,0,x0,y0,z0,u0,v1y,x0,y0,z1,u1z,v1y,x0,y1,z1,u1z,v0,x0,y1,z0,u0,v0,color,alpha,light));
        if((mask&32)!=0)out.add(new CastingShaderWaterV001.WaterQuad(1,0,0,x1,y0,z1,u0,v1y,x1,y0,z0,u1z,v1y,x1,y1,z0,u1z,v0,x1,y1,z1,u0,v0,color,alpha,light));
    }
    private static void lava(PoseStack pose,MultiBufferSource buffers,AABB b,int overlay) {
        var sprite=CastingFurnaceModelsV009.lava();if(sprite==null || b.getYsize()<=0)return;
        VertexConsumer out=buffers.getBuffer(RenderType.entityTranslucent(TextureAtlas.LOCATION_BLOCKS));
        PoseStack.Pose p=pose.last();
        float u0=sprite.getU0(),du=sprite.getU1()-u0,v0=sprite.getV0(),dv=sprite.getV1()-v0;
        double tile=16.0;
        for(double x0=b.minX;x0<b.maxX;){
            double x1=Math.min(b.maxX,Math.floor(x0/tile+1.0)*tile);
            float tx0=(float)((x0-Math.floor(x0/tile)*tile)/tile),tx1=(float)((x1-Math.floor(x0/tile)*tile)/tile);
            for(double z0=b.minZ;z0<b.maxZ;){
                double z1=Math.min(b.maxZ,Math.floor(z0/tile+1.0)*tile);
                float tz0=(float)((z0-Math.floor(z0/tile)*tile)/tile),tz1=(float)((z1-Math.floor(z0/tile)*tile)/tile);
                float[] uv={u0+du*tx0,v0+dv*tz1,u0+du*tx1,v0+dv*tz0};
                quad(out,p,0xffffff,255,LightTexture.FULL_BRIGHT,overlay,0,1,0,
                    new Vec3(x0,b.maxY,z0),new Vec3(x0,b.maxY,z1),new Vec3(x1,b.maxY,z1),new Vec3(x1,b.maxY,z0),uv);
                z0=z1;
            }
            x0=x1;
        }
        float[] sideUv={u0,v0+dv,u0+du,v0};
        quad(out,p,0xffffff,255,LightTexture.FULL_BRIGHT,overlay,0,0,-1,new Vec3(b.maxX,b.minY,b.minZ),new Vec3(b.minX,b.minY,b.minZ),new Vec3(b.minX,b.maxY,b.minZ),new Vec3(b.maxX,b.maxY,b.minZ),sideUv);
        quad(out,p,0xffffff,255,LightTexture.FULL_BRIGHT,overlay,0,0,1,new Vec3(b.minX,b.minY,b.maxZ),new Vec3(b.maxX,b.minY,b.maxZ),new Vec3(b.maxX,b.maxY,b.maxZ),new Vec3(b.minX,b.maxY,b.maxZ),sideUv);
        quad(out,p,0xffffff,255,LightTexture.FULL_BRIGHT,overlay,-1,0,0,new Vec3(b.minX,b.minY,b.minZ),new Vec3(b.minX,b.minY,b.maxZ),new Vec3(b.minX,b.maxY,b.maxZ),new Vec3(b.minX,b.maxY,b.minZ),sideUv);
        quad(out,p,0xffffff,255,LightTexture.FULL_BRIGHT,overlay,1,0,0,new Vec3(b.maxX,b.minY,b.maxZ),new Vec3(b.maxX,b.minY,b.minZ),new Vec3(b.maxX,b.maxY,b.minZ),new Vec3(b.maxX,b.maxY,b.maxZ),sideUv);
    }
    private static void faces(VertexConsumer out,PoseStack.Pose p,AABB b,int color,int alpha,int light,int overlay,float[] uv) {
        Vec3 a=new Vec3(b.minX,b.minY,b.minZ),z=new Vec3(b.maxX,b.maxY,b.maxZ);
        quad(out,p,color,alpha,light,overlay,0,1,0,new Vec3(a.x,z.y,a.z),new Vec3(a.x,z.y,z.z),z,new Vec3(z.x,z.y,a.z),uv);
        quad(out,p,color,alpha,light,overlay,0,-1,0,new Vec3(a.x,a.y,z.z),a,new Vec3(z.x,a.y,a.z),new Vec3(z.x,a.y,z.z),uv);
        quad(out,p,color,alpha,light,overlay,0,0,-1,new Vec3(z.x,a.y,a.z),a,new Vec3(a.x,z.y,a.z),new Vec3(z.x,z.y,a.z),uv);
        quad(out,p,color,alpha,light,overlay,0,0,1,new Vec3(a.x,a.y,z.z),new Vec3(z.x,a.y,z.z),z,new Vec3(a.x,z.y,z.z),uv);
        quad(out,p,color,alpha,light,overlay,-1,0,0,a,new Vec3(a.x,a.y,z.z),new Vec3(a.x,z.y,z.z),new Vec3(a.x,z.y,a.z),uv);
        quad(out,p,color,alpha,light,overlay,1,0,0,new Vec3(z.x,a.y,z.z),new Vec3(z.x,a.y,a.z),new Vec3(z.x,z.y,a.z),z,uv);
    }
    static void quad(VertexConsumer out,PoseStack.Pose pose,int color,int alpha,int light,int overlay,float nx,float ny,float nz,Vec3 a,Vec3 b,Vec3 c,Vec3 d,float[] uv) {
        Vec3[] vertices={a,b,c,d};float[] tex=uv==null?new float[]{0,1,1,0}:uv;
        for(int i=0;i<4;i++){var v=vertices[i];out.vertex(pose.pose(),(float)v.x/16,(float)v.y/16,(float)v.z/16).color(color>>16&255,color>>8&255,color&255,alpha)
            .uv(i==0 || i==3?tex[0]:tex[2],i<2?tex[1]:tex[3]).overlayCoords(overlay).uv2(light).normal(pose.normal(),nx,ny,nz).endVertex();}
    }
    private static void stream(CastingFuelEntityV009 owner,CastingPresentationV009.Route route,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        if(route.amount()==0)return;
        CastingStreamMeshV009.draw(owner,route,pose,buffers,light,overlay);
    }
}
