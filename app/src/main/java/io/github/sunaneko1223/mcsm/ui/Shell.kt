package io.github.sunaneko1223.mcsm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.sunaneko1223.mcsm.McsmApp
import io.github.sunaneko1223.mcsm.data.arr
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.ui.logic.JobItem
import io.github.sunaneko1223.mcsm.ui.logic.JobsState
import io.github.sunaneko1223.mcsm.ui.logic.Logic
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject

/** PC につながっているか。false の間、書く操作のボタンは押せない(Web版の needs-online)。 */
val LocalOnline = compositionLocalOf { true }
val LocalJobs = staticCompositionLocalOf<JobsState> { error("no jobs") }
/** いまある(最初に出たものが先頭の)サーバー名。「ダッシュボード」の行き先と、作り直しの判断に使う。 */
val LocalServerNames = compositionLocalOf { emptySet<String>() }

private const val JOBS_EVERY_MS = 2000L
private const val OFFLINE_GRACE_MS = 1500L // 起動直後・つなぎ直しの一瞬は帯を出さない

/** 知らせの受け口。AppRoot が受けた知らせを、いまの画面の 1 か所にだけ渡す。 */
class EventSink { var handler: ((JsonObject) -> Unit)? = null }
val LocalEventSink = staticCompositionLocalOf { EventSink() }

/** いまの画面で知らせを受ける(画面を出している間だけ登録)。 */
@Composable
fun OnEvent(handler: (JsonObject) -> Unit) {
    val sink = LocalEventSink.current
    val h by rememberUpdatedState(handler)
    DisposableEffect(sink) {
        val f: (JsonObject) -> Unit = { h(it) }
        sink.handler = f
        onDispose { if (sink.handler === f) sink.handler = null }
    }
}

/** 下のメニューを出す画面。 */
private fun hasMenu(r: Route) = r is Route.Dash || r is Route.List || r is Route.Server || r is Route.Account || r is Route.Remote || r is Route.AppSettings

fun Route.inShell() = hasMenu(this) || this is Route.Create || this is Route.Notify || this is Route.Java

/** 「ダッシュボード」: 最後に開いたサーバー、なければ最初のサーバー、0 台なら一覧。 */
fun Nav.openDash(names: Set<String>) {
    val last = McsmApp.instance.store.lastServer?.takeIf { names.isEmpty() || it in names }
    val target = last ?: names.firstOrNull()
    replace(Route.List)
    if (target != null) go(Route.Server(target))
}

@Composable
fun Shell(route: Route, content: @Composable () -> Unit) {
    val session = McsmApp.instance.session
    val pc by session.pc.collectAsState()
    val connected by session.connected.collectAsState()
    val online by produceState(true, connected) {
        if (connected) value = true else { delay(OFFLINE_GRACE_MS); value = false }
    }
    var sheet by remember { mutableStateOf(false) }
    val jobs = LocalJobs.current

    // 作業の帯: 画面が見えていて、つながっているときだけ PC の /jobs を 2 秒ごとに見る
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifeState by lifecycle.currentStateFlow.collectAsState()
    val visible = lifeState.isAtLeast(Lifecycle.State.STARTED)
    LaunchedEffect(online, visible, pc?.id) {
        while (online && visible) {
            try {
                val id = pc?.id
                jobs.mergeRemote(id, session.api!!.get("/jobs").obj().get("jobs").arr().map { it.obj() })
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) { /* つながらない間は、前の表示のまま */ }
            delay(JOBS_EVERY_MS)
        }
    }

    CompositionLocalProvider(LocalOnline provides online) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().background(C.panel).clickable { sheet = true }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("🖥 ${pc?.name ?: "PC"} ▾", color = C.text, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1)
            }
            if (!online) Text(
                "PC につながっていません", color = Color.White, fontSize = 13.sp,
                modifier = Modifier.fillMaxWidth().background(C.danger.copy(alpha = 0.85f)).padding(horizontal = 14.dp, vertical = 6.dp),
            )
            JobsBand(jobs)
            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
            if (hasMenu(route)) BottomMenu(route)
        }
        if (sheet) PcSwitchSheet { sheet = false }
    }
}

@Composable
private fun JobsBand(jobs: JobsState) {
    val items by jobs.items.collectAsState()
    var open by remember { mutableStateOf(false) }
    if (items.isEmpty()) return
    val running = items.count { it.state == "running" }
    val first = items.first()
    Row(
        Modifier.fillMaxWidth().background(C.card).clickable { open = true }.padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            jobLine(first) + if (items.size > 1) "(ほか ${items.size - 1} 件)" else "",
            color = C.text, fontSize = 13.sp, maxLines = 1, modifier = Modifier.weight(1f),
        )
        if (running == 0) TextButton({ jobs.dismissFinished() }) { Text("閉じる", color = C.muted) }
        else if (first.local && first.state == "running") TextButton({ jobs.cancel(first.id) }) { Text("やめる", color = C.danger) }
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false }, containerColor = C.panel,
        title = { Text("作業", color = C.text) },
        text = {
            Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                items.forEach { j ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(jobLine(j), color = C.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        if (j.local && j.state == "running") TextButton({ jobs.cancel(j.id) }) { Text("やめる", color = C.danger) }
                    }
                    if (j.state == "running") androidx.compose.material3.LinearProgressIndicator(
                        progress = { (j.percent ?: 0) / 100f }, color = C.accent, trackColor = C.line,
                        modifier = Modifier.fillMaxWidth().height(4.dp),
                    )
                }
                if (items.any { !it.local }) Muted("PC の作業は、アプリを閉じても PC では続きます")
            }
        },
        confirmButton = { TextButton({ open = false }) { Text("閉じる") } },
        dismissButton = if (running < items.size) ({ TextButton({ jobs.dismissFinished() }) { Text("終わったものを消す") } }) else null,
    )
}

private fun jobLine(j: JobItem) = j.label + (j.percent?.takeIf { j.state == "running" }?.let { " $it%" } ?: "")

@Composable
private fun BottomMenu(route: Route) {
    val nav = LocalNav.current
    val pc by McsmApp.instance.session.pc.collectAsState()
    val names = LocalServerNames.current
    val me = pc?.let { Logic.Me(it.account, it.role, it.owner, emptyList()) }
    val sel = when (route) {
        is Route.Dash, is Route.Server -> 0
        is Route.List -> 1
        is Route.Account -> 2
        is Route.Remote -> 3
        else -> 4
    }
    class Item(val i: Int, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val go: () -> Unit)
    val items = listOfNotNull(
        Item(0, "ダッシュボード", Icons.Filled.Home) { nav.openDash(names) },
        Item(1, "サーバー一覧", Icons.AutoMirrored.Filled.List) { nav.replace(Route.List) },
        Item(2, "アカウント", Icons.Filled.Person) { nav.replace(Route.Account) },
        if (Logic.can(me, "owner")) Item(3, "API & Remote", Icons.Filled.Share) { nav.replace(Route.Remote) } else null,
        Item(4, "アプリ設定", Icons.Filled.Settings) { nav.replace(Route.AppSettings) },
    )
    NavigationBar(containerColor = C.panel) {
        for (it in items) {
            NavigationBarItem(
                selected = sel == it.i, onClick = it.go,
                icon = { Icon(it.icon, contentDescription = null) },
                label = { Text(it.label, fontSize = 11.sp, maxLines = 1) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = C.accent, selectedTextColor = C.accent, indicatorColor = C.card,
                    unselectedIconColor = C.muted, unselectedTextColor = C.muted,
                ),
            )
        }
    }
}

/** 「アカウント」: 作り直すまでの仮の画面(今のアカウントだけ)。 */
@Composable
fun AccountScreen() {
    val pc by McsmApp.instance.session.pc.collectAsState()
    Column(Modifier.fillMaxSize()) {
        Header("アカウント")
        TabScroll {
            Card {
                Title(pc?.account?.ifEmpty { "-" } ?: "-")
                Muted(mapOf("admin" to "管理者", "operator" to "オペレーター", "viewer" to "見るだけ")[pc?.role] ?: "")
            }
        }
    }
}
