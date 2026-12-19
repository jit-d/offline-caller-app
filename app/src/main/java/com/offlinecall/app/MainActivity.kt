package com.offlinecall.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioManager
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pGroup
import android.net.wifi.p2p.WifiP2pInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

class MainActivity : Activity(), WifiDirectManager.Listener {

    private lateinit var statusText: TextView
    private lateinit var peerText: TextView
    private lateinit var callButton: Button
    private lateinit var keepTryingSwitch: Switch
    private lateinit var peerListContainer: LinearLayout
    private lateinit var wifiDirect: WifiDirectManager
    private val connection = ConnectionManager()
    private val audio = AudioEngine()
    private lateinit var cellular: CellularCallMonitor

    private lateinit var idleContainer: LinearLayout
    private lateinit var ringingContainer: LinearLayout
    private lateinit var inCallContainer: LinearLayout

    private lateinit var ringPeerText: TextView
    private lateinit var acceptButton: Button
    private lateinit var declineButton: Button
    private lateinit var hangUpButton: Button
    private lateinit var muteButton: Button
    private lateinit var speakerButton: Button
    private lateinit var callTimerText: TextView
    private lateinit var inCallPeerText: TextView

    private var inCall = false
    private var ringing = false
    private var peers: List<WifiP2pDevice> = emptyList()

    private var peerName: String = "peer"
    private var callStartedAt: Long = 0L
    private var speakerOn = false

    private val main = Handler(Looper.getMainLooper())
    private val timerRunnable = object : Runnable {
        override fun run() {
            if (inCall) {
                val elapsed = (System.currentTimeMillis() - callStartedAt) / 1000
                callTimerText.text = String.format("%02d:%02d", elapsed / 60, elapsed % 60)
                main.postDelayed(this, 500)
            }
        }
    }

    private var keepTryingOn = false

    private val retryRunnable = object : Runnable {
        override fun run() {
            if (!keepTryingOn) return
            if (connection.connected) return
            if (wifiDirect.isHandshakeInFlight()) {
                main.postDelayed(this, 5000L)
                return
            }
            statusText.text = "●  Searching for peer…"
            wifiDirect.startDiscovery(connection.connected)
            main.postDelayed(this, 30000L)
        }
    }

    private val PERM_REQUEST = 100

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        wifiDirect = WifiDirectManager(this)
        wifiDirect.listener = this
        wifiDirect.start()

        cellular = CellularCallMonitor(this)
        cellular.listener = object : CellularCallMonitor.Listener {
            override fun onCellularCallActive(active: Boolean) {
                if (active) {
                    statusText.text = "●  Phone call active — app call blocked"
                    if (inCall) {
                        connection.send(MsgType.CALL_ENDED)
                        inCall = false
                        ringing = false
                        showIdle()
                    }
                }
            }
        }
        cellular.start()

        connection.listener = object : ConnectionManager.Listener {
            override fun onConnected(peerName: String?) {
                if (!peerName.isNullOrBlank()) this@MainActivity.peerName = peerName
                else wifiDirect.lastKnownPeerName?.let { this@MainActivity.peerName = it }
                peerText.text = "Peer: ${this@MainActivity.peerName}"
                statusText.text = "●  Connected — ready"
                callButton.isEnabled = true
                main.removeCallbacks(retryRunnable)
            }
            override fun onDisconnected() {
                wifiDirect.isConnecting = false
                peerText.text = "Peer: —"
                statusText.text = "●  Disconnected — searching…"
                callButton.isEnabled = false
                callButton.text = "CALL"
                inCall = false
                ringing = false
                showIdle()
                if (keepTryingOn) {
                    main.removeCallbacks(retryRunnable)
                    main.postDelayed(retryRunnable, 3000L)
                }
            }
            override fun onMessage(type: MsgType) { handleMessage(type) }
            override fun onAudio(pcm: ByteArray) { audio.onAudioReceived(pcm) }
        }

        audio.listener = object : AudioEngine.Listener {
            override fun onCapture(pcm: ByteArray) {
                connection.send(MsgType.AUDIO, pcm)
            }
        }

        window.statusBarColor = Color.rgb(12, 18, 32)
        window.navigationBarColor = Color.rgb(12, 18, 32)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
            setBackgroundColor(Color.rgb(12, 18, 32))
        }

        // ---- IDLE ----
        idleContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val logo = TextView(this).apply {
            text = "◉"
            textSize = 44f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(65, 220, 160))
        }
        val title = TextView(this).apply {
            text = "OFFLINE CALLER"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
        }
        val subtitle = TextView(this).apply {
            text = "Talk nearby. No SIM. No Internet."
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(6), 0, dp(18))
        }
        statusText = TextView(this).apply {
            text = "●  Not connected"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(255, 190, 90))
            setPadding(dp(8), dp(10), dp(8), dp(10))
        }
        peerText = TextView(this).apply {
            text = "Peer: —"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(4), 0, dp(8))
        }
        peerListContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(10))
        }
        callButton = Button(this).apply {
            text = "CALL"
            textSize = 15f
            isEnabled = false
            setOnClickListener { onCallButtonTap() }
        }
        keepTryingSwitch = Switch(this).apply {
            text = "KEEP TRYING (auto-reconnect)"
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(dp(8), dp(10), dp(8), dp(10))
            setOnCheckedChangeListener { _, isChecked ->
                keepTryingOn = isChecked
                if (isChecked) {
                    ensurePermissionsThenDiscover()
                    main.removeCallbacks(retryRunnable)
                    main.postDelayed(retryRunnable, 30000L)
                } else {
                    main.removeCallbacks(retryRunnable)
                    wifiDirect.stopDiscovery()
                    statusText.text = "●  Keep Trying OFF"
                }
            }
        }
        val info = TextView(this).apply {
            text = "PRIVATE TWO-PERSON CALLING\n\n" +
                "• Wi-Fi Direct connection\n" +
                "• No mobile network required\n" +
                "• Ring, accept, talk, hang up\n" +
                "• Auto-reconnect when separated"
            textSize = 13f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(20), dp(8), dp(10))
            setLineSpacing(dp(4).toFloat(), 1f)
        }

        idleContainer.addView(logo)
        idleContainer.addView(title)
        idleContainer.addView(subtitle)
        idleContainer.addView(statusText)
        idleContainer.addView(peerText)
        idleContainer.addView(peerListContainer)
        idleContainer.addView(callButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { height = dp(52); bottomMargin = dp(10) })
        idleContainer.addView(keepTryingSwitch, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) })
        idleContainer.addView(info)

        // ---- RINGING ----
        ringingContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = LinearLayout.GONE
        }
        val ringText = TextView(this).apply {
            text = "Incoming call"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(20), 0, dp(8))
        }
        ringPeerText = TextView(this).apply {
            text = "peer"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(4), 0, dp(24))
        }
        acceptButton = Button(this).apply {
            text = "ACCEPT"
            textSize = 16f
            setOnClickListener {
                connection.send(MsgType.CALL_ACCEPTED)
                ringing = false
                startInCall()
            }
        }
        declineButton = Button(this).apply {
            text = "DECLINE"
            textSize = 16f
            setOnClickListener {
                connection.send(MsgType.CALL_DECLINED)
                ringing = false
                showIdle()
            }
        }
        ringingContainer.addView(ringText)
        ringingContainer.addView(ringPeerText)
        ringingContainer.addView(acceptButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { height = dp(56); bottomMargin = dp(12) })
        ringingContainer.addView(declineButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { height = dp(56) })

        // ---- IN CALL ----
        inCallContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = LinearLayout.GONE
        }
        inCallPeerText = TextView(this).apply {
            text = "In call with peer"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(0, dp(20), 0, dp(4))
        }
        callTimerText = TextView(this).apply {
            text = "00:00"
            textSize = 28f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(65, 220, 160))
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(4), 0, dp(24))
        }
        muteButton = Button(this).apply {
            text = "MUTE"
            textSize = 15f
            setOnClickListener {
                audio.muted = !audio.muted
                muteButton.text = if (audio.muted) "UNMUTE" else "MUTE"
            }
        }
        speakerButton = Button(this).apply {
            text = "SPEAKER OFF"
            textSize = 15f
            setOnClickListener {
                speakerOn = !speakerOn
                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                am.isSpeakerphoneOn = speakerOn
                speakerButton.text = if (speakerOn) "SPEAKER ON" else "SPEAKER OFF"
            }
        }
        hangUpButton = Button(this).apply {
            text = "HANG UP"
            textSize = 16f
            setOnClickListener {
                connection.send(MsgType.CALL_ENDED)
                inCall = false
                showIdle()
            }
        }
        inCallContainer.addView(inCallPeerText)
        inCallContainer.addView(callTimerText)
        inCallContainer.addView(muteButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { height = dp(52); bottomMargin = dp(10) })
        inCallContainer.addView(speakerButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { height = dp(52); bottomMargin = dp(10) })
        inCallContainer.addView(hangUpButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { height = dp(56) })

        root.addView(idleContainer)
        root.addView(ringingContainer)
        root.addView(inCallContainer)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(12, 18, 32))
            isFillViewport = true
            addView(root)
        }
        setContentView(scroll)
    }

    private fun startInCall() {
        inCall = true
        callStartedAt = System.currentTimeMillis()
        inCallPeerText.text = "In call with $peerName"
        callTimerText.text = "00:00"
        muteButton.text = "MUTE"
        audio.muted = false
        showInCall()
        main.post(timerRunnable)
    }

    private fun showIdle() {
        audio.stop()
        main.removeCallbacks(timerRunnable)
        idleContainer.visibility = LinearLayout.VISIBLE
        ringingContainer.visibility = LinearLayout.GONE
        inCallContainer.visibility = LinearLayout.GONE
    }

    private fun showRinging() {
        idleContainer.visibility = LinearLayout.GONE
        ringingContainer.visibility = LinearLayout.VISIBLE
        inCallContainer.visibility = LinearLayout.GONE
    }

    private fun showInCall() {
        idleContainer.visibility = LinearLayout.GONE
        ringingContainer.visibility = LinearLayout.GONE
        inCallContainer.visibility = LinearLayout.VISIBLE
        audio.start()
    }

    private fun requiredPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.NEARBY_WIFI_DEVICES,
                Manifest.permission.RECORD_AUDIO
            )
        } else {
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.RECORD_AUDIO
            )
        }
    }

    private fun hasDiscoveryPermissions(): Boolean {
        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return perms.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    }

    private fun hasPermissions(): Boolean {
        return requiredPermissions().all {
            checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun ensurePermissionsThenDiscover() {
        if (hasDiscoveryPermissions()) {
            statusText.text = "●  Searching for peer…"
            wifiDirect.startDiscovery()
        } else {
            requestPermissions(requiredPermissions(), PERM_REQUEST)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERM_REQUEST) {
            if (hasDiscoveryPermissions()) {
                statusText.text = "●  Searching for peer…"
                wifiDirect.startDiscovery()
            } else {
                statusText.text = "●  Discovery permission denied"
                keepTryingSwitch.isChecked = false
            }
        }
    }

    private fun onCallButtonTap() {
        if (!connection.connected) return
        if (cellular.isActive) {
            statusText.text = "●  Can't call — phone call active"
            return
        }
        if (!inCall) {
            statusText.text = "●  Ringing…"
            callButton.isEnabled = false
            callButton.text = "CANCEL"
            connection.send(MsgType.CALL_REQUEST)
        } else {
            connection.send(MsgType.CALL_ENDED)
            inCall = false
            callButton.text = "CALL"
            statusText.text = "●  Connected — ready"
        }
    }

    private fun handleMessage(type: MsgType) {
        when (type) {
            MsgType.CALL_REQUEST -> {
                if (cellular.isActive) {
                    connection.send(MsgType.CALL_BUSY)
                } else {
                    ringing = true
                    ringPeerText.text = peerName
                    showRinging()
                }
            }
            MsgType.CALL_ACCEPTED -> {
                startInCall()
            }
            MsgType.CALL_DECLINED -> {
                statusText.text = "●  Call declined"
                callButton.isEnabled = true
                callButton.text = "CALL"
            }
            MsgType.CALL_BUSY -> {
                statusText.text = "●  Busy"
                callButton.isEnabled = true
                callButton.text = "CALL"
            }
            MsgType.CALL_ENDED -> {
                inCall = false
                ringing = false
                callButton.isEnabled = true
                callButton.text = "CALL"
                statusText.text = "●  Connected — ready"
                showIdle()
            }
            MsgType.PING -> connection.send(MsgType.PONG)
            MsgType.PONG -> {}
            MsgType.AUDIO -> {}
        }
    }

    override fun onPeersChanged(peers: List<WifiP2pDevice>) {
        this.peers = peers
        peerListContainer.removeAllViews()
        if (peers.isEmpty()) {
            val empty = TextView(this).apply {
                text = "No peers yet"
                textSize = 13f
                setTextColor(Color.rgb(150, 160, 180))
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(6), dp(4), dp(6))
            }
            peerListContainer.addView(empty)
        } else {
            peers.forEach { device ->
                val row = Button(this).apply {
                    text = "${device.deviceName}  (${statusName(device.status)})"
                    textSize = 14f
                    isAllCaps = false
                    setOnClickListener {
                        statusText.text = "●  Connecting to ${device.deviceName}…"
                        wifiDirect.connect(device)
                    }
                }
                peerListContainer.addView(row, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) })
            }
        }
    }

    override fun onP2pStateChanged(enabled: Boolean) {
        if (!enabled) statusText.text = "●  Wi-Fi Direct is OFF"
    }

    override fun onConnectionChanged(connected: Boolean, peerName: String?) {
        // handled by ConnectionManager
    }

    override fun onGroupInfo(info: WifiP2pInfo, peerName: String?) {
        wifiDirect.isConnecting = false
        statusText.text = "●  Group formed. GO=${info.isGroupOwner}"
        if (info.isGroupOwner) {
            connection.startAsGroupOwner()
        } else {
            info.groupOwnerAddress?.let { connection.connectToGroupOwner(it) }
        }
    }

    override fun onError(message: String) {
        statusText.text = "●  $message"
    }

    private fun statusName(status: Int): String = when (status) {
        WifiP2pDevice.AVAILABLE -> "available"
        WifiP2pDevice.INVITED -> "invited"
        WifiP2pDevice.CONNECTED -> "connected"
        WifiP2pDevice.FAILED -> "failed"
        WifiP2pDevice.UNAVAILABLE -> "unavailable"
        else -> "?"
    }

    override fun onDestroy() {
        super.onDestroy()
        keepTryingOn = false
        main.removeCallbacks(retryRunnable)
        cellular.stop()
        audio.stop()
        connection.stop()
        wifiDirect.stop()
        main.removeCallbacks(timerRunnable)
    }
}
