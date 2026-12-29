package com.yeonsik.fitness.shared.feature.settings

import kotlin.time.Instant

/** Source IDs are opaque outside the explicitly supported writers. Never compare dates alone. */
object WorkoutSources {
    private val uuid = Regex("[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}")

    fun app(writer: String): String = when (writer) {
        "yeonsik.fitnessapp", "com.yeonsik.fitnessapp" -> "fitness"
        "FLEEK" -> "fleek"
        else -> writer
    }

    fun canonicalId(writer: String, id: String): String = when (app(writer)) {
        "fitness", "teron.ios" -> if (uuid.matches(id)) id.lowercase() else id
        "fleek" -> runCatching { Instant.parse(id).toString() }.getOrDefault(id)
        else -> id
    }
}

/**
 * One per local owner and write transaction. Seed with persisted identities (including deleted
 * records), then reserve each incoming identity before adding a session and its children.
 */
class WorkoutImportKeys {
    private val keys = mutableSetOf<Pair<String, String>>()

    fun reserve(writer: String, id: String): Boolean {
        require(writer.isNotBlank() && id.isNotBlank())
        return keys.add(WorkoutSources.app(writer) to WorkoutSources.canonicalId(writer, id))
    }
}
