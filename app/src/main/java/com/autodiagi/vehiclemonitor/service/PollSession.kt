package com.autodiagi.vehiclemonitor.service

private const val ENGINE_START_CONFIRMATION_POLLS = 3

/** Resolve the destination once for both the readings and the warning history of a poll. */
internal inline fun sessionForPoll(
    activeId: Long?,
    storageReady: Boolean,
    hasReadings: Boolean,
    manual: Boolean,
    suppressAutomaticStart: Boolean,
    positiveRpmPolls: Int,
    start: () -> Long
): Long? {
    if (activeId != null) return activeId
    if (!storageReady || !hasReadings) return null
    if (!manual && (suppressAutomaticStart || positiveRpmPolls < ENGINE_START_CONFIRMATION_POLLS)) return null
    return start()
}
