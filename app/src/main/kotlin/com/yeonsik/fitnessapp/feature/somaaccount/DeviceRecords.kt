package com.yeonsik.fitnessapp.feature.somaaccount

import android.content.Context
import android.database.Cursor
import com.yeonsik.fitnessapp.config.SupabaseConfig
import com.yeonsik.fitnessapp.config.SupabaseConfigStore
import com.yeonsik.fitnessapp.core.database.FitnessRoomDatabaseProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.time.Instant
import java.util.concurrent.Callable

// Only these projection columns leave Room. No credentials, route coordinates, notes or metadata.
private val projection = mapOf(
    "workout_records" to "workout_type category exercise_name duration_seconds total_volume_kg average_heart_rate created_at is_backfilled".split(" "),
    "meal_records" to "menu meal_kind calories protein_grams carbs_grams fat_grams created_at is_backfilled fulfillment_mode".split(" "),
    "weight_records" to "weight_kg created_at is_backfilled".split(" "),
    "workout_exercises" to "id order_index exercise_id exercise_name_snapshot ui_part primary_sub_part_snapshot equipment_snapshot record_type family_id preset_id canonical_variant_key visual_variant_key".split(" "),
    "workout_sets" to "id workout_exercise_id set_index target_reps actual_reps weight_kg volume_kg duration_seconds distance_meters rest_seconds assisted_weight_kg added_weight_kg is_completed rpe rir load_state input_load_value input_load_unit".split(" "),
    "cardio_sessions" to "activity_type status active_duration_ms distance_meters environment manual_distance_meters".split(" "),
    "meal_record_items" to "id food_id food_name_snapshot brand_snapshot food_kind_snapshot quantity unit basis_amount_snapshot basis_unit_snapshot portion_basis_snapshot nominal_servings_snapshot prep_state_snapshot calories protein_grams carbs_grams fat_grams sodium_mg saturated_fat_grams sugars_grams fiber_grams added_sugars_grams trans_fat_grams cholesterol_mg order_index".split(" "),
    "meal_record_item_components" to "id meal_record_item_id food_id food_name_snapshot brand_snapshot food_kind_snapshot quantity unit basis_amount_snapshot basis_unit_snapshot prep_state_snapshot consumed_fraction calories protein_grams carbs_grams fat_grams sodium_mg saturated_fat_grams sugars_grams fiber_grams added_sugars_grams trans_fat_grams cholesterol_mg order_index".split(" "),
    "meal_record_item_consumptions" to "id meal_record_item_id consumer_scope diner_count consumed_fraction share_method confidence".split(" "),
    "meal_record_item_nutrients" to "id meal_record_item_id nutrient_code amount unit".split(" "),
)

private fun Cursor.snapshot(columns: List<String>) = buildJsonObject {
    for (name in columns) {
        val i = getColumnIndexOrThrow(name)
        put(name, when (getType(i)) {
            Cursor.FIELD_TYPE_NULL -> JsonNull
            Cursor.FIELD_TYPE_INTEGER -> JsonPrimitive(getLong(i))
            Cursor.FIELD_TYPE_FLOAT -> JsonPrimitive(getDouble(i))
            Cursor.FIELD_TYPE_STRING -> JsonPrimitive(getString(i))
            else -> error("Unexpected source column")
        })
    }
}

private class Root(val kind: String, val id: String, val day: String, var updated: Instant, val record: JsonObject) {
    val children = mutableMapOf<String, MutableList<JsonObject>>()
    fun encode(tables: List<String>) = buildJsonObject {
        put("kind", kind)
        put("id", id)
        put("day", day)
        put("updated", updated.toString())
        put("snapshot", buildJsonObject {
            put("record", record)
            tables.forEach { put(it, JsonArray(children[it].orEmpty())) }
        })
    }
}

internal data class DeviceSnapshot(val source: String, val records: List<JsonObject>)

internal fun resolveSource(current: String, account: String?, verified: String?): String {
    // The app uses this exact owner for guest records. Never enumerate Room to find a likely user.
    if (verified == null) {
        if (current.isBlank()) return SupabaseConfig.DEFAULT_USER_ID
        if (account.isNullOrBlank() || '|' in current) throw MissingSource()
        return current
    }
    val link = verified.trim().split('|')
    if (account.isNullOrBlank() || link.size != 2 || link[0] != account || link[1].isBlank()) throw MissingSource()
    if (current.isNotBlank() && current != link[1]) throw MissingSource()
    return link[1]
}

internal class MissingSource : Exception()

internal class DeviceRecords(context: Context, private val accountId: () -> String?) {
    private val app = context.applicationContext
    // A legacy sign-out clears its user ID. Only a previously confirmed pair can
    // recover that source. Never pick the first user in Room or restore tokens.
    private val binding = android.util.AtomicFile(java.io.File(app.noBackupFilesDir, "teron-record-source-v1"))
    private fun owner() = synchronized(bindingLock) {
        val verified = try {
            binding.openRead().bufferedReader().use { it.readText() }
        } catch (e: java.io.FileNotFoundException) {
            if (binding.baseFile.exists()) throw e
            null
        }
        resolveSource(SupabaseConfigStore(app).load().userId, accountId(), verified)
    }

    private companion object { val bindingLock = Any() }

    suspend fun rememberSource(snapshot: DeviceSnapshot, expected: String) = withContext(Dispatchers.IO) {
        synchronized(bindingLock) {
            check(accountId() == expected && owner() == snapshot.source)
            if (!binding.baseFile.exists()) {
                val stream = binding.startWrite()
                try {
                    stream.write("$expected|${snapshot.source}".toByteArray())
                    binding.finishWrite(stream)
                } catch (e: Exception) {
                    binding.failWrite(stream)
                    throw e
                }
                check(binding.baseFile.isFile && owner() == snapshot.source)
            }
        }
    }
    suspend fun stillCurrent(snapshot: DeviceSnapshot) = withContext(Dispatchers.IO) { owner() == snapshot.source }

    suspend fun read(): DeviceSnapshot = withContext(Dispatchers.IO) {
        val user = owner()
        require(user.isNotBlank())
        val room = FitnessRoomDatabaseProvider.get(app)
        val records = room.runInTransaction(Callable {
            val db = room.openHelper.readableDatabase
            fun group(kind: String, tables: List<String>): List<JsonObject> {
                val roots = linkedMapOf<String, Root>()
                val table = kind + "_records"
                db.query("SELECT * FROM $table WHERE user_id=? AND deleted_at IS NULL ORDER BY date,id", arrayOf(user)).use { c ->
                    while (c.moveToNext()) {
                        val id = c.getString(c.getColumnIndexOrThrow("id"))
                        roots[id] = Root(kind, id, c.getString(c.getColumnIndexOrThrow("date")),
                            java.time.OffsetDateTime.parse(c.getString(c.getColumnIndexOrThrow("updated_at"))).toInstant(),
                            c.snapshot(projection.getValue(table)))
                    }
                }
                for (child in tables) {
                    val cardio = child == "cardio_sessions"
                    val query = when (child) {
                        "workout_sets" -> """SELECT s.*, e.record_id AS parent, e.deleted_at AS removed
                            FROM workout_sets s JOIN workout_exercises e
                            ON e.id=s.workout_exercise_id AND e.user_id=s.user_id WHERE s.user_id=? ORDER BY s.id"""
                        "workout_exercises", "cardio_sessions" ->
                            "SELECT *, record_id AS parent FROM $child WHERE user_id=? ORDER BY record_id" +
                                if (cardio) "" else ",id"
                        "meal_record_items" -> "SELECT *, meal_record_id AS parent FROM meal_record_items WHERE user_id=? ORDER BY id"
                        else -> """SELECT s.*, s.meal_record_id AS parent, i.deleted_at AS removed
                            FROM $child s JOIN meal_record_items i ON i.id=s.meal_record_item_id
                            AND i.user_id=s.user_id AND i.meal_record_id=s.meal_record_id WHERE s.user_id=? ORDER BY s.id"""
                    }
                    db.query(query, arrayOf(user)).use { c ->
                        while (c.moveToNext()) {
                            val root = roots[c.getString(c.getColumnIndexOrThrow("parent"))] ?: continue
                            val updated = if (cardio) Instant.ofEpochMilli(c.getLong(c.getColumnIndexOrThrow("updated_at_epoch_ms")))
                                else java.time.OffsetDateTime.parse(c.getString(c.getColumnIndexOrThrow("updated_at"))).toInstant()
                            root.updated = maxOf(root.updated, updated)
                            if (!cardio && !c.isNull(c.getColumnIndexOrThrow("deleted_at"))) continue
                            val removed = c.getColumnIndex("removed")
                            if (removed >= 0 && !c.isNull(removed)) continue
                            root.children.getOrPut(child) { mutableListOf() }.add(c.snapshot(projection.getValue(child)))
                        }
                    }
                }
                return roots.values.map { it.encode(tables) }
            }
            group("workout", listOf("workout_exercises", "workout_sets", "cardio_sessions")) +
                group("meal", listOf("meal_record_items", "meal_record_item_components",
                    "meal_record_item_consumptions", "meal_record_item_nutrients")) + group("weight", emptyList())
        })
        check(owner() == user)
        DeviceSnapshot(user, records)
    }
}
