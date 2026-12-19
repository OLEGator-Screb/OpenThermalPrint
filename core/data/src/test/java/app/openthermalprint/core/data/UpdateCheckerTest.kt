package app.openthermalprint.core.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun newerPatchVersionIsDetected() {
        assertTrue(isNewerVersion("1.0.1", "1.0"))
    }

    @Test
    fun olderVersionIsNotNewer() {
        assertFalse(isNewerVersion("0.9.9", "1.0"))
    }

    @Test
    fun versionPrefixIsIgnored() {
        assertTrue(isNewerVersion("v1.1", "1.0"))
        assertFalse(isNewerVersion("v1.0", "1.0"))
    }

    @Test
    fun segmentsAreComparedNumerically() {
        assertTrue(isNewerVersion("1.10", "1.9"))
        assertFalse(isNewerVersion("1.2", "1.10"))
    }

    @Test
    fun debugSuffixDoesNotBreakComparison() {
        assertTrue(isNewerVersion("1.1", "1.0-debug"))
        assertFalse(isNewerVersion("1.0", "1.0-debug"))
    }

    @Test
    fun missingTrailingZeroIsEqual() {
        assertFalse(isNewerVersion("1.0", "1.0.0"))
        assertFalse(isNewerVersion("1.0.0", "1.0"))
    }
}
