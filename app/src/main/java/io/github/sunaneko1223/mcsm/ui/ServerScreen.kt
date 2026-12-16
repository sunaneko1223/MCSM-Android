package io.github.sunaneko1223.mcsm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sunaneko1223.mcsm.McsmApp
import io.github.sunaneko1223.mcsm.data.arr
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.dbl
import io.github.sunaneko1223.mcsm.data.enc
import io.github.sunaneko1223.mcsm.data.fmtMb
import io.github.sunaneko1223.mcsm.data.int
import io.github.sunaneko1223.mcsm.data.jsonOf
import io.github.sunaneko1223.mcsm.data.o
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.prim
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.data.str
import io.github.sunaneko1223.mcsm.data.strs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.serialization.json.JsonObject

/** サーバーの中のタブ(PC版と同じ並び)。 */
enum class Tab(val label: String) {
    DASH("ダッシュボード"), CONSOLE("コンソール"), PLAYERS("プレイヤー"), WORLDS("ワールド"), PLUGINS("プラグイン"),
    BACKUPS("バックアップ"), SCHEDULES("スケジュール"), MONITOR("モニター"), SETTINGS("設定"), PORTS("ポート"),
}

fun api() = McsmApp.instance.session.api!!
fun sp(name: String) = "/servers/${enc(name)}"

@Composable
fun ServerScreen(name: String) {
    val nav = LocalNav.current
    var s by remember(name) { mutableStateOf<JsonObject?>(null) }
    var tick by remember { mutableStateOf(0) }
    var tab by rememberSaveable(name) { mutableStateOf(Tab.DASH) }
    val toast = LocalToast.current
    LaunchedEffect(name) { McsmApp.instance.store.lastServer = name }
    LaunchedEffect(name, tick) {
        try {
            s = api().get(sp(name)).obj()
        } catch (e: Exception) {
            toast(e.message ?: "読み込めませんでした")
            if (s == null) { McsmApp.instance.store.lastServer = null; nav.back() }
        }
    }
    LaunchedEffect(name) {
        McsmApp.instance.session.events
            .filter { e -> e.s("type") == "resync" || (e.s("server") == name && e.s("type") in RELOAD_ON) }
            .collectLatest { delay(250); tick++ } // 続けて来たら前の分は取り消して、最後の1回だけ
    }
    val srv = s
    Column(Modifier.fillMaxSize()) {
        Header(name, sub = srv?.let { typeLabel(it) } ?: "", back = { if (!nav.back()) nav.replace(Route.Home(1)) }) {
            srv?.let { StatePill(it.s("state"), it.str("state_label")) }
        }
        if (srv == null) return@Column
        val kind = srv.o("kind")
        val bds = kind.s("key") == "bds"
        val tabs = Tab.entries.filter {
            when (it) {
                Tab.PLUGINS -> kind.bool("addons") || bds
                Tab.PLAYERS, Tab.WORLDS -> !kind.bool("proxy")
                else -> true
            }
        }
        if (tab !in tabs) tab = Tab.DASH
        val idx = tabs.indexOf(tab)
        ScrollableTabRow(
            selectedTabIndex = idx, containerColor = C.panel, contentColor = C.text, edgePadding = 8.dp,
            indicator = { pos -> TabRowDefaults.SecondaryIndicator(Modifier.tabIndicatorOffset(pos[idx]), color = C.accent) },
            divider = { androidx.compose.material3.HorizontalDivider(color = C.line) },
        ) {
            tabs.forEach { t ->
                val label = if (t == Tab.PLUGINS) (if (bds) "Addon" else if (kind.s("key") in setOf("mohist", "arclight")) "プラグイン・Mod" else kind.str("addon_label") ?: t.label) else t.label
                Tab(t == tab, { tab = t }, text = { Text(label, fontWeight = if (t == tab) FontWeight.Bold else FontWeight.Normal, color = if (t == tab) C.text else C.muted) })
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val reload: () -> Unit = { tick++ }
            when (tab) {
                Tab.DASH -> DashboardTab(srv, reload)
                Tab.CONSOLE -> ConsoleTab(srv)
                Tab.PLAYERS -> PlayersTab(srv)
                Tab.WORLDS -> WorldsTab(srv)
                Tab.PLUGINS -> if (bds) PacksTab(srv) else PluginsTab(srv)
                Tab.BACKUPS -> BackupsTab(srv)
                Tab.SCHEDULES -> SchedulesTab(srv)
                Tab.MONITOR -> MonitorTab(srv)
                Tab.SETTINGS -> SettingsTab(srv)
                Tab.PORTS -> PortsTab(srv)
            }
        }
    }
}

/** タブの中身を縦にスクロールさせる入れ物。 */
@Composable
fun TabBody(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        content()
        Box(Modifier.height(10.dp))
    }
}

@Composable
fun StateButtons(s: JsonObject, reload: () -> Unit) {
    val run = rememberRunner()
    val name = s.s("name")
    val acts = s.strs("allowed_actions")
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    ConfirmDialog(confirm) { confirm = null }
    if (!can("operator")) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if ("start" in acts) Btn("起動", Modifier.weight(1f), Kind.PRIMARY) { run.run("起動します") { api().post(sp(name) + "/start"); reload() } }
        if ("stop" in acts) Btn("停止", Modifier.weight(1f)) { run.run("停止します") { api().post(sp(name) + "/stop"); reload() } }
        if ("restart" in acts) Btn("再起動", Modifier.weight(1f)) { run.run("再起動します") { api().post(sp(name) + "/restart"); reload() } }
        if ("kill" in acts && can("admin")) Btn("強制終了", Modifier.weight(1f), Kind.DANGER) {
            confirm = Confirm("強制終了", "「$name」を強制終了します。保存されていない変更は失われます。", "強制終了", true) {
                run.run("強制終了しました") { api().post(sp(name) + "/kill", jsonOf("confirm" to true)); reload() }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier, color: Color = C.text, ratio: Float? = null, barColor: Color = C.blue) {
    Card(modifier, padding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
        Muted(label)
        Text(value, color = color, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        if (ratio != null) {
            Box(Modifier.fillMaxWidth().height(6.dp).background(C.line, RoundedCornerShape(3.dp))) {
                Box(Modifier.fillMaxWidth(ratio.coerceIn(0f, 1f)).height(6.dp).background(barColor, RoundedCornerShape(3.dp)))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardTab(s: JsonObject, reload: () -> Unit) {
    val name = s.s("name")
    var tps by remember { mutableStateOf<Double?>(null) }
    var logs by remember { mutableStateOf(listOf<String>()) }
    val clip = LocalClipboardManager.current
    val toast = LocalToast.current
    LaunchedEffect(name, s.s("state")) {
        runCatching {
            val m = api().get(sp(name) + "/metrics?range=600").obj()
            tps = if (m.bool("tps_supported")) m.o("summary").o("tps").dbl("now") else null
        }
        runCatching { logs = api().get(sp(name) + "/console?lines=6").obj()["lines"].arr().mapNotNull { it.prim()?.content } }
    }
    val bds = s.o("kind").s("key") == "bds"
    var upd by remember(name) { mutableStateOf<JsonObject?>(null) }
    var askUpd by remember { mutableStateOf<Confirm?>(null) }
    val run = rememberRunner()
    ConfirmDialog(askUpd) { askUpd = null }
    LaunchedEffect(name, s.s("state")) { if (bds) upd = runCatching { api().get(sp(name) + "/bds-update").obj() }.getOrNull() }
    TabBody {
        val u = upd
        if (bds && u != null && u.bool("available")) {
            Card {
                Title("新しいバージョンがあります: ${u.s("latest")}")
                Muted("今は ${u.s("current")}。統合版はクライアントとサーバーのバージョンが違うと入れません。", size = 13)
                if (can("admin")) Btn(if (u.bool("updating")) "アップデートしています…" else "アップデートする", Modifier.fillMaxWidth(), Kind.PRIMARY) {
                    if (u.bool("updating")) return@Btn
                    val n = u.int("online") ?: 0
                    val msg = if (n > 0) "$n 人が遊んでいます。止めて ${u.s("latest")} にアップデートしますか?" else "${u.s("latest")} にアップデートします(先にバックアップを作ります)。"
                    askUpd = Confirm("アップデート", msg, "アップデートする", false) {
                        run.run("アップデートを始めました") { api().post(sp(name) + "/bds-update", jsonOf("force" to (n > 0))); upd = api().get(sp(name) + "/bds-update").obj() }
                    }
                }
            }
        }
        StateButtons(s, reload)
        val mem = s.dbl("mem_mb")
        val xmx = s.dbl("xmx_mb")
        val cpu = s.dbl("cpu")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat("プレイヤー", "${s["online"].arr().size} / ${s.int("max_players") ?: "-"}", Modifier.weight(1f))
            Stat("TPS", tps?.let { String.format("%.1f", it) } ?: "-", Modifier.weight(1f), color = if ((tps ?: 20.0) >= 18) C.accent else C.warn)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat("メモリ", if (mem != null) fmtMb(mem) + (xmx?.let { " / " + fmtMb(it) } ?: "") else "-", Modifier.weight(1f), ratio = if (mem != null && xmx != null && xmx > 0) (mem / xmx).toFloat() else null)
            Stat("CPU", cpu?.let { "${it.toInt()} %" } ?: "-", Modifier.weight(1f), ratio = cpu?.let { (it / 100).toFloat() }, barColor = C.accent)
        }
        val pub = s.o("public")
        Card {
            Title("参加用アドレス")
            val rows = listOf("LAN" to pub.str("lan"), "IPv4" to pub.str("v4"), "IPv6" to pub.str("v6")).filter { it.second != null }
            if (rows.isEmpty()) Muted("ポート ${s.int("port") ?: "-"}")
            rows.forEach { (k, v) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Muted(k, Modifier.width(40.dp))
                    Text(v!!, color = C.text, fontFamily = FontFamily.Monospace, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    SmallBtn("コピー") { clip.setText(AnnotatedString(v)); toast("コピーしました") }
                }
            }
        }
        val online = s["online"].arr().mapNotNull { it.prim()?.content }
        Card {
            Title("オンライン(${online.size})")
            if (online.isEmpty()) Muted(if (s.s("state") == "RUNNING") "だれもいません" else "サーバーが止まっています")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                online.forEach { Text(it, color = C.text, fontSize = 13.sp, modifier = Modifier.background(C.line, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 4.dp)) }
            }
        }
        Card {
            Title("最近のログ")
            if (logs.isEmpty()) Muted("ありません")
            logs.forEach { Text(it, color = C.consoleText, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, maxLines = 2) }
        }
    }
}

private val RELOAD_ON = setOf("state", "players")
private val ERROR_RE = Regex("\\b(ERROR|SEVERE|FATAL)\\b")
private val WARN_RE = Regex("\\b(WARN|WARNING)\\b")

private fun lineColor(t: String): Color = when {
    t.startsWith("[MCSM]") || t.contains("[MCSM]") -> C.blue
    ERROR_RE.containsMatchIn(t) -> C.danger
    WARN_RE.containsMatchIn(t) -> C.warn
    t.startsWith(">") -> C.muted
    else -> C.consoleText
}

/** コンソールの1行。色は届いたときに1回だけ決める(ログが流れるたびに全部の行を調べ直さない)。 */
private class LogLine(val id: Long, val text: String, val color: Color)

@Composable
fun ConsoleTab(s: JsonObject) {
    val name = s.s("name")
    val lines = remember(name) { mutableStateListOf<LogLine>() }
    val counter = remember(name) { longArrayOf(0) }
    fun line(t: String) = LogLine(counter[0]++, t, lineColor(t))
    var previous by remember(name) { mutableStateOf(false) }
    var filter by remember { mutableStateOf(0) } // 0=すべて 1=警告 2=エラー
    var follow by remember { mutableStateOf(true) }
    var cmd by remember { mutableStateOf("") }
    val run = rememberRunner()
    val listState = rememberLazyListState()
    LaunchedEffect(name) {
        runCatching {
            val d = api().get(sp(name) + "/console?lines=500").obj()
            previous = d.bool("previous")
            lines.clear()
            lines.addAll(d["lines"].arr().mapNotNull { it.prim()?.content?.let(::line) })
        }
        McsmApp.instance.session.events.collect { e ->
            if (e.s("type") == "resync") { // 画面を閉じていた間のログを読み直す
                runCatching { api().get(sp(name) + "/console?lines=500").obj() }.getOrNull()?.let { d ->
                    lines.clear()
                    lines.addAll(d["lines"].arr().mapNotNull { it.prim()?.content?.let(::line) })
                }
            }
            if (e.s("type") == "log" && e.s("server") == name) {
                lines.add(line(e.s("text")))
                if (lines.size > 3000) lines.removeRange(0, lines.size - 3000)
            }
        }
    }
    val filtered by remember(name) {
        androidx.compose.runtime.derivedStateOf {
            when (filter) {
                1 -> lines.filter { it.color == C.warn || it.color == C.danger }
                2 -> lines.filter { it.color == C.danger }
                else -> emptyList()
            }
        }
    }
    val shown: List<LogLine> = if (filter == 0) lines else filtered
    LaunchedEffect(shown.size, follow) { if (follow && shown.isNotEmpty()) listState.scrollToItem(shown.size - 1) }
    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("すべて", "警告", "エラー").forEachIndexed { i, l -> Chip(l, filter == i) { filter = i } }
            Box(Modifier.weight(1f))
            Muted("自動スクロール")
            Toggle(follow) { follow = it }
        }
        Box(
            Modifier.weight(1f).fillMaxWidth().background(C.console, RoundedCornerShape(10.dp)).border(1.dp, C.line, RoundedCornerShape(10.dp)).padding(8.dp),
        ) {
            SelectionContainer {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    if (previous && lines.isNotEmpty()) item { Text("— 前回の起動のログ —", color = C.dim, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace) }
                    items(shown, key = { it.id }) { l -> Text(l.text, color = if (previous) C.dim else l.color, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, lineHeight = 18.sp) }
                }
            }
        }
        if (can("operator")) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("list", "save-all", "say ", "time set day", "weather clear").forEach { c -> Chip(c.trim(), false) { if (c.endsWith(" ")) cmd = c else send(run, name, c) } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Field(cmd, { cmd = it }, "コマンド(例: say こんにちは)", Modifier.weight(1f))
                Btn("送信", kind = Kind.PRIMARY, enabled = cmd.isNotBlank()) { send(run, name, cmd.trim()); cmd = "" }
            }
        }
    }
}

private fun send(run: Runner, name: String, text: String) {
    run.run { api().post(sp(name) + "/command", jsonOf("text" to text)) }
}

@Composable
fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    Text(
        text,
        Modifier.background(C.card, RoundedCornerShape(12.dp)).border(1.dp, if (on) C.accent else C.border, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        color = if (on) C.accent else C.muted, fontSize = 12.sp,
    )
}
