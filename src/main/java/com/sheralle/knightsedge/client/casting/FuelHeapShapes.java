package com.sheralle.knightsedge.client.casting;

import com.google.gson.*;
import com.sheralle.knightsedge.casting.CastingArtDataV009;
import java.util.*;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.AABB;

/** Fuel-heap geometry, scaled across the six furnace magnitude tiers. */
final class FuelHeapShapes {
    static final String SHA="76EF593C4EDFE6A4280EBAD27BF6266E6C3A4F1CB4BE437E28E28B331649BCCD";
    private static final double CENTER_X=24,CENTER_Z=33.75;
    record Piece(AABB box,int fuel) {}
    private record Tier(String name,int minimum,int maximum,double radiusX,double radiusZ,double peak) {}
    private record RawPiece(AABB box,String fuel) {}
    private record Preset(String tier,double peak,List<RawPiece> pieces) {}
    private static final List<Tier> TIERS;
    private static final Map<String,Tier> TIER_BY_NAME;
    private static final Map<String,Preset> PRESETS;
    private static final Map<String,Integer> PRIORITIES;

    static {
        JsonObject root=CastingArtDataV009.read("fuel-heap-model.json",SHA,null);
        if(!"casting_fuel_heap_v2".equals(root.get("schema").getAsString()))throw new IllegalStateException("Fuel heap schema");
        List<Tier> tiers=new ArrayList<>();Map<String,Tier> byName=new HashMap<>();
        for(JsonElement raw:root.getAsJsonArray("magnitude_tiers")){
            JsonObject value=raw.getAsJsonObject();
            Tier tier=new Tier(value.get("name").getAsString(),value.get("min_units").getAsInt(),value.get("max_units").getAsInt(),
                value.get("rx").getAsDouble(),value.get("rz").getAsDouble(),value.get("peak_height").getAsDouble());
            if(tier.minimum()!=(tiers.isEmpty()?1:tiers.get(tiers.size()-1).maximum()+1)
                || tier.maximum()<tier.minimum() || tier.radiusX()<=0 || tier.radiusZ()<=0 || tier.peak()<=0
                || byName.put(tier.name(),tier)!=null)throw new IllegalStateException("Fuel heap tier sequence");
            tiers.add(tier);
        }
        if(tiers.size()!=6)throw new IllegalStateException("Six fuel heap tiers required");
        Map<String,Integer> priorities=new HashMap<>();
        for(var entry:root.getAsJsonObject("fuel_types").entrySet())
            if(priorities.put(entry.getKey(),entry.getValue().getAsJsonObject().get("priority").getAsInt())!=null)
                throw new IllegalStateException("Duplicate fuel heap type");
        if(priorities.size()!=8)throw new IllegalStateException("Eight fuel heap types required");
        Map<String,Preset> presets=new LinkedHashMap<>();
        for(var entry:root.getAsJsonObject("presets").entrySet()){
            JsonObject value=entry.getValue().getAsJsonObject();List<RawPiece> pieces=new ArrayList<>();
            for(JsonElement raw:value.getAsJsonArray("pieces")){
                JsonObject piece=raw.getAsJsonObject();JsonArray min=piece.getAsJsonArray("min"),max=piece.getAsJsonArray("max");
                AABB box=new AABB(min.get(0).getAsDouble(),min.get(1).getAsDouble(),min.get(2).getAsDouble(),
                    max.get(0).getAsDouble(),max.get(1).getAsDouble(),max.get(2).getAsDouble());
                String fuel=piece.get("fuel_type").getAsString();
                if(box.getXsize()<=0 || box.getYsize()<=0 || box.getZsize()<=0 || !priorities.containsKey(fuel))
                    throw new IllegalStateException("Fuel heap piece");
                pieces.add(new RawPiece(box,fuel));
            }
            Preset preset=new Preset(value.get("tier").getAsString(),value.get("peak_height").getAsDouble(),List.copyOf(pieces));
            if(!byName.containsKey(preset.tier()) || preset.pieces().isEmpty() || presets.put(entry.getKey(),preset)!=null)
                throw new IllegalStateException("Fuel heap preset");
        }
        if(presets.size()!=16)throw new IllegalStateException("Sixteen fuel heap presets required");
        TIERS=List.copyOf(tiers);TIER_BY_NAME=Map.copyOf(byName);PRESETS=Map.copyOf(presets);PRIORITIES=Map.copyOf(priorities);
    }

    static String fuelType(ItemStack stack){
        if(stack.is(Items.COAL_BLOCK))return "coal_block";
        if(stack.is(ItemTags.LOGS))return "log";
        if(stack.is(Items.COAL))return "coal";
        if(stack.is(Items.CHARCOAL))return "charcoal";
        if(stack.is(ItemTags.PLANKS))return "planks";
        if(stack.is(Items.STICK))return "stick";
        if(stack.is(Items.BLAZE_ROD))return "blaze_rod";
        return "generic_solid";
    }
    static int priority(String type){return PRIORITIES.getOrDefault(type,Integer.MAX_VALUE);}
    static int tierForUnits(double units){
        if(!Double.isFinite(units) || units<=0)throw new IllegalArgumentException("Positive finite fuel units required");
        for(int i=0;i<TIERS.size()-1;i++)if(units<=TIERS.get(i).maximum())return i;
        return TIERS.size()-1;
    }
    static double heightForUnits(double units){return forUnits(units,List.of("coal")).stream().mapToDouble(p->p.box().maxY).max().orElse(0);}
    private static double visiblePeak(int tierIndex){
        double progress=(double)tierIndex/(TIERS.size()-1);
        return 6+16.4*Math.pow(progress,1.35);
    }

    static List<Piece> forUnits(double units,List<String> fuelTypes){
        return forUnits(units,fuelTypes,null);
    }
    /** Uses the existing frozen mound tiers as universal placeholders and partitions multi-fuel sectors by unit share. */
    static List<Piece> forUnits(double units,List<String> fuelTypes,List<Double> unitWeights){
        if(fuelTypes.isEmpty())return List.of();
        int targetIndex=tierForUnits(units);Tier target=TIERS.get(targetIndex);String presetName;
        if(fuelTypes.size()==1){
            String type=PRIORITIES.containsKey(fuelTypes.get(0))?fuelTypes.get(0):"generic_solid";
            // Low-unit non-coal fuels reuse coal_<tier> mound counts so 1 stick never spawns 132 sticks.
            presetName=(type.equals("coal") || targetIndex<=2 || type.equals("generic_solid"))?"coal_"+target.name():type+"_T3_9_16u";
        }else if(unitWeights!=null && unitWeights.size()==fuelTypes.size()){
            // Keep the base tier mound geometry so arbitrary fuel counts & ratios stay balanced without remodeling.
            presetName="coal_"+target.name();
        }else presetName=fuelTypes.size()==2?"mixed_2_coal_charcoal_T3":fuelTypes.size()==3?"mixed_3_coal_charcoal_planks_T4":"mixed_4_mountain_T5";
        Preset preset=Objects.requireNonNull(PRESETS.get(presetName),"Missing fuel heap preset "+presetName);
        Tier source=TIER_BY_NAME.get(preset.tier());
        double visiblePeak=visiblePeak(targetIndex);
        double scaleX=target.radiusX()/source.radiusX(),scaleZ=target.radiusZ()/source.radiusZ(),scaleY=visiblePeak/source.peak();
        List<String> authored=preset.pieces().stream().map(RawPiece::fuel).distinct().sorted(Comparator.comparingInt(FuelHeapShapes::priority)).toList();
        double[] cumShares=null;
        if(fuelTypes.size()>1 && unitWeights!=null && unitWeights.size()==fuelTypes.size()){
            double sum=0;for(double w:unitWeights)sum+=Math.max(0.0,w);
            if(sum>0){
                cumShares=new double[fuelTypes.size()];double acc=0;
                for(int i=0;i<fuelTypes.size();i++){acc+=Math.max(0.0,unitWeights.get(i))/sum;cumShares[i]=acc;}
                cumShares[fuelTypes.size()-1]=1.0;
            }
        }
        List<Piece> result=new ArrayList<>(preset.pieces().size());
        for(RawPiece raw:preset.pieces()){
            AABB b=raw.box();AABB scaled=new AABB(CENTER_X+(b.minX-CENTER_X)*scaleX,b.minY*scaleY,CENTER_Z+(b.minZ-CENTER_Z)*scaleZ,
                CENTER_X+(b.maxX-CENTER_X)*scaleX,b.maxY*scaleY,CENTER_Z+(b.maxZ-CENTER_Z)*scaleZ);
            int fuel=0;
            if(cumShares!=null){
                double angle=Math.atan2((scaled.minZ+scaled.maxZ)*.5-CENTER_Z,(scaled.minX+scaled.maxX)*.5-CENTER_X);
                if(angle<0)angle+=Math.PI*2;
                double frac=angle/(Math.PI*2);
                for(int i=0;i<cumShares.length;i++)if(frac<=cumShares[i]){fuel=i;break;}
            }else if(fuelTypes.size()>1 && fuelTypes.size()<=authored.size())fuel=authored.indexOf(raw.fuel());
            else if(fuelTypes.size()>1){
                double angle=Math.atan2((scaled.minZ+scaled.maxZ)*.5-CENTER_Z,(scaled.minX+scaled.maxX)*.5-CENTER_X);
                if(angle<0)angle+=Math.PI*2;
                fuel=Math.min(fuelTypes.size()-1,(int)(angle/(Math.PI*2)*fuelTypes.size()));
                int selected=fuel;if(result.stream().anyMatch(p->p.fuel()!=selected && overlapWithGap(p.box(),scaled,.039)))continue;
            }
            result.add(new Piece(scaled,fuel));
        }
        return List.copyOf(result);
    }
    private static boolean overlapWithGap(AABB a,AABB b,double gap){
        return !(a.maxX<=b.minX-gap || b.maxX<=a.minX-gap || a.maxY<=b.minY-gap || b.maxY<=a.minY-gap
            || a.maxZ<=b.minZ-gap || b.maxZ<=a.minZ-gap);
    }
    private FuelHeapShapes(){}
}
