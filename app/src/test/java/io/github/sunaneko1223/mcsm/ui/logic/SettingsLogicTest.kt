package io.github.sunaneko1223.mcsm.ui.logic

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsLogicTest {
    private fun j(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test fun parentOfGroupsRelatedKeys() {
        val keys = setOf("enable-rcon", "rcon.port", "resource-pack", "resource-pack-sha1", "motd")
        assertEquals("enable-rcon", SettingsLogic.parentOf("rcon.port", keys))
        assertEquals("resource-pack", SettingsLogic.parentOf("resource-pack-sha1", keys))
        assertNull(SettingsLogic.parentOf("motd", keys))
    }

    @Test fun memoryMustBePositive() {
        assertNotNull(SettingsLogic.launchProblem("java", "", "2048"))
        assertNotNull(SettingsLogic.launchProblem("java", "1024", "0"))
        assertNotNull(SettingsLogic.launchProblem("java", "1024", ""))
        assertNull(SettingsLogic.launchProblem("java", "1024", "2048"))
    }

    @Test fun minAboveMaxIsRejected() = assertNotNull(SettingsLogic.launchProblem("java", "4096", "2048"))

    @Test fun nativeAndPhpNeedFewerFields() {
        assertNull(SettingsLogic.launchProblem("native", "", ""))
        assertNull(SettingsLogic.launchProblem("php", "", "512")) // 最小メモリは Java だけ
        assertNotNull(SettingsLogic.launchProblem("php", "", ""))
    }

    @Test fun memoryIsClampedToMinimum() {
        assertEquals(128, SettingsLogic.clampMem("64", 128))
        assertEquals(2048, SettingsLogic.clampMem("2048", 512))
    }

    @Test fun jvmArgsSplitOnSpaces() = assertEquals(listOf("-Xa", "-Db=1"), SettingsLogic.jvmArgs("  -Xa   -Db=1 "))

    @Test fun javaChoicesOnlyFromListing() {
        val l = j("""{"managed":[{"major":21,"path":"C:/m/21"}],"others":[{"major":8,"path":"C:/o/8"},{"major":17,"path":"C:/m/21"}]}""")
        val c = SettingsLogic.javaChoices("C:/cur", l)
        assertEquals(listOf("C:/cur", "C:/o/8", "C:/m/21"), c.map { it.first })
        assertEquals(1, SettingsLogic.javaChoices("C:/m/21", l).count { it.first == "C:/m/21" })
    }

    @Test fun reloadKeepsBusySections() {
        val all = setOf("game", "info", "launch", "ports")
        assertEquals(setOf("info", "ports"), SettingsLogic.rebuild(all, busy = setOf("game", "launch"), force = false))
        assertEquals(all, SettingsLogic.rebuild(all, busy = setOf("game"), force = true))
    }
}
