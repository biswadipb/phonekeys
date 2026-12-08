package com.phonekeys

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors

/**
 * One TCP connection to the Mac receiver. Messages are JSON objects, one per line.
 * All network work runs on a single background thread so keystrokes stay in order.
 */
object WifiTransport : Transport {
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var socket: Socket? = null
    @Volatile private var writer: BufferedWriter? = null

    /** Operating system the receiver reported ("mac", "windows", "linux"), if any. */
    @Volatile var serverOs: String? = null
        private set

    override val isConnected: Boolean get() = socket?.isConnected == true && socket?.isClosed == false

    fun connect(host: String, port: Int, pin: String, callback: (Throwable?) -> Unit) {
        io.execute {
            closeNow()
            try {
                val s = Socket()
                s.connect(InetSocketAddress(host, port), 5000)
                s.tcpNoDelay = true
                s.soTimeout = 6000
                val w = BufferedWriter(OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8))
                val r = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))

                w.write(JSONObject().put("type", "auth").put("pin", pin).toString())
                w.newLine()
                w.flush()

                val reply = r.readLine()?.let { JSONObject(it) }
                    ?: throw IOException("The computer closed the connection")
                if (!reply.optBoolean("ok")) {
                    s.close()
                    throw IOException(reply.optString("error", "Wrong PIN"))
                }
                serverOs = reply.optString("os").ifBlank { null }
                s.soTimeout = 0
                socket = s
                writer = w

                // Watch for the Mac going away.
                Thread {
                    try { while (r.readLine() != null) { /* ignore pongs */ } } catch (_: Exception) {}
                    if (socket === s) {
                        closeNow()
                        main.post { Connection.dropped(WifiTransport) }
                    }
                }.apply { isDaemon = true }.start()

                main.post { callback(null) }
            } catch (e: Exception) {
                main.post { callback(e) }
            }
        }
    }

    override fun sendText(text: String) {
        if (text.isEmpty()) return
        send(JSONObject().put("type", "text").put("text", text))
    }

    override fun sendKey(key: String, mods: Collection<String>) {
        send(JSONObject().put("type", "key").put("key", key).put("mods", JSONArray(mods)))
    }

    private fun send(obj: JSONObject) {
        io.execute {
            val w = writer ?: return@execute
            try {
                w.write(obj.toString())
                w.newLine()
                w.flush()
            } catch (e: IOException) {
                closeNow()
                main.post { Connection.dropped(WifiTransport) }
            }
        }
    }

    override fun disconnect() {
        io.execute { closeNow() }
    }

    private fun closeNow() {
        val s = socket
        socket = null
        writer = null
        try { s?.close() } catch (_: IOException) {}
    }
}
