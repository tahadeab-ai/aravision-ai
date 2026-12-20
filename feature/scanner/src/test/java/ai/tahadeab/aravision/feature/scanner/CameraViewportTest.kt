package ai.tahadeab.aravision.feature.scanner

import org.junit.Assert.*
import org.junit.Test

class CameraViewportTest {
    @Test fun chromaSupportsOddOriginsRowPaddingAndInterleavedPlanes() {
        val out=ByteArray(8)
        val buffer=java.nio.ByteBuffer.wrap(byteArrayOf(0,1,0,2,0,0,3,0,4))
        buffer.position(1)
        sampleChroma(buffer,5,2,1,1,2,2,2,2,out,0)
        assertArrayEquals(byteArrayOf(1,0,2,0,3,0,4,0),out)
        assertEquals(1,buffer.position())
    }

    @Test fun waitForMeasuredPreview() {
        assertNull(cameraViewport(0,1920,0))
        assertNull(cameraViewport(1080,0,0))
    }

    @Test fun rebindOnlyWhenGeometryChanges() {
        val portrait=cameraViewport(1080,1920,0)
        assertNotNull(portrait)
        assertEquals(portrait,cameraViewport(720,1280,0))
        assertNotEquals(portrait,cameraViewport(1080,1800,0))
        assertNotEquals(portrait,cameraViewport(1080,1920,2))
    }

    @Test fun overlayUsesPhysicalPreviewCoordinates() {
        val point=overlayOffset(0.25,0.75,1080f,1920f)
        assertEquals(270f,point.x,0f)
        assertEquals(1440f,point.y,0f)
        val landscape=overlayOffset(1.0,1.0,1920f,1080f)
        assertEquals(1920f,landscape.x,0f)
        assertEquals(1080f,landscape.y,0f)
    }
}
