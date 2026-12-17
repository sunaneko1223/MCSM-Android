package io.github.sunaneko1223.mcsm.ui.logic

import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.enc
import io.github.sunaneko1223.mcsm.data.o
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.data.strs
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 画面を触らない判断。Web 版 mcsm/web/logic.js と同じ結果にする(迷ったら JS が正)。 */
object Logic {
    data class Me(val name: String, val role: String, val owner: Boolean, val servers: List<String>)

    private val LEVEL = mapOf("viewer" to 0, "operator" to 1, "admin" to 2)
    private val NEED = mapOf("view" to 0, "operate" to 1, "admin" to 2)

    /** ボタンを隠すだけ。最後に止めるのは PC。 */
    fun can(me: Me?, need: String): Boolean {
        val lv = LEVEL[me?.role ?: return false] ?: return false
        if (need == "owner") return me.role == "admin" && me.owner
        return lv >= (NEED[need] ?: 9)
    }

    /** (変えた項目, その元の値) */
    fun changedOnly(orig: Map<String, Any?>, edit: Map<String, Any?>): Pair<Map<String, Any?>, Map<String, Any?>> {
        val changes = LinkedHashMap<String, Any?>()
        val base = LinkedHashMap<String, Any?>()
        for ((k, v) in edit) {
            if (orig[k] == v) continue
            changes[k] = v
            base[k] = orig[k]
        }
        return changes to base
    }

    fun ago(epochSec: Long, nowSec: Long): String {
        val s = maxOf(0L, nowSec - epochSec)
        return when {
            s < 60 -> "たった今"
            s < 3600 -> "${s / 60} 分前"
            s < 86400 -> "${s / 3600} 時間前"
            else -> "${s / 86400} 日前"
        }
    }

    private fun isInternetIp(ip: String): Boolean {
        val v4 = Regex("""^(\d+)\.(\d+)\.(\d+)\.(\d+)$""").find(ip)
        if (v4 != null) {
            val a = v4.groupValues[1].toInt(); val b = v4.groupValues[2].toInt()
            return !(a == 10 || a == 127 || a == 0 || (a == 172 && b in 16..31) || (a == 192 && b == 168) ||
                (a == 169 && b == 254) || (a == 100 && b in 64..127))
        }
        if (!ip.contains(":")) return false
        val h = ip.lowercase()
        return !(h == "::1" || h == "::" || Regex("^fe[89ab]").containsMatchIn(h) || Regex("^f[cd]").containsMatchIn(h))
    }

    /** アドレスのあとに 家の中 / 家の外 / Tailscale / この PC */
    fun whereText(ip: String): String {
        val v4 = Regex("""^(\d+)\.(\d+)\.\d+\.\d+$""").find(ip)
        val label = when {
            (v4 == null && !ip.contains(":")) || ip == "0.0.0.0" || ip == "::" -> ""
            Regex("^127\\.").containsMatchIn(ip) || ip == "::1" -> "この PC"
            v4 != null && v4.groupValues[1].toInt() == 100 && v4.groupValues[2].toInt() in 64..127 -> "Tailscale"
            isInternetIp(ip) -> "家の外"
            else -> "家の中"
        }
        return if (label.isEmpty()) ip else "$ip($label)"
    }

    /** 最後と同じなら足さない。多ければ古いものを捨てる。元は変えない。 */
    fun historyPush(list: List<String>, cmd: String, max: Int = 50): List<String> =
        if (list.lastOrNull() == cmd) list else (list + cmd).takeLast(max)

    private val INNER = listOf("dash" to "ダッシュボード", "console" to "コンソール", "players" to "プレイヤー",
        "worlds" to "ワールド", "plugins" to "プラグイン", "backups" to "バックアップ",
        "schedules" to "スケジュール", "settings" to "設定")

    /** (キー, ラベル)。プロキシにはプレイヤーとワールドがない。プラグインは addons か統合版のときだけ(Web の innerTabs と同じ)。 */
    fun innerTabs(kind: String, proxy: Boolean, bds: Boolean, mods: Boolean, addons: Boolean, addonLabel: String? = null): List<Pair<String, String>> {
        val isBds = bds || kind == "bds"
        return INNER.filter { (k, _) ->
            when (k) {
                "players", "worlds" -> !proxy
                "plugins" -> addons || isBds
                else -> true
            }
        }.map { (k, label) ->
            if (k != "plugins") k to label
            else k to (if (isBds) "Addon" else addonLabel ?: if (mods) "Mod" else label)
        }
    }

    // ---- コンソール ----
    private val WARN_RE = Regex("\\b(WARN|WARNING)\\b")
    private val ERROR_RE = Regex("\\b(ERROR|SEVERE|FATAL)\\b")

    /** 行の種類: "MCSM" | "WARN" | "ERROR" | "INFO"。`[MCSM] ` で始まる行だけが MCSM。 */
    fun levelOf(text: String, level: String): String = when {
        text.startsWith("[MCSM] ") -> "MCSM"
        level == "WARN" || level == "ERROR" -> level
        level == "FATAL" -> "ERROR"
        WARN_RE.containsMatchIn(text) -> "WARN"
        ERROR_RE.containsMatchIn(text) -> "ERROR"
        else -> "INFO"
    }

    /** 表示する種類(ALL/INFO/WARN/ERROR)と検索語に合う行か。INFO は MCSM の行も含む。 */
    fun consoleShows(lv: String, filter: String, text: String, query: String): Boolean =
        (filter == "ALL" || lv == filter || (filter == "INFO" && lv == "MCSM")) &&
            (query.isEmpty() || text.lowercase().contains(query.lowercase()))

    const val CONSOLE_MAX = 3000

    /** 行が増えたとき、先頭から捨てる数。毎行ではなく、3500 を超えたらまとめて 3000 に戻す(Web と同じ)。 */
    fun consoleDrop(size: Int, max: Int = CONSOLE_MAX): Int = if (size > max + 500) size - max else 0

    // ---- ダッシュボード ----
    /** 稼働時間(Windows 版の fmt_uptime と同じ)。秒は UNIX 時刻。 */
    fun fmtUptime(startedAt: Double?, now: Double): String {
        if (startedAt == null || startedAt == 0.0) return "—"
        val s = maxOf(0L, Math.floor(now - startedAt).toLong())
        val h = s / 3600
        val m = (s / 60) % 60
        return if (h > 0) "${h}時間${m}分" else "${m}分${s % 60}秒"
    }

    private fun gb(mb: Double): String = String.format(java.util.Locale.ROOT, "%.1f", mb / 1024).removeSuffix(".0")

    /** 「2.8 / 6 GB」。1GB 未満は「350 MB / 4 GB」。total が無い(0 も)ときは used だけ。 */
    fun memPair(used: Double, total: Double?): String =
        if (total == null || total == 0.0) { if (used >= 1024) "${gb(used)} GB" else "${Math.round(used)} MB" }
        else if (used < 1024) "${Math.round(used)} MB / ${gb(total)} GB"
        else "${gb(used)} / ${gb(total)} GB"

    /** PC の /status の addresses(http://IP:ポート)から、家の中の IP を 1 つ。 */
    fun lanIp(addresses: List<String>): String {
        for (a in addresses) {
            val host = Regex("^https?://([^/:]+)").find(a)?.groupValues?.get(1) ?: continue
            if (host.startsWith("127.") || host == "localhost") continue
            if (whereText(host) == "$host(家の中)") return host
        }
        return ""
    }

    /** 見出しのボタン。start / restart / stop / starting / stopping / kill の並び。できない操作は出さない(最後に止めるのは PC)。 */
    fun stateButtons(state: String, acts: List<String>, me: Me?): List<String> {
        if (!can(me, "operate")) return emptyList()
        val out = mutableListOf<String>()
        if ("start" in acts) out += "start"
        if ("stop" in acts && state != "STARTING") out += listOf("restart", "stop")
        if (state == "STARTING") out += "starting"
        if (state == "STOPPING") out += "stopping"
        if ("kill" in acts && can(me, "admin")) out += "kill"
        return out
    }

    private val KIND_NAMES = mapOf(
        "vanilla" to "Vanilla", "craftbukkit" to "CraftBukkit", "spigot" to "Spigot", "paper" to "Paper", "purpur" to "Purpur",
        "forge" to "Forge", "neoforge" to "NeoForge", "fabric" to "Fabric", "legacy_fabric" to "Legacy Fabric", "quilt" to "Quilt",
        "velocity" to "Velocity", "bungeecord" to "BungeeCord", "mohist" to "Mohist", "arclight" to "Arclight",
        "bds" to "Bedrock", "pocketmine" to "PocketMine-MP", "powernukkitx" to "PowerNukkitX", "waterdogpe" to "WaterdogPE",
    )

    /** サーバーの種類の表示名(create.js の CATALOG と同じ)。知らないキーはそのまま。 */
    fun kindLabel(key: String): String = KIND_NAMES[key] ?: key

    fun listSummary(servers: List<JsonObject>): String =
        "${servers.size}台 ・ 稼働中 ${servers.count { it.s("state") == "RUNNING" }}台"

    /** 種類・バージョン・ポート。 */
    fun listMeta(s: JsonObject, label: (String) -> String = { it }): String {
        val kind = listOf(s.o("kind").s("key").let { if (it.isEmpty()) "" else label(it) }, s.o("info").s("version"))
            .filter { it.isNotEmpty() }.joinToString(" ")
        val port = (s["port"] as? JsonPrimitive)?.content?.takeIf { it != "null" && it != "0" && it.isNotEmpty() } ?: "—"
        return (if (kind.isNotEmpty()) "$kind ・ " else "") + "ポート $port"
    }

    data class PwCheck(val pw: String, val pw2: String)

    fun checkName(name: String): String =
        if (Regex("^[A-Za-z0-9_]{3,16}$").matches(name)) "" else "英数字と _ で 3〜16 文字にしてください"

    fun checkPassword(pw: String, pw2: String): PwCheck =
        if (pw.length < 8) PwCheck("8 文字以上にしてください", "")
        else PwCheck("", if (pw == pw2) "" else "同じパスワードを入れてください")

    fun fmtCode(code: String): String = Regex("^(\\d{3})(\\d{3})$").replace(code, "$1 $2")

    /** のこり時間 m:ss */
    fun fmtLeft(sec: Double): String {
        val s = maxOf(0, sec.toInt())
        return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
    }

    fun listState(s: JsonObject): String {
        if (s.bool("missing")) return "フォルダなし"
        val n = s.a("online").size
        return s.s("state_label") + if (n > 0) " ・ ${n}人" else ""
    }

    /** "start"|"stop"|"delete" の並び。 */
    fun listButtons(s: JsonObject, me: Me?): List<String> {
        val acts = s.strs("allowed_actions")
        val run = if (!can(me, "operate")) null else if ("start" in acts) "start" else if ("stop" in acts) "stop" else null
        val del = can(me, "admin") && !s.bool("missing") && s.s("state") in listOf("STOPPED", "CRASHED")
        return listOfNotNull(run, if (del) "delete" else null)
    }

    /** 進めないときはその理由、進めるときは null。段 0=種類とバージョン、段 1=名前(空でないことだけ)。 */
    fun nextStep(step: Int, draft: Map<String, String>): String? = when {
        step == 0 && (draft["type"].isNullOrEmpty() || draft["version"].isNullOrEmpty()) -> "サーバーの種類を選んでください"
        step == 1 && draft["name"].isNullOrBlank() -> "名前を入れてください"
        else -> null
    }

    enum class ConflictKind { FIELDS, FILE, OTHER }

    fun conflictKind(status: Int, body: JsonObject?): ConflictKind? {
        if (status != 409) return null
        if (body?.s("error") != "conflict") return ConflictKind.OTHER
        return if (body.o("detail").a("keys").isNotEmpty()) ConflictKind.FIELDS else ConflictKind.FILE
    }

    fun notifyTargets(pcs: List<io.github.sunaneko1223.mcsm.data.Pc>) = pcs.filter { it.notify }

    /** 更新前から使っている人の通知が止まらないよう、通知がどれもオンでなければ今の PC(なければ先頭)をオンにする。 */
    fun migrateNotify(pcs: List<io.github.sunaneko1223.mcsm.data.Pc>, currentId: String?): List<io.github.sunaneko1223.mcsm.data.Pc> {
        if (pcs.isEmpty() || pcs.any { it.notify }) return pcs
        val id = (pcs.firstOrNull { it.id == currentId } ?: pcs.first()).id
        return pcs.map { if (it.id == id) it.copy(notify = true) else it }
    }

    /** Api が変えるのはアドレスの順・鍵・PC の印だけ。そこだけ今保存されている PC に重ねる(消した PC は戻さない)。 */
    fun mergeApiChange(stored: io.github.sunaneko1223.mcsm.data.Pc?, changed: io.github.sunaneko1223.mcsm.data.Pc) =
        stored?.copy(urls = changed.urls, token = changed.token, pcId = changed.pcId)

    /** 常駐でつなぐ PC の顔ぶれ(順不同)。アドレスや鍵はつなぎ直すたびに読み直すので含めない。 */
    fun notifyKey(pcs: List<io.github.sunaneko1223.mcsm.data.Pc>) =
        notifyTargets(pcs).filter { it.token.isNotEmpty() }.map { it.id }.sorted()

    fun pendingNotifyAllowed(pc: io.github.sunaneko1223.mcsm.data.Pc) = pc.owner

    fun serverPath(name: String, rest: String = ""): String = "/servers/" + enc(name) + rest

    /** 起動して最初に出す所。"pcs"(PC の一覧)か、前回の PC の id。 */
    fun startRoute(pcs: List<io.github.sunaneko1223.mcsm.data.Pc>, lastPcId: String?): String =
        pcs.firstOrNull { it.id == lastPcId }?.id ?: "pcs"

    /** 画面全体を作り直すか。(画面のキー, サーバー名の組)。作成画面とサーバー画面は名前の組を見ない(書きかけ・フォーカスが消えるため)。
     *  キーは "PC の id:" が前につくことがある。
     *  名前の組が null(まだ読んでいない)なら、最初に読めたときは変化に数えない。 */
    fun needsFullRender(old: Pair<String, Set<String>?>?, new: Pair<String, Set<String>?>): Boolean =
        old == null || old.first != new.first ||
            (!(":" + new.first).let { it.endsWith(":create") || ":server:" in it } && old.second != null && new.second != null && old.second != new.second)
}

/** 画面全体を作り直す回数。毎回のキーを覚えるので、名前の組の初回読み込みを数えないのは 1 度だけ。 */
class RenderGen {
    var gen = 0
        private set
    private var last: Pair<String, Set<String>?>? = null

    fun next(vk: Pair<String, Set<String>?>): Int {
        if (Logic.needsFullRender(last, vk)) gen++
        last = vk
        return gen
    }
}

/** 知らせの 401 で /status を確かめ直すのは PC ごとに 1 回まで(状態が ok でも 401 が続くときの空回りを止める)。 */
class AuthRetry {
    private val tried = HashSet<String?>()
    fun shouldRecheck(pcId: String?): Boolean = tried.add(pcId)
    fun reset() = tried.clear()
}
