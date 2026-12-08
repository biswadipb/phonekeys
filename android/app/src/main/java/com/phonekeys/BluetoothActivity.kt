package com.phonekeys

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Pair with / connect to a computer, with the phone acting as a Bluetooth keyboard.
 *
 * The phone starts the pairing itself (search → tap your Mac). Macs handle this much more
 * reliably than pairing started from the Mac's Bluetooth settings, because the keyboard
 * service is already running when the Mac first looks at the phone.
 */
@SuppressLint("MissingPermission")
class BluetoothActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var devicesList: LinearLayout
    private lateinit var pairedTitle: TextView
    private lateinit var nearbyTitle: TextView
    private lateinit var nearbyList: LinearLayout
    private lateinit var scanButton: Button
    private var keyboardOpen = false
    private var lastState = BluetoothKeyboard.State.OFF

    /** Found while searching, by address. */
    private val nearby = LinkedHashMap<String, BluetoothDevice>()
    /** The computer we're pairing with right now. */
    private var pairing: BluetoothDevice? = null
    private var receiverRegistered = false

    private val adapter: BluetoothAdapter?
        get() = getSystemService(BluetoothManager::class.java)?.adapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_bluetooth)
        findViewById<View>(android.R.id.content).padForSystemBars()
        statusText = findViewById(R.id.bt_status)
        devicesList = findViewById(R.id.bt_devices)
        pairedTitle = findViewById(R.id.bt_paired_title)
        nearbyTitle = findViewById(R.id.bt_nearby_title)
        nearbyList = findViewById(R.id.bt_nearby)
        scanButton = findViewById(R.id.bt_scan)
        findViewById<Button>(R.id.bt_back).setOnClickListener { finish() }
        findViewById<TextView>(R.id.bt_discoverable).setOnClickListener { makeDiscoverable() }
        findViewById<TextView>(R.id.bt_forget).setOnClickListener {
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }

        if (!BluetoothKeyboard.isSupportedOs()) {
            statusText.text = "Bluetooth keyboard mode needs Android 9 or newer. Use Wi‑Fi instead."
            scanButton.isEnabled = false
            return
        }
        if (adapter == null) {
            statusText.text = "This phone has no Bluetooth."
            scanButton.isEnabled = false
            return
        }
        scanButton.setOnClickListener { startSearch() }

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
        if (receiverRegistered) unregisterReceiver(receiver)
        if (hasPermissions()) adapter?.cancelDiscovery()
        BluetoothKeyboard.listener = null
        // Leaving this screen while not typing: stop advertising as a keyboard.
        if (isFinishing && !BluetoothKeyboard.isConnected && BluetoothKeyboard.isSupportedOs()) {
            BluetoothKeyboard.stop()
        }
    }

    // ---------- permissions ----------

    private fun neededPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_SCAN)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)   // Android 9–11 need it to search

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
            statusText.text = "This phone is visible for 2 minutes. On the computer, open Bluetooth settings " +
                "and connect to “${adapter?.name}”, then confirm the code on both."
        }
    }

    // ---------- start ----------

    private fun begin() {
        if (adapter?.isEnabled != true) {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_ENABLE)
            return
        }
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_FOUND)
                addAction(BluetoothDevice.ACTION_NAME_CHANGED)
                addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
                addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            }
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, RECEIVER_EXPORTED)
            else registerReceiver(receiver, filter)
            receiverRegistered = true
        }
        BluetoothKeyboard.listener = { state, device -> onState(state, device) }
        BluetoothKeyboard.start(this)
        renderDevices()
    }

    private fun onState(state: BluetoothKeyboard.State, device: BluetoothDevice?) {
        val name = device?.name ?: "computer"
        val failed = lastState == BluetoothKeyboard.State.CONNECTING && state == BluetoothKeyboard.State.READY
        lastState = state
        if (pairing == null) statusText.text = when (state) {
            BluetoothKeyboard.State.OFF, BluetoothKeyboard.State.STARTING -> "Starting Bluetooth keyboard…"
            BluetoothKeyboard.State.READY ->
                if (failed) "Couldn't connect to $name as a keyboard.\n\n$FIX_STEPS"
                else if (devicesList.childCount > 0 && pairedComputers().isNotEmpty()) "Tap your computer to connect."
                else "Tap “Pair a new computer” and keep the computer's Bluetooth turned on."
            BluetoothKeyboard.State.CONNECTING -> "Connecting to $name…"
            BluetoothKeyboard.State.CONNECTED -> "Connected to $name"
            BluetoothKeyboard.State.UNSUPPORTED ->
                "This phone doesn't allow apps to act as a Bluetooth keyboard (some manufacturers turn it off). Use Wi‑Fi instead."
        }
        scanButton.isEnabled = state == BluetoothKeyboard.State.READY || state == BluetoothKeyboard.State.CONNECTED
        if (state == BluetoothKeyboard.State.CONNECTED && !keyboardOpen) {
            keyboardOpen = true
            pairing = null
            Connection.useBluetooth("$name (Bluetooth)")
            startActivity(Intent(this, KeyboardActivity::class.java))
        }
        renderDevices()
    }

    // ---------- searching and pairing (started from the phone) ----------

    private fun startSearch() {
        val a = adapter ?: return
        nearby.clear()
        renderNearby()
        nearbyTitle.visibility = View.VISIBLE
        if (a.isDiscovering) a.cancelDiscovery()
        if (!a.startDiscovery()) {
            statusText.text = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S)
                "Couldn't search. Turn on Location in the quick settings, then try again."
            else "Couldn't search for devices. Try again."
            return
        }
        scanButton.text = "Searching…"
        scanButton.isEnabled = false
        statusText.text = "Make sure the computer's Bluetooth is on. On a Mac, open System Settings → Bluetooth " +
            "so it can be found. Then tap it below."
    }

    private fun pair(d: BluetoothDevice) {
        adapter?.cancelDiscovery()
        pairing = d
        statusText.text = "Pairing with ${d.name ?: d.address}…\n\nA code appears on the computer and on this phone. " +
            "If they match, click Connect / Pair on the computer and Pair on the phone."
        if (!d.createBond()) {
            pairing = null
            statusText.text = "Couldn't start pairing with ${d.name}. Try again.\n\n$FIX_STEPS"
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            val d: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33)
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            when (intent.action) {
                BluetoothDevice.ACTION_FOUND, BluetoothDevice.ACTION_NAME_CHANGED -> {
                    if (d == null || d.bondState == BluetoothDevice.BOND_BONDED) return
                    if (d.name.isNullOrBlank()) return
                    nearby[d.address] = d
                    renderNearby()
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    scanButton.text = "Search again"
                    scanButton.isEnabled = true
                    if (nearby.isEmpty() && pairing == null) statusText.text =
                        "No computers found. Turn on the computer's Bluetooth and open its Bluetooth settings, then " +
                            "search again. Or tap “Make this phone visible instead”."
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    if (d == null) return
                    val now = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                    val before = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.ERROR)
                    val mine = pairing?.address == d.address
                    when {
                        now == BluetoothDevice.BOND_BONDED -> {
                            nearby.remove(d.address)
                            renderNearby()
                            renderDevices()
                            if (mine) {
                                statusText.text = "Paired with ${d.name}. Connecting as a keyboard…"
                                pairing = null
                                // Give the computer a moment to finish reading the keyboard description.
                                statusText.postDelayed({ BluetoothKeyboard.connect(d) }, 1500)
                            }
                        }
                        now == BluetoothDevice.BOND_NONE && before == BluetoothDevice.BOND_BONDING && mine -> {
                            pairing = null
                            statusText.text = "Pairing with ${d.name} didn't finish.\n\n$FIX_STEPS"
                        }
                    }
                }
            }
        }
    }

    private fun makeDiscoverable() {
        val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
            .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120)
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_DISCOVERABLE)
    }

    // ---------- lists ----------

    private fun isComputer(d: BluetoothDevice): Boolean {
        val major = d.bluetoothClass?.majorDeviceClass ?: return true
        return major == BluetoothClass.Device.Major.COMPUTER || major == BluetoothClass.Device.Major.UNCATEGORIZED ||
            major == BluetoothClass.Device.Major.MISC
    }

    /** Paired devices that can be a keyboard host (computers, tablets…). Headphones, watches etc. are left out. */
    private fun pairedComputers(): List<BluetoothDevice> =
        adapter?.bondedDevices.orEmpty().filter { isComputer(it) }.sortedBy { it.name ?: "" }

    private fun row(text: String, highlighted: Boolean, onClick: () -> Unit): TextView = TextView(this).apply {
        this.text = text
        val t = KeyboardTheme.current(context)
        setTextColor(if (highlighted) t.accent else t.keyText)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        val p = (14 * resources.displayMetrics.density).toInt()
        background = t.rounded(t.surface, 12f, context, if (highlighted) t.accent else 0)
        setPadding(p, p, p, p)
        setOnClickListener { onClick() }
    }

    private fun addRow(list: LinearLayout, v: View) {
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = (8 * resources.displayMetrics.density).toInt()
        list.addView(v, lp)
    }

    private fun renderDevices() {
        devicesList.removeAllViews()
        val computers = pairedComputers()
        pairedTitle.visibility = if (computers.isEmpty()) View.GONE else View.VISIBLE
        val current = BluetoothKeyboard.host?.address
        for (d in computers) {
            val connected = d.address == current
            addRow(devicesList, row("▭  " + (d.name ?: d.address) + if (connected) "   • connected" else "", connected) {
                if (connected) {
                    keyboardOpen = false
                    onState(BluetoothKeyboard.State.CONNECTED, d)
                } else {
                    statusText.text = "Connecting to ${d.name}…"
                    BluetoothKeyboard.connect(d)
                }
            })
        }
    }

    private fun renderNearby() {
        nearbyList.removeAllViews()
        val list = nearby.values.sortedByDescending {
            it.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.COMPUTER
        }
        for (d in list) {
            val computer = d.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.COMPUTER
            addRow(nearbyList, row((if (computer) "▭  " else "◦  ") + d.name, false) { pair(d) }.apply {
                alpha = if (computer) 1f else 0.6f
            })
        }
    }

    companion object {
        private const val REQ_PERMS = 1
        private const val REQ_ENABLE = 2
        private const val REQ_DISCOVERABLE = 3

        private const val FIX_STEPS =
            "To fix it:\n" +
                "1. On the Mac: System Settings → Bluetooth, click ⓘ next to this phone → Forget This Device.\n" +
                "2. On this phone: tap “Forget a device on this phone” below and forget the Mac.\n" +
                "3. Keep the Mac's Bluetooth settings open, tap “Pair a new computer” and pick the Mac."
    }
}
