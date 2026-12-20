package ai.tahadeab.aravision.core.opencv

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class DocumentDetectorTest {
    @get:Rule val temp=TemporaryFolder()
    @Test fun verifiedStagingRejectsCorruptTruncatedOversizeAndWrongHash() {
        val file = temp.newFile().canonicalFile
        val sha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        fun stage(value:String, hash:String=sha) = stageVerified(value.byteInputStream(),file,hash,3L)
        stage("abc")
        assertTrue(verifiedModel(file,sha,3L))
        for (bad in listOf("abd","ab","abcd")) {
            assertThrows(IllegalStateException::class.java) { stage(bad) }
        }
        assertThrows(IllegalStateException::class.java) { stage("abc","0".repeat(64)) }
    }

    @Test fun deletingInvalidPairRefreshesCameraAndRestoresDefault() {
        val root = temp.root.canonicalFile
        val dir = temp.newFolder("models","detector")
        for (ext in listOf("param","bin")) java.io.File(dir,"yolo11n_doc_seg.$ext").writeText("bad")
        assertEquals(DetectorModels.Status(true,false),DetectorModels.status(root))
        val before = DetectorModels.version.value
        DetectorModels.delete(root)
        assertTrue(DetectorModels.version.value > before)
        assertEquals(DetectorModels.Status(false,false),DetectorModels.status(root))
        assertEquals("opencv",documentDetector(root).id)
    }

    @Test fun skipUniformChromaButKeepColoredCover(){
        val bytes=ByteArray(1024){128.toByte()}
        assertFalse(chromaVaries(bytes))
        bytes.fill(200.toByte(),512,1024)
        assertTrue(chromaVaries(bytes))
    }
    @Test fun missingOrUntrustedWeightsNeverLoadJni(){
        val pins=DetectorRegistry { DetectorPins("0".repeat(64),"0".repeat(64)) }
        val dir=temp.newFolder("models","detector")
        repeat(3){ i ->
            if(i>0) java.io.File(dir,"yolo11n_doc_seg."+(if(i==1)"param" else "bin")).writeText("untrusted")
            val detector=documentDetector(temp.root,pins)
            assertEquals("opencv",detector.id)
            detector.release()
        }
    }
    @Test fun missingPrimaryForwardsFrameExactlyOnce(){
        var calls=0
        val backup=object:DocumentDetector {
            override val id="test"
            override fun isReady()=true
            override fun detect(yPlane:ByteArray,uvPlane:ByteArray?,width:Int,height:Int,rotationDeg:Int):DetectionResult? {
                calls++
                assertEquals(90,rotationDeg)
                return DetectionResult(emptyArray(),id)
            }
        }
        val engine=FallbackDetector(NcnnYoloSegDetector(temp.root,DetectorRegistry { null }),backup)
        assertEquals("test",engine.detect(ByteArray(16),null,4,4,90)?.detector)
        assertEquals(1,calls)
        engine.release()
    }
}
