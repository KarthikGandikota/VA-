package com.example.va.speech

import kotlin.math.sqrt

object VoiceActivity {
    fun hasSpeech(samples: FloatArray, threshold: Float = 0.02f): Boolean {
        if (samples.isEmpty()) return false
        var sum = 0.0
        for (sample in samples) sum += sample * sample
        val rms = sqrt(sum / samples.size).toFloat()
        return rms >= threshold
    }

    fun containsWakeWord(transcript: String, wakeWord: String = "hey va"): Boolean {
        return transcript.lowercase().contains(wakeWord)
    }
}
