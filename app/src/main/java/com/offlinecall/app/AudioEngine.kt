package com.offlinecall.app

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import java.util.concurrent.LinkedBlockingQueue

class AudioEngine {

    interface Listener {
        fun onCapture(pcm: ByteArray)
    }

    var listener: Listener? = null
    var muted: Boolean = false

    private val SAMPLE_RATE = 16000
    private val CHANNEL = AudioFormat.CHANNEL_IN_MONO
    private val ENCODING = AudioFormat.ENCODING_PCM_16BIT
    private val BUFFER_SAMPLES = 1024
    private val BUFFER_BYTES = BUFFER_SAMPLES * 2

    @Volatile private var running = false
    private var recordThread: Thread? = null
    private var playThread: Thread? = null
    private var record: AudioRecord? = null
    private var track: AudioTrack? = null

    private val playQueue = LinkedBlockingQueue<ByteArray>()

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        running = true

        val minRec = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, ENCODING)
        val recBuf = maxOf(minRec, BUFFER_BYTES * 2)
        record = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE, CHANNEL, ENCODING, recBuf
        )
        record?.startRecording()

        val minPlay = AudioTrack.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, ENCODING
        )
        val playBuf = maxOf(minPlay, BUFFER_BYTES * 2)
        track = AudioTrack(
            AudioManager.STREAM_VOICE_CALL,
            SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, ENCODING,
            playBuf, AudioTrack.MODE_STREAM
        )
        track?.play()

        recordThread = Thread {
            val buf = ByteArray(BUFFER_BYTES)
            while (running) {
                val n = record?.read(buf, 0, buf.size) ?: -1
                if (n > 0 && !muted) {
                    val pcm = buf.copyOf(n)
                    listener?.onCapture(pcm)
                }
            }
        }.also { it.start() }

        playThread = Thread {
            while (running) {
                val pcm = try { playQueue.take() } catch (e: InterruptedException) { break }
                track?.write(pcm, 0, pcm.size)
            }
        }.also { it.start() }
    }

    fun onAudioReceived(pcm: ByteArray) {
        if (running) playQueue.offer(pcm)
    }

    fun stop() {
        running = false
        try { record?.stop() } catch (_: Exception) {}
        try { record?.release() } catch (_: Exception) {}
        try { track?.stop() } catch (_: Exception) {}
        try { track?.release() } catch (_: Exception) {}
        record = null
        track = null
        recordThread?.interrupt()
        playThread?.interrupt()
        recordThread = null
        playThread = null
        playQueue.clear()
        muted = false
    }
}
