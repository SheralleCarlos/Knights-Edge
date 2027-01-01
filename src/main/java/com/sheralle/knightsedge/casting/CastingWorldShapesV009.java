package com.sheralle.knightsedge.casting;

import com.google.gson.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;

/** Native finite AABB collision, separate from exact convex ray surfaces. No continuous physics engine. */
@Mod.EventBusSubscriber(modid="knights_edge",bus=Mod.EventBusSubscriber.Bus.MOD)
public final class CastingWorldShapesV009 {
    public static final double STEP=1.0/32; // .5 model unit; conservative leaf diagonal <=sqrt(3)/32 block.
    private record Plane(Vec3 normal,double distance) {}
    private record Axis(Vec3 direction,double min,double max) {}
    private static final class Poly {
        final List<List<Vec3>> faces;
        final List<Vec3> vertices;
        final List<Plane> planes;
        final List<Axis> axes;
        final AABB bounds;
        final boolean aligned;
        Poly(List<List<Vec3>> faces) { this(faces,true); }
        Poly(List<List<Vec3>> faces,boolean partition) {
            this.faces=faces.stream().map(List::copyOf).toList();
            LinkedHashSet<Vec3> unique=new LinkedHashSet<>();for(var face:faces)unique.addAll(face);
            if(unique.size()<4 || unique.size()>256 || faces.size()>128)throw new IllegalStateException("Frozen convex budget");
            vertices=List.copyOf(unique);Vec3 center=Vec3.ZERO;
            double x0=Double.POSITIVE_INFINITY,y0=x0,z0=x0,x1=Double.NEGATIVE_INFINITY,y1=x1,z1=x1;
            for(Vec3 v:vertices){center=center.add(v);x0=Math.min(x0,v.x);y0=Math.min(y0,v.y);z0=Math.min(z0,v.z);x1=Math.max(x1,v.x);y1=Math.max(y1,v.y);z1=Math.max(z1,v.z);}
            center=center.scale(1.0/vertices.size());bounds=new AABB(x0,y0,z0,x1,y1,z1);
            List<Plane> planes=new ArrayList<>();
            boolean aligned=true;
            for(var face:faces) {
                if(face.size()<3)throw new IllegalStateException("Frozen convex face");
                Vec3 a=face.get(0),normal=Vec3.ZERO;
                for(int i=1;i+1<face.size();i++) {
                    normal=face.get(i).subtract(a).cross(face.get(i+1).subtract(a));
                    if(normal.lengthSqr()>1e-28)break;
                }
                normal=unit(normal);
                if(normal.lengthSqr()<.5)continue;
                if(normal.dot(center.subtract(a))>0)normal=normal.scale(-1);
                planes.add(new Plane(normal,normal.dot(a)));
                aligned&=Math.abs(normal.x)>1-1e-10 || Math.abs(normal.y)>1-1e-10 || Math.abs(normal.z)>1-1e-10;
            }
            this.planes=List.copyOf(planes);this.aligned=aligned;
            if(!partition || aligned) {
                this.axes=List.of();
                return;
            }
            List<Vec3> separating=new ArrayList<>(3+planes.size()*4);
            separating.add(new Vec3(1,0,0));separating.add(new Vec3(0,1,0));separating.add(new Vec3(0,0,1));
            for(Plane pl:this.planes)separating.add(pl.normal());
            Vec3 ax=new Vec3(1,0,0),ay=new Vec3(0,1,0),az=new Vec3(0,0,1);
            for(var face:faces) {
                for(int i=0;i<face.size();i++) {
                    Vec3 edge=face.get((i+1)%face.size()).subtract(face.get(i));
                    Vec3 c1=edge.cross(ax);if(c1.lengthSqr()>1e-28)separating.add(unit(c1));
                    Vec3 c2=edge.cross(ay);if(c2.lengthSqr()>1e-28)separating.add(unit(c2));
                    Vec3 c3=edge.cross(az);if(c3.lengthSqr()>1e-28)separating.add(unit(c3));
                }
            }
            List<Axis> axes=new ArrayList<>();
            for(Vec3 axis:separating) {
                boolean duplicate=false;
                for(Axis old:axes)if(Math.abs(old.direction().dot(axis))>1-1e-10){duplicate=true;break;}
                if(duplicate)continue;
                double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;
                for(Vec3 v:vertices){double d=axis.dot(v);min=Math.min(min,d);max=Math.max(max,d);}
                axes.add(new Axis(axis,min,max));
            }
            this.axes=List.copyOf(axes);
        }
        boolean contains(Vec3 point) {
            for(Plane plane:planes)if(plane.normal().dot(point)-plane.distance()>1e-10)return false;
            return true;
        }
        boolean intersects(double x0,double y0,double z0,double x1,double y1,double z1) {
            if(bounds.maxX<=x0 || bounds.minX>=x1 || bounds.maxY<=y0 || bounds.minY>=y1 || bounds.maxZ<=z0 || bounds.minZ>=z1)return false;
            double cx=(x0+x1)*0.5,cy=(y0+y1)*0.5,cz=(z0+z1)*0.5;
            double hx=(x1-x0)*0.5,hy=(y1-y0)*0.5,hz=(z1-z0)*0.5;
            for(Axis axis:axes) {
                Vec3 n=axis.direction();
                double d=n.x*cx+n.y*cy+n.z*cz,radius=Math.abs(n.x)*hx+Math.abs(n.y)*hy+Math.abs(n.z)*hz;
                if(d+radius<=axis.min() || d-radius>=axis.max())return false;
            }
            return true;
        }
        boolean encloses(double x0,double y0,double z0,double x1,double y1,double z1) {
            double cx=(x0+x1)*0.5,cy=(y0+y1)*0.5,cz=(z0+z1)*0.5;
            double hx=(x1-x0)*0.5,hy=(y1-y0)*0.5,hz=(z1-z0)*0.5;
            for(Plane plane:planes) {
                Vec3 n=plane.normal();
                double max=n.x*cx+n.y*cy+n.z*cz+Math.abs(n.x)*hx+Math.abs(n.y)*hy+Math.abs(n.z)*hz;
                if(max>plane.distance()+1e-12)return false;
            }
            return true;
        }
        void steps(AABB b,List<AABB> boxes,int depth) {
            steps(b.minX,b.minY,b.minZ,b.maxX,b.maxY,b.maxZ,boxes,depth);
        }
        void steps(double x0,double y0,double z0,double x1,double y1,double z1,List<AABB> boxes,int depth) {
            if(!intersects(x0,y0,z0,x1,y1,z1))return;
            double sx=x1-x0,sy=y1-y0,sz=z1-z0;
            if(aligned || encloses(x0,y0,z0,x1,y1,z1) || Math.max(sx,Math.max(sy,sz))<=STEP) {boxes.add(new AABB(x0,y0,z0,x1,y1,z1));return;}
            if(depth>=18 || boxes.size()>65536)throw new IllegalStateException("Finite slope partition budget");
            if(sx>=sy && sx>=sz){double mid=(x0+x1)*0.5;steps(x0,y0,z0,mid,y1,z1,boxes,depth+1);steps(mid,y0,z0,x1,y1,z1,boxes,depth+1);}
            else if(sy>=sz){double mid=(y0+y1)*0.5;steps(x0,y0,z0,x1,mid,z1,boxes,depth+1);steps(x0,mid,z0,x1,y1,z1,boxes,depth+1);}
            else{double mid=(z0+z1)*0.5;steps(x0,y0,z0,x1,y1,mid,boxes,depth+1);steps(x0,y0,mid,x1,y1,z1,boxes,depth+1);}
        }
        Poly transform(Direction front,boolean mirror) {
            List<List<Vec3>> result=new ArrayList<>();
            for(var face:faces){List<Vec3> transformed=new ArrayList<>();for(Vec3 v:face)transformed.add(CastingWallDataV009.point(v,front,mirror));if(mirror)Collections.reverse(transformed);result.add(transformed);}
            return new Poly(result,false);
        }
        BlockHitResult clip(Vec3 from,Vec3 a,Vec3 delta,Vec3 small,BlockPos pos) {
            if(contains(small))return new BlockHitResult(from.add(delta.scale(.001)),Direction.getNearest(delta.x,delta.y,delta.z).getOpposite(),pos,true);
            double enter=0,exit=1;Vec3 normal=null;
            for(Plane plane:planes) {
                double distance=plane.distance()-plane.normal().dot(a),denom=plane.normal().dot(delta);
                if(Math.abs(denom)<1e-14){if(distance<0)return null;continue;}
                double t=distance/denom;
                if(denom<0){if(t>=enter){enter=t;normal=plane.normal();}}
                else exit=Math.min(exit,t);
                if(enter>exit)return null;
            }
            return normal==null || enter<0 || enter>1?null:new BlockHitResult(from.add(delta.scale(enter)),Direction.getNearest(normal.x,normal.y,normal.z),pos,false);
        }
    }
    private record Key(int height,boolean tank,Direction front,boolean mirror,BlockPos offset) {}
    private record Fixed(List<Poly> surfaces,List<AABB> boxes,VoxelShape shape,CastingStructureV009.Role role,BlockPos canonicalCell,java.util.function.Predicate<Vec3> solidTest,java.util.function.Predicate<Vec3> controlTest) {
        Fixed(List<Poly> surfaces,List<AABB> boxes,VoxelShape shape,CastingStructureV009.Role role,BlockPos cell){this(surfaces,boxes,shape,role,cell,p->{for(Poly poly:surfaces)if(poly.contains(p))return true;return false;},p->{for(Poly poly:surfaces)if(poly.contains(p))return true;return false;});}
        boolean contains(Vec3 point){return solidTest.test(point);}
        boolean controlContains(Vec3 point){return controlTest.test(point);}
    }
    private record Moving(String name,AABB canonical) {}
    private record Data(Map<Key,Fixed> cells,Map<Integer,List<Moving>> moving,Map<String,Fixed> standalone,Map<Key,List<VoxelShape>> grilles,Map<Key,List<Fixed>> valves,Map<Key,List<VoxelShape>> joinedValves,Map<String,Fixed> standaloneValves,Map<AdapterKey,VoxelShape> adapters,Map<Key,Map<String,List<VoxelShape>>> vacuum) {}
    private record AdapterKey(int height,boolean tank,String kind,Direction front,boolean mirror,int slot) {}
    private record PoseKey(Key cell,VoxelShape base,CastingFuelEntityV009.GeometryPose state) {}
    private static final Map<PoseKey,VoxelShape> POSES=new LinkedHashMap<>(128,.75F,true){
        protected boolean removeEldestEntry(Map.Entry<PoseKey,VoxelShape> entry){return size()>128;}
    };
    private record ValveOverride(Level level,CastingWorldContextV009.Binding binding,int step) {}
    private static final ThreadLocal<ValveOverride> VALIDATING=new ThreadLocal<>();
    private static int valveStep(BlockGetter getter,CastingWorldContextV009.Binding binding,CastingFuelEntityV009.GeometryMotion motion){
        return motion.at(CastingWorldContextV009.time(getter)).valvePose();
    }
    private static final class Holder { static final Data DATA=load(); }
    @SubscribeEvent public static void setup(FMLCommonSetupEvent event) {
        event.enqueueWork(()->{
            long t0=System.nanoTime();
            CastingValveModuleGeometryV039.prepare();
            long t1=System.nanoTime();
            for(Class<?> type:List.of(net.minecraft.world.level.block.state.BlockBehaviour.BlockStateBase.class,
                net.minecraft.world.level.block.Block.class,net.minecraft.world.level.chunk.LevelChunk.class))try {
                var marker=type.getDeclaredMethod("knightsedge$castingWorldContext$v1");
                if(!marker.isSynthetic() || marker.getReturnType()!=int.class || ((Integer)marker.invoke(null))!=1)
                    throw new IllegalStateException("Invalid world-context transformation "+type.getName());
            }catch(ReflectiveOperationException failure){throw new IllegalStateException("Missing world-context transformation "+type.getName(),failure);}
            CastingWallDataV009.cells().size();
            long t2=System.nanoTime();
            Holder.DATA.cells().size();
            long t3=System.nanoTime();
            CastingLowAdapterV018.prepare();
            long t4=System.nanoTime();
            com.mojang.logging.LogUtils.getLogger().info(
                "CastingStartup ms | optionalValve={} walls={} shapes={} lowAdapter={} total={}",
                (t1-t0)/1_000_000L,(t2-t1)/1_000_000L,(t3-t2)/1_000_000L,(t4-t3)/1_000_000L,(t4-t0)/1_000_000L);
        });
    }
    private static Vec3 unit(Vec3 v) { double length=Math.sqrt(v.lengthSqr());return length<1e-15?Vec3.ZERO:v.scale(1/length); }
    private record VacuumKey(Key cell,VoxelShape base,long endpoints) {}
    private static final int VACUUM_CELL_LIMIT=8,VACUUM_TOTAL_LIMIT=256;
    private static final Map<VacuumKey,VoxelShape> VACUUM_POSES=new LinkedHashMap<>(256,.75F,true);
    // Pure geometry only, never owner/Level/BE state. Binding/motion is still validated on each read.
    private static void cacheVacuum(VacuumKey key,VoxelShape shape){
        int cellCount=0;for(VacuumKey previous:VACUUM_POSES.keySet())if(previous.cell().equals(key.cell()))cellCount++;
        if(cellCount>=VACUUM_CELL_LIMIT)for(var it=VACUUM_POSES.keySet().iterator();it.hasNext();)if(it.next().cell().equals(key.cell())){it.remove();break;}
        if(VACUUM_POSES.size()>=VACUUM_TOTAL_LIMIT)VACUUM_POSES.remove(VACUUM_POSES.keySet().iterator().next());
        VACUUM_POSES.put(key,shape);
    }
    public static VoxelShape shape(BlockGetter getter,BlockPos pos) {
        var binding=CastingWorldContextV009.binding(getter,pos);var motion=binding==null?null:binding.motion();
        VoxelShape base=baseShape(getter,pos);if(base==null || binding==null)return base;
        if(!binding.current(motion))return null;
        base=CastingOutletGateV051.append(base,binding,pos,motion.at(CastingWorldContextV009.time(getter)).valvePose());
        Key key=new Key(binding.layout.height(),binding.tank,binding.layout.front(),binding.layout.mirrored(),pos.subtract(binding.owner));
        var pieces=Holder.DATA.vacuum().get(key);if(pieces==null || pieces.isEmpty())return base;
        var signals=motion.vacuum();long now=CastingWorldContextV009.time(getter);
        if(pieces.size()>63)throw new IllegalStateException("Vacuum endpoint signature budget");
        // Evaluate TTL and the actual per-cell endpoints on EVERY query. Publication tick,
        // extraction sequence and unrelated gates are not a change to this geometry.
        long endpoints=0;int bit=0;
        for(String signal:pieces.keySet()){if(signals.open(signal,now))endpoints|=1L<<bit;bit++;}
        VacuumKey pose=new VacuumKey(key,base,endpoints);
        synchronized(VACUUM_POSES){
            var previous=VACUUM_POSES.get(pose);
            if(previous!=null && binding.current(motion))return previous;
        }
        List<VoxelShape> selected=new ArrayList<>(pieces.size()+1);selected.add(base);bit=0;
        for(var piece:pieces.values()){selected.add(piece.get((endpoints&(1L<<bit))!=0?1:0));bit++;}
        VoxelShape built=CastingHollow.overlayAll(selected);
        if(!built.isEmpty())built=CastingHollow.optionalAxisCollision(built);
        synchronized(VACUUM_POSES){
            if(!binding.current(motion))return null;
            var previous=VACUUM_POSES.get(pose);
            if(previous!=null)return previous; // Another worker published the same immutable pose.
            cacheVacuum(pose,built);
        }
        return built;
    }
    private static VoxelShape baseShape(BlockGetter getter,BlockPos pos) {
        var binding=CastingWorldContextV009.binding(getter,pos);
        if(binding==null) {
            var state=CastingWorldContextV009.state(getter,pos);if(state==null)return null;
            if(state.getBlock() instanceof CastingModuleBlock block && block.role==CastingAssemblyLayout.Role.OUTLET)return Shapes.block();
            String role=null;Direction front=Direction.SOUTH;
            if(state.getBlock() instanceof CastingFuelBlockV009){role="fuel";front=state.getValue(CastingFuelBlockV009.FACING);}
            else if(state.getBlock() instanceof CastingModuleBlock block && block.role!=null && !state.getValue(CastingHollow.HOLLOW)) {
                role=switch(block.role){case BELLOWS->"bellows";case MATERIAL->"material";case FLUX->"flux";case OUTLET->"outlet";default->null;};
                front=state.getValue(CastingModuleBlock.FACING);if(!front.getAxis().isHorizontal())front=state.getValue(CastingModuleBlock.ORIENTATION);
            }
            if(role==null)return null;
            Fixed standalone=Holder.DATA.standalone().get(role+":"+front.getName());
            return standalone==null?null:standalone.shape();
        }
        if(binding.adapter!=null && binding.adapter.slot(pos)>=0)return Holder.DATA.adapters().get(new AdapterKey(binding.layout.height(),binding.tank,binding.adapter.kind(),binding.layout.front(),binding.layout.mirrored(),binding.adapter.slot(pos)));
        Key key=new Key(binding.layout.height(),binding.tank,binding.layout.front(),binding.layout.mirrored(),pos.subtract(binding.owner));
        Fixed fixed=Holder.DATA.cells().get(key);if(fixed==null)return null;
        var role=fixed.role();
        if(role!=CastingStructureV009.Role.BELLOWS && role!=CastingStructureV009.Role.MATERIAL && !Holder.DATA.valves().containsKey(key))return fixed.shape();
        var motion=binding.motion();
        var current=motion.at(CastingWorldContextV009.time(getter));
        if(Holder.DATA.valves().containsKey(key)) {
            VoxelShape shape=Holder.DATA.joinedValves().get(key).get(valveStep(getter,binding,motion)+1);
            return binding.current(motion)?shape:null;
        }
        if(role==CastingStructureV009.Role.MATERIAL)return binding.current(motion)?Holder.DATA.grilles().get(key).get(current.grilleOpen()?1:0):null;
        var state=new CastingFuelEntityV009.GeometryPose(current.bellowsPull(),false,false);
        PoseKey pose=new PoseKey(key,fixed.shape(),state);
        synchronized(POSES) {
            VoxelShape previous=POSES.get(pose);if(previous!=null && binding.current(motion))return previous;
        }
        VoxelShape shape=mechanical(fixed,key,Holder.DATA.moving().get(key.height()),state);
        synchronized(POSES) {
            if(!binding.current(motion))return null;
            VoxelShape previous=POSES.get(pose);if(previous!=null)return previous;
            POSES.put(pose,shape);
        }
        return shape;
    }
    private static VoxelShape mechanical(Fixed fixed,Key key,List<Moving> motion,CastingFuelEntityV009.GeometryPose state) {
        List<AABB> boxes=new ArrayList<>(fixed.boxes());List<Poly> surfaces=new ArrayList<>(fixed.surfaces());
        BlockPos canonicalCell=fixed.canonicalCell();
        Vec3 origin=new Vec3((canonicalCell.getX()+1)*16,canonicalCell.getY()*16,(canonicalCell.getZ()+2)*16);
        for(Moving moving:motion) {
            boolean bellows=moving.name().startsWith("bellows_");
            if(bellows!=(fixed.role()==CastingStructureV009.Role.BELLOWS))continue;
            AABB b=moving.canonical();
            if(bellows)b=b.move(0,0,state.bellowsPull());
            else {
                int row=grateRow(moving.name());
                b=b.move(0,CastingGasBindingV009.grilleOffset(row,state.grilleOpen()),state.grilleOpen()?row*.31:0);
            }
            Poly p=box(b.move(-origin.x,-origin.y,-origin.z)).transform(key.front(),key.mirror());
            surfaces.add(p);boxes.add(p.bounds);
        }
        return union(boxes,surfaces);
    }
    public static BlockHitResult clipBellows(CastingFuelEntityV009 fuel,BlockPos member,net.minecraft.world.level.ClipContext context) {
        VoxelShape shape=shape(fuel.getLevel(),member);
        return shape==null?null:shape.clip(context.getFrom(),context.getTo(),member);
    }
    private static int grateRow(String name) {
        String tail=name.substring("r002_material_grate_".length());
        return Integer.parseInt(tail.startsWith("cross_")?tail.substring(6):tail.substring(0,1));
    }
    private static VoxelShape union(List<AABB> boxes,List<Poly> polys) {
        List<Poly> surfaces=List.copyOf(polys);
        return CastingHollow.cachedUnion(boxes,(from,to,pos)->{
            BlockHitResult nearest=null;double distance=Double.POSITIVE_INFINITY;
            Vec3 local=from.subtract(pos.getX(),pos.getY(),pos.getZ()),delta=to.subtract(from),small=local.add(delta.scale(.001));
            for(Poly poly:surfaces){BlockHitResult hit=poly.clip(from,local,delta,small,pos);if(hit!=null){double d=from.distanceToSqr(hit.getLocation());if(d<distance){distance=d;nearest=hit;}}}
            return nearest;
        });
    }
    private static Data load() {
        JsonObject root=CastingArtDataV009.fixed("multiblock-geometry.json",CastingArtDataV009.GEOMETRY_SHA,Set.of("layouts","standalone_module_enclosures"));
        Map<Key,Fixed> result=new HashMap<>();Map<Integer,List<Moving>> moving=new HashMap<>();
        Map<String,List<JsonObject>> valveElements=new HashMap<>();
        Map<List<List<Vec3>>,List<AABB>> partitions=new HashMap<>();
        Map<List<List<Vec3>>,Poly> polyCache=new HashMap<>();
        record OrientPolyKey(Poly poly,Direction front,boolean mirror) {}
        Map<OrientPolyKey,Poly> orientedPolyCache=new HashMap<>();
        Map<List<Poly>,VoxelShape> cellShapeCache=new HashMap<>();
        for(int height=2;height<=4;height++) {
            JsonObject base=root.getAsJsonObject("layouts").getAsJsonObject("H"+height);
            Set<String> dynamic=new HashSet<>();List<Moving> motion=new ArrayList<>();
            for(JsonElement raw:base.getAsJsonArray("assembled_elements")) {
                JsonObject e=raw.getAsJsonObject();if(!e.has("d07_dynamic") || !e.get("d07_dynamic").getAsBoolean())continue;
                if(valveElement(e) || CastingVacuumPoseV046.dynamic(e)) {dynamic.add(e.get("uuid").getAsString());continue;}
                if(!e.get("type").getAsString().equals("cube"))throw new IllegalStateException("Unknown frozen mechanical primitive");
                String name=e.get("name").getAsString();
                if(!name.startsWith("bellows_") && !name.startsWith("r002_material_grate_"))throw new IllegalStateException("Unknown mechanical motion");
                dynamic.add(e.get("uuid").getAsString());motion.add(new Moving(name,new AABB(vector(e.getAsJsonArray("from")),vector(e.getAsJsonArray("to")))));
            }
            moving.put(height,List.copyOf(motion));
            for(boolean tank:new boolean[]{false,true}) {
                if(tank && height==2)continue;
                JsonObject layout=tank?base.getAsJsonObject("with_tank"):base;
                List<JsonObject> currentValves=new ArrayList<>();
                Set<String> layoutDynamic=new HashSet<>(dynamic);
                for(JsonElement raw:layout.getAsJsonArray("assembled_elements")) {
                    JsonObject e=raw.getAsJsonObject();
                    if(CastingVacuumPoseV046.dynamic(e)){
                        CastingVacuumPoseV046.read(e);layoutDynamic.add(e.get("uuid").getAsString());
                    }else if(e.has("d07_dynamic") && e.get("d07_dynamic").getAsBoolean() && valveElement(e)) {
                        currentValves.add(e);layoutDynamic.add(e.get("uuid").getAsString());
                    }
                }
                valveElements.put(height+":"+tank,List.copyOf(currentValves));
                for(JsonElement raw:layout.getAsJsonArray("formed_cells")) {
                    JsonObject cell=raw.getAsJsonObject();Vec3 address=vector(cell.getAsJsonArray("owner_relative_cell"));
                    BlockPos offset=new BlockPos((int)address.x,(int)address.y,(int)address.z);
                    String name=cell.get("role").getAsString();
                    CastingStructureV009.Role role=Set.of("fuel","bellows","outlet","material","flux").contains(name)?CastingStructureV009.Role.valueOf(name.toUpperCase(Locale.ROOT)):null;
                    List<Poly> surfaces=new ArrayList<>();List<AABB> boxes=new ArrayList<>();
                    JsonArray solids=cell.getAsJsonArray("render_solid_shapes");
                    if(solids.size()>1024)throw new IllegalStateException("Frozen per-cell shape budget");
                    for(JsonElement solid:solids) {
                        JsonObject s=solid.getAsJsonObject();if(layoutDynamic.contains(s.get("source_uuid").getAsString()))continue;
                        List<List<Vec3>> faces=new ArrayList<>();
                        for(JsonElement face:s.getAsJsonArray("faces")){List<Vec3> vertices=new ArrayList<>();for(JsonElement v:face.getAsJsonArray())vertices.add(vector(v.getAsJsonArray()).scale(1.0/16));faces.add(List.copyOf(vertices));}
                        Poly poly=polyCache.get(faces);
                        List<AABB> part;
                        if(poly==null) {
                            poly=new Poly(faces);
                            polyCache.put(poly.faces,poly);
                            List<AABB> built=new ArrayList<>();
                            if(poly.aligned)built.add(poly.bounds);else poly.steps(0,0,0,1,1,1,built,0);
                            part=List.copyOf(built);
                            partitions.put(poly.faces,part);
                        } else {
                            part=partitions.get(poly.faces);
                        }
                        surfaces.add(poly);
                        boxes.addAll(part);
                    }
                    if(boxes.size()>65536)throw new IllegalStateException("Frozen cell AABB budget");
                    VoxelShape canonicalShape=cellShapeCache.get(surfaces);
                    if(canonicalShape==null){canonicalShape=union(boxes,surfaces);cellShapeCache.put(List.copyOf(surfaces),canonicalShape);}
                    for(Direction front:Direction.Plane.HORIZONTAL)for(boolean mirror:new boolean[]{false,true}) {
                        Key key=new Key(height,tank,front,mirror,CastingStructureV009.transform(offset,front,mirror));
                        List<Poly> transformed=new ArrayList<>(surfaces.size());
                        for(Poly p:surfaces)transformed.add(orientedPolyCache.computeIfAbsent(new OrientPolyKey(p,front,mirror),ok->ok.poly().transform(ok.front(),ok.mirror())));
                        List<AABB> transformedBoxes=new ArrayList<>(boxes.size());
                        for(AABB b:boxes)transformedBoxes.add(new AABB(CastingWallDataV009.point(new Vec3(b.minX,b.minY,b.minZ),front,mirror),CastingWallDataV009.point(new Vec3(b.maxX,b.maxY,b.maxZ),front,mirror)));
                        if(result.put(key,new Fixed(List.copyOf(transformed),List.copyOf(transformedBoxes),CastingHollow.orient(canonicalShape,front,mirror),role,offset))!=null)throw new IllegalStateException("Duplicate shape projection");
                    }
                }
            }
        }
        Map<String,Fixed> standalone=new HashMap<>(),standaloneValves=new HashMap<>();
        for(String role:List.of("fuel","bellows","material","flux","outlet")) {
            if(role.equals("outlet")){
                for(Direction front:Direction.Plane.HORIZONTAL)standalone.put(role+":"+front.getName(),new Fixed(List.of(),List.of(new AABB(0,0,0,1,1,1)),Shapes.block(),CastingStructureV009.Role.OUTLET,BlockPos.ZERO));
                continue;
            }
            JsonObject enclosure=root.getAsJsonObject("standalone_module_enclosures").getAsJsonObject(role);
            List<Poly> polys=new ArrayList<>(),closedValve=new ArrayList<>();List<AABB> boxes=new ArrayList<>();
            Set<String> hidden=new HashSet<>();
            if(role.equals("fuel"))for(JsonElement raw:enclosure.getAsJsonArray("elements")){
                JsonObject part=raw.getAsJsonObject();
                if(CastingProjection.formedInstrument(part.get("name").getAsString()))hidden.add(part.get("uuid").getAsString());
            }
            for(JsonElement solid:enclosure.getAsJsonObject("collision").getAsJsonArray("solids")){
                if(hidden.contains(solid.getAsJsonObject().get("uuid").getAsString()))continue;
                for(JsonElement raw:solid.getAsJsonObject().getAsJsonArray("convex_solids")) {
                    List<List<Vec3>> faces=new ArrayList<>();
                    for(JsonElement face:raw.getAsJsonArray()){List<Vec3> vertices=new ArrayList<>();for(JsonElement v:face.getAsJsonArray())vertices.add(vector(v.getAsJsonArray()).scale(1.0/16));faces.add(List.copyOf(vertices));}
                    Poly poly=polyCache.get(faces);
                    List<AABB> part;
                    if(poly==null) {
                        poly=new Poly(faces);
                        polyCache.put(poly.faces,poly);
                        List<AABB> built=new ArrayList<>();
                        if(poly.aligned)built.add(poly.bounds);else poly.steps(0,0,0,1,1,1,built,0);
                        part=List.copyOf(built);
                        partitions.put(poly.faces,part);
                    } else {
                        part=partitions.get(poly.faces);
                    }
                    polys.add(poly);
                    boxes.addAll(part);
                }
            }
            for(JsonElement raw:enclosure.getAsJsonArray("elements")) {
                JsonObject e=raw.getAsJsonObject();
                if(!e.has("d07_dynamic") || !e.get("d07_dynamic").getAsBoolean())continue;
                if(CastingVacuumPoseV046.dynamic(e)){
                    var matrix=CastingVacuumPoseV046.read(e).at(0);
                    var solids=e.getAsJsonArray("d07_mechanism_wall_convex");
                    if(solids==null || solids.isEmpty() || solids.size()>512)throw new IllegalStateException("Standalone vacuum exact solids");
                    for(JsonElement solid:solids){
                        List<List<Vec3>> faces=new ArrayList<>();
                        for(JsonElement face:solid.getAsJsonArray()){List<Vec3> points=new ArrayList<>();for(JsonElement p:face.getAsJsonArray())points.add(matrix.point(vector(p.getAsJsonArray())).scale(1.0/16));faces.add(points);}
                        Poly closed=new Poly(faces);polys.add(closed);boxes.addAll(valveBoxes(closed));
                    }
                    continue;
                }
                if(valveElement(e)) {
                    List<Poly> closed=valvePolys(e,Vec3.ZERO,false);polys.addAll(closed);closedValve.addAll(closed);
                    for(Poly p:closed)boxes.addAll(valveBoxes(p));
                    continue;
                }
                if(!e.get("type").getAsString().equals("cube"))throw new IllegalStateException("Standalone mechanical primitive");
                Poly mechanical=box(new AABB(vector(e.getAsJsonArray("from")),vector(e.getAsJsonArray("to"))));
                polys.add(mechanical);boxes.add(mechanical.bounds);
            }
            if(!closedValve.isEmpty())for(Direction front:Direction.Plane.HORIZONTAL)standaloneValves.put(front.getName(),fixedValve(closedValve,front,false,BlockPos.ZERO));
            if(polys.size()>1024 || boxes.size()>65536)throw new IllegalStateException("Standalone shape budget");
            // Build one canonical SOUTH outline+occupancy union, then share it across all 4 D4 rotations.
            List<Poly> canonicalPolys=polys.stream().map(p->p.transform(Direction.SOUTH,false)).toList();
            List<AABB> canonicalBoxes=new ArrayList<>(boxes.size());
            for(AABB b:boxes)canonicalBoxes.add(new AABB(CastingWallDataV009.point(new Vec3(b.minX,b.minY,b.minZ),Direction.SOUTH,false),CastingWallDataV009.point(new Vec3(b.maxX,b.maxY,b.maxZ),Direction.SOUTH,false)));
            VoxelShape canonicalShape=union(canonicalBoxes,canonicalPolys);
            for(Direction front:Direction.Plane.HORIZONTAL) {
                List<Poly> transformed=front==Direction.SOUTH?canonicalPolys:polys.stream().map(p->p.transform(front,false)).toList();
                List<AABB> transformedBoxes=front==Direction.SOUTH?canonicalBoxes:new ArrayList<>(boxes.size());
                if(front!=Direction.SOUTH)for(AABB b:boxes)transformedBoxes.add(new AABB(CastingWallDataV009.point(new Vec3(b.minX,b.minY,b.minZ),front,false),CastingWallDataV009.point(new Vec3(b.maxX,b.maxY,b.maxZ),front,false)));
                VoxelShape oriented=front==Direction.SOUTH?canonicalShape:CastingHollow.orient(canonicalShape,front,false);
                standalone.put(role+":"+front.getName(),new Fixed(transformed,List.copyOf(transformedBoxes),oriented,CastingStructureV009.Role.valueOf(role.toUpperCase(Locale.ROOT)),BlockPos.ZERO));
            }
        }
        Map<Key,List<VoxelShape>> grilles=new HashMap<>();
        for(var entry:result.entrySet())if(entry.getValue().role()==CastingStructureV009.Role.MATERIAL) {
            Key key=entry.getKey();Fixed fixed=entry.getValue();
            grilles.put(key,List.of(mechanical(fixed,key,moving.get(key.height()),new CastingFuelEntityV009.GeometryPose(0,false,false)),
                mechanical(fixed,key,moving.get(key.height()),new CastingFuelEntityV009.GeometryPose(0,true,false))));
        }
        Map<Key,List<Fixed>> valves=new HashMap<>();Map<Key,List<VoxelShape>> joined=new HashMap<>();
        Map<String,ValveModel> models=new HashMap<>();Map<String,List<Poly>> restParts=new HashMap<>();Map<String,Fixed> canonicalValves=new HashMap<>();Map<String,VoxelShape> canonicalJoined=new HashMap<>();
        for(var entry:valveElements.entrySet())for(int step=-1;step<=31;step++){
            List<RigidPart> parts=new ArrayList<>();List<AABB> boxes=new ArrayList<>();
            for(JsonObject e:entry.getValue()){
                List<Poly> source=restParts.computeIfAbsent(entry.getKey()+":"+e.get("uuid").getAsString(),ignored->valvePolys(e,Vec3.ZERO,0.0));
                double radians=step*Math.PI/60;double cosine=step==0?1:step==30?0:Math.cos(radians),sine=step==0?0:step==30?1:Math.sin(radians);
                RigidPart part=new RigidPart(source,CastingValvePoseV018.pivot(e).scale(1.0/16),CastingValvePoseV018.axis(e),cosine,sine,e.getAsJsonObject("d07_drive").get("role").getAsString().equals("handwheel_input"));parts.add(part);
                for(Poly poly:source){
                    List<List<Vec3>> faces=new ArrayList<>();for(var face:poly.faces){List<Vec3> points=new ArrayList<>();for(Vec3 p:face)points.add(part.forward(p));faces.add(points);}
                    boxes.addAll(valveBoxes(new Poly(faces)));
                }
            }
            models.put(entry.getKey()+":"+step,new ValveModel(List.copyOf(parts),List.copyOf(boxes)));
        }
        for(var entry:result.entrySet()){
            Key key=entry.getKey();
            if(valveElements.get(key.height()+":"+key.tank()).isEmpty())continue;
            BlockPos cell=entry.getValue().canonicalCell();List<Fixed> poses=new ArrayList<>();List<VoxelShape> combinations=new ArrayList<>();boolean occupied=false;
            Key canonicalKey=new Key(key.height(),key.tank(),Direction.SOUTH,false,cell);
            for(int step=-1;step<=31;step++){
                String id=key.height()+":"+key.tank()+":"+step+":"+cell;
                Fixed canonical=canonicalValves.get(id);
                if(canonical==null){canonical=cellValve(models.get(key.height()+":"+key.tank()+":"+step),canonicalKey,cell);canonicalValves.put(id,canonical);}
                VoxelShape part=CastingHollow.orient(canonical.shape(),key.front(),key.mirror());
                Fixed shared=canonical;
                Fixed pose=new Fixed(List.of(),part.toAabbs(),part,CastingStructureV009.Role.OUTLET,cell,p->shared.contains(CastingHollow.inverseD4(p,key.front(),key.mirror())),p->shared.controlContains(CastingHollow.inverseD4(p,key.front(),key.mirror())));
                poses.add(pose);occupied|=!part.isEmpty();
                VoxelShape combination=canonicalJoined.get(id);
                if(combination==null){combination=CastingHollow.overlay(result.get(canonicalKey).shape(),canonical.shape());canonicalJoined.put(id,combination);}
                combinations.add(CastingHollow.orient(combination,key.front(),key.mirror()));
            }
            if(occupied){valves.put(key,List.copyOf(poses));joined.put(key,List.copyOf(combinations));}
        }
        return new Data(Map.copyOf(result),Map.copyOf(moving),Map.copyOf(standalone),Map.copyOf(grilles),Map.copyOf(valves),Map.copyOf(joined),Map.copyOf(standaloneValves),adapterShapes(partitions),vacuumShapes(root,result));
    }
    /** Two authored endpoint branches per physical signal, baked once; no dynamic grid construction. */
    private static Map<Key,Map<String,List<VoxelShape>>> vacuumShapes(JsonObject root,Map<Key,Fixed> fixed){
        Map<Key,Map<String,List<VoxelShape>>> result=new HashMap<>();
        AABB unit=new AABB(0,0,0,1,1,1);
        for(int h=2;h<=4;h++)for(boolean tank:new boolean[]{false,true}){
            if(tank && h==2)continue;
            var base=root.getAsJsonObject("layouts").getAsJsonObject("H"+h);var layout=tank?base.getAsJsonObject("with_tank"):base;
            Map<String,List<List<Poly>>> groups=new HashMap<>();Map<UUID,String> identities=new HashMap<>();int count=0;
            for(JsonElement raw:layout.getAsJsonArray("assembled_elements")){
                var element=raw.getAsJsonObject();if(!CastingVacuumPoseV046.dynamic(element))continue;
                if(++count>128)throw new IllegalStateException("Vacuum dynamic primitive budget");
                var motion=CastingVacuumPoseV046.read(element);
                if(identities.put(UUID.fromString(element.get("uuid").getAsString()),motion.signal())!=null)throw new IllegalStateException("Duplicate vacuum pose identity");
                var solids=element.getAsJsonArray("d07_mechanism_wall_convex");
                if(solids==null || solids.isEmpty() || solids.size()>512)throw new IllegalStateException("Exact vacuum solids required");
                var branches=groups.computeIfAbsent(motion.signal(),ignored->List.of(new ArrayList<>(),new ArrayList<>()));
                for(int step=0;step<2;step++){
                    var matrix=motion.at(step);
                    for(JsonElement solid:solids){
                        List<List<Vec3>> faces=new ArrayList<>();
                        for(JsonElement face:solid.getAsJsonArray()){
                            List<Vec3> points=new ArrayList<>();for(JsonElement p:face.getAsJsonArray())points.add(matrix.point(vector(p.getAsJsonArray())).scale(1.0/16));
                            faces.add(List.copyOf(points));
                        }
                        branches.get(step).add(new Poly(faces));
                    }
                }
            }
            var physical=CastingArtDataV009.data().vacuum(h,tank);
            if(physical!=null){
                Set<String> required=new HashSet<>(List.of("feed_outer","feed_inner","flux_outer","flux_inner","pump_stroke","pump_in_check","pump_out_check","melt_extract"));
                if(tank)required.addAll(List.of("tank_extract","tank_feed_upper","tank_feed_lower"));
                for(var lane:physical.outletLanes())for(var gate:lane.gates()){
                    required.add(gate.signal());
                    if(!gate.signal().equals(identities.get(gate.uuid())))throw new IllegalStateException("Vacuum gas/pose UUID mismatch");
                }
                if(!groups.keySet().containsAll(required))throw new IllegalStateException("Missing physical vacuum pose selectors");
            }
            for(var entry:fixed.entrySet()){
                Key key=entry.getKey();if(key.height()!=h || key.tank()!=tank || key.front()!=Direction.SOUTH || key.mirror())continue;
                BlockPos cell=entry.getValue().canonicalCell();Vec3 origin=new Vec3(cell.getX()+1,cell.getY(),cell.getZ()+2);
                for(var group:groups.entrySet()){
                    List<VoxelShape> endpoints=new ArrayList<>();boolean occupied=false;
                    for(var branch:group.getValue()){
                        List<Poly> local=new ArrayList<>();List<AABB> boxes=new ArrayList<>();
                        for(Poly p:branch){
                            if(!p.bounds.intersects(unit.move(origin)))continue;
                            List<List<Vec3>> faces=new ArrayList<>();for(var face:p.faces)faces.add(face.stream().map(v->v.subtract(origin)).toList());
                            Poly at=new Poly(faces);local.add(at);var bounds=at.bounds.intersect(unit);
                            if(at.aligned)boxes.add(bounds);else at.steps(bounds,boxes,0);
                        }
                        if(boxes.size()>65536)throw new IllegalStateException("Vacuum per-signal cell collision budget");
                        occupied|=!boxes.isEmpty();endpoints.add(boundedUnion(boxes,local,unit));
                    }
                    if(!occupied)continue;
                    for(Direction front:Direction.Plane.HORIZONTAL)for(boolean mirror:new boolean[]{false,true}){
                        Key at=new Key(h,tank,front,mirror,CastingStructureV009.transform(cell,front,mirror));
                        result.computeIfAbsent(at,ignored->new HashMap<>()).put(group.getKey(),endpoints.stream().map(s->CastingHollow.orient(s,front,mirror)).toList());
                    }
                }
            }
        }
        Map<Key,Map<String,List<VoxelShape>>> immutable=new HashMap<>();result.forEach((key,value)->immutable.put(key,Map.copyOf(value)));
        return Map.copyOf(immutable);
    }
    private static Map<AdapterKey,VoxelShape> adapterShapes(Map<List<List<Vec3>>,List<AABB>> partitions){
        Map<AdapterKey,VoxelShape> result=new HashMap<>();
        for(int h=2;h<=4;h++)for(boolean tank:new boolean[]{false,true}){
            if(tank && h==2)continue;
            for(int slot=0;slot<CastingLowAdapterV018.cellCount(h,tank,"mold");slot++){
                JsonObject fragment=CastingLowAdapterV018.fragment(h,tank,slot);List<AABB> boxes=new ArrayList<>();
                for(JsonElement raw:fragment.getAsJsonArray("convex_solids_local")){
                    List<List<Vec3>> faces=new ArrayList<>();
                    for(JsonElement face:raw.getAsJsonObject().getAsJsonArray("faces")){
                        List<Vec3> points=new ArrayList<>();for(JsonElement p:face.getAsJsonArray())points.add(vector(p.getAsJsonArray()).scale(1.0/16));faces.add(points);
                    }
                    Poly poly=new Poly(faces);List<AABB> partition=partitions.get(poly.faces);
                    if(partition==null){partition=valveBoxes(poly);partitions.put(poly.faces,partition);}boxes.addAll(partition);
                }
                if(boxes.size()>65536)throw new IllegalStateException("Mold pipe finite shape budget");
                for(Direction front:Direction.Plane.HORIZONTAL)for(boolean mirror:new boolean[]{false,true}){
                    List<AABB> transformed=new ArrayList<>();
                    for(AABB b:boxes)transformed.add(new AABB(CastingWallDataV009.point(new Vec3(b.minX,b.minY,b.minZ),front,mirror),CastingWallDataV009.point(new Vec3(b.maxX,b.maxY,b.maxZ),front,mirror)));
                    result.put(new AdapterKey(h,tank,"mold",front,mirror,slot),meshUnion(transformed,fragment.getAsJsonObject("render_element"),front,mirror));
                }
            }
        }
        for(int h=3;h<=4;h++){
            String kind="cooler";List<Poly> source=new ArrayList<>();List<AABB> boxes=new ArrayList<>();
            for(JsonElement raw:CastingLowAdapterV018.template(h,true,kind).getAsJsonArray("elements")){
                JsonArray pieces=raw.getAsJsonObject().getAsJsonArray("d07_mechanism_wall_convex");
                if(pieces==null || pieces.size()>512)throw new IllegalStateException("Low adapter exact solid budget");
                for(JsonElement piece:pieces){
                    List<List<Vec3>> faces=new ArrayList<>();
                    for(JsonElement face:piece.getAsJsonArray()){List<Vec3> points=new ArrayList<>();for(JsonElement p:face.getAsJsonArray())points.add(vector(p.getAsJsonArray()).scale(1.0/16));faces.add(points);}
                    Poly p=new Poly(faces);source.add(p);
                    List<AABB> partition=partitions.get(p.faces);if(partition==null){partition=valveBoxes(p);partitions.put(p.faces,partition);}boxes.addAll(partition);
                }
            }
            for(int slot=0;slot<2;slot++){
                Vec3 origin=new Vec3(-1,2-slot,1);AABB region=new AABB(origin,origin.add(1,1,1));
                List<Poly> local=new ArrayList<>();List<AABB> localBoxes=new ArrayList<>();
                for(Poly p:source)if(p.bounds.intersects(region)){
                    List<List<Vec3>> faces=new ArrayList<>();for(var face:p.faces){List<Vec3> points=new ArrayList<>();for(Vec3 v:face)points.add(v.subtract(origin));faces.add(points);}local.add(new Poly(faces,false));
                }
                for(AABB b:boxes)if(b.intersects(region))localBoxes.add(b.intersect(region).move(-origin.x,-origin.y,-origin.z));
                if(localBoxes.size()>65536)throw new IllegalStateException("Low adapter finite shape budget");
                for(Direction front:Direction.Plane.HORIZONTAL)for(boolean mirror:new boolean[]{false,true}){
                    List<Poly> polys=local.stream().map(p->p.transform(front,mirror)).toList();List<AABB> transformed=new ArrayList<>();
                    for(AABB b:localBoxes)transformed.add(new AABB(CastingWallDataV009.point(new Vec3(b.minX,b.minY,b.minZ),front,mirror),CastingWallDataV009.point(new Vec3(b.maxX,b.maxY,b.maxZ),front,mirror)));
                    result.put(new AdapterKey(h,true,kind,front,mirror,slot),boundedUnion(transformed,polys,new AABB(0,0,0,1,1,1)));
                }
            }
        }
        return Map.copyOf(result);
    }
    private record SurfaceTriangle(Vec3 a,Vec3 edge1,Vec3 edge2,Vec3 normal){
        BlockHitResult clip(Vec3 from,Vec3 delta,BlockPos pos){
            Vec3 local=from.subtract(pos.getX(),pos.getY(),pos.getZ()),cross=delta.cross(edge2);double determinant=edge1.dot(cross);
            if(Math.abs(determinant)<1e-14)return null;
            Vec3 offset=local.subtract(a);double u=offset.dot(cross)/determinant;if(u<0 || u>1)return null;
            Vec3 q=offset.cross(edge1);double v=delta.dot(q)/determinant;if(v<0 || u+v>1)return null;
            double t=edge2.dot(q)/determinant;if(t<0 || t>1)return null;
            return new BlockHitResult(from.add(delta.scale(t)),Direction.getNearest(normal.x,normal.y,normal.z),pos,false);
        }
    }
    /** Only authored boundary triangles are selectable; convex cell-slice caps are not surfaces. */
    private static VoxelShape meshUnion(List<AABB> boxes,JsonObject mesh,Direction front,boolean mirror){
        List<SurfaceTriangle> triangles=new ArrayList<>();JsonObject vertices=mesh.getAsJsonObject("vertices");
        for(var raw:mesh.getAsJsonObject("faces").entrySet()){
            JsonArray ids=raw.getValue().getAsJsonObject().getAsJsonArray("vertices");List<Vec3> points=new ArrayList<>();
            for(JsonElement id:ids)points.add(CastingWallDataV009.point(vector(vertices.getAsJsonArray(id.getAsString())).scale(1.0/16),front,mirror));
            if(mirror)Collections.reverse(points);
            for(int i=1;i+1<points.size();i++){
                Vec3 a=points.get(0),b=points.get(i).subtract(a),c=points.get(i+1).subtract(a),normal=unit(b.cross(c));
                if(normal.lengthSqr()>.5)triangles.add(new SurfaceTriangle(a,b,c,normal));
            }
        }
        if(triangles.size()>2048)throw new IllegalStateException("Mold pipe surface budget");
        List<SurfaceTriangle> surfaces=List.copyOf(triangles);
        return CastingHollow.cachedUnion(boxes,(from,to,pos)->{
            Vec3 delta=to.subtract(from);BlockHitResult nearest=null;double best=Double.POSITIVE_INFINITY;
            for(SurfaceTriangle triangle:surfaces){BlockHitResult hit=triangle.clip(from,delta,pos);if(hit==null)continue;double distance=from.distanceToSqr(hit.getLocation());if(distance<best){best=distance;nearest=hit;}}
            return nearest;
        });
    }
    private static boolean valveElement(JsonObject e) {
        return CastingValvePoseV018.dynamic(e);
    }
    private static List<Poly> valvePolys(JsonObject e,Vec3 origin,boolean open) {return valvePolys(e,origin,open?1:0);}
    private static List<Poly> valvePolys(JsonObject e,Vec3 origin,double fraction) {
        JsonArray solids=e.getAsJsonArray("d07_valve_convex_solids");
        if(solids==null || solids.isEmpty() || solids.size()>256)throw new IllegalStateException("Frozen valve convex budget");
        List<Poly> polys=new ArrayList<>();
        for(JsonElement raw:solids) {
            List<List<Vec3>> faces=new ArrayList<>();
            for(JsonElement face:raw.getAsJsonObject().getAsJsonArray("faces")) {
                List<Vec3> points=new ArrayList<>();
                for(JsonElement v:face.getAsJsonArray()) {
                    Vec3 p=vector(v.getAsJsonArray());
                    p=CastingValvePoseV018.point(e,p,fraction);
                    points.add(p.subtract(origin).scale(1.0/16));
                }
                faces.add(points);
            }
            polys.add(new Poly(faces));
        }
        return List.copyOf(polys);
    }
    static List<VoxelShape> optionalWheel(JsonObject rotor){
        return java.util.stream.IntStream.rangeClosed(-1,31).parallel().mapToObj(step->{
            List<Poly> solids=valvePolys(rotor,Vec3.ZERO,step/30.0);List<AABB> boxes=new ArrayList<>();
            for(Poly poly:solids)boxes.addAll(valveBoxes(poly));
            if(boxes.size()>65536)throw new IllegalStateException("Optional valve outline budget");
            return CastingHollow.indexedUnion(boxes,(from,to,pos)->{
                Vec3 local=from.subtract(pos.getX(),pos.getY(),pos.getZ()),delta=to.subtract(from),small=local.add(delta.scale(.001));
                BlockHitResult nearest=null;double distance=Double.POSITIVE_INFINITY;
                for(Poly poly:solids){var hit=poly.clip(from,local,delta,small,pos);if(hit!=null){double d=from.distanceToSqr(hit.getLocation());if(d<distance){distance=d;nearest=hit;}}}
                return nearest;
            });
        }).toList();
    }
    private static List<AABB> valveBoxes(Poly p) {
        if(p.aligned)return List.of(p.bounds);
        List<AABB> boxes=new ArrayList<>();p.steps(p.bounds,boxes,0);
        return List.copyOf(boxes);
    }
    private record RigidPart(List<Poly> source,Vec3 pivot,Vec3 axis,double cosine,double sine,boolean control) {
        Vec3 rotate(Vec3 p,boolean inverse){double s=inverse?-sine:sine;return p.scale(cosine).add(axis.cross(p).scale(s)).add(axis.scale(axis.dot(p)*(1-cosine)));}
        Vec3 inverse(Vec3 p){return pivot.add(rotate(p.subtract(pivot),true));}
        Vec3 forward(Vec3 p){return pivot.add(rotate(p.subtract(pivot),false));}
        boolean contains(Vec3 point){Vec3 rest=inverse(point);for(Poly poly:source)if(poly.contains(rest))return true;return false;}
        BlockHitResult clip(Vec3 from,Vec3 to,Vec3 origin,BlockPos pos,AABB pick){
            Vec3 worldOffset=new Vec3(pos.getX(),pos.getY(),pos.getZ()),delta=to.subtract(from);
            Vec3 a=inverse(from.subtract(worldOffset).add(origin)),d=inverse(to.subtract(worldOffset).add(origin)).subtract(a),small=a.add(d.scale(.001));
            BlockHitResult nearest=null;double best=Double.POSITIVE_INFINITY;
            for(Poly poly:source){
                double enter=0,exit=1;Vec3 normal=null;boolean inside=poly.contains(small);
                if(!inside)for(Plane plane:poly.planes){
                    double distance=plane.distance()-plane.normal().dot(a),denom=plane.normal().dot(d);
                    if(Math.abs(denom)<1e-14){if(distance<0){exit=-1;break;}continue;}
                    double t=distance/denom;if(denom<0){if(t>=enter){enter=t;normal=plane.normal();}}else exit=Math.min(exit,t);
                    if(enter>exit)break;
                }
                if(!inside && (normal==null || enter>exit || enter<0 || enter>1))continue;
                Vec3 point=from.add(delta.scale(inside?.001:enter)),local=point.subtract(worldOffset);
                if(local.x<pick.minX || local.x>pick.maxX || local.y<pick.minY || local.y>pick.maxY || local.z<pick.minZ || local.z>pick.maxZ)continue;
                double distance=from.distanceToSqr(point);if(distance>=best)continue;
                Vec3 n=inside?delta.scale(-1):rotate(normal,false);
                nearest=new BlockHitResult(point,Direction.getNearest(n.x,n.y,n.z),pos,inside);best=distance;
            }return nearest;
        }
    }
    private record ValveModel(List<RigidPart> parts,List<AABB> boxes) {}
    private static Fixed cellValve(ValveModel model,Key key,BlockPos cell){
        if(model==null)throw new IllegalStateException("Missing current valve model");
        Vec3 origin=new Vec3(cell.getX()+1,cell.getY(),cell.getZ()+2);
        AABB region=new AABB(cell.getX()==-1?origin.x-1:origin.x,origin.y,origin.z,origin.x+1,origin.y+1,origin.z+1);
        List<AABB> boxes=new ArrayList<>();
        for(AABB b:model.boxes())if(b.intersects(region))boxes.add(b.intersect(region).move(-origin.x,-origin.y,-origin.z));
        // Canonical exact surfaces are shared; only native finite occupancy is pose-specific.
        AABB pick=new AABB(cell.getX()==-1?-1:0,0,0,1,1,1);
        VoxelShape shape=CastingHollow.indexedUnion(boxes,(from,to,pos)->{
            BlockHitResult nearest=null;double distance=Double.POSITIVE_INFINITY;
            for(RigidPart part:model.parts()){
                BlockHitResult hit=part.clip(from,to,origin,pos,pick);if(hit==null)continue;
                double d=from.distanceToSqr(hit.getLocation());if(d<distance){nearest=hit;distance=d;}
            }return nearest;
        });
        return new Fixed(List.of(),List.copyOf(boxes),shape,CastingStructureV009.Role.OUTLET,cell,p->{Vec3 point=p.add(origin);for(RigidPart part:model.parts())if(part.contains(point))return true;return false;},p->{Vec3 point=p.add(origin);for(RigidPart part:model.parts())if(part.control() && part.contains(point))return true;return false;});
    }
    private static VoxelShape boundedUnion(List<AABB> boxes,List<Poly> surfaces,AABB pick){
        return CastingHollow.cachedUnion(boxes,(from,to,pos)->{
            BlockHitResult nearest=null;double distance=Double.POSITIVE_INFINITY;
            Vec3 local=from.subtract(pos.getX(),pos.getY(),pos.getZ()),delta=to.subtract(from),small=local.add(delta.scale(.001));
            for(Poly p:surfaces){
                BlockHitResult hit=p.clip(from,local,delta,small,pos);if(hit==null)continue;
                Vec3 v=hit.getLocation().subtract(pos.getX(),pos.getY(),pos.getZ());
                if(v.x<pick.minX || v.x>pick.maxX || v.y<pick.minY || v.y>pick.maxY || v.z<pick.minZ || v.z>pick.maxZ)continue;
                double d=from.distanceToSqr(hit.getLocation());if(d<distance){nearest=hit;distance=d;}
            }
            return nearest;
        });
    }
    private static Fixed fixedValve(List<Poly> polys,Direction front,boolean mirror,BlockPos cell) {
        List<Poly> transformed=polys.stream().map(p->p.transform(front,mirror)).toList();
        List<AABB> boxes=new ArrayList<>();
        for(Poly p:polys)for(AABB b:valveBoxes(p))boxes.add(new AABB(
            CastingWallDataV009.point(new Vec3(b.minX,b.minY,b.minZ),front,mirror),
            CastingWallDataV009.point(new Vec3(b.maxX,b.maxY,b.maxZ),front,mirror)));
        return new Fixed(transformed,boxes,union(boxes,transformed),CastingStructureV009.Role.OUTLET,cell);
    }
    private record Joined(VoxelShape base,VoxelShape valve) {}
    private static final Map<Joined,VoxelShape> JOINED=new LinkedHashMap<>(128,.75F,true) {
        protected boolean removeEldestEntry(Map.Entry<Joined,VoxelShape> entry){return size()>256;}
    };
    private static VoxelShape combinedValve(Fixed base,Fixed valve) {
        Joined key=new Joined(base.shape(),valve.shape());
        synchronized(JOINED){VoxelShape cached=JOINED.get(key);if(cached!=null)return cached;}
        VoxelShape built=CastingHollow.overlay(base.shape(),valve.shape());
        synchronized(JOINED){VoxelShape cached=JOINED.get(key);if(cached!=null)return cached;JOINED.put(key,built);}
        return built;
    }
    private static Fixed valve(BlockGetter getter,BlockPos pos) {
        var binding=CastingWorldContextV009.binding(getter,pos);
        if(binding!=null) {
            Key key=new Key(binding.layout.height(),binding.tank,binding.layout.front(),binding.layout.mirrored(),pos.subtract(binding.owner));
            List<Fixed> poses=Holder.DATA.valves().get(key);
            if(poses==null)return null;
            var motion=binding.motion();Fixed valve=poses.get(valveStep(getter,binding,motion)+1);
            return binding.current(motion)?valve:null;
        }
        return null; // An unbound outlet is only its unit brick shell, never an external pick surface.
    }
    private record Neighbor(Fixed valve,BlockPos offset) {}
    private record NeighborKey(VoxelShape original,List<Neighbor> parts) {}
    private static final Map<NeighborKey,VoxelShape> NEIGHBORS=new LinkedHashMap<>(128,.75F,true) {
        protected boolean removeEldestEntry(Map.Entry<NeighborKey,VoxelShape> entry){return size()>256;}
    };
    public static VoxelShape neighborValves(VoxelShape original,BlockGetter getter,BlockPos pos) {return neighborValves(original,getter,pos,false);}
    private static VoxelShape neighborValves(VoxelShape original,BlockGetter getter,BlockPos pos,boolean operation) {
        List<BlockPos> sources=CastingWorldContextV009.nearbyOutlets(getter,pos);
        if(sources.isEmpty())return original;
        List<Neighbor> parts=new ArrayList<>(sources.size());
        List<CastingWorldContextV009.ReadToken> tokens=new ArrayList<>(sources.size());
        for(BlockPos source:sources) {
            var token=CastingWorldContextV009.token(getter,source);if(token==null)continue;
            Fixed valve=operation?selectionValve(getter,source):valve(getter,source);if(valve==null)continue;
            BlockPos offset=source.subtract(pos);
            boolean overlaps=false;
            for(AABB b:valve.boxes())if(b.move(offset.getX(),offset.getY(),offset.getZ()).intersects(new AABB(0,0,0,1,1,1))){overlaps=true;break;}
            if(overlaps){parts.add(new Neighbor(valve,offset));tokens.add(token);}
        }
        if(parts.isEmpty())return original;
        parts.sort(Comparator.comparingInt((Neighbor p)->p.offset().getX()).thenComparingInt(p->p.offset().getZ()));
        NeighborKey key=new NeighborKey(original,List.copyOf(parts));
        if(!current(tokens))return original;
        synchronized(NEIGHBORS){VoxelShape cached=NEIGHBORS.get(key);if(cached!=null && current(tokens))return cached;}
        VoxelShape built=neighborShape(key);
        synchronized(NEIGHBORS) {
            if(!current(tokens))return original;
            VoxelShape cached=NEIGHBORS.get(key);if(cached!=null)return cached;NEIGHBORS.put(key,built);
        }
        return built;
    }
    private static VoxelShape neighborShape(NeighborKey key) {
        VoxelShape built=key.original();
        for(Neighbor part:key.parts())built=CastingHollow.overlay(built,part.valve().shape().move(part.offset().getX(),part.offset().getY(),part.offset().getZ()));
        // A protruding surface belongs to its source cell, not the DDA cell containing it.
        return CastingHollow.withRay(built,(from,to,cell)->{
            BlockHitResult nearest=key.original().clip(from,to,cell);
            for(Neighbor part:key.parts()){
                BlockHitResult candidate=part.valve().shape().clip(from,to,cell.offset(part.offset()).immutable());
                if(candidate!=null && (nearest==null || from.distanceToSqr(candidate.getLocation())<from.distanceToSqr(nearest.getLocation())))nearest=candidate;
            }
            return nearest;
        });
    }
    private static boolean current(List<CastingWorldContextV009.ReadToken> tokens) {
        for(var token:tokens)if(!token.current())return false;return true;
    }
    public static BlockHitResult clipValve(BlockGetter getter,BlockPos pos,net.minecraft.world.level.ClipContext context){
        Fixed current=selectionValve(getter,pos);return current==null?null:current.shape().clip(context.getFrom(),context.getTo(),pos);
    }
    private static Fixed selectionValve(BlockGetter getter,BlockPos pos){
        var override=VALIDATING.get();var binding=CastingWorldContextV009.binding(getter,pos);
        if(override!=null && getter==override.level() && binding==override.binding()){
            Key key=new Key(binding.layout.height(),binding.tank,binding.layout.front(),binding.layout.mirrored(),pos.subtract(binding.owner));
            var poses=Holder.DATA.valves().get(key);return poses==null?null:poses.get(override.step()+1);
        }return valve(getter,pos);
    }
    private static final class UnloadedRay extends RuntimeException {UnloadedRay(){super(null,null,false,false);}}
    public record ValveProof(CastingWorldContextV009.Binding binding,CastingFuelEntityV009.GeometryMotion motion,int step,long tick,BlockHitResult hit) {
        boolean current(Level level){return level.getGameTime()==tick && binding.current(motion) && binding.valveSteps(tick).contains(step);}
    }
    public static boolean valveOperationHit(Level level,BlockPos pos,BlockHitResult hit){
        if(level.isClientSide)return valveHit(level,pos,hit);
        var binding=CastingWorldContextV009.binding(level,pos);if(binding==null)return false;
        Key key=new Key(binding.layout.height(),binding.tank,binding.layout.front(),binding.layout.mirrored(),pos.subtract(binding.owner));
        List<Fixed> poses=Holder.DATA.valves().get(key);if(poses==null)return false;
        Vec3 point=hit.getLocation().subtract(pos.getX(),pos.getY(),pos.getZ());
        for(int step:binding.valveSteps(level.getGameTime()))if(poses.get(step+1).controlContains(point))return true;
        return false;
    }
    static ValveProof validateValve(Level level,BlockPos pos,net.minecraft.world.entity.player.Player player,BlockHitResult supplied,Vec3 eye,Vec3 end){
        if(VALIDATING.get()!=null)return null;
        var binding=CastingWorldContextV009.binding(level,pos);if(binding==null)return null;
        var motion=binding.motion();long tick=level.getGameTime();
        Key key=new Key(binding.layout.height(),binding.tank,binding.layout.front(),binding.layout.mirrored(),pos.subtract(binding.owner));
        List<Fixed> poses=Holder.DATA.valves().get(key);if(poses==null)return null;
        Vec3 point=supplied.getLocation().subtract(pos.getX(),pos.getY(),pos.getZ());
        for(int step:binding.valveSteps(tick)){
            if(!poses.get(step+1).controlContains(point))continue;
            VALIDATING.set(new ValveOverride(level,binding,step));
            try{
                // Native clip against live loaded world data; only this OUTLINE query substitutes a published pose.
                BlockGetter query=new BlockGetter(){
                    private void loaded(BlockPos cell){if(!level.hasChunkAt(cell))throw new UnloadedRay();}
                    public net.minecraft.world.level.block.state.BlockState getBlockState(BlockPos cell){loaded(cell);return level.getBlockState(cell);}
                    public net.minecraft.world.level.material.FluidState getFluidState(BlockPos cell){loaded(cell);return level.getFluidState(cell);}
                    public net.minecraft.world.level.block.entity.BlockEntity getBlockEntity(BlockPos cell){loaded(cell);return level.getBlockEntity(cell);}
                    public int getHeight(){return level.getHeight();}
                    public int getMinBuildHeight(){return level.getMinBuildHeight();}
                };
                var ray=new net.minecraft.world.level.ClipContext(eye,end,net.minecraft.world.level.ClipContext.Block.OUTLINE,net.minecraft.world.level.ClipContext.Fluid.NONE,player){
                    @Override public VoxelShape getBlockShape(net.minecraft.world.level.block.state.BlockState state,BlockGetter ignored,BlockPos cell){
                        var cellBinding=CastingWorldContextV009.binding(level,cell);
                        VoxelShape result=null;
                        if(cellBinding==binding){
                            Key cellKey=new Key(binding.layout.height(),binding.tank,binding.layout.front(),binding.layout.mirrored(),cell.subtract(binding.owner));
                            var bank=Holder.DATA.joinedValves().get(cellKey);if(bank!=null)result=bank.get(step+1);
                        }
                        if(result==null)result=shape(level,cell);
                        if(result==null)result=super.getBlockShape(state,query,cell);
                        return neighborValves(result,level,cell,true);
                    }
                };
                BlockHitResult actual=query.clip(ray);actual=CastingSelection.afterClip(actual,level,ray);
                if(CastingNativeV009.sameSurface(actual,supplied) && binding.current(motion) && CastingWorldContextV009.binding(level,pos)==binding)
                    return new ValveProof(binding,motion,step,tick,actual);
            }catch(UnloadedRay unavailable){return null;}finally{VALIDATING.remove();}
        }
        return null;
    }
    public static boolean valveHit(BlockGetter getter,BlockPos pos,BlockHitResult hit) {
        Fixed valve=valve(getter,pos);if(valve==null)return false;
        Vec3 point=hit.getLocation().subtract(pos.getX(),pos.getY(),pos.getZ());
        return valve.contains(point);
    }
    public static BlockHitResult clipMechanical(BlockGetter getter,BlockPos pos,net.minecraft.world.level.ClipContext context) {
        VoxelShape surface=shape(getter,pos);return surface==null?null:surface.clip(context.getFrom(),context.getTo(),pos);
    }
    private static Poly box(AABB b) {
        Vec3 a=new Vec3(b.minX/16,b.minY/16,b.minZ/16),z=new Vec3(b.maxX/16,b.maxY/16,b.maxZ/16);
        Vec3 p000=a,p001=new Vec3(a.x,a.y,z.z),p010=new Vec3(a.x,z.y,a.z),p011=new Vec3(a.x,z.y,z.z);
        Vec3 p100=new Vec3(z.x,a.y,a.z),p101=new Vec3(z.x,a.y,z.z),p110=new Vec3(z.x,z.y,a.z),p111=z;
        return new Poly(List.of(List.of(p000,p100,p101,p001),List.of(p010,p011,p111,p110),List.of(p000,p010,p110,p100),List.of(p001,p101,p111,p011),List.of(p000,p001,p011,p010),List.of(p100,p110,p111,p101)));
    }
    private static Vec3 vector(JsonArray a) {
        if(a==null || a.size()!=3)throw new IllegalStateException("Frozen surface vector");
        double[] v=new double[3];for(int i=0;i<3;i++){v[i]=a.get(i).getAsDouble();if(!Double.isFinite(v[i]) || Math.abs(v[i])>96)throw new IllegalStateException("Frozen surface bound");}
        return new Vec3(v[0],v[1],v[2]);
    }
    private CastingWorldShapesV009() {}
}
