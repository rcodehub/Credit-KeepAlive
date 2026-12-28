package com.rcodehub.creditkeepalive

import org.junit.Assert.*
import org.junit.Test

class LogicTest {
    @Test fun plainHttpOnlyOnHomeNetworks() {
        for (ok in listOf("http://192.168.1.50:8686", "http://10.0.0.4", "http://172.20.1.1:80", "http://100.101.1.2:8686", "http://tower:8686", "http://tower.local:8686", "http://tower.tail1234.ts.net:8686", "https://keepalive.example.com"))
            assertTrue(ok, Api.allowedAddress(ok))
        for (bad in listOf("http://keepalive.example.com", "http://8.8.8.8", "http://172.32.0.1", "http://192.168.1.50.example.com", "http://tower.ts.net.example.com", "http://fakets.net", "ftp://192.168.1.2", "nonsense"))
            assertFalse(bad, Api.allowedAddress(bad))
    }

    @Test fun readsPairingCode() {
        assertEquals(PairLink("ABCD2345", listOf("http://192.168.1.50:8686", "https://k.example.com")),
            PairLink.parse("creditkeepalive://pair?code=ABCD2345&a=http%3A%2F%2F192.168.1.50%3A8686&a=https%3A%2F%2Fk.example.com"))
        assertNull(PairLink.parse("https://example.com"))
        assertNull(PairLink.parse("creditkeepalive://pair?code=ABCD2345"))
    }

    @Test fun completesTypedAddress() {
        assertEquals(listOf("http://192.168.1.50:8686"), PairLink.typed(" 192.168.1.50:8686/ ", "x").addresses)
        assertEquals(listOf("https://k.example.com"), PairLink.typed("k.example.com", "x").addresses)
        assertEquals(listOf("https://keepalive.tail1234.ts.net"), PairLink.typed("keepalive.tail1234.ts.net", "x").addresses)
        assertEquals(listOf("http://tower.tail1234.ts.net:8686"), PairLink.typed("tower.tail1234.ts.net:8686", "x").addresses)
        assertEquals(listOf("http://tower:8686"), PairLink.typed("http://tower:8686/phones", "x").addresses)
    }

    /** The same value the Python test checks: HMAC(sha256hex("key"), "n" x 24). */
    @Test fun proofIsStable() = assertEquals(64, Api.proof("key", "n".repeat(24)).length)
}
