package com.skydroid.app.debug

import com.skydroid.app.BuildConfig
import com.skydroid.app.session.EngineMode
import com.skydroid.app.session.SessionController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * Debug-only loopback HTTP endpoint (`127.0.0.1:8201`) mirroring Stardive's `DebugServer.swift`,
 * plus `/mode` to exercise live switching between Needle 3, Hybrid, and BYO API.
 */
class DebugServer(private val session: SessionController) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var server: ServerSocket? = null

    fun start(port: Int = 8201) {
        if (!BuildConfig.DEBUG || server != null) return
        scope.launch {
            try {
                val ss = ServerSocket(port, 8, InetAddress.getByName("127.0.0.1"))
                server = ss
                while (!ss.isClosed) {
                    val client = ss.accept()
                    launch { handle(client) }
                }
            } catch (_: Throwable) {
                // Port unavailable or server closed.
            }
        }
    }

    private suspend fun handle(socket: Socket) {
        socket.use { s ->
            val reader = BufferedReader(InputStreamReader(s.getInputStream()))
            val reqLine = reader.readLine() ?: return
            val parts = reqLine.split(" ")
            val method = parts.getOrNull(0) ?: "GET"
            val path = parts.getOrNull(1) ?: "/"
            var contentLength = 0
            while (true) {
                val header = reader.readLine() ?: break
                if (header.isEmpty()) break
                if (header.lowercase().startsWith("content-length:")) {
                    contentLength = header.substringAfter(":").trim().toIntOrNull() ?: 0
                }
            }
            val bodyChars = CharArray(contentLength.coerceIn(0, 65_536))
            var read = 0
            while (read < bodyChars.size) {
                val n = reader.read(bodyChars, read, bodyChars.size - read)
                if (n <= 0) break
                read += n
            }
            val body = String(bodyChars, 0, read).trim()

            val responseMap = when (method to path) {
                "GET" to "/look" -> session.lookJson()
                "POST" to "/start" -> { session.start(listening = true); session.statusSnapshot() }
                "POST" to "/start-without-speech" -> { session.start(listening = false); session.statusSnapshot() }
                "POST" to "/stop" -> { session.stop(); session.statusSnapshot() }
                "POST" to "/utterance" -> { session.injectUtterance(body); session.statusSnapshot() }
                "POST" to "/partial" -> { session.injectPartial(body); session.statusSnapshot() }
                "POST" to "/cancel" -> { session.cancelConfirmation(); session.statusSnapshot() }
                "POST" to "/mode" -> {
                    session.switchEngineMode(EngineMode.fromWire(body))
                    session.statusSnapshot()
                }
                else -> session.statusSnapshot()
            }
            val jsonBytes = toJson(responseMap).toString().toByteArray(Charsets.UTF_8)
            val out = s.getOutputStream()
            out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${jsonBytes.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
            out.write(jsonBytes)
            out.flush()
        }
    }

    private fun toJson(value: Any?): JsonElement = when (value) {
        null -> JsonNull
        is Boolean -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value)
        is String -> JsonPrimitive(value)
        is Map<*, *> -> JsonObject(value.entries.associate { it.key.toString() to toJson(it.value) })
        is Iterable<*> -> JsonArray(value.map { toJson(it) })
        else -> JsonPrimitive(value.toString())
    }
}
