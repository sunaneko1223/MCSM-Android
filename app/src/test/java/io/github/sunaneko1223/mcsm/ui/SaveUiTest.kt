package io.github.sunaneko1223.mcsm.ui

import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class SaveUiTest {
    @Test fun secondAskWaitsForTheFirst() = runBlocking {
        val ui = SaveUi(emptyMap()) {}
        val a = async { ui.ask("A", emptyList(), listOf("x" to false)).index }
        repeat(3) { yield() }
        val first = ui.pending!!
        val b = async { ui.ask("B", emptyList(), listOf("y" to false)).index }
        repeat(3) { yield() }
        assertSame(first, ui.pending) // 2 つめは待つ。1 つめの画面を奪わない
        first.result.complete(Answer(0, emptyList(), false))
        assertEquals(0, a.await())
        repeat(3) { yield() }
        assertEquals("B", ui.pending!!.title)
        ui.pending!!.result.complete(Answer(0, emptyList(), false))
        assertEquals(0, b.await())
    }
}
