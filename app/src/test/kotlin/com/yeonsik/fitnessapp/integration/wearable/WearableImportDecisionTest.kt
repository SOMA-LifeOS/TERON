package com.yeonsik.fitnessapp.integration.wearable

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class WearableImportDecisionTest {
    private val start = Instant.parse("2026-10-02T00:00:00Z")
    private val sample = MeasuredPulse(start, 80)
    private val old = WearableWorkout("source", "1", "walk", start, start.plusSeconds(60), 1, listOf(sample))

    @Test fun repeatedReadsAndMirrorIdsNeverDuplicateTheSameMeasurement() {
        assertEquals(WearableImportAction.ADD, wearableImportAction(old, null, emptyList()))
        for (row in listOf(old, old.copy(providerId = "re-issued"), old.copy(origin = "mirror", title = "걷기"))) {
            assertEquals(WearableImportAction.ALREADY_SAVED, wearableImportAction(row, null, listOf(old)))
        }
        val other = old.copy(providerId = "2", start = old.start.plusSeconds(10))
        assertEquals(WearableImportAction.ADD, wearableImportAction(other, null, listOf(old)))
    }

    @Test fun incompleteRefreshNeverErasesSamplesOrChangesAnExistingLink() {
        val partial = old.copy(samples = emptyList())
        assertEquals(WearableImportAction.ALREADY_SAVED, wearableImportAction(partial, null, listOf(old)))
        assertEquals(WearableImportAction.ADD_SAMPLES, wearableImportAction(old, null, listOf(partial)))
        assertEquals(WearableImportAction.LINK, wearableImportAction(old, "workout", listOf(old)))
        val linked = old.copy(linkedRecordId = "workout")
        assertEquals(WearableImportAction.ALREADY_SAVED, wearableImportAction(old, "workout", listOf(linked)))
        assertEquals(WearableImportAction.CONFLICT, wearableImportAction(old, "another", listOf(linked)))
        assertEquals(WearableImportAction.CONFLICT, wearableImportAction(old.copy(origin = "mirror"), "workout", listOf(old)))
    }

    @Test fun differentValuesAtTheSameInstantAreHeldWithoutWriting() {
        for (row in listOf(
            old.copy(samples = listOf(sample.copy(bpm = 81))),
            old.copy(origin = "mirror", end = old.end.plusSeconds(1)),
            old.copy(providerId = "2", samples = emptyList()),
            old.copy(start = start.plusSeconds(1))
        )) assertEquals(WearableImportAction.CONFLICT, wearableImportAction(row, null, listOf(old)))
    }
}
