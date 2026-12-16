package ai.tahadeab.aravision.core.opencv;
import org.junit.Test;
import static org.junit.Assert.*;
import static ai.tahadeab.aravision.core.opencv.Geometry.*;

public class GeometryTest {
    Pt a=new Pt(0,0), b=new Pt(1,0), c=new Pt(1,1), d=new Pt(0,1);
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
