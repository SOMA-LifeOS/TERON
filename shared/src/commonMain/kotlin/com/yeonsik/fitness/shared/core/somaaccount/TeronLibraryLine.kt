package com.yeonsik.fitness.shared.core.somaaccount

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.time.Instant

/** Display only. An archive entry is never a local food, workout or meal template. */
internal data class LibraryLine(val id: String, val title: String, val detail: String?, val updated: Instant)

internal enum class LibraryKind(val wire: String, val label: String) {
    FOOD("food", "식품"), ROUTINE("routine", "루틴"), TEMPLATE("template", "식사 구성");

    fun line(id: String, row: JsonObject): LibraryLine {
        require(row.getValue("kind").jsonPrimitive.content == wire)
        val title = row.text("title", 160).also { require(it.isNotBlank()) }
        val detail = if (row.getValue("detail") == JsonNull) null else row.text("detail", 240).ifBlank { null }
        val timestamp = row.getValue("updated").jsonPrimitive.content
        require(timestamp.endsWith("Z"))
        return LibraryLine(id, title, detail, Instant.parse(timestamp))
    }

    private fun JsonObject.text(name: String, limit: Int): String {
        val value = getValue(name).jsonPrimitive
        // Match the server's character limit even if a symbol uses a surrogate pair.
        require(value.isString && value.content.count { !it.isLowSurrogate() } <= limit)
        return value.content.trim()
    }
}
