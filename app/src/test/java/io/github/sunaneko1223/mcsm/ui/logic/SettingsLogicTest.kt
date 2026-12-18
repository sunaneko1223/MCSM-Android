package io.github.sunaneko1223.mcsm.ui.logic

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import io.github.sunaneko1223.mcsm.ui.SaveResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test fun resaveOnlyAfterSaved() {
        assertTrue(SettingsLogic.resave(SaveResult.Saved, changed = true))
        assertFalse(SettingsLogic.resave(SaveResult.Saved, changed = false))
        for (r in listOf(SaveResult.Failed, SaveResult.Cancelled, SaveResult.Theirs, SaveResult.NoChange)) assertFalse(SettingsLogic.resave(r, changed = true))
    }

    @Test fun jvmPresetsFitTypeVersionAndMemory() {
        val v = SettingsLogic.jvmPresets("vanilla", "1.20.1", null, 2048)
        assertEquals(listOf("なし" to true, "Aikar's flags" to false, "G1GC(軽め)" to false), v.map { it.title to it.rec })
        val big = SettingsLogic.jvmPresets("paper", "1.21.4", null, 12288)
        assertEquals("Aikar's flags(12GB以上向け)", big[1].title)
        assertTrue(big[1].args.contains("G1HeapRegionSize=16M") && big[1].rec)
        assertEquals("-XX:+UseZGC -XX:+ZGenerational", big.last().args)
        assertEquals("-XX:+UseZGC", SettingsLogic.jvmPresets("paper", "", 23, 2048).last().args)
    }

    @Test fun presetKeepsAddonsAndAddAppends() {
        val cur = listOf("-XX:+UseG1GC", "-Dfile.encoding=UTF-8")
        assertEquals("-XX:+UseZGC -Dfile.encoding=UTF-8", SettingsLogic.pickPreset("-XX:+UseZGC", cur))
        assertEquals("-Dfile.encoding=UTF-8", SettingsLogic.pickPreset("", cur))
        assertEquals("-Xa -Dfile.encoding=UTF-8", SettingsLogic.addArg("-Dfile.encoding=UTF-8", listOf("-Xa")))
    }

    @Test fun portClashNamesOtherServers() {
        val list = listOf(j("""{"name":"a","port":25565}"""), j("""{"name":"b","port":25565}"""), j("""{"name":"c","port":25566}"""), j("""{"name":"me","port":25565}"""))
        assertEquals("「a」「b」も同じポート 25565 です。同時には起動できません。", SettingsLogic.portClash("me", "25565", list))
        assertNull(SettingsLogic.portClash("me", "25567", list))
    }

    @Test fun defaultTextLikeWeb() {
        assertEquals("オン", SettingsLogic.defText(j("""{"kind":"bool","default":true}""")))
        assertEquals("ふつう", SettingsLogic.defText(j("""{"kind":"enum","default":"normal","options":[["normal","ふつう"]]}""")))
        assertEquals("(空)", SettingsLogic.defText(j("""{"kind":"str","default":""}""")))
        assertEquals("20", SettingsLogic.defText(j("""{"kind":"int","default":20}""")))
    }
}
