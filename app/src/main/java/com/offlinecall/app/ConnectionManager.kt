package com.offlinecall.app

import android.os.Handler
import android.os.Looper
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue

class ConnectionManager {

    interface Listener {
        fun onConnected(peerName: String?)
        fun onDisconnected()
        fun onMessage(type: MsgType)
        fun onAudio(pcm: ByteArray)
    }

    var listener: Listener? = null

    private val main = Handler(Looper.getMainLooper())

    @Volatile private var socket: Socket? = null
    @Volatile private var server: ServerSocket? = null
    @Volatile private var running = false
    private var readerThread: Thread? = null
    private var acceptThread: Thread? = null
    private var writerThread: Thread? = null

    private val writeQueue = LinkedBlockingQueue<ByteArray>()

    var connected: Boolean = false
        private set

    @Volatile private var lastHeardAt: Long = 0L
    private val heartbeat = object : Runnable {
        override fun run() {
            if (!running || !connected) return
            val since = System.currentTimeMillis() - lastHeardAt
            if (since > 6000L) {
                connected = false
                main.post { listener?.onDisconnected() }
                return
            }
            send(MsgType.PING)
            main.postDelayed(this, 2000L)
        }
    }

    private val PORT = 8988

    fun startAsGroupOwner() {
        stop()
        running = true
        acceptThread = Thread {
            try {
                val ss = ServerSocket(PORT)
                server = ss
                val s = ss.accept()
                socket = s
                connected = true
                lastHeardAt = System.currentTimeMillis()
                startWriter(s)
                main.post { listener?.onConnected(null) }
                startReader(s)
                main.post(heartbeat)
            } catch (e: IOException) {
                if (running) main.post { listener?.onDisconnected() }
            }
        }.also { it.start() }
    }

    fun connectToGroupOwner(address: InetAddress) {
        stop()
        running = true
        acceptThread = Thread {
            try {
                val s = Socket(address, PORT)
                socket = s
                connected = true
                lastHeardAt = System.currentTimeMillis()
                startWriter(s)
                main.post { listener?.onConnected(null) }
                startReader(s)
                main.post(heartbeat)
            } catch (e: IOException) {
                if (running) main.post { listener?.onDisconnected() }
            }
        }.also { it.start() }
    }

    private fun startWriter(s: Socket) {
        writerThread = Thread {
            try {
                val out = DataOutputStream(s.getOutputStream())
                while (running) {
                    val frame = writeQueue.take()
                    out.write(frame)
                    out.flush()
                }
            } catch (e: InterruptedException) {
            } catch (e: IOException) {
                connected = false
                main.post { listener?.onDisconnected() }
            }
        }.also { it.start() }
    }

    private fun startReader(s: Socket) {
        readerThread = Thread {
            try {
                val input = DataInputStream(s.getInputStream())
                while (running) {
                    val lenBytes = ByteArray(4)
                    input.readFully(lenBytes)
                    val len = ControlFraming.readLength(lenBytes)
                    if (len <= 0 || len > 1_000_000) break
                    val body = ByteArray(len)
                    input.readFully(body)
                    lastHeardAt = System.currentTimeMillis()
                    val type = MsgType.fromId(body[0]) ?: continue
                    if (type == MsgType.AUDIO) {
                        val pcm = body.copyOfRange(1, body.size)
                        main.post { listener?.onAudio(pcm) }
                    } else {
                        main.post { listener?.onMessage(type) }
                    }
                }
            } catch (e: IOException) {
            } finally {
                if (connected) {
                    connected = false
                    main.post { listener?.onDisconnected() }
                }
            }
        }.also { it.start() }
    }

    fun send(type: MsgType, payload: ByteArray = ByteArray(0)) {
        if (!connected) return
        writeQueue.offer(ControlFraming.encode(type, payload))
    }

    fun stop() {
        running = false
        connected = false
        main.removeCallbacks(heartbeat)
        try { socket?.close() } catch (_: IOException) {}
        try { server?.close() } catch (_: IOException) {}
        socket = null
        server = null
        writeQueue.clear()
        readerThread?.interrupt()
        acceptThread?.interrupt()
        writerThread?.interrupt()
        readerThread = null
        acceptThread = null
        writerThread = null
    }
}
