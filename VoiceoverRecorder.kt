package com.example.media

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

class VoiceoverRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var currentFile: File? = null
    private var startedAtMs: Long = 0L

    val isRecording: Boolean
        get() = recorder != null

    fun startRecording(): Result<File> = runCatching {
        stopAndReleaseSilent()
        val dir = File(context.filesDir, "voiceovers").apply { mkdirs() }
        val file = File(dir, "vo_${System.currentTimeMillis()}.m4a")
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        mr.apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioEncodingBitRate(128_000)
            setAudioSamplingRate(44_100)
            setOutputFile(file.absolutePath)
            prepare()
            start()
        }
        recorder = mr
        currentFile = file
        startedAtMs = System.currentTimeMillis()
        file
    }

    fun getNormalizedAmplitude(): Float {
        val amp = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
        return (amp.toFloat() / 24000f).coerceIn(0f, 1f)
    }

    fun stopRecording(): Pair<File, Long>? {
        val file = currentFile ?: return null
        val duration = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(800L)
        val ok = runCatching {
            recorder?.stop()
            true
        }.getOrDefault(false)
        stopAndReleaseSilent()
        return if (ok && file.exists() && file.length() > 512L) {
            file to duration
        } else {
            runCatching { file.delete() }
            null
        }
    }

    fun cancelRecording() {
        val file = currentFile
        stopAndReleaseSilent()
        runCatching { file?.delete() }
    }

    private fun stopAndReleaseSilent() {
        runCatching { recorder?.release() }
        recorder = null
        currentFile = null
    }
}
