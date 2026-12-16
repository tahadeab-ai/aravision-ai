import ai.tahadeab.aravision.core.opencv.*;
import ai.tahadeab.aravision.core.opencv.Geometry.Pt;
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;
import java.util.*;

public class Benchmark {
    static Pt[] legacy(Mat m) {
        Mat e=new Mat(),h=new Mat(),k=Imgproc.getStructuringElement(Imgproc.MORPH_RECT,new Size(5,5));
        MatOfPoint2f curve=new MatOfPoint2f(), approx=new MatOfPoint2f();
        List<MatOfPoint> cs=new ArrayList<>();
        try {
            Imgproc.GaussianBlur(m,e,new Size(5,5),0);
            Imgproc.Canny(e,e,45,135);
            Imgproc.morphologyEx(e,e,Imgproc.MORPH_CLOSE,k);
            Imgproc.findContours(e,cs,h,Imgproc.RETR_LIST,Imgproc.CHAIN_APPROX_SIMPLE);
            double score=.15;
            Pt[] best=null;
            for(MatOfPoint c:cs){
                if(Imgproc.contourArea(c)<.13*m.total()) continue;
                c.convertTo(curve,CvType.CV_32F);
                Imgproc.approxPolyDP(curve,approx,Imgproc.arcLength(curve,true)*.02,true);
                if(approx.total()!=4)continue;
                Pt[] q=Geometry.order(Arrays.stream(approx.toArray()).map(p->new Pt(p.x/m.cols(),p.y/m.rows())).toArray(Pt[]::new));
                if(Geometry.area(q)>=score){score=Geometry.area(q);best=q;}
            }
            return best;
        } finally {for(Mat c:cs)c.release();for(Mat x:new Mat[]{e,h,k,curve,approx})x.release();}
    }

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
        for(boolean modern:new boolean[]{false,true}){
            double error=0,iou=0,ms=0; int fp=0;
            for(int i=0;i<7;i++){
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
                    else if(i==3)Imgproc.circle(m,new Point(260,130),105,new Scalar(175),-1);
                    else {
                        box(m,l,36,r,284,i==5?101:221);
                        for(int y=60;y<260;y+=20)box(m,l+15,y,r-15,y+2,i==5?85:145);
                        if(i==1){
                            Imgproc.ellipse(m,new Point(235,150),new Size(12,118),0,-80,80,new Scalar(100),5);
                            Imgproc.circle(m,new Point(91,170),21,new Scalar(153),-1);
                        }
                        if(i==4){Core.rotate(m,m,Core.ROTATE_90_CLOCKWISE); truth=rect(35,l,283,r,320,480);}
                        if(i==6)box(m,95,36,200,284,130);
                    }
                    Pt[] q=null;
                    for(int j=-3;j<10;j++){
                        long t=System.nanoTime();
                        q=modern?Detector.detect(m):legacy(m);
                        if(j>=0)ms+=(System.nanoTime()-t)/7e7;
                    }
                    if(i==2||i==3){if(q!=null)fp++;continue;}
                    if(q==null)q=rect(0,0,1,1,1,1);
                    int union=0,both=0;
                    for(int x=0;x<m.cols();x++)for(int y=0;y<m.rows();y++){
                        double u=x/(double)m.cols(),v=y/(double)m.rows();
                        boolean a=inside(q,u,v),b=inside(truth,u,v);
                        if(a||b)union++;
                        if(a&&b)both++;
                    }
                    iou+=both/(5.0*union);
                    for(int j=0;j<4;j++)error+=Math.hypot((q[j].x-truth[j].x)*m.cols(),(q[j].y-truth[j].y)*m.rows())/20;
                    System.out.printf("case %d IoU %.3f%n",i,both/(double)union);
                } finally {m.release();}
            }
            System.out.printf("modern=%s IoU %.4f corner %.2f px static false lock %.0f%% latency %.2f ms%n",modern,iou,error,fp*50.,ms);
            if(modern&&(fp!=0||iou<.85||error>15))throw new AssertionError();
        }
    }
}
