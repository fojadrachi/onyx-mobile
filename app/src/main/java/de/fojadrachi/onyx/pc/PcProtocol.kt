package de.fojadrachi.onyx.pc

import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * Onyx am PC im selben WLAN steuern (wie „Spotify Connect“). Gegenstück: playtube-onyx/src/lan.rs.
 * Eine JSON-Nachricht pro Zeile über TCP (Port 47821); den PC findet die App per UDP-Broadcast
 * "ONYX_DISCOVER" an Port 47822. Übernommen aus Playtube Android (PcRemote.kt).
 */
data class PcDevice(val name: String, val host: String, val port: Int = PcProtocol.DEFAULT_PORT)

/** Was am PC gerade läuft (aus der "status"-Antwort, Zeiten in Sekunden). */
data class PcState(
    val title: String = "",
    val artist: String = "",
    val thumbnail: String = "",
    val playing: Boolean = false,
    val position: Double = 0.0,
    val duration: Double = 0.0,
    /** 0–100 */
    val volume: Int = 100,
    val liked: Boolean = false,
    /** "NONE", "ALL" oder "ONE" */
    val repeatMode: String = "NONE",
    /** 0 = aus, 1 = in der Playlist, 2 = mit neuen Songs */
    val shuffleMode: Int = 0,
) {
    val hasTrack: Boolean get() = title.isNotEmpty()
}

object PcProtocol {
    const val DEFAULT_PORT = 47821
    const val DISCOVERY_PORT = 47822
    private const val DISCOVERY_REQUEST = "ONYX_DISCOVER"
    private const val CONNECT_TIMEOUT_MS = 4_000
    private const val READ_TIMEOUT_MS = 6_000

    /** Antwort eines PCs auf die Suche -> Gerät, oder null, wenn es kein Onyx ist. */
    fun parseDiscoveryReply(text: String, host: String): PcDevice? {
        val json = try {
            JSONObject(text)
        } catch (_: Exception) {
            return null
        }
        if (json.optString("service") != "onyx") return null
        val port = json.optInt("port", DEFAULT_PORT).takeIf { it in 1..65535 } ?: return null
        val name = json.optString("name").trim().take(60).ifBlank { host }
        return PcDevice(name, host, port)
    }

    /** "status"-Antwort -> [PcState]; null, wenn sie keinen Stand enthält. */
    fun parseState(reply: JSONObject): PcState? {
        val state = reply.optJSONObject("state") ?: return null
        val tab = state.optJSONObject("tabs")?.optJSONObject("music")
        return PcState(
            title = tab.text("title"),
            artist = tab.text("subtitle"),
            thumbnail = tab.text("thumbnail").takeIf { it.startsWith("https://") }.orEmpty(),
            playing = tab?.optBoolean("playing") ?: false,
            position = tab?.optDouble("currentTime")?.takeIf { it.isFinite() } ?: 0.0,
            duration = tab?.optDouble("duration")?.takeIf { it.isFinite() } ?: 0.0,
            volume = (tab?.optDouble("volume")?.takeIf { it.isFinite() } ?: 100.0).toInt().coerceIn(0, 100),
            liked = tab?.optString("likeStatus").equals("like", ignoreCase = true),
            repeatMode = tab.text("repeatMode").uppercase().ifEmpty { "NONE" },
            shuffleMode = tab?.optInt("shuffleMode", 0) ?: 0,
        )
    }

    /** Textfeld ohne JSON-null ("null" als Text wäre sonst sichtbar). */
    private fun JSONObject?.text(key: String): String =
        if (this == null || isNull(key)) "" else optString(key)

    /** Sucht Onyx-PCs im WLAN (blockiert bis [timeoutMs], nicht auf dem Hauptthread). */
    fun discover(timeoutMs: Int = 1500): List<PcDevice> {
        val found = LinkedHashMap<String, PcDevice>()
        try {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = 300
                val request = DISCOVERY_REQUEST.toByteArray()
                val broadcast = InetAddress.getByName("255.255.255.255")
                socket.send(DatagramPacket(request, request.size, broadcast, DISCOVERY_PORT))
                val deadline = System.currentTimeMillis() + timeoutMs
                val buffer = ByteArray(1024)
                while (System.currentTimeMillis() < deadline) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    val host = packet.address.hostAddress ?: continue
                    val text = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    parseDiscoveryReply(text, host)?.let { found["${it.host}:${it.port}"] = it }
                }
            }
        } catch (_: IOException) {
            // Kein WLAN o. ä. -> leere Liste; die IP-Adresse lässt sich von Hand eingeben.
        }
        return found.values.toList()
    }

    /** Fehlermeldung des PCs (z. B. "Falscher Code"). */
    class RemoteException(message: String) : IOException(message)

    /** Eine offene Verbindung zum PC. Alle Aufrufe blockieren – nur im Hintergrund nutzen. */
    class Connection private constructor(private val socket: Socket) : Closeable {
        private val reader: BufferedReader = socket.getInputStream().bufferedReader(Charsets.UTF_8)
        private val writer: BufferedWriter = socket.getOutputStream().bufferedWriter(Charsets.UTF_8)
        private var nextId = 1

        @Synchronized
        fun request(command: String, fill: JSONObject.() -> Unit = {}): JSONObject {
            val id = nextId++
            val message = JSONObject().put("id", id).put("cmd", command).apply(fill)
            writer.write(message.toString())
            writer.write("\n")
            writer.flush()
            while (true) {
                val line = reader.readLine() ?: throw IOException("Verbindung getrennt")
                val reply = try {
                    JSONObject(line)
                } catch (_: Exception) {
                    continue
                }
                if (reply.optInt("id", -1) != id) continue
                if (!reply.optBoolean("ok")) throw RemoteException(reply.optString("error", "Fehler"))
                return reply
            }
        }

        override fun close() {
            try {
                socket.close()
            } catch (_: IOException) {
            }
        }

        companion object {
            fun open(device: PcDevice): Connection {
                val socket = Socket()
                try {
                    socket.connect(InetSocketAddress(device.host, device.port), CONNECT_TIMEOUT_MS)
                    socket.soTimeout = READ_TIMEOUT_MS
                    socket.tcpNoDelay = true
                } catch (e: IOException) {
                    socket.close()
                    throw e
                }
                return Connection(socket)
            }
        }
    }
}
