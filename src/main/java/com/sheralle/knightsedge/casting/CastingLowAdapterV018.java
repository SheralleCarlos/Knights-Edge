package com.sheralle.knightsedge.casting;

import com.google.gson.*;
import java.util.*;
import java.util.function.Function;
import net.minecraft.core.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;

/** Paid native pipe cells carry authored adapters; no world proxies or fluid inventory. */
public final class CastingLowAdapterV018 {
    public record Attachment(List<BlockPos> cells,BlockPos following,String kind,BlockState followingState,boolean complete){
        public Attachment{cells=List.copyOf(cells);}
        public int slot(BlockPos pos){return cells.indexOf(pos);}
    }
    public static BlockPos output(BlockPos owner,CastingStructureV009.Layout layout,boolean tank){
        return tank && layout.height()>2?owner.offset(CastingStructureV009.transform(new BlockPos(-1,2,-1),layout.front(),layout.mirrored()))
            :layout.at(owner,layout.role(CastingStructureV009.Role.OUTLET));
    }
    /** Frozen outlet shell only, not an enlarged operation box. Caller must prove the native first hit. */
    public static boolean outletSurface(CastingStructureV009.Layout layout,boolean tank,Vec3 ownerRelative){
        Vec3 p=CastingHollow.inverseD4(ownerRelative,layout.front(),layout.mirrored()).scale(16).add(16,0,32);
        JsonObject outlet=Data.CONTRACT.getAsJsonObject("ports").getAsJsonObject("outlet");
        JsonObject bounds=tank?outlet.getAsJsonObject("by_layout").getAsJsonObject("H"+layout.height()+"_tank").getAsJsonObject("body"):
            outlet.getAsJsonObject("face_bounds_H2");
        Vec3 lo=vector(bounds.getAsJsonArray("min")),hi=vector(bounds.getAsJsonArray("max"));
        if(!tank){lo=lo.add(0,16*(layout.height()-2),0);hi=hi.add(0,16*(layout.height()-2),0);}
        double roundoff=8*Math.ulp(Math.max(1,Math.max(Math.abs(p.x),Math.max(Math.abs(p.y),Math.abs(p.z)))));
        return p.x>=lo.x-roundoff && p.x<=hi.x+roundoff && p.y>=lo.y-roundoff && p.y<=hi.y+roundoff && p.z>=lo.z-roundoff && p.z<=hi.z+roundoff;
    }
    public static List<BlockPos> watched(BlockPos owner,CastingStructureV009.Layout layout,boolean tank){
        BlockPos first=output(owner,layout,tank).relative(layout.role(CastingStructureV009.Role.OUTLET).facing());
        int count=cellCount(layout.height(),tank,"mold");List<BlockPos> result=new ArrayList<>();
        for(int slot=0;slot<=count;slot++)result.add(first.below(slot));
        return List.copyOf(result);
    }
    static Attachment capture(BlockPos owner,CastingStructureV009.Layout layout,boolean tank,Function<BlockPos,BlockState> loadedState){
        List<BlockPos> watched=watched(owner,layout,tank);int count=watched.size()-1;
        Direction travel=layout.role(CastingStructureV009.Role.OUTLET).facing();List<BlockPos> cells=new ArrayList<>();
        for(int slot=0;slot<count;slot++){
            BlockPos pos=watched.get(slot);BlockState state=loadedState.apply(pos);
            if(!pipe(state,slot==0?travel.getOpposite():Direction.UP) || state.getValue(CastingPipeBlock.OUT)!=Direction.DOWN)
                return cells.isEmpty()?null:new Attachment(cells,pos,"mold",state,false);
            cells.add(pos);
        }
        BlockPos following=watched.get(count);BlockState next=loadedState.apply(following);
        if(next!=null && next.is(CastingRegistry.TABLE.get()))return new Attachment(cells,following,"mold",next,true);
        // Cooler routing retains its existing two-cell adapter; mold geometry is never used for it.
        if(tank && count==2 && next!=null && (next.is(CastingRegistry.COOLER.get()) || pipe(next,Direction.UP)))
            return new Attachment(cells,following,"cooler",next,true);
        return new Attachment(cells,following,"mold",next,false);
    }
    /** Correct only the terminal of the owned source column above a real casting table. */
    static void alignTerminal(net.minecraft.world.level.Level level,BlockPos owner,CastingStructureV009.Layout layout,boolean tank){
        if(level.isClientSide || level.captureBlockSnapshots || level.restoringBlockSnapshots)return;
        var cells=watched(owner,layout,tank);var travel=layout.role(CastingStructureV009.Role.OUTLET).facing();
        for(int i=0;i<cells.size()-1;i++){
            var pos=cells.get(i);if(!level.hasChunkAt(pos))return;var state=level.getBlockState(pos);
            if(!pipe(state,i==0?travel.getOpposite():Direction.UP))return;
            if(i==cells.size()-2 && level.hasChunkAt(cells.get(i+1)) && level.getBlockState(cells.get(i+1)).is(CastingRegistry.TABLE.get())){
                if(state.getValue(CastingPipeBlock.OUT)!=Direction.DOWN)level.setBlock(pos,state.setValue(CastingPipeBlock.OUT,Direction.DOWN),3);return;
            }
            if(state.getValue(CastingPipeBlock.OUT)!=Direction.DOWN)return;
        }
    }
    private static boolean pipe(BlockState state,Direction in){
        return state!=null && state.is(CastingRegistry.PIPE.get()) && !state.getValue(CastingPipeBlock.CONNECTOR) && CastingPipeBlock.valid(state) && state.getValue(CastingPipeBlock.IN)==in;
    }
    private static final class Data {
        static final JsonObject ROOT=CastingArtDataV009.fixed("multiblock-geometry.json",CastingArtDataV009.GEOMETRY_SHA,Set.of("external_routes_by_layout","external_routes","receivers"));
        static final JsonObject CONTRACT=CastingArtDataV009.fixed("multiblock-contract.json",CastingArtDataV009.CONTRACT_SHA,Set.of("tank","ports"));
        static final Map<String,List<Vec3>> SOURCES=sources();
        static final double[] MOLD_LEVELS=moldLevels();
        static final JsonObject TOP=top();
        private static Map<String,List<Vec3>> sources(){
            Map<String,List<Vec3>> result=new HashMap<>();
            for(int h=3;h<=4;h++){
                var tank=CONTRACT.getAsJsonObject("tank").getAsJsonObject("actual_by_H").getAsJsonObject("H"+h);
                result.put(h+":out",grounded(tank.getAsJsonArray("outlet_centerline")));
                result.put(h+":in",grounded(tank.getAsJsonArray("inlet_centerline")));
            }
            for(int h=2;h<=4;h++){
                List<Vec3> points=new ArrayList<>();
                for(Vec3 p:grounded(CONTRACT.getAsJsonObject("ports").getAsJsonObject("outlet").getAsJsonArray("actual_centerline_H2")))
                    points.add(p.add(0,16*(h-2),0));
                result.put(h+":direct",List.copyOf(points));
            }
            return Map.copyOf(result);
        }
        private static double[] moldLevels(){
            var geometry=CastingArtDataV009.data().presentation();var columns=geometry.moldColumns();
            double floor=columns.stream().filter(b->b.minX<=8 && b.maxX>=8 && b.minZ<=7.375 && b.maxZ>=7.375).mapToDouble(b->b.minY).min().orElseThrow();
            var contact=ROOT.getAsJsonObject("receivers").getAsJsonObject("mold200").getAsJsonObject("contact_column");
            double bottom=geometry.moldInsertion().y+contact.get("min_y").getAsDouble(),topLimit=geometry.moldInsertion().y+contact.get("max_y").getAsDouble();
            double[] result=new double[201];result[0]=Math.max(bottom,Math.min(topLimit,geometry.moldInsertion().y+floor));
            for(int amount=1;amount<=200;amount++){
                double lo=0,hi=16,wanted=amount*CastingArtDataV009.data().unitsPerMB();
                for(int step=0;step<48;step++){
                    double y=(lo+hi)/2,volume=0;
                    for(AABB b:columns)volume+=b.getXsize()*b.getZsize()*Math.max(0,Math.min(y,b.maxY)-b.minY);
                    if(volume<wanted)lo=y;else hi=y;
                }
                double top=floor;
                for(AABB b:columns)if(b.minX<=8 && b.maxX>=8 && b.minZ<=7.375 && b.maxZ>=7.375 && hi>b.minY)top=Math.max(top,amount==200?b.maxY:Math.min(hi,b.maxY));
                result[amount]=Math.max(bottom,Math.min(topLimit,geometry.moldInsertion().y+top));
            }
            return result;
        }
        static final Map<String,List<Vec3>> PATHS=paths();
        static final Map<String,List<Vec3>> TAILS=tails();
        private static Map<String,List<Vec3>> tails(){
            Map<String,List<Vec3>> result=new HashMap<>();
            var routes=ROOT.getAsJsonObject("external_routes").getAsJsonObject("H2").getAsJsonObject("receiver_routes");
            for(String kind:List.of("cooler")){
                List<Vec3> points=new ArrayList<>();for(JsonElement p:routes.getAsJsonArray(kind))points.add(vector(p.getAsJsonArray()));
                result.put(kind,List.copyOf(points));
            }
            return Map.copyOf(result);
        }
        private static Map<String,List<Vec3>> paths(){
            Map<String,List<Vec3>> result=new HashMap<>();
            for(int h=2;h<=4;h++)for(boolean tank:new boolean[]{false,true}){
                if(tank && h==2)continue;
                var layout=ROOT.getAsJsonObject("external_routes_by_layout").getAsJsonObject("H"+h+(tank?"_tank":""));
                List<Vec3> mold=new ArrayList<>();for(JsonElement p:layout.getAsJsonObject("mold").getAsJsonArray("flow_path"))mold.add(vector(p.getAsJsonArray()));
                result.put(h+":"+tank+":mold",List.copyOf(mold));
                if(tank)result.put(h+":true:cooler",grounded(layout.getAsJsonObject("cooler").getAsJsonArray("path")));
            }
            return Map.copyOf(result);
        }
        private static JsonObject top(){
            JsonObject top=ROOT.getAsJsonObject("receivers").getAsJsonObject("mold200").getAsJsonObject("top_pour");
            if(top==null || !top.get("name").getAsString().equals("r002_mold_top_pour_anchor"))throw new IllegalStateException("Missing mold top pour anchor");
            Vec3 entry=vector(top.getAsJsonArray("anchor_canonical"));
            Vec3 exit=vector(top.getAsJsonObject("upper_native_pipe_cell").getAsJsonArray("actual_egress_canonical"));
            if(entry.x!=exit.x || entry.z!=exit.z || entry.y>=exit.y)throw new IllegalStateException("Mold gravity gap");
            return top;
        }
    }
    public static void prepare(){topEntry().lengthSqr();}
    private static JsonObject routeTemplate(int height,boolean tank,String kind){
        if(height<2 || height>4 || tank && height==2 || !Set.of("mold","cooler").contains(kind) || kind.equals("cooler") && !tank)
            throw new IllegalArgumentException("Adapter template");
        return Data.ROOT.getAsJsonObject("external_routes_by_layout").getAsJsonObject("H"+height+(tank?"_tank":"")).getAsJsonObject(kind);
    }
    public static JsonObject template(int height,boolean tank,String kind){return routeTemplate(height,tank,kind).deepCopy();}
    public static int cellCount(int height,boolean tank,String kind){
        return kind.equals("mold")?routeTemplate(height,tank,kind).getAsJsonArray("cell_fragments").size():2;
    }
    public static JsonObject fragment(int height,boolean tank,int slot){
        var fragments=routeTemplate(height,tank,"mold").getAsJsonArray("cell_fragments");
        if(slot<0 || slot>=fragments.size())throw new IllegalArgumentException("Mold pipe slot");
        JsonObject result=fragments.get(fragments.size()-1-slot).getAsJsonObject().deepCopy();
        if(slot==0)openTop(result,tank);return result;
    }
    /** Drop the two cross-bore roof solids; shape and render use the same remaining authored walls. */
    private static void openTop(JsonObject fragment,boolean tank){
        JsonArray kept=new JsonArray();double floor=tank?0:4;
        for(JsonElement raw:fragment.getAsJsonArray("convex_solids_local")){
            double minY=Double.POSITIVE_INFINITY,minZ=Double.POSITIVE_INFINITY,maxZ=Double.NEGATIVE_INFINITY,maxX=Double.NEGATIVE_INFINITY;
            for(JsonElement face:raw.getAsJsonObject().getAsJsonArray("faces"))for(JsonElement v:face.getAsJsonArray()){
                Vec3 p=vector(v.getAsJsonArray());minY=Math.min(minY,p.y);minZ=Math.min(minZ,p.z);maxZ=Math.max(maxZ,p.z);maxX=Math.max(maxX,p.x);
            }
            if(minY>=floor+1 && minZ<9 && maxZ>7 && maxX>7)continue;kept.add(raw);
        }
        if(fragment.getAsJsonArray("convex_solids_local").size()-kept.size()!=2)throw new IllegalStateException("Expected exactly two adapter roof solids");
        fragment.add("convex_solids_local",kept);JsonObject mesh=fragment.getAsJsonObject("render_element"),vertices=new JsonObject(),faces=new JsonObject();int index=0;
        int texture=mesh.getAsJsonObject("faces").entrySet().iterator().next().getValue().getAsJsonObject().get("texture").getAsInt();
        for(JsonElement raw:kept)for(JsonElement polygon:raw.getAsJsonObject().getAsJsonArray("faces")){
            var ps=polygon.getAsJsonArray();JsonArray names=new JsonArray();JsonObject uv=new JsonObject();Vec3 a=vector(ps.get(0).getAsJsonArray()),b=vector(ps.get(1).getAsJsonArray()),c=vector(ps.get(2).getAsJsonArray());Vec3 n=b.subtract(a).cross(c.subtract(a));int axis=Math.abs(n.y)>=Math.max(Math.abs(n.x),Math.abs(n.z))?1:Math.abs(n.x)>=Math.abs(n.z)?0:2;
            for(JsonElement rawPoint:ps){Vec3 v=vector(rawPoint.getAsJsonArray());String name="open_"+vertices.size();vertices.add(name,rawPoint.deepCopy());names.add(name);uv.add(name,axis==1?array(v.x,v.z):axis==0?array(v.z,16-v.y):array(v.x,16-v.y));}
            JsonObject face=new JsonObject();face.add("vertices",names);face.add("uv",uv);face.addProperty("texture",texture);faces.add("open_"+index++,face);
        }
        mesh.add("vertices",vertices);mesh.add("faces",faces);
    }
    public static Vec3 elementOrigin(int height,boolean tank,String kind,int slot){
        return kind.equals("mold")?Vec3.ZERO:new Vec3(-16,slot==0?32:16,16);
    }
    /** Frozen flow_path is already at the bore floor, not its centerline. */
    public static List<Vec3> path(int height,boolean tank,String kind){
        return Data.PATHS.get(height+":"+tank+":"+kind);
    }
    /** A visible spill may descend only through paid prefix cells, never a missing lower adapter. */
    public static List<Vec3> visiblePath(int height,boolean tank,Attachment adapter){
        List<Vec3> source=path(height,tank,adapter.kind());if(adapter.complete())return source;
        JsonArray fragments=routeTemplate(height,tank,"mold").getAsJsonArray("cell_fragments");
        double bottom=fragments.get(fragments.size()-1).getAsJsonObject().getAsJsonArray("origin_model").get(1).getAsDouble()-16*(adapter.cells().size()-1);
        List<Vec3> result=new ArrayList<>();
        for(Vec3 p:source){
            if(p.y>=bottom){result.add(p);continue;}
            if(!result.isEmpty()){Vec3 a=result.get(result.size()-1);if(a.y>bottom)result.add(a.add(p.subtract(a).scale((bottom-a.y)/(p.y-a.y))));}break;
        }
        return List.copyOf(result);
    }
    public static List<Vec3> receiverTail(String kind){return Data.TAILS.getOrDefault(kind,List.of());}
    public static List<Vec3> grounded(JsonArray raw){
        List<Vec3> center=new ArrayList<>(),result=new ArrayList<>();for(JsonElement p:raw)center.add(vector(p.getAsJsonArray()));
        for(int i=0;i<center.size();i++){
            boolean horizontal=false;
            for(int j:new int[]{i-1,i+1})if(j>=0 && j<center.size()){
                Vec3 d=center.get(j).subtract(center.get(i));horizontal|=Math.max(Math.abs(d.x),Math.abs(d.z))>=Math.abs(d.y);
            }
            result.add(center.get(i).add(0,horizontal?-1:0,0));
        }
        return List.copyOf(result);
    }
    private record SurfacePoint(Vec3 point,double u,double v){}
    public static JsonArray elements(int height,boolean tank,String kind,int slot){
        if(kind.equals("mold")){
            JsonArray result=new JsonArray();result.add(fragment(height,tank,slot).getAsJsonObject("render_element"));return result;
        }
        if(slot<0 || slot>1)throw new IllegalArgumentException("Adapter cell slot");
        JsonArray result=new JsonArray();double min=slot==0?32:16,max=min+16;
        for(JsonElement raw:template(height,tank,kind).getAsJsonArray("elements")){
            JsonObject source=raw.getAsJsonObject(),mesh=new JsonObject(),vertices=new JsonObject(),faces=new JsonObject();
            Map<Vec3,String> ids=new HashMap<>();
            for(var entry:source.getAsJsonObject("faces").entrySet()){
                JsonObject face=entry.getValue().getAsJsonObject();List<SurfacePoint> points=new ArrayList<>();
                for(JsonElement id:face.getAsJsonArray("vertices")){
                    String key=id.getAsString();JsonArray uv=face.getAsJsonObject("uv").getAsJsonArray(key);
                    points.add(new SurfacePoint(vector(source.getAsJsonObject("vertices").getAsJsonArray(key)),uv.get(0).getAsDouble(),uv.get(1).getAsDouble()));
                }
                // The source mouth is already joined to the furnace metal; cull only this internal seam.
                if(slot==0 && points.stream().allMatch(p->p.point().x==0))continue;
                points=clipSurface(clipSurface(points,min,true),max,false);
                if(points.size()<3 || slot==1 && points.stream().allMatch(p->p.point().y==32))continue;
                Vec3 normal=Vec3.ZERO;for(int i=1;i+1<points.size();i++){normal=points.get(i).point().subtract(points.get(0).point()).cross(points.get(i+1).point().subtract(points.get(0).point()));if(normal.lengthSqr()>1e-20)break;}
                if(normal.lengthSqr()<=1e-20)continue;
                JsonObject f=face.deepCopy(),uvs=new JsonObject();JsonArray names=new JsonArray();
                for(SurfacePoint p:points){
                    String name=ids.get(p.point());
                    if(name==null){name="v"+ids.size();ids.put(p.point(),name);vertices.add(name,array(p.point().x,p.point().y,p.point().z));}
                    names.add(name);uvs.add(name,array(p.u(),p.v()));
                }
                f.add("vertices",names);f.add("uv",uvs);faces.add(entry.getKey(),f);
            }
            mesh.addProperty("type","mesh");mesh.addProperty("name",source.get("name").getAsString()+"_cell_"+slot);
            mesh.add("origin",array(0,0,0));mesh.add("rotation",array(0,0,0));mesh.add("vertices",vertices);mesh.add("faces",faces);result.add(mesh);
        }
        return result;
    }
    private static List<SurfacePoint> clipSurface(List<SurfacePoint> input,double plane,boolean lower){
        List<SurfacePoint> result=new ArrayList<>();
        for(int i=0;i<input.size();i++){
            SurfacePoint a=input.get(i),b=input.get((i+1)%input.size());boolean inside=lower?a.point().y>=plane:a.point().y<=plane,next=lower?b.point().y>=plane:b.point().y<=plane;
            if(inside)result.add(a);
            if(inside!=next){double t=(plane-a.point().y)/(b.point().y-a.point().y);result.add(new SurfacePoint(a.point().add(b.point().subtract(a.point()).scale(t)),a.u()+(b.u()-a.u())*t,a.v()+(b.v()-a.v())*t));}
        }
        List<SurfacePoint> clean=new ArrayList<>();
        for(SurfacePoint p:result)if(clean.isEmpty() || p.point().distanceToSqr(clean.get(clean.size()-1).point())>1e-24)clean.add(p);
        if(clean.size()>1 && clean.get(0).point().distanceToSqr(clean.get(clean.size()-1).point())<=1e-24)clean.remove(clean.size()-1);
        return clean;
    }
    private static JsonArray array(double... values){JsonArray result=new JsonArray();for(double v:values)result.add(v);return result;}
    public static Vec3 topEntry(){return vector(Data.TOP.getAsJsonArray("anchor_canonical"));}
    public static double moldSurface(int amount){return Data.MOLD_LEVELS[Math.max(0,Math.min(200,amount))];}
    /** Same receipt-owned path as the client ribbon, clipped against the actual gas domain. No world queries. */
    public static double gasAllocation(CastingFuelEntityV009 fuel,List<CastingPath.Segment> segments,BlockPos target,boolean mold,int retained,int moved,boolean inletPulse){
        int h=fuel.layout().height();boolean tank=fuel.physicalTank();
        var binding=CastingWorldContextV009.binding(fuel.getLevel(),fuel.getBlockPos());
        var adapter=binding==null || binding.adapter==null || !binding.adapter.complete()?null:binding.adapter;
        String kind=adapter!=null?adapter.kind():"cooler";int prefix=adapter==null?0:adapter.cells().size();
        List<Vec3> route=new ArrayList<>();
        if(inletPulse){
            route.add(world(fuel,new Vec3(24,16*(h-1)+6.5,32)));
            var inlet=Data.SOURCES.get(h+":in");for(Vec3 p:inlet)route.add(world(fuel,p));
            Vec3 last=inlet.get(inlet.size()-1);route.add(world(fuel,new Vec3(last.x,Data.SOURCES.get(h+":out").get(0).y,last.z)));
        }
        for(Vec3 p:Data.SOURCES.get(h+(tank?":out":":direct")))route.add(world(fuel,p));
        if(adapter!=null)for(Vec3 p:path(h,tank,kind))route.add(world(fuel,p));
        for(int i=prefix;i<segments.size();i++){
            var segment=segments.get(i);route.add(port(segment.pos(),segment.in()));
            route.add(new Vec3(segment.pos().getX()+.5,segment.pos().getY()+1.3/16,segment.pos().getZ()+.5));
            if(i+1<segments.size())route.add(port(segment.pos(),segment.out()));
        }
        if(adapter!=null && segments.size()==prefix){
            if(mold)route.add(world(fuel,topEntry()));
            else for(Vec3 p:receiverTail(kind)){Vec3 next=world(fuel,p);if(next.y<=route.get(route.size()-1).y+1e-7)route.add(next);}
        }
        double surface=mold?moldSurface(retained):9+retained*CastingArtDataV009.data().unitsPerMB()/64;
        route.add(new Vec3(target.getX()+.5,target.getY()+surface/16,target.getZ()+.5));
        Vec3 c0=world(fuel,new Vec3(2,2,2)),c1=world(fuel,new Vec3(46,16*h-1,46));
        AABB domain=new AABB(c0,c1);double total=0,inside=0;
        for(int i=1;i<route.size();i++){
            Vec3 a=route.get(i-1),b=route.get(i),d=b.subtract(a);double length=d.length(),enter=0,exit=1;
            double[] start={a.x,a.y,a.z},delta={d.x,d.y,d.z},lo={domain.minX,domain.minY,domain.minZ},hi={domain.maxX,domain.maxY,domain.maxZ};
            for(int k=0;k<3;k++){
                if(delta[k]==0){if(start[k]<lo[k] || start[k]>hi[k])exit=-1;}
                else{double x=(lo[k]-start[k])/delta[k],y=(hi[k]-start[k])/delta[k];enter=Math.max(enter,Math.min(x,y));exit=Math.min(exit,Math.max(x,y));}
            }
            total+=length;inside+=length*Math.max(0,exit-enter);
        }
        return total>0?moved*inside/total:0;
    }
    private static Vec3 world(CastingFuelEntityV009 fuel,Vec3 p){
        var layout=fuel.layout();return CastingWallDataV009.point(p.subtract(16,0,32).scale(1.0/16),layout.front(),layout.mirrored()).add(fuel.getBlockPos().getX(),fuel.getBlockPos().getY(),fuel.getBlockPos().getZ());
    }
    private static Vec3 port(BlockPos p,Direction face){return new Vec3(p.getX()+.5+face.getStepX()*.5,p.getY()+(face==Direction.UP?1:face==Direction.DOWN?0:1.3/16),p.getZ()+.5+face.getStepZ()*.5);}
    public static Vec3 vector(JsonArray a){
        if(a==null || a.size()!=3)throw new IllegalStateException("Low adapter vector");
        Vec3 p=new Vec3(a.get(0).getAsDouble(),a.get(1).getAsDouble(),a.get(2).getAsDouble());
        if(!Double.isFinite(p.x) || !Double.isFinite(p.y) || !Double.isFinite(p.z))throw new IllegalStateException("Low adapter finite");return p;
    }
    private CastingLowAdapterV018(){}
}
