package com.sheralle.knightsedge.client.casting;

import com.mojang.blaze3d.vertex.*;
import com.sheralle.knightsedge.casting.*;
import java.util.*;
import net.minecraft.client.renderer.*;
import net.minecraft.world.phys.Vec3;

/** Closed, connected finite ribbon. Solve the actual triangulated volume once per route/allocation change. */
final class CastingStreamMeshV009 {
    private record Face(Vec3 a,Vec3 b,Vec3 c,Vec3 d,Vec3 normal,float u0,float v0,float u1,float v1) {}
    private record Cached(CastingPresentationV009.Route route,List<Face> faces) {}
    private static final Map<CastingFuelEntityV009,Map<Boolean,Cached>> CACHE=new WeakHashMap<>();
    static void draw(CastingFuelEntityV009 owner,CastingPresentationV009.Route route,PoseStack pose,MultiBufferSource buffers,int light,int overlay) {
        Cached previous=cached(owner,route);
        var out=CastingMoltenFluidV046.buffer(buffers);
        int color=moltenColor(CastingRenderGeometry.palette(CastingVisualState.material(route.content())));
        for(Face face:previous.faces())CastingMoltenFluidV046.quad(out,pose.last(),color,1.0F,LightTexture.FULL_BRIGHT,overlay,
            (float)face.normal().x,(float)face.normal().y,(float)face.normal().z,
            face.a().scale(16),face.b().scale(16),face.c().scale(16),face.d().scale(16),
            face.u0(),face.v0(),face.u1(),face.v1());
    }
    static int moltenColor(int base){
        double heat=.78;
        int red=(int)((base>>16&255)*(1-heat)+255*heat);
        int green=(int)((base>>8&255)*(1-heat)+85*heat);
        int blue=(int)((base&255)*(1-heat)+18*heat);
        return red<<16|green<<8|blue;
    }
    static boolean available(CastingFuelEntityV009 owner,CastingPresentationV009.Route route){return route.amount()>0 && !cached(owner,route).faces().isEmpty();}
    private static Cached cached(CastingFuelEntityV009 owner,CastingPresentationV009.Route route) {
        boolean internal=route.target().equals(owner.tankAnchor());Map<Boolean,Cached> cache=CACHE.computeIfAbsent(owner,k->new HashMap<>());
        Cached previous=cache.get(internal);
        if(previous==null || !previous.route().equals(route)){previous=new Cached(route,build(owner,route));cache.put(internal,previous);}
        return previous;
    }
    private static List<Face> build(CastingFuelEntityV009 owner,CastingPresentationV009.Route route) {
        List<Vec3> points=new ArrayList<>();
        for(Vec3 world:route.points()){
            Vec3 p=world.subtract(owner.getBlockPos().getX(),owner.getBlockPos().getY(),owner.getBlockPos().getZ());
            if(points.isEmpty() || points.get(points.size()-1).distanceToSqr(p)>1e-16)points.add(p);
        }
        if(points.size()<2 || points.size()>80)return List.of();
        List<Vec3> widths=new ArrayList<>(),ups=new ArrayList<>();
        for(int i=0;i<points.size();i++) {
            Vec3 tangent=points.get(Math.min(i+1,points.size()-1)).subtract(points.get(Math.max(0,i-1))).normalize();
            Vec3 width=new Vec3(-tangent.z,0,tangent.x);
            if(width.lengthSqr()<1e-12)width=i==0?new Vec3(1,0,0):widths.get(i-1);
            width=width.normalize();if(i>0 && width.dot(widths.get(i-1))<0)width=width.scale(-1);
            Vec3 up=width.cross(tangent).normalize();if(up.y<0){width=width.scale(-1);up=up.scale(-1);}
            widths.add(width);ups.add(up);
        }
        double wanted=route.amount()*CastingArtDataV009.data().unitsPerMB()/4096,low=0,high=4.0/16;
        List<Face> result=List.of();
        for(int n=0;n<40;n++) {
            double height=(low+high)/2;result=faces(points,widths,ups,height);
            if(volume(result)<wanted)low=height;else high=height;
        }
        double calibrated=(low+high)/2;
        result=faces(points,widths,ups,calibrated);
        if(Math.abs(volume(result)-wanted)>Math.max(1e-11,wanted*1e-6)) {
            com.mojang.logging.LogUtils.getLogger().warn("Casting readonly stream calibration unavailable; retain complete pool display at {}",owner.getBlockPos());return List.of();
        }
        return faces(points,widths,ups,Math.min(0.95/16,Math.max(calibrated,0.72/16)));
    }
    private static List<Face> faces(List<Vec3> points,List<Vec3> widths,List<Vec3> ups,double height) {
        List<Vec3[]> rings=new ArrayList<>();
        float[] arc=new float[points.size()];
        for(int i=0;i<points.size();i++){
            if(i>0)arc[i]=arc[i-1]+(float)points.get(i).distanceTo(points.get(i-1));
            // Keep width strictly inside the 2px copper spout bore & mold opening; lift off floor only on horizontal runs.
            Vec3 w=widths.get(i).scale(0.55/16),h=ups.get(i).scale(height/2),p=points.get(i).add(h.scale(Math.max(0.0,ups.get(i).y)));
            rings.add(new Vec3[]{p.subtract(w).subtract(h),p.add(w).subtract(h),p.add(w).add(h),p.subtract(w).add(h)});
        }
        List<Face> result=new ArrayList<>();
        Vec3[] first=rings.get(0),last=rings.get(rings.size()-1);
        result.add(face(first[3],first[2],first[1],first[0],0F,0F,0.35F,0.35F));
        for(int i=1;i<rings.size();i++)for(int side=0;side<4;side++){
            int next=(side+1)%4;Vec3[] a=rings.get(i-1),b=rings.get(i);
            float u0=side*0.25F,u1=u0+0.25F;
            result.add(face(a[side],a[next],b[next],b[side],u0,arc[i-1],u1,arc[i]));
        }
        result.add(face(last[0],last[1],last[2],last[3],0F,arc[points.size()-1],0.35F,arc[points.size()-1]+0.35F));
        return result.stream().filter(face->face.normal().lengthSqr()>.5).toList();
    }
    private static Face face(Vec3 a,Vec3 b,Vec3 c,Vec3 d,float u0,float v0,float u1,float v1){
        Vec3 n=d.subtract(a).cross(c.subtract(a));double squared=n.lengthSqr();
        return new Face(a,d,c,b,squared>1e-30?n.scale(1/Math.sqrt(squared)):Vec3.ZERO,u0,v0,u1,v1);
    }
    private static double volume(List<Face> faces) {
        double sum=0;for(Face f:faces)sum+=f.a().dot(f.b().cross(f.c()))/6+f.a().dot(f.c().cross(f.d()))/6;
        return Math.abs(sum);
    }
    private CastingStreamMeshV009(){}
}
