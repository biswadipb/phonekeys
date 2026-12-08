package com.phonekeys

/** A way of getting keystrokes to the Mac: Wi‑Fi (via phonekeys-server) or Bluetooth (as a keyboard). */
interface Transport {
    val isConnected: Boolean
    fun sendText(text: String)
    fun sendKey(key: String, mods: Collection<String>)
    fun disconnect()
}

/** The connection the keyboard screen is currently typing into. */
object Connection {
    private var active: Transport? = null

    var serverName: String = ""
        private set

    /** Called on the main thread when the connection drops unexpectedly. */
    var onDisconnected: (() -> Unit)? = null

    val isConnected: Boolean get() = active?.isConnected == true

    /** Connect over Wi‑Fi to phonekeys-server. */
    fun connect(host: String, port: Int, pin: String, name: String, callback: (Throwable?) -> Unit) {
        WifiTransport.connect(host, port, pin) { error ->
            if (error == null) {
                WifiTransport.serverOs?.let { Prefs.computerOs = it }
                active = WifiTransport
                serverName = name.ifBlank { host }
            }
            callback(error)
        }
    }

    /** Use an already connected Bluetooth keyboard link. */
    fun useBluetooth(name: String) {
        active = BluetoothKeyboard
        serverName = name
    }

    fun sendText(text: String) { active?.sendText(text) }

    fun sendKey(key: String, mods: Collection<String> = emptyList()) { active?.sendKey(key, mods) }

    fun disconnect() { active?.disconnect() }

    /** Transports call this (on the main thread) when their link goes away. */
    fun dropped(from: Transport) {
        if (active === from) onDisconnected?.invoke()
    }
}
