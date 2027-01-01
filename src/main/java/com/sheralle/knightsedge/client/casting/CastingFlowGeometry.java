package com.sheralle.knightsedge.client.casting;

import com.mojang.blaze3d.vertex.*;
import com.sheralle.knightsedge.casting.*;
import net.minecraft.client.renderer.*;
import net.minecraft.core.*;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** One closed ribbon, debited from the receiving owner's real balance, never extra fluid storage. */
public final class CastingFlowGeometry {
    public static final double BATCH_VOLUME = 7.79034375;
    static double batchVolume(){return CastingModularVisuals.enabled()?CastingModularVisuals.batchVolume():BATCH_VOLUME;}
    private static final double WIDTH = 1.2, RADIUS = .65;
    private record Frame(Vec3 floor, Vec3 width, Vec3 height) {}
    private record Quad(Vec3 a, Vec3 b, Vec3 c, Vec3 d) {}
    private record VisualSignature(Direction facing, boolean modularDrain, boolean poolStart, int terminalDirection,
                                   List<CastingPath.Segment> route, BlockPos table, List<Vec3> drain) {}
    private record Topology(VisualSignature signature, List<Frame> frames, boolean dynamicTerminal) {}
    private static final Map<CastingMachineEntity, Topology> TOPOLOGY_CACHE = new WeakHashMap<>();

    public static double streamMilliBuckets(CastingMachineEntity source, float partialTick) {
        CastingVisualState state = source.visual();
        if (state == null || !source.visualFlowActive() && !(state.ribbonPaused() && source.visualRibbonRetained())) return 0;
        if (state.ribbonPaused()) return Math.min(10, state.targetAmount());
        // Interpolation is confined to the latest real 20mB commit; no demo travel clock.
        return Math.min(20, state.targetAmount()) * (.5 - .25 * Math.max(0, Math.min(1, partialTick)));
    }
    public static double tableMilliBuckets(CastingMachineEntity table, float partialTick) {
        CastingVisualState state = table.visual();
        if (state == null) return 0;
        double debit = 0, balance = state.amount();
        if (state.source() != null && table.getLevel().hasChunkAt(state.source()) && table.getLevel().getBlockEntity(state.source()) instanceof CastingMachineEntity source) {
            CastingVisualState upstream = source.visual();
            if (paired(upstream,state) && upstream.commitTick() > state.commitTick()) balance = upstream.targetAmount();
            if (table.visualRibbonRetained()) debit = streamMilliBuckets(source, partialTick);
        }
        return Math.max(0, balance - debit);
    }
    public static double furnaceMilliBuckets(CastingMachineEntity source) {
        CastingVisualState state = source.visual();
        if (state == null) return 0;
        if (state.table() != null && source.getLevel().hasChunkAt(state.table()) && source.getLevel().getBlockEntity(state.table()) instanceof CastingMachineEntity table) {
            CastingVisualState downstream = table.visual();
            if (paired(state,downstream) && downstream.commitTick() > state.commitTick()) return downstream.sourceAmount();
        }
        return state.amount();
    }
    private static boolean paired(CastingVisualState source, CastingVisualState table) {
        return source != null && table != null && source.validRoute() && source.batch() != null && source.batch().equals(table.batch()) && source.owner().equals(table.source()) && source.epoch().equals(table.sourceEpoch()) && table.owner().equals(source.table());
    }
    static boolean transferAcknowledged(CastingMachineEntity source) {
        CastingVisualState state = source.visual();
        if (state == null || state.table() == null || source.getLevel() == null || !source.getLevel().hasChunkAt(state.table()) || !(source.getLevel().getBlockEntity(state.table()) instanceof CastingMachineEntity table)) return false;
        CastingVisualState downstream = table.visual();
        return paired(state,downstream) && downstream.commitTick() > state.commitTick();
    }
    private static Vec3 direction(Direction side) { return new Vec3(side.getStepX(),side.getStepY(),side.getStepZ()); }
    private static void append(List<Vec3> path, Vec3 point) { if (path.isEmpty() || path.get(path.size()-1).distanceToSqr(point) > 1e-14) path.add(point); }
    private static Vec3 offset(BlockPos owner, BlockPos cell) { return new Vec3((cell.getX()-owner.getX())*16,(cell.getY()-owner.getY())*16,(cell.getZ()-owner.getZ())*16); }
    private static Vec3 rotate(Vec3 p, Direction facing) {
        double a = Math.toRadians(CastingPorts.yaw(facing)), c = Math.cos(a), s = Math.sin(a);
        return new Vec3(8+(p.x-8)*c-(p.z-8)*s,p.y,8+(p.x-8)*s+(p.z-8)*c);
    }
    private static List<Vec3> path(CastingMachineEntity source, CastingVisualState state, Direction facing,
                                   boolean modularDrain, boolean poolStart, List<Vec3> drain, int terminalDirection) {
        List<Vec3> path = new ArrayList<>();
        if (modularDrain) {
            for (Vec3 point : drain) append(path,rotate(point,facing));
        } else {
            if (poolStart) {
                append(path,rotate(new Vec3(8,17.2,11.8),facing));
                append(path,rotate(new Vec3(8,17.2,12),facing));
            }
            append(path,rotate(new Vec3(8,17,14),facing));
            append(path,rotate(new Vec3(8,17,16),facing));
        }
        for (CastingPath.Segment segment : state.route()) {
            Vec3 delta = offset(source.getBlockPos(),segment.pos());
            Vec3 center = new Vec3(8,1,8), in = direction(segment.in()), out = direction(segment.out());
            Vec3 entry = segment.in() == Direction.UP ? new Vec3(8,16,8) : center.add(in.scale(8));
            Vec3 exit = segment.out() == Direction.DOWN ? new Vec3(8,0,8) : center.add(out.scale(8));
            append(path,entry.add(delta));
            if (segment.in() == segment.out().getOpposite()) append(path,exit.add(delta));
            else {
                append(path,center.add(in.scale(RADIUS)).add(delta));
                Vec3 pivot = center.add(in.add(out).scale(RADIUS));
                for (int i = 1; i <= 6; i++) {
                    double angle = Math.PI * i / 12;
                    append(path,pivot.subtract(out.scale(RADIUS*Math.cos(angle))).subtract(in.scale(RADIUS*Math.sin(angle))).add(delta));
                }
                append(path,exit.add(delta));
            }
        }
        Vec3 table = offset(source.getBlockPos(),state.table());
        append(path,new Vec3(8,16,8).add(table));
        double approachY = CastingModularVisuals.enabled()?14.8:13.75;
        append(path,new Vec3(8,approachY,8).add(table));
        if (terminalDirection != 0) append(path,new Vec3(8,approachY+terminalDirection,8).add(table));
        return path;
    }
    private static List<Frame> frames(List<Vec3> path) {
        List<Frame> frames = new ArrayList<>(); Vec3 lastWidth = new Vec3(-1,0,0);
        for (int i = 0; i < path.size(); i++) {
            Vec3 tangent = path.get(Math.min(path.size()-1,i+1)).subtract(path.get(Math.max(0,i-1))).normalize();
            Vec3 width = tangent.cross(new Vec3(0,1,0));
            if (width.lengthSqr() < 1e-12) width = lastWidth; else width = width.normalize();
            Vec3 height = width.cross(tangent).normalize();
            frames.add(new Frame(path.get(i),width,height)); lastWidth = width;
        }
        return List.copyOf(frames);
    }
    private static Topology topology(CastingMachineEntity source, CastingVisualState state, double contactY) {
        Direction facing = source.getBlockState().getValue(CastingMachineBlock.FACING);
        boolean modularDrain = CastingHollow.is(source) && CastingModularVisuals.enabled();
        boolean poolStart = !modularDrain && state.amount() > 0;
        List<Vec3> drain = modularDrain ? CastingModularVisuals.drain(source) : List.of();
        double approachY = CastingModularVisuals.enabled()?14.8:13.75;
        int terminalDirection = Double.compare(contactY, approachY);
        VisualSignature signature = new VisualSignature(facing,modularDrain,poolStart,terminalDirection,state.route(),state.table(),drain);
        synchronized (TOPOLOGY_CACHE) {
            Topology cached = TOPOLOGY_CACHE.get(source);
            if (cached != null && cached.signature().equals(signature)) return cached;
        }
        Topology built = new Topology(signature,frames(path(source,state,facing,modularDrain,poolStart,drain,terminalDirection)),terminalDirection != 0);
        synchronized (TOPOLOGY_CACHE) { TOPOLOGY_CACHE.put(source,built); }
        return built;
    }
    private static double ringHeight(int index, double height, double poolHeight, boolean root) {
        if (!root || index >= 3) return height;
        double floor = Math.min(height,poolHeight);
        return floor + (height-floor)*index/2;
    }
    private static Vec3 floor(Topology topology, int index, double contactY) {
        Frame frame = topology.frames().get(index);
        if (!topology.dynamicTerminal() || index != topology.frames().size()-1) return frame.floor();
        return new Vec3(frame.floor().x,contactY,frame.floor().z);
    }
    private static List<Quad> ribbon(Topology topology, double height, double poolHeight, boolean root, double contactY) {
        List<Vec3[]> rings = new ArrayList<>();
        for (int i = 0; i < topology.frames().size(); i++) {
            Frame f = topology.frames().get(i);
            double h = ringHeight(i,height,poolHeight,root);
            Vec3 base = floor(topology,i,contactY);
            Vec3 left = base.add(f.width().scale(-WIDTH/2)), right = base.add(f.width().scale(WIDTH/2)), top = f.height().scale(h);
            rings.add(new Vec3[]{left,right,right.add(top),left.add(top)});
        }
        List<Quad> faces = new ArrayList<>();
        Vec3[] first = rings.get(0), last = rings.get(rings.size()-1);
        // With width=tangent cross UP, cap winding is outward at the tail.
        faces.add(new Quad(first[0],first[1],first[2],first[3]));
        for (int i = 0; i < rings.size()-1; i++) {
            Vec3[] a = rings.get(i), b = rings.get(i+1);
            for (int j = 0; j < 4; j++) faces.add(new Quad(a[j],b[j],b[(j+1)%4],a[(j+1)%4]));
        }
        faces.add(new Quad(last[3],last[2],last[1],last[0]));
        return faces;
    }
    private static double vertexX(Topology topology, int index, int corner, double height, double poolHeight, boolean root, double contactY) {
        Frame frame = topology.frames().get(index);
        double value = frame.floor().x + frame.width().x * ((corner == 0 || corner == 3) ? -WIDTH/2 : WIDTH/2);
        if (corner >= 2) value += frame.height().x * ringHeight(index,height,poolHeight,root);
        return value;
    }
    private static double vertexY(Topology topology, int index, int corner, double height, double poolHeight, boolean root, double contactY) {
        Frame frame = topology.frames().get(index);
        double base = topology.dynamicTerminal() && index == topology.frames().size()-1 ? contactY : frame.floor().y;
        double value = base + frame.width().y * ((corner == 0 || corner == 3) ? -WIDTH/2 : WIDTH/2);
        if (corner >= 2) value += frame.height().y * ringHeight(index,height,poolHeight,root);
        return value;
    }
    private static double vertexZ(Topology topology, int index, int corner, double height, double poolHeight, boolean root, double contactY) {
        Frame frame = topology.frames().get(index);
        double value = frame.floor().z + frame.width().z * ((corner == 0 || corner == 3) ? -WIDTH/2 : WIDTH/2);
        if (corner >= 2) value += frame.height().z * ringHeight(index,height,poolHeight,root);
        return value;
    }
    private static double triangleVolume(Topology topology, int ai, int ac, int bi, int bc, int ci, int cc,
                                         double height, double poolHeight, boolean root, double contactY) {
        double ox = vertexX(topology,0,0,height,poolHeight,root,contactY);
        double oy = vertexY(topology,0,0,height,poolHeight,root,contactY);
        double oz = vertexZ(topology,0,0,height,poolHeight,root,contactY);
        double ax = vertexX(topology,ai,ac,height,poolHeight,root,contactY)-ox;
        double ay = vertexY(topology,ai,ac,height,poolHeight,root,contactY)-oy;
        double az = vertexZ(topology,ai,ac,height,poolHeight,root,contactY)-oz;
        double bx = vertexX(topology,bi,bc,height,poolHeight,root,contactY)-ox;
        double by = vertexY(topology,bi,bc,height,poolHeight,root,contactY)-oy;
        double bz = vertexZ(topology,bi,bc,height,poolHeight,root,contactY)-oz;
        double cx = vertexX(topology,ci,cc,height,poolHeight,root,contactY)-ox;
        double cy = vertexY(topology,ci,cc,height,poolHeight,root,contactY)-oy;
        double cz = vertexZ(topology,ci,cc,height,poolHeight,root,contactY)-oz;
        return (ax*(by*cz-bz*cy)+ay*(bz*cx-bx*cz)+az*(bx*cy-by*cx))/6;
    }
    private static double quadVolume(Topology topology, int ai, int ac, int bi, int bc, int ci, int cc, int di, int dc,
                                     double height, double poolHeight, boolean root, double contactY) {
        return triangleVolume(topology,ai,ac,bi,bc,ci,cc,height,poolHeight,root,contactY)
            + triangleVolume(topology,ai,ac,ci,cc,di,dc,height,poolHeight,root,contactY);
    }
    private static double ribbonVolume(Topology topology, double height, double poolHeight, boolean root, double contactY) {
        int last = topology.frames().size()-1;
        double volume = quadVolume(topology,0,0,0,1,0,2,0,3,height,poolHeight,root,contactY);
        for (int i = 0; i < last; i++) for (int corner = 0; corner < 4; corner++) {
            int next = (corner+1)%4;
            volume += quadVolume(topology,i,corner,i+1,corner,i+1,next,i,next,height,poolHeight,root,contactY);
        }
        volume += quadVolume(topology,last,3,last,2,last,1,last,0,height,poolHeight,root,contactY);
        return Math.abs(volume);
    }
    private static double ribbonHeight(Topology topology, double requested, double poolHeight, boolean root, double contactY) {
        double lo = 0, hi = 1.5;
        if (ribbonVolume(topology,hi,poolHeight,root,contactY) < requested) return Double.NaN;
        for (int i = 0; i < 40; i++) {
            double mid = (lo+hi)/2;
            if (ribbonVolume(topology,mid,poolHeight,root,contactY) < requested) lo = mid; else hi = mid;
        }
        return (lo+hi)/2;
    }
    static double ribbonVolume(List<Vec3> path, double height, double poolHeight, boolean root) {
        if (path == null || path.size() < 2) return 0;
        Topology topology = new Topology(null,frames(path),false);
        return ribbonVolume(topology,height,poolHeight,root,path.get(path.size()-1).y);
    }
    static double ribbonHeight(List<Vec3> path, double requested, double poolHeight, boolean root) {
        if (path == null || path.size() < 2) return Double.NaN;
        Topology topology = new Topology(null,frames(path),false);
        return ribbonHeight(topology,requested,poolHeight,root,path.get(path.size()-1).y);
    }
    static void render(CastingMachineEntity source, float partialTick, PoseStack pose, MultiBufferSource buffers, int overlay) {
        CastingVisualState state = source.visual(); double mb = streamMilliBuckets(source,partialTick);
        if (state == null || mb <= 0 || state.table() == null) return;
        double tableMb = state.targetAmount()-mb;
        double contactY = CastingModularVisuals.enabled()?CastingModularVisuals.contactHeight(tableMb):11.75+.525*tableMb/100;
        Topology topology = topology(source,state,contactY);
        double requested = mb * batchVolume() / 100, poolHeight = state.amount()*batchVolume()/100/(CastingHollow.is(source) && CastingModularVisuals.enabled()?CastingModularVisuals.poolArea():26.22);
        boolean root = state.amount() > 0;
        double height = ribbonHeight(topology,requested,poolHeight,root,contactY);
        if (!Double.isFinite(height)) return;
        VertexConsumer out = buffers.getBuffer(RenderType.entityTranslucent(new net.minecraft.resources.ResourceLocation("minecraft","textures/block/white_concrete.png")));
        int color = CastingRenderGeometry.palette(state.material());
        for (Quad q : ribbon(topology,height,poolHeight,root,contactY)) {
            // Non-planar bend faces are two native triangles; normals derive from matching vertices.
            triangle(out,pose,q.a(),q.b(),q.c(),color,overlay);
            triangle(out,pose,q.a(),q.c(),q.d(),color,overlay);
        }
    }
    private static void triangle(VertexConsumer out, PoseStack pose, Vec3 a, Vec3 b, Vec3 c, int color, int overlay) {
        Vec3 normal = b.subtract(a).cross(c.subtract(a));
        if (normal.lengthSqr() < 1e-20) return;
        normal = normal.normalize();
        int i = 0;
        for (Vec3 point : new Vec3[]{a,b,c,c}) {
            out.vertex(pose.last().pose(),(float)(point.x/16),(float)(point.y/16),(float)(point.z/16)).color(color>>16&255,color>>8&255,color&255,255).uv(i < 2 ? 0 : 1,i++ == 0 ? 0 : 1).overlayCoords(overlay).uv2(LightTexture.FULL_BRIGHT).normal(pose.last().normal(),(float)normal.x,(float)normal.y,(float)normal.z).endVertex();
        }
    }
    private CastingFlowGeometry() {}
}
