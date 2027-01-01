package com.sheralle.knightsedge.client.casting;

import com.google.gson.*;
import com.sheralle.knightsedge.casting.*;
import java.util.*;
import java.util.function.Function;
import net.minecraft.client.renderer.block.model.*;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.*;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.geometry.*;
import org.joml.Vector3f;

/** Fixed authored non-casing meshes, baked once per resource reload and drawn by one owner. */
public final class CastingFurnaceModelsV009 implements IUnbakedGeometry<CastingFurnaceModelsV009> {
    public static final ResourceLocation BANK=new ResourceLocation("knights_edge","block/casting/furnace_bank");
    record Key(int height,boolean tank,Direction front,boolean mirror,String group) {}
    record ValvePart(List<BakedQuad> quads,net.minecraft.world.phys.Vec3 pivot,net.minecraft.world.phys.Vec3 axis) {ValvePart{quads=List.copyOf(quads);}}
    private static volatile TextureAtlasSprite fire,lava,water,deepslate,deepslateTop;
    static TextureAtlasSprite fire(){return fire;}
    static TextureAtlasSprite lava(){return lava;}
    static TextureAtlasSprite water(){return water;}
    static TextureAtlasSprite deepslate(){return deepslate;}
    static TextureAtlasSprite deepslateTop(){return deepslateTop;}
    private final Map<String,CastingFrozenModelsV009> source;
    private final Map<String,JsonObject> drives;
    private final Map<String,CastingVacuumPoseV046.Motion> vacuum;
    record VacuumPart(String signal,List<List<BakedQuad>> poses){VacuumPart{poses=poses.stream().map(List::copyOf).toList();}}
    private CastingFurnaceModelsV009(Map<String,CastingFrozenModelsV009> source,Map<String,JsonObject> drives,Map<String,CastingVacuumPoseV046.Motion> vacuum){this.source=Map.copyOf(source);this.drives=Map.copyOf(drives);this.vacuum=Map.copyOf(vacuum);}
    public static final class Loader implements IGeometryLoader<CastingFurnaceModelsV009> {
        public CastingFurnaceModelsV009 read(JsonObject json,JsonDeserializationContext context) {
            Map<String,CastingFrozenModelsV009> source=new HashMap<>();Map<String,JsonObject> drives=new HashMap<>();
            Map<String,CastingVacuumPoseV046.Motion> vacuum=new HashMap<>();
            for(int height=2;height<=4;height++)for(boolean tank:new boolean[]{false,true}) {
                if(tank && height==2)continue;
                var layout=CastingFrozenModelsV009.Data.ROOT.getAsJsonObject("layouts").getAsJsonObject("H"+height);
                JsonArray elements=layout.getAsJsonArray(tank?"tank_elements":"assembled_elements");
                Map<String,JsonArray> groups=new HashMap<>();
                for(JsonElement raw:elements) {
                    JsonObject e=raw.getAsJsonObject().deepCopy();String name=e.get("name").getAsString();
                    if(CastingVacuumPoseV046.dynamic(e))CastingVacuumPoseV046.read(e);
                    boolean glass=name.equals("r002_quantity_pressure_window_glass_front") || name.equals("r002_quantity_pressure_window_glass_outer");
                    JsonObject faces=e.getAsJsonObject("faces");
                    for(String face:List.copyOf(faces.keySet())) {
                        var f=faces.getAsJsonObject(face);
                        if(!f.has("texture") || f.get("texture").isJsonNull() || f.get("texture").getAsInt()==0)faces.remove(face);
                    }
                    if(faces.size()==0)continue;
                    String group=glass?"glass":"fixed";
                    if(glass)for(var face:faces.entrySet())face.getValue().getAsJsonObject().addProperty("texture",CastingFrozenModelsV009.Data.ROOT.getAsJsonArray("textures").size()>11?11:9);
                    if(e.has("d07_dynamic") && e.get("d07_dynamic").getAsBoolean()) {
                        if(CastingVacuumPoseV046.dynamic(e)){
                            group="vacuum_"+e.get("uuid").getAsString();
                            if(vacuum.put(height+":"+tank+":"+group,CastingVacuumPoseV046.read(e))!=null)throw new JsonParseException("Duplicate vacuum primitive");
                        }else if(CastingValvePoseV018.dynamic(e)){group="valve_"+name;JsonObject motion=new JsonObject();for(String key:List.of("d07_drive","d07_valve_pose"))if(e.has(key))motion.add(key,e.get(key).deepCopy());drives.put(height+":"+tank+":"+group,motion);}
                        else if(name.startsWith("bellows_"))group="bellows";
                        else if(name.startsWith("r002_material_grate_")) {
                            String tail=name.substring("r002_material_grate_".length());
                            group="grate"+(tail.startsWith("cross_")?tail.substring(6):tail.substring(0,1));
                        }else throw new JsonParseException("Unknown frozen motion");
                    }
                    groups.computeIfAbsent(group,k->new JsonArray()).add(e);
                }
                for(String kind:tank?List.of("mold","cooler"):List.of("mold"))for(int slot=0;slot<CastingLowAdapterV018.cellCount(height,tank,kind);slot++){
                    var origin=CastingLowAdapterV018.elementOrigin(height,tank,kind,slot);
                    source.put(height+":"+tank+":low_"+kind+"_"+slot,CastingFrozenModelsV009.fromElements(json,CastingLowAdapterV018.elements(height,tank,kind,slot),new Vector3f((float)origin.x,(float)origin.y,(float)origin.z),context));
                }
                for(var entry:groups.entrySet())source.put(height+":"+tank+":"+entry.getKey(),
                    CastingFrozenModelsV009.fromElements(json,entry.getValue(),new Vector3f(16,0,32),context));
                // The original bank has a wheel but no manual outlet closure. Keep the frozen asset intact.
                var gate=CastingOutletGateV051.canonical(height,tank,0);
                JsonObject plate=new JsonObject();plate.addProperty("type","cube");plate.addProperty("name","manual_outlet_gate");
                JsonArray from=new JsonArray(),to=new JsonArray();
                for(double v:new double[]{gate.minX,gate.minY,gate.minZ})from.add(v);
                for(double v:new double[]{gate.maxX,gate.maxY,gate.maxZ})to.add(v);
                plate.add("from",from);plate.add("to",to);JsonObject faces=new JsonObject();
                for(String side:List.of("north","south","east","west","up","down")){
                    JsonObject face=new JsonObject();JsonArray uv=new JsonArray();for(double v:new double[]{0,0,8,8})uv.add(v);
                    face.add("uv",uv);face.addProperty("texture",3);faces.add(side,face);
                }
                plate.add("faces",faces);JsonArray gateElements=new JsonArray();gateElements.add(plate);
                source.put(height+":"+tank+":manual_gate",CastingFrozenModelsV009.fromElements(json,gateElements,new Vector3f(16,0,32),context));
            }
            JsonArray bellowsFixed=new JsonArray(),bellowsMoving=new JsonArray();
            for(JsonElement raw:CastingFrozenModelsV009.Data.ROOT.getAsJsonObject("standalone_module_enclosures").getAsJsonObject("bellows").getAsJsonArray("elements")){
                var e=raw.getAsJsonObject();boolean moving=e.has("d07_dynamic") && e.get("d07_dynamic").getAsBoolean();
                if(moving && !e.get("name").getAsString().startsWith("bellows_pull_"))throw new JsonParseException("Unknown standalone bellows motion");
                (moving?bellowsMoving:bellowsFixed).add(raw);
            }
            if(bellowsMoving.size()!=3)throw new JsonParseException("Standalone bellows moving count");
            // World chunk geometry must never retain a second, closed copy of the moving handle.
            source.put("2:false:standalone_bellows_fixed",CastingFrozenModelsV009.fromElements(json,bellowsFixed,new Vector3f(),context));
            source.put("2:false:standalone_bellows_moving",CastingFrozenModelsV009.fromElements(json,bellowsMoving,new Vector3f(),context));
            return new CastingFurnaceModelsV009(source,drives,vacuum);
        }
    }
    public void resolveParents(Function<ResourceLocation,UnbakedModel> getter,IGeometryBakingContext context) {
        source.values().forEach(model->model.resolveParents(getter,context));
    }
    public BakedModel bake(IGeometryBakingContext context,ModelBaker baker,Function<Material,TextureAtlasSprite> sprites,
            ModelState state,ItemOverrides overrides,ResourceLocation location) {
        fire=sprites.apply(new Material(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS,new ResourceLocation("minecraft","block/fire_0")));
        lava=sprites.apply(new Material(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS,new ResourceLocation("minecraft","block/lava_still")));
        water=sprites.apply(new Material(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS,new ResourceLocation("minecraft","block/water_still")));
        deepslate=sprites.apply(new Material(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS,new ResourceLocation("minecraft","block/deepslate")));
        deepslateTop=sprites.apply(new Material(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS,new ResourceLocation("minecraft","block/deepslate_top")));
        TextureAtlasSprite bellowsWalnut=sprites.apply(new Material(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS,CastingFurnaceTrimV009.WALNUT_SPRITE));
        Function<Material,TextureAtlasSprite> furnaceSprites=mat->{
            ResourceLocation tex=mat.texture();
            if(tex.getNamespace().equals("minecraft") && tex.getPath().equals("block/oak_planks"))return bellowsWalnut;
            return sprites.apply(mat);
        };
        Map<Key,List<BakedQuad>> bank=new HashMap<>();Map<Key,List<ValvePart>> valves=new HashMap<>();
        Map<Key,List<VacuumPart>> vacuumBank=new HashMap<>();BakedModel empty=null;
        for(var entry:source.entrySet()) {
            String[] parts=entry.getKey().split(":");int height=Integer.parseInt(parts[0]);boolean tank=Boolean.parseBoolean(parts[1]);
            BakedModel model=entry.getValue().bake(context,baker,furnaceSprites,state,overrides,location);empty=model;
            List<BakedQuad> quads=new ArrayList<>(model.getQuads(null,null,RandomSource.create(0)));
            for(Direction face:Direction.values())quads.addAll(model.getQuads(null,face,RandomSource.create(0)));
            for(Direction front:Direction.Plane.HORIZONTAL)for(boolean mirror:new boolean[]{false,true}) {
                var vacuumMotion=vacuum.get(entry.getKey());
                if(vacuumMotion!=null){
                    List<List<BakedQuad>> poses=new ArrayList<>();
                    for(int step=0;step<2;step++){
                        List<BakedQuad> at=new ArrayList<>();var matrix=vacuumMotion.at(step);
                        for(BakedQuad q:quads)at.add(transform(vacuumQuad(q,matrix),front,mirror));poses.add(List.copyOf(at));
                    }
                    vacuumBank.computeIfAbsent(new Key(height,tank,front,mirror,"vacuum"),ignored->new ArrayList<>())
                        .add(new VacuumPart(vacuumMotion.signal(),poses));
                    continue; // Never append a moving primitive to fixed, even in its rest pose.
                }
                List<BakedQuad> transformed=new ArrayList<>(quads.size());
                for(BakedQuad q:quads)transformed.add(transform(q,front,mirror));
                String group=drives.containsKey(entry.getKey())?"valve":parts[2];
                append(bank,new Key(height,tank,front,mirror,group),transformed);
                if(drives.containsKey(entry.getKey())) {
                    JsonObject drive=drives.get(entry.getKey());
                    var pivot=CastingWallDataV009.point(CastingValvePoseV018.pivot(drive).subtract(16,0,32).scale(1.0/16),front,mirror);
                    var axis=CastingValvePoseV018.axis(drive);
                    axis=CastingWallDataV009.point(new net.minecraft.world.phys.Vec3(.5+axis.x,axis.y,.5+axis.z),front,mirror).subtract(.5,0,.5);
                    if(mirror)axis=axis.scale(-1);
                    valves.computeIfAbsent(new Key(height,tank,front,mirror,"valve"),ignored->new ArrayList<>()).add(new ValvePart(transformed,pivot,axis));
                    List<BakedQuad> open=new ArrayList<>(quads.size());
                    for(BakedQuad q:quads)open.add(transform(openValve(q,drives.get(entry.getKey())),front,mirror));
                    append(bank,new Key(height,tank,front,mirror,"valve_open"),open);
                }
            }
        }
        for(int height=2;height<=4;height++)for(boolean tank:new boolean[]{false,true}){
            if(tank && height==2)continue;
            for(Direction front:Direction.Plane.HORIZONTAL)for(boolean mirror:new boolean[]{false,true}){
                append(bank,new Key(height,tank,front,mirror,"fixed"),CastingFurnaceTrimV009.bakeQuads(height,tank,front,mirror,sprites));
            }
        }
        if(empty==null)throw new IllegalStateException("Empty frozen furnace bank");
        Map<Key,List<ValvePart>> immutable=new HashMap<>();valves.forEach((key,parts)->immutable.put(key,List.copyOf(parts)));
        Map<Key,List<VacuumPart>> vacuumImmutable=new HashMap<>();vacuumBank.forEach((key,parts)->vacuumImmutable.put(key,List.copyOf(parts)));
        return new Bank(empty,Map.copyOf(bank),Map.copyOf(immutable),Map.copyOf(vacuumImmutable));
    }
    private static BakedQuad vacuumQuad(BakedQuad source,CastingVacuumPoseV046.Matrix matrix){
        int[] vertices=source.getVertices().clone();int stride=vertices.length/4;
        for(int i=0;i<4;i++){
            int at=i*stride;
            var canonical=new net.minecraft.world.phys.Vec3(Float.intBitsToFloat(vertices[at])*16+16,Float.intBitsToFloat(vertices[at+1])*16,Float.intBitsToFloat(vertices[at+2])*16+32);
            var p=matrix.point(canonical).subtract(16,0,32).scale(1.0/16);
            vertices[at]=Float.floatToRawIntBits((float)p.x);vertices[at+1]=Float.floatToRawIntBits((float)p.y);vertices[at+2]=Float.floatToRawIntBits((float)p.z);
            int packed=vertices[at+7];var n=matrix.normal(new net.minecraft.world.phys.Vec3((byte)packed,(byte)(packed>>8),(byte)(packed>>16)));
            vertices[at+7]=((int)Math.round(n.x)&255)|(((int)Math.round(n.y)&255)<<8)|(((int)Math.round(n.z)&255)<<16);
        }
        var d=source.getDirection();var normal=matrix.normal(new net.minecraft.world.phys.Vec3(d.getStepX(),d.getStepY(),d.getStepZ()));
        return new BakedQuad(vertices,source.getTintIndex(),Direction.getNearest(normal.x,normal.y,normal.z),source.getSprite(),source.isShade(),source.hasAmbientOcclusion());
    }
    private static void append(Map<Key,List<BakedQuad>> bank,Key key,List<BakedQuad> quads){
        List<BakedQuad> merged=new ArrayList<>(bank.getOrDefault(key,List.of()));merged.addAll(quads);bank.put(key,List.copyOf(merged));
    }
    private static BakedQuad openValve(BakedQuad source,JsonObject drive) {
        int[] v=source.getVertices().clone();int stride=v.length/4;
        var pivot=CastingValvePoseV018.pivot(drive).subtract(16,0,32).scale(1.0/16);
        for(int i=0;i<4;i++) {
            int at=i*stride;
            var p=new net.minecraft.world.phys.Vec3(Float.intBitsToFloat(v[at]),Float.intBitsToFloat(v[at+1]),Float.intBitsToFloat(v[at+2]));
            var rotated=pivot.add(CastingValvePoseV018.normal(drive,p.subtract(pivot)));
            v[at]=Float.floatToRawIntBits((float)rotated.x);v[at+1]=Float.floatToRawIntBits((float)rotated.y);v[at+2]=Float.floatToRawIntBits((float)rotated.z);
            int n=v[at+7];var normal=CastingValvePoseV018.normal(drive,new net.minecraft.world.phys.Vec3((byte)n,(byte)(n>>8),(byte)(n>>16)));
            v[at+7]=((int)Math.round(normal.x)&255)|(((int)Math.round(normal.y)&255)<<8)|(((int)Math.round(normal.z)&255)<<16);
        }
        Direction d=source.getDirection();
        var normal=CastingValvePoseV018.normal(drive,new net.minecraft.world.phys.Vec3(d.getStepX(),d.getStepY(),d.getStepZ()));
        return new BakedQuad(v,source.getTintIndex(),Direction.getNearest(normal.x,normal.y,normal.z),source.getSprite(),source.isShade(),source.hasAmbientOcclusion());
    }
    static BakedQuad transform(BakedQuad source,Direction front,boolean mirror) {
        int[] old=source.getVertices(),v=old.clone();int stride=old.length/4;
        for(int i=0;i<4;i++) {
            int at=(mirror?3-i:i)*stride,to=i*stride;System.arraycopy(old,at,v,to,stride);
            var p=CastingWallDataV009.point(new net.minecraft.world.phys.Vec3(Float.intBitsToFloat(old[at]),Float.intBitsToFloat(old[at+1]),Float.intBitsToFloat(old[at+2])),front,mirror);
            v[to]=Float.floatToRawIntBits((float)p.x);v[to+1]=Float.floatToRawIntBits((float)p.y);v[to+2]=Float.floatToRawIntBits((float)p.z);
            int packed=old[at+7];double x=(byte)packed/127.0,y=(byte)(packed>>8)/127.0,z=(byte)(packed>>16)/127.0;
            var n=CastingWallDataV009.point(new net.minecraft.world.phys.Vec3(.5+x,y,.5+z),front,mirror).subtract(.5,0,.5);
            v[to+7]=((int)Math.round(n.x*127)&255)|(((int)Math.round(n.y*127)&255)<<8)|(((int)Math.round(n.z*127)&255)<<16);
        }
        return new BakedQuad(v,source.getTintIndex(),CastingStructureV009.transform(source.getDirection(),front,mirror),source.getSprite(),source.isShade(),source.hasAmbientOcclusion());
    }
    static final class Bank extends BakedModelWrapper<BakedModel> {
        final Map<Key,List<BakedQuad>> groups;
        final Map<Key,List<ValvePart>> valves;
        final Map<Key,List<VacuumPart>> vacuum;
        Bank(BakedModel original,Map<Key,List<BakedQuad>> groups,Map<Key,List<ValvePart>> valves,Map<Key,List<VacuumPart>> vacuum){super(original);this.groups=groups;this.valves=valves;this.vacuum=vacuum;}
        List<VacuumPart> vacuum(int height,boolean tank,Direction front,boolean mirror){return vacuum.getOrDefault(new Key(height,tank,front,mirror,"vacuum"),List.of());}
        List<BakedQuad> standaloneBellows(Direction front,boolean moving){return group(2,false,front,false,"standalone_bellows_"+(moving?"moving":"fixed"));}
        List<ValvePart> valves(int height,boolean tank,Direction front,boolean mirror){return valves.getOrDefault(new Key(height,tank,front,mirror,"valve"),List.of());}
        List<BakedQuad> group(int height,boolean tank,Direction front,boolean mirror,String group){return groups.getOrDefault(new Key(height,tank,front,mirror,group),List.of());}
    }
}
