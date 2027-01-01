package com.sheralle.knightsedge.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/** Clips already-posed faces to source alpha texels; the vanilla unlit beam shader has no alpha discard. */
final class StanceSurfaceConsumer implements VertexConsumer {
    private final VertexConsumer out;
    private final BitSet opaque;
    private final int width, height, white;
    private final List<Point> quad = new ArrayList<>(4);
    private double x,y,z;
    private float u,v,nx,ny,nz,alpha=1;

    StanceSurfaceConsumer(VertexConsumer out, BitSet opaque, int width, int height, float brightness) {
        this.out=out; this.opaque=opaque; this.width=width; this.height=height;
        white=Math.round(255*brightness);
    }
    public VertexConsumer vertex(double x,double y,double z){this.x=x;this.y=y;this.z=z;return this;}
    public VertexConsumer color(int r,int g,int b,int a){alpha=a/255F;return this;}
    public VertexConsumer uv(float u,float v){this.u=u;this.v=v;return this;}
    public VertexConsumer uv2(int u,int v){return this;}
    public VertexConsumer overlayCoords(int u,int v){return this;}
    public VertexConsumer normal(float x,float y,float z){nx=x;ny=y;nz=z;return this;}
    public void defaultColor(int r,int g,int b,int a){alpha=a/255F;}
    public void unsetDefaultColor(){alpha=1;}
    public void endVertex(){
        quad.add(new Point(x,y,z,u,v,nx,ny,nz,alpha));
        if(quad.size()==4){draw();quad.clear();}
    }
    private void draw() {
        float minU=Float.POSITIVE_INFINITY,minV=minU,maxU=Float.NEGATIVE_INFINITY,maxV=maxU;
        for(Point p:quad){minU=Math.min(minU,p.u);maxU=Math.max(maxU,p.u);minV=Math.min(minV,p.v);maxV=Math.max(maxV,p.v);}
        if(!Float.isFinite(minU+maxU+minV+maxV))return;
        int x0=clamp((int)Math.floor(minU*width),width),x1=clamp((int)Math.ceil(maxU*width)-1,width);
        int y0=clamp((int)Math.floor(minV*height),height),y1=clamp((int)Math.ceil(maxV*height)-1,height);
        x1=Math.max(x0,x1);y1=Math.max(y0,y1);
        boolean solid=true;
        for(int row=y0;row<=y1;row++)if(opaque.nextClearBit(row*width+x0)<=row*width+x1){solid=false;break;}
        if(solid){for(Point p:quad)emit(p);return;}
        // Merge each row's opaque texels into spans; do not tessellate fully opaque faces.
        for(int row=y0;row<=y1;row++){
            int end=row*width+x1+1;
            for(int start=opaque.nextSetBit(row*width+x0);start>=0&&start<end;){
                int stop=Math.min(end,opaque.nextClearBit(start));
                // Preserve the original quad diagonal, including non-planar flexible quads.
                for(int triangle=1;triangle<3;triangle++){
                    List<Point> polygon=clip(List.of(quad.get(0),quad.get(triangle),quad.get(triangle+1)),
                            0,(start%width)/(float)width,true);
                    polygon=clip(polygon,0,(stop-row*width)/(float)width,false);
                    polygon=clip(polygon,1,row/(float)height,true);
                    polygon=clip(polygon,1,(row+1)/(float)height,false);
                    for(int i=1;i+1<polygon.size();i++){
                        emit(polygon.get(0));emit(polygon.get(i));emit(polygon.get(i+1));emit(polygon.get(i+1));
                    }
                }
                start=opaque.nextSetBit(stop);
            }
        }
    }
    private static int clamp(int value,int size){return Math.max(0,Math.min(size-1,value));}
    private static List<Point> clip(List<Point> input,int axis,float edge,boolean greater){
        List<Point> result=new ArrayList<>();
        if(input.isEmpty())return result;
        Point previous=input.get(input.size()-1);
        float previousD=coordinate(previous,axis)-edge;
        boolean previousInside=greater?previousD>=0:previousD<=0;
        for(Point current:input){
            float d=coordinate(current,axis)-edge;
            boolean inside=greater?d>=0:d<=0;
            if(inside!=previousInside)result.add(previous.mix(current,previousD/(previousD-d)));
            if(inside)result.add(current);
            previous=current;previousD=d;previousInside=inside;
        }
        return result;
    }
    private static float coordinate(Point p,int axis){return axis==0?p.u:p.v;}
    private void emit(Point p){
        out.vertex(p.x,p.y,p.z).color(white,white,white,Math.round(p.alpha*255))
                .uv(p.u,p.v).uv2(240,240).normal(p.nx,p.ny,p.nz).endVertex();
    }
    private record Point(double x,double y,double z,float u,float v,float nx,float ny,float nz,float alpha){
        Point mix(Point p,float t){return new Point(x+(p.x-x)*t,y+(p.y-y)*t,z+(p.z-z)*t,
                u+(p.u-u)*t,v+(p.v-v)*t,nx+(p.nx-nx)*t,ny+(p.ny-ny)*t,nz+(p.nz-nz)*t,alpha+(p.alpha-alpha)*t);}
    }
}
