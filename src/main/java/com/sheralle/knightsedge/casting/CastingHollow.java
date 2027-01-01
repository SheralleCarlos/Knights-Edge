package com.sheralle.knightsedge.casting;

import com.google.gson.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.io.*;
import java.util.*;

/** Explicit new formation only: native hollow members, one controller ledger, no world migration. */
@Mod.EventBusSubscriber(modid="knights_edge")
public final class CastingHollow extends SimplePreparableReloadListener<CastingHollow.Binding> {
    public static final BooleanProperty HOLLOW=BooleanProperty.create("hollow");
    public static final IntegerProperty HEIGHT=IntegerProperty.create("assembly_height",2,4);
    public static final IntegerProperty CELL=IntegerProperty.create("assembly_cell",0,35);
    public record Binding(Map<Integer,CastingAssemblyLayout.Plan> plans, Map<Integer,List<AABB>> solids, JsonObject art, Map<String,VoxelShape> staticShapes) {}
    private static volatile Binding server=new Binding(Map.of(),Map.of(),null,new java.util.concurrent.ConcurrentHashMap<>()),client=server;
    private static final ThreadLocal<Map<Level,Set<BlockPos>>> transactions=ThreadLocal.withInitial(HashMap::new);
    private record MotionSample(long tick,CastingMachineEntity.BellowsMotion motion) {}
    private record OwnerShapes(Binding binding,Map<String,VoxelShape> shapes,Deque<MotionSample> motions) {}
    private static final Map<CastingMachineEntity,OwnerShapes> ownerShapes=new WeakHashMap<>();
    static boolean busy(Level level,BlockPos pos){return level!=null && transactions.get().getOrDefault(level,Set.of()).contains(pos);}
    private final boolean clientSide;
    public CastingHollow(){this(false);}
    public CastingHollow(boolean clientSide){this.clientSide=clientSide;}
    @SubscribeEvent public static void register(AddReloadListenerEvent event){event.addListener(new CastingHollow());}
    public static boolean is(CastingMachineEntity machine){return machine.multiblock() && machine.getBlockState().getValue(HOLLOW);}
    public static int index(BlockPos p){return p.getY()*9+(p.getZ()+1)*3+p.getX()+1;}
    public static BlockPos offset(int index){return new BlockPos(index%3-1,index/9,index%9/3-1);}
    public static Binding binding(boolean clientSide){return clientSide?client:server;}
    public static CastingAssemblyLayout.Plan plan(int height,boolean clientSide){return binding(clientSide).plans().get(height);}
    public static double[] vector(JsonArray a){
        if(a==null || a.size()!=3)throw new JsonParseException("Invalid hollow vector");
        double[] v=new double[3];for(int i=0;i<3;i++){v[i]=a.get(i).getAsDouble();if(!Double.isFinite(v[i]))throw new JsonParseException("Nonfinite hollow vector");}return v;
    }
    private static AABB box(JsonArray a,JsonArray b){double[] x=vector(a),y=vector(b);return new AABB(x[0],x[1],x[2],y[0],y[1],y[2]);}
    private static List<int[]> convexFaces(JsonObject primitive,List<Vec3> vertices){
        String name=primitive.has("name")?primitive.get("name").getAsString():"unnamed";
        if(vertices.size()!=8 || new HashSet<>(vertices).size()!=8)throw new JsonParseException("Invalid hexahedron vertices: "+name);
        JsonElement faceData=primitive.get("face_indices");
        if(faceData==null || !faceData.isJsonArray())throw new JsonParseException("Missing indexed hexahedron faces: "+name);
        JsonArray source=faceData.getAsJsonArray();
        if(source.size()!=6)throw new JsonParseException("Hexahedron requires six indexed faces: "+name);
        List<int[]> result=new ArrayList<>();Set<Set<Integer>> distinct=new HashSet<>();
        Map<String,Integer> edges=new HashMap<>(),winding=new HashMap<>();Set<Integer> used=new HashSet<>();
        double volume=0;Vec3 origin=vertices.get(0);
        for(JsonElement element:source){
            if(!element.isJsonArray() || element.getAsJsonArray().size()!=4)throw new JsonParseException("Invalid hexahedron face: "+name);
            JsonArray face=element.getAsJsonArray();int[] indices=new int[4];Set<Integer> unique=new HashSet<>();
            for(int i=0;i<4;i++){
                JsonElement index=face.get(i);
                if(!index.isJsonPrimitive() || !index.getAsJsonPrimitive().isNumber())throw new JsonParseException("Non-numeric face index: "+name);
                try{indices[i]=index.getAsBigDecimal().intValueExact();}
                catch(ArithmeticException | NumberFormatException failure){throw new JsonParseException("Non-integral face index: "+name,failure);}
                if(indices[i]<0 || indices[i]>=8 || !unique.add(indices[i]))throw new JsonParseException("Invalid face index: "+name);
                used.add(indices[i]);
            }
            if(!distinct.add(unique))throw new JsonParseException("Duplicate hexahedron face: "+name);
            for(int i=0;i<4;i++){
                int a=indices[i],b=indices[(i+1)%4];String key=Math.min(a,b)+":"+Math.max(a,b);
                edges.merge(key,1,Integer::sum);winding.merge(key,a<b?1:-1,Integer::sum);
            }
            Vec3 a=vertices.get(indices[0]).subtract(origin),b=vertices.get(indices[1]).subtract(origin),
                c=vertices.get(indices[2]).subtract(origin),d=vertices.get(indices[3]).subtract(origin);
            volume+=a.dot(b.cross(c))/6+a.dot(c.cross(d))/6;result.add(indices);
        }
        if(used.size()!=8 || edges.size()!=12 || edges.values().stream().anyMatch(n->n!=2)
            || winding.values().stream().anyMatch(n->n!=0) || !Double.isFinite(volume) || Math.abs(volume)<=1e-15)
            throw new JsonParseException("Non-closed or degenerate hexahedron: "+name);
        return result;
    }
    protected Binding prepare(ResourceManager resources,ProfilerFiller profiler){
        try{
            JsonObject art,collision;
            try(Reader r=resources.getResource(new ResourceLocation("knights_edge","casting/hollow-handoff.json")).orElseThrow().openAsReader()){art=JsonParser.parseReader(r).getAsJsonObject();}
            try(Reader r=resources.getResource(new ResourceLocation("knights_edge","casting/hollow-collision.json")).orElseThrow().openAsReader()){collision=JsonParser.parseReader(r).getAsJsonObject();}
            if(!art.get("schema").getAsString().equals("casting_multiblock_runtime_handoff_s007") || !collision.get("schema").getAsString().equals("casting_actual_collision_geometry_v4"))throw new JsonParseException("Invalid approved hollow binding");
            JsonArray skins=art.getAsJsonObject("bellows").getAsJsonArray("skin_geometry");
            if(skins==null || skins.size()!=2)throw new JsonParseException("Missing sealed bellows skin");
            Set<String> skinNames=new HashSet<>();
            for(JsonElement e:skins){
                var skin=e.getAsJsonObject();String name=skin.get("name").getAsString();
                if(!Set.of("bellows_skin_front","bellows_skin_rear").contains(name) || !skinNames.add(name))throw new JsonParseException("Invalid bellows skin identity");
                var vertices=skin.getAsJsonObject("vertices");if(vertices.size()!=104)throw new JsonParseException("Invalid bellows ring budget");
                for(int ring=0;ring<13;ring++)for(int side=0;side<4;side++)for(String shell:List.of("o","i"))vector(vertices.getAsJsonArray(shell+ring+"_"+side));
            }
            Map<Integer,CastingAssemblyLayout.Plan> plans=new HashMap<>();Map<Integer,List<AABB>> solids=new HashMap<>();
            Map<String,VoxelShape> shapes=new java.util.concurrent.ConcurrentHashMap<>();
            for(int height=2;height<=4;height++){
                JsonObject layout=art.getAsJsonObject("layouts").getAsJsonObject("H"+height);
                List<CastingAssemblyLayout.Cell> cells=new ArrayList<>();Set<BlockPos> seen=new HashSet<>();BlockPos outlet=null;
                for(JsonElement e:layout.getAsJsonArray("modules")){
                    var m=e.getAsJsonObject();double[] p=vector(m.getAsJsonArray("cell"));BlockPos pos=new BlockPos((int)p[0],(int)p[1],(int)p[2]);
                    var role=CastingAssemblyLayout.Role.valueOf(m.get("role").getAsString().toUpperCase(Locale.ROOT));Direction facing=Direction.byName(m.get("facing").getAsString());
                    if(facing==null || !seen.add(pos))throw new JsonParseException("Invalid hollow module");
                    cells.add(new CastingAssemblyLayout.Cell(pos,role,facing));if(role==CastingAssemblyLayout.Role.OUTLET)outlet=pos;
                }
                for(JsonElement e:layout.getAsJsonArray("casing_cells")){double[] p=vector(e.getAsJsonArray());BlockPos pos=new BlockPos((int)p[0],(int)p[1],(int)p[2]);if(!seen.add(pos))throw new JsonParseException("Duplicate casing");cells.add(new CastingAssemblyLayout.Cell(pos,null,Direction.NORTH));}
                if(cells.size()!=9*height || outlet==null)throw new JsonParseException("Incomplete hollow assembly");
                for(var c:cells)if(c.offset().getX()<-1 || c.offset().getX()>1 || c.offset().getZ()<-1 || c.offset().getZ()>1 || c.offset().getY()<0 || c.offset().getY()>=height)throw new JsonParseException("Out of bounds hollow member");
                plans.put(height,new CastingAssemblyLayout.Plan(height,-1,-1,cells,outlet));
                List<AABB> boxes=new ArrayList<>(),bellowsBoxes=new ArrayList<>();
                for(JsonElement e:collision.getAsJsonObject("layouts").getAsJsonObject("H"+height).getAsJsonArray("primitives")){
                    int firstBox=boxes.size();
                    var primitive=e.getAsJsonObject();JsonElement typeData=primitive.get("type");
                    if(typeData==null || !typeData.isJsonPrimitive() || !typeData.getAsJsonPrimitive().isString())throw new JsonParseException("Missing collision primitive type");
                    String type=typeData.getAsString();
                    if(type.equals("aabb"))boxes.add(box(primitive.getAsJsonArray("min"),primitive.getAsJsonArray("max")));
                    else if(type.equals("convex_hexahedron")) {
                        // Native VoxelShape is axis-aligned. Slice authored convex solids at
                        // 1/8 model unit, retaining chamber voids rather than solid bounding cubes.
                        JsonElement pointData=primitive.get("vertices");
                        if(pointData==null || !pointData.isJsonArray())throw new JsonParseException("Missing hexahedron vertices");
                        JsonArray points=pointData.getAsJsonArray();
                        if(points.size()!=8)throw new JsonParseException("Hexahedron requires eight vertices");
                        List<Vec3> vertices=new ArrayList<>();for(JsonElement v:points){double[] p=vector(v.getAsJsonArray());vertices.add(new Vec3(p[0],p[1],p[2]));}
                        List<int[]> faces=convexFaces(primitive,vertices);
                        double low=vertices.stream().mapToDouble(v->v.y).min().orElseThrow(),high=vertices.stream().mapToDouble(v->v.y).max().orElseThrow();
                        for(double y=low;y<high;y+=.125){
                            double top=Math.min(high,y+.125),minX=Double.POSITIVE_INFINITY,maxX=-minX,minZ=minX,maxZ=-minX;
                            for(int[] face:faces){
                                for(int i=0;i<face.length;i++){
                                    Vec3 a=vertices.get(face[i]),b=vertices.get(face[(i+1)%face.length]);
                                    for(double slice:new double[]{y,top}){
                                        if(slice<Math.min(a.y,b.y)-1e-9 || slice>Math.max(a.y,b.y)+1e-9)continue;
                                        double t=Math.abs(a.y-b.y)<1e-12?0:(slice-a.y)/(b.y-a.y);Vec3 p=a.lerp(b,Math.max(0,Math.min(1,t)));
                                        minX=Math.min(minX,p.x);maxX=Math.max(maxX,p.x);minZ=Math.min(minZ,p.z);maxZ=Math.max(maxZ,p.z);
                                        if(Math.abs(a.y-b.y)<1e-12){minX=Math.min(minX,b.x);maxX=Math.max(maxX,b.x);minZ=Math.min(minZ,b.z);maxZ=Math.max(maxZ,b.z);}
                                    }
                                }
                            }
                            if(minX<maxX && minZ<maxZ)boxes.add(new AABB(minX,y,minZ,maxX,top,maxZ));
                        }
                    }else throw new JsonParseException("Unknown hollow collision primitive type");
                    if(primitive.has("name") && primitive.get("name").getAsString().startsWith("bellows_"))
                        bellowsBoxes.addAll(boxes.subList(firstBox,boxes.size()));
                }
                if(boxes.size()>8192)throw new JsonParseException("Hollow collision budget exceeded");
                solids.put(height,List.copyOf(boxes));
                BlockPos bellowsCell=cells.stream().filter(c->c.role()==CastingAssemblyLayout.Role.BELLOWS).findFirst().orElseThrow().offset();
                AABB member=new AABB(bellowsCell.getX()*16,bellowsCell.getY()*16,bellowsCell.getZ()*16,
                    bellowsCell.getX()*16+16,bellowsCell.getY()*16+16,bellowsCell.getZ()*16+16);
                for(Direction yaw:Direction.Plane.HORIZONTAL){
                    List<AABB> local=new ArrayList<>();
                    for(AABB part:bellowsBoxes)if(part.intersects(member))
                        local.add(rotatedBox(part.intersect(member).move(-member.minX,-member.minY,-member.minZ),yaw));
                    shapes.put("bellowsSurface:"+height+":"+yaw,exactUnion(local,Double.NaN,false));
                }
            }
            return new Binding(Map.copyOf(plans),Map.copyOf(solids),art,shapes);
        }catch(IOException | NoSuchElementException | IllegalArgumentException failure){throw new JsonParseException("Missing approved hollow resources",failure);}
    }
    protected void apply(Binding binding,ResourceManager resources,ProfilerFiller profiler){
        if(clientSide)client=binding;else server=binding;
        synchronized(ownerShapes){ownerShapes.clear();}
    }
    /** Endpoint-exact union: no repeated native OR/optimize Cartesian-grid rebuilds. */
    private static final class CellGrid extends DiscreteVoxelShape {
        private final Map<Long,BitSet> rows=new HashMap<>();
        CellGrid(int x,int y,int z){super(x,y,z);}
        private long row(int x,int y){return (long)x*ySize+y;}
        public boolean isFull(int x,int y,int z){
            if(x<0 || y<0 || z<0 || x>=xSize || y>=ySize || z>=zSize)return false;
            BitSet bits=rows.get(row(x,y));return bits!=null && bits.get(z);
        }
        public void fill(int x,int y,int z){
            if(x<0 || y<0 || z<0 || x>=xSize || y>=ySize || z>=zSize)throw new IndexOutOfBoundsException();
            rows.computeIfAbsent(row(x,y),key->new BitSet()).set(z);
        }
        void range(int x0,int x1,int y0,int y1,int z0,int z1){
            for(int x=x0;x<x1;x++)for(int y=y0;y<y1;y++)rows.computeIfAbsent(row(x,y),key->new BitSet()).set(z0,z1);
        }
        public boolean isEmpty(){return rows.isEmpty();}
        public int firstFull(Direction.Axis axis){return isEmpty()?getSize(axis):0;}
        public int lastFull(Direction.Axis axis){return isEmpty()?0:getSize(axis);}
    }
    /** Sparse cross-section union boundary, with the native four-quadrant edge predicate. */
    private static final class EdgeCache {
        private final List<AABB> boxes;
        private final double[][] coordinates;
        private volatile int[] lines;
        EdgeCache(List<AABB> boxes,double[] xs,double[] ys,double[] zs){
            this.boxes=boxes;this.coordinates=new double[][]{xs,ys,zs};
        }
        int[] lines(){
            int[] result=lines;
            if(result==null)synchronized(this){
                if(lines==null)lines=build();
                result=lines;
            }
            return result;
        }
        // Tiny endpoint grids use bounded word rows; large grids never allocate the Cartesian plane.
        private static long[] row(long[][] rows,int u,int v,int nu,int nv){
            return u<0 || v<0 || u>=nu || v>=nv?null:rows[u*nv+v];
        }
        private static long word(long[] row,int word){return row==null?0:row[word];}
        private static void fill(long[] row,int from,int to){
            int first=from>>>6,last=(to-1)>>>6;
            long low=-1L<<(from&63),high=-1L>>>(63-((to-1)&63));
            if(first==last){row[first]|=low&high;return;}
            row[first]|=low;
            Arrays.fill(row,first+1,last,-1L);
            row[last]|=high;
        }
        private int[] smallBuild(){
            int[][] ranges=new int[boxes.size()][6];
            for(int i=0;i<boxes.size();i++){
                AABB box=boxes.get(i);
                ranges[i]=new int[]{Arrays.binarySearch(coordinates[0],box.minX),Arrays.binarySearch(coordinates[0],box.maxX),
                    Arrays.binarySearch(coordinates[1],box.minY),Arrays.binarySearch(coordinates[1],box.maxY),
                    Arrays.binarySearch(coordinates[2],box.minZ),Arrays.binarySearch(coordinates[2],box.maxZ)};
            }
            List<int[]> edges=new ArrayList<>();
            for(int axis=0;axis<3;axis++){
                int uAxis=(axis+1)%3,vAxis=(axis+2)%3;
                int nu=coordinates[uAxis].length-1,nv=coordinates[vAxis].length-1;
                int words=(coordinates[axis].length-1+63)>>>6;
                // Only occupied projected rows own words; no 3-D endpoint/voxel sweep.
                long[][] rows=new long[Math.multiplyExact(nu,nv)][];
                for(int[] r:ranges)for(int u=r[uAxis*2];u<r[uAxis*2+1];u++)for(int v=r[vAxis*2];v<r[vAxis*2+1];v++){
                    int index=u*nv+v;
                    if(rows[index]==null)rows[index]=new long[words];
                    fill(rows[index],r[axis*2],r[axis*2+1]);
                }
                for(int u=0;u<=nu;u++)for(int v=0;v<=nv;v++){
                    long[] a=row(rows,u-1,v-1,nu,nv),b=row(rows,u-1,v,nu,nv),
                        c=row(rows,u,v-1,nu,nv),d=row(rows,u,v,nu,nv);
                    if(a==null && b==null && c==null && d==null)continue;
                    int start=-1,end=-1;
                    for(int w=0;w<words;w++){
                        long A=word(a,w),B=word(b,w),C=word(c,w),D=word(d,w);
                        // Odd occupancy or exactly two diagonal quadrants. Adjacent
                        // coplanar faces and internal box seams therefore emit no edge.
                        long bits=(A^B^C^D)|(A&D&~B&~C)|(B&C&~A&~D);
                        while(bits!=0){
                            int low=Long.numberOfTrailingZeros(bits);
                            int high=low+Long.numberOfTrailingZeros(~(bits>>>low));
                            high=Math.min(64,high);
                            int nextStart=(w<<6)+low,nextEnd=(w<<6)+high;
                            if(end!=nextStart){
                                if(start>=0)edges.add(new int[]{axis,u,v,start,end});
                                start=nextStart;
                            }
                            end=nextEnd;
                            bits=high==64?0:bits&(-1L<<high);
                        }
                    }
                    if(start>=0)edges.add(new int[]{axis,u,v,start,end});
                }
            }
            int[] result=new int[edges.size()*5];
            for(int i=0;i<edges.size();i++)System.arraycopy(edges.get(i),0,result,i*5,5);
            return result;
        }
        /** Range-add coverage on one axis; empty subtrees are never enumerated. */
        private static final class Coverage {
            final int size;final int[] count;final boolean[] occupied;
            Coverage(int size){this.size=size;count=new int[size*4+4];occupied=new boolean[count.length];}
            void add(int lo,int hi,int delta){add(1,0,size,lo,hi,delta);}
            private void add(int node,int lo,int hi,int from,int to,int delta){
                if(from<=lo && hi<=to)count[node]+=delta;
                else{
                    int mid=(lo+hi)>>>1;
                    if(from<mid)add(node*2,lo,mid,from,to,delta);
                    if(to>mid)add(node*2+1,mid,hi,from,to,delta);
                }
                occupied[node]=count[node]>0 || hi-lo>1 && (occupied[node*2] || occupied[node*2+1]);
            }
            List<int[]> intervals(){List<int[]> result=new ArrayList<>();collect(1,0,size,result);return result;}
            private void collect(int node,int lo,int hi,List<int[]> result){
                if(!occupied[node])return;
                if(count[node]>0){
                    if(!result.isEmpty() && result.get(result.size()-1)[1]==lo)result.get(result.size()-1)[1]=hi;
                    else result.add(new int[]{lo,hi});
                }else{int mid=(lo+hi)>>>1;collect(node*2,lo,mid,result);collect(node*2+1,mid,hi,result);}
            }
        }
        private record Cross(int from,int to,int left,int right) {}
        private static boolean edge(int mask){
            int n=Integer.bitCount(mask);return n==1 || n==3 || mask==9 || mask==6;
        }
        private static void emit(List<int[]> lines,int axis,int u,int v,List<int[]> a,List<int[]> b,List<int[]> c,List<int[]> d){
            int total=(a.size()+b.size()+c.size()+d.size())*2;
            if(total==0)return;
            long[] events=new long[total];
            int n=0;
            for(int[] r:a){events[n++]=(((long)r[0])<<4)|1L;events[n++]=(((long)r[1])<<4)|1L;}
            for(int[] r:b){events[n++]=(((long)r[0])<<4)|2L;events[n++]=(((long)r[1])<<4)|2L;}
            for(int[] r:c){events[n++]=(((long)r[0])<<4)|4L;events[n++]=(((long)r[1])<<4)|4L;}
            for(int[] r:d){events[n++]=(((long)r[0])<<4)|8L;events[n++]=(((long)r[1])<<4)|8L;}
            Arrays.sort(events,0,n);
            int mask=0,start=-1,idx=0;
            while(idx<n){
                int coord=(int)(events[idx]>>>4);
                int xor=0;
                do{xor^=(int)(events[idx++]&15L);}while(idx<n && (int)(events[idx]>>>4)==coord);
                boolean before=edge(mask);mask^=xor;boolean after=edge(mask);
                if(!before && after)start=coord;
                else if(before && !after)lines.add(new int[]{axis,u,v,start,coord});
            }
        }
        private int[] build(){
            if((long)(coordinates[0].length-1)*(coordinates[1].length-1)*(coordinates[2].length-1)<=262144)return smallBuild();
            int[][] ranges=new int[boxes.size()][6];
            for(int i=0;i<boxes.size();i++){
                AABB box=boxes.get(i);
                ranges[i]=new int[]{Arrays.binarySearch(coordinates[0],box.minX),Arrays.binarySearch(coordinates[0],box.maxX),
                    Arrays.binarySearch(coordinates[1],box.minY),Arrays.binarySearch(coordinates[1],box.maxY),
                    Arrays.binarySearch(coordinates[2],box.minZ),Arrays.binarySearch(coordinates[2],box.maxZ)};
            }
            List<int[]> edges=new ArrayList<>();
            for(int axis=0;axis<3;axis++){
                int uAxis=(axis+1)%3,vAxis=(axis+2)%3;
                TreeMap<Integer,List<Integer>> planes=new TreeMap<>();
                for(int i=0;i<ranges.length;i++){
                    int[] r=ranges[i];
                    planes.computeIfAbsent(r[uAxis*2],ignored->new ArrayList<>()).add(i);
                    planes.computeIfAbsent(r[uAxis*2+1],ignored->new ArrayList<>()).add(i);
                }
                Set<Integer> active=new HashSet<>();Coverage left=new Coverage(coordinates[axis].length-1),right=new Coverage(coordinates[axis].length-1);
                for(var plane:planes.entrySet()){
                    int u=plane.getKey();Set<Integer> crossing=new HashSet<>(active);crossing.addAll(plane.getValue());
                    TreeMap<Integer,List<Cross>> events=new TreeMap<>();
                    for(int i:crossing){
                        int[] r=ranges[i];
                        int l=r[uAxis*2]<u && u<=r[uAxis*2+1]?1:0,rr=r[uAxis*2]<=u && u<r[uAxis*2+1]?1:0;
                        events.computeIfAbsent(r[vAxis*2],ignored->new ArrayList<>()).add(new Cross(r[axis*2],r[axis*2+1],l,rr));
                        events.computeIfAbsent(r[vAxis*2+1],ignored->new ArrayList<>()).add(new Cross(r[axis*2],r[axis*2+1],-l,-rr));
                    }
                    List<int[]> beforeLeft=List.of(),beforeRight=List.of();
                    for(var event:events.entrySet()){
                        for(Cross change:event.getValue()){
                            if(change.left()!=0)left.add(change.from(),change.to(),change.left());
                            if(change.right()!=0)right.add(change.from(),change.to(),change.right());
                        }
                        List<int[]> afterLeft=left.intervals(),afterRight=right.intervals();
                        // The native four-quadrant predicate, merged along the edge axis.
                        emit(edges,axis,u,event.getKey(),beforeLeft,afterLeft,beforeRight,afterRight);
                        beforeLeft=afterLeft;beforeRight=afterRight;
                    }
                    for(int i:plane.getValue())if(ranges[i][uAxis*2]==u)active.add(i);else active.remove(i);
                }
            }
            int[] result=new int[edges.size()*5];
            for(int i=0;i<edges.size();i++)System.arraycopy(edges.get(i),0,result,i*5,5);
            return result;
        }
    }
    private static class ExactShape extends ArrayVoxelShape {
        final List<AABB> boxes;final double[] xs,ys,zs;final double pull;final boolean grille;
        private final EdgeCache edgeCache;
        ExactShape(DiscreteVoxelShape grid,double[] xs,double[] ys,double[] zs,List<AABB> boxes,double pull,boolean grille){
            this(grid,xs,ys,zs,boxes,pull,grille,null);
        }
        private ExactShape(DiscreteVoxelShape grid,double[] xs,double[] ys,double[] zs,List<AABB> boxes,double pull,boolean grille,EdgeCache cache){
            super(grid,xs,ys,zs);this.xs=xs;this.ys=ys;this.zs=zs;this.boxes=List.copyOf(boxes);this.pull=pull;this.grille=grille;
            this.edgeCache=cache==null?new EdgeCache(this.boxes,xs,ys,zs):cache;
        }
        // Overlapping boxes represent the same union. Native clip/closest-point can enumerate
        // these directly; native collide/face/intersection still use the exact indexed grid.
        public void forAllBoxes(Shapes.DoubleLineConsumer consumer){for(AABB b:boxes)consumer.consume(b.minX,b.minY,b.minZ,b.maxX,b.maxY,b.maxZ);}
        public List<AABB> toAabbs(){return boxes;}
        public void forAllEdges(Shapes.DoubleLineConsumer consumer){
            int[] lines=edgeCache.lines();
            for(int i=0;i<lines.length;i+=5){
                int u=lines[i+1],v=lines[i+2],from=lines[i+3],to=lines[i+4];
                switch(lines[i]){
                    case 0->consumer.consume(xs[from],ys[u],zs[v],xs[to],ys[u],zs[v]);
                    case 1->consumer.consume(xs[v],ys[from],zs[u],xs[v],ys[to],zs[u]);
                    case 2->consumer.consume(xs[u],ys[v],zs[from],xs[u],ys[v],zs[to]);
                    default->throw new IllegalStateException("Invalid outline axis");
                }
            }
        }
        DiscreteVoxelShape grid(){return shape;}
        public VoxelShape optimize(){return this;}
        public VoxelShape move(double x,double y,double z){
            if(x==0 && y==0 && z==0)return this;
            return new ExactShape(shape,shift(xs,x),shift(ys,y),shift(zs,z),boxes.stream().map(b->b.move(x,y,z)).toList(),pull,grille,edgeCache);
        }
        private static double[] shift(double[] values,double amount){return Arrays.stream(values).map(v->v+amount).toArray();}
    }
    @FunctionalInterface public interface SurfaceRay {
        net.minecraft.world.phys.BlockHitResult clip(Vec3 from,Vec3 to,BlockPos pos);
    }
    /** Shared sparse native union; eager edges prevent first-hover endpoint-grid traversal. */
    public static VoxelShape cachedUnion(List<AABB> boxes,SurfaceRay ray) {
        VoxelShape union=exactUnion(boxes,Double.NaN,false);
        if(!(union instanceof ExactShape base))return union;
        VoxelShape result=ray==null?base:new ExactShape(base.grid(),base.xs,base.ys,base.zs,boxes,Double.NaN,false,base.edgeCache) {
            public net.minecraft.world.phys.BlockHitResult clip(Vec3 from,Vec3 to,BlockPos pos) { return ray.clip(from,to,pos); }
            public VoxelShape move(double x,double y,double z) {
                return shiftedView(this,x,y,z);
            }
        };
        result.forAllEdges((x0,y0,z0,x1,y1,z1)->{});
        return result;
    }
    private static final class BoxIndex {
        final AABB bounds;final BoxIndex left,right;final AABB[] leaves;
        BoxIndex(AABB[] boxes,int from,int to){
            AABB bounds=boxes[from];for(int i=from+1;i<to;i++)bounds=bounds.minmax(boxes[i]);this.bounds=bounds;
            if(to-from<=8){leaves=Arrays.copyOfRange(boxes,from,to);left=right=null;}
            else{
                int axis=bounds.getXsize()>=bounds.getYsize() && bounds.getXsize()>=bounds.getZsize()?0:bounds.getYsize()>=bounds.getZsize()?1:2;
                Arrays.sort(boxes,from,to,java.util.Comparator.comparingDouble(b->axis==0?b.minX+b.maxX:axis==1?b.minY+b.maxY:b.minZ+b.maxZ));
                int mid=(from+to)>>>1;left=new BoxIndex(boxes,from,mid);right=new BoxIndex(boxes,mid,to);leaves=null;
            }
        }
        boolean full(double x0,double y0,double z0,double x1,double y1,double z1){
            if(x0<bounds.minX || y0<bounds.minY || z0<bounds.minZ || x1>bounds.maxX || y1>bounds.maxY || z1>bounds.maxZ)return false;
            if(leaves!=null){for(AABB b:leaves)if(x0>=b.minX && y0>=b.minY && z0>=b.minZ && x1<=b.maxX && y1<=b.maxY && z1<=b.maxZ)return true;return false;}
            return left.full(x0,y0,z0,x1,y1,z1) || right.full(x0,y0,z0,x1,y1,z1);
        }
    }
    private static final class IndexedGrid extends DiscreteVoxelShape {
        final double[] xs,ys,zs;final BoxIndex index;
        IndexedGrid(List<AABB> boxes,double[] xs,double[] ys,double[] zs){super(xs.length-1,ys.length-1,zs.length-1);this.xs=xs;this.ys=ys;this.zs=zs;index=new BoxIndex(boxes.toArray(AABB[]::new),0,boxes.size());}
        public boolean isFull(int x,int y,int z){return x>=0 && y>=0 && z>=0 && x<xSize && y<ySize && z<zSize && index.full(xs[x],ys[y],zs[z],xs[x+1],ys[y+1],zs[z+1]);}
        public void fill(int x,int y,int z){throw new UnsupportedOperationException("Immutable exact occupancy index");}
        public boolean isEmpty(){return false;}
        public int firstFull(Direction.Axis axis){return 0;}
        public int lastFull(Direction.Axis axis){return getSize(axis);}
    }
    /** Same exact endpoint occupancy/edge cache as cachedUnion, without materialized row bitsets. */
    public static VoxelShape indexedUnion(List<AABB> boxes,SurfaceRay ray){
        VoxelShape result=indexedUnionLazy(boxes,ray);
        if(!result.isEmpty())result.forAllEdges((x0,y0,z0,x1,y1,z1)->{});
        return result;
    }
    /** Collision-only variant: shares ExactShape/IndexedGrid occupancy without eagerly building outline edges. */
    public static VoxelShape indexedUnionLazy(List<AABB> boxes,SurfaceRay ray){
        if(boxes.isEmpty())return Shapes.empty();
        double[] xs=coordinates(boxes,Direction.Axis.X),ys=coordinates(boxes,Direction.Axis.Y),zs=coordinates(boxes,Direction.Axis.Z);
        return new ExactShape(new IndexedGrid(boxes,xs,ys,zs),xs,ys,zs,boxes,Double.NaN,false){
            public BlockHitResult clip(Vec3 from,Vec3 to,BlockPos pos){return ray==null?super.clip(from,to,pos):ray.clip(from,to,pos);}
            public VoxelShape move(double x,double y,double z){return shiftedView(this,x,y,z);}
        };
    }
    /** Immutable D4/native union views share occupancy; they never rescan a voxel grid. */
    private static final class ViewGrid extends DiscreteVoxelShape {
        private static final Direction.Axis[] AXES=Direction.Axis.values();
        final DiscreteVoxelShape base;final int[] axes,signs;
        ViewGrid(DiscreteVoxelShape base,int[] axes,int[] signs){
            super(base.getSize(AXES[axes[0]]),base.getSize(AXES[axes[1]]),base.getSize(AXES[axes[2]]));
            this.base=base;this.axes=axes;this.signs=signs;
        }
        public boolean isFull(int x,int y,int z){
            if(x<0 || y<0 || z<0 || x>=xSize || y>=ySize || z>=zSize)return false;
            int sx=axes[0]==0?(signs[0]>0?x:xSize-1-x):(signs[2]>0?z:zSize-1-z);
            int sz=axes[0]==2?(signs[0]>0?x:xSize-1-x):(signs[2]>0?z:zSize-1-z);
            return base.isFull(sx,y,sz);
        }
        public void fill(int x,int y,int z){throw new UnsupportedOperationException("Immutable D4 occupancy");}
        public boolean isEmpty(){return base.isEmpty();}
        public int firstFull(Direction.Axis a){int i=a.ordinal();return signs[i]>0?base.firstFull(AXES[axes[i]]):getSize(a)-base.lastFull(AXES[axes[i]]);}
        public int lastFull(Direction.Axis a){int i=a.ordinal();return signs[i]>0?base.lastFull(AXES[axes[i]]):getSize(a)-base.firstFull(AXES[axes[i]]);}
    }
    private static final class OverlayGrid extends DiscreteVoxelShape {
        final ExactShape a,b;final int[][] ai,bi;
        OverlayGrid(ExactShape a,ExactShape b,double[][] coordinates){
            super(coordinates[0].length-1,coordinates[1].length-1,coordinates[2].length-1);this.a=a;this.b=b;
            ai=indices(coordinates,new double[][]{a.xs,a.ys,a.zs});bi=indices(coordinates,new double[][]{b.xs,b.ys,b.zs});
        }
        private static int[][] indices(double[][] merged,double[][] original){
            int[][] result=new int[3][];
            for(int axis=0;axis<3;axis++){result[axis]=new int[merged[axis].length-1];for(int i=0;i<result[axis].length;i++){
                int at=Arrays.binarySearch(original[axis],(merged[axis][i]+merged[axis][i+1])/2);
                result[axis][i]=at>=0?at:-at-2;
            }}return result;
        }
        public boolean isFull(int x,int y,int z){
            if(x<0 || y<0 || z<0 || x>=xSize || y>=ySize || z>=zSize)return false;
            return a.grid().isFullWide(ai[0][x],ai[1][y],ai[2][z]) || b.grid().isFullWide(bi[0][x],bi[1][y],bi[2][z]);
        }
        public void fill(int x,int y,int z){throw new UnsupportedOperationException("Immutable layered occupancy");}
        public boolean isEmpty(){return a.isEmpty() && b.isEmpty();}
        public int firstFull(Direction.Axis axis){return isEmpty()?getSize(axis):0;}
        public int lastFull(Direction.Axis axis){return isEmpty()?0:getSize(axis);}
    }
    public static Vec3 inverseD4(Vec3 p,Direction front,boolean mirror){
        double x,z;switch(front){
            case SOUTH->{x=p.x;z=p.z;}case WEST->{x=p.z;z=1-p.x;}
            case NORTH->{x=1-p.x;z=1-p.z;}case EAST->{x=1-p.z;z=p.x;}
            default->throw new IllegalArgumentException("Horizontal D4");
        }return new Vec3(mirror?1-x:x,p.y,z);
    }
    public static VoxelShape orient(VoxelShape source,Direction front,boolean mirror){
        if(source.isEmpty() || front==Direction.SOUTH && !mirror)return source;
        if(!(source instanceof ExactShape base))throw new IllegalArgumentException("Shared exact union required");
        Vec3 origin=CastingWallDataV009.point(Vec3.ZERO,front,mirror);
        Vec3 ex=CastingWallDataV009.point(new Vec3(1,0,0),front,mirror).subtract(origin);
        Vec3 ez=CastingWallDataV009.point(new Vec3(0,0,1),front,mirror).subtract(origin);
        int[] axes={Math.abs(ex.x)>.5?0:2,1,Math.abs(ex.z)>.5?0:2};
        int[] signs={(int)(axes[0]==0?ex.x:ez.x),1,(int)(axes[2]==0?ex.z:ez.z)};
        double[][] old={base.xs,base.ys,base.zs},coords=new double[3][];
        for(int axis=0;axis<3;axis++){double[] values=old[axes[axis]];coords[axis]=new double[values.length];
            for(int i=0;i<values.length;i++){
                double value=values[signs[axis]>0?i:values.length-1-i];
                Vec3 p=CastingWallDataV009.point(new Vec3(axes[axis]==0?value:0,axes[axis]==1?value:0,axes[axis]==2?value:0),front,mirror);
                coords[axis][i]=axis==0?p.x:axis==1?p.y:p.z;
            }}
        List<AABB> boxes=base.boxes.stream().map(b->new AABB(CastingWallDataV009.point(new Vec3(b.minX,b.minY,b.minZ),front,mirror),CastingWallDataV009.point(new Vec3(b.maxX,b.maxY,b.maxZ),front,mirror))).toList();
        return new ExactShape(new ViewGrid(base.grid(),axes,signs),coords[0],coords[1],coords[2],boxes,Double.NaN,false){
            public void forAllEdges(Shapes.DoubleLineConsumer c){base.forAllEdges((x0,y0,z0,x1,y1,z1)->{
                double a=mirror?1-x0:x0,b=mirror?1-x1:x1;
                switch(front){
                    case SOUTH->c.consume(a,y0,z0,b,y1,z1);case WEST->c.consume(1-z0,y0,a,1-z1,y1,b);
                    case NORTH->c.consume(1-a,y0,1-z0,1-b,y1,1-z1);case EAST->c.consume(z0,y0,1-a,z1,y1,1-b);
                    default->throw new IllegalArgumentException("Horizontal D4");
                }
            });}
            public BlockHitResult clip(Vec3 from,Vec3 to,BlockPos pos){
                Vec3 offset=new Vec3(pos.getX(),pos.getY(),pos.getZ());
                BlockHitResult hit=base.clip(inverseD4(from.subtract(offset),front,mirror).add(offset),inverseD4(to.subtract(offset),front,mirror).add(offset),pos);
                return hit==null?null:new BlockHitResult(CastingWallDataV009.point(hit.getLocation().subtract(offset),front,mirror).add(offset),CastingStructureV009.transform(hit.getDirection(),front,mirror),pos,hit.isInside());
            }
            public VoxelShape move(double x,double y,double z){return shiftedView(this,x,y,z);}
        };
    }
    private static VoxelShape shiftedView(ExactShape source,double x,double y,double z){
        if(x==0 && y==0 && z==0)return source;
        Vec3 shift=new Vec3(x,y,z);List<AABB> boxes=source.boxes.stream().map(b->b.move(x,y,z)).toList();
        return new ExactShape(source.grid(),ExactShape.shift(source.xs,x),ExactShape.shift(source.ys,y),ExactShape.shift(source.zs,z),boxes,Double.NaN,false){
            public void forAllEdges(Shapes.DoubleLineConsumer c){source.forAllEdges((x0,y0,z0,x1,y1,z1)->c.consume(x0+x,y0+y,z0+z,x1+x,y1+y,z1+z));}
            public BlockHitResult clip(Vec3 from,Vec3 to,BlockPos pos){BlockHitResult hit=source.clip(from.subtract(shift),to.subtract(shift),pos);return hit==null?null:new BlockHitResult(hit.getLocation().add(shift),hit.getDirection(),hit.getBlockPos(),hit.isInside());}
            public VoxelShape move(double dx,double dy,double dz){return shiftedView(source,x+dx,y+dy,z+dz);}
        };
    }
    private record CollisionCells(int[] low,int[] high) {}
    /** BVH over the exact occupied endpoint ranges, not enclosing-box collision geometry. */
    private static final class CollisionIndex {
        final int[] low=new int[3],high=new int[3];
        final CollisionIndex left,right;
        final CollisionCells[] leaves;
        CollisionIndex(CollisionCells[] cells,int from,int to){
            Arrays.fill(low,Integer.MAX_VALUE);
            for(int i=from;i<to;i++)for(int a=0;a<3;a++){low[a]=Math.min(low[a],cells[i].low()[a]);high[a]=Math.max(high[a],cells[i].high()[a]);}
            if(to-from<=8){leaves=Arrays.copyOfRange(cells,from,to);left=right=null;}
            else{
                int axis=0;for(int a=1;a<3;a++)if(high[a]-low[a]>high[axis]-low[axis])axis=a;
                final int split=axis;
                Arrays.sort(cells,from,to,Comparator.comparingLong((CollisionCells c)->(long)c.low()[split]+c.high()[split]));
                int mid=(from+to)>>>1;left=new CollisionIndex(cells,from,mid);right=new CollisionIndex(cells,mid,to);leaves=null;
            }
        }
        int edge(int axis,int start,boolean positive){return positive?Math.max(low[axis],start):Math.min(high[axis]-1,start);}
        int nearest(int axis,int start,int u,int u0,int u1,int v,int v0,int v1,boolean positive,int best){
            if(low[u]>=u1 || high[u]<=u0 || low[v]>=v1 || high[v]<=v0)return best;
            int edge=edge(axis,start,positive);
            if(positive?edge>=high[axis] || edge>=best:edge<low[axis] || edge<=best)return best;
            if(leaves!=null){
                for(var box:leaves){
                    int[] lo=box.low(),hi=box.high();
                    if(lo[u]>=u1 || hi[u]<=u0 || lo[v]>=v1 || hi[v]<=v0)continue;
                    int candidate=positive?Math.max(lo[axis],start):Math.min(hi[axis]-1,start);
                    if(positive?candidate<hi[axis] && candidate<best:candidate>=lo[axis] && candidate>best)best=candidate;
                }
                return best;
            }
            CollisionIndex first=left,second=right;
            if(positive?left.edge(axis,start,true)>right.edge(axis,start,true):left.edge(axis,start,false)<right.edge(axis,start,false)){first=right;second=left;}
            best=first.nearest(axis,start,u,u0,u1,v,v0,v1,positive,best);
            return second.nearest(axis,start,u,u0,u1,v,v0,v1,positive,best);
        }
    }
    /** Optional-wheel only: shared native occupancy plus an O(1)-shift, indexed collide view. */
    private static final class AxisCollisionShape extends ArrayVoxelShape {
        private static final double EPSILON=1.0E-7;
        private static final Direction.Axis[] AXES=Direction.Axis.values();
        final ExactShape source;
        final CollisionIndex index;
        final double dx,dy,dz;
        final it.unimi.dsi.fastutil.doubles.DoubleList[] coordinates;
        AxisCollisionShape(ExactShape source,CollisionIndex index,double dx,double dy,double dz){
            super(source.grid(),source.xs,source.ys,source.zs);
            this.source=source;this.index=index;this.dx=dx;this.dy=dy;this.dz=dz;
            coordinates=new it.unimi.dsi.fastutil.doubles.DoubleList[]{shifted(source.xs,dx),shifted(source.ys,dy),shifted(source.zs,dz)};
        }
        private static it.unimi.dsi.fastutil.doubles.DoubleList shifted(double[] values,double offset){
            return new it.unimi.dsi.fastutil.doubles.AbstractDoubleList(){
                public int size(){return values.length;}
                public double getDouble(int i){return offset==0?values[i]:values[i]+offset;}
            };
        }
        protected it.unimi.dsi.fastutil.doubles.DoubleList getCoords(Direction.Axis axis){return coordinates[axis.ordinal()];}
        public double collide(Direction.Axis axis,AABB body,double distance){
            if(isEmpty())return distance;
            if(Math.abs(distance)<EPSILON)return 0;
            if(!(distance>0) && !(distance<0))return distance;
            int a=axis.ordinal(),u=(a+1)%3,v=(a+2)%3;
            Direction.Axis ua=AXES[u],va=AXES[v];
            int u0=Math.max(0,findIndex(ua,body.min(ua)+EPSILON));
            int u1=Math.min(coordinates[u].size()-1,findIndex(ua,body.max(ua)-EPSILON)+1);
            int v0=Math.max(0,findIndex(va,body.min(va)+EPSILON));
            int v1=Math.min(coordinates[v].size()-1,findIndex(va,body.max(va)-EPSILON)+1);
            if(u0>=u1 || v0>=v1)return distance;
            boolean positive=distance>0;int count=coordinates[a].size()-1;
            int start=positive?findIndex(axis,body.max(axis)-EPSILON)+1:findIndex(axis,body.min(axis)+EPSILON)-1;
            int none=positive?count:-1;
            int hit=index.nearest(a,start,u,u0,u1,v,v0,v1,positive,none);
            if(hit==none)return distance;
            // Keep native endpoint arithmetic even after world shifts; do not translate body first.
            double gap=get(axis,positive?hit:hit+1)-(positive?body.max(axis):body.min(axis));
            if(positive){if(gap>=-EPSILON)return Math.min(distance,gap);}
            else if(gap<=EPSILON)return Math.max(distance,gap);
            return distance;
        }
        public VoxelShape move(double x,double y,double z){
            if(x==0 && y==0 && z==0)return this;
            return new AxisCollisionShape(source,index,dx+x,dy+y,dz+z);
        }
        public VoxelShape optimize(){return this;}
        public void forAllBoxes(Shapes.DoubleLineConsumer consumer){
            for(AABB b:source.boxes)consumer.consume(b.minX+dx,b.minY+dy,b.minZ+dz,b.maxX+dx,b.maxY+dy,b.maxZ+dz);
        }
        public List<AABB> toAabbs(){return dx==0 && dy==0 && dz==0?source.boxes:source.boxes.stream().map(b->b.move(dx,dy,dz)).toList();}
        public void forAllEdges(Shapes.DoubleLineConsumer consumer){
            source.forAllEdges((x0,y0,z0,x1,y1,z1)->consumer.consume(x0+dx,y0+dy,z0+dz,x1+dx,y1+dy,z1+dz));
        }
        public BlockHitResult clip(Vec3 from,Vec3 to,BlockPos pos){
            Vec3 offset=new Vec3(dx,dy,dz);BlockHitResult hit=source.clip(from.subtract(offset),to.subtract(offset),pos);
            return hit==null?null:new BlockHitResult(hit.getLocation().add(offset),hit.getDirection(),hit.getBlockPos(),hit.isInside());
        }
    }
    /** Explicit opt-in; no existing/global shape or outline collision behavior is changed. */
    public static VoxelShape optionalAxisCollision(VoxelShape shape){
        if(!(shape instanceof ExactShape source) || source.isEmpty())throw new IllegalArgumentException("Optional exact collision source");
        double[][] coordinates={source.xs,source.ys,source.zs};CollisionCells[] cells=new CollisionCells[source.boxes.size()];
        for(int i=0;i<cells.length;i++){
            AABB b=source.boxes.get(i);int[] low=new int[3],high=new int[3];
            for(int a=0;a<3;a++){
                Direction.Axis axis=AxisCollisionShape.AXES[a];
                low[a]=Arrays.binarySearch(coordinates[a],b.min(axis));high[a]=Arrays.binarySearch(coordinates[a],b.max(axis));
                if(low[a]<0 || high[a]<=low[a])throw new IllegalStateException("Optional endpoint index");
            }
            cells[i]=new CollisionCells(low,high);
        }
        return new AxisCollisionShape(source,new CollisionIndex(cells,0,cells.length),0,0,0);
    }
    /** Replace only ray provenance; native occupancy and cached union edges remain shared. */
    public static VoxelShape withRay(VoxelShape source,SurfaceRay ray){
        if(!(source instanceof ExactShape base))throw new IllegalArgumentException("Shared exact union required");
        return new ExactShape(base.grid(),base.xs,base.ys,base.zs,base.boxes,Double.NaN,false){
            public void forAllEdges(Shapes.DoubleLineConsumer consumer){base.forAllEdges(consumer);}
            public BlockHitResult clip(Vec3 from,Vec3 to,BlockPos pos){return ray.clip(from,to,pos);}
            public VoxelShape move(double x,double y,double z){return shiftedView(this,x,y,z);}
        };
    }
    /** One final exact union/cache for a real pose, not an eager cache for every prefix. */
    public static VoxelShape overlayAll(List<VoxelShape> source){
        List<VoxelShape> parts=source.stream().filter(s->!s.isEmpty()).toList();
        if(parts.isEmpty())return Shapes.empty();if(parts.size()==1)return parts.get(0);
        List<AABB> boxes=new ArrayList<>();for(VoxelShape part:parts)boxes.addAll(part.toAabbs());
        return indexedUnion(boxes,(from,to,pos)->{
            BlockHitResult nearest=null;double distance=Double.POSITIVE_INFINITY;
            for(VoxelShape part:parts){
                BlockHitResult hit=part.clip(from,to,pos);if(hit==null)continue;
                double next=from.distanceToSqr(hit.getLocation());
                if(next<distance){nearest=hit;distance=next;}
            }
            return nearest;
        });
    }
    public static VoxelShape overlay(VoxelShape first,VoxelShape second){
        if(first.isEmpty())return second;if(second.isEmpty())return first;
        ExactShape a=first instanceof ExactShape e?e:(ExactShape)exactUnion(first.toAabbs(),Double.NaN,false);
        ExactShape b=second instanceof ExactShape e?e:(ExactShape)exactUnion(second.toAabbs(),Double.NaN,false);
        double[][] ac={a.xs,a.ys,a.zs},bc={b.xs,b.ys,b.zs},coords=new double[3][];
        for(int i=0;i<3;i++)coords[i]=java.util.stream.DoubleStream.concat(Arrays.stream(ac[i]),Arrays.stream(bc[i])).distinct().sorted().toArray();
        List<AABB> boxes=new ArrayList<>(a.boxes);boxes.addAll(b.boxes);
        VoxelShape result=new ExactShape(new OverlayGrid(a,b,coords),coords[0],coords[1],coords[2],boxes,Double.NaN,false){
            public BlockHitResult clip(Vec3 from,Vec3 to,BlockPos pos){
                BlockHitResult left=first.clip(from,to,pos),right=second.clip(from,to,pos);
                return left==null?right:right==null?left:from.distanceToSqr(left.getLocation())<=from.distanceToSqr(right.getLocation())?left:right;
            }
            public VoxelShape move(double x,double y,double z){return shiftedView(this,x,y,z);}
        };
        result.forAllEdges((x0,y0,z0,x1,y1,z1)->{});return result;
    }
    private static double[] coordinates(List<AABB> boxes,Direction.Axis axis){
        TreeSet<Double> endpoints=new TreeSet<>();
        for(AABB b:boxes){endpoints.add(b.min(axis));endpoints.add(b.max(axis));}
        return endpoints.stream().mapToDouble(Double::doubleValue).toArray();
    }
    private static VoxelShape exactUnion(List<AABB> boxes,double pull,boolean grille){
        if(boxes.isEmpty())return Shapes.empty();
        double[] xs=coordinates(boxes,Direction.Axis.X),ys=coordinates(boxes,Direction.Axis.Y),zs=coordinates(boxes,Direction.Axis.Z);
        CellGrid grid=new CellGrid(xs.length-1,ys.length-1,zs.length-1);
        for(AABB b:boxes)grid.range(Arrays.binarySearch(xs,b.minX),Arrays.binarySearch(xs,b.maxX),
            Arrays.binarySearch(ys,b.minY),Arrays.binarySearch(ys,b.maxY),Arrays.binarySearch(zs,b.minZ),Arrays.binarySearch(zs,b.maxZ));
        return new ExactShape(grid,xs,ys,zs,boxes,pull,grille);
    }
    public static VoxelShape shape(BlockState state,BlockGetter getter,BlockPos pos,boolean selection){
        // Legacy rebuild may now include the ordinary, BE-free semantic outlet brick.
        if(state.is(Blocks.DEEPSLATE_BRICKS))return Shapes.block();
        int height=state.getValue(HEIGHT);BlockPos canonical=offset(state.getValue(CELL));
        BlockEntity picked=getter.getBlockEntity(pos);
        boolean clientSide=getter instanceof Level l?l.isClientSide:picked!=null && picked.getLevel()!=null && picked.getLevel().isClientSide;Binding data=binding(clientSide);
        Direction yaw=state.hasProperty(CastingMachineBlock.FACING)?state.getValue(CastingMachineBlock.FACING):state.getValue(CastingModuleBlock.ORIENTATION);
        String identity=height+":"+state.getValue(CELL)+":"+yaw;
        VoxelShape fixed=data.staticShapes().computeIfAbsent(identity,key->{
            List<AABB> boxes=new ArrayList<>();
            AABB cell=new AABB(canonical.getX()*16,canonical.getY()*16,canonical.getZ()*16,canonical.getX()*16+16,canonical.getY()*16+16,canonical.getZ()*16+16);
            for(AABB solid:data.solids().getOrDefault(height,List.of())){
                if(!solid.intersects(cell))continue;AABB part=solid.intersect(cell);if(part.getXsize()<=0 || part.getYsize()<=0 || part.getZsize()<=0)continue;
                boxes.add(rotatedBox(part.move(-cell.minX,-cell.minY,-cell.minZ),yaw));
            }
            return exactUnion(boxes,Double.NaN,false);
        });
        if(data.art()==null)return fixed;
        var plan=data.plans().get(height);var member=plan==null?null:plan.cells().stream().filter(c->c.offset().equals(canonical)).findFirst().orElse(null);
        if(member==null)return fixed;
        CastingMachineEntity owner=picked instanceof CastingMachineEntity m?m:picked instanceof CastingModuleEntity entity?entity.controller():null;
        double pull=member.role()==CastingAssemblyLayout.Role.BELLOWS && owner!=null?owner.bellowsPull(0):0;
        boolean grille=member.role()==CastingAssemblyLayout.Role.MATERIAL && owner!=null
            && (clientSide?owner.visual()!=null && owner.visual().grilleOpen():owner.getItem(0).isEmpty() && owner.escrow.isEmpty() && owner.amount==0);
        // Finite grille variants are shared; each weak owner retains only its latest
        // bellows pose per cell/facing/selection. Values never retain their owner.
        Map<String,VoxelShape> poses=data.staticShapes();
        if(member.role()==CastingAssemblyLayout.Role.BELLOWS && owner!=null)poses=poses(data,owner);
        return poses.compute("pose:"+identity+":"+selection+":"+grille,(key,previous)->{
            if(previous instanceof ExactShape cached && cached.pull==pull && cached.grille==grille)return cached;
            List<AABB> boxes=new ArrayList<>(fixed.toAabbs());
            if(member.role()==CastingAssemblyLayout.Role.BELLOWS){
                var bellows=data.art().getAsJsonObject("bellows");
                for(JsonElement e:bellows.getAsJsonArray("rest_parts")){var p=e.getAsJsonObject();boxes.add(rotatedBox(box(p.getAsJsonArray("min"),p.getAsJsonArray("max")).move(0,0,-pull),yaw));}
                for(JsonElement e:bellows.getAsJsonArray("skin_geometry"))skinBoxes(e.getAsJsonObject(),pull,yaw,boxes);
            }
            if(member.role()==CastingAssemblyLayout.Role.MATERIAL){
                var p=data.art().getAsJsonObject("ports").getAsJsonObject("material");AABB grate=box(p.getAsJsonObject("grate_closed_bounds").getAsJsonArray("min"),p.getAsJsonObject("grate_closed_bounds").getAsJsonArray("max"));
                if(grille)grate=grate.move(0,1.3,0);boxes.add(rotatedBox(grate,yaw));
            }
            if(selection){
                String role=member.role()==null?"":member.role().name().toLowerCase(Locale.ROOT);var access=data.art().getAsJsonObject("front_access").getAsJsonObject(role);
                if(access!=null && access.has("local_aabb") && member.role()!=CastingAssemblyLayout.Role.BELLOWS){var b=access.getAsJsonObject("local_aabb");boxes.add(rotatedBox(box(b.getAsJsonArray("min"),b.getAsJsonArray("max")),yaw));}
                if(member.role()==CastingAssemblyLayout.Role.FLUX)boxes.add(rotatedBox(new AABB(4.5,15.999,4.5,11.5,16,11.5),yaw));
                if(canonical.equals(new BlockPos(0,1,-1)))boxes.add(rotatedBox(new AABB(4,0,0,12,4,.1),yaw));
            }
            return exactUnion(boxes,pull,grille);
        });
    }
    private static OwnerShapes ownerPoses(Binding data,CastingMachineEntity owner){
        synchronized(ownerShapes){
            OwnerShapes cached=ownerShapes.get(owner);
            if(cached==null || cached.binding()!=data){
                cached=new OwnerShapes(data,new java.util.concurrent.ConcurrentHashMap<>(),new ArrayDeque<>());
                ownerShapes.put(owner,cached);
            }
            return cached;
        }
    }
    private static Map<String,VoxelShape> poses(Binding data,CastingMachineEntity owner){
        return ownerPoses(data,owner).shapes();
    }
    static void forgetPoses(CastingMachineEntity owner){synchronized(ownerShapes){ownerShapes.remove(owner);}}
    static void rememberBellows(CastingMachineEntity owner){
        if(owner.getLevel()==null || owner.getLevel().isClientSide || !is(owner))return;
        long now=owner.getLevel().getGameTime();var motion=owner.bellowsMotion();
        Deque<MotionSample> history=ownerPoses(binding(false),owner).motions();
        synchronized(history){
            history.removeIf(sample->sample.tick()>now || now-sample.tick()>4);
            if(!history.isEmpty() && history.peekLast().motion().equals(motion))history.removeLast();
            history.addLast(new MotionSample(now,motion));
            while(history.size()>6)history.removeFirst();
        }
    }
    /** Exact authored surfaces; fullMember also includes the native masonry occluder. */
    private static VoxelShape bellowsSurface(CastingMachineEntity machine,BlockPos pos,Direction front,double pull,boolean fullMember){
        Binding data=binding(machine.getLevel().isClientSide);
        BlockState state=machine.getLevel().getBlockState(pos);
        String fixedKey=fullMember?machine.assemblyHeight+":"+state.getValue(CELL)+":"+front
            :"bellowsSurface:"+machine.assemblyHeight+":"+front;
        VoxelShape fixed=data.staticShapes().get(fixedKey);
        if(fixed==null || data.art()==null)return Shapes.empty();
        return poses(data,machine).compute("hit:"+fullMember+":"+machine.assemblyHeight+":"+front,(key,previous)->{
            if(previous instanceof ExactShape cached && cached.pull==pull)return cached;
            List<AABB> boxes=new ArrayList<>(fixed.toAabbs());var bellows=data.art().getAsJsonObject("bellows");
            for(JsonElement e:bellows.getAsJsonArray("rest_parts")){
                var part=e.getAsJsonObject();
                boxes.add(rotatedBox(box(part.getAsJsonArray("min"),part.getAsJsonArray("max")).move(0,0,-pull),front));
            }
            for(JsonElement e:bellows.getAsJsonArray("skin_geometry"))skinBoxes(e.getAsJsonObject(),pull,front,boxes);
            return exactUnion(boxes,pull,false);
        });
    }
    /** Preserve the context's native shape (including server temporal validation overrides). */
    static BlockHitResult clipBellowsOutline(CastingMachineEntity machine,BlockPos pos,ClipContext context){
        Level level=machine.getLevel();
        if(level==null || !level.hasChunkAt(pos))return null;
        BlockHitResult hit=context.getBlockShape(level.getBlockState(pos),level,pos).clip(context.getFrom(),context.getTo(),pos);
        if(hit==null || hit.getType()!=HitResult.Type.BLOCK || !pos.equals(hit.getBlockPos()) || hit.isInside())return null;
        Vec3 point=hit.getLocation();
        // Static per-cell solids are clipped to the cell; only the real handle protrudes.
        return point.x<pos.getX() || point.x>pos.getX()+1 || point.y<pos.getY() || point.y>pos.getY()+1
            || point.z<pos.getZ() || point.z>pos.getZ()+1?hit:null;
    }
    public static boolean bellowsHit(CastingMachineEntity machine,BlockPos pos,BlockHitResult hit,net.minecraft.world.entity.player.Player player){
        Level level=machine.getLevel();
        if(level==null || player.level()!=level || !machine.stillValid(player) || hit.getType()!=HitResult.Type.BLOCK || !pos.equals(hit.getBlockPos())
            || !level.hasChunkAt(pos) || !(level.getBlockEntity(pos) instanceof CastingModuleEntity member)
            || member.controller()!=machine || !(level.getBlockState(pos).getBlock() instanceof CastingModuleBlock block)
            || block.role!=CastingAssemblyLayout.Role.BELLOWS)return false;
        Vec3 eye=player.getEyePosition(),point=hit.getLocation(),travel=point.subtract(eye);
        double reach=player.getBlockReach();
        if(!Double.isFinite(eye.x) || !Double.isFinite(eye.y) || !Double.isFinite(eye.z)
            || !Double.isFinite(point.x) || !Double.isFinite(point.y) || !Double.isFinite(point.z)
            || !Double.isFinite(reach) || reach<=0 || travel.lengthSqr()<1e-12 || travel.lengthSqr()>reach*reach)return false;
        // Protruding surfaces belong to the module cell, which DDA must actually visit.
        Vec3 end=eye.add(travel.normalize().scale(reach));
        for(BlockPos cell:BlockPos.betweenClosed(BlockPos.containing(eye),BlockPos.containing(end)))if(!level.hasChunkAt(cell))return false;
        Direction front=machine.getBlockState().getValue(CastingMachineBlock.FACING);
        if(!is(machine))return CastingPorts.validHit(pos,hit)
            && sameHit(level.clip(new ClipContext(eye,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player)),hit)
            && CastingPorts.moduleHit(CastingAssemblyLayout.Role.BELLOWS,pos,front,hit);
        shape(level.getBlockState(pos),level,pos,true); // Prime the unchanged native per-cell static shape.
        Set<Double> pulls=new LinkedHashSet<>();pulls.add(machine.bellowsPull(0));
        if(!level.isClientSide){
            rememberBellows(machine);long now=level.getGameTime();
            Deque<MotionSample> history=ownerPoses(binding(false),machine).motions();
            synchronized(history){
                // Four ticks of published server history, plus the existing +/-2 visual clock skew.
                // Evaluate real trajectories, never a swept box or client-supplied pose.
                for(var sample:history)for(int offset:new int[]{0,-1,1,-2,2,-3,-4}){
                    long tick=now+offset;
                    if(tick>=sample.tick()-4 && tick<=sample.tick()+2)pulls.add(sample.motion().pull(tick));
                }
            }
        }
        for(double pull:pulls){
            if(!sameHit(bellowsSurface(machine,pos,front,pull,false).clip(eye,end,pos),hit))continue;
            VoxelShape candidate=bellowsSurface(machine,pos,front,pull,true);
            BlockHitResult nearest=level.clip(new ClipContext(eye,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player){
                @Override public VoxelShape getBlockShape(BlockState state,BlockGetter getter,BlockPos cell){
                    return cell.equals(pos)?candidate:super.getBlockShape(state,getter,cell);
                }
            });
            if(sameHit(nearest,hit))return true;
        }
        return false;
    }
    private static boolean sameHit(BlockHitResult actual,BlockHitResult supplied){
        return actual!=null && actual.getType()==HitResult.Type.BLOCK && actual.getBlockPos().equals(supplied.getBlockPos())
            && actual.getDirection()==supplied.getDirection() && actual.getLocation().distanceToSqr(supplied.getLocation())<=1e-8;
    }
    private static Vec3 skinPoint(JsonObject vertices,String key,boolean front,double pull){
        double[] p=vector(vertices.getAsJsonArray(key));
        double z=front?1+(p[2]-1)*(4.6-pull)/4.6:7+(p[2]-7)*(.9+pull)/.9;
        return new Vec3(p[0],p[1],z);
    }
    private static void skinBoxes(JsonObject skin,double pull,Direction yaw,List<AABB> boxes){
        boolean front=skin.get("name").getAsString().equals("bellows_skin_front");
        JsonObject vertices=skin.getAsJsonObject("vertices");
        // Thin four-sided authored ring prisms, conservatively stepped at 1/8 model unit.
        // Never use the sealed sleeve's filled outer box as a collider.
        for(int ring=0;ring<12;ring++)for(int side=0;side<4;side++){
            int next=(side+1)%4;Vec3[] a=new Vec3[4],b=new Vec3[4];
            String[] keys={"o"+ring+"_"+side,"o"+ring+"_"+next,"i"+ring+"_"+side,"i"+ring+"_"+next};
            String[] ends={"o"+(ring+1)+"_"+side,"o"+(ring+1)+"_"+next,"i"+(ring+1)+"_"+side,"i"+(ring+1)+"_"+next};
            for(int i=0;i<4;i++){a[i]=skinPoint(vertices,keys[i],front,pull);b[i]=skinPoint(vertices,ends[i],front,pull);}
            int slices=Math.max(1,(int)Math.ceil(Math.abs(b[0].z-a[0].z)/.125));
            for(int slice=0;slice<slices;slice++){
                double x=Double.POSITIVE_INFINITY,y=x,z=x,X=-x,Y=-x,Z=-x;
                for(int i=0;i<4;i++)for(double t:new double[]{(double)slice/slices,(double)(slice+1)/slices}){
                    Vec3 p=a[i].lerp(b[i],t);x=Math.min(x,p.x);y=Math.min(y,p.y);z=Math.min(z,p.z);X=Math.max(X,p.x);Y=Math.max(Y,p.y);Z=Math.max(Z,p.z);
                }
                if(x<X && y<Y && z<Z)boxes.add(rotatedBox(new AABB(x,y,z,X,Y,Z),yaw));
            }
        }
    }
    private static AABB rotatedBox(AABB b,Direction yaw){
        Vec3 a=rotate(new Vec3(b.minX,b.minY,b.minZ),yaw),c=rotate(new Vec3(b.maxX,b.maxY,b.maxZ),yaw);
        return new AABB(Math.min(a.x,c.x)/16,Math.min(a.y,c.y)/16,Math.min(a.z,c.z)/16,Math.max(a.x,c.x)/16,Math.max(a.y,c.y)/16,Math.max(a.z,c.z)/16);
    }
    public static Vec3 rotate(Vec3 p,Direction yaw){return switch(yaw){case EAST->new Vec3(16-p.z,p.y,p.x);case SOUTH->new Vec3(16-p.x,p.y,16-p.z);case WEST->new Vec3(p.z,p.y,16-p.x);default->p;};}
    public static boolean validHit(BlockState state,Level level,BlockPos pos,BlockHitResult hit){
        if(!pos.equals(hit.getBlockPos()) || hit.getType()!=HitResult.Type.BLOCK)return false;
        VoxelShape shape=shape(state,level,pos,true);return !shape.isEmpty() && shape.bounds().inflate(.0001).contains(hit.getLocation().subtract(pos.getX(),pos.getY(),pos.getZ()));
    }
    public static boolean matches(CastingMachineEntity machine,CastingAssemblyLayout.Cell cell,BlockState state,boolean forming){
        if(cell.role()==CastingAssemblyLayout.Role.OUTLET)return state.is(Blocks.DEEPSLATE_BRICKS);
        if(cell.role()==null)return state.is(CastingRegistry.CASING.get()) || forming && state.is(Blocks.DEEPSLATE_BRICKS);
        return cell.role()==CastingAssemblyLayout.Role.CONTROLLER?state.is(CastingRegistry.FURNACE.get()):state.is(CastingRegistry.MODULES.get(cell.role()).get());
    }
    public static BlockState state(CastingMachineEntity machine,CastingAssemblyLayout.Cell cell,int height){
        if(cell.role()==CastingAssemblyLayout.Role.OUTLET)return Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        Block block=cell.role()==null?CastingRegistry.CASING.get():cell.role()==CastingAssemblyLayout.Role.CONTROLLER?CastingRegistry.FURNACE.get():CastingRegistry.MODULES.get(cell.role()).get();
        Direction front=machine.getBlockState().getValue(CastingMachineBlock.FACING);
        BlockState state=block.defaultBlockState().setValue(HOLLOW,true).setValue(HEIGHT,height).setValue(CELL,index(cell.offset())).setValue(CastingProjection.ASSEMBLED,true);
        if(cell.role()==CastingAssemblyLayout.Role.CONTROLLER)return state.setValue(CastingMachineBlock.FACING,front).setValue(CastingMachineBlock.LEGACY,false);
        return state.setValue(CastingModuleBlock.ORIENTATION,front).setValue(CastingModuleBlock.FACING,CastingAssembly.facing(cell.facing(),front));
    }
    public static boolean form(CastingMachineEntity machine,ServerPlayer player){return rebuild(machine,player,InteractionHand.MAIN_HAND,machine.assemblyHeight,true);}
    public static boolean extend(CastingMachineEntity machine,ServerPlayer player,InteractionHand hand){return rebuild(machine,player,hand,machine.assemblyHeight+1,false);}
    static boolean canExtend(CastingMachineEntity machine,ServerPlayer player,InteractionHand hand){return rebuild(machine,player,hand,machine.assemblyHeight+1,false,true);}
    private record Collision(BlockPos pos,VoxelShape shape){}
    private static boolean clear(Level level,BlockPos pos,VoxelShape shape,Set<BlockPos> replaced){
        if(shape.isEmpty())return true;VoxelShape world=shape.move(pos.getX(),pos.getY(),pos.getZ());AABB bounds=world.bounds();
        for(VoxelShape entity:level.getEntityCollisions(null,bounds))if(Shapes.joinIsNotEmpty(world,entity,BooleanOp.AND))return false;
        var blocks=new BlockCollisions<Collision>(level,null,bounds,false,(p,s)->new Collision(p.immutable(),s));
        while(blocks.hasNext()){var b=blocks.next();if(!replaced.contains(b.pos()) && Shapes.joinIsNotEmpty(world,b.shape(),BooleanOp.AND))return false;}return true;
    }
    private static boolean permitted(Level level,ServerPlayer player,BlockPos p,ItemStack hand){
        return level.hasChunkAt(p) && level.isInWorldBounds(p) && player.mayBuild() && level.mayInteract(player,p) && player.mayUseItemAt(p,Direction.UP,hand);
    }
    private static boolean rebuild(CastingMachineEntity machine,ServerPlayer player,InteractionHand hand,int height,boolean forming){return rebuild(machine,player,hand,height,forming,false);}
    private static boolean rebuild(CastingMachineEntity machine,ServerPlayer player,InteractionHand hand,int height,boolean forming,boolean preview){
        Level level=machine.getLevel();ItemStack held=player.getItemInHand(hand);var next=plan(height,false);
        if(level==null || level.isClientSide || level.captureBlockSnapshots || level.restoringBlockSnapshots || transactions.get().containsKey(level) || machine.invalid || !machine.stillValid(player) || next==null || height<2 || height>4 || CastingAssembly.readiness(machine,forming)!=CastingFootprint.READY || CastingAssembly.conflict(machine,next)!=CastingFootprint.READY || !forming && (!held.is(Blocks.DEEPSLATE_BRICKS.asItem()) || !player.isCreative() && held.getCount()<9))return false;
        AABB bounds=CastingAssembly.bounds(machine,next);var border=level.getWorldBorder();
        if(bounds.minY<level.getMinBuildHeight() || bounds.maxY>level.getMaxBuildHeight() || bounds.minX<border.getMinX() || bounds.maxX>border.getMaxX() || bounds.minZ<border.getMinZ() || bounds.maxZ>border.getMaxZ())return false;
        Map<BlockPos,BlockState> desired=new LinkedHashMap<>();Map<BlockPos,CompoundTag> entities=new LinkedHashMap<>();
        Map<BlockPos,Boolean> fillerOrigins=new LinkedHashMap<>();
        for(var cell:next.cells()){
            BlockPos p=CastingAssembly.cell(machine,cell.offset());if(!permitted(level,player,p,held))return false;
            if(cell.offset().getY()>=machine.assemblyHeight && !level.getBlockState(p).isAir())return false;
            if(cell.offset().getY()<machine.assemblyHeight && level.getBlockEntity(p) instanceof CastingMachineEntity other && other!=machine)return false;
            BlockState s=state(machine,cell,height);desired.put(p,s);
            if(cell.role()==null){
                // Existing paid casings keep their origin; new level/module vacancies use the nine new bricks.
                var old=level.getBlockEntity(p);
                fillerOrigins.put(p,level.getBlockState(p).is(CastingRegistry.CASING.get()) && old instanceof CastingModuleEntity member?member.deepslateFiller:true);
            }
            if(level.getBlockEntity(p)!=null)entities.put(p,level.getBlockEntity(p).saveWithoutMetadata());
        }
        for(var e:desired.entrySet())if(!clear(level,e.getKey(),shape(e.getValue(),level,e.getKey(),false),desired.keySet()))return false;
        if(preview)return true;
        int start=level.capturedBlockSnapshots.size(),revision=machine.revision;ItemStack before=held.copy();boolean creative=player.isCreative(),accepted=false,controllerWriteStarted=false;List<BlockSnapshot> snapshots=new ArrayList<>();
        transactions.get().put(level,Set.copyOf(desired.keySet()));
        try{
            level.captureBlockSnapshots=true;
            for(var e:desired.entrySet())if(!level.getBlockState(e.getKey()).equals(e.getValue()) && !level.setBlock(e.getKey(),e.getValue(),3))return false;
            snapshots.addAll(level.capturedBlockSnapshots.subList(start,level.capturedBlockSnapshots.size()));level.captureBlockSnapshots=false;
            if(snapshots.isEmpty() || ForgeEventFactory.onMultiBlockPlace(player,List.copyOf(snapshots),Direction.UP) || machine.revision!=revision || creative!=player.isCreative() || !ItemStack.matches(before,player.getItemInHand(hand)))return false;
            if(level.getBlockEntity(machine.getBlockPos())!=machine || machine.invalid || !machine.stillValid(player) || CastingAssembly.conflict(machine,next)!=CastingFootprint.READY || bounds.minY<level.getMinBuildHeight() || bounds.maxY>level.getMaxBuildHeight() || bounds.minX<border.getMinX() || bounds.maxX>border.getMaxX() || bounds.minZ<border.getMinZ() || bounds.maxZ>border.getMaxZ())return false;
            for(var e:desired.entrySet())if(!permitted(level,player,e.getKey(),held) || !level.getBlockState(e.getKey()).equals(e.getValue()) || !clear(level,e.getKey(),shape(e.getValue(),level,e.getKey(),false),desired.keySet()))return false;
            for(var e:desired.entrySet())if(!e.getKey().equals(machine.getBlockPos()) && !e.getValue().is(Blocks.DEEPSLATE_BRICKS)){
                if(!(level.getBlockEntity(e.getKey()) instanceof CastingModuleEntity member))return false;
                if(member.getBlockState().is(CastingRegistry.CASING.get()))member.deepslateFiller=fillerOrigins.get(e.getKey());
                member.bind(machine);
            }
            if(!forming && !creative)held.shrink(9);controllerWriteStarted=true;machine.assemblyHeight=height;machine.footprintAuthorized=true;machine.footprintReason=CastingFootprint.READY;
            if(!forming)machine.changed(true);accepted=true;
            for(var snapshot:snapshots){BlockPos p=snapshot.getPos();level.sendBlockUpdated(p,snapshot.getReplacedBlock(),level.getBlockState(p),3);level.updateNeighborsAt(p,level.getBlockState(p).getBlock());}
            return true;
        }finally{
            if(snapshots.isEmpty())snapshots.addAll(level.capturedBlockSnapshots.subList(start,level.capturedBlockSnapshots.size()));
            level.captureBlockSnapshots=false;level.capturedBlockSnapshots.subList(start,level.capturedBlockSnapshots.size()).clear();
            try{
                if(!accepted){
                    level.restoringBlockSnapshots=true;
                    try{
                        for(int i=snapshots.size()-1;i>=0;i--){
                            var snapshot=snapshots.get(i);
                            if(snapshot.getPos().equals(machine.getBlockPos()))machine.withPlacementRollbackTag(snapshot.getTag(),controllerWriteStarted?null:entities.get(machine.getBlockPos()),()->snapshot.restore(true,false));
                            else snapshot.restore(true,false);
                        }
                        for(var e:entities.entrySet()){
                            BlockEntity be=level.getBlockEntity(e.getKey());
                            if(be==machine)machine.withPlacementRollbackTag(e.getValue(),controllerWriteStarted?null:entities.get(machine.getBlockPos()),()->be.load(e.getValue()));
                            else if(be!=null)be.load(e.getValue());
                        }
                    }finally{level.restoringBlockSnapshots=false;}
                }
            }finally{transactions.get().remove(level);if(transactions.get().isEmpty())transactions.remove();}
        }
    }
    public static CastingAssemblyLayout.FrontAccess frontAccess(boolean clientSide){
        var a=binding(clientSide).art();if(a==null)return null;
        var f=a.getAsJsonObject("fuel_access");List<CastingAssemblyLayout.Aperture> chain=new ArrayList<>();
        for(JsonElement e:f.getAsJsonArray("aperture_chain")){var p=e.getAsJsonObject();double[] v=vector(p.getAsJsonArray("cell"));chain.add(new CastingAssemblyLayout.Aperture(new BlockPos((int)v[0],(int)v[1],(int)v[2]),box(p.getAsJsonArray("local_min"),p.getAsJsonArray("local_max"))));}
        return new CastingAssemblyLayout.FrontAccess(new BlockPos(0,0,-1),BlockPos.ZERO,Direction.NORTH,new AABB(3,4,0,13,11,2),new AABB(4,12,0,12,20,.5),chain);
    }
    public static boolean gaugeUpperHit(CastingMachineEntity machine,BlockPos pos,BlockHitResult hit){
        if(!CastingAssembly.cell(machine,new BlockPos(0,1,-1)).equals(pos) || hit.getDirection()!=machine.getBlockState().getValue(CastingMachineBlock.FACING))return false;
        Vec3 p=CastingPorts.local(pos,machine.getBlockState().getValue(CastingMachineBlock.FACING),hit.getLocation());
        return p.x>=4 && p.x<=12 && p.y>=0 && p.y<=4 && p.z>=-.001 && p.z<=.5;
    }
    public static boolean moduleHit(CastingMachineEntity machine,CastingAssemblyLayout.Role role,BlockPos pos,BlockHitResult hit){
        Direction front=machine.getBlockState().getValue(CastingMachineBlock.FACING);
        if(!is(machine))return CastingPorts.moduleHit(role,pos,front,hit);
        var art=binding(machine.getLevel().isClientSide).art();if(art==null || role==null)return false;
        var entry=art.getAsJsonObject("front_access").getAsJsonObject(role.name().toLowerCase(Locale.ROOT));if(entry==null)return false;
        Direction normal=role==CastingAssemblyLayout.Role.FLUX?Direction.UP:front;if(hit.getDirection()!=normal)return false;
        Vec3 p=CastingPorts.local(pos,front,hit.getLocation());AABB bounds;
        if(role==CastingAssemblyLayout.Role.FLUX)bounds=new AABB(4.5,15.999,4.5,11.5,16.001,11.5);
        else {var data=entry.getAsJsonObject("local_aabb");bounds=box(data.getAsJsonArray("min"),data.getAsJsonArray("max"));if(role==CastingAssemblyLayout.Role.BELLOWS)bounds=bounds.move(0,0,-machine.bellowsPull(0));}
        return bounds.inflate(.001).contains(p);
    }
}
