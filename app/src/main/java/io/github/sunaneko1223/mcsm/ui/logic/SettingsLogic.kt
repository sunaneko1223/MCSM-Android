package io.github.sunaneko1223.mcsm.ui.logic

import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.arr
import io.github.sunaneko1223.mcsm.data.prim
import io.github.sunaneko1223.mcsm.ui.SaveResult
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

    /** 保存のあとにもう一度送るか。保存できたうえで、その間にまた変えたときだけ(失敗・取り消し・相手の内容では送らない)。 */
    fun resave(r: SaveResult, changed: Boolean): Boolean = r == SaveResult.Saved && changed

    /** 「初期値に戻す」に出す初期値(Web版 defText と同じ)。 */
    fun defText(it: JsonObject): String {
        val d = it["default"]?.prim()?.content ?: ""
        return when (it.s("kind")) {
            "bool" -> if (d == "true") "オン" else "オフ"
            "enum" -> it.a("options").map { o -> o.arr() }.firstOrNull { o -> o.getOrNull(0)?.prim()?.content == d }?.getOrNull(1)?.prim()?.content ?: d
            else -> if (d == "") "(空)" else d
        }
    }

    /** ほかのサーバーと同じポートなら注意の文(なければ null)。 */
    fun portClash(name: String, port: String, servers: List<JsonObject>): String? {
        val p = port.trim().toIntOrNull() ?: return null
        val others = servers.filter { it.s("name") != name && it.int("port") == p }.map { it.s("name") }
        return if (others.isEmpty()) null else "「${others.joinToString("」「")}」も同じポート $p です。同時には起動できません。"
    }

    // JVM 引数のプリセット(Web版 logic.js の jvmPresets と同じ)
    class Preset(val title: String, val args: String, val note: String, val rec: Boolean)
    private const val AIKAR = "-XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=200 -XX:+UnlockExperimentalVMOptions " +
        "-XX:+DisableExplicitGC -XX:+AlwaysPreTouch -XX:G1NewSizePercent=30 -XX:G1MaxNewSizePercent=40 " +
        "-XX:G1HeapRegionSize=8M -XX:G1ReservePercent=20 -XX:G1HeapWastePercent=5 -XX:G1MixedGCCountTarget=4 " +
        "-XX:InitiatingHeapOccupancyPercent=15 -XX:G1MixedGCLiveThresholdPercent=90 -XX:G1RSetUpdatingPauseTimePercent=5 " +
        "-XX:SurvivorRatio=32 -XX:+PerfDisableSharedMem -XX:MaxTenuringThreshold=1 " +
        "-Dusing.aikars.flags=https://mcflags.emc.gs -Daikars.new.flags=true"
    private val AIKAR_BIG = AIKAR.replace("G1NewSizePercent=30", "G1NewSizePercent=40").replace("G1MaxNewSizePercent=40", "G1MaxNewSizePercent=50")
        .replace("G1HeapRegionSize=8M", "G1HeapRegionSize=16M").replace("G1ReservePercent=20", "G1ReservePercent=15")
        .replace("InitiatingHeapOccupancyPercent=15", "InitiatingHeapOccupancyPercent=20")
    val JVM_ADDONS = listOf(Triple("文字化け対策(UTF-8)", "-Dfile.encoding=UTF-8", "コンソールやログの日本語が化けるときに"))

    private fun verOf(v: String) = v.ifEmpty { "0" }.split(".").map { p -> p.filter(Char::isDigit).toIntOrNull() ?: 0 }
    private fun verGe(a: List<Int>, b: List<Int>): Boolean {
        for (i in 0 until 3) if (a.getOrElse(i) { 0 } != b[i]) return a.getOrElse(i) { 0 } > b[i]
        return true
    }

    fun jvmPresets(type: String, version: String, javaMajor: Int?, xmxMb: Int): List<Preset> {
        val t = type.lowercase(); val ver = verOf(version)
        val java = javaMajor?.takeIf { it > 0 } ?: if (verGe(ver, listOf(1, 20, 5))) 21 else if (verGe(ver, listOf(1, 18, 0))) 17 else 8
        val pm = t !in listOf("", "vanilla")
        val out = mutableListOf(Preset("なし", "", "Javaの初期設定のまま。分からなければこれ", !pm))
        if (xmxMb >= 12 * 1024) out += listOf(Preset("Aikar's flags(12GB以上向け)", AIKAR_BIG, "メモリを12GB以上にしているとき向け", pm), Preset("Aikar's flags", AIKAR, "Paperなどでよく使われる定番", false))
        else out += Preset("Aikar's flags", AIKAR, "Paperなどでよく使われる定番。動きのカクつきを減らす", pm)
        out += Preset("G1GC(軽め)", "-XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=200", "Aikar's より控えめな設定", false)
        if (java >= 21) out += Preset("ZGC", if (java < 23) "-XX:+UseZGC -XX:+ZGenerational" else "-XX:+UseZGC", "Java ${java}向け。メモリが多い(16GB以上)ときに止まりにくい", false)
        return out
    }

    /** プリセットで置き換える(足しておいた追加の引数は残す)。 */
    fun pickPreset(v: String, cur: List<String>): String = (listOf(v) + JVM_ADDONS.map { it.second }.filter { it in cur }).filter { it.isNotEmpty() }.joinToString(" ")
    fun addArg(a: String, cur: List<String>): String = (cur + a).joinToString(" ")
}
