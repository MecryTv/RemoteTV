package de.mecrytv.remotetv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Läuft nur mit gesetzter Umgebungsvariable ROKU_IP gegen den echten Fernseher. Schaltet den Ton zweimal um. */
class LiveTest {
    private val ip = System.getenv("ROKU_IP").orEmpty()

    @Test fun `echter Fernseher`() {
        assumeTrue(ip.isNotEmpty())
        val roku = Roku()
        val info = roku.info(ip)
        println("Gerät: ${info.tv.copy(mac = "***")} an=${info.isOn} steuerbar=${info.controllable} läuft=${roku.activeApp(ip)}")
        assertTrue(info.controllable)
        assertEquals("Sharp Roku TV", info.tv.name)
        assertEquals(102, magicPacket(info.tv.mac)?.size)
        repeat(2) { roku.send(ip, "keypress/VolumeMute") }
        APPS.forEach { assertTrue(it.name, roku.icon(ip, it.id).size > 500) }
        println("Gefunden: ${roku.discover().map { it.tv.ip }}")
    }
}
