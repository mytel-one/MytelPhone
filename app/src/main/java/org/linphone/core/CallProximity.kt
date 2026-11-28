package org.linphone.core

internal object CallProximity {
    fun canUseEarpiece(state: Call.State): Boolean = when (state) {
        Call.State.OutgoingInit, Call.State.OutgoingProgress, Call.State.OutgoingRinging,
        Call.State.OutgoingEarlyMedia, Call.State.Connected, Call.State.StreamsRunning,
        Call.State.Updating, Call.State.UpdatedByRemote, Call.State.Resuming -> true
        else -> false
    }

    fun shouldProtect(
        state: Call.State,
        videoEnabled: Boolean,
        videoDirection: MediaDirection,
        onEarpiece: Boolean
    ): Boolean = onEarpiece && canUseEarpiece(state) &&
        !(videoEnabled && videoDirection != MediaDirection.Inactive)
}
