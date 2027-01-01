package com.sheralle.knightsedge.casting;

import java.util.*;
import java.util.function.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Revocable immutable address publications. Workers never ask a Level for chunks or block entities. */
@Mod.EventBusSubscriber(modid="knights_edge")
public final class CastingWorldContextV009 {
    private static final Map<Level,Index> LEVELS=new WeakHashMap<>();
    private static volatile Function<BlockGetter,Level> renderLevel=ignored->null;
    private static volatile Consumer<Runnable> clientExecutor;
    private static volatile BiConsumer<Level,BlockPos> presentationInvalidator=(level,pos)->{};
    private static volatile Consumer<CastingFuelEntityV009> presentationRetirement=fuel->{};
    public static void presentationListeners(BiConsumer<Level,BlockPos> listener,Consumer<CastingFuelEntityV009> retirement) {
        presentationInvalidator=Objects.requireNonNull(listener);presentationRetirement=Objects.requireNonNull(retirement);
    }
    public static void clientWorldExecutor(Consumer<Runnable> executor) { clientExecutor=Objects.requireNonNull(executor); }
    public static void renderLevelResolver(Function<BlockGetter,Level> resolver) { renderLevel=Objects.requireNonNull(resolver); }
    private static Level level(BlockGetter getter) { return getter instanceof Level level?level:renderLevel.apply(getter); }
    private static Index index(Level level,boolean create) {
        if(level==null)return null;
        synchronized(LEVELS) { return create?LEVELS.computeIfAbsent(level,ignored->new Index()):LEVELS.get(level); }
    }
    private static final class Address {
        final BlockPos pos;
        final BlockState state;
        final boolean loaded=true;
        volatile boolean active=true;
        Address(BlockPos pos,BlockState state){this.pos=pos.immutable();this.state=state;}
    }
    private record View(Map<BlockPos,Binding> cells,Map<BlockPos,Address> modules,Map<BlockPos,List<BlockPos>> neighbors,Set<Long> chunks) {
        static final View EMPTY=new View(Map.of(),Map.of(),Map.of(),Set.of());
    }
    private static final class Index {
        final Map<BlockPos,Binding> roots=new HashMap<>(),cells=new HashMap<>();
        final Map<BlockPos,CastingStructureV009.Layout> layouts=new HashMap<>();
        final Map<BlockPos,Set<BlockPos>> watches=new HashMap<>(),byRoot=new HashMap<>();
        final Map<Long,Set<BlockPos>> chunks=new HashMap<>(),moduleChunks=new HashMap<>();
        final Map<BlockPos,Address> modules=new HashMap<>();
        final Map<BlockPos,Set<BlockPos>> neighbors=new HashMap<>();
        final Set<BlockPos> reconciling=new HashSet<>();
        long generation;
        volatile View view=View.EMPTY;
        // Called under this index's lock. Only immutable metadata is copied/published.
        void publish() {
            Map<BlockPos,List<BlockPos>> adjacent=new HashMap<>();
            neighbors.forEach((pos,sources)->adjacent.put(pos,List.copyOf(sources)));
            view=new View(Map.copyOf(cells),Map.copyOf(modules),Map.copyOf(adjacent),Set.copyOf(chunks.keySet()));
        }
    }
    public static final class Binding {
        public final BlockPos owner;
        public final UUID assembly,epoch;
        public final CastingStructureV009.Layout layout;
        public final boolean tank,loaded=true;
        public final CastingLowAdapterV018.Attachment adapter;
        private final Map<BlockPos,BlockState> proof;
        private volatile boolean active=true;
        private volatile CastingFuelEntityV009.GeometryMotion motion;
        private volatile CastingValveControlV032.History valveHistory;
        Binding(BlockPos owner,UUID assembly,UUID epoch,CastingStructureV009.Layout layout,boolean tank,
                Map<BlockPos,BlockState> proof,CastingFuelEntityV009.GeometryMotion motion,CastingLowAdapterV018.Attachment adapter,long publishedTick) {
            this.owner=owner;this.assembly=assembly;this.epoch=epoch;this.layout=layout;this.tank=tank;
            this.proof=Map.copyOf(proof);this.motion=motion;this.adapter=adapter;
            this.valveHistory=new CastingValveControlV032.History(motion.valve(),publishedTick,List.of());
        }
        public boolean active(){return active && loaded;}
        public CastingFuelEntityV009.GeometryMotion motion(){return motion;}
        public Set<Integer> valveSteps(long tick){return active()?valveHistory.steps(tick):Set.of();}
        private void publishMotion(CastingFuelEntityV009.GeometryMotion next,long tick){valveHistory=valveHistory.advance(next.valve(),tick);motion=next;}
        public boolean current(CastingFuelEntityV009.GeometryMotion expected){return active() && motion==expected;}
        public CastingWallDataV009.Cell wall(BlockPos pos) {
            return CastingWallDataV009.cell(layout.height(),tank,layout.front(),layout.mirrored(),pos.subtract(owner));
        }
        public boolean matches(BlockGetter getter,BlockPos pos) {
            // Level reads trust the synchronously revoked loaded proof. A recognized render-region
            // getter has its own immutable chunk cache and may additionally validate that cached state.
            return active() && proof.containsKey(pos) && (getter instanceof Level || getter.getBlockState(pos)==proof.get(pos));
        }
    }
    public static boolean hasAny(Level level) {
        Index index=index(level,false);if(index==null)return false;
        View view=index.view;return !view.cells().isEmpty() || !view.neighbors().isEmpty();
    }
    public static Binding binding(BlockGetter getter,BlockPos pos) {
        Index index=index(level(getter),false);if(index==null)return null;
        Binding binding=index.view.cells().get(pos);
        return binding!=null && binding.matches(getter,pos)?binding:null;
    }
    /** No Level.getBlockState fallback: ordinary unindexed cells remain native. */
    public static BlockState state(BlockGetter getter,BlockPos pos) {
        Level level=level(getter);if(level==null)return null;
        if(!(getter instanceof Level))return getter.getBlockState(pos);
        Index index=index(level,false);if(index==null)return null;
        View view=index.view;Binding binding=view.cells().get(pos);
        if(binding!=null && binding.active())return binding.proof.get(pos);
        Address address=view.modules().get(pos);
        return address!=null && address.active && address.loaded?address.state:null;
    }
    /** Native game-time scalar only: no chunk, BE, future or mutable process access. */
    public static long time(BlockGetter getter) {
        Level level=level(getter);return level==null?0:level.getGameTime();
    }
    public static List<BlockPos> nearbyOutlets(BlockGetter getter,BlockPos pos) {
        Index index=index(level(getter),false);if(index==null)return List.of();
        View view=index.view;Set<BlockPos> result=new LinkedHashSet<>();
        for(BlockPos source:view.neighbors().getOrDefault(pos,List.of())) {
            Address address=view.modules().get(source);
            if(address!=null && address.active && address.loaded
                && (getter instanceof Level || getter.getBlockState(source)==address.state))result.add(source);
        }
        // Current authored gears can belong to a lower casing cell rather than the upper outlet.
        for(var direction:net.minecraft.core.Direction.Plane.HORIZONTAL){
            BlockPos source=pos.relative(direction);Binding binding=view.cells().get(source);
            if(binding!=null && binding.matches(getter,source))result.add(source);
        }
        return List.copyOf(result);
    }
    public static boolean mayHaveAssembly(Level level,net.minecraft.world.phys.Vec3 from,net.minecraft.world.phys.Vec3 to){
        Index index=index(level,false);if(index==null)return false;Set<Long> chunks=index.view.chunks();
        int x0=(net.minecraft.util.Mth.floor(Math.min(from.x,to.x))-1)>>4,x1=(net.minecraft.util.Mth.floor(Math.max(from.x,to.x))+1)>>4;
        int z0=(net.minecraft.util.Mth.floor(Math.min(from.z,to.z))-1)>>4,z1=(net.minecraft.util.Mth.floor(Math.max(from.z,to.z))+1)>>4;
        for(int x=x0;x<=x1;x++)for(int z=z0;z<=z1;z++)if(chunks.contains(ChunkPos.asLong(x,z)))return true;
        return false;
    }
    public static final class ReadToken {
        private final Binding binding;
        private final CastingFuelEntityV009.GeometryMotion motion;
        private final Address address;
        private ReadToken(Binding binding,Address address){this.binding=binding;this.motion=binding==null?null:binding.motion();this.address=address;}
        public boolean current(){return binding!=null?binding.current(motion):address!=null && address.active && address.loaded;}
    }
    public static ReadToken token(BlockGetter getter,BlockPos pos) {
        Index index=index(level(getter),false);if(index==null)return null;
        View view=index.view;Binding binding=view.cells().get(pos);
        if(binding!=null && binding.matches(getter,pos))return new ReadToken(binding,null);
        Address address=view.modules().get(pos);
        return address!=null && address.active && (getter instanceof Level || getter.getBlockState(pos)==address.state)?new ReadToken(null,address):null;
    }
    private static boolean functional(BlockState state) {
        return state.getBlock() instanceof CastingFuelBlockV009 || state.getBlock() instanceof CastingModuleBlock;
    }
    private static boolean outlet(BlockState state) {
        return state.getBlock() instanceof CastingModuleBlock block && block.role==CastingAssemblyLayout.Role.OUTLET;
    }
    private static long chunk(BlockPos pos){return ChunkPos.asLong(pos.getX()>>4,pos.getZ()>>4);}
    private static void removeAddress(Index index,BlockPos pos) {
        Address old=index.modules.remove(pos);if(old==null)return;old.active=false;
        Set<BlockPos> members=index.moduleChunks.get(chunk(pos));
        if(members!=null){members.remove(pos);if(members.isEmpty())index.moduleChunks.remove(chunk(pos));}
        if(outlet(old.state))for(var direction:net.minecraft.core.Direction.Plane.HORIZONTAL) {
            BlockPos neighbor=pos.relative(direction);Set<BlockPos> sources=index.neighbors.get(neighbor);
            if(sources!=null){sources.remove(pos);if(sources.isEmpty())index.neighbors.remove(neighbor);}
        }
        index.generation++;
    }
    private static void register(Level level,BlockPos pos,BlockState state) {
        if(!functional(state))return;Index index=index(level,true);
        synchronized(index) {
            Address old=index.modules.get(pos);if(old!=null && old.active && old.state==state)return;
            removeAddress(index,pos);Address address=new Address(pos,state);index.modules.put(address.pos,address);
            index.moduleChunks.computeIfAbsent(chunk(pos),ignored->new HashSet<>()).add(address.pos);
            if(outlet(state))for(var direction:net.minecraft.core.Direction.Plane.HORIZONTAL)
                index.neighbors.computeIfAbsent(pos.relative(direction),ignored->new HashSet<>()).add(address.pos);
            index.generation++;index.publish();
        }
    }
    private static void remove(Level level,BlockPos pos) {
        Index index=index(level,false);if(index==null)return;
        synchronized(index){if(!index.modules.containsKey(pos))return;removeAddress(index,pos);index.publish();}
    }
    private static void world(Level level,Runnable action) {
        if(level==null)return;
        if(level instanceof ServerLevel server) {
            if(server.getServer().isSameThread())action.run();else server.getServer().execute(action);
        } else {
            Consumer<Runnable> executor=clientExecutor;
            if(executor==null)throw new IllegalStateException("Casting client world executor not installed");
            executor.accept(action);
        }
    }
    private static LevelChunk loaded(Level level,BlockPos pos) {
        return level instanceof ServerLevel server?server.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)
            :level.getChunkSource().getChunk(pos.getX()>>4,pos.getZ()>>4,false);
    }
    private static final class Effects {
        final Set<BlockPos> roots=new HashSet<>(),cells=new HashSet<>();
        void add(Binding binding){roots.add(binding.owner);cells.addAll(binding.proof.keySet());}
    }
    private static void withdraw(Index index,BlockPos root,Effects effects) {
        Binding binding=index.roots.remove(root);if(binding==null)return;
        binding.active=false;
        for(BlockPos pos:binding.proof.keySet())index.cells.remove(pos,binding);
        index.generation++;effects.add(binding);
    }
    private static void notify(Level level,Effects effects) {
        if(effects.roots.isEmpty() && effects.cells.isEmpty())return;
        world(level,()->{
            for(BlockPos root:effects.roots)presentationInvalidator.accept(level,root);
            dirty(level,effects.cells);
        });
    }
    private static void dirty(Level level,Collection<BlockPos> cells) {
        for(BlockPos pos:cells) {
            LevelChunk chunk=loaded(level,pos);if(chunk==null)continue;
            level.getChunkSource().getLightEngine().checkBlock(pos);
            if(level.isClientSide){BlockState state=chunk.getBlockState(pos);level.sendBlockUpdated(pos,state,state,3);}
        }
    }
    private static Set<BlockPos> roots(Index index,BlockPos pos) {
        synchronized(index){return Set.copyOf(index.watches.getOrDefault(pos,Set.of()));}
    }
    private static void unwatch(Index index,BlockPos root) {
        Set<BlockPos> previous=index.byRoot.remove(root);if(previous==null)return;
        for(BlockPos pos:previous) {
            Set<BlockPos> owners=index.watches.get(pos);
            if(owners!=null){owners.remove(root);if(owners.isEmpty())index.watches.remove(pos);}
            Set<BlockPos> chunkRoots=index.chunks.get(chunk(pos));
            if(chunkRoots!=null){chunkRoots.remove(root);if(chunkRoots.isEmpty())index.chunks.remove(chunk(pos));}
        }
        index.generation++;
    }
    public static void publishPose(CastingFuelEntityV009 fuel) {
        Level level=fuel.getLevel();if(level==null)return;
        world(level,()->{
            if(fuel.isRemoved() || fuel.getLevel()!=level)return;
            var publication=fuel.geometryPublication();BlockPos root=fuel.getBlockPos();long now=level.getGameTime();
            Index index=index(level,false);if(index==null)return;
            synchronized(index) {
                Binding current=index.roots.get(root);
                if(current!=null && current.active() && current.assembly.equals(publication.assembly())
                    && current.epoch.equals(publication.epoch()) && !current.motion.equals(publication.motion()))current.publishMotion(publication.motion(),now);
            }
        });
    }
    public static void reconcile(CastingFuelEntityV009 fuel) {
        Level level=fuel.getLevel();if(level!=null)world(level,()->reconcileWorld(fuel,level));
    }
    private static void reconcileWorld(CastingFuelEntityV009 fuel,Level level) { reconcileWorld(fuel,level,false); }
    private static void reconcileWorld(CastingFuelEntityV009 fuel,Level level,boolean retried) {
        if(fuel.isRemoved() || fuel.getLevel()!=level || loaded(level,fuel.getBlockPos())==null)return;
        Index index=index(level,true);BlockPos root=fuel.getBlockPos().immutable();
        var layout=fuel.layout();var publication=fuel.geometryPublication();long now=level.getGameTime();
        boolean tank=fuel.tankId()!=null,ready=fuel.formed() && !fuel.transactionActive()
            && !level.captureBlockSnapshots && !level.restoringBlockSnapshots;
        if(ready)CastingLowAdapterV018.alignTerminal(level,root,layout,tank);
        Set<BlockPos> cells=new HashSet<>();for(var cell:layout.cells())cells.add(layout.at(root,cell).immutable());
        cells.addAll(CastingLowAdapterV018.watched(root,layout,tank));
        Effects retired=new Effects();
        synchronized(index) {
            Binding current=index.roots.get(root);
            if(current!=null && current.active() && current.assembly.equals(publication.assembly())
                && current.epoch.equals(publication.epoch()) && current.layout.equals(layout) && current.tank==tank && ready) {
                if(!current.motion.equals(publication.motion()))current.publishMotion(publication.motion(),now);return;
            }
            withdraw(index,root,retired);
            if(!cells.equals(index.byRoot.get(root))) {
                unwatch(index,root);index.byRoot.put(root,Set.copyOf(cells));
                for(BlockPos pos:cells) {
                    index.watches.computeIfAbsent(pos,ignored->new HashSet<>()).add(root);
                    index.chunks.computeIfAbsent(chunk(pos),ignored->new HashSet<>()).add(root);
                }
                index.generation++;
            }
            index.layouts.put(root,layout);index.publish();
        }
        notify(level,retired);if(!ready)return;
        long generation;
        synchronized(index) {
            if(!index.reconciling.add(root))return;generation=index.generation;
        }
        Binding candidate=null;
        try {
            var assessment=CastingStructureV009.inspect(level,root,layout,pos->{
                LevelChunk chunk=loaded(level,pos);if(chunk==null)return false;
                var entity=chunk.getBlockEntity(pos);
                if(pos.equals(root))return entity==fuel;
                if(entity instanceof CastingModuleEntity module)return module.fuelController()==fuel;
                return entity instanceof CastingTankEntityV009 reservoir && reservoir.projectionOwner(fuel);
            });
            if(assessment.reason()==CastingStructureV009.Reason.READY) {
                Map<BlockPos,BlockState> proof=new HashMap<>();
                for(var cell:layout.cells()){BlockPos pos=layout.at(root,cell);LevelChunk chunk=loaded(level,pos);if(chunk==null)return;proof.put(pos,chunk.getBlockState(pos));}
                var adapter=CastingLowAdapterV018.capture(root,layout,tank,pos->{LevelChunk chunk=loaded(level,pos);return chunk==null?null:chunk.getBlockState(pos);});
                if(adapter!=null){
                    List<BlockPos> adapterProof=new ArrayList<>(adapter.cells());adapterProof.add(adapter.following());
                    for(BlockPos pos:adapterProof){LevelChunk chunk=loaded(level,pos);if(chunk==null)return;proof.put(pos,chunk.getBlockState(pos));}
                }
                candidate=new Binding(root,publication.assembly(),publication.epoch(),layout,tank,proof,publication.motion(),adapter,now);
            }
        } finally {
            synchronized(index){index.reconciling.remove(root);}
        }
        if(candidate==null)return;
        Effects installed=new Effects();boolean retry;
        synchronized(index) {
            retry=index.generation!=generation;
            if(!retry) {
                if(index.roots.containsKey(root))return;
                for(BlockPos pos:candidate.proof.keySet())if(index.cells.containsKey(pos))return;
                index.roots.put(root,candidate);for(BlockPos pos:candidate.proof.keySet())index.cells.put(pos,candidate);
                index.generation++;index.publish();installed.add(candidate);
            }
        }
        // A pending native BE promotion can revoke the first validation. One bounded immediate
        // revalidation consumes that lifecycle event; there is no polling, task loop or worker wait.
        if(retry){if(!retried)reconcileWorld(fuel,level,true);return;}
        notify(level,installed);
    }
    public static void forget(CastingFuelEntityV009 fuel) {
        Level level=fuel.getLevel();Index index=index(level,false);
        if(index!=null) {
            Effects effects=new Effects();BlockPos root=fuel.getBlockPos();
            synchronized(index) {
                withdraw(index,root,effects);unwatch(index,root);index.layouts.remove(root);
                removeAddress(index,root);index.generation++;index.publish();
            }
            notify(level,effects);
        }
        if(level!=null)world(level,()->presentationRetirement.accept(fuel));
    }
    public static void invalidate(Level level,BlockPos pos) {
        Index index=index(level,false);if(index==null)return;Effects effects=new Effects();
        synchronized(index) {
            if(!index.watches.containsKey(pos))return;
            for(BlockPos root:index.watches.getOrDefault(pos,Set.of()))withdraw(index,root,effects);
            // Even an unpublished validation must be retired by native mutation.
            index.generation++;index.publish();
        }
        notify(level,effects);
    }
    public static void reconcilePlacement(Level level,BlockPos pos){
        Index index=index(level,false);if(index==null)return;Set<BlockPos> owners=roots(index,pos);
        world(level,()->{for(BlockPos root:owners){LevelChunk chunk=loaded(level,root);if(chunk!=null && chunk.getBlockEntity(root) instanceof CastingFuelEntityV009 fuel)reconcileWorld(fuel,level);}});
    }
    public static void memberChanged(Level level,BlockPos pos) {
        Index index=index(level,false);if(index==null)return;Set<BlockPos> roots=roots(index,pos);if(roots.isEmpty())return;
        invalidate(level,pos);
        if(level.isClientSide)world(level,()->{
            for(BlockPos root:roots) {
                LevelChunk chunk=loaded(level,root);
                if(chunk!=null && chunk.getBlockEntity(root) instanceof CastingFuelEntityV009 fuel)reconcileWorld(fuel,level);
            }
        });
    }
    public static void beforeStorage(LevelChunk chunk,BlockPos pos,BlockState next) {
        Level level=chunk.getLevel();world(level,()->presentationInvalidator.accept(level,pos));
        if(chunk.getBlockState(pos)!=next){remove(level,pos);invalidate(level,pos);}
    }
    public static void beforeEntity(LevelChunk chunk,net.minecraft.world.level.block.entity.BlockEntity entity) {
        beforeEntityRemoval(chunk,entity.getBlockPos());
    }
    public static void afterEntity(LevelChunk chunk,net.minecraft.world.level.block.entity.BlockEntity entity) {
        Level level=chunk.getLevel();BlockPos pos=entity.getBlockPos().immutable();
        world(level,()->{
            if(entity.isRemoved() || loaded(level,pos)!=chunk || chunk.getBlockState(pos)!=entity.getBlockState())return;
            register(level,pos,entity.getBlockState());memberChanged(level,pos);
        });
    }
    public static void beforeEntityRemoval(LevelChunk chunk,BlockPos pos) {
        Level level=chunk.getLevel();remove(level,pos);invalidate(level,pos);
        world(level,()->presentationInvalidator.accept(level,pos));
    }
    public static BlockState afterStorage(BlockState old,LevelChunk chunk,BlockPos pos,BlockState next) {
        if(old!=null && old!=next) {
            Level level=chunk.getLevel();BlockPos address=pos.immutable();
            world(level,()->{
                if(loaded(level,address)!=chunk || chunk.getBlockState(address)!=next)return;
                register(level,address,next);memberChanged(level,address);
            });
        }
        return old;
    }
    public static VoxelShape physical(VoxelShape original,BlockGetter getter,BlockPos pos) {
        VoxelShape projected=CastingWorldShapesV009.shape(getter,pos);
        return CastingWorldShapesV009.neighborValves(projected==null?original:projected,getter,pos);
    }
    public static int faceDecision(BlockState state,BlockGetter getter,BlockPos pos,net.minecraft.core.Direction face,BlockPos neighbor) {
        Binding own=binding(getter,pos),other=binding(getter,neighbor);
        if(own==null && other==null)return -1;
        BlockState adjacent=state(getter,neighbor);if(adjacent==null)return -1;
        if(state.skipRendering(adjacent,face))return 0;
        if(other==null && !adjacent.canOcclude())return 1;
        VoxelShape a=state.getFaceOcclusionShape(getter,pos,face),b=adjacent.getFaceOcclusionShape(getter,neighbor,face.getOpposite());
        return net.minecraft.world.phys.shapes.Shapes.joinIsNotEmpty(a,b,net.minecraft.world.phys.shapes.BooleanOp.ONLY_FIRST)?1:0;
    }
    public static float shadeBrightness(float original,BlockGetter getter,BlockPos pos) {
        Binding binding=binding(getter,pos);return binding!=null && binding.wall(pos)!=null?1F:original;
    }
    public static int lightBlock(int original,BlockGetter getter,BlockPos pos) {
        Binding binding=binding(getter,pos);return binding!=null && binding.wall(pos)!=null?0:original;
    }
    public static boolean sturdy(boolean original,net.minecraft.world.level.block.state.BlockBehaviour.BlockStateBase state,
            BlockGetter getter,BlockPos pos,net.minecraft.core.Direction face,net.minecraft.world.level.block.SupportType support) {
        return binding(getter,pos)==null?original:support.isSupporting((BlockState)state,getter,pos,face);
    }
    public static boolean collisionFull(boolean original,BlockGetter getter,BlockPos pos){return binding(getter,pos)==null?original:false;}
    public static void chunkInvalidating(LevelChunk chunk){retireChunk(chunk.getLevel(),chunk.getPos().toLong());}
    private static void retireChunk(Level level,long chunk) {
        Index index=index(level,false);if(index==null)return;Effects effects=new Effects();
        synchronized(index) {
            if(!index.chunks.containsKey(chunk) && !index.moduleChunks.containsKey(chunk))return;
            for(BlockPos root:List.copyOf(index.chunks.getOrDefault(chunk,Set.of())))withdraw(index,root,effects);
            for(BlockPos pos:List.copyOf(index.moduleChunks.getOrDefault(chunk,Set.of())))removeAddress(index,pos);
            index.generation++;index.publish();
        }
        notify(level,effects);
    }
    public static VoxelShape occlusion(VoxelShape original,BlockGetter getter,BlockPos pos) {
        Binding binding=binding(getter,pos);var wall=binding==null?null:binding.wall(pos);return wall==null?original:wall.occlusion();
    }
    public static VoxelShape faceOcclusion(VoxelShape original,BlockGetter getter,BlockPos pos,net.minecraft.core.Direction face) {
        Binding binding=binding(getter,pos);var wall=binding==null?null:binding.wall(pos);return wall==null?original:wall.occlusion().getFaceShape(face);
    }
    public static boolean solidRender(boolean original,BlockGetter getter,BlockPos pos) {
        Binding binding=binding(getter,pos);return binding!=null && binding.wall(pos)!=null?false:original;
    }
    @SubscribeEvent public static void unload(ChunkEvent.Unload event) {
        if(event.getLevel() instanceof Level level)retireChunk(level,event.getChunk().getPos().toLong());
    }
    @SubscribeEvent public static void load(ChunkEvent.Load event) {
        if(!(event.getLevel() instanceof Level level) || !(event.getChunk() instanceof LevelChunk chunk))return;
        world(level,()->{
            if(loaded(level,chunk.getPos().getWorldPosition())!=chunk)return;
            for(BlockPos pos:List.copyOf(chunk.getBlockEntitiesPos())) {
                BlockState state=chunk.getBlockState(pos);if(functional(state))register(level,pos,state);
            }
            if(!level.isClientSide)return;
            Index index=index(level,false);if(index==null)return;Set<BlockPos> roots;long chunkId=chunk.getPos().toLong();
            synchronized(index){roots=Set.copyOf(index.chunks.getOrDefault(chunkId,Set.of()));}
            for(BlockPos root:roots) {
                LevelChunk owner=loaded(level,root);
                if(owner!=null && owner.getBlockEntity(root) instanceof CastingFuelEntityV009 fuel)reconcileWorld(fuel,level);
            }
        });
    }
    private CastingWorldContextV009() {}
}
