package io.github.sunaneko1223.mcsm.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.sunaneko1223.mcsm.McsmApp
import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.arr
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.dbl
import io.github.sunaneko1223.mcsm.data.enc
import io.github.sunaneko1223.mcsm.data.fmtBytes
import io.github.sunaneko1223.mcsm.data.fmtTime
import io.github.sunaneko1223.mcsm.data.int
import io.github.sunaneko1223.mcsm.data.jsonOf
import io.github.sunaneko1223.mcsm.data.o
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.prim
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.data.str
import io.github.sunaneko1223.mcsm.data.strs
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject

/** 読み込み → 表示。reload で読み直し。server のお知らせ(types)が来たら自動で読み直す。 */
@Composable
fun <T> rememberLoad(key: Any, events: Set<String> = emptySet(), server: String? = null, load: suspend () -> T): Pair<T?, () -> Unit> {
    var data by remember(key) { mutableStateOf<T?>(null) }
    var tick by remember(key) { mutableStateOf(0) }
    val toast = LocalToast.current
    LaunchedEffect(key, tick) {
        try {
            data = load()
        } catch (e: Exception) {
            toast(e.message ?: "読み込めませんでした")
        }
    }
    if (events.isNotEmpty()) {
        LaunchedEffect(key) {
            McsmApp.instance.session.events.collect { e ->
                if (e.s("type") in events && (server == null || e.s("server") == server)) { delay(300); tick++ }
            }
        }
    }
    return data to { tick++ }
}

@Composable
fun Loading() = Empty("読み込み中…")

// ================= プレイヤー =================
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayersTab(s: JsonObject) {
    val name = s.s("name")
    val (d, reload) = rememberLoad(name, setOf("players", "state"), name) { api().get(sp(name) + "/players").obj() }
    val run = rememberRunner()
    var prompt by remember { mutableStateOf<Prompt?>(null) }
    PromptDialog(prompt) { prompt = null }
    val op = can("operator")
    fun act(action: String, target: String, reason: String = "") =
        run.run("しました") { api().post(sp(name) + "/players", jsonOf("action" to action, "target" to target, "reason" to reason)); reload() }
    TabBody {
        if (d == null) { Loading(); return@TabBody }
        val style = d.s("style")
        val bds = style == "bds"
        val online = d.strs("online")
        Card {
            Title("オンライン(${online.size})")
            if (online.isEmpty()) Muted(if (d.bool("running")) "だれもいません" else "サーバーが止まっています")
            online.forEach { n ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(n, color = C.text, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (op) {
                        SmallBtn("OP") { act("op", n) }
                        SmallBtn("キック") { prompt = Prompt("$n をキック", "理由(なくてもよい)", ok = "キック") { act("kick", n, it) } }
                        if (!bds) SmallBtn("BAN", danger = true) { prompt = Prompt("$n をBAN", "理由(なくてもよい)", ok = "BAN") { act("ban", n, it) } }
                    }
                }
            }
        }
        val ph = if (bds || style == "txt") "ゲーマータグ" else "プレイヤー名"
        PlayerSection("OP", d.a("ops").map { it.obj() }, "deop", "op", "OPにする", ph, op, ::act)
        PlayerSection(if (bds) "許可リスト(Allowlist)" else "ホワイトリスト", d.a("whitelist").map { it.obj() }, "whitelist_remove", "whitelist_add", "追加", ph, op, ::act)
        if (!bds) PlayerSection("BAN", d.a("bans").map { it.obj() }, "pardon", "ban", "BANする", ph, op, ::act)
        if (!bds && d.a("ipbans").isNotEmpty()) PlayerSection("IP の BAN", d.a("ipbans").map { it.obj() }, "pardon_ip", null, "", "", op, ::act)
    }
}

@Composable
private fun PlayerSection(
    title: String, items: List<JsonObject>, removeAct: String, addAct: String?, addLabel: String, ph: String, op: Boolean,
    act: (String, String, String) -> Unit,
) {
    var v by remember { mutableStateOf("") }
    Card {
        Title("$title(${items.size})")
        if (items.isEmpty()) Muted("いません")
        items.forEach { i ->
            val who = i.str("name") ?: i.s("ip")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(who, color = C.text)
                    i.str("reason")?.takeIf { it.isNotBlank() }?.let { Muted(it) }
                }
                if (op) SmallBtn("外す") { act(removeAct, who, "") }
            }
        }
        if (op && addAct != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(v, { v = it }, ph, Modifier.weight(1f))
                Btn(addLabel, enabled = v.isNotBlank()) { act(addAct, v.trim(), ""); v = "" }
            }
        }
    }
}

/** PC の仕事(取り込み・書き出し)が終わるまで待つ。 */
suspend fun waitJob(id: String, onProgress: (JsonObject) -> Unit = {}): JsonObject {
    while (true) {
        delay(800)
        val j = api().get("/jobs").obj().a("jobs").map { it.obj() }.firstOrNull { it.s("id") == id }
            ?: return kotlinx.serialization.json.buildJsonObject { put("state", kotlinx.serialization.json.JsonPrimitive("error")); put("message", kotlinx.serialization.json.JsonPrimitive("仕事が見つかりません")) }
        if (j.s("state") != "running") return j
        onProgress(j)
    }
}

// ================= ワールド =================
@Composable
fun WorldsTab(s: JsonObject) {
    val name = s.s("name")
    val (d, reload) = rememberLoad(name) { api().get(sp(name) + "/worlds").obj() }
    val run = rememberRunner()
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    ConfirmDialog(confirm) { confirm = null }
    val adm = can("admin")
    var newName by remember { mutableStateOf("") }
    var seed by remember { mutableStateOf("") }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    // ---- ダウンロード: 保存先を選ぶ → PC で zip に書き出す → 受け取る ----
    var dlWorld by remember { mutableStateOf<String?>(null) }
    var dlText by remember { mutableStateOf("") }
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        val world = dlWorld
        if (uri == null || world == null) { dlWorld = null; return@rememberLauncherForActivityResult }
        run.run("保存しました", onError = { e -> dlWorld = null; toast(e.message ?: "保存できませんでした") }) {
            dlText = "書き出しの準備…"
            val r = api().exportWorld(name, world).obj()
            val job = waitJob(r.o("job")?.s("id") ?: "") { j -> j.int("percent")?.let { dlText = "書き出し中… $it%" } }
            if (job.s("state") != "done") throw Exception(job.str("message") ?: "書き出せませんでした")
            ctx.contentResolver.openOutputStream(uri)?.use { out ->
                api().download(r.s("download"), out) { done, total -> dlText = if (total > 0) "受け取り中… ${done * 100 / total}%" else "受け取り中… ${fmtBytes(done.toDouble())}" }
            } ?: throw Exception("保存先を開けませんでした")
            dlWorld = null
        }
    }
    // ---- アップロード ----
    var upUri by remember { mutableStateOf<Uri?>(null) }
    var upFile by remember { mutableStateOf("") }
    var upSize by remember { mutableStateOf(0L) }
    var upName by remember { mutableStateOf("") }
    val stopped = s.s("state") in setOf("STOPPED", "CRASHED")
    var upNow by remember(stopped) { mutableStateOf(stopped) }
    var upText by remember { mutableStateOf<String?>(null) }
    var upPct by remember { mutableStateOf(0f) }
    var upJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        var fname = "world.zip"
        var size = -1L
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val j = c.getColumnIndex(OpenableColumns.SIZE)
            if (c.moveToFirst()) {
                if (i >= 0) fname = c.getString(i)
                if (j >= 0 && !c.isNull(j)) size = c.getLong(j)
            }
        }
        if (!Regex("(?i).+\\.(zip|mcworld)$").matches(fname)) { toast("zip か .mcworld のファイルを選んでください"); return@rememberLauncherForActivityResult }
        if (size > 2L * 1024 * 1024 * 1024) { toast("ファイルが大きすぎます(2GBまで)"); return@rememberLauncherForActivityResult }
        upUri = uri; upFile = fname; upSize = size
        if (upName.isBlank()) upName = fname.replace(Regex("(?i)\\.(zip|mcworld)$"), "").replace(Regex("[\\\\/:*?\"<>|]"), "_")
    }
    fun startUpload() {
        val uri = upUri ?: return
        upText = "$upFile を送っています"; upPct = 0f
        upJob = scope.launch {
            try {
                val r = api().uploadWorld(name, upFile, upName.trim(), upNow, upSize, { ctx.contentResolver.openInputStream(uri) ?: throw java.io.IOException("ファイルを開けません") }) { done, total ->
                    if (total > 0) { upPct = done.toFloat() / total; upText = "送っています ${fmtBytes(done.toDouble())} / ${fmtBytes(total.toDouble())}" }
                }.obj()
                upText = "PC で取り込んでいます"; upPct = 0f
                val job = waitJob(r.o("job")?.s("id") ?: "") { j -> j.int("percent")?.let { upPct = it / 100f } }
                if (job.s("state") == "done") {
                    toast(if (upNow) "取り込んで、使うワールドにしました" else "取り込みました")
                    upUri = null; upFile = ""; upName = ""
                    reload()
                } else toast(job.str("message") ?: "取り込めませんでした")
            } catch (e: kotlinx.coroutines.CancellationException) {
                toast("やめました")
            } catch (e: Exception) {
                toast(e.message ?: "送れませんでした")
            } finally {
                upText = null; upJob = null
            }
        }
    }
    TabBody {
        if (d == null) { Loading(); return@TabBody }
        Card {
            Title("ワールド")
            d.a("worlds").map { it.obj() }.forEach { w ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(w.s("name"), color = C.text, fontWeight = FontWeight.Bold)
                            if (w.bool("active")) Pill("使用中", C.accent, androidx.compose.ui.graphics.Color(0xFF123A2C))
                        }
                        Muted(if (w.bool("exists")) "${fmtBytes(w.dbl("size"))} ・ ${fmtTime(w.dbl("mtime"))}" else "まだ作られていません(次の起動で作られます)")
                    }
                    if (adm && w.bool("exists")) {
                        SmallBtn("↓", enabled = dlWorld == null) { dlWorld = w.s("name"); saveAs.launch(w.s("name") + ".zip") }
                    }
                    if (adm && !w.bool("active")) {
                        SmallBtn("使う") { run.run("次の起動からこのワールドを使います") { api().post(sp(name) + "/worlds/active", jsonOf("world" to w.s("name"))); reload() } }
                        SmallBtn("削除", danger = true) {
                            confirm = Confirm("ワールドを削除", "「${w.s("name")}」を削除します(ごみ箱へ)。", "削除", true) {
                                run.run("削除しました") { api().post(sp(name) + "/worlds/delete", jsonOf("world" to w.s("name"))); reload() }
                            }
                        }
                    }
                }
            }
        }
        if (dlWorld != null && dlText.isNotEmpty()) Card { Muted("${dlWorld}: $dlText", size = 13) }
        if (adm) {
            Card {
                Title("ワールドをアップロード")
                Btn(if (upFile.isEmpty()) "ファイルを選ぶ(zip / .mcworld ・ 2GB まで)" else "$upFile(${fmtBytes(upSize.toDouble())})", Modifier.fillMaxWidth(), enabled = upText == null) { pick.launch("*/*") }
                Field(upName, { upName = it }, "ワールドの名前", enabled = upText == null)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Toggle(upNow, enabled = stopped && upText == null) { upNow = it }
                    Text("上げたらすぐ使う(停止中のみ)", color = if (stopped) C.text else C.muted)
                }
                val t = upText
                if (t == null) {
                    Btn("アップロード", Modifier.fillMaxWidth(), kind = Kind.PRIMARY, enabled = upUri != null && upName.isNotBlank()) { startUpload() }
                } else {
                    Muted(t, size = 13)
                    LinearProgressIndicator(progress = { upPct }, modifier = Modifier.fillMaxWidth(), color = C.accent, trackColor = C.line)
                    Muted("送っている間はアプリを開いたままにしてください", size = 11)
                    if (t.startsWith("$upFile を") || t.startsWith("送って")) SmallBtn("やめる") { upJob?.cancel() }
                }
            }
            Card {
                Title("新しいワールド")
                Muted("今のワールドは残ります。次の起動で作られます。")
                Field(newName, { newName = it }, "新しいワールドの名前")
                Field(seed, { seed = it }, "シード(なくてもよい)")
                Btn("作る", kind = Kind.PRIMARY, enabled = newName.isNotBlank()) {
                    run.run("新しいワールドにしました") { api().post(sp(name) + "/worlds/new", jsonOf("world" to newName.trim(), "seed" to seed)); newName = ""; seed = ""; reload() }
                }
            }
            Card {
                Title("ワールドを作り直す")
                Muted("今のワールドを消して、同じ名前で作り直します(バックアップを取ってから)。")
                Btn("作り直す", kind = Kind.DANGER, enabled = s.s("state") != "RUNNING") {
                    confirm = Confirm("ワールドを作り直す", "「${d.s("active")}」を消して作り直します。元に戻せるのはバックアップからだけです。", "作り直す", true) {
                        run.run("作り直しました") { api().post(sp(name) + "/worlds/reset", jsonOf("world" to d.s("active"), "confirm_name" to name)); reload() }
                    }
                }
                if (s.s("state") == "RUNNING") Muted("サーバーを止めてから使えます")
            }
        }
    }
}

// ================= バックアップ =================
@Composable
fun BackupsTab(s: JsonObject) {
    val name = s.s("name")
    val (d, reload) = rememberLoad(name, setOf("job")) { api().get(sp(name) + "/backups").obj() }
    val run = rememberRunner()
    var note by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    var prompt by remember { mutableStateOf<Prompt?>(null) }
    ConfirmDialog(confirm) { confirm = null }
    PromptDialog(prompt) { prompt = null }
    TabBody {
        if (can("operator")) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(note, { note = it }, "メモ(なくてもよい)", Modifier.weight(1f))
                Btn("今すぐ", kind = Kind.PRIMARY) { run.run("バックアップを始めました") { api().post(sp(name) + "/backups", jsonOf("note" to note)); note = "" } }
            }
        }
        if (d == null) { Loading(); return@TabBody }
        val list = d.a("backups").map { it.obj() }
        Card {
            Title("バックアップ(${list.size})")
            if (list.isEmpty()) Muted("まだありません")
            list.forEach { b ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(fmtTime(b.dbl("created_at")), color = C.text, fontWeight = FontWeight.Bold)
                    Muted("${if (b.s("kind") == "auto") "自動" else "手動"} ・ ${fmtBytes(b.dbl("size"))}" + (b.str("note")?.takeIf { it.isNotBlank() }?.let { " ・ $it" } ?: ""))
                    if (can("admin")) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SmallBtn("復元") {
                                prompt = Prompt("このバックアップに戻す", "確認のため、サーバー名「$name」を入力", ok = "復元") { v ->
                                    run.run("復元を始めました") { api().post(sp(name) + "/backups/restore", jsonOf("backup_id" to b.s("id"), "confirm_name" to v)) }
                                }
                            }
                            SmallBtn("メモ") {
                                prompt = Prompt("メモ", "メモ", b.s("note")) { v -> run.run { api().post(sp(name) + "/backups/${enc(b.s("id"))}/note", jsonOf("note" to v)); reload() } }
                            }
                            SmallBtn("削除", danger = true) {
                                confirm = Confirm("バックアップを削除", "このバックアップを削除します(ごみ箱へ)。", "削除", true) {
                                    run.run("削除しました") { api().post(sp(name) + "/backups/${enc(b.s("id"))}/delete", jsonOf("permanent" to false)); reload() }
                                }
                            }
                        }
                    }
                    Divider()
                }
            }
        }
    }
}

// ================= スケジュール =================
private val DAYS = "月火水木金土日".map { it.toString() }
private val KINDS = listOf("restart" to "再起動", "stop" to "停止", "start" to "起動", "command" to "コマンド")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SchedulesTab(s: JsonObject) {
    val name = s.s("name")
    val (d, reload) = rememberLoad(name, setOf("schedules"), name) { api().get(sp(name) + "/schedules").obj() }
    val run = rememberRunner()
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    ConfirmDialog(confirm) { confirm = null }
    val adm = can("admin")
    var kind by remember { mutableStateOf("restart") }
    var time by remember { mutableStateOf("04:00") }
    var days by remember { mutableStateOf((0..6).toSet()) }
    var cmd by remember { mutableStateOf("") }
    var notify by remember { mutableStateOf(5) }
    TabBody {
        if (d == null) { Loading(); return@TabBody }
        val tasks = d.a("tasks").map { it.obj() }
        Card {
            Title("スケジュール(${tasks.size})")
            if (tasks.isEmpty()) Muted("ありません")
            tasks.forEach { t ->
                val id = t.str("id") ?: t.int("id")?.toString() ?: ""
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("${t.s("when")}  ${t.s("kind_label")}", color = C.text, fontWeight = FontWeight.Bold)
                        Muted(t.s("summary") + (t.dbl("next_run")?.let { " ・ 次: ${fmtTime(it)}" } ?: ""))
                    }
                    if (adm) Toggle(t.bool("enabled")) { on -> run.run { api().put(sp(name) + "/schedules/$id", jsonOf("enabled" to on)); reload() } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (can("operator")) SmallBtn("今すぐ実行") { run.run("実行しました") { api().post(sp(name) + "/schedules/$id/run") } }
                    if (adm) SmallBtn("削除", danger = true) {
                        confirm = Confirm("スケジュールを削除", "このスケジュールを削除します。", "削除", true) { run.run("削除しました") { api().delete(sp(name) + "/schedules/$id"); reload() } }
                    }
                }
                Divider()
            }
        }
        if (adm) {
            Card {
                Title("スケジュールを追加")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    KINDS.forEach { (k, l) -> Chip(l, kind == k) { kind = k } }
                }
                Field(time, { time = it }, "時刻(例: 04:00)")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DAYS.forEachIndexed { i, l -> Chip(l, i in days) { days = if (i in days) days - i else days + i } }
                }
                if (kind == "command") Field(cmd, { cmd = it }, "コマンド(例: say おはよう)")
                if (kind == "stop" || kind == "restart") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0, 1, 5, 10, 30).forEach { n -> Chip(if (n == 0) "通知しない" else "${n}分前に通知", notify == n) { notify = n } }
                    }
                }
                Btn("追加", kind = Kind.PRIMARY, enabled = Regex("^\\d{1,2}:\\d{2}$").matches(time.trim()) && days.isNotEmpty()) {
                    run.run("追加しました") {
                        api().post(
                            sp(name) + "/schedules",
                            jsonOf("kind" to kind, "time" to time.trim(), "days" to days.sorted(), "command" to cmd, "notify_min" to notify),
                        )
                        reload()
                    }
                }
            }
        }
    }
}

/** 文字の一覧(JsonArray の中の文字)。 */
fun JsonObject.strList(k: String): List<String> = this[k].arr().mapNotNull { it.prim()?.content }

@Composable
fun KV(k: String, v: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Muted(k, Modifier.weight(0.4f))
        Text(v, color = C.text, modifier = Modifier.weight(0.6f))
    }
}

fun JsonObject.stateOf(): String = s("state")
fun JsonObject.oo(k: String) = o(k)
