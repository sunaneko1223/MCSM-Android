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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import io.github.sunaneko1223.mcsm.data.ApiException
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.jsonOf
import io.github.sunaneko1223.mcsm.ui.logic.Logic
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

val ROLE_RANK = mapOf("viewer" to 0, "operator" to 1, "admin" to 2)

/** 今のアカウントが need 以上の役割か。 */
fun can(need: String): Boolean {
    val role = McsmApp.instance.session.pc.value?.role ?: "viewer"
    return (ROLE_RANK[role] ?: 0) >= (ROLE_RANK[need] ?: 2)
}

fun typeLabel(s: JsonObject): String {
    val info = s.o("info")
    val key = info.str("type") ?: s.o("kind").s("key")
    val name = Logic.kindLabel(key ?: "")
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

/** 名前の順に並べた一覧(Web版は localeCompare)。 */
private fun sortedByName(l: List<JsonObject>) = l.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.s("name") })

private fun JsonObject.with(k: String, v: JsonElement) = JsonObject(this + (k to v))

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ServerListScreen() {
    val nav = LocalNav.current
    val run = rememberRunner()
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val api = McsmApp.instance.session.api!!
    val pc by McsmApp.instance.session.pc.collectAsState()
    val me = pc?.let { Logic.Me(it.account, it.role, it.owner, emptyList()) }
    var list by remember { mutableStateOf<List<JsonObject>?>(null) }
    var tick by remember { mutableStateOf(0) }
    var delTarget by remember { mutableStateOf<JsonObject?>(null) }
    var noTrash by remember { mutableStateOf<JsonObject?>(null) }
    val reload: () -> Unit = { tick++ }
    LaunchedEffect(tick) {
        try {
            list = sortedByName(api.get("/servers").arr().map { it.obj() })
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (list == null) list = emptyList()
            toast(e.message ?: "読み込めませんでした")
        }
    }
    // 状態や人数の知らせは、その行だけ書き換える(スクロールを保つ)
    val oneJobs = remember { HashMap<String, kotlinx.coroutines.Job>() }
    fun patch(name: String, f: (JsonObject) -> JsonObject) {
        list = list?.map { if (it.s("name") == name) f(it) else it }
    }
    OnEvent { e ->
        val n = e.s("server")
        when (e.s("type")) {
            "servers", "resync" -> reload()
            "players" -> patch(n) { it.with("online", e["online"] ?: JsonArray(emptyList())) }
            "state" -> {
                patch(n) { it.with("state", JsonPrimitive(e.s("new"))) }
                oneJobs[n]?.cancel() // 状態の言葉などは、少し待ってその 1 台だけ読み直す
                oneJobs[n] = scope.launch {
                    delay(300)
                    try { val fresh = api.get(Logic.serverPath(n)).obj(); patch(n) { fresh } } catch (ex: kotlinx.coroutines.CancellationException) { throw ex } catch (_: Exception) { }
                }
            }
        }
    }
    val online = LocalOnline.current
    Column(Modifier.fillMaxSize()) {
        Header("サーバー一覧", sub = Logic.listSummary(list ?: emptyList())) {
            if (Logic.can(me, "admin")) Btn("+ サーバーを作成", kind = Kind.PRIMARY) { nav.go(Route.Create) }
        }
        PullToRefreshBox(isRefreshing = list == null, onRefresh = reload, modifier = Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val shown = list ?: emptyList()
                if (list != null && shown.isEmpty()) {
                    item { Empty(if (Logic.can(me, "admin")) "まだサーバーがありません。「+ サーバーを作成」から作ってください。" else "まだサーバーがありません。") }
                }
                items(shown, key = { it.s("name") }) { s ->
                    ServerRow(s, me, online, onOpen = { nav.go(Route.Server(s.s("name"))) }, onDelete = { delTarget = s }) { act ->
                        run.run(if (act == "start") "起動します" else "停止します") { api.post(Logic.serverPath(s.s("name"), "/$act")) }
                    }
                }
                item { Box(Modifier.padding(8.dp)) }
            }
        }
    }
    delTarget?.let { s ->
        DeleteServerDialog(s, onDismiss = { delTarget = null }) { typed ->
            delTarget = null
            deleteServer(s, typed, false, run, api, toast, onNoTrash = { noTrash = s }, reload)
        }
    }
    noTrash?.let { s ->
        ConfirmDialog(
            Confirm("ごみ箱に移せません", "この場所ではごみ箱が使えませんでした。完全に削除すると元に戻せません。完全に削除しますか?", "完全に削除する", danger = true) {
                deleteServer(s, s.s("name"), true, run, api, toast, onNoTrash = {}, reload)
            },
        ) { noTrash = null }
    }
}

private fun deleteServer(
    s: JsonObject, typed: String, permanent: Boolean, run: Runner, api: io.github.sunaneko1223.mcsm.data.Api,
    toast: (String) -> Unit, onNoTrash: () -> Unit, reload: () -> Unit,
) {
    val name = s.s("name")
    run.run(onError = { e -> if ((e as? ApiException)?.code == "no_trash") onNoTrash() else toast(e.message ?: "削除できませんでした") }) {
        val body = if (permanent) jsonOf("confirm_name" to typed, "permanent" to true) else jsonOf("confirm_name" to typed)
        val d = api.post(Logic.serverPath(name, "/delete"), body).obj()
        if (McsmApp.instance.store.lastServer == name) McsmApp.instance.store.lastServer = null
        toast(if (d.bool("trashed")) "ごみ箱に移しました" else "削除しました")
        reload() // servers の知らせを待たずに、一覧を取り直す
    }
}

/** Windows 版の「サーバーを削除」と同じ確認: サーバーの名前を打つ。 */
@Composable
private fun DeleteServerDialog(s: JsonObject, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    val name = s.s("name")
    var typed by remember(name) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("サーバーを削除") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("「$name」をフォルダごと削除します。", color = C.text)
                Muted("フォルダ: ${s.s("dir")}")
                Text("ワールドも含めて消えます。フォルダはごみ箱に移すので、間違えたときは元に戻せます。", color = C.text)
                Field(typed, { typed = it }, "確認のため、サーバーの名前を入れてください")
            }
        },
        confirmButton = { TextButton({ onOk(typed) }, enabled = typed == name) { Text("削除する", color = if (typed == name) C.danger else C.dim) } },
        dismissButton = { TextButton(onDismiss) { Text("キャンセル", color = C.muted) } },
        containerColor = C.card,
    )
}

@Composable
private fun ServerRow(s: JsonObject, me: Logic.Me?, online: Boolean, onOpen: () -> Unit, onDelete: () -> Unit, onAct: (String) -> Unit) {
    val dot = if (s.bool("missing")) C.danger else stateStyle(s.s("state")).second
    val buttons = Logic.listButtons(s, me)
    Card(onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(12.dp).background(dot, CircleShape))
            Column(Modifier.weight(1f)) {
                Text(s.s("name"), color = C.text, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Muted(Logic.listMeta(s, Logic::kindLabel), maxLinesOne = true)
            }
            Muted(Logic.listState(s), size = 13)
        }
        if (buttons.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                for (b in buttons) when (b) {
                    "start" -> Btn("起動", kind = Kind.PRIMARY, enabled = online) { onAct("start") }
                    "stop" -> Btn("停止", enabled = online) { onAct("stop") }
                    "delete" -> Btn("削除", kind = Kind.DANGER, enabled = online, onClick = onDelete)
                }
            }
        }
    }
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier, maxLinesOne: Boolean) {
    Text(text, modifier, color = C.muted, fontSize = 12.sp, maxLines = if (maxLinesOne) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
}
