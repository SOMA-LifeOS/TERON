package com.yeonsik.fitnessbridge

import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class ExportPlanTest {
    private val start = Instant.parse("2020-01-01T00:00:00Z")
    private val end = start.plusSeconds(120)
    private fun source(samples: List<MeasuredHeartRate> = listOf(MeasuredHeartRate(start.plusSeconds(30), 95))) =
        SourceWorkout("synthetic-provider-id", 7, start, end, ZoneOffset.UTC, ZoneOffset.UTC,
            "Synthetic workout", heartRate = samples)

    @Test fun exactMeasurementTimesAndValuesArePreservedWithoutFillingGaps() {
        val rows = listOf(MeasuredHeartRate(start.plusSeconds(115), 123), MeasuredHeartRate(start.plusSeconds(5), 82))
        val plan = ExportPlan.from(source(rows))
        assertEquals(listOf(start.plusSeconds(5), start.plusSeconds(115)), plan.heartRate.samples.map { it.time })
        assertEquals(listOf(82L, 123L), plan.heartRate.samples.map { it.beatsPerMinute })
        assertEquals(2, plan.heartRate.samples.size)
        assertEquals(start, plan.exercise.startTime)
        assertEquals(end, plan.exercise.endTime)
    }

    @Test fun recordsUseTheSameStableIdentityAndVersionOnRepeatedExport() {
        val a = ExportPlan.from(source())
        val b = ExportPlan.from(source())
        assertEquals(a.exercise.metadata.clientRecordId, b.exercise.metadata.clientRecordId)
        assertEquals(a.heartRate.metadata.clientRecordId, b.heartRate.metadata.clientRecordId)
        assertEquals(7L, a.exercise.metadata.clientRecordVersion)
        assertEquals(7L, a.heartRate.metadata.clientRecordVersion)
        assertFalse(a.exerciseClientId.contains("synthetic-provider-id"))
    }

    @Test fun differentSourceRecordsAreNotCollapsedEvenWhenTheirTimesMatch() {
        val a = ExportPlan.from(source())
        val b = ExportPlan.from(source().copy(sourceId = "another-synthetic-id"))
        assertNotEquals(a.exerciseClientId, b.exerciseClientId)
    }

    @Test fun sourceUpdatesDoNotCreateANewIdentity() {
        val a = ExportPlan.from(source())
        val b = ExportPlan.from(source().copy(sourceVersion = 8))
        assertEquals(a.exerciseClientId, b.exerciseClientId)
        assertEquals(8L, b.heartRate.metadata.clientRecordVersion)
    }

    @Test fun outOfWindowAndMissingMeasurementsAreExcludedAndReported() {
        val rows = listOf(MeasuredHeartRate(start.minusSeconds(1), 80), MeasuredHeartRate(start, 0),
            MeasuredHeartRate(start.plusSeconds(5), 90), MeasuredHeartRate(end.plusSeconds(1), 91))
        val plan = ExportPlan.from(source(rows))
        assertEquals(1, plan.heartRate.samples.size)
        assertEquals(3, plan.excludedSamples)
    }

    @Test fun identicalDuplicatesAreRemovedWithoutInventingAMeasurement() {
        val row = MeasuredHeartRate(start.plusSeconds(5), 90)
        val plan = ExportPlan.from(source(listOf(row, row)))
        assertEquals(1, plan.heartRate.samples.size)
        assertEquals(1, plan.excludedSamples)
    }

    @Test(expected = IllegalArgumentException::class)
    fun conflictingMeasurementsAtTheSameTimestampFailClosed() {
        ExportPlan.from(source(listOf(MeasuredHeartRate(start.plusSeconds(5), 90), MeasuredHeartRate(start.plusSeconds(5), 91))))
    }

    @Test(expected = IllegalArgumentException::class) fun absentHeartRateNeverBecomesSyntheticData() {
        ExportPlan.from(source(emptyList()))
    }

    @Test(expected = IllegalArgumentException::class) fun missingIdentityIsNotReplacedWithATimeHash() {
        ExportPlan.from(source().copy(sourceId = ""))
    }

    @Test(expected = IllegalArgumentException::class) fun invalidSourceTimeRangeCannotBeWritten() {
        ExportPlan.from(source().copy(end = start))
    }

    @Test fun unknownDeviceAndRecordingMethodAreNotPresentedAsVerifiedHardware() {
        val plan = ExportPlan.from(source())
        assertNull(plan.exercise.metadata.device)
        assertEquals(androidx.health.connect.client.records.metadata.Metadata.RECORDING_METHOD_UNKNOWN,
            plan.exercise.metadata.recordingMethod)
    }
}
