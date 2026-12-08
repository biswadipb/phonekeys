package com.phonekeys

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import java.util.concurrent.Executors

/**
 * Makes the phone a standard Bluetooth keyboard (HID device profile, Android 9+).
 * The Mac pairs with it like any other keyboard, so no Mac software is needed.
 *
 * Callers must hold BLUETOOTH_CONNECT (Android 12+) before calling start/connect.
 */
@TargetApi(Build.VERSION_CODES.P)
@SuppressLint("MissingPermission")
object BluetoothKeyboard : Transport {

    enum class State { OFF, STARTING, READY, CONNECTING, CONNECTED, UNSUPPORTED }

    /** UI listener, always called on the main thread. */
    var listener: ((State, BluetoothDevice?) -> Unit)? = null

    var state = State.OFF
        private set
    var host: BluetoothDevice? = null
        private set

    private val main = Handler(Looper.getMainLooper())
    private val sender = Executors.newSingleThreadExecutor()
    private var appContext: Context? = null
    private var adapter: BluetoothAdapter? = null
    private var hid: BluetoothHidDevice? = null
    private var pendingConnect: BluetoothDevice? = null
    private var warnedUnsupported = false

    override val isConnected: Boolean get() = state == State.CONNECTED && host != null

    fun isSupportedOs() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

    fun start(context: Context) {
        if (state != State.OFF && state != State.UNSUPPORTED) { notifyListener(); return }
        val ctx = context.applicationContext
        appContext = ctx
        adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter
        val a = adapter
        if (a == null || !isSupportedOs()) { setState(State.UNSUPPORTED); return }
        setState(State.STARTING)
        val ok = a.getProfileProxy(ctx, proxyListener, BluetoothProfile.HID_DEVICE)
        if (!ok) setState(State.UNSUPPORTED)
    }

    /** Ask a paired Mac to connect to us as a keyboard. */
    fun connect(device: BluetoothDevice) {
        val h = hid
        if (state == State.READY && h != null) {
            setState(State.CONNECTING, device)
            if (!h.connect(device)) setState(State.READY)
        } else {
            pendingConnect = device
        }
    }

    override fun disconnect() {
        val h = hid ?: return
        host?.let { h.disconnect(it) }
    }

    /** Fully turn off keyboard mode so the Mac stops seeing the phone as a keyboard. */
    fun stop() {
        disconnect()
        hid?.let {
            it.unregisterApp()
            adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, it)
        }
        hid = null
        host = null
        setState(State.OFF)
    }

    // --- Sending keys ---

    override fun sendText(text: String) {
        var skipped = false
        for (ch in text) {
            when (ch) {
                '\n', '\r' -> press(0, KEY_ENTER)
                '\t' -> press(0, KEY_TAB)
                else -> {
                    val k = charKey(ch)
                    if (k == null) skipped = true
                    else press(if (k.second) MOD_SHIFT else 0, k.first)
                }
            }
        }
        if (skipped && !warnedUnsupported) {
            warnedUnsupported = true
            main.post {
                appContext?.let {
                    Toast.makeText(it, "Emoji and accented letters can't be sent over Bluetooth — use Wi‑Fi for those",
                        Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun sendKey(key: String, mods: Collection<String>) {
        var m = modMask(mods)
        if (key == "super") { press(m or MOD_GUI, 0); return }
        val code = namedKeys[key.lowercase()] ?: run {
            if (key.length != 1) return
            val k = charKey(key[0]) ?: return
            if (k.second) m = m or MOD_SHIFT
            k.first
        }
        press(m, code)
    }

    private fun press(mods: Int, code: Int) {
        sender.execute {
            val h = hid ?: return@execute
            val d = host ?: return@execute
            h.sendReport(d, REPORT_ID, byteArrayOf(mods.toByte(), 0, code.toByte(), 0, 0, 0, 0, 0))
            Thread.sleep(8)
            h.sendReport(d, REPORT_ID, ByteArray(8))
            Thread.sleep(8)
        }
    }

    // --- Bluetooth plumbing ---

    private val proxyListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            val h = proxy as BluetoothHidDevice
            hid = h
            val sdp = BluetoothHidDeviceAppSdpSettings(
                "PhoneKeys", "Android phone keyboard", "PhoneKeys",
                BluetoothHidDevice.SUBCLASS1_KEYBOARD, DESCRIPTOR
            )
            val ctx = appContext ?: return
            if (!h.registerApp(sdp, null, null, ctx.mainExecutor, callback)) {
                setState(State.UNSUPPORTED)
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            hid = null
            host = null
            setState(State.OFF)
        }
    }

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            if (!registered) {
                if (state == State.STARTING) setState(State.UNSUPPORTED) else setState(State.OFF)
                return
            }
            if (state == State.STARTING || state == State.OFF) setState(State.READY)
            val target = pendingConnect ?: pluggedDevice
            pendingConnect = null
            if (target != null && host == null) connect(target)
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    host = device
                    setState(State.CONNECTED, device)
                }
                BluetoothProfile.STATE_CONNECTING -> setState(State.CONNECTING, device)
                BluetoothProfile.STATE_DISCONNECTED -> {
                    val wasHost = host?.address == device.address
                    if (wasHost) host = null
                    if (hid != null) setState(State.READY)
                    if (wasHost) Connection.dropped(this@BluetoothKeyboard)
                }
            }
        }

        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            hid?.replyReport(device, type, id, ByteArray(8))
        }

        override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray) {
            hid?.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)
        }
    }

    private fun setState(s: State, device: BluetoothDevice? = host) {
        state = s
        main.post { listener?.invoke(s, device) }
    }

    private fun notifyListener() = main.post { listener?.invoke(state, host) }

    // --- HID tables ---

    private const val REPORT_ID = 1
    private const val MOD_CTRL = 0x01
    private const val MOD_SHIFT = 0x02
    private const val MOD_ALT = 0x04
    private const val MOD_GUI = 0x08 // ⌘ on a Mac
    private const val KEY_ENTER = 0x28
    private const val KEY_TAB = 0x2B

    /** Standard keyboard: 1 modifier byte, 1 reserved byte, 6 key slots, plus LED output. */
    private val DESCRIPTOR = byteArrayOf(
        0x05, 0x01, 0x09, 0x06, 0xA1.toByte(), 0x01, 0x85.toByte(), REPORT_ID.toByte(),
        0x05, 0x07, 0x19, 0xE0.toByte(), 0x29, 0xE7.toByte(), 0x15, 0x00, 0x25, 0x01,
        0x75, 0x01, 0x95.toByte(), 0x08, 0x81.toByte(), 0x02,
        0x95.toByte(), 0x01, 0x75, 0x08, 0x81.toByte(), 0x01,
        0x95.toByte(), 0x05, 0x75, 0x01, 0x05, 0x08, 0x19, 0x01, 0x29, 0x05, 0x91.toByte(), 0x02,
        0x95.toByte(), 0x01, 0x75, 0x03, 0x91.toByte(), 0x01,
        0x95.toByte(), 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65, 0x05, 0x07, 0x19, 0x00, 0x29, 0x65,
        0x81.toByte(), 0x00,
        0xC0.toByte()
    )

    private fun modMask(mods: Collection<String>): Int {
        var m = 0
        for (x in mods) m = m or when (x) {
            "cmd", "super", "win" -> MOD_GUI
            "shift" -> MOD_SHIFT
            "alt", "option" -> MOD_ALT
            "ctrl" -> MOD_CTRL
            else -> 0
        }
        return m
    }

    private val namedKeys = mapOf(
        "return" to KEY_ENTER, "enter" to 0x58, "escape" to 0x29, "backspace" to 0x2A, "tab" to KEY_TAB,
        "space" to 0x2C, "forwarddelete" to 0x4C, "home" to 0x4A, "end" to 0x4D,
        "pageup" to 0x4B, "pagedown" to 0x4E,
        "right" to 0x4F, "left" to 0x50, "down" to 0x51, "up" to 0x52,
        "f1" to 0x3A, "f2" to 0x3B, "f3" to 0x3C, "f4" to 0x3D, "f5" to 0x3E, "f6" to 0x3F,
        "f7" to 0x40, "f8" to 0x41, "f9" to 0x42, "f10" to 0x43, "f11" to 0x44, "f12" to 0x45,
    )

    private val baseChars: Map<Char, Int> = buildMap {
        for (c in 'a'..'z') put(c, 0x04 + (c - 'a'))
        for (c in '1'..'9') put(c, 0x1E + (c - '1'))
        put('0', 0x27); put(' ', 0x2C); put('-', 0x2D); put('=', 0x2E); put('[', 0x2F)
        put(']', 0x30); put('\\', 0x31); put(';', 0x33); put('\'', 0x34); put('`', 0x35)
        put(',', 0x36); put('.', 0x37); put('/', 0x38)
    }

    private val shifted = mapOf(
        '~' to '`', '!' to '1', '@' to '2', '#' to '3', '$' to '4', '%' to '5', '^' to '6',
        '&' to '7', '*' to '8', '(' to '9', ')' to '0', '_' to '-', '+' to '=', '{' to '[',
        '}' to ']', '|' to '\\', ':' to ';', '"' to '\'', '<' to ',', '>' to '.', '?' to '/',
    )

    /** HID usage for a character, and whether Shift is needed. US layout. */
    private fun charKey(c: Char): Pair<Int, Boolean>? {
        baseChars[c]?.let { return it to false }
        shifted[c]?.let { base -> return baseChars.getValue(base) to true }
        if (c in 'A'..'Z') return baseChars.getValue(c.lowercaseChar()) to true
        return null
    }
}
