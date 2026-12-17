package com.example.kbell.device

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/** Says the coach's lines aloud in Russian. Safe to call from any thread. */
class VoiceCoach(context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val _lastSpoken = MutableStateFlow<String?>(null)

    /** The last line handed to the engine, shown on screen when the sound is off. */
    val lastSpoken: StateFlow<String?> = _lastSpoken.asStateFlow()

    @Volatile
    private var ready = false

    private var utteranceCounter = 0

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status -> onInit(status) }

    private fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            Log.w(TAG, "Text-to-speech is not available")
            return
        }
        when (tts.setLanguage(RUSSIAN)) {
            TextToSpeech.LANG_MISSING_DATA, TextToSpeech.LANG_NOT_SUPPORTED -> {
                Log.w(TAG, "Russian voice is not installed, using the default language")
                tts.language = Locale.getDefault()
            }
        }
        tts.setSpeechRate(1.05f)
        ready = true
    }

    /**
     * Speaks [text]. With [flush] the current utterance is interrupted, which keeps the
     * rep numbers in step with the movement.
     */
    fun speak(text: String, flush: Boolean = false) {
        if (text.isBlank()) return
        handler.post {
            if (!ready) return@post
            _lastSpoken.value = text
            val mode = if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            tts.speak(text, mode, Bundle(), "utt-${utteranceCounter++}")
        }
    }

    fun stop() {
        handler.post { tts.stop() }
    }

    fun shutdown() {
        tts.stop()
        tts.shutdown()
    }

    companion object {
        private const val TAG = "VoiceCoach"
        private val RUSSIAN = Locale("ru", "RU")
    }
}
