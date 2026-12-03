package com.nciautomation.dock

import com.nciautomation.dock.data.PairLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PairLinkTest {
    private fun q(vararg kv: Pair<String, String>): (String) -> String? = { k -> kv.toMap()[k] }
    private val token = "ABCDEFGHIJKLMNOP" // 16 caracteres Base32 = 10 bytes

    @Test fun acceptsTheMacLink() {
        val l = PairLink.parse("ncidock", "pair", q("h" to "192.168.1.20", "p" to "47420", "t" to token, "f" to "ab:cd:ef:01", "n" to "MacBook de Ana"))!!
        assertEquals("192.168.1.20", l.host); assertEquals(47420, l.port); assertEquals(10, l.token.size); assertEquals("MacBook de Ana", l.macName)
    }

    @Test fun rejectsAnythingElse() {
        assertNull(PairLink.parse("https", "pair", q("h" to "1.2.3.4", "t" to token)))
        assertNull(PairLink.parse("ncidock", "timer", q("h" to "1.2.3.4", "t" to token)))
        assertNull("token corto", PairLink.parse("ncidock", "pair", q("h" to "1.2.3.4", "t" to "ABCD")))
        assertNull("host con rutas", PairLink.parse("ncidock", "pair", q("h" to "evil.com/x?y", "t" to token)))
        assertNull("sin host", PairLink.parse("ncidock", "pair", q("t" to token)))
    }

    @Test fun cleansTheNameAndDefaultsThePort() {
        val l = PairLink.parse("ncidock", "pair", q("h" to "mac.local", "t" to token, "f" to "ab:cd", "n" to "<b>Mac</b>\n"))!!
        assertEquals("bMacb", l.macName); assertEquals(47420, l.port)
        assertNotNull(PairLink.parse("ncidock", "pair", q("h" to "mac.local", "p" to "80", "t" to token, "f" to "ab:cd")))
        assertNull("sin huella no se empareja", PairLink.parse("ncidock", "pair", q("h" to "mac.local", "t" to token)))
    }
}
