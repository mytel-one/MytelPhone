package org.linphone.utils

internal object ReceiveAudioJitterBuffer {
    const val ACCOUNT_KEY = "mytel_audio_receive_jitter_ms"
    const val AUTOMATIC = 0
    const val MIN_MS = 20
    const val MAX_MS = 500

    fun isManualValue(value: Int): Boolean = value in MIN_MS..MAX_MS

    fun fromAccountValue(value: String?): Int {
        val milliseconds = value?.toIntOrNull() ?: return AUTOMATIC
        return if (isManualValue(milliseconds) && milliseconds.toString() == value) {
            milliseconds
        } else {
            AUTOMATIC
        }
    }

    fun parseManualInput(input: CharSequence): Int? {
        val text = input.trim()
        if (text.length !in 2..3) return null

        var milliseconds = 0
        for (character in text) {
            val digit = character.digitToIntOrNull() ?: return null
            milliseconds = milliseconds * 10 + digit
        }
        return milliseconds.takeIf(::isManualValue)
    }
}
