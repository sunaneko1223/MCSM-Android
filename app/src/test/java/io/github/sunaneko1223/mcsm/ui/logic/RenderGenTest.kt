package io.github.sunaneko1223.mcsm.ui.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderGenTest {
    @Test fun firstLoadOnceThenSetChangesRerender() {
        val r = RenderGen()
        val g0 = r.next("pc:list" to null)
        assertEquals(g0, r.next("pc:list" to setOf("a")))
        assertEquals(g0 + 1, r.next("pc:list" to setOf("a", "b")))
        assertEquals(g0 + 1, r.next("pc:list" to setOf("a", "b")))
    }

    @Test fun authRetriesOncePerPc() {
        val a = AuthRetry()
        assertTrue(a.shouldRecheck("pc1"))
        assertFalse(a.shouldRecheck("pc1"))
        assertTrue(a.shouldRecheck("pc2"))
        a.reset()
        assertTrue(a.shouldRecheck("pc2"))
    }
}
