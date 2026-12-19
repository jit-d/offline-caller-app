package com.offlinecall.app

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pDeviceList
import android.net.wifi.p2p.WifiP2pGroup
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper

class WifiDirectManager(private val context: Context) {

    interface Listener {
        fun onPeersChanged(peers: List<WifiP2pDevice>)
        fun onP2pStateChanged(enabled: Boolean)
        fun onConnectionChanged(connected: Boolean, peerName: String?)
        fun onGroupInfo(info: WifiP2pInfo, peerName: String?)
        fun onError(message: String)
    }

    var listener: Listener? = null

    var lastKnownPeerName: String? = null
        private set

    private val manager: WifiP2pManager? =
        context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private var channel: WifiP2pManager.Channel? = null
    private var receiverRegistered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                    val state = intent.getIntExtra(
                        WifiP2pManager.EXTRA_WIFI_STATE,
                        WifiP2pManager.WIFI_P2P_STATE_DISABLED
                    )
                    listener?.onP2pStateChanged(state == WifiP2pManager.WIFI_P2P_STATE_ENABLED)
                }
                WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                    requestPeers()
                }
                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                    val group: WifiP2pGroup? =
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_GROUP)
                    group?.clientList?.firstOrNull()?.let {
                        lastKnownPeerName = it.deviceName
                    }
                    requestConnectionInfo()
                }
            }
        }
    }

    fun start() {
        val m = manager
        if (m == null) {
            listener?.onError("Wi-Fi Direct not supported on this device")
            return
        }
        channel = m.initialize(context, Looper.getMainLooper()) {
            listener?.onError("Wi-Fi Direct channel disconnected")
        }
        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        receiverRegistered = true
    }

    fun stop() {
        if (receiverRegistered) {
            context.unregisterReceiver(receiver)
            receiverRegistered = false
        }
        stopDiscovery()
    }

    @SuppressLint("MissingPermission")
    @Volatile var isConnecting: Boolean = false
    @Volatile var lastConnectAttemptMs: Long = 0L

    fun isHandshakeInFlight(): Boolean {
        return isConnecting && (System.currentTimeMillis() - lastConnectAttemptMs < 15000L)
    }

    fun startDiscovery(isSocketConnected: Boolean = false) {
        val m = manager ?: return
        val c = channel ?: return
        if (isSocketConnected || isHandshakeInFlight()) return

        m.requestGroupInfo(c) { group ->
            if (group != null && !isSocketConnected && !isHandshakeInFlight()) {
                m.removeGroup(c, object : WifiP2pManager.ActionListener {
                    override fun onSuccess() { runDiscoverPeers(m, c) }
                    override fun onFailure(reason: Int) { runDiscoverPeers(m, c) }
                })
            } else {
                runDiscoverPeers(m, c)
            }
        }
    }

    private fun runDiscoverPeers(m: WifiP2pManager, c: WifiP2pManager.Channel) {
        m.discoverPeers(c, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {}
            override fun onFailure(reason: Int) {
                listener?.onError("discoverPeers failed: ${reasonName(reason)}")
            }
        })
    }

    @SuppressLint("MissingPermission")
    fun stopDiscovery() {
        manager?.stopPeerDiscovery(channel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {}
            override fun onFailure(reason: Int) {}
        })
    }

    @SuppressLint("MissingPermission")
    fun connect(device: WifiP2pDevice) {
        val m = manager ?: return
        val c = channel ?: return
        lastKnownPeerName = device.deviceName
        isConnecting = true
        lastConnectAttemptMs = System.currentTimeMillis()

        m.stopPeerDiscovery(c, null)

        val builder = WifiP2pConfig.Builder()
            .setDeviceAddress(android.net.MacAddress.fromString(device.deviceAddress))
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            builder.setGroupOperatingBand(WifiP2pConfig.GROUP_OWNER_BAND_2GHZ)
        }
        val config = builder.build().apply {
            groupOwnerIntent = 0
        }

        m.connect(c, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                listener?.onError("Connection request sent to ${device.deviceName}")
            }
            override fun onFailure(reason: Int) {
                isConnecting = false
                listener?.onError("connect failed: ${reasonName(reason)}")
            }
        })
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        manager?.removeGroup(channel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {}
            override fun onFailure(reason: Int) {}
        })
    }

    @SuppressLint("MissingPermission")
    private fun requestPeers() {
        val m = manager ?: return
        val c = channel ?: return
        m.requestPeers(c) { list: WifiP2pDeviceList ->
            listener?.onPeersChanged(list.deviceList.toList())
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestConnectionInfo() {
        val m = manager ?: return
        val c = channel ?: return
        m.requestConnectionInfo(c) { info ->
            if (info.groupFormed) {
                val peerName = lastKnownPeerName ?: "Unknown"
                listener?.onConnectionChanged(true, peerName)
                listener?.onGroupInfo(info, peerName)
            } else {
                listener?.onConnectionChanged(false, null)
            }
        }
    }

    private fun reasonName(reason: Int): String = when (reason) {
        WifiP2pManager.P2P_UNSUPPORTED -> "P2P_UNSUPPORTED"
        WifiP2pManager.BUSY -> "BUSY (频率限制, 等30秒再试)"
        WifiP2pManager.ERROR -> "ERROR (检查位置服务是否开启)"
        else -> "UNKNOWN($reason)"
    }
}
