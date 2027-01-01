package com.sheralle.knightsedge.client.casting;

import com.google.gson.*;
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import com.sheralle.knightsedge.casting.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.*;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.Vec3;
import java.io.*;
import java.util.*;

/** Late-bound approved geometry only. Missing art leaves the native functional placeholders.
 * All dynamic quantities originate in the bounded server snapshot, not a demo clock. */
public final class CastingModularVisuals extends SimplePreparableReloadListener<JsonObject> {
    static final ResourceLocation RESOURCE=new ResourceLocation("knights_edge","casting/modular-visuals.json");
    private static volatile JsonObject data;
    private static final Map<CastingMachineEntity,Long> smokeTicks=new WeakHashMap<>();
    protected JsonObject prepare(ResourceManager resources,ProfilerFiller profiler){
        var resource=resources.getResource(RESOURCE);if(resource.isEmpty())return null;
        try(Reader reader=resource.get().openAsReader()){
            JsonObject root=JsonParser.parseReader(reader).getAsJsonObject();
            if(!root.has("approved_runtime") || !root.get("approved_runtime").getAsString().equals("S011"))return null;
            if(!root.get("schema").getAsString().equals("casting_modular_structure_v3"))throw new JsonParseException("Invalid modular visual schema");
            JsonArray columns=root.getAsJsonObject("mold").getAsJsonArray("columns");
            if(columns==null || columns.isEmpty() || columns.size()>1024)throw new JsonParseException("Invalid cavity budget");
            double volume=0;
            for(JsonElement element:columns){
                JsonObject column=element.getAsJsonObject();double[] a=vector(column.getAsJsonArray("min")),b=vector(column.getAsJsonArray("max"));
                for(int i=0;i<3;i++)if(a[i]>=b[i] || a[i]<0 || b[i]>16)throw new JsonParseException("Invalid cavity column");
                volume+=(b[0]-a[0])*(b[1]-a[1])*(b[2]-a[2]);
            }
            double expected=root.getAsJsonObject("mold").get("volume_units3").getAsDouble();
            if(!Double.isFinite(expected) || expected<=0 || Math.abs(volume-expected)>1e-7)throw new JsonParseException("Cavity volume mismatch");
            for(int i=0;i<columns.size();i++)for(int j=0;j<i;j++){
                var a=columns.get(i).getAsJsonObject();var b=columns.get(j).getAsJsonObject();
                double[] amin=vector(a.getAsJsonArray("min")),amax=vector(a.getAsJsonArray("max")),bmin=vector(b.getAsJsonArray("min")),bmax=vector(b.getAsJsonArray("max"));
                if(amin[0]<bmax[0] && amax[0]>bmin[0] && amin[1]<bmax[1] && amax[1]>bmin[1] && amin[2]<bmax[2] && amax[2]>bmin[2])throw new JsonParseException("Overlapping cavity columns");
            }
            return root;
        }catch(IOException | IllegalStateException | NullPointerException failure){throw new JsonParseException("Incomplete approved modular visual binding",failure);}
    }
    protected void apply(JsonObject root,ResourceManager resources,ProfilerFiller profiler){data=root;smokeTicks.clear();}
    static boolean enabled(){return data!=null;}
    static double batchVolume(){return data.getAsJsonObject("mold").get("volume_units3").getAsDouble();}
    static double poolArea(){return data.getAsJsonObject("crucible").getAsJsonObject("active_footprint").get("area").getAsDouble();}
    static java.util.List<Vec3> drain(CastingMachineEntity machine){
        var outlet=module(machine,CastingAssemblyLayout.Role.OUTLET);
        if(!CastingHollow.is(machine) || outlet==null)return java.util.List.of();
        var result=new java.util.ArrayList<Vec3>();
        for(JsonElement point:data.getAsJsonObject("crucible").getAsJsonArray("gravity_drain_to_outlet")){double[] p=vector(point.getAsJsonArray());result.add(new Vec3(p[0],(machine.assemblyHeight-1)*16+p[1],p[2]));}
        return result;
    }
    private static double[] vector(JsonArray array){
        if(array==null || array.size()!=3)throw new JsonParseException("Invalid modular vector");
        double[] result=new double[3];for(int i=0;i<3;i++){result[i]=array.get(i).getAsDouble();if(!Double.isFinite(result[i]))throw new JsonParseException("Nonfinite modular vector");}
        return result;
    }
    static double fillHeight(double milliBuckets){
        JsonArray columns=data.getAsJsonObject("mold").getAsJsonArray("columns");double lo=0,hi=16,target=batchVolume()*Math.max(0,Math.min(100,milliBuckets))/100;
        for(int i=0;i<48;i++){double mid=(lo+hi)/2,total=0;for(JsonElement e:columns){var c=e.getAsJsonObject();double[] a=vector(c.getAsJsonArray("min")),b=vector(c.getAsJsonArray("max"));total+=(b[0]-a[0])*(b[2]-a[2])*Math.max(0,Math.min(b[1]-a[1],mid-a[1]));}if(total<target)lo=mid;else hi=mid;}
        return (lo+hi)/2;
    }
    static double contactHeight(double milliBuckets){
        JsonObject contact=data.getAsJsonObject("mold").getAsJsonObject("pour_contact_column");
        return moldTranslation()[1]+Math.max(contact.get("min_y").getAsDouble(),Math.min(contact.get("max_y").getAsDouble(),fillHeight(milliBuckets)));
    }
    static void fill(PoseStack pose,MultiBufferSource buffers,double milliBuckets,int color,int light,int overlay){
        if(milliBuckets<=0)return;double level=fillHeight(milliBuckets);
        pose.pushPose();double[] t=moldTranslation();pose.translate(t[0]/16,t[1]/16,t[2]/16);
        for(JsonElement element:data.getAsJsonObject("mold").getAsJsonArray("columns")){
            var c=element.getAsJsonObject();double[] a=vector(c.getAsJsonArray("min")),b=vector(c.getAsJsonArray("max"));double y=Math.min(b[1],level);
            if(y>a[1])CastingRenderGeometry.box(pose,buffers,(float)a[0],(float)a[1],(float)a[2],(float)b[0],(float)y,(float)b[2],color,255,light,overlay);
        }
        pose.popPose();
    }
    static void inserted(ItemRenderer renderer,ItemStack stack,CastingMachineEntity machine,PoseStack pose,MultiBufferSource buffers,int light,int overlay,boolean head){
        if(stack.isEmpty())return;
        pose.pushPose();
        double[] t=moldTranslation();pose.translate(t[0]/16,t[1]/16,t[2]/16);
        if(head){pose.translate(0,10/16.0,.5/16.0);pose.mulPose(Axis.XP.rotationDegrees(90));}
        pose.translate(.5,.5,.5);renderer.renderStatic(stack,ItemDisplayContext.NONE,light,overlay,pose,buffers,machine.getLevel(),0);pose.popPose();
    }
    private static double[] moldTranslation(){return vector(data.getAsJsonObject("mold").getAsJsonObject("table_transform").getAsJsonArray("translation"));}
    private static CastingAssemblyLayout.Cell module(CastingMachineEntity machine,CastingAssemblyLayout.Role role){
        var plan=CastingAssembly.plan(machine);var cell=plan==null?null:plan.cells().stream().filter(c->c.role()==role).findFirst().orElse(null);
        if(cell==null)return null;
        BlockPos pos=CastingAssembly.cell(machine,cell.offset());
        if(role==CastingAssemblyLayout.Role.OUTLET)return machine.footprintReady() && machine.getLevel().hasChunkAt(pos)
            && machine.getLevel().getBlockState(pos).is(net.minecraft.world.level.block.Blocks.DEEPSLATE_BRICKS)?cell:null;
        if(!machine.getLevel().hasChunkAt(pos) || !(machine.getLevel().getBlockState(pos).getBlock() instanceof CastingModuleBlock block) || block.role!=role
            || !CastingProjection.assembled(machine.getLevel().getBlockState(pos)) || !(machine.getLevel().getBlockEntity(pos) instanceof CastingModuleEntity member) || member.controller()!=machine)return null;
        return cell;
    }
    private static void translate(PoseStack pose,CastingAssemblyLayout.Cell module){pose.translate(module.offset().getX(),module.offset().getY(),module.offset().getZ());}
    private static void box(PoseStack pose,MultiBufferSource buffers,JsonObject bounds,double height,int color,int light,int overlay){
        double[] a=vector(bounds.getAsJsonArray("min")),b=vector(bounds.getAsJsonArray("max"));
        if(height<=a[1])return;CastingRenderGeometry.box(pose,buffers,(float)a[0],(float)a[1],(float)a[2],(float)b[0],(float)Math.min(height,b[1]),(float)b[2],color,255,light,overlay);
    }
    static void render(CastingMachineEntity machine,float partialTick,PoseStack pose,MultiBufferSource buffers,ItemRenderer items,int light,int overlay){
        JsonObject root=data;CastingVisualState state=machine.visual();if(root==null || !CastingHollow.is(machine) || state==null || state.phase()==CastingVisualState.Phase.INVALID)return;
        boolean formed=CastingProjection.assembled(machine.getBlockState());
        var flux=module(machine,CastingAssemblyLayout.Role.FLUX);var gauge=module(machine,CastingAssemblyLayout.Role.GAUGE);var material=module(machine,CastingAssemblyLayout.Role.MATERIAL);
        Direction front=machine.getBlockState().getValue(CastingMachineBlock.FACING);
        pose.pushPose();CastingRenderGeometry.facing(pose,front);
        var furnace=state.furnace();int remaining=furnace.getInt("Remaining"),duration=furnace.getInt("Duration");
        boolean fresh=Math.abs(machine.getLevel().getGameTime()-state.tick())<=2,burning=formed && fresh && state.burning();
        double fuelFraction=duration>0?(double)remaining/duration:0;
        JsonObject fuel=root.getAsJsonObject("ports").getAsJsonObject("fuel");double[] pitMin=vector(fuel.getAsJsonObject("pit").getAsJsonArray("min"));
        if(fuelFraction>0){
            if(furnace.getBoolean("Lava"))CastingRenderGeometry.lava(pose,buffers,fuel.getAsJsonObject("pit"),(float)(pitMin[1]+(fuel.get("maximum_lava_y").getAsDouble()-pitMin[1])*fuelFraction),burning?LightTexture.FULL_BRIGHT:light,overlay);
            else{
                ItemStack active=ItemStack.of(furnace.getCompound("BurningInput"));
                pose.pushPose();pose.translate(.5,3.0/16,.5);pose.scale(.25F,.25F,.25F);items.renderStatic(active,ItemDisplayContext.GROUND,light,overlay,pose,buffers,machine.getLevel(),0);pose.popPose();
                if(burning)CastingRenderGeometry.flame(pose,buffers,4,3,5,12,9,13,overlay);
            }
        }
        if(material!=null){
        pose.pushPose();translate(pose,material);
        double[] open=vector(root.getAsJsonObject("ports").getAsJsonObject("material").getAsJsonArray("open_translation"));if(state.grilleOpen())pose.translate(open[0]/16,open[1]/16,open[2]/16);
        model("casting_module_grate",pose,buffers,light,overlay);pose.popPose();
        }
        var bellows=module(machine,CastingAssemblyLayout.Role.BELLOWS);
        if(bellows!=null){
            pose.pushPose();translate(pose,bellows);
            double pull=machine.bellowsPull(partialTick);
            pose.pushPose();pose.translate(0,0,-pull/16);
            model("casting_module_bellows",pose,buffers,light,overlay);pose.popPose();
            // S009 exports the closed wood shell and shaft wiper. Internal folded skins
            // are structural collision data only, not a world or item draw partition.
            pose.popPose();
        }
        if(formed){
        pose.pushPose();pose.translate(0,machine.assemblyHeight-1,0);
        JsonObject crucible=root.getAsJsonObject("crucible");double bottom=crucible.get("bottom").getAsDouble(),area=crucible.getAsJsonObject("active_footprint").get("area").getAsDouble();
        boolean melting=state.phase()==CastingVisualState.Phase.MELTING || state.phase()==CastingVisualState.Phase.PAUSED || state.progress()>0;
        double mb=state.amount()>0 || state.phase()==CastingVisualState.Phase.TRANSFER?CastingFlowGeometry.furnaceMilliBuckets(machine):melting?state.progress():0;
        if(state.material()>0 && mb>0){
            JsonObject footprint=crucible.getAsJsonObject("active_footprint");JsonArray x=footprint.getAsJsonArray("x"),z=footprint.getAsJsonArray("z");
            CastingRenderGeometry.box(pose,buffers,x.get(0).getAsFloat(),(float)bottom,z.get(0).getAsFloat(),x.get(1).getAsFloat(),(float)(bottom+mb*batchVolume()/100/area),z.get(1).getAsFloat(),CastingRenderGeometry.palette(state.material()),255,LightTexture.FULL_BRIGHT,overlay);
        }
        if(state.material()>0)CastingInputGeometry.renderBound(machine,state,pose,buffers,light,overlay,bottom,area,batchVolume());
        pose.popPose();
        }
        if(flux!=null && state.fluxCount()>0){
            pose.pushPose();translate(pose,flux);
            CastingRenderGeometry.box(pose,buffers,4.75F,15.2F,4.75F,11.25F,15.2F+.3F*state.fluxCount()/64,11.25F,0xdddbbb,255,light,overlay);pose.popPose();
        }
        if(gauge!=null && CastingProjection.assembled(machine.getBlockState())){
            pose.pushPose();translate(pose,gauge);
            needle(pose,buffers,furnace.getDouble("Degrees"),false,light,overlay);pose.popPose();
        }
        pose.popPose();
        if(burning){
            long now=machine.getLevel().getGameTime();
            if(now%3==0 && smokeTicks.getOrDefault(machine,-1L)!=now){
                smokeTicks.put(machine,now);double[] p=vector(root.getAsJsonObject("smoke").getAsJsonArray("emitter_structure_top_relative"));
                BlockPos cell=machine.getBlockPos();
                // Particle positions rotate forward once; hit normalization is inverse.
                double a=Math.toRadians(CastingPorts.yaw(front)),x=8+(p[0]-8)*Math.cos(a)-(p[2]-8)*Math.sin(a),z=8+(p[0]-8)*Math.sin(a)+(p[2]-8)*Math.cos(a);
                machine.getLevel().addParticle(net.minecraft.core.particles.ParticleTypes.LARGE_SMOKE,cell.getX()+x/16,cell.getY()+machine.assemblyHeight-1+p[1]/16,cell.getZ()+z/16,0,.025,0);
            }
        }
        if(formed)CastingFlowGeometry.render(machine,partialTick,pose,buffers,overlay);
    }
    static void needle(PoseStack pose,MultiBufferSource buffers,double degrees,boolean standalone,int light,int overlay){
        JsonObject root=data;if(root==null)return;
        JsonObject gauge=root.getAsJsonObject("gauge");
        double[] pivot=vector(gauge.getAsJsonArray("pivot"));
        var bounds=gauge.getAsJsonObject("needle_local_bounds");
        if(bounds==null)return;
        double[] a=vector(bounds.getAsJsonArray("min")),b=vector(bounds.getAsJsonArray("max"));
        pose.pushPose();pose.translate(pivot[0]/16,(pivot[1]-(standalone?2:0))/16,pivot[2]/16);
        pose.mulPose(Axis.ZP.rotationDegrees((float)(60-120*Math.max(0,Math.min(1600,degrees))/1600)));
        CastingRenderGeometry.box(pose,buffers,(float)a[0],(float)a[1],(float)a[2],(float)b[0],(float)b[1],(float)b[2],0x181d18,255,light,overlay);
        pose.popPose();
    }
    private static void model(String name,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        var model=Minecraft.getInstance().getModelManager().getModel(new ResourceLocation("knights_edge","block/"+name));
        var out=buffers.getBuffer(RenderType.entityCutoutNoCull(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS));
        var random=net.minecraft.util.RandomSource.create(0);
        for(var quad:model.getQuads(null,null,random))out.putBulkData(pose.last(),quad,1,1,1,light,overlay);
        for(Direction side:Direction.values())for(var quad:model.getQuads(null,side,random))out.putBulkData(pose.last(),quad,1,1,1,light,overlay);
    }
}
