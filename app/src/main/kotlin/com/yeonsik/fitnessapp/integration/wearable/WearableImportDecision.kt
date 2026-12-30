package com.yeonsik.fitnessapp.integration.wearable

enum class WearableImportAction {
    ADD, LINK, ADD_SAMPLES, ALREADY_SAVED, CONFLICT
}

/**
 * Observations remain attached to their writer. A mirrored copy can be skipped,
 * never used to move a link or to replace a different writer's measurements.
 */
internal fun wearableImportAction(
    incoming: WearableWorkout, target: String?, saved: List<WearableWorkout>
): WearableImportAction {
    val existing = saved.firstOrNull { it.origin == incoming.origin && it.providerId == incoming.providerId }
    val atStart = saved.filter { it.start == incoming.start && it.exerciseType == incoming.exerciseType }
    if (existing == null) {
        if (atStart.isEmpty()) return WearableImportAction.ADD
        val equivalent = atStart.singleOrNull()?.takeIf {
            it.end == incoming.end && it.samples == incoming.samples &&
                (incoming.samples.isNotEmpty() || it.title == incoming.title)
        }
        if (equivalent == null || (target != null && equivalent.linkedRecordId != target))
            return WearableImportAction.CONFLICT
        return WearableImportAction.ALREADY_SAVED
    }
    if (existing.start != incoming.start || existing.end != incoming.end ||
        existing.exerciseType != incoming.exerciseType ||
        (target != null && existing.linkedRecordId != null && target != existing.linkedRecordId)) {
        return WearableImportAction.CONFLICT
    }
    // A later provider read can omit samples if permissions changed or history is incomplete.
    val prior = existing.samples.associateBy { it.time }
    val incomingByTime = incoming.samples.associateBy { it.time }
    if (incoming.samples.any { prior[it.time]?.bpm?.let { previous -> previous != it.bpm } == true })
        return WearableImportAction.CONFLICT
    if (incomingByTime.keys.any { it !in prior }) return WearableImportAction.ADD_SAMPLES
    if (target != null && existing.linkedRecordId == null) return WearableImportAction.LINK
    return WearableImportAction.ALREADY_SAVED
}
