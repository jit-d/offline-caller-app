package com.offlinecall.app

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper

class CellularCallMonitor(context: Context) {

    interface Listener {
        fun onCellularCallActive(active: Boolean)
    }

    var listener: Listener? = null
    var isActive: Boolean = false
        private set

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val main = Handler(Looper.getMainLooper())
    private var running = false

    private val poll = object : Runnable {
        override fun run() {
            if (!running) return
            val mode = audioManager.mode
            val nowActive = mode == AudioManager.MODE_IN_CALL ||
                    mode == AudioManager.MODE_IN_COMMUNICATION ||
                    mode == AudioManager.MODE_RINGTONE
            if (nowActive != isActive) {
                isActive = nowActive
                listener?.onCellularCallActive(nowActive)
            }
            main.postDelayed(this, 500)
        }
    }

    fun start() {
        if (running) return
        running = true
        main.post(poll)
    }

    fun stop() {
        running = false
        main.removeCallbacks(poll)
    }
}
