package com.sheralle.knightsedge.casting;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.world.phys.Vec3;

/** Authored endpoint rotation in canonical space, BEFORE the assembly's reflected D4 transform. */
public final class CastingValvePoseV018 {
    public static boolean dynamic(JsonObject e){
        return e.has("d07_dynamic_selector") && e.get("d07_dynamic_selector").getAsString().equals("outlet_valve");
    }
    private static Vec3 vector(JsonArray a){
        if(a==null || a.size()!=3)throw new IllegalStateException("Valve drive vector");
        Vec3 v=new Vec3(a.get(0).getAsDouble(),a.get(1).getAsDouble(),a.get(2).getAsDouble());
        if(!Double.isFinite(v.x) || !Double.isFinite(v.y) || !Double.isFinite(v.z))throw new IllegalStateException("Valve drive finite");
        return v;
    }
    public static Vec3 pivot(JsonObject e){
        return vector(e.getAsJsonObject(e.has("d07_drive")?"d07_drive":"d07_valve_pose").getAsJsonArray("pivot"));
    }
    public static Vec3 normal(JsonObject e,Vec3 n){
        Vec3 axis=new Vec3(1,0,0);
        if(e.has("d07_drive")){
            var drive=e.getAsJsonObject("d07_drive");double ratio=drive.get("ratio").getAsDouble();
            axis=vector(drive.getAsJsonArray("axis")).scale(ratio);
            if(Math.abs(axis.x)+Math.abs(axis.y)+Math.abs(axis.z)!=1 || axis.lengthSqr()!=1)
                throw new IllegalStateException("Valve discrete endpoint axis/ratio");
        }
        return axis.cross(n).add(axis.scale(axis.dot(n)));
    }
    public static Vec3 point(JsonObject e,Vec3 p,boolean open){
        if(!open)return p;Vec3 pivot=pivot(e);return pivot.add(normal(e,p.subtract(pivot)));
    }
    public static Vec3 axis(JsonObject e){
        Vec3 axis=e.has("d07_drive")?vector(e.getAsJsonObject("d07_drive").getAsJsonArray("axis")).scale(e.getAsJsonObject("d07_drive").get("ratio").getAsDouble()):new Vec3(1,0,0);
        if(Math.abs(axis.x)+Math.abs(axis.y)+Math.abs(axis.z)!=1 || axis.lengthSqr()!=1)throw new IllegalStateException("Valve discrete drive axis");
        return axis;
    }
    public static Vec3 normal(JsonObject e,Vec3 n,double fraction){
        if(!Double.isFinite(fraction) || fraction< -1.0/30 || fraction>31.0/30)throw new IllegalArgumentException("Bounded valve angle");
        if(fraction==0)return n;if(fraction==1)return normal(e,n);
        Vec3 axis=axis(e);double a=fraction*Math.PI/2,c=Math.cos(a),s=Math.sin(a);
        return n.scale(c).add(axis.cross(n).scale(s)).add(axis.scale(axis.dot(n)*(1-c)));
    }
    public static Vec3 point(JsonObject e,Vec3 p,double fraction){
        if(fraction==0)return p;Vec3 pivot=pivot(e);return pivot.add(normal(e,p.subtract(pivot),fraction));
    }
    private CastingValvePoseV018(){}
}
