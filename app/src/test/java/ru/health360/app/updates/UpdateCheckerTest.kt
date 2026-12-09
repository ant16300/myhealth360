package ru.health360.app.updates

import org.junit.Assert.*
import org.junit.Test

class UpdateCheckerTest {
    @Test fun comparesStableVersionsNumerically() {
        assertTrue(UpdateChecker.isNewer("v2.0.0", "1.7.6"))
        assertTrue(UpdateChecker.isNewer("v2.0.0", "2.0.0-alpha01"))
        assertTrue(UpdateChecker.isNewer("v1.10.0", "1.9.9"))
        assertFalse(UpdateChecker.isNewer("v1.7.6", "2.0.0-alpha01"))
        assertFalse(UpdateChecker.isNewer("v2.0.0", "2.0.0"))
        assertFalse(UpdateChecker.isNewer("v2.1.0-beta", "2.0.0"))
    }
    @Test fun limitsChecksAndValidatesUrls() {
        assertFalse(UpdateChecker.due(1000, 900))
        assertTrue(UpdateChecker.due(86_400_001, 1))
        assertTrue(UpdateChecker.due(100, 200))
        assertTrue(runCatching { UpdateChecker.releaseUrl("../test") }.isFailure)
    }
}
