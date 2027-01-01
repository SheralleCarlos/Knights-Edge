package com.sheralle.knightsedge.casting;

import com.google.gson.*;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.*;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.io.*;
import java.util.*;

/** Fail-closed, immutable MAIN-bound layout. No candidate coordinates are inferred. */
@Mod.EventBusSubscriber(modid="knights_edge")
public final class CastingAssemblyLayout extends SimplePreparableReloadListener<CastingAssemblyLayout.Binding> {
    public enum Role { CONTROLLER, MATERIAL, FLUX, OUTLET, BELLOWS, GAUGE }
    public record Cell(BlockPos offset, Role role, Direction facing) {}
    public record Plan(int height, int minX, int minZ, List<Cell> cells, BlockPos outlet) {
        public Plan { cells=List.copyOf(cells); outlet=outlet.immutable(); }
    }
    public record Aperture(BlockPos cell,AABB bounds) {}
    public record FrontAccess(BlockPos module,BlockPos target,Direction face,AABB fuel,AABB gauge,List<Aperture> chain) {
        public FrontAccess { module=module.immutable();target=target.immutable();chain=List.copyOf(chain); }
    }
    public record Binding(Map<Integer,Plan> plans,FrontAccess access) { public Binding { plans=Map.copyOf(plans); } }
    private static volatile Binding layouts = new Binding(Map.of(),null), clientLayouts = new Binding(Map.of(),null);
    private final boolean client;
    public CastingAssemblyLayout(){this(false);}
    public CastingAssemblyLayout(boolean client){this.client=client;}
    public static Plan plan(int height) { return layouts.plans().get(height); }
    public static Plan plan(int height,boolean client) { return (client?clientLayouts:layouts).plans().get(height); }
    public static FrontAccess frontAccess(boolean client) { return (client?clientLayouts:layouts).access(); }
    @SubscribeEvent public static void register(AddReloadListenerEvent event) { event.addListener(new CastingAssemblyLayout()); }
    protected Binding prepare(ResourceManager resources, ProfilerFiller profiler) {
        ResourceLocation key = new ResourceLocation("knights_edge","casting/multiblock-layout.json");
        var resource = resources.getResource(key);
        if (resource.isEmpty()) return new Binding(Map.of(),null);
        try (Reader reader=resource.get().openAsReader()) {
            JsonObject root=JsonParser.parseReader(reader).getAsJsonObject();
            if (!root.get("schema").getAsString().equals("casting_multiblock_runtime_v1") || !root.get("approved").getAsBoolean()) throw new JsonParseException("Unapproved casting layout");
            Map<Integer,Plan> result=new HashMap<>();
            for (JsonElement element : root.getAsJsonArray("heights")) {
                JsonObject entry=element.getAsJsonObject(); int height=integer(entry.get("height")), minX=integer(entry.get("min_x")), minZ=integer(entry.get("min_z"));
                if (height < 2 || height > 4 || minX > 0 || minX < -2 || minZ > 0 || minZ < -2 || result.containsKey(height)) throw new JsonParseException("Invalid casting bounds");
                List<Cell> cells=new ArrayList<>(); Set<BlockPos> seen=new HashSet<>(); EnumSet<Role> roles=EnumSet.noneOf(Role.class); BlockPos outlet=null;
                for (JsonElement value : entry.getAsJsonArray("cells")) {
                    JsonObject cell=value.getAsJsonObject(); BlockPos offset=offset(cell.getAsJsonArray("offset"));
                    Role role=cell.has("role") ? Role.valueOf(cell.get("role").getAsString()) : null;
                    Direction facing=role == null ? Direction.NORTH : Direction.byName(cell.get("facing").getAsString());
                    if (facing == null || (role==Role.FLUX?facing!=Direction.UP:!facing.getAxis().isHorizontal()) || !seen.add(offset) || offset.getX()<minX || offset.getX()>minX+2 || offset.getZ()<minZ || offset.getZ()>minZ+2 || offset.getY()<0 || offset.getY()>=height || role!=null && !roles.add(role) || role==Role.CONTROLLER && !offset.equals(BlockPos.ZERO)) throw new JsonParseException("Invalid casting module cell");
                    if (role==Role.OUTLET) outlet=offset;
                    cells.add(new Cell(offset,role,facing));
                }
                if (cells.size()!=9*height || roles.size()!=6 || outlet==null) throw new JsonParseException("Incomplete casting six-module layout");
                result.put(height,new Plan(height,minX,minZ,cells,outlet));
            }
            if (result.size()!=3) throw new JsonParseException("All heights2/3/4 required");
            JsonObject storage=root.getAsJsonObject("fuel_storage");
            if(storage==null || !storage.get("increased_capacity_required").getAsBoolean())throw new JsonParseException("Fuel storage contract missing");
            for(int height=2;height<=4;height++)if(integer(storage.getAsJsonObject("capacity_portions_by_height").get("H"+height))!=height*8 || integer(storage.getAsJsonObject("additional_queued_portions_by_height").get("H"+height))!=(height-2)*8)throw new JsonParseException("Fuel capacity must match height * 8 portions");
            for (int height=2;height<4;height++) {
                Plan a=result.get(height),b=result.get(height+1);
                if (a.minX()!=b.minX() || a.minZ()!=b.minZ()) throw new JsonParseException("Cannot expand casting horizontal footprint");
                for (Cell old:a.cells()) if (old.role()!=null) {
                    Cell moved=b.cells().stream().filter(c->c.role()==old.role()).findFirst().orElseThrow();
                    if (old.role()==Role.CONTROLLER && !old.equals(moved) || old.role()!=Role.CONTROLLER && !old.equals(moved) && (old.offset().getY()!=height-1 || moved.offset().getY()!=height || old.offset().getX()!=moved.offset().getX() || old.offset().getZ()!=moved.offset().getZ() || old.facing()!=moved.facing())) throw new JsonParseException("Module migration must retain cell/facing or move top module up exactly one");
                }
            }
            return new Binding(result,access(root,result));
        } catch (IOException | IllegalArgumentException | NullPointerException exception) { throw new JsonParseException("Invalid casting multiblock layout",exception); }
    }
    private static int integer(JsonElement value) {
        if (value==null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) throw new JsonParseException("Integral casting coordinate required");
        try { return value.getAsBigDecimal().intValueExact(); } catch (ArithmeticException exception) { throw new JsonParseException("Invalid casting coordinate",exception); }
    }
    private static BlockPos offset(JsonArray array) { if(array==null || array.size()!=3)throw new JsonParseException("Invalid casting offset");return new BlockPos(integer(array.get(0)),integer(array.get(1)),integer(array.get(2))); }
    private static double number(JsonElement value) {
        if(value==null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber())throw new JsonParseException("Numeric access coordinate required");
        double n=value.getAsDouble();if(!Double.isFinite(n))throw new JsonParseException("Nonfinite access coordinate");return n;
    }
    private static Vec3 point(JsonArray a) {
        if(a==null || a.size()!=3)throw new JsonParseException("Invalid access point");
        return new Vec3(number(a.get(0)),number(a.get(1)),number(a.get(2)));
    }
    private static AABB box(JsonArray min,JsonArray max) {
        return box(point(min),point(max));
    }
    private static AABB box(Vec3 a,Vec3 b) {
        if(a.x<0 || a.y<0 || a.z<0 || b.x>16 || b.y>16 || b.z>16 || a.x>=b.x || a.y>=b.y || a.z>=b.z)throw new JsonParseException("Invalid cell-local access box");
        return new AABB(a,b);
    }
    private static FrontAccess access(JsonObject root,Map<Integer,Plan> plans) {
        JsonObject entry=root.getAsJsonObject("fuel_front_access");
        if(entry==null || !entry.get("module").getAsString().equals("gauge") || !entry.get("face").getAsString().equals("north"))throw new JsonParseException("Required native front gauge access missing");
        BlockPos module=offset(entry.getAsJsonArray("cell")),target=offset(entry.getAsJsonArray("target_controller_cell")),adjacent=offset(entry.getAsJsonArray("adjacent_offset_cells"));
        if(!target.equals(BlockPos.ZERO) || !adjacent.equals(Direction.SOUTH.getNormal()) || !module.offset(adjacent).equals(target))throw new JsonParseException("Fuel access must address the adjacent required controller");
        for(Plan plan:plans.values())if(plan.cells().stream().noneMatch(c->c.role()==Role.GAUGE && c.offset().equals(module) && c.facing()==Direction.NORTH))throw new JsonParseException("Fuel access does not match the required gauge");
        JsonObject hit=entry.getAsJsonObject("hitbox_local"),dial=root.getAsJsonObject("gauge").getAsJsonObject("read_hitbox_controller_model");
        Vec3 origin=new Vec3(module.getX()*16,module.getY()*16,module.getZ()*16);
        AABB fuel=box(hit.getAsJsonArray("min"),hit.getAsJsonArray("max")),gauge=box(point(dial.getAsJsonArray("min")).subtract(origin),point(dial.getAsJsonArray("max")).subtract(origin));
        if(fuel.minZ!=0 || fuel.maxY>=gauge.minY)throw new JsonParseException("Fuel and upper gauge access overlap");
        for(String required:List.of("requires_owner_binding","requires_complete_structure","requires_actual_north_face_hit","no_unbound_neighbor_fallback","reject_missing_controller_or_obstructed_aperture"))if(!entry.has(required) || !entry.get(required).getAsBoolean())throw new JsonParseException("Unsafe native fuel access policy");
        JsonArray raw=entry.getAsJsonArray("aperture_chain");if(raw==null || raw.size()!=2)throw new JsonParseException("Fuel access requires the exact two-cell open chain");
        List<Aperture> chain=new ArrayList<>();
        for(int i=0;i<raw.size();i++){
            JsonObject aperture=raw.get(i).getAsJsonObject();BlockPos cell=offset(aperture.getAsJsonArray("cell"));
            AABB bounds=box(aperture.getAsJsonArray("local_min"),aperture.getAsJsonArray("local_max"));
            if(!cell.equals(i==0?module:target) || bounds.minZ!=0 || i==0 && bounds.maxZ!=16 || bounds.minX>fuel.minX || bounds.maxX<fuel.maxX || bounds.minY>fuel.minY || bounds.maxY<fuel.maxY)throw new JsonParseException("Fuel mouth chain is obstructed or detached");
            chain.add(new Aperture(cell,bounds));
        }
        return new FrontAccess(module,target,Direction.NORTH,fuel,gauge,chain);
    }
    protected void apply(Binding result,ResourceManager resources,ProfilerFiller profiler) { if(client)clientLayouts=result;else layouts=result; }
}
