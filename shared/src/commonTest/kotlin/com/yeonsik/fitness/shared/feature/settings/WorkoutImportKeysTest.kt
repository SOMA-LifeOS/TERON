package com.yeonsik.fitness.shared.feature.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WorkoutImportKeysTest {
    @Test fun androidAndIosFileRoundTripUsesTheSameFleekInstant() {
        val keys = WorkoutImportKeys()
        val stamp = "2026-11-22T00:00:00Z"
        assertTrue(keys.reserve("fleek", stamp))
        assertFalse(keys.reserve("FLEEK", "2026-11-22T09:00:00.000+09:00"))
        assertTrue(keys.reserve("fleek", "2026-11-22T00:00:00.001Z"))
        assertTrue(keys.reserve("other", stamp))
        assertTrue(WorkoutImportKeys().reserve("fleek", stamp))
    }

    @Test fun knownAliasesAndUuidCaseAreEquivalentOnlyWithinTheSameWriter() {
        val keys = WorkoutImportKeys()
        val uuid = "01122ffe-98ac-4ec3-928f-139171331f5d"
        assertTrue(keys.reserve("fitness", uuid))
        assertFalse(keys.reserve("com.yeonsik.fitnessapp", uuid.uppercase()))
        assertFalse(keys.reserve("yeonsik.fitnessapp", uuid))
        assertTrue(keys.reserve("teron.ios", uuid))
        assertFalse(keys.reserve("teron.ios", uuid.uppercase()))
        assertTrue(keys.reserve("other", uuid.uppercase()))
        assertTrue(keys.reserve("other", uuid))
        assertEquals("AbC", WorkoutSources.canonicalId("fitness", "AbC"))
    }
}
