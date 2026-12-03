package dev.caraalink.voice

import android.speech.SpeechRecognizer
import dev.caraalink.aa.AaMicCapture
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceControlRecoveryTest {

    @Test
    fun `voice recognizer retries once on phone mic after BT audio or client error`() {
        assertTrue(
            VoiceControlManager.shouldRetryOnPhoneMic(
                errorCode = SpeechRecognizer.ERROR_AUDIO,
                attemptedBtMic = true,
                alreadyRetried = false,
            ),
        )
        assertTrue(
            VoiceControlManager.shouldRetryOnPhoneMic(
                errorCode = SpeechRecognizer.ERROR_CLIENT,
                attemptedBtMic = true,
                alreadyRetried = false,
            ),
        )
        assertTrue(
            VoiceControlManager.shouldRetryOnPhoneMic(
                errorCode = SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                attemptedBtMic = true,
                alreadyRetried = false,
            ),
        )
        assertFalse(
            VoiceControlManager.shouldRetryOnPhoneMic(
                errorCode = SpeechRecognizer.ERROR_AUDIO,
                attemptedBtMic = false,
                alreadyRetried = false,
            ),
        )
        assertFalse(
            VoiceControlManager.shouldRetryOnPhoneMic(
                errorCode = SpeechRecognizer.ERROR_AUDIO,
                attemptedBtMic = true,
                alreadyRetried = true,
            ),
        )
        assertFalse(
            VoiceControlManager.shouldRetryOnPhoneMic(
                errorCode = SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
                attemptedBtMic = true,
                alreadyRetried = false,
            ),
        )
    }

    @Test
    fun `voice recognizer recreates instance after sticky client audio or busy errors`() {
        assertTrue(VoiceControlManager.shouldRecreateRecognizer(SpeechRecognizer.ERROR_CLIENT))
        assertTrue(VoiceControlManager.shouldRecreateRecognizer(SpeechRecognizer.ERROR_AUDIO))
        assertTrue(VoiceControlManager.shouldRecreateRecognizer(SpeechRecognizer.ERROR_RECOGNIZER_BUSY))
        assertFalse(VoiceControlManager.shouldRecreateRecognizer(SpeechRecognizer.ERROR_NO_MATCH))
        assertFalse(VoiceControlManager.shouldRecreateRecognizer(SpeechRecognizer.ERROR_SPEECH_TIMEOUT))
    }

    @Test
    fun `aa mic capture falls back to phone mic when BT SCO is silenced or zeroed`() {
        assertFalse(
            AaMicCapture.shouldFallbackToPhoneMic(
                usingBtMic = true,
                alreadySwitched = false,
                zeroPeakChunks = 20,
                isClientSilenced = false,
            ),
        )
        assertTrue(
            AaMicCapture.shouldFallbackToPhoneMic(
                usingBtMic = true,
                alreadySwitched = false,
                zeroPeakChunks = 60,
                isClientSilenced = false,
            ),
        )
        assertTrue(
            AaMicCapture.shouldFallbackToPhoneMic(
                usingBtMic = true,
                alreadySwitched = false,
                zeroPeakChunks = 0,
                isClientSilenced = true,
            ),
        )
        assertFalse(
            AaMicCapture.shouldFallbackToPhoneMic(
                usingBtMic = true,
                alreadySwitched = true,
                zeroPeakChunks = 90,
                isClientSilenced = true,
            ),
        )
        assertFalse(
            AaMicCapture.shouldFallbackToPhoneMic(
                usingBtMic = false,
                alreadySwitched = false,
                zeroPeakChunks = 90,
                isClientSilenced = true,
            ),
        )
    }
}
