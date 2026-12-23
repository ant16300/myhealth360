package ru.health360.app.data

import org.junit.Assert.*
import org.junit.Test

class BackupContentsTest {
    @Test fun preservesKnownCountsIncludingZero() {
        val known = BackupContents(248, 5, 12, 4, 36)
        assertEquals(known, BackupContents.decode(known.encode()))
        val empty = BackupContents(0, 0, 0, 0, 0)
        assertEquals(empty, BackupContents.decode(empty.encode()))
    }

    @Test fun unknownAndMalformedMetadataNeverBecomesInventedZeroCounts() {
        for (bad in listOf(null, "", "1:0:0:0:0", "2:0:0:0:0:0", "1:-1:0:0:0:0",
            "1:2147483648:0:0:0:0", "1:0:0:0:0:x", "1:0:0:0:0:0:0")) {
            assertNull(BackupContents.decode(bad))
        }
        assertTrue(runCatching { BackupContents(-1, 0, 0, 0, 0) }.isFailure)
    }
}
