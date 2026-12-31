package com.yeonsik.fitnessbridge

import android.content.Context
import android.content.pm.PackageManager
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Instant
import kotlin.reflect.KClass

/** Add/update only this utility's stable client IDs. No delete API or Fitness database access. */
class HealthConnectExporter(context: Context) {
    private val ownPackage = context.packageName
    private val packageManager = context.packageManager
    private val client = HealthConnectClient.getOrCreate(context)

    val permissions = setOf(
        HealthPermission.getReadPermission(ExerciseSessionRecord::class),
        HealthPermission.getReadPermission(HeartRateRecord::class),
        HealthPermission.getWritePermission(ExerciseSessionRecord::class),
        HealthPermission.getWritePermission(HeartRateRecord::class),
    )

    suspend fun hasPermissions() = client.permissionController.getGrantedPermissions().containsAll(permissions)

    data class Verification(val exerciseCount: Int, val sampleCount: Int, val excludedSamples: Int)

    suspend fun export(plan: ExportPlan): Verification {
        check(hasPermissions()) { "Health Connect 운동·심박 읽기/쓰기 권한이 필요합니다." }
        // Samsung could re-import our copy and turn it into another source workout.
        val reverseRead = listOf(
            HealthPermission.getReadPermission(ExerciseSessionRecord::class),
            HealthPermission.getReadPermission(HeartRateRecord::class),
        ).any { packageManager.checkPermission(it, "com.sec.android.app.shealth") == PackageManager.PERMISSION_GRANTED }
        if (reverseRead) throw ExportSafetyException(
            "중복 방지를 위해 삼성 헬스의 Health Connect 설정에서 운동·심박 읽기를 끈 뒤 다시 시도하세요.",
        )
        val start = plan.exercise.startTime
        val end = plan.exercise.endTime
        val before = readAll(ExerciseSessionRecord::class, start, end)
        if (before.any { it.metadata.dataOrigin.packageName != ownPackage }) throw ExportSafetyException(
            "같은 구간에 다른 앱의 운동이 있어 중복 방지를 위해 내보내기를 중단했습니다.",
        )
        client.insertRecords(plan.records)
        val exercises = readAll(ExerciseSessionRecord::class, start, end).filter {
            it.metadata.dataOrigin.packageName == ownPackage &&
                it.metadata.clientRecordId == plan.exerciseClientId
        }
        val hearts = readAll(HeartRateRecord::class, start, end).filter {
            it.metadata.dataOrigin.packageName == ownPackage &&
                it.metadata.clientRecordId == plan.heartRateClientId
        }
        check(exercises.size == 1 && hearts.size == 1) { "쓰기 후 운동·심박 기록 수 검증이 일치하지 않습니다." }
        check(exercises.single().startTime == start && exercises.single().endTime == end) {
            "쓰기 후 운동 시각이 원본과 일치하지 않습니다."
        }
        check(hearts.single().samples == plan.heartRate.samples) {
            "쓰기 후 심박 표본이 원본과 일치하지 않습니다."
        }
        return Verification(exercises.size, hearts.single().samples.size, plan.excludedSamples)
    }

    private suspend fun <T : Record> readAll(type: KClass<T>, start: Instant, end: Instant): List<T> {
        val rows = mutableListOf<T>()
        var page: String? = null
        var pages = 0
        do {
            val response = client.readRecords(ReadRecordsRequest(
                recordType = type,
                timeRangeFilter = TimeRangeFilter.between(start, end),
                pageToken = page,
            ))
            rows += response.records
            page = response.pageToken
            pages++
        } while (page != null && pages < 100)
        check(page == null) { "조회가 끝나지 않아 중복 여부를 검증할 수 없습니다." }
        return rows
    }
}

/** Only our fixed safety messages may be shown; SDK exception details stay private. */
internal class ExportSafetyException(message: String) : IllegalStateException(message)
