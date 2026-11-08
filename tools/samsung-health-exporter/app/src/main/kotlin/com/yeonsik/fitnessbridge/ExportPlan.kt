package com.yeonsik.fitnessbridge

import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset

/** Only actual source observations enter this model. Missing heart rate is never interpolated. */
data class MeasuredHeartRate(val time: Instant, val bpm: Long)

data class SourceWorkout(
    val sourceId: String,
    val sourceVersion: Long,
    val start: Instant,
    val end: Instant,
    val startOffset: ZoneOffset?,
    val endOffset: ZoneOffset?,
    val title: String,
    val exerciseType: Int = ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT,
    val sourceDevice: Device? = null,
    val heartRate: List<MeasuredHeartRate>,
) {
    // Never let an exception or debug statement reveal a provider ID or raw heart-rate series.
    override fun toString() = "SourceWorkout(samples=${heartRate.size})"
}

data class ExportPlan(
    val exerciseClientId: String,
    val heartRateClientId: String,
    val exercise: ExerciseSessionRecord,
    val heartRate: HeartRateRecord,
    val excludedSamples: Int,
) {
    val records: List<Record> get() = listOf<Record>(exercise, heartRate)

    companion object {
        fun from(source: SourceWorkout): ExportPlan {
            require(source.sourceId.isNotBlank()) { "원본 운동 ID가 없어 중복 방지를 보장할 수 없습니다." }
            require(source.start < source.end) { "원본 운동의 시작·종료 구간이 유효하지 않습니다." }
            require(source.sourceVersion >= 0) { "원본 기록의 버전이 유효하지 않습니다." }
            val valid = source.heartRate.filter {
                it.time >= source.start && it.time <= source.end && it.bpm in 1L..300L
            }
            val grouped = valid.groupBy { it.time }
            require(grouped.values.none { rows -> rows.map { it.bpm }.distinct().size > 1 }) {
                "같은 시각에 서로 다른 심박 측정값이 있어 내보내기를 중단했습니다."
            }
            val samples = grouped.values.map { it.first() }.sortedBy { it.time }
            require(samples.isNotEmpty()) { "운동 구간의 실제 심박 표본이 없어 내보내기를 중단했습니다." }
            // Hash the actual stable provider ID. Never manufacture an identity from a time range.
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(source.sourceId.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            val exerciseId = "samsung-exercise-v1-$digest"
            val heartId = "samsung-exercise-heart-v1-$digest"
            fun metadata(clientId: String) = Metadata.unknownRecordingMethod(
                clientRecordId = clientId,
                clientRecordVersion = source.sourceVersion,
                device = source.sourceDevice,
            )
            return ExportPlan(
                exerciseClientId = exerciseId,
                heartRateClientId = heartId,
                exercise = ExerciseSessionRecord(
                    startTime = source.start,
                    startZoneOffset = source.startOffset,
                    endTime = source.end,
                    endZoneOffset = source.endOffset,
                    exerciseType = source.exerciseType,
                    title = source.title.ifBlank { "Samsung Health 운동" },
                    notes = "Samsung Health 원본 운동과 측정 심박을 복사했습니다. 원본 앱 기록은 유지됩니다.",
                    metadata = metadata(exerciseId),
                ),
                heartRate = HeartRateRecord(
                    startTime = source.start,
                    startZoneOffset = source.startOffset,
                    endTime = source.end,
                    endZoneOffset = source.endOffset,
                    samples = samples.map { HeartRateRecord.Sample(it.time, it.bpm) },
                    metadata = metadata(heartId),
                ),
                excludedSamples = source.heartRate.size - samples.size,
            )
        }
    }
}
