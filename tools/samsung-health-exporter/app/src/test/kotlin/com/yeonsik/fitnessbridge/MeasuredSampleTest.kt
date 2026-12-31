package com.yeonsik.fitnessbridge

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class MeasuredSampleTest {
    private val time = Instant.parse("2020-01-01T00:00:00Z")

    @Test fun measuredIntegerAndTimestampArePreserved() {
        assertEquals(MeasuredHeartRate(time, 123), measuredSample(time, 123f))
    }

    @Test fun missingOrInvalidValuesNeverBecomeSyntheticHeartRate() {
        listOf(null, Float.NaN, Float.POSITIVE_INFINITY, 0f, -1f, 301f).forEach {
            assertNull(measuredSample(time, it))
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun fractionalMeasurementsAreNotSilentlyRounded() { measuredSample(time, 123.5f) }
}
