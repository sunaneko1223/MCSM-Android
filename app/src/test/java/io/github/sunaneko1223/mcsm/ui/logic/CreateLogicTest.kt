package io.github.sunaneko1223.mcsm.ui.logic

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CreateLogicTest {
    private fun j(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test fun suggestMemoryFollowsPlayersAndType() {
        assertEquals(2048, CreateLogic.suggestMemory(5, "paper"))
        assertEquals(3072, CreateLogic.suggestMemory(10, "paper"))
        assertEquals(4096, CreateLogic.suggestMemory(20, "paper"))
        assertEquals(6144, CreateLogic.suggestMemory(21, "paper"))
        assertEquals(4096, CreateLogic.suggestMemory(10, "fabric"))
        assertEquals(4096, CreateLogic.suggestMemory(10, "forge"))
        assertEquals(512, CreateLogic.suggestMemory(100, "velocity"))
    }

    @Test fun runtimeAndEdition() {
        assertEquals("native", CreateLogic.runtime("bds")); assertEquals("php", CreateLogic.runtime("pocketmine")); assertEquals("java", CreateLogic.runtime("paper"))
        assertEquals("be", CreateLogic.edition("bds")); assertEquals("je", CreateLogic.edition("paper")); assertEquals("", CreateLogic.edition(""))
        assertTrue(CreateLogic.twoPorts("bds")); assertFalse(CreateLogic.twoPorts("waterdogpe"))
    }

    @Test fun duplicateNameGoesBackToNameStep() {
        assertEquals(1, CreateLogic.fixStep("dup_name")); assertEquals(1, CreateLogic.fixStep("bad_name"))
        assertEquals(2, CreateLogic.fixStep("dup_port")); assertNull(CreateLogic.fixStep("other")); assertNull(CreateLogic.fixStep(""))
    }

    @Test fun agreementByType() {
        assertNull(CreateLogic.agreement("velocity")); assertNull(CreateLogic.agreement("pocketmine"))
        assertEquals("Minecraft EULA(利用規約)", CreateLogic.agreement("paper")!!.title)
        assertEquals(2, CreateLogic.agreement("bds")!!.links.size)
    }

    @Test fun okJavaFiltersByRequiredAndMax() {
        val i = j("""{"required":17,"max":21,"installs":[{"path":"a","major":21},{"path":"b","major":8},{"path":"c","major":17},{"path":"d","major":25}]}""")
        assertEquals(listOf("c", "a"), CreateLogic.okJava(i).map { it.first })
    }

    @Test fun javaNeedText() {
        assertEquals("Java 8", CreateLogic.javaNeed(j("""{"required":8,"max":8}""")))
        assertEquals("Java 17 以上", CreateLogic.javaNeed(j("""{"required":17}""")))
        assertEquals("Java", CreateLogic.javaNeed(j("""{}""")))
    }

    @Test fun memTextAndBdsVersion() {
        assertEquals("2 GB", CreateLogic.memText(2048)); assertEquals("1.5 GB", CreateLogic.memText(1536)); assertEquals("1100 MB", CreateLogic.memText(1100)); assertEquals("512 MB", CreateLogic.memText(512))
        assertTrue(CreateLogic.validBdsVersion("1.21.50.07")); assertFalse(CreateLogic.validBdsVersion("1.21"))
    }

    @Test fun catalogHasEveryKindLabel() {
        for (ed in listOf("je", "be")) for (sec in CreateLogic.catalog(ed)) for (it in sec.items) assertEquals(it.name, Logic.kindLabel(it.key))
    }
}
