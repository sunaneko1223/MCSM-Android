package io.github.sunaneko1223.mcsm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sunaneko1223.mcsm.McsmApp
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.enc
import io.github.sunaneko1223.mcsm.data.int
import io.github.sunaneko1223.mcsm.data.jsonOf
import io.github.sunaneko1223.mcsm.data.o
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.data.str
import io.github.sunaneko1223.mcsm.data.strs
import io.github.sunaneko1223.mcsm.ui.logic.Logic
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.serialization.json.JsonObject

fun api() = McsmApp.instance.session.api!!
fun sp(name: String) = Logic.serverPath(name)

/** サーバーの中のタブ 1 枚の中身。server は見出しと同じ(読み直すたびに新しいものが来る)。 */
fun interface TabBody {
    @Composable
    fun Draw(server: JsonObject)
}

/** このサーバーの知らせ(自分のサーバーのものと resync だけ)。タブはここから受ける。 */
val LocalServerEvents = staticCompositionLocalOf<SharedFlow<JsonObject>> { error("no server events") }

/** タブが読み直したサーバーの様子を、見出しにも反映させる。 */
val LocalServerUpdate = staticCompositionLocalOf<(JsonObject) -> Unit> { {} }

/** キーは Logic.innerTabs のキー。まだ作り直していないタブは今の画面を使う(Task 8・9 で入れ替える)。 */
val BODY: Map<String, TabBody> = mapOf(
    "dash" to TabBody { DashboardTab(it) },
    "console" to TabBody { ConsoleTab(it) },
    "players" to TabBody { PlayersTab(it) },
    "worlds" to TabBody { WorldsTab(it) },
    "plugins" to TabBody { if (it.o("kind").s("key") == "bds") PacksTab(it) else PluginsTab(it) },
    "backups" to TabBody { BackupsTab(it) },
    "schedules" to TabBody { SchedulesTab(it) },
    "settings" to TabBody { SettingsTab(it) },
)

private val HEAD_EVENTS = setOf("state", "server", "resync")
private val updSkip = mutableStateListOf<String>() // 「あとで」を押した (サーバー, 版)

@Composable
fun ServerScreen(name: String, tabKey: String = "dash") {
    val nav = LocalNav.current
    val toast = LocalToast.current
    var s by remember(name) { mutableStateOf<JsonObject?>(null) }
    var tick by remember(name) { mutableStateOf(0) }
    val hub = remember(name) { MutableSharedFlow<JsonObject>(extraBufferCapacity = 256) }
    LaunchedEffect(name) { McsmApp.instance.store.lastServer = name }
    LaunchedEffect(name, tick) {
        try {
            s = api().get(sp(name)).obj()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            toast(e.message ?: "読み込めませんでした")
            if (s == null) { McsmApp.instance.store.lastServer = null; nav.back() }
        }
    }
    // 他の端末で消された・名前を変えられたら、一覧へ戻る(名前の組で一度見えてから消えたときだけ)
    val names = LocalServerNames.current
    var seen by remember(name) { mutableStateOf(false) }
    LaunchedEffect(name, names) {
        if (name in names) seen = true
        else if (seen) { toast("このサーバーはなくなりました"); McsmApp.instance.store.lastServer = null; nav.replace(Route.List) }
    }
    OnEvent { e -> if (e.s("type") == "resync" || e.s("server") == name) hub.tryEmit(e) }
    LaunchedEffect(hub) {
        hub.filter { it.s("type") in HEAD_EVENTS }.collectLatest { delay(250); tick++ } // 続けて来たら最後の 1 回だけ
    }
    val srv = s
    CompositionLocalProvider(LocalServerEvents provides hub, LocalServerUpdate provides { s = it }) {
        Column(Modifier.fillMaxSize()) {
            Header(name, sub = srv?.let { typeLabel(it) } ?: "", back = { if (!nav.back()) nav.replace(Route.List) }) {
                srv?.let { StatePill(it.s("state"), it.str("state_label")) }
            }
            if (srv == null) return@Column
            StateButtons(srv) { tick++ }
            if (srv.o("kind").s("key") == "bds") UpdateCard(srv, tick)
            val kind = srv.o("kind")
            val tabs = Logic.innerTabs(kind.s("key"), kind.bool("proxy"), kind.s("key") == "bds", false, kind.bool("addons"), kind.str("addon_label"))
            val cur = if (tabs.any { it.first == tabKey }) tabKey else "dash" // そのサーバーにないタブはダッシュボードへ
            LaunchedEffect(name, cur, tabKey) { if (cur != tabKey) nav.swap(Route.Server(name, cur)) }
            val idx = tabs.indexOfFirst { it.first == cur }
            ScrollableTabRow(
                selectedTabIndex = idx, containerColor = C.panel, contentColor = C.text, edgePadding = 8.dp,
                indicator = { pos -> TabRowDefaults.SecondaryIndicator(Modifier.tabIndicatorOffset(pos[idx]), color = C.accent) },
                divider = { HorizontalDivider(color = C.line) },
            ) {
                tabs.forEach { (k, label) ->
                    Tab(k == cur, { if (k != cur) nav.swap(Route.Server(name, k)) }, text = {
                        Text(label, fontWeight = if (k == cur) FontWeight.Bold else FontWeight.Normal, color = if (k == cur) C.text else C.muted)
                    })
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) { key(cur) { BODY[cur]?.Draw(srv) } }
        }
    }
}

/** タブの中身を縦にスクロールさせる入れ物。 */
@Composable
fun TabScroll(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        content()
        Box(Modifier.height(10.dp))
    }
}

/** 見出しの下のボタン。できない操作は出さない(最後に止めるのは PC)。強制終了は管理者だけ、小さく別に出す。 */
@Composable
private fun StateButtons(s: JsonObject, reload: () -> Unit) {
    val pc by McsmApp.instance.session.pc.collectAsState()
    val me = pc?.let { Logic.Me(it.account, it.role, it.owner, emptyList()) }
    val keys = Logic.stateButtons(s.s("state"), s.strs("allowed_actions"), me)
    val run = rememberRunner()
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    ConfirmDialog(confirm) { confirm = null }
    if (keys.isEmpty()) return
    val name = s.s("name")
    val online = LocalOnline.current
    fun post(act: String, msg: String) = run.run(msg) { api().post(Logic.serverPath(name, "/$act")); reload() }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        for (k in keys) when (k) {
            "start" -> Btn("起動", kind = Kind.PRIMARY, enabled = online) { post("start", "起動します") }
            "restart" -> Btn("再起動", enabled = online) { post("restart", "再起動します") }
            "stop" -> Btn("停止", kind = Kind.DANGER, enabled = online) { post("stop", "停止します") }
            "starting" -> Btn("起動中…", enabled = false) {}
            "stopping" -> Btn("停止中…", enabled = false) {}
            "kill" -> {
                Box(Modifier.weight(1f))
                SmallBtn("強制終了…", danger = true, enabled = online) {
                    confirm = Confirm("強制終了", "「$name」を強制終了します。保存されていない変更は失われます。", "強制終了する", true) {
                        run.run("強制終了しました") { api().post(Logic.serverPath(name, "/kill"), jsonOf("confirm" to true)); reload() }
                    }
                }
            }
        }
    }
}

/** 統合版公式: 新しいバージョンのお知らせ(タブの上)。 */
@Composable
private fun UpdateCard(s: JsonObject, tick: Int) {
    val name = s.s("name")
    var u by remember(name) { mutableStateOf<JsonObject?>(null) }
    suspend fun load() { u = try { api().get(sp(name) + "/bds-update").obj() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null } }
    LaunchedEffect(name, s.s("state"), tick) { load() } // アップデートの間は止まって動き直す
    val run = rememberRunner()
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    ConfirmDialog(confirm) { confirm = null }
    val x = u ?: return
    if (!x.bool("available") || (name + "\n" + x.s("latest")) in updSkip) return
    val online = LocalOnline.current
    Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        Card {
            Title("新しいバージョンがあります: ${x.s("latest")}(今は ${x.s("current")})")
            Muted("統合版は、クライアントとサーバーのバージョンが違うと入れません。スマホ・Switch などが自動で更新されたら、サーバーも合わせてください。", size = 13)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("あとで") { updSkip.add(name + "\n" + x.s("latest")) }
                if (can("admin")) Btn(if (x.bool("updating")) "アップデートしています…" else "アップデートする", kind = Kind.PRIMARY, enabled = online && !x.bool("updating")) {
                    val n = x.int("online") ?: 0
                    val q = if (n > 0) "$n 人が遊んでいます。止めて ${x.s("latest")} にアップデートしてもいいですか?"
                    else "${x.s("latest")} にアップデートします。先にバックアップを作り、" + if (x.bool("running")) "サーバーを止めて入れ替えてから、起動し直します。" else "入れ替えます。"
                    confirm = Confirm("アップデート", q, "アップデートする", false) {
                        run.run("アップデートしています…") { api().post(sp(name) + "/bds-update", jsonOf("force" to (n > 0))); load() }
                    }
                }
            }
        }
    }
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
