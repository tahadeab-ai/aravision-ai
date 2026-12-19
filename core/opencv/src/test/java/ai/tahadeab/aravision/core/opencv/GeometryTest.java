package ai.tahadeab.aravision.core.opencv;
import org.junit.Test;
import static org.junit.Assert.*;
import static ai.tahadeab.aravision.core.opencv.Geometry.*;

public class GeometryTest {
    Pt a=new Pt(0,0), b=new Pt(1,0), c=new Pt(1,1), d=new Pt(0,1);
    @Test public void rejectBadCrops(){
        assertFalse(validCrop(new Pt[]{a,c,b,d}));
        assertFalse(validCrop(new Pt[]{a,d,c,b}));
        assertFalse(validCrop(new Pt[]{a,b,new Pt(.2,.2),d}));
        for(Pt p:new Pt[]{a,new Pt(.001,0),new Pt(Double.NaN,0),new Pt(1.01,0)})
            assertFalse(validCrop(new Pt[]{a,p,c,d}));
        assertFalse(validCrop(new Pt[]{a,new Pt(.05,0),new Pt(.05,.05),new Pt(0,.05)}));
    }
    @Test public void perspectiveUsesSourcePixels(){
        Pt[] q={a,b,new Pt(.9,.8),new Pt(.1,.8)};
        assertArrayEquals(new int[]{1001,413},outputSize(q,1001,501));
        assertArrayEquals(new int[]{4032,3024},outputSize(new Pt[]{a,b,c,d},4032,3024,Integer.MAX_VALUE));
        assertArrayEquals(new int[]{2560,1920},outputSize(new Pt[]{a,b,c,d},8000,6000));
        assertArrayEquals(new int[]{481,641},outputSize(new Pt[]{a,b,c,d},481,641));
    }
    @Test public void inverseDragAfterRotation(){
        Pt p=new Pt(.13,.72);
        for(int t=0;t<4;t++)
            assertEquals(0,p.distance(rotate(rotate(p,t*90),(4-t)%4*90)),1e-12);
    }
    @Test public void permutations(){
        Pt[] all={a,b,c,d};
        for(Pt i:all) for(Pt j:all) for(Pt k:all) for(Pt l:all)
            if(i!=j && i!=k && i!=l && j!=k && j!=l && k!=l)
                assertArrayEquals(all,order(new Pt[]{i,j,k,l}));
    }
    @Test public void invalid(){
        assertEquals(0,area(new Pt[]{a,c,b,d}),0);
        assertEquals(0,area(new Pt[]{a,b,b,d}),0);
        assertEquals(0,area(new Pt[]{a,b,new Pt(.1,.1),d}),0);
        assertEquals(1,area(new Pt[]{a,b,c,d}),0);
        assertTrue(area(new Pt[]{a,b,new Pt(1,.1),new Pt(0,.1)})<.15);
    }
    @Test public void preview(){
        Pt p=new Pt(.25,.4);
        double[][] expected={{25,80},{60,50},{75,120},{40,150}};
        for(int i=0;i<4;i++){
            Pt out=map(p,90*i,100,200);
            assertEquals(expected[i][0],out.x,1e-6);
            assertEquals(expected[i][1],out.y,1e-6);
        }
    }
    @Test public void book(){
        assertArrayEquals(new int[]{0,50},split(101,false)[0]);
        assertArrayEquals(new int[]{50,101},split(101,true)[0]);
        assertArrayEquals(new int[]{0,50},split(100,true)[1]);
    }
}
