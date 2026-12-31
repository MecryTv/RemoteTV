package de.mecrytv.remotetv

import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RokuTest {
    private fun info(mode: String, power: String = "PowerOn") = """<?xml version="1.0"?><device-info>
        <vendor-name>SHARP</vendor-name><model-name>50FJ2E</model-name><screen-size>50</screen-size>
        <wifi-mac>02:00:00:aa:bb:cc</wifi-mac><power-mode>$power</power-mode>
        <ecp-setting-mode>$mode</ecp-setting-mode></device-info>"""

    @Test fun `liest Geraeteinfo`() {
        val i = parseInfo("192.168.0.82", info("enabled"))
        assertEquals(Tv("192.168.0.82", "Sharp Roku TV", "50FJ2E", "50", "02:00:00:aa:bb:cc"), i.tv)
        assertTrue(i.isOn && i.controllable)
        assertFalse(parseInfo("x", info("limited")).controllable)
        assertFalse(parseInfo("x", info("enabled", "Ready")).isOn)
    }

    @Test fun `erkennt laufende App`() {
        assertEquals("YouTube", parseActiveApp("""<active-app><app id="837" type="appl" version="2">YouTube</app></active-app>"""))
        assertEquals("Plex & mehr", parseActiveApp("""<active-app><app id="1" type="appl">Plex &amp; mehr</app></active-app>"""))
        assertNull(parseActiveApp("<active-app><app>Roku</app></active-app>"))
    }

    @Test fun `nimmt nur Adressen aus dem Heimnetz`() {
        listOf("192.168.0.82", "10.0.0.1", "172.16.5.4", "172.31.0.1").forEach { assertTrue(it, isPrivateIp(it)) }
        listOf("8.8.8.8", "172.32.0.1", "192.168.0", "192.168.0.256", "192.168.0.1.1", "", "a.b.c.d", "192.168.0.-1", "192.168.0.1/x", "+10.0.0.1")
            .forEach { assertFalse(it, isPrivateIp(it)) }
    }

    @Test fun `zerlegt Text in Zeichen`() {
        assertEquals(listOf("keypress/Lit_a", "keypress/Lit_%20", "keypress/Lit_%C3%BC", "keypress/Lit_%2F"), textCommands("a ü/"))
        assertEquals(listOf("keypress/Lit_%F0%9F%98%80"), textCommands("😀"))
    }

    @Test fun `baut Weckpaket`() {
        val p = magicPacket("02:00:00:aa:bb:cc")!!
        assertEquals(102, p.size)
        assertArrayEquals(byteArrayOf(-1, -1, 2, 0, 0), p.copyOfRange(4, 9))
        assertNull(magicPacket(""))
        assertNull(magicPacket("zz:00:00:00:00:00"))
    }

    @Test fun `sendet Befehle per POST und meldet Ablehnung`() {
        val calls = mutableListOf<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { x ->
            calls += "${x.requestMethod} ${x.requestURI}"
            x.sendResponseHeaders(if (x.requestURI.path.endsWith("Home")) 403 else 200, -1)
            x.close()
        }
        server.start()
        try {
            val roku = Roku(server.address.port)
            roku.send("127.0.0.1", "launch/837")
            assertThrows(IOException::class.java) { roku.send("127.0.0.1", "keypress/Home") }
            assertEquals(listOf("POST /launch/837", "POST /keypress/Home"), calls)
        } finally {
            server.stop(0)
        }
    }

    @Test fun `riesige Antworten und Umleitungen werden abgelehnt`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val calls = mutableListOf<String>()
        server.createContext("/") { x ->
            calls += x.requestURI.path
            val isRedirect = x.requestURI.path.endsWith("umleitung")
            if (isRedirect) x.responseHeaders.add("Location", "/intern")
            x.sendResponseHeaders(if (isRedirect) 302 else 200, if (isRedirect) -1 else 0)
            // Die App legt mittendrin auf.
            if (!isRedirect) runCatching { repeat(400) { x.responseBody.write(ByteArray(8192)) } }
            runCatching { x.close() }
        }
        server.start()
        try {
            val roku = Roku(server.address.port)
            assertThrows(IOException::class.java) { roku.info("127.0.0.1") }
            assertThrows(IOException::class.java) { roku.icon("127.0.0.1", "12") }
            assertThrows(IOException::class.java) { roku.icon("127.0.0.1", "umleitung") }
            assertFalse("/intern" in calls)
        } finally {
            server.stop(0)
        }
    }

    @Test fun `vergleicht Versionen als Zahlen`() {
        assertTrue(isNewer("1.10", "1.9"))
        assertTrue(isNewer("2.0", "1.9.9"))
        assertTrue(isNewer("1.9.1", "1.9"))
        assertFalse(isNewer("1.9", "1.9"))
        assertFalse(isNewer("1.8", "1.9"))
    }
}
