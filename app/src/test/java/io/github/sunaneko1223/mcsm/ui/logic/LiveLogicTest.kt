package io.github.sunaneko1223.mcsm.ui.logic

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveLogicTest {
    private fun j(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test fun levelOfMcsmNeedsPrefixWithSpace() {
        assertEquals("MCSM", Logic.levelOf("[MCSM] 起動します", ""))
        assertEquals("INFO", Logic.levelOf("[MCSM]起動", ""))
        assertEquals("INFO", Logic.levelOf("x [MCSM] y", ""))
        assertEquals("MCSM", Logic.levelOf("[MCSM] ERROR だけど", "ERROR"))
    }

    @Test fun levelOfFromLevelOrText() {
        assertEquals("WARN", Logic.levelOf("a", "WARN"))
        assertEquals("ERROR", Logic.levelOf("a", "FATAL"))
        assertEquals("WARN", Logic.levelOf("[x] WARNING foo", ""))
        assertEquals("ERROR", Logic.levelOf("SEVERE: x", ""))
        assertEquals("INFO", Logic.levelOf("ERRORS are fine", ""))
    }

    @Test fun consoleShowsFilterAndQuery() {
        assertTrue(Logic.consoleShows("MCSM", "INFO", "[MCSM] a", ""))
        assertFalse(Logic.consoleShows("MCSM", "WARN", "[MCSM] a", ""))
        assertTrue(Logic.consoleShows("WARN", "WARN", "Hello", "hel"))
        assertFalse(Logic.consoleShows("WARN", "WARN", "Hello", "xyz"))
        assertTrue(Logic.consoleShows("ERROR", "ALL", "x", ""))
    }

    @Test fun consoleDropBatchesOver3500BackTo3000() {
        assertEquals(0, Logic.consoleDrop(3000))
        assertEquals(0, Logic.consoleDrop(3001))
        assertEquals(0, Logic.consoleDrop(3500))
        assertEquals(501, Logic.consoleDrop(3501))
    }

    @Test fun fmtUptimeLikeWeb() {
        assertEquals("—", Logic.fmtUptime(null, 100.0))
        assertEquals("—", Logic.fmtUptime(0.0, 100.0))
        assertEquals("1分5秒", Logic.fmtUptime(100.0, 165.0))
        assertEquals("1時間1分", Logic.fmtUptime(0.5, 3661.5))
        assertEquals("0分0秒", Logic.fmtUptime(100.0, 90.0))
    }

    @Test fun memPairLikeWeb() {
        assertEquals("350 MB", Logic.memPair(350.0, null))
        assertEquals("2.8 GB", Logic.memPair(2867.0, 0.0))
        assertEquals("350 MB / 4 GB", Logic.memPair(350.0, 4096.0))
        assertEquals("2.8 / 6 GB", Logic.memPair(2867.0, 6144.0))
        assertEquals("10 / 16 GB", Logic.memPair(10240.0, 16384.0))
    }

    @Test fun lanIpPicksFirstHomeAddress() {
        assertEquals("192.168.1.5", Logic.lanIp(listOf("http://127.0.0.1:8080", "http://localhost:1", "http://8.8.8.8:1", "http://192.168.1.5:8080")))
        assertEquals("", Logic.lanIp(listOf("http://127.0.0.1:8080")))
        assertEquals("", Logic.lanIp(emptyList()))
    }

    @Test fun stateButtonsFollowStateAndRole() {
        val admin = Logic.Me("a", "admin", false, listOf("*")); val op = Logic.Me("o", "operator", false, listOf("*"))
        val viewer = Logic.Me("v", "viewer", false, listOf())
        assertEquals(listOf("start"), Logic.stateButtons("STOPPED", listOf("start"), op))
        assertEquals(listOf("restart", "stop"), Logic.stateButtons("RUNNING", listOf("stop", "restart", "kill"), op))
        assertEquals(listOf("restart", "stop", "kill"), Logic.stateButtons("RUNNING", listOf("stop", "restart", "kill"), admin))
        assertEquals(listOf("starting", "kill"), Logic.stateButtons("STARTING", listOf("stop", "kill"), admin))
        assertEquals(listOf("stopping"), Logic.stateButtons("STOPPING", listOf("kill"), op))
        assertEquals(emptyList<String>(), Logic.stateButtons("RUNNING", listOf("stop", "kill"), viewer))
    }

    @Test fun monitorMemoryWords() {
        val d = j("""{"t0":0,"t1":10,"xmx_mb":4096,"running":true,"tps_supported":true,
            "points":[[0,10,1024,1,20],[5,20,2048,2,19]],
            "summary":{"mem_mb":{"now":2048,"avg":1536,"max":2048},"cpu":{"now":20,"avg":15,"max":20},
              "players":{"now":2,"avg":1.5,"max":2},"tps":{"now":19,"avg":19.5,"min":19}}}""")
        val m = Monitor.view(d, 0, "3600")
        assertEquals("2 GB", m.now)
        assertEquals("/ 最大 4 GB ・ 平均 1.5 GB ・ いちばん多い 2 GB(この1時間)", m.sub)
        assertEquals(4096.0, m.chart.top, 0.0)
        assertEquals(listOf(0.0 to 1024.0, 5.0 to 2048.0), m.chart.series)
        assertEquals("最大 4 GB(-Xmx)", m.chart.limitLabel)
    }

    @Test fun monitorCpuPlayersTps() {
        val d = j("""{"t0":0,"t1":10,"xmx_mb":0,"running":true,"tps_supported":true,
            "points":[[0,10,1024,1,20]],
            "summary":{"cpu":{"now":20.4,"avg":15,"max":30},"players":{"now":2,"avg":1.5,"max":6},"tps":{"now":19.04,"avg":19.5,"min":18}}}""")
        assertEquals("20%", Monitor.view(d, 1, "600").now)
        assertEquals("PC全体に対して ・ 平均 15% ・ いちばん高い 30%(この10分)", Monitor.view(d, 1, "600").sub)
        assertEquals("2人", Monitor.view(d, 2, "86400").now)
        assertEquals("平均 1.5人 ・ いちばん多い 6人(この24時間)", Monitor.view(d, 2, "86400").sub)
        assertEquals(8.0, Monitor.view(d, 2, "86400").chart.top, 0.0)
        assertEquals("19.0", Monitor.view(d, 3, "start").now)
        assertEquals("TPS ・ 平均 19.5 ・ いちばん低い 18.0(起動してから) ・ 20 が正常", Monitor.view(d, 3, "start").sub)
    }

    @Test fun monitorEmptyMessages() {
        val stopped = j("""{"t0":0,"t1":1,"running":false,"tps_supported":false,"points":[],"summary":{}}""")
        assertEquals("—", Monitor.view(stopped, 0, "start").now)
        assertEquals("サーバーが止まっています", Monitor.view(stopped, 0, "start").chart.empty)
        assertEquals("まだ記録がありません", Monitor.view(stopped, 0, "600").chart.empty)
        assertEquals("このサーバーでは TPS を取れません(プロキシ、1.20.2 以前の Vanilla・Fabric など)", Monitor.view(stopped, 3, "600").chart.empty)
    }
}
