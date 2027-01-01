package com.sheralle.knightsedge.client.casting;

import com.mojang.blaze3d.vertex.*;
import com.sheralle.knightsedge.casting.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.*;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.AABB;

/** Receiver-only projection of the readonly ledgers. No client crafting or paid hydration. */
public final class CastingReceiverRendererV009 implements BlockEntityRenderer<CastingCoolerEntityV009> {
    private static final ResourceLocation WHITE=new ResourceLocation("minecraft","textures/block/white_concrete.png");
    static final ResourceLocation MOLD=new ResourceLocation("knights_edge","block/casting/mold");
    static final ResourceLocation MOLD_GEHEAD=new ResourceLocation("knights_edge","block/casting/mold_gehead");
    static final ResourceLocation MOLD_ALLOY_TRIM=new ResourceLocation("knights_edge","block/casting/mold_alloy_trim");
    private static final Map<net.minecraft.world.level.block.entity.BlockEntity,Long> COOL_PARTICLE_TICK=new WeakHashMap<>();
    private static final Map<net.minecraft.world.level.block.entity.BlockEntity,Long> POUR_SOUND_TICK=new WeakHashMap<>();
    private static final Map<net.minecraft.world.level.block.entity.BlockEntity,Long> COOL_SOUND_TICK=new WeakHashMap<>();
    private static final Map<net.minecraft.world.level.block.entity.BlockEntity,Boolean> WAS_COOLING=new WeakHashMap<>();
    private static final Map<net.minecraft.world.level.block.entity.BlockEntity,Long> ALLOY_FX_TICK=new WeakHashMap<>();
    private final ItemRenderer items;
    public CastingReceiverRendererV009(BlockEntityRendererProvider.Context context) {items=context.getItemRenderer();}
    private static final class Fill {
        // Exact face-adjacent coalescing keeps the authored union, not its envelope.
        static final List<AABB> COLUMNS=coalesce(CastingArtDataV009.data().presentation().moldColumns());
        static final List<List<AABB>> LEVELS=levels();
        static final double HEAD_CENTER_Y=(COLUMNS.stream().mapToDouble(b->b.minY).min().orElseThrow()+COLUMNS.stream().mapToDouble(b->b.maxY).max().orElseThrow())/2;
        private static List<List<AABB>> levels() {
            List<AABB> columns=COLUMNS;
            List<List<AABB>> result=new ArrayList<>(201);result.add(List.of());
            double total=CastingArtDataV009.data().unitsPerMB()*200;
            for(int amount=1;amount<=200;amount++) {
                double low=0,high=16,wanted=total*amount/200;
                for(int step=0;step<48;step++) {
                    double y=(low+high)/2,volume=0;
                    for(AABB b:columns)volume+=(b.maxX-b.minX)*(b.maxZ-b.minZ)*Math.max(0,Math.min(y,b.maxY)-b.minY);
                    if(volume<wanted)low=y;else high=y;
                }
                List<AABB> filled=new ArrayList<>();
                for(AABB b:columns)if(high>b.minY)filled.add(new AABB(b.minX,b.minY,b.minZ,b.maxX,Math.min(high,b.maxY),b.maxZ));
                result.add(List.copyOf(filled));
            }
            result.set(200,columns);return List.copyOf(result);
        }
    }
    private static final class GeFill {
        static final List<AABB> COLUMNS=List.of(
            new AABB(2.500,0.800,4.375,13.500,4.800,5.375),
            new AABB(4.000,0.800,5.375,13.000,4.800,5.875),
            new AABB(6.500,0.800,5.875,10.000,4.800,6.375),
            new AABB(7.500,0.800,6.375,10.000,4.800,6.875),
            new AABB(8.000,0.800,6.875,10.000,4.800,7.375),
            new AABB(8.500,0.800,7.375,10.000,4.800,8.375),
            new AABB(9.000,0.800,8.375,10.000,4.800,10.375)
        );
        static final List<List<AABB>> LEVELS=levels();
        private static List<List<AABB>> levels() {
            List<List<AABB>> result=new ArrayList<>(201);result.add(List.of());
            for(int amount=1;amount<=200;amount++) {
                double maxY=0.800+4.000*amount/200.0;
                List<AABB> filled=new ArrayList<>(COLUMNS.size());
                for(AABB b:COLUMNS)filled.add(new AABB(b.minX,b.minY,b.minZ,b.maxX,maxY,b.maxZ));
                result.add(List.copyOf(filled));
            }
            result.set(200,COLUMNS);return List.copyOf(result);
        }
    }
    static void prepare() {Fill.LEVELS.size();GeFill.LEVELS.size();}
    static List<AABB> columns() {return Fill.COLUMNS;}
    static double contactHeight(int amount) {
        return CastingLowAdapterV018.moldSurface(amount);
    }
    private static List<AABB> coalesce(List<AABB> source) {
        List<AABB> boxes=new ArrayList<>(source);
        for(int axis:new int[]{0,2,1,0,2}) {
            final int a=axis;boolean joined;
            do {
                joined=false;
                outer: for(int i=0;i<boxes.size();i++)for(int j=i+1;j<boxes.size();j++) {
                    AABB x=boxes.get(i),y=boxes.get(j);boolean same=true;
                    for(int k=0;k<3;k++)if(k!=a && (min(x,k)!=min(y,k) || max(x,k)!=max(y,k)))same=false;
                    if(same && (max(x,a)==min(y,a) || max(y,a)==min(x,a))) {
                        boxes.set(i,x.minmax(y));boxes.remove(j);joined=true;break outer;
                    }
                }
            }while(joined);
        }
        return List.copyOf(boxes);
    }
    private static double min(AABB box,int axis) {return axis==0?box.minX:axis==1?box.minY:box.minZ;}
    private static double max(AABB box,int axis) {return axis==0?box.maxX:axis==1?box.maxY:box.maxZ;}
    static boolean table(CastingMachineEntity table,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        if(table.getLevel()==null)return false;
        CompoundTag view=CastingPresentationV009.receiptView(table);
        if(!view.contains("TableVisualVersion",3) || view.getBoolean("Legacy100"))return false;
        if(view.getBoolean("Invalid"))return true;
        int amount=view.getInt("Amount"),material=CastingVisualState.material(view.getString("Content"));
        ItemStack mold=CastingPresentationV009.mold(table),ready=CastingPresentationV009.ready(table);
        // Receiver and owner snapshots can arrive on different ticks. The paid receipt alone
        // may render its local falling segment, not a guessed route through the furnace.
        int routeDebit=CastingPresentationV009.debit(table,view);
        int localDebit=0;
        long age=table.getLevel().getGameTime()-view.getLong("ReceiptTick");
        if(routeDebit==0 && age>=0 && age<=10 && view.hasUUID("SourceEpoch") && view.getInt("Committed")>0 && !mold.isEmpty()){
            var src=net.minecraft.core.BlockPos.of(view.getLong("Source"));
            if(table.getLevel().hasChunkAt(src) && table.getLevel().getBlockEntity(src) instanceof CastingFuelEntityV009 owner){
                var paid=CastingPresentationV009.view(owner);var flow=paid.getCompound("Flow");
                if(paid.hasUUID("Epoch") && paid.getUUID("Epoch").equals(view.getUUID("SourceEpoch")) && flow.hasUUID("TargetEpoch") && view.hasUUID("Epoch") && flow.getUUID("TargetEpoch").equals(view.getUUID("Epoch")) && flow.getLong("Target")==table.getBlockPos().asLong() && flow.getInt("Delivered")>0 && flow.getString("Content").equals(view.getString("Content")) && Math.abs(flow.getLong("CommitTick")-view.getLong("ReceiptTick"))<=1){
                    localDebit=age<=2?Math.min(amount,view.getInt("Committed")):0;
                    double fade=age<=2?1.0:Math.max(0.25,1.0-(age-2)/9.0);
                    double bottom=contactHeight(amount-localDebit),top=18.92 /* strictly below upper copper pipe lip (19.0) so stream never clips rim */;
                    double streamMb=Math.max(localDebit,view.getInt("Committed")*fade);
                    // Clamp strictly inside the copper spout lip & spearhead mold groove so molten flow never clips rim walls.
                    if(streamMb>0 && top>bottom){double half=Math.max(0.28,Math.min(0.46,Math.sqrt(streamMb*CastingArtDataV009.data().unitsPerMB()/(top-bottom))*0.20));
                        int hot=CastingStreamMeshV009.moltenColor(CastingRenderGeometry.palette(material));
                        CastingMoltenFluidV046.box(buffers,pose,new AABB(8-half,bottom,8-half,8+half,top,8+half),hot,1.0F,LightTexture.FULL_BRIGHT,overlay);
                        playPourSound(table,table.getBlockPos());}
                }
            }
        }
        pose.pushPose();
        CastingRenderGeometry.facing(pose,table.getBlockState().getValue(CastingMachineBlock.FACING));
        var insert=CastingArtDataV009.data().presentation().moldInsertion();
        pose.translate(insert.x/16,insert.y/16,insert.z/16);
        boolean geMold=!mold.isEmpty() && CastingRegistry.id("gehead").equals(CastingMoldItem.type(mold));
        if(!mold.isEmpty()) {
            model(geMold?MOLD_GEHEAD:MOLD,pose,buffers,light,overlay);
            if(AlloyReinforcement.hasFlag(mold)) {
                model(MOLD_ALLOY_TRIM,pose,buffers,LightTexture.FULL_BRIGHT,overlay);
                spawnAlloyMoldParticles(table,table.getBlockPos());
            }
        }
        int visibleAmount=Math.max(0,amount-routeDebit-localDebit);
        if(visibleAmount>0 && material>0) {
            int rawProg=view.getInt("Progress");
            float partial=Minecraft.getInstance().getFrameTime();
            float cooling=amount==200?Math.min(1,rawProg/60F):0;
            float smoothCooling=amount==200?Math.min(1F,(rawProg+(rawProg>0&&rawProg<60?partial:0F))/60F):0F;
            int baseColor=CastingRenderGeometry.palette(material);
            int color=CastingRenderGeometry.shade(baseColor,1-.78F*cooling);
            float heat=1.0F-smoothCooling;
            int fluidLight=cooling<.35F?LightTexture.FULL_BRIGHT:light;
            VertexConsumer out=CastingMoltenFluidV046.buffer(buffers);
            double shrink=0.04*smoothCooling,topDrop=0.04*smoothCooling;
            double cx=8.0,cz=geMold?7.375:8.0;
            var levelList=geMold?GeFill.LEVELS:Fill.LEVELS;
            for(AABB b:levelList.get(Math.min(200,visibleAmount))){
                AABB sb=smoothCooling>0.001F?new AABB(
                        cx+(b.minX-cx)*(1-shrink),b.minY,cz+(b.minZ-cz)*(1-shrink),
                        cx+(b.maxX-cx)*(1-shrink),Math.max(b.minY+0.02,b.maxY-topDrop),cz+(b.maxZ-cz)*(1-shrink)):b;
                CastingMoltenFluidV046.box(out,pose.last(),sb,rawProg>0?baseColor:color,heat,fluidLight,overlay);
            }
            if(amount==200 && rawProg>0 && rawProg<60){spawnCoolingParticles(table,table.getBlockPos(),smoothCooling,false);playCoolSound(table,table.getBlockPos(),false);}
            WAS_COOLING.put(table,amount==200 && rawProg>0 && rawProg<60);
        }else if(!ready.isEmpty()) {
            if(Boolean.TRUE.equals(WAS_COOLING.put(table,false))){spawnCoolingParticles(table,table.getBlockPos(),1.0F,true);playCoolSound(table,table.getBlockPos(),true);}
            if(isGeHead(ready)) {
                castGeHeadPose(pose);
            } else {
                if(isHead(ready))castHeadPose(pose);
                // NONE suppresses item-camera transforms; native centering is undone once.
                pose.translate(.5,.5,.5);
            }
            Minecraft.getInstance().getItemRenderer().renderStatic(ready,ItemDisplayContext.NONE,light,overlay,pose,buffers,table.getLevel(),0);
        }
        pose.popPose();return true;
    }
    public void render(CastingCoolerEntityV009 cooler,float partial,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        if(cooler.getLevel()==null)return;
        var view=cooler.clientVisual();
        if(view==null || view.invalid())return;
        int material=CastingVisualState.material(view.content());
        int visibleAmount=Math.max(0,view.amount()-CastingPresentationV009.debit(cooler,CastingPresentationV009.receiptView(cooler)));
        if(visibleAmount>0 && material>0) {
            int rawProg=view.progress();
            float cooling=view.amount()==100?Math.min(1,rawProg/60F):0;
            float smoothCooling=view.amount()==100?Math.min(1F,(rawProg+(rawProg>0&&rawProg<60?partial:0F))/60F):0F;
            int baseColor=CastingRenderGeometry.palette(material);
            int color=CastingRenderGeometry.shade(baseColor,1-.78F*cooling);
            // Frozen64-unit area: 100mB*0.2452306 /64 =0.3831728125 height.
            double y=9+visibleAmount*CastingArtDataV009.data().unitsPerMB()/64-0.08*smoothCooling;
            double inset=0.14*smoothCooling;
            CastingMoltenFluidV046.box(CastingMoltenFluidV046.buffer(buffers),pose.last(),
                    new AABB(4+inset,9,4+inset,12-inset,Math.max(9.02,y),12-inset),
                    rawProg>0?baseColor:color,1.0F-smoothCooling,cooling<.35F?LightTexture.FULL_BRIGHT:light,overlay);
            if(view.amount()==100 && rawProg>0 && rawProg<60){spawnCoolingParticles(cooler,cooler.getBlockPos(),smoothCooling,false);playCoolSound(cooler,cooler.getBlockPos(),false);}
            else if(view.amount()>0 && view.amount()<100)playPourSound(cooler,cooler.getBlockPos());
            WAS_COOLING.put(cooler,view.amount()==100 && rawProg>0 && rawProg<60);
        }else {
            ItemStack ready=CastingPresentationV009.ready(cooler);
            if(!ready.isEmpty()) {
                if(Boolean.TRUE.equals(WAS_COOLING.put(cooler,false))){spawnCoolingParticles(cooler,cooler.getBlockPos(),1.0F,true);playCoolSound(cooler,cooler.getBlockPos(),true);}
                pose.pushPose();pose.translate(.5,12.5/16,.5);pose.scale(.35F,.35F,.35F);
                // Actual saved item including BlockStateTag/wood identity, never a generic block.
                items.renderStatic(ready,ItemDisplayContext.FIXED,light,overlay,pose,buffers,cooler.getLevel(),0);pose.popPose();
            }
        }
    }
    private static void playPourSound(net.minecraft.world.level.block.entity.BlockEntity be,
                                      net.minecraft.core.BlockPos pos) {
        var level = be.getLevel();
        if (level == null || !level.isClientSide || Minecraft.getInstance().isPaused()) return;
        long now = level.getGameTime();
        Long last = POUR_SOUND_TICK.get(be);
        if (last != null && now - last < 14L) return;
        POUR_SOUND_TICK.put(be, now);
        level.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.9, pos.getZ() + 0.5,
                com.sheralle.knightsedge.registry.ModSounds.FUEL_LAVA_POUR.get(),
                net.minecraft.sounds.SoundSource.BLOCKS, 0.55F, 1.05F, false);
    }
    private static void playCoolSound(net.minecraft.world.level.block.entity.BlockEntity be,
                                      net.minecraft.core.BlockPos pos, boolean doneBurst) {
        var level = be.getLevel();
        if (level == null || !level.isClientSide || Minecraft.getInstance().isPaused()) return;
        long now = level.getGameTime();
        Long last = COOL_SOUND_TICK.get(be);
        if (!doneBurst && last != null && now - last < 18L) return;
        COOL_SOUND_TICK.put(be, now);
        if (doneBurst) {
            level.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.95, pos.getZ() + 0.5,
                    net.minecraft.sounds.SoundEvents.LAVA_EXTINGUISH,
                    net.minecraft.sounds.SoundSource.BLOCKS, 0.36F, 0.95F, false);
            level.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.9, pos.getZ() + 0.5,
                    net.minecraft.sounds.SoundEvents.ANVIL_PLACE,
                    net.minecraft.sounds.SoundSource.BLOCKS, 0.14F, 1.75F, false);
        } else {
            level.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.95, pos.getZ() + 0.5,
                    net.minecraft.sounds.SoundEvents.LAVA_EXTINGUISH,
                    net.minecraft.sounds.SoundSource.BLOCKS, 0.22F, 1.25F + level.random.nextFloat() * 0.15F, false);
        }
    }
    private static void spawnCoolingParticles(net.minecraft.world.level.block.entity.BlockEntity be,
                                              net.minecraft.core.BlockPos pos, float cooling, boolean doneBurst) {
        var level = be.getLevel();
        if (level == null || !level.isClientSide || Minecraft.getInstance().isPaused()) return;
        long now = level.getGameTime();
        Long last = COOL_PARTICLE_TICK.get(be);
        if (!doneBurst && last != null && now - last < 4L) return;
        COOL_PARTICLE_TICK.put(be, now);
        var rand = level.random;
        // Spawn above the basin rim with CAMPFIRE_COSY_SMOKE (positive upward buoyancy; never sinks below table).
        double cx = pos.getX() + 0.5, cy = pos.getY() + 1.06, cz = pos.getZ() + 0.5;
        if (doneBurst) {
            for (int i = 0; i < 6; i++) {
                level.addParticle(net.minecraft.core.particles.ParticleTypes.CAMPFIRE_COSY_SMOKE,
                        cx + (rand.nextDouble() - 0.5) * 0.28, cy, cz + (rand.nextDouble() - 0.5) * 0.28,
                        (rand.nextDouble() - 0.5) * 0.008, 0.065 + rand.nextDouble() * 0.025, (rand.nextDouble() - 0.5) * 0.008);
            }
            return;
        }
        level.addParticle(net.minecraft.core.particles.ParticleTypes.CAMPFIRE_COSY_SMOKE,
                cx + (rand.nextDouble() - 0.5) * 0.22, cy, cz + (rand.nextDouble() - 0.5) * 0.22,
                (rand.nextDouble() - 0.5) * 0.006, 0.055 + rand.nextDouble() * 0.02, (rand.nextDouble() - 0.5) * 0.006);
        if (cooling < 0.45F && rand.nextFloat() < 0.45F) {
            level.addParticle(net.minecraft.core.particles.ParticleTypes.SMALL_FLAME,
                    cx + (rand.nextDouble() - 0.5) * 0.20, cy - 0.04, cz + (rand.nextDouble() - 0.5) * 0.20,
                    0, 0.025, 0);
        }
    }
    private static void spawnAlloyMoldParticles(net.minecraft.world.level.block.entity.BlockEntity be,
                                                net.minecraft.core.BlockPos pos) {
        var level = be.getLevel();
        if (level == null || !level.isClientSide || Minecraft.getInstance().isPaused()) return;
        long now = level.getGameTime();
        Long last = ALLOY_FX_TICK.get(be);
        if (last != null && now - last < 4L) return;
        ALLOY_FX_TICK.put(be, now);
        var rand = level.random;
        double cx = pos.getX() + 0.5, cy = pos.getY() + 1.06, cz = pos.getZ() + 0.5;
        // 4 outer corners: hellish violet-netherite portal sparks + subtle molten crimson ember licks!
        double sx = rand.nextBoolean() ? 0.39 : -0.39;
        double sz = rand.nextBoolean() ? 0.39 : -0.39;
        level.addParticle(net.minecraft.core.particles.ParticleTypes.REVERSE_PORTAL,
                cx + sx, cy + rand.nextDouble() * 0.08, cz + sz,
                -sx * 0.08, 0.025 + rand.nextDouble() * 0.02, -sz * 0.08);
        if (rand.nextFloat() < 0.72F) {
            double ex = (rand.nextDouble() - 0.5) * 0.80;
            double ez = (rand.nextDouble() - 0.5) * 0.80;
            level.addParticle(net.minecraft.core.particles.ParticleTypes.SMALL_FLAME,
                    cx + ex, cy - 0.02, cz + ez,
                    (rand.nextDouble() - 0.5) * 0.008, 0.022 + rand.nextDouble() * 0.015, (rand.nextDouble() - 0.5) * 0.008);
        }
        if (rand.nextFloat() < 0.55F) {
            level.addParticle(net.minecraft.core.particles.ParticleTypes.CRIMSON_SPORE,
                    cx + (rand.nextDouble() - 0.5) * 0.72, cy + 0.10, cz + (rand.nextDouble() - 0.5) * 0.72,
                    0, 0.012, 0);
        }
    }
    static void castHeadPose(PoseStack pose) {
        pose.translate(0,Fill.HEAD_CENTER_Y/16,.5/16);
        pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(90));
        // The inventory models are authored at half the cavity depth.
        pose.scale(1,1,2);
        pose.translate(0,0,-.5);
    }
    static void castGeHeadPose(PoseStack pose) {
        // Lay *_gehead.json flat inside mold_gehead cavity (X=[2.5..13.5], Z=[4.375..10.375], Y=[0.8..4.8]).
        pose.translate(0.5, 2.8 / 16.0, 7.375 / 16.0);
        pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(-90.0F));
        pose.scale(1.0F, 1.0F, 15.0F);
        pose.translate(0.0, -0.002 / 16.0, 0.0);
    }
    private static boolean isHead(ItemStack stack){for(var head:CastingRegistry.HEADS.values())if(stack.is(head.get()))return true;return false;}
    private static boolean isGeHead(ItemStack stack){for(var head:CastingRegistry.GE_HEADS.values())if(stack.is(head.get()))return true;return false;}
    static void model(ResourceLocation id,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        var baked=Minecraft.getInstance().getModelManager().getModel(id);
        VertexConsumer out=buffers.getBuffer(RenderType.entityCutoutNoCull(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS));
        var random=net.minecraft.util.RandomSource.create(0);
        for(var q:baked.getQuads(null,null,random))out.putBulkData(pose.last(),q,1,1,1,light,overlay);
        for(Direction face:Direction.values())for(var q:baked.getQuads(null,face,random))out.putBulkData(pose.last(),q,1,1,1,light,overlay);
    }
    private static void box(VertexConsumer out,PoseStack.Pose pose,AABB b,int color,int light,int overlay) {
        float x0=(float)b.minX/16,y0=(float)b.minY/16,z0=(float)b.minZ/16,x1=(float)b.maxX/16,y1=(float)b.maxY/16,z1=(float)b.maxZ/16;
        face(out,pose,color,light,overlay,0,-1,0,x0,y0,z1,x0,y0,z0,x1,y0,z0,x1,y0,z1);
        face(out,pose,color,light,overlay,0,1,0,x0,y1,z0,x0,y1,z1,x1,y1,z1,x1,y1,z0);
        face(out,pose,color,light,overlay,-1,0,0,x0,y0,z0,x0,y0,z1,x0,y1,z1,x0,y1,z0);
        face(out,pose,color,light,overlay,1,0,0,x1,y0,z1,x1,y0,z0,x1,y1,z0,x1,y1,z1);
        face(out,pose,color,light,overlay,0,0,-1,x1,y0,z0,x0,y0,z0,x0,y1,z0,x1,y1,z0);
        face(out,pose,color,light,overlay,0,0,1,x0,y0,z1,x1,y0,z1,x1,y1,z1,x0,y1,z1);
    }
    private static void face(VertexConsumer out,PoseStack.Pose p,int color,int light,int overlay,float nx,float ny,float nz,
                             float ax,float ay,float az,float bx,float by,float bz,float cx,float cy,float cz,float dx,float dy,float dz) {
        vertex(out,p,color,light,overlay,nx,ny,nz,ax,ay,az,0,1);
        vertex(out,p,color,light,overlay,nx,ny,nz,bx,by,bz,0,0);
        vertex(out,p,color,light,overlay,nx,ny,nz,cx,cy,cz,1,0);
        vertex(out,p,color,light,overlay,nx,ny,nz,dx,dy,dz,1,1);
    }
    private static void vertex(VertexConsumer out,PoseStack.Pose p,int color,int light,int overlay,float nx,float ny,float nz,float x,float y,float z,float u,float v) {
        out.vertex(p.pose(),x,y,z).color(color>>16&255,color>>8&255,color&255,255).uv(u,v).overlayCoords(overlay).uv2(light).normal(p.normal(),nx,ny,nz).endVertex();
    }
}
