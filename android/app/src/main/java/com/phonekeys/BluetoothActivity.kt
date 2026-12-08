package com.phonekeys

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Pair with / connect to a Mac with the phone acting as a Bluetooth keyboard. */
@SuppressLint("MissingPermission")
class BluetoothActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var devicesList: LinearLayout
    private lateinit var discoverButton: Button
    private var keyboardOpen = false

    private val adapter: BluetoothAdapter?
        get() = getSystemService(BluetoothManager::class.java)?.adapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_bluetooth)
        findViewById<android.view.View>(android.R.id.content).padForSystemBars()
        statusText = findViewById(R.id.bt_status)
        devicesList = findViewById(R.id.bt_devices)
        discoverButton = findViewById(R.id.bt_discoverable)
        findViewById<Button>(R.id.bt_back).setOnClickListener { finish() }

        if (!BluetoothKeyboard.isSupportedOs()) {
            statusText.text = "Bluetooth keyboard mode needs Android 9 or newer. Use Wi‑Fi instead."
            discoverButton.isEnabled = false
            return
        }
        if (adapter == null) {
            statusText.text = "This phone has no Bluetooth."
            discoverButton.isEnabled = false
            return
        }
        discoverButton.setOnClickListener { makeDiscoverable() }

        if (hasPermissions()) begin() else requestPermissions(neededPermissions(), REQ_PERMS)
    }

    override fun onResume() {
        super.onResume()
        ScreenOn.apply(this)
        Themer.apply(this, findViewById(android.R.id.content))
        keyboardOpen = false
        if (hasPermissions() && adapter?.isEnabled == true) renderDevices()
    }

    override fun onDestroy() {
        super.onDestroy()
        BluetoothKeyboard.listener = null
        // Leaving this screen while not typing: stop advertising as a keyboard.
        if (isFinishing && !BluetoothKeyboard.isConnected && BluetoothKeyboard.isSupportedOs()) {
            BluetoothKeyboard.stop()
        }
    }

    private fun neededPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
        else emptyArray()

    private fun hasPermissions() =
        neededPermissions().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        if (code != REQ_PERMS) return
        if (hasPermissions()) begin()
        else statusText.text = "PhoneKeys needs the “Nearby devices” permission to act as a Bluetooth keyboard."
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_ENABLE && adapter?.isEnabled == true) begin()
        if (requestCode == REQ_DISCOVERABLE && resultCode != RESULT_CANCELED) {
            statusText.text = "Phone is visible for 2 minutes.\n\nOn your computer, open Bluetooth settings and " +
                "connect to “${adapter?.name}”. Accept the code on both devices."
        }
    }

    private fun begin() {
        if (adapter?.isEnabled != true) {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_ENABLE)
            return
        }
        BluetoothKeyboard.listener = { state, device -> onState(state, device) }
        BluetoothKeyboard.start(this)
        renderDevices()
    }

    private fun onState(state: BluetoothKeyboard.State, device: BluetoothDevice?) {
        val name = device?.name ?: "computer"
        statusText.text = when (state) {
            BluetoothKeyboard.State.OFF, BluetoothKeyboard.State.STARTING -> "Starting Bluetooth keyboard…"
            BluetoothKeyboard.State.READY -> "Ready. Tap your computer below, or pair a new one."
            BluetoothKeyboard.State.CONNECTING -> "Connecting to $name…"
            BluetoothKeyboard.State.CONNECTED -> "Connected to $name"
            BluetoothKeyboard.State.UNSUPPORTED ->
                "This phone doesn't allow apps to act as a Bluetooth keyboard (some manufacturers turn it off). Use Wi‑Fi instead."
        }
        discoverButton.isEnabled = state != BluetoothKeyboard.State.UNSUPPORTED
        if (state == BluetoothKeyboard.State.CONNECTED && !keyboardOpen) {
            keyboardOpen = true
            Connection.useBluetooth("$name (Bluetooth)")
            startActivity(Intent(this, KeyboardActivity::class.java))
        }
        renderDevices()
    }

    private fun makeDiscoverable() {
        val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
            .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120)
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_DISCOVERABLE)
    }

    private fun renderDevices() {
        devicesList.removeAllViews()
        val bonded = adapter?.bondedDevices.orEmpty()
            .sortedByDescending { it.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.COMPUTER }
        if (bonded.isEmpty()) {
            devicesList.addView(TextView(this).apply {
                text = "No paired devices yet. Tap “Pair a new Mac”."
                setTextColor(KeyboardTheme.current(context).muted)
            })
            return
        }
        val current = BluetoothKeyboard.host?.address
        for (d in bonded) {
            val isComputer = d.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.COMPUTER
            val item = TextView(this).apply {
                text = (if (isComputer) "▭  " else "▯  ") + (d.name ?: d.address) +
                    if (d.address == current) "   • connected" else ""
                val t = KeyboardTheme.current(context)
                setTextColor(if (d.address == current) t.accent else t.keyText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                val p = (14 * resources.displayMetrics.density).toInt()
                background = t.rounded(t.surface, 12f, context)
                setPadding(p, p, p, p)
                alpha = if (isComputer) 1f else 0.7f
                setOnClickListener {
                    if (d.address == current) {
                        keyboardOpen = false
                        onState(BluetoothKeyboard.State.CONNECTED, d)
                    } else {
                        statusText.text = "Connecting to ${d.name}…"
                        BluetoothKeyboard.connect(d)
                    }
                }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.bottomMargin = (8 * resources.displayMetrics.density).toInt()
            devicesList.addView(item, lp)
        }
    }

    companion object {
        private const val REQ_PERMS = 1
        private const val REQ_ENABLE = 2
        private const val REQ_DISCOVERABLE = 3
    }
}
