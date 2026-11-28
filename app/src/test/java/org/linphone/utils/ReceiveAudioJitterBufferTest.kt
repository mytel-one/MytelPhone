package org.linphone.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReceiveAudioJitterBufferTest {
    @Test
    fun missingOrInvalidAccountValuesUseAutomatic() {
        listOf(null, "", "0", "19", "501", "-40", "80ms").forEach {
            assertEquals(0, ReceiveAudioJitterBuffer.fromAccountValue(it))
        }
    }

    @Test
    fun accountKeepsManualValueInSupportedRange() {
        assertEquals(20, ReceiveAudioJitterBuffer.fromAccountValue("20"))
        assertEquals(80, ReceiveAudioJitterBuffer.fromAccountValue("80"))
        assertEquals(500, ReceiveAudioJitterBuffer.fromAccountValue("500"))
    }

    @Test
    fun manualInputAcceptsPersianAndArabicIndicDigits() {
        assertEquals(80, ReceiveAudioJitterBuffer.parseManualInput(" ۸۰ "))
        assertEquals(125, ReceiveAudioJitterBuffer.parseManualInput("١٢٥"))
    }

    @Test
    fun manualInputRejectsEmptyUnsafeAndOutOfRangeValues() {
        listOf("", " ", "-60", "+60", "6.0", "8 0", "0", "19", "501", "999999999999999").forEach {
            assertNull(ReceiveAudioJitterBuffer.parseManualInput(it))
        }
    }
}
