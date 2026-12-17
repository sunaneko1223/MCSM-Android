package io.github.sunaneko1223.mcsm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.dbl
import io.github.sunaneko1223.mcsm.data.enc
import io.github.sunaneko1223.mcsm.data.jsonOf
import io.github.sunaneko1223.mcsm.data.o
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.plainMap
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.data.toJson
import io.github.sunaneko1223.mcsm.data.str
import io.github.sunaneko1223.mcsm.ui.logic.Logic
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.serialization.json.JsonObject

// 競合の画面に出す項目の名前(Web版と同じ)
private val BACKUP_LABELS = mapOf(
    "enabled" to "自動バックアップ", "mode" to "間隔", "hours" to "間隔(時間)", "time" to "時間", "days" to "曜日",
    "skip_stopped" to "止まっているときはやらない", "keep" to "自動バックアップを残す数", "max_days" to "古すぎるものを消す日数",
)
private val TASK_LABELS = mapOf(
    "enabled" to "有効", "kind" to "やること", "time" to "時間", "days" to "曜日", "command" to "内容",
    "notify_min" to "チャット通知", "only_empty" to "プレイヤーがいないときに実行",
)
private val DAYS = "月火水木金土日".map { it.toString() }
private val ALL_DAYS = (0..6).toList()
private val INTERVALS = listOf(1, 3, 6, 12).map { "interval:$it" to "${it}時間ごと" } + ("daily:0" to "毎日決まった時間")

private fun JsonObject.id() = this["id"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } ?: ""

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DaysPicker(days: Set<Int>, onChange: (Set<Int>) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        DAYS.forEachIndexed { i, l -> Chip(l, i in days) { onChange(if (i in days) days - i else days + i) } }
    }
}

// ================= バックアップ =================
@Composable
fun BackupsTab(s: JsonObject) {
    val name = s.s("name")
    val adm = can("admin")
    val op = can("operator")
    val online = LocalOnline.current
    val (d, reload) = rememberLoad(name) { api().get(sp(name) + "/backups").obj() }
    val ui = rememberSaveUi(BACKUP_LABELS)
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf<Map<String, Any?>?>(null) }
    val stopped = s.s("state") in setOf("STOPPED", "CRASHED")
    suspend fun post(path: String, b: JsonObject? = null) = api().post(sp(name) + "/$path", b)

    // 仕事を始めて、終わるまで見守る(作業の帯には PC の仕事が出る)
    fun job(text: String, start: suspend () -> JsonObject) = scope.go(toast) {
        try {
            val r = start()
            if (followJob(r.o("job").s("id"), toast)) toast(text + "が終わりました")
        } finally { reload() }
    }
    fun openSettings() = scope.go(toast) { settings = api().get(sp(name) + "/backup-settings").obj().plainMap() }
    fun saveSettings(b: Map<String, Any?>, edited: Map<String, Any?>) = scope.go(toast) {
        when (saveEdit(sp(name) + "/backup-settings", b, edited, false, ui)) {
            SaveResult.Saved -> toast("バックアップの設定を保存しました")
            SaveResult.Theirs -> openSettings() // 読み直して開き直す(自分の入力は捨てる)
            else -> {}
        }
    }
    fun create() = scope.go(toast) {
        val note = ui.text("今すぐバックアップ", "メモ(空でもOK)") ?: return@go
        job("バックアップ") { post("backups", jsonOf("note" to note)).obj() }
    }
    fun restore(b: JsonObject) = scope.go(toast) {
        if (!ui.confirm("バックアップから復元", "${Logic.fmtStamp(b.dbl("created_at"))} の状態に戻します。今の状態は「復元前」として自動でバックアップするので、あとから戻せます。復元しますか?", "復元する", true)) return@go
        job("復元") { post("backups/restore", jsonOf("backup_id" to b.s("id"), "confirm_name" to name)).obj() }
    }
    fun editNote(b: JsonObject) = scope.go(toast) {
        val note = ui.text("メモ", "メモ", b.s("note")) ?: return@go
        try { post("backups/${enc(b.s("id"))}/note", jsonOf("note" to note)) } finally { reload() }
    }
    fun del(b: JsonObject) = scope.go(toast) {
        if (!ui.confirm("バックアップを削除", "${Logic.fmtStamp(b.dbl("created_at"))} のバックアップを削除します(ごみ箱へ)。", "削除する", true)) return@go
        if (sendToTrash(ui, "ごみ箱に移せませんでした。完全に削除しますか?(元に戻せません)") { p -> post("backups/${enc(b.s("id"))}/delete", trashBody(p)) }) reload()
    }

    SaveHost(ui)
    settings?.let { b -> BackupSettingsDialog(b, { settings = null }) { edited -> settings = null; saveSettings(b, edited) } }
    TabScroll {
        if (op || adm) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (op) Btn("+ バックアップを作成", kind = Kind.PRIMARY, enabled = online) { create() }
            if (adm) Btn("設定", enabled = online) { openSettings() }
        }
        if (d == null) { Loading(); return@TabScroll }
        val list = d.a("backups").map { it.obj() }
        if (list.isEmpty()) Muted("まだバックアップはありません。", size = 13)
        list.forEach { b ->
            Card {
                Text(Logic.fmtStamp(b.dbl("created_at")), color = C.text, fontWeight = FontWeight.Bold)
                Muted(listOf(b.s("kind_label"), Logic.fmtSize(b.dbl("size")), Logic.fmtDuration(b.dbl("duration_s")), b.s("note")).filter { it.isNotEmpty() }.joinToString(" ・ "))
                if (adm) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallBtn("復元…", enabled = online && stopped) { restore(b) }
                    SmallBtn("メモを書く…", enabled = online) { editNote(b) }
                    SmallBtn("削除…", danger = true, enabled = online) { del(b) }
                }
                if (adm && !stopped) Muted("復元はサーバーを停止してから")
            }
        }
        Muted("ワールド・設定・プラグインを丸ごと保存します(server.jar やログは入れません)。" + if (s.s("state") == "RUNNING") "稼働中は保存を一時停止してから取ります。" else "")
    }
}

/** 自動バックアップの設定。間隔のときは、時間と曜日を触らない(Web版で直した点)。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BackupSettingsDialog(b: Map<String, Any?>, onClose: () -> Unit, onSave: (Map<String, Any?>) -> Unit) {
    val toast = LocalToast.current
    var enabled by remember { mutableStateOf(b["enabled"] == true) }
    var freq by remember { mutableStateOf(if (b["mode"] == "daily") "daily:0" else "interval:${(b["hours"] as? Number)?.toInt()?.takeIf { it != 0 } ?: 6}") }
    var time by remember { mutableStateOf((b["time"] as? String)?.ifEmpty { null } ?: "03:00") }
    var days by remember { mutableStateOf(((b["days"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt() } ?: ALL_DAYS).toSet()) }
    var skip by remember { mutableStateOf(b["skip_stopped"] != false) }
    var keep by remember { mutableStateOf(((b["keep"] as? Number)?.toInt() ?: 10).toString()) }
    var maxDays by remember { mutableStateOf(((b["max_days"] as? Number)?.toInt() ?: 0).toString()) }
    val daily = freq == "daily:0"
    AlertDialog(
        onDismissRequest = onClose, containerColor = C.card, title = { Text("バックアップの設定") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SetRow("自動バックアップ", "決めた間隔で、サーバーを止めずにバックアップを作ります。") { Toggle(enabled) { enabled = it } }
                Text("間隔", color = C.text, fontWeight = FontWeight.Bold)
                Muted("「毎日決まった時間」なら、時間と曜日も選べます。")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    INTERVALS.forEach { (v, l) -> Chip(l, freq == v) { freq = v } }
                }
                if (daily) {
                    Field(time, { time = it }, "時間(例: 03:00)")
                    Text("曜日", color = C.text, fontWeight = FontWeight.Bold)
                    DaysPicker(days) { days = it }
                }
                SetRow("止まっているときはやらない", "サーバーが止まっている間は、中身が変わらないので作りません。") { Toggle(skip) { skip = it } }
                Field(keep, { keep = it.filter(Char::isDigit) }, "自動バックアップを残す数(個)", number = true)
                Muted("こえたら古い順にごみ箱へ。手動で作ったものは消しません。")
                Field(maxDays, { maxDays = it.filter(Char::isDigit) }, "古すぎるものを消す(日・0 で決めない)", number = true)
                Muted("この日数より古い自動バックアップを消します。")
            }
        },
        confirmButton = {
            TextButton({
                val t = if (daily) Logic.normTime(time) else time
                when {
                    t == null -> toast("時間は 03:00 の形で入れてください")
                    daily && days.isEmpty() -> toast("曜日を1つ以上選んでください")
                    else -> onSave(Logic.backupEdited(b, enabled, freq, t, days.toList(), skip, keep, maxDays))
                }
            }) { Text("保存", color = C.accent) }
        },
        dismissButton = { TextButton(onClose) { Text("キャンセル", color = C.muted) } },
    )
}

// ================= スケジュール =================
private val KINDS = listOf("start" to "起動", "stop" to "停止", "restart" to "再起動", "command" to "コマンド")
private val NOTIFY = listOf(0 to "しない", 1 to "1分前から", 5 to "5分前から", 10 to "10分前から", 30 to "30分前から")
private val NEW_TASK = mapOf<String, Any?>("kind" to "restart", "time" to "05:00", "days" to ALL_DAYS, "notify_min" to 5, "only_empty" to false, "command" to "", "enabled" to true)

private class Editing(val task: Map<String, Any?>?)

@Composable
fun SchedulesTab(s: JsonObject) {
    val name = s.s("name")
    val adm = can("admin")
    val op = can("operator")
    val online = LocalOnline.current
    fun path(id: String = "") = sp(name) + "/schedules" + if (id.isEmpty()) "" else "/" + enc(id)
    val (d, reload) = rememberLoad(name) { api().get(path()).obj() }
    val ui = rememberSaveUi(TASK_LABELS)
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val events = LocalServerEvents.current
    var editing by remember { mutableStateOf<Editing?>(null) }
    LaunchedEffect(name) {
        events.filter { it.s("type") == "schedules" || it.s("type") == "resync" }.collectLatest { delay(300); reload() }
    }
    // 入れた値は、ダイアログの中で確かめてある。送って、競合なら Web版と同じ画面を出す
    fun save(task: Map<String, Any?>?, r: Map<String, Any?>) = scope.go(toast) {
        try {
            if (task != null) saveEdit(path(task["id"].toString()), task, r, false, ui, "PUT") else api().post(path(), toJson(r))
        } finally { reload() }
    }
    fun toggle(t: JsonObject, on: Boolean) = scope.go(toast) {
        val m = t.plainMap()
        try { saveEdit(path(t.id()), m, m + ("enabled" to on), false, ui, "PUT") } finally { reload() }
    }
    fun runNow(t: JsonObject) = scope.go(toast) {
        if (!ui.confirm("今すぐ実行", "「${t.s("kind_label")}」を今すぐ実行しますか?(チャット通知は待たずに実行します)", "実行する")) return@go
        try { toast(api().post(path(t.id()) + "/run").obj().str("message") ?: "実行しました") } finally { reload() }
    }
    fun del(t: JsonObject) = scope.go(toast) {
        if (!ui.confirm("削除", "このスケジュールを削除しますか?\n${t.s("kind_label")} ・ ${t.s("when")}", "削除する", true)) return@go
        try { api().delete(path(t.id())) } finally { reload() }
    }

    SaveHost(ui)
    editing?.let { e -> TaskEditDialog(e.task, { editing = null }) { r -> editing = null; save(e.task, r) } }
    TabScroll {
        Title("スケジュール")
        Muted("決めた時間に、起動・停止・再起動・コマンドを自動で行います。MCSMの画面を閉じていても動きます。")
        if (adm) Btn("+ スケジュールを追加", Modifier.fillMaxWidth(), Kind.PRIMARY, enabled = online) { editing = Editing(null) }
        if (d == null) { Loading(); return@TabScroll }
        val tasks = d.a("tasks").map { it.obj() }
        if (tasks.isEmpty()) Muted("まだスケジュールはありません。「+ スケジュールを追加」から作れます。", size = 13)
        tasks.forEach { t ->
            Card {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("${t.s("kind_label")}  ${t.s("when")}", color = C.text, fontWeight = FontWeight.Bold)
                        Muted(t.s("summary"))
                        Muted("次回: " + (if (t.bool("enabled")) Logic.fmtWhen(t.dbl("next_run"), System.currentTimeMillis()) else "(無効)") +
                            " ・ 前回: " + (t.dbl("last_run")?.takeIf { it > 0 }?.let { Logic.fmtWhen(it, System.currentTimeMillis()) + if (t.bool("last_ok")) " ✓" else " ✕" } ?: "—"))
                    }
                    Toggle(t.bool("enabled"), enabled = adm && online) { toggle(t, it) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (adm) SmallBtn("編集…", enabled = online) { editing = Editing(t.plainMap()) }
                    if (op) SmallBtn("今すぐ実行", enabled = online) { runNow(t) }
                    if (adm) SmallBtn("削除…", danger = true, enabled = online) { del(t) }
                }
            }
        }
    }
}

/** 予定を 1 つ編集する。保存を押すと、値を確かめて(だめなら理由を出して開いたまま)onSave。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskEditDialog(task: Map<String, Any?>?, onClose: () -> Unit, onSave: (Map<String, Any?>) -> Unit) {
    val t = task ?: NEW_TASK
    val toast = LocalToast.current
    var kind by remember { mutableStateOf(t["kind"] as? String ?: "restart") }
    var time by remember { mutableStateOf(t["time"] as? String ?: "05:00") }
    var days by remember { mutableStateOf(((t["days"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt() } ?: ALL_DAYS).toSet()) }
    var cmd by remember { mutableStateOf(t["command"] as? String ?: "") }
    var notify by remember { mutableStateOf((t["notify_min"] as? Number)?.toInt() ?: 0) }
    var only by remember { mutableStateOf(t["only_empty"] == true) }
    val soft = kind == "stop" || kind == "restart"
    AlertDialog(
        onDismissRequest = onClose, containerColor = C.card, title = { Text(if (task == null) "スケジュールを追加" else "スケジュールを編集") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("やること", color = C.text, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { KINDS.forEach { (k, l) -> Chip(l, kind == k) { kind = k } } }
                Field(time, { time = it }, "時間(例: 05:00)")
                Text("曜日", color = C.text, fontWeight = FontWeight.Bold)
                DaysPicker(days) { days = it }
                if (kind == "command") Field(cmd, { cmd = it }, "内容(送るコマンド・先頭の / はいりません)")
                if (soft) {
                    Title("オプション")
                    Text("チャット通知", color = C.text, fontWeight = FontWeight.Bold)
                    Muted("${KINDS.first { it.first == kind }.second}する前に、チャットで知らせます(例: 5分前・1分前・10秒前)。")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { NOTIFY.forEach { (n, l) -> Chip(l, notify == n) { notify = n } } }
                    SetRow("プレイヤーがいないときに実行", "誰か参加しているときは、今回は実行しません。") { Toggle(only) { only = it } }
                }
            }
        },
        confirmButton = {
            TextButton({
                val tm = Logic.normTime(time)
                val bad = if (tm == null) "時間は 05:00 の形で入れてください" else Logic.taskProblem(kind, days.toList(), cmd)
                if (bad != null) toast(bad) else onSave(Logic.taskOut(t, kind, tm!!, days.toList(), cmd, notify, only))
            }) { Text("保存", color = C.accent) }
        },
        dismissButton = { TextButton(onClose) { Text("キャンセル", color = C.muted) } },
    )
}
