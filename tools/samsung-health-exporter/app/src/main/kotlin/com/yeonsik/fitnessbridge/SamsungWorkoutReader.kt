package com.yeonsik.fitnessbridge

import android.app.Activity
import android.content.Context
import androidx.health.connect.client.records.ExerciseSessionRecord
import com.samsung.android.sdk.health.data.HealthDataService
import com.samsung.android.sdk.health.data.data.HealthDataPoint
import com.samsung.android.sdk.health.data.permission.AccessType
import com.samsung.android.sdk.health.data.permission.Permission
import com.samsung.android.sdk.health.data.request.DataType
import com.samsung.android.sdk.health.data.request.DataTypes
import com.samsung.android.sdk.health.data.request.InstantTimeFilter
import com.samsung.android.sdk.health.data.request.Ordering
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Samsung store access is read-only, including the heart-rate logs belonging to an exercise. */
class SamsungWorkoutReader(context: Context) {
    private val store = HealthDataService.getStore(context.applicationContext)
    private val permissions = setOf(Permission.of(DataTypes.EXERCISE, AccessType.READ))

    suspend fun hasPermissions() = store.getGrantedPermissions(permissions).containsAll(permissions)

    suspend fun requestPermissions(activity: Activity) {
        store.requestPermissions(permissions, activity)
    }

    suspend fun readWorkouts(date: LocalDate, zone: ZoneId): List<SourceWorkout> {
        check(hasPermissions()) { "삼성 헬스 운동 읽기 권한이 필요합니다." }
        val start = date.atStartOfDay(zone).toInstant()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant()
        val points = mutableListOf<HealthDataPoint>()
        val seenTokens = mutableSetOf<String>()
        var token: String? = null
        var pages = 0
        do {
            val builder = DataTypes.EXERCISE.readDataRequestBuilder
                .setInstantTimeFilter(InstantTimeFilter.of(start, end))
                .setOrdering(Ordering.ASC)
                .setPageSize(100)
            token?.let {
                check(seenTokens.add(it)) { "삼성 헬스 조회 페이지가 반복되어 중단했습니다." }
                builder.setPageToken(it)
            }
            val response = store.readData(builder.build())
            points += response.dataList
            token = response.pageToken
            pages++
        } while (token != null && pages < 100)
        check(token == null) { "삼성 헬스 기록을 끝까지 읽지 못해 중단했습니다." }
        check(points.map { it.uid }.distinct().size == points.size) { "원본 운동 ID가 중복되어 중단했습니다." }
        return points.map(::decode).sortedBy { it.start }
    }

    private fun decode(point: HealthDataPoint): SourceWorkout {
        val sessions = point.getValue(DataType.ExerciseType.SESSIONS).orEmpty()
        val typeName = (point.getValue(DataType.ExerciseType.EXERCISE_TYPE)
            ?: sessions.firstOrNull()?.exerciseType)?.name.orEmpty()
        val samples = sessions.flatMap { it.log.orEmpty() }
            .mapNotNull { measuredSample(it.timestamp, it.heartRate) }
        val updatedAt: Instant? = point.updateTime
        val customTitle = point.getValue(DataType.ExerciseType.CUSTOM_TITLE).orEmpty()
        return SourceWorkout(
            sourceId = point.uid,
            sourceVersion = updatedAt?.toEpochMilli()?.coerceAtLeast(0) ?: 0,
            start = requireNotNull(point.startTime),
            end = requireNotNull(point.endTime),
            startOffset = point.zoneOffset,
            endOffset = point.zoneOffset,
            title = customTitle.ifBlank { displayType(typeName) },
            exerciseType = healthConnectType(typeName),
            heartRate = samples,
        )
    }

    private fun displayType(type: String) = when (type) {
        "WEIGHT_MACHINE" -> "기구 운동"
        "WALKING" -> "걷기"
        "RUNNING", "TREADMILL", "TRACK_RUNNING" -> "달리기"
        else -> "Samsung Health 운동 ($type)"
    }

    private fun healthConnectType(type: String) = when (type) {
        "WEIGHT_MACHINE" -> ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING
        "WALKING" -> ExerciseSessionRecord.EXERCISE_TYPE_WALKING
        "RUNNING", "TREADMILL", "TRACK_RUNNING" -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
        else -> ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
    }
}

/** Null/invalid observations are missing data. Fractional values must not silently change. */
internal fun measuredSample(time: Instant, value: Float?): MeasuredHeartRate? {
    if (value == null || !value.isFinite() || value < 1f || value > 300f) return null
    val integer = value.toLong()
    require(integer.toFloat() == value) { "정수로 보존할 수 없는 심박 측정값이 있어 중단했습니다." }
    return MeasuredHeartRate(time, integer)
}
