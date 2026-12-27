package ai.tahadeab.aravision

import org.junit.Assert.*
import org.junit.Test

class ScanRoutingTest {
    @Test fun preserveExplicitChoicesAndHonorLocalControlsInAutomaticMode() {
        assertFalse(useLocalScanner(0, 1, true))
        assertTrue(useLocalScanner(1, 0, false))
        assertFalse(useLocalScanner(2, 0, false))
        assertTrue(useLocalScanner(2, 0, true))
        assertTrue(useLocalScanner(2, 1, false))
    }
}
