package io.github.sunaneko1223.mcsm.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.sunaneko1223.mcsm.McsmApp
import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.arr
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.dbl
import io.github.sunaneko1223.mcsm.data.int
import io.github.sunaneko1223.mcsm.data.jsonOf
import io.github.sunaneko1223.mcsm.data.o
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.prim
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.data.str
import io.github.sunaneko1223.mcsm.data.strs
import io.github.sunaneko1223.mcsm.ui.logic.Logic
import io.github.sunaneko1223.mcsm.ui.logic.MonChart
import io.github.sunaneko1223.mcsm.ui.logic.Monitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

private const val STATS_EVERY = 5000L
private const val MON_EVERY = 10000L

/**
 * 画面が見えていて(アプリが前にある)、PC につながっているあいだだけ、every ごとに block を呼ぶ。
 * この画面を離れる(composable が消える)と止まる。失敗しても止めない。
 */
@Composable
fun PollWhileShown(vararg keys: Any?, every: Long, block: suspend () -> Unit) {
    val life by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val visible = life.isAtLeast(Lifecycle.State.STARTED)
    val online = LocalOnline.current
    val latest by rememberUpdatedState(block)
    LaunchedEffect(visible, online, *keys) {
        while (visible && online) {
            try {
                latest()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) { /* 前の表示のまま */ }
            delay(every)
        }
    }
}

// ================= ダッシュボード =================
private var monKind by mutableStateOf(0) // 選んだものは画面を移っても覚えておく
private var monRange by mutableStateOf("3600")
private var lanCache: Pair<String?, String>? = null

private val IP_TIPS = mapOf(
    "LAN" to "同じネットワーク(家のWi-Fiなど)の人向け",
    "IPv4" to "外のネットワークの人向け。ポートが開いているとき(設定 → ポート)だけ出ます",
    "IPv6" to "外のネットワークの人向け(IPv6が使える回線同士)。ポートが開いているとき(設定 → ポート)だけ出ます",
)

/** PC の家の中のアドレス(/status から 1 回だけ)。 */
private suspend fun lanAddress(): String {
    val id = McsmApp.instance.session.pc.value?.id
    lanCache?.takeIf { it.first == id }?.let { return it.second }
    val ip = runCatching { Logic.lanIp(api().auth("GET", "/status").obj().strs("addresses")) }.getOrNull() ?: return ""
    lanCache = id to ip
    return ip
}

@Composable
private fun Stat(title: String, value: String, sub: String, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Muted(title)
        Text(value, color = C.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        if (sub.isNotEmpty()) Muted(sub, size = 11)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardTab(server: JsonObject) {
    val name = server.s("name")
    val update = LocalServerUpdate.current
    val clip = LocalClipboardManager.current
    val toast = LocalToast.current
    val admin = can("admin")
    var sys by remember(name) { mutableStateOf<JsonObject?>(null) }
    var lan by remember { mutableStateOf("") }
    var mon by remember(name) { mutableStateOf<Pair<String, JsonObject>?>(null) } // (取った範囲, 答え)
    LaunchedEffect(Unit) { lan = lanAddress() }
    // 離れたら止まる。5 秒ごとにサーバーの様子、10 秒ごとにグラフ
    PollWhileShown(name, every = STATS_EVERY) {
        update(api().get(sp(name)).obj())
        if (admin) sys = try { api().get("/system").obj() } catch (e: CancellationException) { throw e } catch (_: Exception) { null } // PC 全体は管理者だけ見られる
    }
    PollWhileShown(name, monRange, every = MON_EVERY) {
        val rng = monRange
        mon = rng to api().get(sp(name) + "/metrics?range=$rng").obj()
    }
    TabScroll {
        val pub = server.o("public")
        val cpu = server.dbl("cpu")
        val mem = server.dbl("mem_mb")
        val sy = sys
        Card {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Stat("CPU", cpu?.let { "${Math.round(it)}%" } ?: "—", sy?.dbl("cpu")?.let { "PC全体 ${Math.round(it)}%" } ?: "", Modifier.weight(1f))
                Stat(
                    "メモリ", mem?.let { Logic.memPair(it, server.dbl("xmx_mb")) } ?: "—",
                    sy?.let { y -> y.dbl("mem_used_mb")?.let { "PC全体 ${Logic.memPair(it, y.dbl("mem_total_mb"))}" } } ?: "", Modifier.weight(1f),
                )
                Stat("稼働時間", Logic.fmtUptime(server.dbl("started_at"), System.currentTimeMillis() / 1000.0), "", Modifier.weight(1f))
            }
            Divider()
            Muted("参加方法(IP)")
            val rows = listOf(
                "LAN" to if (lan.isNotEmpty()) "$lan:${server.int("port") ?: 25565}" else "—",
                "IPv4" to (pub.str("v4") ?: "—"), "IPv6" to (pub.str("v6") ?: "—"),
            )
            rows.forEach { (k, v) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Muted(k, Modifier.width(40.dp))
                    Text(v, color = C.text, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    SmallBtn("コピー", enabled = v != "—") { clip.setText(AnnotatedString(v)); toast("$k のアドレスをコピーしました") }
                }
                if (v == "—") Muted(IP_TIPS.getValue(k), size = 11)
            }
        }
        Card {
            Title("モニター")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Monitor.KINDS.forEachIndexed { i, l -> Chip(l, monKind == i) { monKind = i } }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Monitor.RANGES.forEach { (k, l) -> Chip(l, monRange == k) { monRange = k } }
            }
            val m = mon
            if (m == null) {
                Muted("読み込み中…")
            } else {
                val v = Monitor.view(m.second, monKind, m.first)
                Text(v.now, color = C.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                if (v.sub.isNotEmpty()) Muted(v.sub)
                MonChartView(v.chart)
            }
        }
    }
}

@Composable
private fun MonChartView(o: MonChart) {
    val tm = rememberTextMeasurer()
    val label = TextStyle(color = C.muted, fontSize = 10.sp)
    Canvas(Modifier.fillMaxWidth().height(180.dp).semantics { contentDescription = "モニターのグラフ" }) {
        val left = 56.dp.toPx()
        val pad = 8.dp.toPx()
        val w = size.width
        val ph = size.height - pad * 2
        val pw = w - left - pad
        fun y(v: Double) = (pad + ph - (v / o.top) * ph).toFloat()
        for (i in 0..4) { // 目盛り
            val v = o.top * i / 4
            drawLine(C.line, Offset(left, y(v)), Offset(w - pad, y(v)), 1f)
            drawText(tm, o.fmt(v), Offset(2.dp.toPx(), y(v) - 7.dp.toPx()), label)
        }
        o.limit?.let { lim -> // 点線: メモリの最大・TPS 20
            drawLine(C.muted, Offset(left, y(lim)), Offset(w - pad, y(lim)), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
            drawText(tm, o.limitLabel, Offset(left + 6.dp.toPx(), y(lim) - 14.dp.toPx()), label)
        }
        if (o.series.none { it.second != null }) {
            drawText(tm, o.empty, Offset(left + 12.dp.toPx(), pad + 8.dp.toPx()), label)
            return@Canvas
        }
        val path = Path()
        var first = true
        for ((t, v) in o.series) {
            if (v == null) { first = true; continue } // 止まっていた間は線をつながない
            val x = (left + (t - o.t0) / (o.t1 - o.t0).let { if (it == 0.0) 1.0 else it } * pw).toFloat()
            if (first) path.moveTo(x, y(v)) else path.lineTo(x, y(v))
            first = false
        }
        drawPath(path, Color(o.color), style = Stroke(width = 2.dp.toPx()))
    }
}

// ================= コンソール =================
private class LogLine(val id: Long, val text: String, val lv: String)

private val FILTERS = listOf("ALL" to "すべて", "INFO" to "情報", "WARN" to "警告", "ERROR" to "エラー")
private const val CMD_HINT = "コマンドを入力(Enterで送信・↑↓で履歴)  例: say こんにちは"
private val drafts = HashMap<String, String>() // 打ちかけのコマンド(画面を作り直されても残す)

private fun lineColor(lv: String): Color = when (lv) {
    "MCSM" -> C.blue // #60a5fa
    "WARN" -> C.warn
    "ERROR" -> C.danger
    else -> C.consoleText
}

@Composable
fun ConsoleTab(server: JsonObject) {
    val name = server.s("name")
    val events = LocalServerEvents.current
    val store = McsmApp.instance.store
    val online = LocalOnline.current
    val toast = LocalToast.current
    val clip = LocalClipboardManager.current
    val run = rememberRunner()
    val lines = remember(name) { mutableStateListOf<LogLine>() }
    val counter = remember(name) { longArrayOf(0) }
    var stoppedAt by remember(name) { mutableStateOf<Double?>(null) }
    var previous by remember(name) { mutableStateOf(false) }
    var level by remember { mutableStateOf("ALL") }
    var query by remember { mutableStateOf("") }
    var follow by remember { mutableStateOf(true) }
    // 打ちかけのコマンド・履歴の位置は、この画面の中だけで持つ。知らせ・読み直し・つなぎ直しでは作り直さない
    val draftKey = McsmApp.instance.session.pc.value?.id + ":" + name // 別の PC の同名サーバーと混ぜない
    var cmd by remember(draftKey) { mutableStateOf(drafts[draftKey] ?: "") }
    var hist by remember { mutableStateOf(store.cmdHistory) }
    var pos by remember { mutableStateOf(hist.size) }
    var draft by remember { mutableStateOf("") }
    val canSend = "send_command" in server.strs("allowed_actions")

    fun line(t: String, lv: String) = LogLine(counter[0]++, t, Logic.levelOf(t, lv))
    LaunchedEffect(name) {
        suspend fun load() {
            val d = try {
                api().get(sp(name) + "/console?lines=${500}").obj()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(e.message ?: "読み込めませんでした"); return
            }
            val t = d["lines"].arr().mapNotNull { it.prim()?.content }.takeLast(Logic.CONSOLE_MAX)
            lines.clear()
            lines.addAll(t.map { line(it, "") })
            stoppedAt = d.dbl("stopped_at")
            previous = d.bool("previous")
        }
        load()
        events.collect { e ->
            when (e.s("type")) {
                "resync" -> load() // つなぎ直したら、切れていた間の行を取り直す
                "log" -> {
                    lines.add(line(e.s("text"), e.s("level")))
                    val drop = Logic.consoleDrop(lines.size)
                    if (drop > 0) lines.removeRange(0, drop)
                }
                "state" -> if (e.s("new") == "STARTING") previous = false
            }
        }
    }

    fun setCmd(v: String) { cmd = v; drafts[draftKey] = v }
    fun go() {
        val t = cmd.trim()
        if (t.isEmpty() || !online || !canSend) return
        hist = Logic.historyPush(store.cmdHistory, t) // 別の画面で増えた分も含めて、50 件まで
        store.cmdHistory = hist
        pos = hist.size
        setCmd("")
        run.run { api().post(sp(name) + "/command", jsonOf("text" to t)) }
    }
    fun step(delta: Int) {
        if (pos == hist.size) draft = cmd
        pos = (pos + delta).coerceIn(0, hist.size)
        setCmd(if (pos == hist.size) draft else hist[pos])
    }

    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Field(query, { query = it }, "ログを検索")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            FILTERS.forEach { (k, l) -> Chip(l, level == k) { level = k } }
            SmallBtn("コピー") {
                clip.setText(AnnotatedString(lines.filter { Logic.consoleShows(it.lv, level, it.text, query) }.joinToString("\n") { it.text }))
                toast("コピーしました")
            }
            SmallBtn("クリア") { lines.clear() }
        }
        if (previous) {
            val whenText = stoppedAt?.takeIf { it > 0 }?.let { "(停止: ${io.github.sunaneko1223.mcsm.data.fmtTime(it)})" } ?: ""
            Muted("■ 停止中 ・ 下は前回の起動のログです$whenText")
        }
        LogView(lines, level, query, follow, { follow = it }, Modifier.weight(1f).fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Muted("オートスクロール")
            Toggle(follow) { follow = it }
        }
        if (can("operator")) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Field(
                    cmd, { setCmd(it) }, if (canSend) CMD_HINT else "サーバーが動いているときに送れます",
                    Modifier.weight(1f).onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown || (e.key != Key.DirectionUp && e.key != Key.DirectionDown)) false
                        else { step(if (e.key == Key.DirectionUp) -1 else 1); true }
                    },
                    onDone = { go() },
                )
                SmallBtn("↑") { step(-1) }
                SmallBtn("↓") { step(1) }
                Btn("送信", kind = Kind.PRIMARY, enabled = online && canSend && cmd.isNotBlank()) { go() }
            }
        }
    }
}

/** ログの表示。ここだけが行の増減で組み直される(入力欄は巻き込まない)。 */
@Composable
private fun LogView(lines: List<LogLine>, level: String, query: String, follow: Boolean, onFollow: (Boolean) -> Unit, modifier: Modifier) {
    val listState = rememberLazyListState()
    val shown = if (level == "ALL" && query.isEmpty()) lines else lines.filter { Logic.consoleShows(it.lv, level, it.text, query) }
    val lastId = shown.lastOrNull()?.id
    LaunchedEffect(lastId, follow) { if (follow && lastId != null) listState.scrollToItem(shown.size - 1) }
    // 指で触ったら止め、いちばん下まで来たら戻す(Windows 版と同じ)
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragged) { onFollow(if (dragged) false else !listState.canScrollForward) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.canScrollForward }.collect { more -> if (!more && listState.isScrollInProgress) onFollow(true) }
    }
    Box(modifier.background(C.console, RoundedCornerShape(10.dp)).border(1.dp, C.line, RoundedCornerShape(10.dp)).padding(8.dp)) {
        SelectionContainer {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                items(shown, key = { it.id }) { l ->
                    Text(l.text, color = lineColor(l.lv), fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, lineHeight = 18.sp)
                }
            }
        }
    }
}

// ================= プレイヤー =================
private var playersPanel by mutableStateOf(0) // 選んだ一覧は画面を移っても覚えておく

private class PAct(val text: String, val danger: Boolean = false, val onClick: () -> Unit)
private class PRow(val label: String, val acts: List<PAct>)
private class Panel(val title: String, val desc: String, val rows: List<PRow>, val addAct: String?)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayersTab(server: JsonObject) {
    val name = server.s("name")
    val op = can("operator")
    val online = LocalOnline.current
    val events = LocalServerEvents.current
    val toast = LocalToast.current
    val run = rememberRunner()
    val scope = rememberCoroutineScope()
    var d by remember(name) { mutableStateOf<JsonObject?>(null) }
    var prompt by remember { mutableStateOf<Prompt?>(null) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    var addText by remember { mutableStateOf("") }
    PromptDialog(prompt) { prompt = null }
    ConfirmDialog(confirm) { confirm = null }

    suspend fun load() {
        try {
            d = api().get(sp(name) + "/players").obj()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            toast(e.message ?: "読み込めませんでした")
        }
    }
    LaunchedEffect(name) {
        load()
        events.collect { e ->
            when (e.s("type")) {
                "players" -> d?.let { cur -> e["online"]?.let { d = JsonObject(cur + ("online" to it)) } }
                "state" -> if (e.s("new") in setOf("RUNNING", "STOPPED", "CRASHED")) load()
                "resync" -> load()
            }
        }
    }

    fun act(action: String, target: String, reason: String = "") {
        val running = d?.bool("running") == true
        run.run(if (running) "サーバーに送りました" else "保存しました") {
            api().post(sp(name) + "/players", jsonOf("action" to action, "target" to target, "reason" to reason))
            scope.launch { delay(if (running) 800L else 0L); load() } // 稼働中はサーバーがファイルを書くのを待つ
        }
    }
    val reasonLabel = "理由(空でもOK)"
    fun kick(n: String) { prompt = Prompt("$n をキック", reasonLabel) { r -> act("kick", n, r.trim()) } }
    fun ban(n: String) {
        prompt = Prompt("$n をBAN", reasonLabel) { r ->
            confirm = Confirm("BANの確認", "「$n」をBANします。解除するまでこのサーバーに入れなくなります。よろしいですか?", "BANする", true) { act("ban", n, r.trim()) }
        }
    }
    fun banIp() {
        prompt = Prompt("IPでBAN", "IPアドレス") { ip ->
            if (ip.isNotBlank()) prompt = Prompt("IPでBAN", reasonLabel) { r -> act("ban_ip", ip.trim(), r.trim()) }
        }
    }

    TabScroll {
        val data = d
        if (data == null) { Loading(); return@TabScroll }
        val style = data.s("style")
        val bds = style == "bds"
        val onlineNames = data.strs("online")
        val ops = data.a("ops").map { it.obj().s("name") }
        fun btn(text: String, danger: Boolean = false, f: () -> Unit) = PAct(text, danger, f)
        fun removable(items: List<kotlinx.serialization.json.JsonElement>, action: String, text: String) =
            items.map { it.obj().s("name") }.map { n -> PRow(n, if (op) listOf(btn(text) { act(action, n) }) else emptyList()) }
        val bans = data.a("bans").map { it.obj() }.map { i ->
            PRow(i.s("name") + (i.str("reason")?.takeIf { it.isNotEmpty() }?.let { " ・ $it" } ?: ""), if (op) listOf(btn("BANを解除") { act("pardon", i.s("name")) }) else emptyList())
        } + data.a("ipbans").map { it.obj() }.map { i ->
            PRow("IP ${i.s("ip")}" + (i.str("reason")?.takeIf { it.isNotEmpty() }?.let { " ・ $it" } ?: ""), if (op) listOf(btn("BANを解除") { act("pardon_ip", i.s("ip")) }) else emptyList())
        }
        val panels = listOfNotNull(
            Panel(
                if (onlineNames.isNotEmpty()) "Onlinelist (${onlineNames.size})" else "Onlinelist", "今入っている人",
                onlineNames.map { n ->
                    PRow(n, if (!op) emptyList() else listOfNotNull(
                        if (ops.any { it.equals(n, true) }) btn("OPを外す") { act("deop", n) } else btn("OPにする") { act("op", n) },
                        btn("キック…") { kick(n) },
                        if (bds) null else btn("BAN…", true) { ban(n) },
                    ))
                }, null,
            ),
            Panel("OPlist", if (bds) "OP(オペレーター)。統合版公式は、一度入ったことがある人だけOPにできます" else "OP(コマンドが使える人)", removable(data.a("ops"), "deop", "OPから外す"), "op"),
            Panel(
                if (bds) "Allowlist" else "Whitelist",
                if (bds) "許可リストがオンのとき、入れる人(名前だけで追加できます)" else "ホワイトリストがオンのとき、入れる人",
                removable(data.a("whitelist"), "whitelist_remove", if (bds) "許可リストから外す" else "ホワイトリストから外す"), "whitelist_add",
            ),
            if (bds) null else Panel("Blacklist", "BANした人(IPでのBANも)", bans, "ban"),
        )
        if (playersPanel !in panels.indices) playersPanel = 0
        val cur = panels[playersPanel]
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            panels.forEachIndexed { i, p -> Chip(p.title, i == playersPanel) { playersPanel = i } }
        }
        Muted(cur.desc, size = 13)
        Card {
            if (cur.rows.isEmpty()) Muted(if (playersPanel == 0) (if (data.bool("running")) "いま参加している人はいません" else "サーバーが止まっています") else "まだいません")
            cur.rows.forEach { r ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(30.dp).background(C.line, CircleShape), contentAlignment = Alignment.Center) {
                        Text(r.label.firstOrNull()?.uppercase() ?: "?", color = C.muted, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    Text(r.label, color = C.text, modifier = Modifier.weight(1f))
                }
                if (r.acts.isNotEmpty()) FlowRow(Modifier.padding(start = 40.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    r.acts.forEach { a -> SmallBtn(a.text, a.danger, enabled = online, onClick = a.onClick) }
                }
            }
            if (op && cur.addAct == "ban") Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { SmallBtn("IPでBAN…", enabled = online) { banIp() } }
        }
        if (op) {
            fun add() {
                val a = cur.addAct ?: return
                val n = addText.trim()
                if (n.isEmpty() || !online) return
                if (a == "ban") prompt = Prompt("BANする", reasonLabel) { r -> addText = ""; act(a, n, r.trim()) }
                else { addText = ""; act(a, n) }
            }
            val hint = if (bds || style == "txt") "Xbox のゲーマータグ(英数字・_・空白、16文字まで)" else "プレイヤー名(英数字と _ 、16文字まで)"
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(addText, { addText = it }, if (cur.addAct != null) hint else "Onlinelist には追加できません(OPlist などに切り替えてください)", Modifier.weight(1f), enabled = cur.addAct != null, onDone = { add() })
                Btn("追加", kind = Kind.PRIMARY, enabled = online && cur.addAct != null && addText.isNotBlank()) { add() }
            }
        }
    }
}
