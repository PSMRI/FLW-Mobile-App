package org.piramalswasthya.sakhi.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64
import javax.xml.parsers.DocumentBuilderFactory

/** Guards the server key fingerprints: a wrong one can stop every phone from connecting (FLW-1312). */
class NetworkSecurityConfigTest {

    private val pins: List<String> = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(File("src/main/res/xml/network_security_config.xml"))
        .getElementsByTagName("pin")
        .let { nodes -> List(nodes.length) { nodes.item(it).textContent.trim() } }

    @Test
    fun `current key is present and all keys are different and well formed`() {
        assertTrue("Current server key is missing", CURRENT_KEY in pins)
        // TODO FLW-1312: require 3 keys once the two spare keys are added
        assertEquals("The same key is listed twice", pins.size, pins.toSet().size)
        pins.forEach { assertEquals(it, 32, Base64.getDecoder().decode(it).size) }
    }

    /** Dummy fingerprints must never be active in a build. */
    @Test
    fun `no dummy fingerprints are left`() {
        pins.forEach { pin ->
            assertFalse("Replace the dummy fingerprint $pin", pin.startsWith("AAAAAAAA") || pin.startsWith("BBBBBBBB"))
        }
    }

    private companion object {
        const val CURRENT_KEY = "JGqJd7U274LfGeeFeTusrC/wPBdAmCbEWr2cETRW4uc="
    }
}
