package com.yeonsik.fitnessapp.feature.somaaccount

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class RecordUploadTest {
    @Test fun onlyRecoverPreviouslyVerifiedPair() {
        assertEquals("legacy", resolveSource("", "account", "account|legacy"))
        assertEquals("legacy", resolveSource("legacy", "account", "account|legacy"))
        assertThrows(MissingSource::class.java) { resolveSource("current", "account", "account|legacy") }
        assertThrows(MissingSource::class.java) { resolveSource("legacy", "other", "account|legacy") }
        assertThrows(MissingSource::class.java) { resolveSource("legacy", "account", "") }
        for (account in listOf(null, "other", "")) {
            assertTrue(runCatching { resolveSource("", account, "account|legacy") }.exceptionOrNull() is MissingSource)
        }
    }

    @Test fun unboundGuestRecordsUseOnlyTheLocalOwner() {
        assertEquals("local-user", resolveSource("", "account", null))
        assertEquals("local-user", resolveSource("", null, null))
        assertEquals("legacy", resolveSource("legacy", "account", null))
        assertThrows(MissingSource::class.java) { resolveSource("legacy", null, null) }
        assertThrows(MissingSource::class.java) { resolveSource("", "other", "account|local-user") }
        assertThrows(MissingSource::class.java) { resolveSource("", null, "account|local-user") }
    }

    @Test fun respectsByteAndCountLimitsWithoutDroppingRecords() {
        val small = buildJsonObject { put("kind", "meal") }
        val large = buildJsonObject { put("menu", "가".repeat(24000)) }
        val records = List(101) { small } + listOf(large, large)
        val batches = uploadBatches(records)
        assertEquals(records, batches.flatten())
        assertTrue(batches.all { it.size <= 50 && JsonArray(it).toString().toByteArray().size < 131000 })
        assertTrue(uploadBatches(emptyList()).isEmpty())
    }
}
