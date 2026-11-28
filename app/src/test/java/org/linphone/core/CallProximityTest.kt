package org.linphone.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallProximityTest {
    @Test
    fun audioOnlyEarpieceIsProtectedEvenWithDefaultVideoDirection() {
        for (state in listOf(Call.State.OutgoingRinging, Call.State.Connected, Call.State.StreamsRunning, Call.State.Updating)) {
            assertTrue(CallProximity.shouldProtect(state, false, MediaDirection.SendRecv, true))
        }
    }

    @Test
    fun activeVideoAndHandsFreeRoutesKeepControlsAvailable() {
        for (direction in listOf(MediaDirection.SendRecv, MediaDirection.SendOnly, MediaDirection.RecvOnly)) {
            assertFalse(CallProximity.shouldProtect(Call.State.StreamsRunning, true, direction, true))
        }
        assertTrue(CallProximity.shouldProtect(Call.State.StreamsRunning, true, MediaDirection.Inactive, true))
        for (state in listOf(Call.State.OutgoingInit, Call.State.OutgoingRinging, Call.State.StreamsRunning)) {
            assertFalse(CallProximity.shouldProtect(state, false, MediaDirection.Inactive, false))
        }
    }

    @Test
    fun unansweredPausedAndEndedCallsDoNotHoldTheDisplay() {
        for (state in listOf(Call.State.IncomingReceived, Call.State.IncomingEarlyMedia, Call.State.Paused, Call.State.End, Call.State.Released, Call.State.Error)) {
            assertFalse(CallProximity.shouldProtect(state, false, MediaDirection.Inactive, true))
        }
    }
}
