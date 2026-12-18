package io.github.sunaneko1223.mcsm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class DeviceIdTest {
    @Test fun differentPcGivesDifferentId() {
        assertNotEquals(DeviceId.forPc("abc", "pc1"), DeviceId.forPc("abc", "pc2"))
        assertEquals(64, DeviceId.forPc("abc", "pc1").length)
        assertEquals("", DeviceId.forPc("abc", ""))
    }

    @Test fun samePcAndPhoneGivesSameId() {
        assertEquals(DeviceId.forPc("abc", "pc1"), DeviceId.forPc("abc", "pc1"))
    }

    @Test fun pcIdMustLookLikeOne() {
        assertEquals(true, DeviceId.validPcId("0123456789abcdef0123456789abcdef"))
        assertEquals(false, DeviceId.validPcId(""))
        assertEquals(false, DeviceId.validPcId("x".repeat(65)))
        assertEquals(false, DeviceId.validPcId("ab:cd"))
    }

    @Test fun modelNameIsHeaderSafe() {
        assertEquals("Pixel 8", DeviceId.safeModel("Pixel 8"))
        assertEquals("X", DeviceId.safeModel("小米X ")) // ヘッダーに入れられない文字は落とす
        assertEquals("unknown", DeviceId.safeModel("小米"))
        assertEquals("unknown", DeviceId.safeModel(null))
        assertEquals(40, DeviceId.safeModel("a".repeat(80)).length)
    }
}
