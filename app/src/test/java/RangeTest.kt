package ai.tahadeab.aravision
import org.junit.*
class RangeTest {
    @Test fun resumeOnlyWithSameStrongValidator(){
        val tag="\"1\""
        Assert.assertTrue(validRange(4,10,tag,tag,"bytes 4-9/10"))
        Assert.assertFalse(validRange(4,10,tag,"\"2\"","bytes 4-9/10"))
        Assert.assertFalse(validRange(4,10,tag,tag,"bytes 5-9/10"))
        Assert.assertFalse(validRange(4,10,"W/$tag","W/$tag","bytes 4-9/10"))
    }
}
