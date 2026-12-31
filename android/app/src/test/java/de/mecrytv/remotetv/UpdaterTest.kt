package de.mecrytv.remotetv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

fun releaseJson(version: String, size: Int, sha256: String) =
    """{"tag_name":"v$version","body":"**Neu**\n\n- Erstens **fett** und [Link](https://x.y)\r\n- Zweitens\n\n**Installieren:** so",
    "assets":[{"name":"anderes.zip","size":1},{"name":"Remote-TV-$version.apk","size":$size,"digest":"sha256:$sha256"}]}"""

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UpdaterTest {
    private val hash = "ab".repeat(32)

    @Test fun `liest Version, Neuerungen und Pruefsumme aus dem Release`() {
        assertEquals(Release("99.1", listOf("Erstens fett und Link", "Zweitens"), 5, hash), parseRelease(releaseJson("99.1", 5, hash)))
    }

    @Test fun `unbrauchbare Releases zaehlen nicht`() {
        for (bad in listOf("", "{}", "[]", releaseJson("1.9/../x", 5, hash), releaseJson("99.1", 5, "zz"), releaseJson("99.1", 0, hash), releaseJson("99.1", 60_000_000, hash))) {
            assertNull(bad, parseRelease(bad))
        }
    }
}
