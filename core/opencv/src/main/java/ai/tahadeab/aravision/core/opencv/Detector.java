package ai.tahadeab.aravision.core.opencv;

import java.util.*;
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;
import ai.tahadeab.aravision.core.opencv.Geometry.Pt;

public final class Detector {
    private Detector() {}

    public static Pt[] detect(Mat gray) {
        Mat blurred=new Mat(), mask=new Mat();
        Mat kernel=Imgproc.getStructuringElement(Imgproc.MORPH_RECT,new Size(5,5));
        try {
            Imgproc.GaussianBlur(gray,blurred,new Size(5,5),0);
            Imgproc.Canny(blurred,mask,45,135);
            Imgproc.morphologyEx(mask,mask,Imgproc.MORPH_CLOSE,kernel);
            Detector search=new Detector();
            search.rank(mask,blurred);
            Imgproc.adaptiveThreshold(blurred,mask,255,Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C,
                Imgproc.THRESH_BINARY,41,5);
            search.rank(mask,blurred);
            // A dark page can disappear into the background of the bright-page mask.
            if(search.best==null) {
                Imgproc.Canny(blurred,mask,12,32);
                Imgproc.morphologyEx(mask,mask,Imgproc.MORPH_CLOSE,kernel);
                search.rank(mask,blurred);
            }
            if(search.best==null) {
                Imgproc.adaptiveThreshold(blurred,mask,255,Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C,
                    Imgproc.THRESH_BINARY_INV,41,5);
                search.rank(mask,blurred);
            }
            return search.best;
        } finally { kernel.release(); mask.release(); blurred.release(); }
    }

    private Pt[] best;
    private double score=.69;

    private void rank(Mat mask,Mat gray) {
        int w=gray.cols(),h=gray.rows();
        List<MatOfPoint> contours=new ArrayList<>();
        Mat hierarchy=new Mat();
        MatOfPoint2f curve=new MatOfPoint2f(), approx=new MatOfPoint2f();
        try {
            Imgproc.findContours(mask,contours,hierarchy,Imgproc.RETR_LIST,Imgproc.CHAIN_APPROX_SIMPLE);
            for(MatOfPoint c:contours) {
                double area=Imgproc.contourArea(c)/(w*h);
                if(area<.075) continue;
                c.convertTo(curve,CvType.CV_32F);
                Imgproc.approxPolyDP(curve,approx,Imgproc.arcLength(curve,true)*.02,true);
                // A fingertip or small notch can introduce extra vertices on an otherwise straight side.
                if(approx.total()>4 && approx.total()<=8)
                    Imgproc.approxPolyDP(curve,approx,Imgproc.arcLength(curve,true)*.035,true);
                if(approx.total()!=4) continue;
                Pt[] q=new Pt[4];
                int i=0;
                for(Point p:approx.toArray()) q[i++]=new Pt(p.x/w,p.y/h);
                q=Geometry.order(q);
                double coverage=Geometry.area(q);
                if(coverage<.08) continue;
                double fit=Math.min(area/coverage,coverage/area);
                if(fit<.83) continue;
                double rank=quality(gray,q,fit,coverage);
                if(rank>score){ score=rank; best=q; }
            }
        } finally {
            for(Mat c:contours)c.release();
            hierarchy.release(); curve.release(); approx.release();
        }
    }

    private static double quality(Mat gray,Pt[] q,double fit,double area) {
        int w=gray.cols(),h=gray.rows(),border=0,hits=0;
        double alignment=0,contrast=0;
        for(int i=0;i<4;i++) {
            Pt a=q[i], b=q[(i+1)%4], c=q[(i+2)%4];
            if(a.x*w<2 || a.y*h<2 || a.x*w>w-3 || a.y*h>h-3) return 0;
            if(Math.min(Math.min(a.x,a.y),Math.min(1-a.x,1-a.y))<.025) border++;
            double x=(b.x-a.x)*w,y=(b.y-a.y)*h,u=(c.x-b.x)*w,v=(c.y-b.y)*h;
            double len=Math.hypot(x,y);
            if(len<.06*Math.min(w,h) || x*v-y*u<.30*len*Math.hypot(u,v)) return 0;
            alignment+=1-Math.abs(x*u+y*v)/(len*Math.hypot(u,v));
            int supported=0;
            for(int j=1;j<=20;j++) {
                double px=a.x*w+x*j/21,py=a.y*h+y*j/21;
                int dx=(int)Math.round(-y*6/len),dy=(int)Math.round(x*6/len);
                int col=(int)Math.round(px), row=(int)Math.round(py);
                if(col<6||row<6||col>=w-6||row>=h-6) continue;
                double delta=Math.abs(gray.get(row+dy,col+dx)[0]-gray.get(row-dy,col-dx)[0]);
                if(delta>=14) supported++;
                contrast+=Math.min(1,delta/55);
            }
            if(supported<12) return 0;
            hits+=supported;
        }
        return .20*fit+.17*alignment/4+.33*hits/80+.22*contrast/80+.08*area-.16*border;
    }
}
