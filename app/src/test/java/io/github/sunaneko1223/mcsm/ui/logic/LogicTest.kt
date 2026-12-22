package io.github.sunaneko1223.mcsm.ui.logic

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    private fun j(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test fun canRespectsRoles() {
        val op = Logic.Me("a", "operator", false, listOf("*"))
        assertTrue(Logic.can(op, "operate")); assertFalse(Logic.can(op, "admin")); assertFalse(Logic.can(op, "owner"))
        assertTrue(Logic.can(Logic.Me("o", "admin", true, listOf("*")), "owner")); assertFalse(Logic.can(null, "view"))
        assertFalse(Logic.can(Logic.Me("a", "admin", false, listOf("*")), "owner"))
        assertTrue(Logic.can(Logic.Me("v", "viewer", false, listOf()), "view"))
        assertFalse(Logic.can(Logic.Me("v", "viewer", false, listOf()), "operate"))
        assertFalse(Logic.can(Logic.Me("x", "weird", false, listOf()), "view"))
    }

    @Test fun changedOnlyReturnsBase() {
        val (c, b) = Logic.changedOnly(mapOf("motd" to "a", "pvp" to "true"), mapOf("motd" to "b", "pvp" to "true"))
        assertEquals(mapOf("motd" to "b"), c); assertEquals(mapOf("motd" to "a"), b)
    }

    @Test fun conflictKinds() {
        val f = j("""{"error":"conflict","detail":{"keys":["motd"],"last":null}}""")
        val e = j("""{"error":"conflict","detail":{}}""")
        val o = j("""{"error":"not_allowed","message":"x"}""")
        assertEquals(Logic.ConflictKind.FIELDS, Logic.conflictKind(409, f))
        assertEquals(Logic.ConflictKind.FILE, Logic.conflictKind(409, e))
        assertEquals(Logic.ConflictKind.OTHER, Logic.conflictKind(409, o))
        assertEquals(Logic.ConflictKind.OTHER, Logic.conflictKind(409, null))
        assertNull(Logic.conflictKind(400, f))
    }

    @Test fun serverPathEncodes() {
        assertEquals("/servers/my%20world%2F%25/start", Logic.serverPath("my world/%", "/start"))
        assertEquals("/servers/%E3%81%82", Logic.serverPath("あ"))
    }

    @Test fun innerTabsHideForProxy() {
        assertEquals(listOf("dash", "console", "players", "worlds", "plugins", "backups", "schedules", "settings"),
            Logic.innerTabs("paper", false, false, false, true).map { it.first })
        assertFalse(Logic.innerTabs("velocity", true, false, false, true).any { it.first == "players" || it.first == "worlds" })
        assertEquals("Addon", Logic.innerTabs("bds", false, true, false, false).first { it.first == "plugins" }.second)
        assertEquals("Mod", Logic.innerTabs("fabric", false, false, true, true).first { it.first == "plugins" }.second)
        assertEquals("プラグイン", Logic.innerTabs("paper", false, false, false, true).first { it.first == "plugins" }.second)
    }

    @Test fun innerTabsHidePluginsWithoutAddons() {
        // Web: k.addons || k.key === "bds"
        assertFalse(Logic.innerTabs("vanilla", false, false, false, false).any { it.first == "plugins" })
        assertTrue(Logic.innerTabs("bds", false, true, false, false).any { it.first == "plugins" })
        assertTrue(Logic.innerTabs("bds", false, false, false, false).any { it.first == "plugins" })
        assertEquals("プラグイン・Mod", Logic.innerTabs("mohist", false, false, false, true, "プラグイン・Mod").first { it.first == "plugins" }.second)
        assertEquals("Addon", Logic.innerTabs("bds", false, true, false, true, "x").first { it.first == "plugins" }.second)
    }

    @Test fun historyPushCapsAndSkipsRepeat() {
        assertEquals(listOf("a"), Logic.historyPush(listOf("a"), "a"))
        assertEquals(listOf("a", "b"), Logic.historyPush(listOf("a"), "b"))
        val full = (1..50).map { "c$it" }
        val next = Logic.historyPush(full, "new")
        assertEquals(50, next.size); assertEquals("c2", next.first()); assertEquals("new", next.last())
    }

    @Test fun agoWording() {
        assertEquals("たった今", Logic.ago(100, 159))
        assertEquals("たった今", Logic.ago(200, 100))
        assertEquals("1 分前", Logic.ago(0, 60))
        assertEquals("59 分前", Logic.ago(0, 3599))
        assertEquals("1 時間前", Logic.ago(0, 3600))
        assertEquals("23 時間前", Logic.ago(0, 86399))
        assertEquals("1 日前", Logic.ago(0, 86400))
    }

    @Test fun whereTextKinds() {
        assertEquals("127.0.0.1(この PC)", Logic.whereText("127.0.0.1"))
        assertEquals("::1(この PC)", Logic.whereText("::1"))
        assertEquals("192.168.1.5(家の中)", Logic.whereText("192.168.1.5"))
        assertEquals("100.64.0.1(Tailscale)", Logic.whereText("100.64.0.1"))
        assertEquals("8.8.8.8(家の外)", Logic.whereText("8.8.8.8"))
        assertEquals("fe80::1(家の中)", Logic.whereText("fe80::1"))
        assertEquals("0.0.0.0", Logic.whereText("0.0.0.0"))
        assertEquals("", Logic.whereText(""))
    }

    @Test fun listButtonsByRole() {
        val stopped = j("""{"state":"STOPPED","allowed_actions":["start"]}""")
        val running = j("""{"state":"RUNNING","allowed_actions":["stop"]}""")
        val missing = j("""{"state":"STOPPED","missing":true,"allowed_actions":["start"]}""")
        val viewer = Logic.Me("v", "viewer", false, listOf("*"))
        val op = Logic.Me("o", "operator", false, listOf("*"))
        val ad = Logic.Me("a", "admin", false, listOf("*"))
        assertEquals(emptyList<String>(), Logic.listButtons(stopped, viewer))
        assertEquals(listOf("start"), Logic.listButtons(stopped, op))
        assertEquals(listOf("start", "delete"), Logic.listButtons(stopped, ad))
        assertEquals(listOf("stop"), Logic.listButtons(running, ad))
        assertEquals(listOf("start"), Logic.listButtons(missing, ad))
        assertEquals(emptyList<String>(), Logic.listButtons(stopped, null))
    }

    @Test fun listMetaAndState() {
        assertEquals("paper 1.21 ・ ポート 25565", Logic.listMeta(j("""{"kind":{"key":"paper"},"info":{"version":"1.21"},"port":25565}""")))
        assertEquals("ポート —", Logic.listMeta(j("""{}""")))
        assertEquals("フォルダなし", Logic.listState(j("""{"missing":true,"state_label":"停止中"}""")))
        assertEquals("稼働中 ・ 2人", Logic.listState(j("""{"state_label":"稼働中","online":["a","b"]}""")))
        assertEquals("停止中", Logic.listState(j("""{"state_label":"停止中"}""")))
    }

    @Test fun nextStepNeedsName() {
        assertNotNull(Logic.nextStep(1, mapOf("name" to "")))
        assertNotNull(Logic.nextStep(1, mapOf("name" to "   ")))
        assertNotNull(Logic.nextStep(1, emptyMap()))
        assertNull(Logic.nextStep(1, mapOf("name" to "a")))
        assertNotNull(Logic.nextStep(0, mapOf("type" to "paper")))
        assertNull(Logic.nextStep(0, mapOf("type" to "paper", "version" to "1.21")))
    }

    @Test fun migrateNotifyTurnsOnCurrentPcOnly() {
        val a = io.github.sunaneko1223.mcsm.data.Pc("a", "A", listOf("x"))
        val b = io.github.sunaneko1223.mcsm.data.Pc("b", "B", listOf("y"))
        assertEquals(listOf(false, true), Logic.migrateNotify(listOf(a, b), "b").map { it.notify })
        assertEquals(listOf(true, false), Logic.migrateNotify(listOf(a, b), null).map { it.notify })
        assertEquals(listOf(false, true), Logic.migrateNotify(listOf(a, b.copy(notify = true)), "a").map { it.notify })
        assertTrue(Logic.migrateNotify(emptyList(), null).isEmpty())
    }

    @Test fun mergeApiChangeKeepsNewerNotifyAndOwner() {
        val captured = io.github.sunaneko1223.mcsm.data.Pc("a", "A", listOf("x"), token = "t1")
        val stored = captured.copy(notify = true, owner = true, name = "PC")
        val changed = captured.copy(urls = listOf("y", "x"), token = "t2", pcId = "p")
        val m = Logic.mergeApiChange(stored, changed)!!
        assertEquals(listOf("y", "x"), m.urls)
        assertEquals("t2", m.token)
        assertEquals("p", m.pcId)
        assertTrue(m.notify && m.owner)
        assertEquals("PC", m.name)
        assertNull(Logic.mergeApiChange(null, changed)) // 消した PC は戻さない
    }

    @Test fun notifyKeyIsSortedIdsOfReadyTargets() {
        val a = io.github.sunaneko1223.mcsm.data.Pc("a", "A", listOf("x"), token = "t", notify = true)
        val b = io.github.sunaneko1223.mcsm.data.Pc("b", "B", listOf("y"), token = "t", notify = true)
        assertEquals(listOf("a", "b"), Logic.notifyKey(listOf(b, a)))
        assertEquals(Logic.notifyKey(listOf(a, b)), Logic.notifyKey(listOf(b, a.copy(urls = listOf("z"), token = "t2"))))
        assertEquals(listOf("a"), Logic.notifyKey(listOf(a, b.copy(notify = false))))
        assertEquals(listOf("a"), Logic.notifyKey(listOf(a, b.copy(token = ""))))
    }

    @Test fun eventsWaitAfter401UntilTokenChanges() {
        assertEquals(false, Logic.waitForLogin(null, "t"))
        assertEquals(true, Logic.waitForLogin("t", "t"))
        assertEquals(false, Logic.waitForLogin("t", "t2"))
    }

    @Test fun startsAtLastPc() {
        val a = io.github.sunaneko1223.mcsm.data.Pc("a", "A", emptyList()); val b = io.github.sunaneko1223.mcsm.data.Pc("b", "B", emptyList())
        assertEquals("b", Logic.startRoute(listOf(a, b), "b")); assertEquals("pcs", Logic.startRoute(listOf(a, b), "gone"))
        assertEquals("pcs", Logic.startRoute(emptyList(), null))
    }

    @Test fun fullRenderOnlyWhenKeyOrSetChanges() {
        assertFalse(Logic.needsFullRender("list" to setOf("a"), "list" to setOf("a")))
        assertTrue(Logic.needsFullRender("list" to setOf("a"), "list" to setOf("a", "b")))
        assertFalse(Logic.needsFullRender("create" to setOf("a"), "create" to setOf("a", "b")))
        assertFalse(Logic.needsFullRender("pc:server:x" to setOf("x"), "pc:server:x" to setOf("x", "b")))
        assertFalse(Logic.needsFullRender("pc:create" to setOf("a"), "pc:create" to setOf("a", "b")))
        assertTrue(Logic.needsFullRender("pc:server:x" to setOf("x"), "pc:server:y" to setOf("x")))
        assertTrue(Logic.needsFullRender("list" to setOf("a"), "create" to setOf("a")))
        assertTrue(Logic.needsFullRender(null, "list" to setOf("a")))
    }

    @Test fun firstNameLoadIsNotAChange() {
        assertFalse(Logic.needsFullRender("list" to null, "list" to setOf("a")))
        assertTrue(Logic.needsFullRender("list" to null, "server" to setOf("a")))
        assertTrue(Logic.needsFullRender(null, "list" to null))
    }

    @Test fun authChecksMatchWeb() {
        assertEquals("", Logic.checkName("abc_12"))
        assertEquals("英数字と _ で 3〜16 文字にしてください", Logic.checkName("ab"))
        assertEquals("英数字と _ で 3〜16 文字にしてください", Logic.checkName("a".repeat(17)))
        assertEquals("英数字と _ で 3〜16 文字にしてください", Logic.checkName("あいう"))
        assertEquals(Logic.PwCheck("8 文字以上にしてください", ""), Logic.checkPassword("short", "short"))
        assertEquals(Logic.PwCheck("", "同じパスワードを入れてください"), Logic.checkPassword("longenough", "other"))
        assertEquals(Logic.PwCheck("", ""), Logic.checkPassword("longenough", "longenough"))
    }

    @Test fun codeAndLeftFormats() {
        assertEquals("123 456", Logic.fmtCode("123456"))
        assertEquals("12345", Logic.fmtCode("12345"))
        assertEquals("", Logic.fmtCode(""))
        assertEquals("1:05", Logic.fmtLeft(65.9))
        assertEquals("0:00", Logic.fmtLeft(-3.0))
    }

    @Test fun listMetaEmptyPortAndLabel() {
        assertEquals("ポート —", Logic.listMeta(j("""{"port":""}""")))
        assertEquals("PAPER 1.21 ・ ポート 1", Logic.listMeta(j("""{"kind":{"key":"paper"},"info":{"version":"1.21"},"port":1}""")) { it.uppercase() })
    }

    @Test fun listSummaryCountsRunning() {
        val a = j("""{"state":"RUNNING"}"""); val b = j("""{"state":"STOPPED"}""")
        assertEquals("3台 ・ 稼働中 1台", Logic.listSummary(listOf(a, b, b)))
        assertEquals("0台 ・ 稼働中 0台", Logic.listSummary(emptyList()))
    }

    @Test fun kindLabelNames() {
        assertEquals("Paper", Logic.kindLabel("paper"))
        assertEquals("Legacy Fabric", Logic.kindLabel("legacy_fabric"))
        assertEquals("PocketMine-MP", Logic.kindLabel("pocketmine"))
        assertEquals("Bedrock", Logic.kindLabel("bds"))
        assertEquals("unknown", Logic.kindLabel("unknown"))
    }

    @Test fun startRouteFallsBackToCurrentPcRightAfterUpdate() {
        val a = io.github.sunaneko1223.mcsm.data.Pc("a", "A", emptyList())
        val b = io.github.sunaneko1223.mcsm.data.Pc("b", "B", emptyList())
        val lastPcId: String? = null // 更新したての人にはまだない
        assertEquals("b", Logic.startRoute(listOf(a, b), lastPcId ?: "b"))
    }

    @Test fun openTokenMustMatch() {
        assertEquals(true, Logic.tokenMatches("abc", "abc"))
        assertEquals(false, Logic.tokenMatches("abc", "abd"))
        assertEquals(false, Logic.tokenMatches("abc", null))
        assertEquals(false, Logic.tokenMatches("", ""))
    }

    @Test fun pendingNotifyUsesCurrentOwnerFromStoredPcs() {
        val a = io.github.sunaneko1223.mcsm.data.Pc("a", "A", emptyList(), owner = true)
        assertEquals(true, Logic.pendingNotifyAllowed(listOf(a), "a"))
        assertEquals(false, Logic.pendingNotifyAllowed(listOf(a.copy(owner = false)), "a"))
        assertEquals(false, Logic.pendingNotifyAllowed(listOf(a), "gone"))
    }

    @Test fun authResultOnlyForSamePc() {
        assertTrue(Logic.isSamePc("a", "a"))
        assertFalse(Logic.isSamePc("a", "b")) // 確かめている間に別の PC に替わった
        assertFalse(Logic.isSamePc("a", null)) // PC を忘れた
        assertFalse(Logic.isSamePc(null, null)) // 始めから PC がない
    }
}
