package com.yeonsik.fitnessapp.feature.somaaccount

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class RecordUploadTest {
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
