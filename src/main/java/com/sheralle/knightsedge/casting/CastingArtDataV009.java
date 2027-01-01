package com.sheralle.knightsedge.casting;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Immutable bundled physics provenance. Resource-pack textures do not rewrite paid server geometry. */
public final class CastingArtDataV009 {
    public static final String ROOT = "/assets/knights_edge/casting/";
    public static final String GEOMETRY_SHA = "BB11536F2772EC7BF04F0AEB5741F69C1C5779175B2633794DBE598EEF6B9596";
    public static final String HANDOFF_SHA = "B0A3F3EDE8506C18758BDB00CEEB51CF0C0155419FA248F9F2604DD935B84523";
    public static final String CONTRACT_SHA = "C06907C5A98CAD6AC403CBD41C91C92EE2856E473EB9D8E3FF72F94530F3C72A";
    /** v2 uses stationary free space before current moving/load/measurement-liquid displacement. */
    public record Cavity(double restFreeM3, double topY) {}

    /** Exact precomputed disjoint-domain volumes; absent legacy art is deliberately unbound. */
    public record LiquidLockShape(Map<Integer,List<AABB>> fills,Map<Integer,List<List<Vec3>>> surfaces) {
        public LiquidLockShape{fills=Map.copyOf(fills);surfaces=Map.copyOf(surfaces);}
        public LiquidLockShape(Map<Integer,List<AABB>> fills){this(fills,Map.of());}
    }
    public record GateBinding(String name,UUID uuid,String signal,Vec3 pivot,Vec3 axis,double openDegrees) {}
    public record OutletLaneData(String id,double freeUnits,String sourceDomain,LiquidLockShape liquid,
                                 List<GateBinding> gates,String closedVoidSHA,String selector) {
        public OutletLaneData{gates=List.copyOf(gates);}
    }
    public record VacuumLayout(double meltUnits,double fireboxUnits,double tankUnits,double referenceHeadspaceUnits,
                               double materialLockUnits,double fluxLockUnits,double tankEntryUnits,List<OutletLaneData> outletLanes,
                               double pumpSweptUnits,double meltBreachArea,double tankBreachArea,double fireboxOpenArea,
                               Vec3 pumpExhaust,Vec3 combustionFlue,LiquidLockShape entryLiquid,
                               Vec3 materialLoad,Vec3 fluxLoad,Vec3 paidFlux) {
        public VacuumLayout{outletLanes=List.copyOf(outletLanes);}
    }
    public record Motion(List<AABB> boxes,double pistonArea,double travel){
        public Motion{boxes=List.copyOf(boxes);}
        public double volume(double pull){
            if(!Double.isFinite(pull) || pull<0 || pull>travel)throw new IllegalArgumentException("Bellows pose");
            double sum=0;
            for(int mask=1;mask<8;mask++){
                double x0=2,y0=2,z0=2,x1=46,y1=31,z1=46;
                for(int k=0;k<3;k++)if((mask&(1<<k))!=0){AABB b=boxes.get(k);x0=Math.max(x0,b.minX);y0=Math.max(y0,b.minY);z0=Math.max(z0,b.minZ+pull);x1=Math.min(x1,b.maxX);y1=Math.min(y1,b.maxY);z1=Math.min(z1,b.maxZ+pull);}
                double v=Math.max(0,x1-x0)*Math.max(0,y1-y0)*Math.max(0,z1-z0);sum+=(Integer.bitCount(mask)%2==1?1:-1)*v;
            }
            return sum;
        }
    }
    public record SourceRoute(double lengthUnits,double insideLengthUnits) {}
    public record Transform(List<Double> matrix,int determinant){public Transform{matrix=List.copyOf(matrix);}}
    public record Window(AABB bounds,Vec3 frontAmount,Vec3 frontPressure,Vec3 sideAmount,Vec3 sidePressure,
                         Vec3 frontSize,Vec3 sideSize,double frontYaw,double sideYaw) {}
    public record Manometer(CastingManometerV009.Geometry geometry,List<AABB> well,List<AABB> reference,List<AABB> connectors) {
        public Manometer{well=List.copyOf(well);reference=List.copyOf(reference);connectors=List.copyOf(connectors);}
    }
    public record PresentationGeometry(Map<String,Transform> d4,Vec3 ownerOrigin,List<AABB> moldColumns,Vec3 moldInsertion,
                                       Set<String> moldNames,Map<Integer,Window> windows,Map<Integer,Manometer> manometers){
        public PresentationGeometry{d4=Map.copyOf(d4);moldColumns=List.copyOf(moldColumns);moldNames=Set.copyOf(moldNames);windows=Map.copyOf(windows);manometers=Map.copyOf(manometers);}
    }
    public record Data(Map<String,Cavity> cavities, double unitsPerMB, double lavaVolumeUnits,
                       double openAreaM2, double closedAreaM2, Map<String,String> textures, Map<String,SourceRoute> routes, Map<String,Map<BlockPos,Double>> stationaryCells, PresentationGeometry presentation,Motion motion,Map<String,VacuumLayout> vacuumLayouts) {
        public Data { cavities=Map.copyOf(cavities); textures=Map.copyOf(textures);routes=Map.copyOf(routes);stationaryCells=Map.copyOf(stationaryCells);vacuumLayouts=Map.copyOf(vacuumLayouts); }
        public VacuumLayout vacuum(int height,boolean tank){return vacuumLayouts.get("H"+height+(tank && height>2?"_tank":""));}
        public SourceRoute route(int height,boolean tank){return routes.get("H"+height+(tank && height>2?"_tank":""));}
        public Map<BlockPos,Double> stationary(int height,boolean tank){return stationaryCells.get("H"+height+(tank && height>2?"_tank":""));}
        public Cavity cavity(int height, boolean tank) {
            Cavity value=cavities.get("H"+height+(tank && height>2?"_tank":""));
            if(value==null)throw new IllegalArgumentException("Missing frozen cavity");
            return value;
        }
    }
    private static final class Holder { static final Data DATA=load(); }
    public static Data data() { return Holder.DATA; }
    private static Data load() {
        JsonObject geometry=fixed("multiblock-geometry.json",GEOMETRY_SHA,Set.of("schema","gas_cavity_by_layout","textures","coordinates","receivers","vacuum_domains_v1","layouts"));
        JsonObject handoff=read("multiblock-runtime-handoff.json",HANDOFF_SHA,null);
        JsonObject contract=fixed("multiblock-contract.json",CONTRACT_SHA,null);
        if(!geometry.get("schema").getAsString().equals("casting_multiblock_geometry_r002")
            || !contract.get("schema").getAsString().equals("casting_multiblock_art_r002"))
            throw new IllegalStateException("Unapproved frozen casting data");
        JsonObject coordinates=geometry.getAsJsonObject("coordinates");
        Map<String,Transform> d4=new HashMap<>();
        for(JsonElement raw:coordinates.getAsJsonArray("D4")){
            JsonObject transform=raw.getAsJsonObject();JsonArray matrix=transform.getAsJsonArray("matrix_row_major");
            List<Double> values=new ArrayList<>();
            if(matrix.size()!=16)throw new IllegalStateException("D4 matrix");
            for(JsonElement value:matrix){double n=value.getAsDouble();if(!Double.isFinite(n) || Math.abs(n)>48)throw new IllegalStateException("D4 coefficient");values.add(n);}
            int determinant=transform.get("determinant").getAsInt();
            if((determinant!=1 && determinant!=-1) || values.get(15)!=1
                || d4.put(transform.get("id").getAsString(),new Transform(values,determinant))!=null)throw new IllegalStateException("D4 orientation");
        }
        if(d4.size()!=8)throw new IllegalStateException("D4 count");
        Map<String,Cavity> cavities=new HashMap<>();
        JsonObject byLayout=geometry.getAsJsonObject("gas_cavity_by_layout");
        for(String name:List.of("H2","H3","H3_tank","H4","H4_tank")){
            JsonObject entry=byLayout.getAsJsonObject(name);
            double free=number(entry,"static_free_m3",0,36);
            double units=number(entry,"static_free_units3",0,147456);
            double domain=number(entry,"domain_volume_units3",0,147456);
            double physical=number(entry,"static_solid_union_units3",0,147456);
            double sealed=number(entry,"excluded_sealed_void_working_domain_overlap_units3",0,147456);
            if(Math.abs(free*4096-units)>1e-6 || Math.abs(domain-physical-sealed-units)>1e-6)
                throw new IllegalStateException("Cavity physical/sealed units");
            double top=entry.getAsJsonObject("domain").getAsJsonArray("max").get(1).getAsDouble();
            cavities.put(name,new Cavity(free,top));
        }
        JsonObject partition=read("gas-projection.json","F10CB6F9EACF328951EE22741AFD47BE790FFC32C8CE63740D6BE48775BEFD13",null);
        if(!partition.get("schema").getAsString().equals("casting_gas_projection_v2")
            || !partition.get("source_geometry_sha256").getAsString().equals(GEOMETRY_SHA))throw new IllegalStateException("Gas partition provenance");
        JsonObject movement=partition.getAsJsonObject("motion");List<AABB> moving=new ArrayList<>();
        for(String name:List.of("piston","rod","grip")){
            JsonObject box=movement.getAsJsonObject(name);Vec3 a=vector(box.getAsJsonArray("min")),b=vector(box.getAsJsonArray("max"));
            if(a.x>=b.x || a.y>=b.y || a.z>=b.z || a.y<2 || b.y>31)throw new IllegalStateException("Frozen moving part");moving.add(new AABB(a,b));
        }
        if(movement.get("travel_units").getAsDouble()!=2.5 || movement.get("stationary_swept_overlap_units3").getAsDouble()!=0)throw new IllegalStateException("Moving sweep derivation");
        Motion motion=new Motion(moving,moving.get(0).getXsize()*moving.get(0).getYsize(),2.5);
        Map<String,Map<BlockPos,Double>> stationary=new HashMap<>();
        for(String name:cavities.keySet()){
            JsonObject entry=partition.getAsJsonObject("layouts").getAsJsonObject(name);
            Map<BlockPos,Double> cells=new HashMap<>();double sum=0;
            int height=name.charAt(1)-'0';
            for(JsonElement raw:entry.getAsJsonArray("cells")){
                JsonObject cell=raw.getAsJsonObject();JsonArray offset=cell.getAsJsonArray("offset");
                if(offset.size()!=3)throw new IllegalStateException("Gas cell dimension");
                int[] xyz=new int[3];
                for(int k=0;k<3;k++){
                    double value=offset.get(k).getAsDouble();xyz[k]=(int)value;
                    if(!Double.isFinite(value) || value!=xyz[k])throw new IllegalStateException("Gas cell integer");
                }
                BlockPos pos=new BlockPos(xyz[0],xyz[1],xyz[2]);
                double volume=cell.get("stationary_units3").getAsDouble();
                if(xyz[0]<-1 || xyz[0]>1 || xyz[1]<0 || xyz[1]>=height || xyz[2]<-2 || xyz[2]>0
                    || !Double.isFinite(volume) || volume<0 || volume>4096 || cells.put(pos,volume)!=null)
                    throw new IllegalStateException("Gas cell bounds");
                sum+=volume;
            }
            if(cells.size()!=height*9 || Math.abs(sum-entry.get("stationary_units3").getAsDouble())>1e-5
                || entry.get("reported_stationary_units3").getAsDouble()!=byLayout.getAsJsonObject(name).get("static_solid_union_units3").getAsDouble())
                throw new IllegalStateException("Gas union partition");
            double domain=entry.get("domain_units3").getAsDouble(),sealed=entry.get("sealed_void_units3").getAsDouble();
            if(domain!=byLayout.getAsJsonObject(name).get("domain_volume_units3").getAsDouble()
                || sealed!=byLayout.getAsJsonObject(name).get("excluded_sealed_void_working_domain_overlap_units3").getAsDouble())throw new IllegalStateException("Gas derivation domain/void");
            double exact=number(entry,"static_free_m3",0,36);
            if(Math.abs(exact*4096-domain+sum+sealed)>1e-6)throw new IllegalStateException("Exact derived gas free space");
            cavities.put(name,new Cavity(exact,cavities.get(name).topY()));
            stationary.put(name,Map.copyOf(cells));
        }
        JsonObject mold=contract.getAsJsonObject("mold");
        double perMB=number(mold,"unit_volume_per_mB",0,1);
        if(Math.abs(perMB*200-number(mold,"volume_units3",0,200))>1e-7)
            throw new IllegalStateException("Shared casting volume");
        JsonObject receiver=geometry.getAsJsonObject("receivers").getAsJsonObject("mold200");
        JsonArray columns=receiver.getAsJsonArray("columns");List<AABB> moldColumns=new ArrayList<>();double moldVolume=0;
        if(columns.isEmpty() || columns.size()>1024 || receiver.get("capacity_mB").getAsInt()!=200)
            throw new IllegalStateException("Current shared mold budget");
        for(JsonElement raw:columns){
            JsonObject column=raw.getAsJsonObject();Vec3 a=vector(column.getAsJsonArray("min")),b=vector(column.getAsJsonArray("max"));
            if(a.x<0 || a.y<0 || a.z<0 || b.x>16 || b.y>16 || b.z>16 || a.x>=b.x || a.y>=b.y || a.z>=b.z)
                throw new IllegalStateException("Current mold bounds");
            AABB box=new AABB(a,b);
            for(AABB previous:moldColumns)if(previous.intersects(box))throw new IllegalStateException("Current mold overlap");
            moldColumns.add(box);moldVolume+=(b.x-a.x)*(b.y-a.y)*(b.z-a.z);
        }
        if(Math.abs(moldVolume-perMB*200)>1e-7)throw new IllegalStateException("Shared200mB mold union");
        Vec3 insertion=vector(receiver.getAsJsonArray("mold_origin")).subtract(vector(receiver.getAsJsonArray("table_origin")));
        Set<String> moldNames=new HashSet<>();
        for(JsonElement name:mold.getAsJsonObject("runtime_binding").getAsJsonArray("mold_only_element_names"))
            if(!moldNames.add(name.getAsString()))throw new IllegalStateException("Duplicate mold selector");
        Set<String> selected=new HashSet<>();
        for(JsonElement element:receiver.getAsJsonArray("elements")) {
            String name=element.getAsJsonObject().get("name").getAsString();if(moldNames.contains(name))selected.add(name);
        }
        if(moldNames.isEmpty() || !selected.equals(moldNames))throw new IllegalStateException("Missing canonical mold shell");
        JsonObject window=contract.getAsJsonObject("pressure_window");Map<Integer,Window> windows=new HashMap<>();
        JsonObject sizes=window.getAsJsonObject("text_plane_sizes"),sideSizes=window.getAsJsonObject("side_text_plane_sizes");
        for(int height=2;height<=4 && window.has("number_anchor_by_H");height++) {
            String key="H"+height;JsonObject bounds=window.getAsJsonObject("bounds_by_H").getAsJsonObject(key);
            windows.put(height,new Window(new AABB(vector(bounds.getAsJsonArray("min")),vector(bounds.getAsJsonArray("max"))),
                vector(window.getAsJsonObject("number_anchor_by_H").getAsJsonArray(key)),vector(window.getAsJsonArray("pressure_anchor")),
                vector(window.getAsJsonObject("outer_number_anchor_by_H").getAsJsonArray(key)),vector(window.getAsJsonArray("outer_pressure_anchor")),
                new Vec3(sizes.getAsJsonArray("amount").get(0).getAsDouble(),sizes.getAsJsonArray("amount").get(1).getAsDouble(),sizes.getAsJsonArray("absolute_pressure").get(1).getAsDouble()),
                new Vec3(sideSizes.getAsJsonArray("amount").get(0).getAsDouble(),sideSizes.getAsJsonArray("amount").get(1).getAsDouble(),sideSizes.getAsJsonArray("absolute_pressure").get(1).getAsDouble()),
                window.getAsJsonObject("readout_orientation_y_radians").get("front").getAsDouble(),
                window.getAsJsonObject("readout_orientation_y_radians").get("outer").getAsDouble()));
        }
        PresentationGeometry presentation=new PresentationGeometry(d4,vector(coordinates.getAsJsonArray("owner_model_origin")),moldColumns,insertion,moldNames,windows,manometers(contract));
        JsonObject pool=contract.getAsJsonObject("fuel").getAsJsonObject("lava_pool_bounds");
        JsonArray min=pool.getAsJsonArray("min"),max=pool.getAsJsonArray("max");
        double fuelVolume=1;
        for(int i=0;i<3;i++)fuelVolume*=max.get(i).getAsDouble()-min.get(i).getAsDouble();
        if(!Double.isFinite(fuelVolume) || fuelVolume<=0)throw new IllegalStateException("Fuel geometry");
        double openArea=0,materialArea=0;
        for(JsonElement raw:handoff.getAsJsonObject("gas_cavity").getAsJsonArray("apertures_H2")){
            JsonObject aperture=raw.getAsJsonObject();JsonArray lo=aperture.getAsJsonArray("min"),hi=aperture.getAsJsonArray("max");
            boolean up=aperture.get("face").getAsString().equals("up");
            double area=(hi.get(0).getAsDouble()-lo.get(0).getAsDouble())
                *(hi.get(up?2:1).getAsDouble()-lo.get(up?2:1).getAsDouble());
            openArea+=area;
            if(aperture.get("name").getAsString().equals("material"))materialArea=area;
        }
        // Exact projected union: seven .26-wide bars over6.39 high, three .22 crossbars;
        // their intersections are removed once. All grate bars remain outside gas-domain Z=46.
        double grilleSolid=CastingGasBindingV009.grilleBlockingUnits(false);
        double openGrilleSolid=CastingGasBindingV009.grilleBlockingUnits(true);
        Map<String,String> textures=new HashMap<>();
        for(var entry:contract.getAsJsonObject("texture_binding").entrySet())
            textures.put(entry.getKey(),entry.getValue().getAsString());
        if(geometry.getAsJsonArray("textures").size()>10)textures.put("t10","knights_edge:block/casting/instrument_neutral_swatch");
        if(geometry.getAsJsonArray("textures").size()>16 || textures.size()>17)
            throw new IllegalStateException("Frozen atlas bindings");
        Map<String,SourceRoute> routes=new HashMap<>();
        for(int height=2;height<=4;height++){
            JsonArray points=contract.getAsJsonObject("ports").getAsJsonObject("outlet").getAsJsonArray("actual_centerline_H2");
            routes.put("H"+height,route(points,16*(height-2),height));
            if(height>2)routes.put("H"+height+"_tank",route(contract.getAsJsonObject("tank").getAsJsonObject("actual_by_H")
                .getAsJsonObject("H"+height).getAsJsonArray("outlet_centerline"),0,height));
        }
        return new Data(cavities,perMB,fuelVolume,(openArea-Math.min(materialArea,openGrilleSolid))/256,
            (openArea-Math.min(materialArea,grilleSolid))/256,textures,routes,stationary,presentation,motion,vacuumLayouts(contract,geometry));
    }
    /** Horizontal exact clipping of the author's disjoint convex negative, precomputed once for1..20mB. */
    private static LiquidLockShape convexLiquidShape(JsonArray source,double unit){
        if(source==null || source.isEmpty() || source.size()>512)throw new IllegalStateException("Bounded lock negative required");
        List<List<List<Vec3>>> pieces=new ArrayList<>();double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY,total=0;
        for(JsonElement raw:source){
            JsonArray fs=raw.getAsJsonArray();if(fs.size()<4 || fs.size()>16)throw new IllegalStateException("Lock convex faces");
            List<List<Vec3>> faces=new ArrayList<>();
            for(JsonElement f:fs){
                JsonArray points=f.getAsJsonArray();if(points.size()<3 || points.size()>32)throw new IllegalStateException("Lock polygon budget");
                List<Vec3> face=new ArrayList<>();
                for(JsonElement p:points){Vec3 v=vector(p.getAsJsonArray());if(v.x<0 || v.x>48 || v.z<0 || v.z>48 || v.y<0 || v.y>80)throw new IllegalStateException("Lock negative bounds");
                    min=Math.min(min,v.y);max=Math.max(max,v.y);face.add(v);}
                faces.add(List.copyOf(face));
            }
            total+=polyVolume(faces);pieces.add(List.copyOf(faces));
        }
        if(total<20*unit)throw new IllegalStateException("Actual lock negative cannot fit20mB");
        Map<Integer,List<List<Vec3>>> surfaces=new HashMap<>();surfaces.put(0,List.of());
        for(int amount=1;amount<=20;amount++){
            double lo=min,hi=max,wanted=amount*unit;
            for(int step=0;step<48;step++){
                double mid=(lo+hi)/2,volume=0;for(var piece:pieces)volume+=polyVolume(clipWater(piece,mid));
                if(volume<wanted)lo=mid;else hi=mid;
            }
            List<List<Vec3>> faces=new ArrayList<>();double actual=0;
            for(var piece:pieces){var clipped=clipWater(piece,(lo+hi)/2);actual+=polyVolume(clipped);faces.addAll(clipped);}
            if(Math.abs(actual-wanted)>1e-7)throw new IllegalStateException("Actual lock fluid volume");
            surfaces.put(amount,List.copyOf(faces));
        }
        return new LiquidLockShape(Map.of(),surfaces);
    }
    private static List<List<Vec3>> clipWater(List<List<Vec3>> source,double y){
        List<List<Vec3>> result=new ArrayList<>();List<Vec3> cap=new ArrayList<>();
        for(var face:source){
            List<Vec3> clipped=new ArrayList<>();
            for(int i=0;i<face.size();i++){
                Vec3 a=face.get(i),b=face.get((i+1)%face.size());boolean ai=a.y<=y,bi=b.y<=y;
                if(ai)clipped.add(a);
                if(ai!=bi){
                    Vec3 p=a.add(b.subtract(a).scale((y-a.y)/(b.y-a.y)));clipped.add(p);
                    if(cap.stream().noneMatch(v->v.distanceToSqr(p)<1e-20))cap.add(p);
                }
            }
            if(clipped.size()>=3)result.add(List.copyOf(clipped));
        }
        if(cap.size()>=3){
            double x=0,z=0;for(Vec3 p:cap){x+=p.x;z+=p.z;}final double cx=x/cap.size(),cz=z/cap.size();
            cap.sort(Comparator.comparingDouble(p->-Math.atan2(p.z-cz,p.x-cx)));result.add(List.copyOf(cap));
        }
        return result;
    }
    private static double polyVolume(List<List<Vec3>> faces){
        if(faces.isEmpty())return 0;Vec3 origin=faces.get(0).get(0);double sum=0;
        for(var f:faces)for(int i=1;i+1<f.size();i++)sum+=f.get(0).subtract(origin).dot(f.get(i).subtract(origin).cross(f.get(i+1).subtract(origin)))/6;
        return Math.abs(sum);
    }
    private static double moldUnit(JsonObject contract){return number(contract.getAsJsonObject("mold"),"unit_volume_per_mB",0,1);}
    private static LiquidLockShape liquidLockShape(JsonArray columns,double unit){
        if(columns==null || columns.size()>64)throw new IllegalStateException("Bounded exact liquid-lock columns required");
        List<AABB> boxes=new ArrayList<>();double total=0,min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;
        for(JsonElement raw:columns){
            JsonObject e=raw.getAsJsonObject();AABB b=new AABB(vector(e.getAsJsonArray("min")),vector(e.getAsJsonArray("max")));
            if(b.getXsize()<=0 || b.getYsize()<=0 || b.getZsize()<=0 || b.minX<0 || b.maxX>48 || b.minZ<0 || b.maxZ>48 || b.minY<0 || b.maxY>80)
                throw new IllegalStateException("Liquid lock column bounds");
            for(AABB prior:boxes)if(prior.intersects(b))throw new IllegalStateException("Liquid lock column overlap");
            boxes.add(b);total+=b.getXsize()*b.getYsize()*b.getZsize();min=Math.min(min,b.minY);max=Math.max(max,b.maxY);
        }
        Map<Integer,List<AABB>> fills=new HashMap<>();fills.put(0,List.of());
        if(boxes.isEmpty())return new LiquidLockShape(fills);
        if(total+1e-8<20*unit)throw new IllegalStateException("Liquid lock cannot hold the paid quantum");
        for(int amount=1;amount<=20;amount++){
            double lo=min,hi=max,wanted=amount*unit;
            for(int i=0;i<64;i++){
                double mid=(lo+hi)/2,sum=0;for(AABB b:boxes)sum+=b.getXsize()*b.getZsize()*Math.max(0,Math.min(b.maxY,mid)-b.minY);
                if(sum<wanted)lo=mid;else hi=mid;
            }
            List<AABB> fill=new ArrayList<>();
            for(AABB b:boxes)if(hi>b.minY)fill.add(new AABB(b.minX,b.minY,b.minZ,b.maxX,Math.min(hi,b.maxY),b.maxZ));
            fills.put(amount,List.copyOf(fill));
        }
        return new LiquidLockShape(fills);
    }
    private static double vacuumNumber(JsonObject source,String key,double min,double max){
        if(!source.has(key) || !source.get(key).isJsonPrimitive() || !source.get(key).getAsJsonPrimitive().isNumber())
            throw new IllegalStateException("Numeric vacuum field required: "+key);
        double n=source.get(key).getAsDouble();
        if(!Double.isFinite(n) || n<min || n>max || min==max
            && source.get(key).getAsBigDecimal().compareTo(java.math.BigDecimal.valueOf(min))!=0)
            throw new IllegalStateException("Vacuum field bounds "+key);
        return n;
    }
    private static List<OutletLaneData> outletLanes(JsonObject layout,String layoutName,double unit){
        JsonArray rows=layout.getAsJsonArray("outlet_lanes_v1");
        if(rows==null || rows.isEmpty() || rows.size()>2)throw new IllegalStateException("Independent outlet lanes required");
        String partition=layout.get("geometry_partition_sha256").getAsString();
        if(!partition.matches("[A-Fa-f0-9]{64}"))throw new IllegalStateException("Outlet partition proof");
        List<OutletLaneData> lanes=new ArrayList<>();Set<String> ids=new HashSet<>(),signals=new HashSet<>();Set<UUID> uuids=new HashSet<>();
        for(JsonElement raw:rows){
            JsonObject e=raw.getAsJsonObject();String id=e.get("id").getAsString(),source=e.get("source_domain").getAsString();
            if(!id.matches("[a-z][a-z0-9_]{0,31}") || !ids.add(id)
                || !source.equals(layoutName.endsWith("_tank")?"TANK":"MELT"))
                throw new IllegalStateException("Outlet lane identity/domain");
            for(String flag:List.of("independent_gas_ledger","independent_paid_transit_ledger","no_inventory_extra"))
                if(!e.has(flag) || !e.get(flag).isJsonPrimitive() || !e.get(flag).getAsJsonPrimitive().isBoolean() || !e.get(flag).getAsBoolean())
                    throw new IllegalStateException("Independent paid outlet required");
            if(vacuumNumber(e,"nominal_max_paid_transit_mB",20,20)!=20)throw new IllegalStateException("Outlet quantum");
            double volume=vacuumNumber(e,"static_free_units3",20*unit,4096);
            if(volume<=20*unit || e.getAsJsonArray("liquid_columns").isEmpty())throw new IllegalStateException("Outlet headspace");
            String sha=e.get("closed_void_sha256").getAsString(),selector=e.get("final_geometry_selector").getAsString();
            if(!sha.matches("[A-Fa-f0-9]{64}") || !selector.equals("vacuum_domains_v1.layouts."+layoutName+".outlet_lanes_v1[id="+id+"].closed_void_convex"))
                throw new IllegalStateException("Outlet exact void provenance");
            List<GateBinding> gates=new ArrayList<>();
            for(String kind:List.of("gates","gas_gates")){
                JsonArray gateRows=e.getAsJsonArray(kind);
                if(gateRows==null || gateRows.size()!=2)throw new IllegalStateException("Two isolated gates required");
                for(JsonElement gateRaw:gateRows){
                    JsonObject g=gateRaw.getAsJsonObject();UUID uuid=UUID.fromString(g.get("uuid").getAsString());
                    String signal=g.get("signal").getAsString();
                    String suffix=kind.equals("gates")?(gates.isEmpty()?"inner":"outer"):(gates.size()==2?"atmosphere":"source_equalization");
                    if(!uuids.add(uuid) || !signals.add(signal) || !signal.equals("outlet_"+id+"_"+suffix)
                        || vacuumNumber(g,"closed_pose",0,0)!=0 || vacuumNumber(g,"open_pose",1,1)!=1)
                        throw new IllegalStateException("Outlet gate binding");
                    boolean hinge=kind.equals("gates");Vec3 pivot=hinge?vector(g.getAsJsonArray("pivot")):null;
                    Vec3 axis=hinge?vector(g.getAsJsonArray("axis")):null;double angle=hinge?vacuumNumber(g,"open_degrees",90,90):0;
                    if(hinge && (!g.get("kind").getAsString().equals("HINGE") || Math.abs(axis.lengthSqr()-1)>1e-10))
                        throw new IllegalStateException("Outlet hinge axis");
                    gates.add(new GateBinding(g.get("name").getAsString(),uuid,signal,pivot,axis,angle));
                }
            }
            lanes.add(new OutletLaneData(id,volume,source,liquidLockShape(e.getAsJsonArray("liquid_columns"),unit),gates,sha,selector));
        }
        return List.copyOf(lanes);
    }
    private static Map<String,VacuumLayout> vacuumLayouts(JsonObject contract,JsonObject geometry) {
        if(!contract.has("vacuum_domains_v1"))return Map.of();
        JsonObject root=contract.getAsJsonObject("vacuum_domains_v1");
        if(!root.has("version") || !root.get("version").getAsJsonPrimitive().isNumber()
            || root.get("version").getAsBigDecimal().compareTo(java.math.BigDecimal.ONE)!=0)
            throw new IllegalStateException("Vacuum geometry schema");
        String proof=root.get("domain_partition_sha256").getAsString();
        if(!proof.equals("D3260021E70379455326C742F2A8A2280D8168B5F67556A8A065F2061F063774"))throw new IllegalStateException("Vacuum domain proof");
        Map<String,VacuumLayout> result=new HashMap<>();
        for(String name:List.of("H2","H3","H3_tank","H4","H4_tank")){
            JsonObject e=root.getAsJsonObject("layouts").getAsJsonObject(name).deepCopy();
            // S044 final contract centralizes proven loading anchors and per-layout partition identity.
            JsonObject anchors=contract.getAsJsonObject("vacuum_refining").getAsJsonObject("loading_anchors").getAsJsonObject(name);
            JsonObject partition=root.getAsJsonObject("partition_proof").getAsJsonObject(name);
            String solids=partition.get("actual_solid_partition_sha256").getAsString();
            if(!solids.matches("[A-Fa-f0-9]{64}") || !partition.getAsJsonObject("closed_domain_isolation").get("distinct_required_domains").getAsBoolean())
                throw new IllegalStateException("Unproven isolated vacuum domains");
            e.addProperty("geometry_partition_sha256",solids);
            for(JsonElement raw:e.getAsJsonArray("outlet_lanes_v1")){
                JsonObject lane=raw.getAsJsonObject();String id=lane.get("id").getAsString();
                lane.addProperty("closed_void_sha256",solids);
                lane.addProperty("final_geometry_selector","vacuum_domains_v1.layouts."+name+".outlet_lanes_v1[id="+id+"].closed_void_convex");
            }
            double melt=vacuumNumber(e,"melt_static_free_units3",0,147456),fire=vacuumNumber(e,"firebox_static_free_units3",0,147456);
            double tank=vacuumNumber(e,"tank_static_free_units3",0,147456),entry=vacuumNumber(e,"tank_entry_lock_units3",0,4096);
            double head=vacuumNumber(e,"reference_headspace_units3",67.5,200000);
            double material=vacuumNumber(e,"material_lock_units3",0,4096),flux=vacuumNumber(e,"flux_lock_units3",0,4096);
            double sweep=vacuumNumber(e,"pump_swept_units3",0,4096);
            if(melt<=0 || fire<=0 || material<=0 || flux<=0 || sweep<=0
                || (tank>0)!=name.endsWith("_tank") || (entry>0)!=(tank>0))
                throw new IllegalStateException("Vacuum positive disjoint domains");
            if((tank>0)==e.getAsJsonArray("tank_entry_liquid_columns").isEmpty())
                throw new IllegalStateException("Missing actual liquid lock fill geometry");
            JsonObject geometryDomain=geometry.getAsJsonObject("vacuum_domains_v1");
            if(!geometryDomain.get("domain_partition_sha256").getAsString().equals(proof))throw new IllegalStateException("Vacuum geometry/contract partition identity");
            JsonObject actual=geometryDomain.getAsJsonObject("layouts").getAsJsonObject(name);
            List<OutletLaneData> lanes=new ArrayList<>();
            for(var lane:outletLanes(e,name,moldUnit(contract))){
                JsonObject negative=null;
                for(JsonElement raw:actual.getAsJsonArray("outlet_lanes_v1"))if(raw.getAsJsonObject().get("id").getAsString().equals(lane.id()))negative=raw.getAsJsonObject();
                if(negative==null)throw new IllegalStateException("Missing actual outlet negative");
                lanes.add(new OutletLaneData(lane.id(),lane.freeUnits(),lane.sourceDomain(),
                    convexLiquidShape(negative.getAsJsonArray("closed_void_convex"),moldUnit(contract)),lane.gates(),lane.closedVoidSHA(),lane.selector()));
            }
            JsonObject base=geometry.getAsJsonObject("layouts").getAsJsonObject(name.substring(0,2));
            JsonObject physical=name.endsWith("_tank")?base.getAsJsonObject("with_tank"):base;
            LiquidLockShape entryShape=tank>0?convexLiquidShape(physical.getAsJsonObject("vacuum").getAsJsonObject("tank_inlet").getAsJsonArray("bore_convex"),moldUnit(contract)):
                new LiquidLockShape(Map.of(0,List.of()));
            result.put(name,new VacuumLayout(melt,fire,tank,head,material,flux,entry,lanes,sweep,
                vacuumNumber(e,"melt_breach_area_units2",0,4096),vacuumNumber(e,"tank_breach_area_units2",0,4096),
                vacuumNumber(e,"firebox_open_area_units2",0,4096),vector(e.getAsJsonArray("pump_exhaust_anchor")),
                vector(e.getAsJsonArray("combustion_flue_anchor")),entryShape,
                vector(anchors.getAsJsonArray("material_loading_anchor")),vector(anchors.getAsJsonArray("flux_loading_anchor")),
                vector(anchors.getAsJsonArray("paid_flux_anchor"))));
        }
        return Map.copyOf(result);
    }
    private static Map<Integer,Manometer> manometers(JsonObject contract) {
        // Legacy S006 has no connected well contract. Do NOT reinterpret its amount strip as pressure.
        if(!contract.has("well_manometer") && !contract.has("manometer"))return Map.of();
        JsonObject source=contract.has("manometer")?currentManometer(contract.getAsJsonObject("manometer")):contract.getAsJsonObject("well_manometer");
        if(source.get("version").getAsInt()!=1)throw new IllegalStateException("Measurement geometry version");
        double fixed=number(source,"fixed_liquid_units3",0,200000);
        Map<Integer,Manometer> result=new HashMap<>();
        for(int height=2;height<=4;height++){
            JsonObject layout=source.getAsJsonObject("layouts").getAsJsonObject("H"+height);
            List<AABB> well=measurementBoxes(layout,"well_columns"),reference=measurementBoxes(layout,"reference_columns");
            List<AABB> pipes=measurementBoxes(layout,"connector_liquid_boxes");
            List<AABB> union=new ArrayList<>();union.addAll(well);union.addAll(reference);union.addAll(pipes);
            for(int i=0;i<union.size();i++)for(int j=0;j<i;j++)
                if(union.get(i).intersects(union.get(j)))throw new IllegalStateException("Measurement liquid double counted");
            boolean[] connected=new boolean[union.size()];connected[0]=true;
            ArrayDeque<Integer> frontier=new ArrayDeque<>();frontier.add(0);
            while(!frontier.isEmpty()){
                int i=frontier.remove();
                for(int j=0;j<union.size();j++)if(!connected[j] && measurementTouch(union.get(i),union.get(j))){connected[j]=true;frontier.add(j);}
            }
            for(boolean reached:connected)if(!reached)throw new IllegalStateException("Disconnected measurement liquid route");
            double wmin=layout.get("well_safe_min_y").getAsDouble(),wmax=layout.get("well_safe_max_y").getAsDouble();
            double rmin=layout.get("reference_safe_min_y").getAsDouble(),rmax=layout.get("reference_safe_max_y").getAsDouble();
            double port=layout.get("bottom_connection_top_y").getAsDouble();
            double vent=layout.get("reference_vent_y").getAsDouble(),sense=layout.get("sensing_gas_y").getAsDouble();
            if(!Double.isFinite(port) || !Double.isFinite(vent) || !Double.isFinite(sense) || port>=Math.min(wmin,rmin)
                || vent<=rmax || sense<=wmax || pipes.stream().anyMatch(b->b.maxY>port))
                throw new IllegalStateException("Unsubmerged connector or submerged gas/vent");
            double pipeVolume=pipes.stream().mapToDouble(b->b.getXsize()*b.getYsize()*b.getZsize()).sum();
            double charge=layout.has("fixed_liquid_units3")?number(layout,"fixed_liquid_units3",0,200000):fixed;
            var geometry=new CastingManometerV009.Geometry(measurementBranch(well,wmin,wmax),measurementBranch(reference,rmin,rmax),pipeVolume,charge);
            result.put(height,new Manometer(geometry,well,reference,pipes));
        }
        return Map.copyOf(result);
    }
    private static JsonObject currentManometer(JsonObject author){
        JsonObject result=new JsonObject(),layouts=new JsonObject();result.addProperty("version",1);
        result.addProperty("fixed_liquid_units3",author.getAsJsonObject("by_H").getAsJsonObject("H2").getAsJsonObject("calibration").get("fixed_water_volume_units3").getAsDouble());
        for(int height=2;height<=4;height++){
            String key="H"+height;JsonObject spec=author.getAsJsonObject("by_H").getAsJsonObject(key),layout=new JsonObject();
            JsonObject well=spec.getAsJsonObject("well"),reference=spec.getAsJsonObject("display"),pipe=spec.getAsJsonObject("connection");
            layout.add("well_columns",exactBoxPartition(well.getAsJsonArray("void_convex")));
            layout.add("reference_columns",exactBoxPartition(reference.getAsJsonArray("void_convex")));
            layout.add("connector_liquid_boxes",exactBoxPartition(pipe.getAsJsonArray("void_convex")));
            layout.add("well_safe_min_y",well.get("minimum_level_y"));layout.add("well_safe_max_y",well.get("maximum_level_y"));
            layout.add("reference_safe_min_y",reference.get("minimum_level_y"));layout.add("reference_safe_max_y",reference.get("maximum_level_y"));
            layout.add("bottom_connection_top_y",pipe.get("highest_bore_y"));
            layout.add("reference_vent_y",spec.getAsJsonObject("reference_air").get("opening_min_y"));
            layout.add("sensing_gas_y",spec.getAsJsonObject("pressure_gas").get("opening_min_y"));
            layout.add("fixed_liquid_units3",spec.getAsJsonObject("calibration").get("fixed_water_volume_units3"));
            layouts.add(key,layout);
        }
        result.add("layouts",layouts);return result;
    }
    /** Accept only proven rectangular convex pieces, NEVER an outer AABB of an arbitrary cavity. */
    private static JsonArray exactBoxPartition(JsonArray pieces){
        if(pieces==null || pieces.size()>128)throw new IllegalStateException("Measurement convex budget");
        JsonArray result=new JsonArray();
        for(JsonElement raw:pieces){
            JsonArray faces=raw.getAsJsonArray();Set<Vec3> vertices=new HashSet<>();
            for(JsonElement face:faces)for(JsonElement p:face.getAsJsonArray())vertices.add(vector(p.getAsJsonArray()));
            if(faces.size()!=6 || vertices.size()!=8)throw new IllegalStateException("Nonrectangular measurement partition");
            double[] min={Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY},max={Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY};
            for(Vec3 p:vertices){double[] v={p.x,p.y,p.z};for(int k=0;k<3;k++){min[k]=Math.min(min[k],v[k]);max[k]=Math.max(max[k],v[k]);}}
            for(Vec3 p:vertices){double[] v={p.x,p.y,p.z};for(int k=0;k<3;k++)if(v[k]!=min[k] && v[k]!=max[k])throw new IllegalStateException("Oblique measurement cavity needs exact section adapter");}
            Set<String> sides=new HashSet<>();
            for(JsonElement face:faces){
                JsonArray points=face.getAsJsonArray();if(points.size()!=4)throw new IllegalStateException("Measurement box face");
                int matched=0;
                for(int k=0;k<3;k++)for(double plane:new double[]{min[k],max[k]}){
                    boolean same=true;for(JsonElement point:points)same&=point.getAsJsonArray().get(k).getAsDouble()==plane;
                    if(same){matched++;sides.add(k+":"+plane);}
                }
                if(matched!=1)throw new IllegalStateException("Measurement exact box plane");
            }
            if(sides.size()!=6)throw new IllegalStateException("Incomplete measurement exact box");
            JsonObject box=new JsonObject();JsonArray a=new JsonArray(),b=new JsonArray();
            for(int k=0;k<3;k++){a.add(min[k]);b.add(max[k]);}box.add("min",a);box.add("max",b);result.add(box);
        }
        return result;
    }
    private static boolean measurementTouch(AABB a,AABB b){
        boolean x=Math.min(a.maxX,b.maxX)>Math.max(a.minX,b.minX),y=Math.min(a.maxY,b.maxY)>Math.max(a.minY,b.minY),z=Math.min(a.maxZ,b.maxZ)>Math.max(a.minZ,b.minZ);
        return y && z && (a.maxX==b.minX || b.maxX==a.minX)
            || x && z && (a.maxY==b.minY || b.maxY==a.minY)
            || x && y && (a.maxZ==b.minZ || b.maxZ==a.minZ);
    }
    private static CastingManometerV009.Branch measurementBranch(List<AABB> boxes,double min,double max){
        return new CastingManometerV009.Branch(boxes.stream().map(b->new CastingManometerV009.Section(b.minY,b.maxY,b.getXsize()*b.getZsize())).toList(),min,max);
    }
    private static List<AABB> measurementBoxes(JsonObject source,String key){
        JsonArray values=source.getAsJsonArray(key);
        if(values==null || values.isEmpty() || values.size()>128)throw new IllegalStateException("Measurement box budget");
        List<AABB> result=new ArrayList<>();
        for(JsonElement raw:values){
            JsonObject b=raw.getAsJsonObject();Vec3 a=vector(b.getAsJsonArray("min")),z=vector(b.getAsJsonArray("max"));
            if(a.x>=z.x || a.y>=z.y || a.z>=z.z || a.x< -16 || z.x>64 || a.y<0 || z.y>64 || a.z< -16 || z.z>64)
                throw new IllegalStateException("Measurement liquid geometry");
            result.add(new AABB(a,z));
        }
        return List.copyOf(result);
    }
    private static Vec3 vector(JsonArray array){
        if(array==null || array.size()!=3)throw new IllegalStateException("Art vector");
        double[] v=new double[3];for(int i=0;i<3;i++){v[i]=array.get(i).getAsDouble();if(!Double.isFinite(v[i]))throw new IllegalStateException("Nonfinite art vector");}
        return new Vec3(v[0],v[1],v[2]);
    }
    private static SourceRoute route(JsonArray points,double dy,int height){
        if(points==null || points.size()<2 || points.size()>16)throw new IllegalStateException("Frozen source route");
        double length=0,inside=0;
        double[] lower={2,2,2},upper={46,16*height-1,46};
        for(int i=1;i<points.size();i++){
            double[] a=new double[3],b=new double[3];
            for(int k=0;k<3;k++){
                a[k]=points.get(i-1).getAsJsonArray().get(k).getAsDouble()+(k==1?dy:0);
                b[k]=points.get(i).getAsJsonArray().get(k).getAsDouble()+(k==1?dy:0);
                if(!Double.isFinite(a[k]) || !Double.isFinite(b[k]))throw new IllegalStateException("Nonfinite route");
            }
            double distance=Math.sqrt(Math.pow(b[0]-a[0],2)+Math.pow(b[1]-a[1],2)+Math.pow(b[2]-a[2],2));
            double enter=0,exit=1;
            for(int k=0;k<3;k++){
                double delta=b[k]-a[k];
                if(delta==0){if(a[k]<lower[k] || a[k]>upper[k])exit=-1;}
                else{double t0=(lower[k]-a[k])/delta,t1=(upper[k]-a[k])/delta;enter=Math.max(enter,Math.min(t0,t1));exit=Math.min(exit,Math.max(t0,t1));}
            }
            length+=distance;inside+=distance*Math.max(0,exit-enter);
        }
        return new SourceRoute(length,inside);
    }
    private static double number(JsonObject root,String key,double lower,double upper){
        JsonPrimitive value=root.getAsJsonPrimitive(key);
        if(value==null || !value.isNumber())throw new IllegalStateException("Missing numeric art field "+key);
        double n=value.getAsDouble();
        if(!Double.isFinite(n) || n<=lower || n>upper)throw new IllegalStateException("Art field bounds "+key);
        return n;
    }
    /** Shared read-only view of one process-wide, hash-pinned heavy fixed asset. */
    public static JsonObject fixed(String file,String expected,Set<String> selected){
        String approved=switch(file){
            case "multiblock-geometry.json"->GEOMETRY_SHA;
            case "multiblock-contract.json"->CONTRACT_SHA;
            default->throw new IllegalArgumentException("Not a heavy fixed casting asset: "+file);
        };
        if(!approved.equalsIgnoreCase(expected))throw new IllegalArgumentException("Unapproved fixed casting identity: "+file);
        try{return FixedClasspathJsonCache.read(CastingArtDataV009.class,ROOT+file,approved,
            file.equals("multiblock-geometry.json")?48L*1024*1024:8L*1024*1024,selected);
        }catch(RuntimeException failure){throw new IllegalStateException("Casting frozen data rejected",failure);}
    }
    /** Diagnostic hook: successful full classpath reads, excluding cache hits. */
    public static int physicalFullReads(String file){
        if(!file.equals("multiblock-geometry.json") && !file.equals("multiblock-contract.json"))
            throw new IllegalArgumentException("Not a heavy fixed casting asset: "+file);
        return FixedClasspathJsonCache.physicalFullReads(CastingArtDataV009.class,ROOT+file);
    }
    public static JsonObject read(String file,String expected,Set<String> selected){
        try(InputStream raw=CastingArtDataV009.class.getResourceAsStream(ROOT+file)){
            if(raw==null)throw new IOException("Missing bundled casting data "+file);
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            try(DigestInputStream bytes=new DigestInputStream(new BoundedInputStream(raw,file.equals("multiblock-geometry.json")?48L*1024*1024:8L*1024*1024),digest);
                JsonReader reader=new JsonReader(new InputStreamReader(bytes,StandardCharsets.UTF_8))){
                JsonObject root;
                if(selected==null)root=JsonParser.parseReader(reader).getAsJsonObject();
                else{
                    root=new JsonObject();reader.beginObject();
                    while(reader.hasNext()){String key=reader.nextName();if(selected.contains(key))root.add(key,JsonParser.parseReader(reader));else reader.skipValue();}
                    reader.endObject();
                }
                if(reader.peek()!=com.google.gson.stream.JsonToken.END_DOCUMENT)throw new IOException("Trailing ART data");
                if(!HexFormat.of().formatHex(digest.digest()).equalsIgnoreCase(expected))throw new IOException("Frozen ART hash "+file);
                return root;
            }
        }catch(IOException|NoSuchAlgorithmException|RuntimeException failure){throw new IllegalStateException("Casting frozen data rejected",failure);}
    }
    private static final class BoundedInputStream extends FilterInputStream{
        private long remaining;
        BoundedInputStream(InputStream raw,long maximum){super(raw);remaining=maximum;}
        public int read()throws IOException{int n=super.read();if(n>=0 && --remaining<0)throw new IOException("ART byte budget");return n;}
        public int read(byte[] bytes,int off,int len)throws IOException{
            int n=in.read(bytes,off,len);if(n>0 && (remaining-=n)<0)throw new IOException("ART byte budget");return n;
        }
    }
    private CastingArtDataV009(){}
}
