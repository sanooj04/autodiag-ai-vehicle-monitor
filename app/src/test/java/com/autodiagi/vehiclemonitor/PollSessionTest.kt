package com.autodiagi.vehiclemonitor

import com.autodiagi.vehiclemonitor.service.sessionForPoll
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PollSessionTest {
    @Test fun thirdPollWithNewWarningAndNextPollUseTheSameTrip() {
        var active: Long? = null
        var created = 0
        val destinations = (1..4).map { poll ->
            active = sessionForPoll(active, true, true, false, false, poll) {
                created++
                42L
            }
            active
        }
        assertEquals(listOf(null, null, 42L, 42L), destinations)
        assertEquals(1, created)
    }

    @Test fun manualStartOwnsFirstPollEvenWithAutomaticRecordingSuppressed() {
        assertEquals(17L, sessionForPoll(null, true, true, true, true, 0) { 17L })
    }

    @Test fun nonRecordingWarningsStayUnassigned() {
        assertNull(sessionForPoll(null, false, true, true, false, 3) { error("low storage") })
        assertNull(sessionForPoll(null, true, false, true, false, 3) { error("no samples") })
        assertNull(sessionForPoll(null, true, true, false, true, 4) { error("manual stop") })
    }
}
