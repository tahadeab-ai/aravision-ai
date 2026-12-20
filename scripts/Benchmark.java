import ai.tahadeab.aravision.core.opencv.*;
import ai.tahadeab.aravision.core.opencv.Geometry.Pt;
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;
import java.util.*;

public class Benchmark {
    static void box(Mat m,int x,int y,int r,int b,int shade) {
        Imgproc.rectangle(m,new Point(x,y),new Point(r,b),new Scalar(shade),-1);
    }
    static Pt[] rect(int x,int y,int r,int b,int w,int h) {
        return new Pt[]{new Pt(x/(double)w,y/(double)h),new Pt(r/(double)w,y/(double)h),
            new Pt(r/(double)w,b/(double)h),new Pt(x/(double)w,b/(double)h)};
    }
    static boolean inside(Pt[] q,double x,double y){
        for(int i=0;i<4;i++){
            Pt a=q[i],b=q[(i+1)%4];
            if((b.x-a.x)*(y-a.y)<(b.y-a.y)*(x-a.x))return false;
        }
        return true;
    }
    public static void main(String[] args){
        System.loadLibrary(Core.NATIVE_LIBRARY_NAME);
        Core.setNumThreads(1);
        // Original generated fixtures, no external imagery.
        Mat scene=new Mat(320,480,CvType.CV_8UC1);
        Point[] corners={new Point(98,60),new Point(353,32),new Point(401,245),new Point(120,286)};
        MatOfPoint page=new MatOfPoint(corners);
        try {
            for(int contrast:new int[]{28,140}){
                scene.setTo(new Scalar(40));
                Imgproc.fillConvexPoly(scene,page,new Scalar(40+contrast));
                byte[] row=new byte[480];
                for(int y=0;y<320;y++){
                    scene.get(y,0,row);
                    for(int x=0;x<480;x++)row[x]+=(byte)(x/10+y/16);
                    scene.put(y,0,row);
                }
                Pt[] found=Detector.detect(scene);
                if(found==null)throw new AssertionError("perspective "+contrast);
                double worst=0;
                for(int k=0;k<4;k++)worst=Math.max(worst,Math.hypot(
                    found[k].x*480-corners[k].x,found[k].y*320-corners[k].y));
                System.out.printf("perspective contrast %d max error %.2f px%n",contrast,worst);
                if(worst>10)throw new AssertionError("corner order or accuracy");
            }
            scene.setTo(new Scalar(40));
            box(scene,0,30,330,290,220);
            if(Detector.detect(scene)!=null)throw new AssertionError("clipped page");
        } finally { page.release(); scene.release(); }
        for(boolean modern:new boolean[]{false,true}){
            double error=0,iou=0; int fp=0; long[] samples=new long[180];
            for(int i=0;i<9;i++){
                Mat m=new Mat(320,480,CvType.CV_8UC1,new Scalar(55));
                try {
                    for(int x=0;x<480;x+=13)box(m,x,0,x+4,319,73);
                    int l=i==5?190:95,r=i==5?290:385;
                    Pt[] truth=rect(l,36,r,284,480,320);
                    if(i==0||i==2){
                        Imgproc.rectangle(m,new Point(4,4),new Point(475,315),new Scalar(240),3);
                        Imgproc.line(m,new Point(12,285),new Point(75,30),new Scalar(0),7);
                    }
                    if(i==2)box(m,220,120,285,180,210);
                    else if(i==8)box(m,80,50,400,280,64);
                    else if(i==3)Imgproc.circle(m,new Point(260,130),105,new Scalar(175),-1);
                    else {
                        box(m,l,36,r,284,i==5?101:221);
                        for(int y=60;y<260;y+=20)box(m,l+15,y,r-15,y+2,i==5?85:145);
                        if(i==1){
                            Imgproc.ellipse(m,new Point(235,150),new Size(12,118),0,-80,80,new Scalar(100),5);
                            Imgproc.circle(m,new Point(91,170),21,new Scalar(153),-1);
                        }
                        if(i==4){Core.rotate(m,m,Core.ROTATE_90_CLOCKWISE); truth=rect(35,l,283,r,320,480);}
                        if(i==7)Core.bitwise_not(m,m);
                        if(i==6)box(m,95,36,200,284,130);
                    }
                    Pt[] q=null;
                    Tracker tracker=new Tracker();
                    RcTracker baseline=new RcTracker();
                    int fired=0;
                    for(int j=-3;j<20;j++){
                        long t=System.nanoTime();
                        q=modern?Detector.detect(m):RcDetector.detect(m);
                        if(j>=0){
                            samples[i*20+j]=System.nanoTime()-t;
                            boolean trigger=modern?tracker.update(q,true,j*100L):baseline.update(q,true,j*100L);
                            if(trigger){
                                if(j<15 || ++fired>1)throw new AssertionError("unstable shutter");
                            }
                        }
                    }
                    if(i==2||i==3||i==8){
                        fp+=fired;
                        if(modern && q!=null)throw new AssertionError("negative "+i);
                        continue;
                    }
                    if(q==null)q=rect(0,0,1,1,1,1);
                    int union=0,both=0;
                    for(int x=0;x<m.cols();x++)for(int y=0;y<m.rows();y++){
                        double u=x/(double)m.cols(),v=y/(double)m.rows();
                        boolean a=inside(q,u,v),b=inside(truth,u,v);
                        if(a||b)union++;
                        if(a&&b)both++;
                    }
                    iou+=both/(6.0*union);
                    for(int j=0;j<4;j++)error+=Math.hypot((q[j].x-truth[j].x)*m.cols(),(q[j].y-truth[j].y)*m.rows())/24;
                    System.out.printf("case %d IoU %.3f%n",i,both/(double)union);
                } finally {m.release();}
            }
            Arrays.sort(samples);
            System.out.printf("%s IoU %.4f corner %.2f px false captures %d/3 p50 %.3f p95 %.3f ms%n",
                modern?"candidate":"RC1",iou,error,fp,samples[90]/1e6,samples[170]/1e6);
            if(modern&&(fp!=0||iou<.85||error>15))throw new AssertionError();
        }
    }
}
