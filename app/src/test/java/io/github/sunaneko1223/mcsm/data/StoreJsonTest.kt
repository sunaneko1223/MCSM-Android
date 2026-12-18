package io.github.sunaneko1223.mcsm.data

import io.github.sunaneko1223.mcsm.ui.logic.Logic
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreJsonTest {
    @Test fun oldPcJsonStillDecodes() {
        val old = """[{"id":"p1","name":"自宅","urls":["http://192.168.1.2:8790"],"token":"t","account":"a","role":"admin"}]"""
        val pcs = Json { ignoreUnknownKeys = true }.decodeFromString<List<Pc>>(old)
        assertEquals(false, pcs[0].owner); assertEquals(false, pcs[0].notify); assertEquals(0L, pcs[0].lastUsed)
    }

    @Test fun apiExceptionKeepsBody() {
        val b = Json.parseToJsonElement("""{"error":"conflict","detail":{"keys":["motd"]}}""").jsonObject
        assertEquals(b, ApiException(409, "conflict", "x", b).body)
    }

    @Test fun notifyOnlyChosenPcs() {
        val a = Pc("a", "A", listOf("http://192.168.1.2"), notify = true); val b = Pc("b", "B", listOf("http://192.168.1.3"), notify = false)
        assertEquals(listOf("a"), Logic.notifyTargets(listOf(a, b)).map { it.id })
    }

    @Test fun pendingNotifyOnlyForOwner() {
        assertFalse(Logic.pendingNotifyAllowed(Pc("a", "A", emptyList(), role = "admin", owner = false)))
        assertTrue(Logic.pendingNotifyAllowed(Pc("a", "A", emptyList(), role = "admin", owner = true)))
    }
}
