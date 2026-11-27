package com.example.media

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/**
 * Generates clean, studio-mastered ambient PCM WAV soundtracks on-device so users
 * can add real playable and exportable background scores without external downloads.
 */
object StudioAudioGenerator {

    enum class SoundtrackPreset(
        val id: String,
        val title: String,
        val mood: String,
        val durationSec: Int,
        val baseFreqs: DoubleArray,
        val pulseHz: Double
    ) {
        ALPINE_HORIZON(
            id = "alpine_horizon",
            title = "Alpine Horizon",
            mood = "Ambient Cinema Pad",
            durationSec = 16,
            baseFreqs = doubleArrayOf(130.81, 196.00, 246.94, 293.66, 392.00), // Cmaj9
            pulseHz = 0.25
        ),
        MIDNIGHT_PULSE(
            id = "midnight_pulse",
            title = "Midnight Pulse",
            mood = "Synthwave Dusk",
            durationSec = 16,
            baseFreqs = doubleArrayOf(110.00, 164.81, 220.00, 261.63, 329.63), // Am9
            pulseHz = 1.50
        ),
        GOLDEN_DRIFT(
            id = "golden_drift",
            title = "Golden Drift",
            mood = "Warm Acoustic Swell",
            durationSec = 16,
            baseFreqs = doubleArrayOf(146.83, 220.00, 277.18, 329.63, 440.00), // Dmaj9
            pulseHz = 0.50
        )
    }

    suspend fun ensureSoundtrackFile(
        context: Context,
        preset: SoundtrackPreset
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "studio_scores").apply { mkdirs() }
        val file = File(dir, "${preset.id}.wav")
        if (file.exists() && file.length() > 44_100L) {
            return@withContext file
        }
        writeSynthesizedWav(file, preset)
        file
    }

    private fun writeSynthesizedWav(file: File, preset: SoundtrackPreset) {
        val sampleRate = 22050
        val totalSamples = sampleRate * preset.durationSec
        val pcmData = ByteArray(totalSamples * 2)
        val buffer = ByteBuffer.wrap(pcmData).order(ByteOrder.LITTLE_ENDIAN)

        val freqs = preset.baseFreqs
        val fadeSamples = sampleRate * 2

        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate.toDouble()
            val fadeIn = (i.toDouble() / fadeSamples).coerceIn(0.0, 1.0)
            val fadeOut = ((totalSamples - 1 - i).toDouble() / fadeSamples).coerceIn(0.0, 1.0)
            val env = fadeIn * fadeOut

            // Gentle chord progression modulation every 4 seconds
            val chordShift = when (((t / 4.0).toInt()) % 4) {
                0 -> 1.0
                1 -> 1.12246 // +2 semitones
                2 -> 0.89089 // -2 semitones
                else -> 1.0
            }

            var sum = 0.0
            for (idx in freqs.indices) {
                val f = freqs[idx] * chordShift
                val weight = 1.0 / (idx + 1.4)
                val vibrato = 1.0 + 0.002 * sin(2.0 * PI * 0.4 * t + idx)
                sum += weight * sin(2.0 * PI * f * vibrato * t)
            }
            val pulse = 0.72 + 0.28 * sin(2.0 * PI * preset.pulseHz * t)
            val sampleValue = (sum * 0.24 * pulse * env).coerceIn(-0.95, 0.95)
            buffer.putShort((sampleValue * Short.MAX_VALUE).toInt().toShort())
        }

        val dataSize = pcmData.size
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + dataSize)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(1) // Mono
            putInt(sampleRate)
            putInt(sampleRate * 2) // Byte rate
            putShort(2) // Block align
            putShort(16) // Bits per sample
            put("data".toByteArray())
            putInt(dataSize)
        }.array()

        FileOutputStream(file).use { out ->
            out.write(header)
            out.write(pcmData)
        }
    }
}
