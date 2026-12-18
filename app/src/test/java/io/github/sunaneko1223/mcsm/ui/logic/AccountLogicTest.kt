package io.github.sunaneko1223.mcsm.ui.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountLogicTest {
    @Test fun deviceIcon() {
        assertEquals("📱", AccountLogic.deviceIcon("MCSMアプリ (Pixel)")); assertEquals("🌐", AccountLogic.deviceIcon("Chrome"))
    }

    @Test fun serversText() {
        assertEquals("すべて", AccountLogic.serversText(null, true)); assertEquals("a・b", AccountLogic.serversText(listOf("a", "b"), false))
        assertEquals("なし", AccountLogic.serversText(emptyList(), false))
    }

    @Test fun webRoleDefaultsToPendingRole() {
        assertEquals("operator", AccountLogic.webRole("operator")); assertEquals("viewer", AccountLogic.webRole("viewer"))
        assertEquals("viewer", AccountLogic.webRole("admin")); assertEquals("viewer", AccountLogic.webRole(""))
    }

    @Test fun pendingRules() {
        assertTrue(AccountLogic.adminPending("admin")); assertFalse(AccountLogic.adminPending("operator"))
        assertEquals("管理者の招待(端末)は PC の MCSM から許可してください。", AccountLogic.ADMIN_PENDING_NOTE)
    }

    @Test fun hoursLabels() {
        assertEquals(listOf(1 to "1時間", 24 to "24時間", 168 to "7日"), AccountLogic.HOURS)
    }

    @Test fun internetIpsSortedUnique() {
        assertEquals(listOf("8.8.8.8"), Logic.internetIps(listOf("192.168.0.2", "8.8.8.8", "8.8.8.8", "")))
    }

    @Test fun passwordChangeBody() {
        assertEquals("パスワードを変えました。ほかの端末はログアウトしました", AccountLogic.PW_DONE)
    }
}
