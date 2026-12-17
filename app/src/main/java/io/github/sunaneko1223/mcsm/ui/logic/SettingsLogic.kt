package io.github.sunaneko1223.mcsm.ui.logic

import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.int
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.s
import kotlinx.serialization.json.JsonObject

/** 設定タブの判断(Web版 logic.js / tab_settings.js と同じ)。 */
object SettingsLogic {
    private val CHILDREN = mapOf(
        "enable-rcon" to listOf("broadcast-rcon-to-ops", "broadcast-console-to-ops"),
        "resource-pack" to listOf("require-resource-pack", "resource-pack-prompt", "resource-pack-sha1", "resource-pack-id"),
    )

    /** 「その他」で、この項目をまとめる親(なければ null)。 */
    fun parentOf(key: String, keys: Set<String>): String? {
        if ('.' in key) {
            val head = key.substringBefore('.')
            for (c in listOf("enable-$head", head)) if (c in keys && c != key) return c
        }
        for ((p, kids) in CHILDREN) if (key in kids && p in keys) return p
        return keys.firstOrNull { it != key && key.startsWith("$it-") }
    }

    private fun mem(t: String): Int? = t.trim().toIntOrNull()?.takeIf { it > 0 }

    /** 保存できない入力の理由(なければ null)。メモリが空・0 なら保存しない。 */
    fun launchProblem(runtime: String, xms: String, xmx: String): String? {
        if ((runtime == "java" && mem(xms) == null) || (runtime != "native" && mem(xmx) == null)) return "メモリを入れてください(空・0 のままでは保存しません)。"
        val lo = mem(xms)
        val hi = mem(xmx)
        if (lo != null && hi != null && lo > hi) return "最小メモリは最大メモリ以下にしてください(この状態では保存しません)。"
        return null
    }

    fun clampMem(t: String, min: Int): Int = maxOf(min, t.trim().toIntOrNull() ?: 0)

    fun jvmArgs(text: String): List<String> = text.split(Regex("\\s+")).filter { it.isNotEmpty() }

    /** Java の選び先: いま使っているもの + PC が見つけたもの(MCSM が入れた・ほか)だけ。(場所, 表示) */
    fun javaChoices(current: String, listing: JsonObject): List<Pair<String, String>> {
        val found = (listing.a("managed") + listing.a("others")).map { it.obj() }
            .filter { it.s("path").isNotEmpty() && it.s("path") != current }.distinctBy { it.s("path") }.sortedBy { it.int("major") ?: 0 }
        return listOf(current to current) + found.map { it.s("path") to "Java ${it.int("major") ?: "?"} ・ ${it.s("path")}" }
    }

    /** 読み直しで作り直す節。force でなければ、入力の途中(busy)の節は残す。 */
    fun rebuild(all: Set<String>, busy: Set<String>, force: Boolean): Set<String> = if (force) all else all - busy
}
