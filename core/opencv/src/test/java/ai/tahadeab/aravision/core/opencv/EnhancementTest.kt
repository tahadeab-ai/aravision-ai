package ai.tahadeab.aravision.core.opencv

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class EnhancementTest {
    private fun gray(n:Int)=-0x1000000 or (n*65793)
    @Test fun originalAndGeometry(){
        val src=IntArray(37*23){gray(if(it==137)0 else 210)}
        val copy=src.clone()
        for(p in Preset.entries){
            val a=process(src,37,0,23,p,Tune(),4)
            assertEquals(src.size,a.size)
            assertEquals(0,a[137] and 255)
            assertTrue((a[138] and 255)>150)
            assertArrayEquals(a,process(src,37,0,23,p,Tune(),4))
            if(p==Preset.ORIGINAL) assertArrayEquals(src,a)
        }
        assertArrayEquals(copy,src)
    }
    @Test fun correctsUnevenPaperAndPreservesInk(){
        val src=IntArray(80*40){gray(if(it%80<40)110 else 220)}
        src[810]=gray(15)
        val doc=process(src,80,0,40,Preset.MAGIC_COLOR,Tune(),5)
        assertTrue(abs((doc[405] and 255)-(doc[460] and 255))<10)
        assertTrue((doc[810] and 255)<60)
        val bw=process(src,80,0,40,Preset.BW_HIGH_CONTRAST,Tune(),5)
        assertEquals(gray(0),bw[810])
        assertEquals(gray(255),bw[405])
    }
    @Test fun documentKeepsColouredArtworkUniformAtPaperBoundary(){
        val teal=0xff1c5e68.toInt()
        val src=IntArray(80*40){if(it%80<40)teal else gray(255)}
        val doc=process(src,80,0,40,Preset.MAGIC_COLOR,Tune(),5)
        assertEquals(doc[20],doc[39])
        assertTrue((doc[39] and 255)<120)
        assertEquals(gray(255),doc[40])
    }
    @Test fun noiseAndDetail(){
        val src=IntArray(81){gray(if(it==40)150 else 130)}
        fun center(t:Tune)=process(src,9,0,9,Preset.ORIGINAL,t,2)[40] and 255
        assertTrue(center(Tune(noise=100))<140)
        assertTrue(center(Tune(sharp=100))>160)
    }
    @Test fun haloMatchesWholeImage(){
        val src=IntArray(41*170){it*13791 or -0x1000000}
        val t=Tune(12,9,-10,20,30,40,15)
        for(p in Preset.entries){
            val full=process(src,41,0,170,p,t,7)
            val strip=process(src.copyOfRange(89*41,src.size),41,7,74,p,t,7)
            assertArrayEquals(full.copyOfRange(96*41,full.size),strip)
        }
    }
    @Test fun eraseHandwritingSuppressesColoredInkAndPencil(){
        val white=gray(245)
        val blackText=gray(15)
        val bluePen=0xff1e56d9.toInt()
        val redPen=0xffd62828.toInt()
        val faintPencil=gray(185)
        val src=IntArray(32*32){white}
        src[10]=blackText
        src[11]=bluePen
        src[12]=redPen
        src[13]=faintPencil
        val out=process(src,32,0,32,Preset.ERASE_HANDWRITING,Tune(),4)
        assertTrue("Printed black text must stay dark", (out[10] and 255) < 40)
        assertEquals("Blue pen ink must be erased to white", gray(255), out[11])
        assertEquals("Red pen ink must be erased to white", gray(255), out[12])
        assertEquals("Faint pencil must be erased to white", gray(255), out[13])
    }
}
