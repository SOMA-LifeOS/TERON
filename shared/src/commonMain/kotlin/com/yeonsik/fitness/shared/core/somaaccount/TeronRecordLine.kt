package com.yeonsik.fitness.shared.core.somaaccount

import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.*
import kotlin.time.Instant

internal const val RECORD_PAGE_SIZE = 10

// Keep only a display projection in memory. Never write a server row into the device database.
internal data class RecordLine(val id: String, val day: LocalDate, val summary: String)

internal enum class RecordKind(val wire: String, val label: String) {
    WORKOUT("workout", "운동"), MEAL("meal", "식사"), WEIGHT("weight", "체중");

    fun line(id: String, row: JsonObject): RecordLine {
        require(row.getValue("kind").jsonPrimitive.content == wire)
        val day = LocalDate.parse(row.getValue("day").jsonPrimitive.content)
        Instant.parse(row.getValue("updated").jsonPrimitive.content)
        val record = row.getValue("snapshot").jsonObject.getValue("record").jsonObject
        fun text(key: String) = (record[key] as? JsonPrimitive)?.takeIf { it.isString }
            ?.content?.trim()?.takeIf { it.isNotEmpty() }?.take(160)
        fun amount(key: String): String? {
            val value = (record[key] as? JsonPrimitive)?.doubleOrNull ?: return null
            if (!value.isFinite() || value < 0.0) return null
            return value.toString().removeSuffix(".0")
        }
        val summary = when (this) {
            WORKOUT -> {
                val seconds = (record["duration_seconds"] as? JsonPrimitive)?.longOrNull
                val duration = when {
                    seconds == null || seconds <= 0 -> null
                    seconds < 60 -> "${seconds}초"
                    else -> "${seconds / 60}분"
                }
                listOfNotNull(text("exercise_name") ?: label, duration).joinToString(" · ")
            }
            MEAL -> listOfNotNull(text("menu") ?: label, amount("calories")?.let { "$it kcal" }).joinToString(" · ")
            WEIGHT -> amount("weight_kg")?.let { "$it kg" } ?: label
        }
        return RecordLine(id, day, summary)
    }
}
