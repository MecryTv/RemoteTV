package de.mecrytv.remotetv

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder

data class Tv(val ip: String, val name: String, val model: String, val size: String, val mac: String)

/** [controllable] ist false, solange der Netzwerkzugriff am Fernseher auf „Eingeschränkt“ steht. */
data class TvInfo(val tv: Tv, val isOn: Boolean, val controllable: Boolean)

data class TvApp(val id: String, val name: String, val port: String = "")

val APPS = listOf(
    TvApp("837", "YouTube"), TvApp("12", "Netflix"), TvApp("13", "Prime Video"),
    TvApp("291097", "Disney Plus"), TvApp("184789", "WOW"),
)
val INPUTS = listOf(
    TvApp("tvinput.hdmi1", "PlayStation 4", "HDMI 1"), TvApp("tvinput.hdmi2", "HDMI 2"),
    TvApp("tvinput.hdmi3", "MagentaTV One", "HDMI 3"), TvApp("tvinput.dtv", "Kabelfernsehen", "Antenne"),
)

/** Beschriftung und Befehl der Roku-Schnittstelle (ECP). */
enum class Key(val label: String, val ecp: String) {
    Power("Ein/Aus", "Power"), Up("Hoch", "Up"), Down("Runter", "Down"), Left("Links", "Left"), Right("Rechts", "Right"),
    Ok("OK", "Select"), Back("Zurück", "Back"), Home("Startseite", "Home"), Options("Optionen", "Info"),
    VolumeUp("Lauter", "VolumeUp"), VolumeDown("Leiser", "VolumeDown"), Mute("Stumm", "VolumeMute"),
    Rewind("Zurückspulen", "Rev"), Play("Wiedergabe/Pause", "Play"), Forward("Vorspulen", "Fwd"), Delete("Löschen", "Backspace"),
}

/** Nur Adressen aus dem Heimnetz, damit nie etwas unverschlüsselt ins Internet geht. */
fun isPrivateIp(s: String): Boolean {
    val p = s.split(".").map { part -> part.takeIf { it.length in 1..3 && it.all { c -> c in '0'..'9' } }?.toInt() ?: return false }
    if (p.size != 4 || p.any { it > 255 }) return false
    return p[0] == 10 || p[0] == 192 && p[1] == 168 || p[0] == 172 && p[1] in 16..31
}

/** Ist das Handy im selben Netz wie [ip]? Nur dann heißt „keine Antwort“, dass der Fernseher aus ist. */
fun isInSameNet(ip: String): Boolean {
    val net = ip.substringBeforeLast('.') + "."
    return NetworkInterface.getNetworkInterfaces().asSequence().flatMap { it.inetAddresses.asSequence() }
        .any { it.hostAddress.orEmpty().startsWith(net) }
}

private fun tag(xml: String, name: String) =
    Regex("<$name(?: [^<>]*)?>([^<]*)</$name>").find(xml)?.groupValues?.get(1).orEmpty()
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")

fun parseInfo(ip: String, xml: String) = TvInfo(
    Tv(
        ip,
        // „SHARP“ wird „Sharp“, Kürzel wie „TCL“ bleiben.
        name = tag(xml, "vendor-name").let { v -> if (v.length > 3) v.lowercase().replaceFirstChar(Char::uppercase) else v }
            .plus(" Roku TV").trim(),
        model = tag(xml, "model-name"),
        size = tag(xml, "screen-size"),
        mac = tag(xml, "wifi-mac"),
    ),
    isOn = tag(xml, "power-mode") == "PowerOn",
    // Ältere Geräte kennen die Einstellung nicht und nehmen Befehle immer an.
    controllable = tag(xml, "ecp-setting-mode") !in setOf("limited", "disabled"),
)

/** Name der laufenden App, null auf der Startseite. */
fun parseActiveApp(xml: String): String? {
    val m = Regex("<app id=\"([^\"]+)\"[^<>]*>([^<]*)</app>").find(xml) ?: return null
    val id = m.groupValues[1]
    return (APPS + INPUTS).find { it.id == id }?.name ?: tag(xml, "app").ifBlank { null }
}

/** Wiedergabe laut Fernseher, etwa „play“, „pause“ oder „close“. */
fun parsePlayer(xml: String) = Regex("<player [^<>]*state=\"([a-z]+)\"").find(xml)?.groupValues?.get(1).orEmpty()

/** Roku erwartet Text Zeichen für Zeichen. */
fun textCommands(text: String): List<String> = buildList {
    var i = 0
    while (i < text.length) {
        val n = Character.charCount(text.codePointAt(i))
        add("keypress/Lit_" + URLEncoder.encode(text.substring(i, i + n), "UTF-8").replace("+", "%20"))
        i += n
    }
}

fun magicPacket(mac: String): ByteArray? {
    val b = mac.split(":", "-").map { it.toIntOrNull(16)?.toByte() ?: return null }
    if (b.size != 6) return null
    return ByteArray(6) { -1 } + ByteArray(96) { b[it % 6] }
}

/** Nach einer Pause schläft das WLAN des Fernsehers, die erste Antwort braucht dann einige Sekunden. */
private const val TIMEOUT_MS = 5000

/**
 * Verbindungsversuche in ms, zusammen [TIMEOUT_MS]. Setzt das WLAN kurz aus, wartet das System sonst 1 bis 3 s bis zum
 * nächsten Versuch. Gesendet wird erst nach dem Verbinden, kein Befehl kommt also doppelt an.
 */
private val CONNECT_TRIES = listOf(300, 300, 400, 500, 500, 1000, 2000)

/** Ein falscher Fernseher im WLAN soll die App weder mit riesigen noch mit endlos tröpfelnden Antworten lahmlegen. */
internal fun InputStream.readAtMost(limit: Int): ByteArray {
    val end = System.nanoTime() + 10_000_000_000
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val n = read(buffer)
        if (n < 0) return out.toByteArray()
        out.write(buffer, 0, n)
        if (out.size() > limit || System.nanoTime() > end) throw IOException("Antwort ist zu groß oder zu langsam")
    }
}

/** Blockierende Zugriffe auf den Fernseher, immer aus Dispatchers.IO aufrufen. */
class Roku(private val port: Int = 8060) {

    private fun connect(ip: String, path: String, post: Boolean): HttpURLConnection {
        for (timeout in CONNECT_TRIES) {
            val c = URL("http://$ip:$port/$path").openConnection() as HttpURLConnection
            c.connectTimeout = timeout
            c.readTimeout = TIMEOUT_MS
            c.instanceFollowRedirects = false
            if (post) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setFixedLengthStreamingMode(0)
            }
            try {
                c.connect()
                return c
            } catch (_: SocketTimeoutException) {
                c.disconnect()
            }
        }
        throw SocketTimeoutException("Fernseher antwortet nicht")
    }

    private fun request(ip: String, path: String, post: Boolean, limit: Int = 64_000): ByteArray {
        val c = connect(ip, path, post)
        try {
            if (post) c.outputStream.close()
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.use { it.readAtMost(limit) }
        } finally {
            c.disconnect()
        }
    }

    fun info(ip: String): TvInfo {
        val xml = try {
            request(ip, "query/device-info", false)
        } catch (_: SocketTimeoutException) {
            request(ip, "query/device-info", false)
        }
        return parseInfo(ip, xml.decodeToString())
    }

    fun activeApp(ip: String) = parseActiveApp(request(ip, "query/active-app", false).decodeToString())
    fun player(ip: String) = parsePlayer(request(ip, "query/media-player", false).decodeToString())
    fun icon(ip: String, id: String) = request(ip, "query/icon/$id", false, limit = 2_000_000)
    fun send(ip: String, command: String) { request(ip, command, true) }

    /** Fragt per SSDP ins WLAN, welche Roku-Geräte da sind. */
    fun discover(): List<TvInfo> {
        val ask = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 1\r\nST: roku:ecp\r\n\r\n".toByteArray()
        val ips = linkedSetOf<String>()
        DatagramSocket().use { s ->
            s.soTimeout = 400
            val group = InetAddress.getByName("239.255.255.250")
            var end = System.nanoTime() + 2_600_000_000
            var next = 0L
            while (System.nanoTime() < end) {
                // UDP geht im WLAN gern verloren, deshalb mehrmals fragen.
                if (System.nanoTime() > next) {
                    s.send(DatagramPacket(ask, ask.size, group, 1900))
                    next = System.nanoTime() + 700_000_000
                }
                val p = DatagramPacket(ByteArray(2048), 2048)
                try {
                    s.receive(p)
                    if (String(p.data, 0, p.length).contains("roku", ignoreCase = true)) {
                        // Nach dem ersten Treffer nur noch kurz auf weitere Fernseher warten.
                        if (ips.isEmpty()) end = minOf(end, System.nanoTime() + 500_000_000)
                        p.address.hostAddress?.let(ips::add)
                    }
                } catch (_: SocketTimeoutException) {
                }
            }
        }
        return ips.filter(::isPrivateIp).mapNotNull { runCatching { info(it) }.getOrNull() }
    }

    /** Weckt einen Fernseher, dessen WLAN schläft. */
    fun wake(mac: String) {
        val data = magicPacket(mac) ?: return
        DatagramSocket().use {
            it.broadcast = true
            it.send(DatagramPacket(data, data.size, InetAddress.getByName("255.255.255.255"), 9))
        }
    }
}
