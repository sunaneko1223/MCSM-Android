package io.github.sunaneko1223.mcsm.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetPolicyTest {
    @Test fun httpOnLanIsAllowed() {
        for (u in listOf("http://192.168.1.20:8790", "http://10.0.0.5", "http://my-pc:8790", "http://pc.ts.net:8790", "http://[fd00::1]:8790", "http://100.100.1.2")) {
            assertTrue(u, NetPolicy.isAllowedBase(u))
        }
    }

    @Test fun httpOverInternetIsBlocked() {
        for (u in listOf("http://203.0.113.7:8791", "http://example.com", "http://[2001:db8::1]:8791", "ftp://192.168.1.2",
            "http://134744072", "http://0x08080808", "http://010.1.1.1", "http://192.168.1.5.nip.io")) {
            assertFalse(u, NetPolicy.isAllowedBase(u))
        }
    }

    @Test fun httpsIsAlwaysAllowed() {
        assertTrue(NetPolicy.isAllowedBase("https://203.0.113.7:8791"))
        assertTrue(NetPolicy.isAllowedBase("https://example.com"))
    }
}
