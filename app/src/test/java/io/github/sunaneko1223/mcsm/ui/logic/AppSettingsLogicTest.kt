package io.github.sunaneko1223.mcsm.ui.logic

import io.github.sunaneko1223.mcsm.data.Pc
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsLogicTest {
    private fun pc(id: String, owner: Boolean) = Pc(id, id, listOf("http://x"), owner = owner)

    @Test fun approvalToggleHiddenWithoutOwnerPc() {
        assertFalse(AppSettingsLogic.showApprovalToggle(emptyList()))
        assertFalse(AppSettingsLogic.showApprovalToggle(listOf(pc("a", false))))
    }

    @Test fun approvalToggleShownWithAnyOwnerPc() {
        assertTrue(AppSettingsLogic.showApprovalToggle(listOf(pc("a", false), pc("b", true))))
    }
}
