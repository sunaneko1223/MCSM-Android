package io.github.sunaneko1223.mcsm.ui.logic

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JobsTest {
    private fun js(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test fun switchPcCancelsLocalUploads() {
        var cancelled = false; val j = JobsState()
        j.startLocal("u1", "ワールドを送信", { cancelled = true }); j.switchPc("pc2")
        assertTrue(cancelled); assertEquals("cancelled", j.items.value.single().state)
        assertEquals("やめました", j.items.value.single().label)
    }

    @Test fun cancelStopsOneUploadOnce() {
        var n = 0; val j = JobsState()
        j.startLocal("u1", "送信", { n++ }); j.startLocal("u2", "送信2", {})
        j.cancel("u1"); j.cancel("u1"); j.finish("u1", true, "送りました")
        assertEquals(1, n)
        assertEquals("cancelled", j.items.value.first { it.id == "u1" }.state)
        assertEquals("running", j.items.value.first { it.id == "u2" }.state)
    }

    @Test fun switchPcLeavesFinishedAlone() {
        var n = 0; val j = JobsState()
        j.startLocal("u1", "送信", { n++ }); j.finish("u1", true, "送りました"); j.switchPc("pc2")
        assertEquals(0, n); assertEquals("done", j.items.value.single().state)
    }

    @Test fun remoteJobsMergeWithoutDroppingLocal() {
        val j = JobsState()
        j.startLocal("u1", "送信", {}); j.progress("u1", 50, 200)
        j.mergeRemote(null, listOf(js("""{"id":"r1","name":"作成","stage":"ダウンロード","percent":30,"state":"running"}""")))
        assertEquals(listOf("u1", "r1"), j.items.value.map { it.id })
        assertEquals(25, j.items.value[0].percent); assertEquals(30, j.items.value[1].percent)
        j.mergeRemote(null, emptyList())
        assertEquals(listOf("u1"), j.items.value.map { it.id })
    }

    @Test fun finishAfterSwitchStaysCancelled() {
        val j = JobsState()
        j.startLocal("u1", "送信", {}); j.switchPc("pc2")
        j.progress("u1", 10, 20); j.finish("u1", false, "失敗しました")
        assertEquals("cancelled", j.items.value.single().state)
        assertEquals("やめました", j.items.value.single().label)
    }

    @Test fun staleRemoteFromOldPcIsDropped() {
        val j = JobsState()
        j.switchPc("pc1")
        j.mergeRemote("pc1", listOf(js("""{"id":"r1","name":"作成","state":"running"}""")))
        j.switchPc("pc2")
        assertTrue(j.items.value.isEmpty())
        j.mergeRemote("pc1", listOf(js("""{"id":"r1","name":"作成","state":"running"}""")))
        assertTrue(j.items.value.isEmpty())
        j.mergeRemote("pc2", listOf(js("""{"id":"r2","name":"作成","state":"running"}""")))
        assertEquals(listOf("r2"), j.items.value.map { it.id })
    }

    @Test fun switchToSamePcKeepsUploads() {
        var cancelled = false; val j = JobsState()
        j.switchPc("pc1"); j.startLocal("u1", "送信", { cancelled = true }); j.switchPc("pc1")
        assertEquals(false, cancelled); assertEquals("running", j.items.value.single().state)
    }

    @Test fun startsOnGivenPcAndCancelsOnlyOnSwitch() {
        var cancelled = false; val j = JobsState("pc1")
        j.startLocal("u1", "送信", { cancelled = true }); j.switchPc("pc1")
        assertEquals(false, cancelled)
        j.switchPc("pc2")
        assertTrue(cancelled); assertEquals("cancelled", j.items.value.single().state)
    }
}
