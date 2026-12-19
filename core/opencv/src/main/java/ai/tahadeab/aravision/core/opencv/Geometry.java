package ai.tahadeab.aravision.core.opencv;

import java.util.*;

public final class Geometry {
    private Geometry() {}
    public static final class Pt {
        public final double x, y;
        public Pt(double x, double y) { this.x=x; this.y=y; }
        public double distance(Pt p) { return Math.hypot(x-p.x,y-p.y); }
    }
    public static Pt[] order(Pt[] input) {
        if (input.length!=4) throw new IllegalArgumentException();
        double sx=0,sy=0;
        for(Pt p:input){sx+=p.x; sy+=p.y;}
        final double cx=sx/4,cy=sy/4;
        Pt[] a=input.clone();
        Arrays.sort(a,Comparator.comparingDouble(p->Math.atan2(p.y-cy,p.x-cx)));
        int k=0;
        for(int i=1;i<4;i++){
            double diff=a[i].x+a[i].y-a[k].x-a[k].y;
            if(diff<0 || (diff==0 && a[i].y<a[k].y)) k=i;
        }
        return new Pt[]{a[k],a[(k+1)%4],a[(k+2)%4],a[(k+3)%4]};
    }
    // Normalized coordinates, clockwise in screen space. Reject crossings and concavity.
    public static double area(Pt[] q) {
        if(q.length!=4) return 0;
        double sum=0;
        for(int i=0;i<4;i++){
            Pt a=q[i],b=q[(i+1)%4],c=q[(i+2)%4];
            if(!(a.x>=0 && a.x<=1 && a.y>=0 && a.y<=1)) return 0;
            if((b.x-a.x)*(c.y-b.y)-(b.y-a.y)*(c.x-b.x)<=1e-8) return 0;
            sum+=a.x*b.y-a.y*b.x;
        }
        return sum/2;
    }
    public static boolean validCrop(Pt[] q) {
        if (!(area(q) > .005)) return false;
        for (int i=0;i<4;i++) {
            Pt a=q[i], b=q[(i+1)%4], c=q[(i+2)%4];
            if (a.distance(b)<.01 ||
                (b.x-a.x)*(c.y-b.y)-(b.y-a.y)*(c.x-b.x)<.0001) return false;
        }
        return true;
    }

    // Measure in source pixels, including the two endpoint pixels.
    public static int[] outputSize(Pt[] q,int width,int height) {
        return outputSize(q,width,height,2560);
    }
    public static int[] outputSize(Pt[] q,int width,int height,int limit) {
        if (limit<1 || !validCrop(q) || width<2 || height<2) throw new IllegalArgumentException();
        Pt[] p=new Pt[4];
        for(int i=0;i<4;i++) p[i]=new Pt(q[i].x*(width-1),q[i].y*(height-1));
        double w=1+Math.max(p[0].distance(p[1]),p[2].distance(p[3]));
        double h=1+Math.max(p[0].distance(p[3]),p[1].distance(p[2]));
        double scale=Math.min(1,limit/Math.max(w,h));
        return new int[]{(int)Math.round(w*scale),(int)Math.round(h*scale)};
    }

    public static Pt rotate(Pt p,int degrees){
        switch(degrees){
            case 0:return p;
            case 90:return new Pt(1-p.y,p.x);
            case 180:return new Pt(1-p.x,1-p.y);
            case 270:return new Pt(p.y,1-p.x);
            default:throw new IllegalArgumentException();
        }
    }
    // CameraX use-case group shares the FILL_CENTER viewport. Inputs are crop-relative.
    public static Pt map(Pt p,int rotation,double w,double h){
        Pt r=rotate(p,rotation);
        return new Pt(r.x*w,r.y*h);
    }
    public static int[][] split(int width,boolean rtl){
        if(width<2) throw new IllegalArgumentException();
        int[] left={0,width/2},right={width/2,width};
        return rtl?new int[][]{right,left}:new int[][]{left,right};
    }
}
