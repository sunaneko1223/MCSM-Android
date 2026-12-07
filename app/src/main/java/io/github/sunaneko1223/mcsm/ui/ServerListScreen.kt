package io.github.sunaneko1223.mcsm.ui

import androidx.compose.foundation.background
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sunaneko1223.mcsm.McsmApp
import io.github.sunaneko1223.mcsm.data.arr
import io.github.sunaneko1223.mcsm.data.dbl
import io.github.sunaneko1223.mcsm.data.enc
import io.github.sunaneko1223.mcsm.data.fmtMb
import io.github.sunaneko1223.mcsm.data.int
import io.github.sunaneko1223.mcsm.data.o
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.data.str
import io.github.sunaneko1223.mcsm.data.strs
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject

val ROLE_RANK = mapOf("viewer" to 0, "operator" to 1, "admin" to 2)

/** 今のアカウントが need 以上の役割か。 */
fun can(need: String): Boolean {
    val role = McsmApp.instance.session.pc.value?.role ?: "viewer"
    return (ROLE_RANK[role] ?: 0) >= (ROLE_RANK[need] ?: 2)
}

fun typeLabel(s: JsonObject): String {
    val info = s.o("info")
    val key = info.str("type") ?: s.o("kind").s("key")
    val name = TYPES.firstOrNull { it.key == key }?.label ?: key
    val v = info.str("version")
    return if (v != null && v != "latest") "$name $v" else name
}

@Composable
fun Header(title: String, sub: String = "", back: (() -> Unit)? = null, right: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().background(C.panel).padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (back != null) {
            androidx.compose.material3.IconButton(back) {
                androidx.compose.material3.Icon(
                    androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, "戻る", tint = C.text,
                )
            }
        } else {
            Box(Modifier.size(26.dp).background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(C.accent, C.blue)), RoundedCornerShape(6.dp)))
        }
        Text(title, color = C.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Box(Modifier.weight(1f))
        if (sub.isNotEmpty()) Muted(sub)
        right()
    }
}

/** 状態が変わったら一覧を読み直す。 */
@Composable
fun rememberServers(): Pair<List<JsonObject>?, () -> Unit> {
    val session = McsmApp.instance.session
    var list by remember { mutableStateOf<List<JsonObject>?>(null) }
    var tick by remember { mutableStateOf(0) }
    val toast = LocalToast.current
    LaunchedEffect(tick) {
        try {
            list = session.api!!.get("/servers").arr().map { it.obj() }
        } catch (e: Exception) {
            if (list == null) list = emptyList()
            toast(e.message ?: "読み込めませんでした")
        }
    }
    LaunchedEffect(Unit) {
        session.events.collect { e ->
            when (e.s("type")) {
                "state", "players", "servers" -> { delay(300); tick++ }
            }
        }
    }
    return list to { tick++ }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ServerListScreen() {
    val nav = LocalNav.current
    val run = rememberRunner()
    val (list, reload) = rememberServers()
    var q by remember { mutableStateOf("") }
    val pc by McsmApp.instance.session.pc.collectAsState()
    val connected by McsmApp.instance.session.connected.collectAsState()
    Column(Modifier.fillMaxSize()) {
        Header("サーバー一覧", sub = (pc?.name ?: "") + if (connected) "" else "(つないでいます…)")
        Row(Modifier.padding(14.dp, 12.dp, 14.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Field(q, { q = it }, "検索", Modifier.weight(1f))
            if (can("admin")) Btn("+ 作成", kind = Kind.PRIMARY) { nav.go(Route.Create) }
        }
        PullToRefreshBox(isRefreshing = list == null, onRefresh = reload, modifier = Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val shown = (list ?: emptyList()).filter { q.isBlank() || it.s("name").contains(q, true) || typeLabel(it).contains(q, true) }
                if (list != null && shown.isEmpty()) {
                    item { Empty(if (can("admin")) "サーバーがありません。「+ 作成」から作れます。" else "見られるサーバーがありません。PC の管理者に頼んでください。") }
                }
                items(shown, key = { it.s("name") }) { s -> ServerCard(s, onOpen = { nav.go(Route.Server(s.s("name"))) }, run = run, reload = reload) }
                item { Box(Modifier.padding(8.dp)) }
            }
        }
    }
}

@Composable
private fun ServerCard(s: JsonObject, onOpen: () -> Unit, run: Runner, reload: () -> Unit) {
    val name = s.s("name")
    val state = s.s("state")
    val be = s.o("kind").s("edition") == "be"
    val acts = s.strs("allowed_actions")
    val online = s["online"].arr().size
    val meta = buildList {
        add(typeLabel(s))
        add("$online/${s.int("max_players") ?: "-"}人")
        s.dbl("mem_mb")?.let { add(fmtMb(it) + (s.dbl("xmx_mb")?.let { x -> "/" + fmtMb(x) } ?: "")) }
    }.joinToString(" ・ ")
    Card(onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(44.dp).background(if (be) Color(0xFF1F3D47) else Color(0xFF2C3A52), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) { Text(typeLabel(s).take(1).uppercase(), color = C.text, fontWeight = FontWeight.ExtraBold) }
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, color = C.text, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
                    StatePill(state, s.str("state_label"))
                }
                Muted(meta, maxLinesOne = true)
            }
            if (can("operator")) {
                when {
                    "start" in acts -> Btn("起動", kind = Kind.PRIMARY) { run.run("起動します") { McsmApp.instance.session.api!!.post("/servers/${enc(name)}/start"); reload() } }
                    "stop" in acts -> Btn("停止") { run.run("停止します") { McsmApp.instance.session.api!!.post("/servers/${enc(name)}/stop"); reload() } }
                }
            }
        }
    }
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier, maxLinesOne: Boolean) {
    Text(text, modifier, color = C.muted, fontSize = 12.sp, maxLines = if (maxLinesOne) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
}
