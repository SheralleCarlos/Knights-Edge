package com.sheralle.knightsedge.client.casting;

import com.sheralle.knightsedge.casting.*;
import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Instrument-local HUD, reading the same accepted owner snapshot as the physical displays. */
final class CastingReadoutV009 {
    private enum Instrument { NONE, TEMPERATURE, PRESSURE, VALVE }
    private static final class Surface {
        final Instrument instrument;
        final Vec3 a,u,v,n;
        final double uu,uv,vv,det,x0,y0,z0,x1,y1,z1;
        Surface(Instrument instrument,Vec3 a,Vec3 b,Vec3 c){
            this.instrument=instrument;this.a=a;u=b.subtract(a);v=c.subtract(a);n=u.cross(v);
            uu=u.dot(u);uv=u.dot(v);vv=v.dot(v);det=uu*vv-uv*uv;
            x0=Math.min(a.x,Math.min(b.x,c.x));y0=Math.min(a.y,Math.min(b.y,c.y));z0=Math.min(a.z,Math.min(b.z,c.z));
            x1=Math.max(a.x,Math.max(b.x,c.x));y1=Math.max(a.y,Math.max(b.y,c.y));z1=Math.max(a.z,Math.max(b.z,c.z));
        }
        double intersection(Vec3 from,Vec3 delta){
            double ex=from.x+delta.x,ey=from.y+delta.y,ez=from.z+delta.z;
            if(det<=1e-20 || Math.max(from.x,ex)<x0 || Math.min(from.x,ex)>x1
                || Math.max(from.y,ey)<y0 || Math.min(from.y,ey)>y1
                || Math.max(from.z,ez)<z0 || Math.min(from.z,ez)>z1)return Double.POSITIVE_INFINITY;
            double denominator=delta.x*n.x+delta.y*n.y+delta.z*n.z;
            if(denominator==0)return Double.POSITIVE_INFINITY;
            double distance=((a.x-from.x)*n.x+(a.y-from.y)*n.y+(a.z-from.z)*n.z)/denominator;
            if(distance<0 || distance>1)return Double.POSITIVE_INFINITY;
            double x=from.x+distance*delta.x-a.x,y=from.y+distance*delta.y-a.y,z=from.z+distance*delta.z-a.z;
            double wu=x*u.x+y*u.y+z*u.z,wv=x*v.x+y*v.y+z*v.z;
            double s=(vv*wu-uv*wv)/det,t=(uu*wv-uv*wu)/det;
            return s>=-1e-10 && t>=-1e-10 && s+t<=1+1e-10?distance:Double.POSITIVE_INFINITY;
        }
    }
    private static final class HitSurfaces {
        static final Map<Integer,List<Surface>> BY_HEIGHT=read();
        private static Map<Integer,List<Surface>> read(){
            Map<Integer,List<Surface>> result=new HashMap<>();
            for(int height=2;height<=4;height++){
                List<Surface> surfaces=new ArrayList<>();
                var layout=CastingFrozenModelsV009.Data.ROOT.getAsJsonObject("layouts").getAsJsonObject("H"+height);
                for(JsonElement raw:layout.getAsJsonArray("assembled_elements")){
                    var e=raw.getAsJsonObject();if(e.has("visibility") && !e.get("visibility").getAsBoolean())continue;String name=e.get("name").getAsString();
                    Instrument kind=name.startsWith("r002_temperature_") || name.startsWith("r002_gauge_")?Instrument.TEMPERATURE
                        :name.startsWith("r002_quantity_pressure_")?Instrument.PRESSURE:Instrument.NONE;
                    if(kind==Instrument.NONE)continue;
                    if(e.get("type").getAsString().equals("cube")){cube(surfaces,kind,e);continue;}
                    if(!e.get("type").getAsString().equals("mesh"))continue;
                    var vertices=e.getAsJsonObject("vertices");
                    for(var entry:e.getAsJsonObject("faces").entrySet()){
                        var face=entry.getValue().getAsJsonObject();if(!face.has("texture") || face.get("texture").isJsonNull())continue;
                        var ids=face.getAsJsonArray("vertices");
                        if(ids.size()<3)continue;
                        Vec3 a=point(vertices.getAsJsonArray(ids.get(0).getAsString()));
                        for(int i=1;i+1<ids.size();i++)surfaces.add(new Surface(kind,a,point(vertices.getAsJsonArray(ids.get(i).getAsString())),point(vertices.getAsJsonArray(ids.get(i+1).getAsString()))));
                    }
                }
                result.put(height,List.copyOf(surfaces));
            }
            return Map.copyOf(result);
        }
        private static void cube(List<Surface> surfaces,Instrument kind,JsonObject e){
            Vec3 a=point(e.getAsJsonArray("from")),b=point(e.getAsJsonArray("to"));double[] low={a.x,a.y,a.z},high={b.x,b.y,b.z};
            for(var entry:e.getAsJsonObject("faces").entrySet()){
                var face=entry.getValue().getAsJsonObject();if(!face.has("texture") || face.get("texture").isJsonNull())continue;
                Direction d=Direction.byName(entry.getKey());if(d==null)continue;
                int axis=d.getAxis().ordinal(),u=(axis+1)%3,v=(axis+2)%3;Vec3[] points=new Vec3[4];
                for(int i=0;i<4;i++){
                    double[] p=low.clone();p[axis]=d.getAxisDirection()==Direction.AxisDirection.POSITIVE?high[axis]:low[axis];
                    p[u]=(i==1 || i==2)?high[u]:low[u];p[v]=i>=2?high[v]:low[v];points[i]=new Vec3(p[0],p[1],p[2]);
                }
                surfaces.add(new Surface(kind,points[0],points[1],points[2]));surfaces.add(new Surface(kind,points[0],points[2],points[3]));
            }
        }
        private static Vec3 point(JsonArray p){return new Vec3(p.get(0).getAsDouble(),p.get(1).getAsDouble(),p.get(2).getAsDouble());}
    }
    private static Instrument instrument(CastingFuelEntityV009 owner,BlockHitResult hit,boolean valve){
        if(valve)return Instrument.VALVE;
        var mc=Minecraft.getInstance();var camera=mc.getCameraEntity();
        if(camera==null || mc.player==null || hit.getType()!=net.minecraft.world.phys.HitResult.Type.BLOCK)return Instrument.NONE;
        // GameRenderer.pick starts at this interpolated eye. Its first hit is the strict HUD ray end.
        Vec3 eye=camera.getEyePosition(mc.getFrameTime()),end=hit.getLocation();
        double lengthSquared=eye.distanceToSqr(end),reach=mc.player.getBlockReach();
        if(!Double.isFinite(lengthSquared) || !Double.isFinite(reach) || lengthSquared<1e-12 || reach<=0 || lengthSquared>reach*reach)return Instrument.NONE;
        var plan=owner.layout();Vec3 origin=new Vec3(owner.getBlockPos().getX(),owner.getBlockPos().getY(),owner.getBlockPos().getZ());
        Vec3 from=CastingHollow.inverseD4(eye.subtract(origin),plan.front(),plan.mirrored()).scale(16).add(16,0,32);
        Vec3 to=CastingHollow.inverseD4(end.subtract(origin),plan.front(),plan.mirrored()).scale(16).add(16,0,32),delta=to.subtract(from);
        Instrument nearest=Instrument.NONE;double best=Double.POSITIVE_INFINITY;
        for(var surface:HitSurfaces.BY_HEIGHT.getOrDefault(plan.height(),List.of())){
            double distance=surface.intersection(from,delta);
            if(distance<best){best=distance;nearest=surface.instrument;}
        }
        return nearest;
    }
    static void draw(GuiGraphics graphics,int width,int height) {
        var mc=Minecraft.getInstance();if(mc.level==null || mc.options.hideGui || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType()!=net.minecraft.world.phys.HitResult.Type.BLOCK)return;
        CastingFuelEntityV009 owner=null;var entity=mc.level.getBlockEntity(hit.getBlockPos());
        if(entity instanceof CastingFuelEntityV009 fuel)owner=fuel;
        else if(entity instanceof CastingModuleEntity module)owner=module.fuelController();
        else if(entity instanceof CastingTankEntityV009 tank)owner=tank.fuel();
        else if(entity instanceof CastingValveModuleEntityV035 valve)owner=valve.fuel();
        if(owner==null) {
            var binding=CastingWorldContextV009.binding(mc.level,hit.getBlockPos());
            if(binding!=null && mc.level.getBlockEntity(binding.owner) instanceof CastingFuelEntityV009 fuel)owner=fuel;
        }
        if(owner==null)return;var view=CastingPresentationV009.view(owner);
        if(view.isEmpty() || view.getBoolean("Invalid"))return;
        boolean valve=entity instanceof CastingValveModuleEntityV035;
        var formedBinding=CastingWorldContextV009.binding(mc.level,owner.getBlockPos());
        if(!valve && (formedBinding==null || !view.getBoolean("Formed") || !view.hasUUID("Epoch") || !formedBinding.epoch.equals(view.getUUID("Epoch"))))return;
        Instrument kind=instrument(owner,hit,valve);
        List<Component> lines=new ArrayList<>();
        if(kind==Instrument.TEMPERATURE){
            lines.add(Component.literal(String.format(Locale.ROOT,"%.1f ℃",view.getDouble("Degrees"))));
            if (view.getInt("MeltThreshold") > 0) {
                int threshold = view.getInt("MeltThreshold");
                lines.add(Component.translatable(
                    threshold > CastingHeat.MAX_TEMPERATURE
                        ? "casting.knights_edge.readout.melt_point_flux"
                        : "casting.knights_edge.readout.melt_point",
                    threshold));
            }
            var burnEstimate=estimatedBurnLine(view);
            if(burnEstimate!=null)lines.add(burnEstimate);
        }else if(kind==Instrument.PRESSURE){
            lines.add(Component.translatable("casting.knights_edge.readout.total_liquid",view.getInt("Amount")+"/"+view.getInt("Capacity")));
            if(view.getBoolean("GasBound") && CastingWorldContextV009.binding(mc.level,owner.getBlockPos())!=null){
                var pressure=Component.translatable("casting.knights_edge.readout.absolute_pressure",String.format(Locale.ROOT,"%.3f",view.getCompound("Gas").getDouble("AbsoluteKPa")));
                var reading=CastingManometerRendererV009.reading(view,view.getInt("Height"));
                if(view.getInt("VisualVersion")>=7)pressure=Component.translatable("casting.knights_edge.readout.chamber_prefix").append(pressure);
                lines.add(pressure);
                lines.add(Component.literal(String.format(Locale.ROOT,"%.1f ℃",view.getDouble("Degrees"))));
                if(reading==null)lines.add(Component.translatable("casting.knights_edge.status.instrument_unbound"));
                else if(reading.range()!=CastingManometerV009.Range.IN_RANGE)lines.add(Component.translatable("casting.knights_edge.status.pressure_out_of_range"));
            }else lines.add(Component.translatable(view.getCompound("Gas").getBoolean("MeasurementConflict")?"casting.knights_edge.status.pressure_out_of_range":"casting.knights_edge.status.instrument_unbound"));
        }else if(kind==Instrument.VALVE){
            int rate=view.contains("ValveRate",3)?view.getInt("ValveRate"):view.getBoolean("ValveOpen")?20:0;
            var flow=view.getCompound("Flow");long age=mc.level.getGameTime()-flow.getLong("CommitTick");
            int actual=age>=0 && age<=2 && flow.getLong("CommitTick")==view.getLong("Tick")?flow.getInt("Committed"):0;
            var status=Component.translatable("casting.knights_edge.valve."+(rate==0?"closed":actual>0?"flowing":"stalled"));
            lines.add(Component.translatable(view.contains("ValvePresence",1) && view.getByte("ValvePresence")==0?"casting.knights_edge.valve.absent":"casting.knights_edge.valve.setting",rate));
            if(actual>0 && flow.getInt("Wasted")>0)lines.add(Component.translatable("casting.knights_edge.valve.wasted",flow.getInt("Wasted")));
            lines.add(Component.translatable("casting.knights_edge.valve.actual",actual,status));
        }
        if(lines.isEmpty())return;
        int textWidth=0;for(Component line:lines)textWidth=Math.max(textWidth,mc.font.width(line));
        int textHeight=lines.size()*11-2;
        int x,y;
        if(kind==Instrument.PRESSURE){
            // Dock lower-center above hotbar so pressure readout never obscures upper-right sight-glass ticks.
            x=Math.max(5,Math.min((width-textWidth)/2,width-textWidth-5));
            y=Math.max(5,Math.min(height-textHeight-64,height-textHeight-5));
        }else{
            x=Math.max(5,Math.min(width/2+12,width-textWidth-5));
            y=Math.max(5,Math.min(height/2+12,height-textHeight-5));
        }
        int left=x-5,top=y-5,right=x+textWidth+5,bottom=y+textHeight+5;
        graphics.fill(left+1,top+1,right-1,bottom-1,0xe0000000);
        graphics.fill(left,top,right,top+1,0xffffb11b);graphics.fill(left,bottom-1,right,bottom,0xffffb11b);
        graphics.fill(left,top+1,left+1,bottom-1,0xffffb11b);graphics.fill(right-1,top+1,right,bottom-1,0xffffb11b);
        for(Component line:lines){graphics.drawString(mc.font,line,x,y,0xffffffff,true);y+=11;}
    }
    static Component estimatedBurnLine(CompoundTag view) {
        if(!view.getBoolean("Burning") || !view.contains("EstimatedBurnTicks",Tag.TAG_LONG))return null;
        long ticks=view.getLong("EstimatedBurnTicks");
        if(ticks<=0)return null;
        long seconds=ticks/20+(ticks%20==0?0:1);
        return Component.translatable("casting.knights_edge.readout.burn_remaining",String.format(Locale.ROOT,"%d:%02d",seconds/60,seconds%60));
    }
    private CastingReadoutV009(){}
}
