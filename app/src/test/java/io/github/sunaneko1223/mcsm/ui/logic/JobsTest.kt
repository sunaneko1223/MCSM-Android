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
        j.startLocal("u1", "ワールドを送信", { cancelled = true }); j.switchPc()
        assertTrue(cancelled); assertEquals("cancelled", j.items.value.single().state)
        assertEquals("やめました", j.items.value.single().label)
    }

    @Test fun switchPcLeavesFinishedAlone() {
        var n = 0; val j = JobsState()
        j.startLocal("u1", "送信", { n++ }); j.finish("u1", true, "送りました"); j.switchPc()
        assertEquals(0, n); assertEquals("done", j.items.value.single().state)
    }

    @Test fun remoteJobsMergeWithoutDroppingLocal() {
        val j = JobsState()
        j.startLocal("u1", "送信", {}); j.progress("u1", 50, 200)
        j.mergeRemote(listOf(js("""{"id":"r1","name":"作成","stage":"ダウンロード","percent":30,"state":"running"}""")))
        assertEquals(listOf("u1", "r1"), j.items.value.map { it.id })
        assertEquals(25, j.items.value[0].percent); assertEquals(30, j.items.value[1].percent)
        j.mergeRemote(emptyList())
        assertEquals(listOf("u1"), j.items.value.map { it.id })
    }
}
