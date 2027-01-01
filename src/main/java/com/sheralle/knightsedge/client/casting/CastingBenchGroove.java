package com.sheralle.knightsedge.client.casting;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.model.data.ModelData;

import java.util.*;

final class CastingBenchGroove {
    private record Point(float x, float z) {}
    private record Edge(Point a, Point b) {
        boolean crosses(float z) { return z > Math.min(a.z,b.z) && z < Math.max(a.z,b.z); }
        float xAt(float z) { return a.x + (z-a.z)*(b.x-a.x)/(b.z-a.z); }
    }
    private record Vertex(float x, float y, float z, float u, float v) {}
    private record Face(Vertex a, Vertex b, Vertex c, Vertex d, float nx, float ny, float nz, float shade) {}
    private record Top(float west, float east, float north, float south, float y, float[] u, float[] v) {
        Vertex at(Point p, float height) {
            float s=(p.x-west)/(east-west), t=(p.z-north)/(south-north);
            return new Vertex(p.x,height,p.z,uv(u,s,t),uv(v,s,t));
        }
        private static float uv(float[] values,float s,float t) {
            return (values[0]*(1-s)+values[1]*s)*(1-t)+(values[2]*(1-s)+values[3]*s)*t;
        }
    }
    private final List<BakedQuad> shell;
    private final List<Face> faces;

    private CastingBenchGroove(List<BakedQuad> shell,List<Face> faces) {
        this.shell=List.copyOf(shell); this.faces=List.copyOf(faces);
    }

    static CastingBenchGroove carve(BakedModel model,ItemStack material,int[] outline) {
        if(model.isCustomRenderer() || outline.length<6 || outline.length>64 || outline.length%2!=0)return null;
        List<BakedQuad> shell=new ArrayList<>();
        BakedQuad lid=null;
        for(BakedModel pass:model.getRenderPasses(material,false))for(int side=-1;side<6;side++) {
            Direction direction=side<0?null:Direction.from3DDataValue(side);
            for(BakedQuad quad:pass.getQuads(null,direction,RandomSource.create(42),ModelData.EMPTY,null)) {
                if(quad.getDirection()==Direction.UP) {
                    if(lid!=null || quad.isTinted())return null;
                    lid=quad;
                } else shell.add(quad);
                if(shell.size()>128)return null;
            }
        }
        if(lid==null)return null;
        Top top=top(lid);
        if(top==null)return null;
        float bottom=Float.POSITIVE_INFINITY;
        for(BakedQuad quad:shell)for(int i=0;i<4;i++)bottom=Math.min(bottom,coord(quad.getVertices(),i,1));
        if(!Float.isFinite(bottom) || bottom>=top.y)return null;
        float floor=top.y-(top.y-bottom)*.58F;
        List<Point> ring=new ArrayList<>();
        for(int i=0;i<outline.length;i+=2) {
            if(outline[i]<0 || outline[i]>32 || outline[i+1]<0 || outline[i+1]>32)return null;
            float x=outline[i]/32F, z=1-outline[i+1]/32F;
            Point point=new Point(top.west+x*(top.east-top.west),top.north+z*(top.south-top.north));
            if(ring.isEmpty() || !ring.get(ring.size()-1).equals(point))ring.add(point);
        }
        if(ring.get(0).equals(ring.get(ring.size()-1)))ring.remove(ring.size()-1);
        if(ring.size()<3)return null;
        float area=0;
        List<Edge> edges=new ArrayList<>();
        var cuts=new TreeSet<Float>(List.of(top.north,top.south));
        for(int i=0;i<ring.size();i++) {
            Point a=ring.get(i), b=ring.get((i+1)%ring.size());
            area+=a.x*b.z-b.x*a.z;
            cuts.add(a.z);
            edges.add(new Edge(a,b));
        }
        if(area==0)return null;
        List<Face> faces=new ArrayList<>();
        List<Float> rows=new ArrayList<>(cuts);
        // Between outline vertices each boundary is linear, so strips keep the exact recipe edges and top UVs.
        for(int i=1;i<rows.size();i++) {
            float z0=rows.get(i-1),z1=rows.get(i),mid=(z0+z1)*.5F;
            var span=edges.stream().filter(edge->edge.crosses(mid)).sorted(Comparator.comparingDouble(edge->edge.xAt(mid))).toList();
            if(span.size()%2!=0)return null;
            float left0=top.west,left1=top.west;
            for(int j=0;j<span.size();j++) {
                Edge edge=span.get(j);
                float right0=edge.xAt(z0),right1=edge.xAt(z1);
                boolean inside=j%2!=0;
                horizontal(faces,top,z0,z1,left0,left1,right0,right1,inside?floor:top.y,inside?.76F:1);
                left0=right0;left1=right1;
            }
            horizontal(faces,top,z0,z1,left0,left1,top.east,top.east,top.y,1);
        }
        for(Edge edge:edges) {
            Point a=area>0?edge.a:edge.b,b=area>0?edge.b:edge.a;
            float dx=b.x-a.x,dz=b.z-a.z,len=(float)Math.hypot(dx,dz);
            if(len==0)continue;
            var va=top.at(a,top.y);var vb=top.at(b,top.y);
            float nx=-dz/len,nz=dx/len;
            float inset=(top.y-floor)*.125F;
            var fa=top.at(new Point(a.x+nx*inset,a.z+nz*inset),floor);
            var fb=top.at(new Point(b.x+nx*inset,b.z+nz*inset),floor);
            faces.add(new Face(va,new Vertex(a.x,floor,a.z,fa.u,fa.v),new Vertex(b.x,floor,b.z,fb.u,fb.v),vb,nx,0,nz,.62F));
        }
        return new CastingBenchGroove(shell,faces);
    }

    private static void horizontal(List<Face> faces,Top top,float z0,float z1,float left0,float left1,float right0,float right1,float y,float shade) {
        if(right0-left0+right1-left1<=1e-6F)return;
        faces.add(new Face(top.at(new Point(left0,z0),y),top.at(new Point(left1,z1),y),
            top.at(new Point(right1,z1),y),top.at(new Point(right0,z0),y),0,1,0,shade));
    }

    private static Top top(BakedQuad lid) {
        int[] data=lid.getVertices();
        if(data.length!=32)return null;
        float west=Float.POSITIVE_INFINITY,east=Float.NEGATIVE_INFINITY,north=west,south=east,y=coord(data,0,1);
        for(int i=0;i<4;i++) {
            float x=coord(data,i,0),z=coord(data,i,2);
            if(coord(data,i,1)!=y || !Float.isFinite(x) || !Float.isFinite(z))return null;
            west=Math.min(west,x);east=Math.max(east,x);north=Math.min(north,z);south=Math.max(south,z);
        }
        if(!(east>west && south>north))return null;
        float[] u=new float[4],v=new float[4];int mask=0;
        for(int i=0;i<4;i++) {
            float x=coord(data,i,0),z=coord(data,i,2);
            if(x!=west && x!=east || z!=north && z!=south)return null;
            int corner=(x==west?0:1)+(z==north?0:2);
            mask|=1<<corner;
            u[corner]=coord(data,i,4);v[corner]=coord(data,i,5);
        }
        return mask==15?new Top(west,east,north,south,y,u,v):null;
    }

    private static float coord(int[] data,int vertex,int element) {
        return Float.intBitsToFloat(data[vertex*(data.length/4)+element]);
    }

    void render(PoseStack.Pose pose,MultiBufferSource buffers,int light,int overlay) {
        VertexConsumer out=buffers.getBuffer(Sheets.cutoutBlockSheet());
        for(BakedQuad quad:shell)out.putBulkData(pose,quad,1,1,1,light,overlay);
        for(Face face:faces) {
            emit(out,pose,face.a,face,light,overlay);emit(out,pose,face.b,face,light,overlay);
            emit(out,pose,face.c,face,light,overlay);emit(out,pose,face.d,face,light,overlay);
        }
    }

    private static void emit(VertexConsumer out,PoseStack.Pose pose,Vertex v,Face f,int light,int overlay) {
        out.vertex(pose.pose(),v.x,v.y,v.z).color(f.shade,f.shade,f.shade,1).uv(v.u,v.v)
            .overlayCoords(overlay).uv2(light).normal(pose.normal(),f.nx,f.ny,f.nz).endVertex();
    }
}
