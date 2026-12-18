package io.github.sunaneko1223.mcsm.ui.logic

import io.github.sunaneko1223.mcsm.data.plain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.TimeZone

class SaveLogicTest {
    private fun j(s: String) = Json.parseToJsonElement(s).jsonObject
    private val utc = TimeZone.getTimeZone("UTC")

    // ---- saveBody: wrap あり/なし × force あり/なし ----
    private val changes = mapOf("motd" to "b", "pvp" to true)
    private val base = mapOf("motd" to "a", "pvp" to false)

    @Test fun saveBodyWrapped() =
        assertEquals(j("""{"changes":{"motd":"b","pvp":true},"base":{"motd":"a","pvp":false}}"""), Logic.saveBody(changes, base, wrap = true, force = false))

    @Test fun saveBodyWrappedForce() =
        assertEquals(j("""{"changes":{"motd":"b","pvp":true},"base":{"motd":"a","pvp":false},"force":true}"""), Logic.saveBody(changes, base, wrap = true, force = true))

    @Test fun saveBodyFlat() =
        assertEquals(j("""{"motd":"b","pvp":true,"base":{"motd":"a","pvp":false}}"""), Logic.saveBody(changes, base, wrap = false, force = false))

    @Test fun saveBodyFlatForce() =
        assertEquals(j("""{"motd":"b","pvp":true,"base":{"motd":"a","pvp":false},"force":true}"""), Logic.saveBody(changes, base, wrap = false, force = true))

    // ---- 競合の文 ----
    private val last = j("""{"by":"taro","at":1000,"changes":{"motd":["a","b"],"pvp":[true,false]}}""")

    @Test fun conflictLineJustNowHasNoNi() =
        assertEquals("taro が たった今「MOTD」を a → b に変えています。あなたは c にしようとしています。",
            Logic.conflictLine("motd", "MOTD", last, mapOf("motd" to "c"), 1030))

    @Test fun conflictLineAgoHasNi() =
        assertEquals("taro が 5 分前 に「PVP」を オン → オフ に変えています。あなたは (空) にしようとしています。",
            Logic.conflictLine("pvp", "PVP", last, mapOf("pvp" to ""), 1300))

    @Test fun conflictLineWithoutLast() =
        assertEquals("「曜日」は、ほかの人が先に変えています。あなたは 0 1 にしようとしています。",
            Logic.conflictLine("days", "曜日", null, mapOf("days" to listOf(0, 1)), 5))

    @Test fun shownValues() {
        assertEquals("(なし)", Logic.shown(null)); assertEquals("(空)", Logic.shown(emptyList<Int>()))
        assertEquals("オン", Logic.shown(true)); assertEquals("6", Logic.shown(6))
    }

    // ---- バックアップの設定: 間隔のとき、選んでいない曜日を全部にしない ----
    @Test fun backupIntervalKeepsOriginalDays() {
        val b = mapOf("enabled" to true, "mode" to "daily", "hours" to 6, "time" to "03:00", "days" to listOf(1, 3), "skip_stopped" to true, "keep" to 10, "max_days" to 0)
        val e = Logic.backupEdited(b, true, "interval:12", "03:00", listOf(0, 1, 2, 3, 4, 5, 6), true, "10", "0")
        assertEquals(listOf(1, 3), e["days"]); assertEquals(12, e["hours"]); assertEquals("interval", e["mode"])
        assertEquals(setOf("mode", "hours"), Logic.changedOnly(b, e).first.keys)
    }

    @Test fun backupIntervalWithoutDaysDoesNotInventAny() {
        val b = mapOf<String, Any?>("enabled" to true, "mode" to "interval", "hours" to 6, "time" to "03:00", "skip_stopped" to true, "keep" to 10, "max_days" to 0)
        val e = Logic.backupEdited(b, true, "interval:6", "03:00", listOf(0, 1, 2, 3, 4, 5, 6), true, "10", "0")
        assertNull(e["days"]); assertEquals(emptySet<String>(), Logic.changedOnly(b, e).first.keys)
    }

    @Test fun backupDailyUsesPickedDays() {
        val b = mapOf<String, Any?>("mode" to "interval", "hours" to 6, "days" to listOf(0))
        val e = Logic.backupEdited(b, false, "daily:0", "", listOf(2, 4), true, "", "x")
        assertEquals(listOf(2, 4), e["days"]); assertEquals(6, e["hours"]); assertEquals("03:00", e["time"]); assertEquals(10, e["keep"]); assertEquals(0, e["max_days"])
    }

    // ---- スケジュール ----
    @Test fun taskProblemAndOut() {
        assertEquals("曜日を1つ以上選んでください", Logic.taskProblem("restart", emptyList(), ""))
        assertEquals("コマンドの内容を入れてください", Logic.taskProblem("command", listOf(1), ""))
        assertNull(Logic.taskProblem("stop", listOf(1), ""))
        val t = mapOf<String, Any?>("kind" to "restart", "notify_min" to 5, "only_empty" to true, "command" to "x", "enabled" to false)
        val c = Logic.taskOut(t, "command", "05:00", listOf(3, 1), " //say hi ", 30, false)
        assertEquals("say hi", c["command"]); assertEquals(5, c["notify_min"]); assertEquals(true, c["only_empty"]); assertEquals(false, c["enabled"]); assertEquals(listOf(1, 3), c["days"])
        val r = Logic.taskOut(t, "restart", "05:00", listOf(1), "ignored", 30, false)
        assertEquals("x", r["command"]); assertEquals(30, r["notify_min"]); assertEquals(false, r["only_empty"])
    }

    @Test fun normTime() {
        assertEquals("04:00", Logic.normTime(" 4:00 ")); assertEquals("23:59", Logic.normTime("23:59"))
        assertNull(Logic.normTime("24:00")); assertNull(Logic.normTime("4:7")); assertNull(Logic.normTime("abc"))
    }

    // ---- 表示 ----
    @Test fun fmtSizeLikeWeb() {
        assertEquals("—", Logic.fmtSize(0.0)); assertEquals("512 B", Logic.fmtSize(512.0)); assertEquals("2 KB", Logic.fmtSize(2048.0))
        assertEquals("1.5 MB", Logic.fmtSize(1.5 * 1048576)); assertEquals("3.0 GB", Logic.fmtSize(3.0 * 1073741824))
    }

    @Test fun fmtDurationLikeWeb() {
        assertEquals("—", Logic.fmtDuration(null)); assertEquals("1秒未満", Logic.fmtDuration(0.2)); assertEquals("12秒", Logic.fmtDuration(12.0))
        assertEquals("1分05秒", Logic.fmtDuration(65.0))
    }

    @Test fun fmtStampAndWhen() {
        val ts = 1_800_000_000.0 // 2027-01-15 08:00 UTC
        assertEquals("2027/01/15 08:00", Logic.fmtStamp(ts, utc)); assertEquals("—", Logic.fmtStamp(0.0, utc))
        val now = 1_800_000_000_000L
        assertEquals("今日 08:00", Logic.fmtWhen(ts, now, utc)); assertEquals("明日 08:00", Logic.fmtWhen(ts + 86400, now, utc))
        assertEquals("昨日 08:00", Logic.fmtWhen(ts - 86400, now, utc)); assertEquals("1/20 08:00", Logic.fmtWhen(ts + 5 * 86400, now, utc))
    }

    @Test fun worldFileNameStripsExtAndBadChars() =
        assertEquals("my_world", Logic.worldFileName("my:world.MCWORLD"))

    @Test fun plainKeepsTypes() {
        val m = j("""{"a":1,"b":true,"c":"x","d":[1,2],"e":null,"f":1.5}""").plain() as Map<*, *>
        assertEquals(mapOf("a" to 1, "b" to true, "c" to "x", "d" to listOf(1, 2), "e" to null, "f" to 1.5), m)
    }
}
