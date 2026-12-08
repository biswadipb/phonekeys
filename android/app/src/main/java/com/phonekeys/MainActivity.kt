package com.phonekeys

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    private data class Mac(val name: String, val host: String, val port: Int)

    private lateinit var hostField: EditText
    private lateinit var portField: EditText
    private lateinit var pinField: EditText
    private lateinit var connectButton: Button
    private lateinit var statusText: TextView
    private lateinit var devicesList: LinearLayout
    private lateinit var searchingText: TextView

    private val prefs by lazy { getSharedPreferences("phonekeys", Context.MODE_PRIVATE) }

    private lateinit var nsd: NsdManager
    private var multicastLock: WifiManager.MulticastLock? = null
    private var discovering = false
    private val found = linkedMapOf<String, Mac>()
    private val resolveQueue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private var selectedName = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        findViewById<android.view.View>(android.R.id.content).padForSystemBars()

        hostField = findViewById(R.id.host)
        portField = findViewById(R.id.port)
        pinField = findViewById(R.id.pin)
        connectButton = findViewById(R.id.connect)
        statusText = findViewById(R.id.status)
        devicesList = findViewById(R.id.devices)
        searchingText = findViewById(R.id.searching)

        hostField.setText(prefs.getString("host", ""))
        portField.setText(prefs.getInt("port", 5050).toString())
        selectedName = prefs.getString("name", "") ?: ""

        connectButton.setOnClickListener { connect() }
        val manualBox = findViewById<View>(R.id.manual_box)
        val manual = findViewById<TextView>(R.id.manual)
        manual.setOnClickListener {
            val show = manualBox.visibility != View.VISIBLE
            manualBox.visibility = if (show) View.VISIBLE else View.GONE
            manual.text = if (show) "Hide address" else "Enter address instead"
            if (show) hostField.requestFocus()
        }
        findViewById<Button>(R.id.open_settings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        findViewById<Button>(R.id.bluetooth).setOnClickListener {
            startActivity(Intent(this, BluetoothActivity::class.java))
        }
        nsd = getSystemService(NsdManager::class.java)
    }

    override fun onStart() {
        super.onStart()
        startDiscovery()
    }

    override fun onResume() {
        super.onResume()
        ScreenOn.apply(this)
        Themer.apply(this, findViewById(android.R.id.content))
        renderDevices()
    }

    override fun onStop() {
        super.onStop()
        stopDiscovery()
    }

    private fun connect() {
        val host = hostField.text.toString().trim()
        val port = portField.text.toString().toIntOrNull() ?: 5050
        val pin = pinField.text.toString().trim()
        if (host.isEmpty()) {
            statusText.text = "Pick your computer above, or enter its address"
            findViewById<View>(R.id.manual_box).visibility = View.VISIBLE
            return
        }
        if (pin.length != 6) { statusText.text = "Enter the 6‑digit PIN shown on the computer"; return }

        statusText.text = ""
        connectButton.isEnabled = false
        connectButton.text = "Connecting…"

        val name = found.values.firstOrNull { it.host == host }?.name ?: selectedName.ifBlank { host }
        Connection.connect(host, port, pin, name) { error ->
            connectButton.isEnabled = true
            connectButton.text = "Connect"
            if (error == null) {
                prefs.edit().putString("host", host).putInt("port", port).putString("name", name).apply()
                pinField.setText("")
                startActivity(Intent(this, KeyboardActivity::class.java))
            } else {
                statusText.text = "Couldn't connect: ${error.message ?: error.javaClass.simpleName}"
            }
        }
    }

    // --- Bonjour / NSD discovery of Macs running phonekeys-server ---

    private val discoveryListener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(serviceType: String) {}
        override fun onDiscoveryStopped(serviceType: String) {}
        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
            runOnUiThread { searchingText.text = "Can't search this network. Enter the address instead." }
        }
        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}

        override fun onServiceFound(info: NsdServiceInfo) {
            runOnUiThread {
                resolveQueue.addLast(info)
                resolveNext()
            }
        }

        override fun onServiceLost(info: NsdServiceInfo) {
            runOnUiThread {
                found.remove(info.serviceName)
                renderDevices()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveNext() {
        if (resolving) return
        val next = resolveQueue.removeFirstOrNull() ?: return
        resolving = true
        nsd.resolveService(next, object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                runOnUiThread { resolving = false; resolveNext() }
            }

            override fun onServiceResolved(info: NsdServiceInfo) {
                val host = info.host?.hostAddress
                runOnUiThread {
                    if (host != null) {
                        found[info.serviceName] = Mac(info.serviceName, host, info.port)
                        renderDevices()
                    }
                    resolving = false
                    resolveNext()
                }
            }
        })
    }

    private fun startDiscovery() {
        if (discovering) return
        found.clear()
        renderDevices()
        val wifi = applicationContext.getSystemService(WifiManager::class.java)
        multicastLock = wifi?.createMulticastLock("phonekeys")?.apply {
            setReferenceCounted(false)
            acquire()
        }
        try {
            nsd.discoverServices("_phonekeys._tcp", NsdManager.PROTOCOL_DNS_SD, discoveryListener)
            discovering = true
        } catch (e: Exception) {
            searchingText.text = "Can't search this network. Enter the address instead."
        }
    }

    private fun stopDiscovery() {
        if (discovering) {
            try { nsd.stopServiceDiscovery(discoveryListener) } catch (_: Exception) {}
            discovering = false
        }
        resolveQueue.clear()
        resolving = false
        multicastLock?.let { if (it.isHeld) it.release() }
        multicastLock = null
    }

    private fun renderDevices() {
        devicesList.removeAllViews()
        searchingText.visibility = if (found.isEmpty()) View.VISIBLE else View.GONE
        searchingText.text = "Searching… Open PhoneKeys on your computer."
        val currentHost = hostField.text.toString()
        for (mac in found.values) {
            val item = TextView(this).apply {
                text = "▭  ${mac.name}"
                val t = KeyboardTheme.current(context)
                setTextColor(if (mac.host == currentHost) t.accent else t.keyText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                val p = (14 * resources.displayMetrics.density).toInt()
                background = t.rounded(t.surface, 12f, context, if (mac.host == currentHost) t.accent else 0)
                setPadding(p, p, p, p)
                isSelected = mac.host == currentHost
                alpha = if (mac.host == currentHost) 1f else 0.85f
                setOnClickListener {
                    hostField.setText(mac.host)
                    portField.setText(mac.port.toString())
                    selectedName = mac.name
                    renderDevices()
                    pinField.requestFocus()
                }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.bottomMargin = (8 * resources.displayMetrics.density).toInt()
            devicesList.addView(item, lp)
        }
    }
}
