package io.github.sunaneko1223.mcsm.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.sunaneko1223.mcsm.McsmApp
import io.github.sunaneko1223.mcsm.data.ApiException
import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.dbl
import io.github.sunaneko1223.mcsm.data.jsonOf
import io.github.sunaneko1223.mcsm.data.o
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.data.str
import io.github.sunaneko1223.mcsm.data.strs
import io.github.sunaneko1223.mcsm.ui.logic.JobsState
import io.github.sunaneko1223.mcsm.ui.logic.Logic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import java.io.IOException

const val MAX_PLUGIN = 200L * 1024 * 1024 // PC 側の上限(MAX_UPLOAD・MAX_WORLD_UPLOAD)と同じ
const val MAX_WORLD = 2L * 1024 * 1024 * 1024

// ================= 共通: 送る・受け取る・仕事を見守る =================

/** 選んだファイルの名前と大きさ(大きさが分からなければ -1)。 */
fun nameAndSize(ctx: android.content.Context, uri: Uri, fallback: String): Pair<String, Long> {
    var name = fallback
    var size = -1L
    ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
        val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        val j = c.getColumnIndex(OpenableColumns.SIZE)
        if (c.moveToFirst()) {
            if (i >= 0) name = c.getString(i)
            if (j >= 0 && !c.isNull(j)) size = c.getLong(j)
        }
    }
    return name to size
}

fun openOf(ctx: android.content.Context, uri: Uri): () -> java.io.InputStream =
    { ctx.contentResolver.openInputStream(uri) ?: throw IOException("ファイルを開けません") }

private val UNKNOWN = jsonOf("state" to "unknown", "message" to "状態が分かりません")
private val LEFT = jsonOf("state" to "left", "message" to "")
private const val WATCH_EVERY_MS = 800L
private const val MAX_FAILS = 10

fun currentPcId(): String? = McsmApp.instance.session.pc.value?.id

/** PC の仕事(取り込み・書き出し・導入など)が終わるまで 0.8 秒ごとに聞く。PC を替えたら { state: "left" }、見失ったら「状態が分かりません」。 */
suspend fun watchJob(id: String, pc: String? = currentPcId(), onProgress: (JsonObject) -> Unit = {}): JsonObject {
    var fails = 0
    while (true) {
        delay(WATCH_EVERY_MS)
        if (currentPcId() != pc) return LEFT
        val j = try {
            api().get("/jobs").obj().a("jobs").map { it.obj() }.firstOrNull { it.s("id") == id }.also { fails = 0 }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (++fails >= MAX_FAILS) return UNKNOWN
            continue
        }
        if (j == null) return UNKNOWN
        if (j.s("state") != "running") return j
        onProgress(j)
    }
}

/** 仕事を見守って、うまくいったら true。だめなら理由を出す。 */
suspend fun followJob(jobId: String, toast: (String) -> Unit, pc: String? = currentPcId()): Boolean {
    val j = watchJob(jobId, pc)
    if (j.s("state") == "left") return false
    if (j.s("state") != "done") { toast(j.str("message") ?: "うまくいきませんでした"); return false }
    return true
}

/** 画面を離れても続ける送受信。作業の帯に出し、「やめる」か PC の切り替えで止まる。 */
object Tasks {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var seq = 0

    /** work の答えを then に渡す(帯からは「終わった」になったあと。PC での取り込みを見守るなど)。 */
    fun run(
        jobs: JobsState, toast: (String) -> Unit, label: String, doneText: String,
        work: suspend (progress: (Long, Long) -> Unit) -> JsonObject?, then: suspend (JsonObject?) -> Unit = {},
    ) {
        if (jobs.items.value.any { it.local && it.state == "running" }) { toast("いま別のファイルを送っています"); return }
        val id = "up-${++seq}"
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val r = try {
                work { d, t -> jobs.progress(id, d, t) }
            } catch (e: CancellationException) {
                jobs.finish(id, false, "やめました"); throw e
            } catch (e: Exception) {
                val m = errText(e); jobs.finish(id, false, m); toast(m); return@launch
            }
            jobs.finish(id, true, doneText)
            try { then(r) } catch (e: CancellationException) { throw e } catch (e: Exception) { toast(errText(e)) }
        }
        jobs.startLocal(id, label) { job.cancel() }
        job.start()
    }
}

/** ごみ箱に移せないときは、完全に消してよいか聞き直す。移せた(または消した)ら true。 */
suspend fun sendToTrash(ui: SaveUi, text: String, post: suspend (permanent: Boolean) -> Unit): Boolean {
    try {
        post(false)
        return true
    } catch (e: ApiException) {
        if (e.body?.s("error") != "no_trash") { ui.toast(e.message ?: "エラー"); return false }
    }
    if (!ui.confirm("ごみ箱に移せません", text, "完全に削除する", true)) return false
    return try {
        post(true); true
    } catch (e: ApiException) {
        ui.toast(e.message ?: "エラー"); false
    }
}

/** permanent のときだけ "permanent": true を足した本文。 */
fun trashBody(permanent: Boolean, vararg p: Pair<String, Any?>): JsonObject =
    if (permanent) jsonOf(*p, "permanent" to true) else jsonOf(*p)

fun restartNote(s: JsonObject) = if (s.s("state") == "RUNNING") "(再起動で反映されます)" else ""

/** タブの中で、失敗したらお知らせを出して続ける。 */
fun CoroutineScope.go(toast: (String) -> Unit, block: suspend () -> Unit) {
    launch {
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { toast(errText(e)) }
    }
}

// ================= ワールド =================
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorldsTab(s: JsonObject) {
    val name = s.s("name")
    val adm = can("admin")
    val online = LocalOnline.current
    val (d, reload) = rememberLoad(name) { api().get(sp(name) + "/worlds").obj() }
    val ui = rememberSaveUi()
    val toast = LocalToast.current
    val jobs = LocalJobs.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var sel by remember(name) { mutableStateOf("") }
    var more by remember { mutableStateOf(false) }
    var dlWorld by remember { mutableStateOf("") }
    val stopped = s.s("state") in setOf("STOPPED", "CRASHED")
    val worlds = d?.a("worlds")?.map { it.obj() }.orEmpty()
    val cur = worlds.firstOrNull { it.s("name") == sel }
    suspend fun post(path: String, b: JsonObject) = api().post(sp(name) + "/worlds/$path", b)

    fun useIt(w: String) = scope.go(toast) { post("active", jsonOf("world" to w)); toast("「$w」を使います(次の起動から)"); reload() }
    fun newWorld() = scope.go(toast) {
        val r = ui.ask("ワールドの新規作成", emptyList(), listOf("作る" to false), listOf("新しいワールドの名前(フォルダ名)" to "world2", "シード値(空ならランダム)" to ""))
        val w = r.values.getOrNull(0)?.trim().orEmpty()
        if (r.index != 0 || w.isEmpty()) return@go
        post("new", jsonOf("world" to w, "seed" to r.values[1].trim()))
        toast("次の起動で「$w」を新しく作ります"); reload()
    }
    fun del(w: String) = scope.go(toast) {
        if (!ui.confirm("ワールドを削除", "ワールド「$w」を削除します。フォルダはごみ箱に移すので、間違えたときは元に戻せます。削除しますか?", "削除する", true)) return@go
        if (sendToTrash(ui, "ごみ箱に移せませんでした。完全に削除しますか?(元に戻せません)") { p -> post("delete", trashBody(p, "world" to w)) }) reload()
    }
    fun reset(w: String) = scope.go(toast) {
        if (!ui.confirm("ワールドを作り直す", "ワールド「$w」を消して、次の起動で新しく作ります。消す前に自動でバックアップを取るので、あとから戻せます。作り直しますか?", "作り直す", true)) return@go
        val seed = ui.text("シード値", "新しいシード値(空ならランダム。今の設定のままにするならキャンセル)")
        val r = post("reset", jsonOf("world" to w, "confirm_name" to name, "seed" to seed)).obj()
        if (followJob(r.o("job").s("id"), toast)) reload()
    }
    // ---- ダウンロード: 保存先を選ぶ → PC で zip に書き出す → 受け取る(帯に出る・やめるで止まる)----
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        val w = dlWorld
        if (uri == null || w.isEmpty()) return@rememberLauncherForActivityResult
        val pc = currentPcId()
        Tasks.run(jobs, toast, "$w を書き出しています", "$w を保存しました", { progress ->
            val r = api().exportWorld(name, w).obj()
            if (!followJob(r.o("job").s("id"), {}, pc)) throw IOException("書き出せませんでした")
            ctx.contentResolver.openOutputStream(uri)?.use { out -> api().download(r.s("download"), out, progress) } ?: throw IOException("保存先を開けませんでした")
            null
        })
    }
    // ---- インポート(アップロード)----
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val (file, size) = nameAndSize(ctx, uri, "world.zip")
        if (!Regex("(?i).+\\.(zip|mcworld)$").matches(file)) { toast("zip か .mcworld のファイルを選んでください"); return@rememberLauncherForActivityResult }
        if (size > MAX_WORLD) { toast("ファイルが大きすぎます(2GBまで)"); return@rememberLauncherForActivityResult }
        scope.go(toast) {
            val r = ui.ask("ワールドを取り込む", listOf("$file(${Logic.fmtSize(size.toDouble().takeIf { it > 0 })})"), listOf("アップロードして取り込む" to false),
                listOf("サーバーの中での名前(フォルダ名)" to Logic.worldFileName(file)), toggle = if (stopped) "取り込んだら、このワールドを使うようにする" else null)
            val nm = r.values.getOrNull(0)?.trim().orEmpty()
            if (r.index != 0) return@go
            if (nm.isEmpty()) { toast("名前を入れてください"); return@go }
            val pc = currentPcId()
            Tasks.run(jobs, toast, "$file を送っています", "$file を送りました", { progress ->
                api().uploadWorld(name, file, nm, r.checked, size, openOf(ctx, uri), progress).obj()
            }, { reply ->
                val id = reply?.o("job")?.s("id").orEmpty()
                if (id.isEmpty() || followJob(id, toast, pc)) { toast("取り込みました"); reload() }
            })
        }
    }
    SaveHost(ui)
    TabScroll {
        if (d == null) { Loading(); return@TabScroll }
        if (adm) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallBtn("このワールドを使う(次の起動から)", enabled = online && cur != null && cur.bool("exists") && !cur.bool("active") && stopped) { useIt(sel) }
                SmallBtn("新規作成…", enabled = online && stopped) { newWorld() }
                SmallBtn("削除…", danger = true, enabled = online && cur != null && cur.bool("exists") && !cur.bool("active") && stopped) { del(sel) }
                Box {
                    SmallBtn("その他 ▾", enabled = online) { more = true }
                    DropdownMenu(more, { more = false }) {
                        DropdownMenuItem({ Text("インポート(アップロード)…") }, { more = false; pick.launch("*/*") })
                        if (cur != null && cur.bool("exists")) DropdownMenuItem({ Text("ダウンロード(zip)…") }, { more = false; dlWorld = sel; saveAs.launch("$sel.zip") })
                        if (cur != null && cur.bool("exists") && stopped) DropdownMenuItem({ Text("リセット(作り直す)…") }, { more = false; reset(sel) })
                    }
                }
            }
            if (!stopped) Muted("サーバーを停止してから使えます")
        }
        Card {
            if (worlds.isEmpty()) Muted("ワールドはありません")
            worlds.forEach { w ->
                val n = w.s("name")
                Row(Modifier.fillMaxWidth().clickable { sel = n }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (adm) RadioButton(sel == n, { sel = n }, colors = RadioButtonDefaults.colors(selectedColor = C.accent))
                    Column(Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(n, color = C.text, fontWeight = FontWeight.Bold)
                            if (w.bool("active")) Pill("● 使用中", C.accent, androidx.compose.ui.graphics.Color(0xFF123A2C))
                        }
                        Muted((if (w.bool("exists")) Logic.fmtSize(w.dbl("size")) else "(まだ作られていません)") + " ・ " + Logic.fmtStamp(w.dbl("mtime")))
                        w.strs("parts").takeIf { it.isNotEmpty() }?.let { Muted(it.joinToString("、")) }
                    }
                }
                Divider()
            }
        }
        Muted(if (d.bool("running")) "サーバーが動いています。切り替え・作り直しは停止してから。書き出しは保存を一時停止して行います。" else "使うワールドを切り替えると、次の起動からそのワールドで遊べます。")
        if (adm) Btn("ファイルを選んで取り込む(zip・.mcworld ・ 2GB まで)", Modifier.fillMaxWidth(), enabled = online) { pick.launch("*/*") }
    }
}

// ================= プラグイン / Mod / Addon =================
private val PACKS = listOf("resource" to "リソースパック", "behavior" to "ビヘイビアーパック")
private val LOADERS = mapOf("forge" to "Forge", "neoforge" to "NeoForge", "fabric" to "Fabric")
private val memo = HashMap<String, String>() // サーバーごとに、開いていた側(プラグイン/Mod・リソース/ビヘイビアー)を覚えておく

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PluginsTab(s: JsonObject) {
    val name = s.s("name")
    val pack = s.o("kind").s("key") == "bds" // 統合版公式は Addon(リソース・ビヘイビアーパック)
    val adm = can("admin")
    val online = LocalOnline.current
    var which by remember(name) { mutableStateOf(memo[name] ?: if (pack) "resource" else "plugins") }
    val mods = !pack && which == "mods"
    val base = sp(name) + if (pack) "/packs" else "/plugins"
    val (d, reload) = rememberLoad(name to which) { api().get(base + if (mods) "?which=mods" else "").obj() }
    val ui = rememberSaveUi()
    val toast = LocalToast.current
    val jobs = LocalJobs.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var q by remember(name) { mutableStateOf("") }
    var filter by remember(name) { mutableStateOf("all") }
    var sort by remember(name) { mutableStateOf("name") }
    var market by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(d, which) { if (!pack && d != null && !d.bool("hybrid") && which != "plugins") which = "plugins" }
    fun choose(k: String) { which = k; memo[name] = k }
    fun wb(vararg p: Pair<String, Any?>) = jsonOf(*p, *(if (mods) arrayOf<Pair<String, Any?>>("which" to "mods") else emptyArray()))
    val word = if (pack) PACKS.first { it.first == which }.second else d?.str("addon_label") ?: if (mods) "Mod" else "プラグイン"
    val exts = if (pack) listOf(".mcpack", ".mcaddon", ".zip") else listOf(if (mods) ".jar" else s.o("kind").str("addon_ext") ?: ".jar")

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val (file, size) = nameAndSize(ctx, uri, "file")
        if (exts.none { file.lowercase().endsWith(it) }) { toast("${exts.joinToString("・")} のファイルを選んでください"); return@rememberLauncherForActivityResult }
        if (size > MAX_PLUGIN) { toast("ファイルが大きすぎます(200MBまで)"); return@rememberLauncherForActivityResult }
        Tasks.run(jobs, toast, "$file を送っています", "$file を送りました", { progress ->
            // 大きさは渡さない(クラウドのファイルなどは表示の大きさが実際と違うことがある)。進み具合だけ表示の大きさで見る
            api().upload(name, if (pack) "pack" else "plugin", file, -1, openOf(ctx, uri), if (mods) "&which=mods" else "") { done, _ -> progress(done, size) }.obj()
        }, { r ->
            if (pack) {
                val added = r?.a("added")?.map { it.obj() }.orEmpty()
                toast("${added.size}個入れました: ${added.joinToString("、") { it.s("name") + if (it.bool("updated")) "(更新)" else "" }}${restartNote(s)}")
                val kinds = added.map { it.s("kind") }.toSet()
                if (kinds.isNotEmpty() && which !in kinds) choose(kinds.first())
            } else {
                toast("追加しました" + restartNote(s))
                r?.str("warning")?.let { toast(it) }
            }
            reload()
        })
    }
    fun setItem(p: JsonObject, on: Boolean) = scope.go(toast) {
        api().post("$base/toggle", if (pack) jsonOf("kind" to which, "folder" to p.s("file"), "enabled" to on) else wb("file" to p.s("file"), "enabled" to on))
        toast((if (on) "有効" else "無効") + "にしました" + restartNote(s)); reload()
    }
    fun del(p: JsonObject) = scope.go(toast) {
        if (!ui.confirm("${word}を削除", "${if (pack) p.s("name") else p.s("file")} を削除します(ごみ箱へ)。${if (pack) "" else "設定フォルダは残ります。"}", "削除する", true)) return@go
        val ok = sendToTrash(ui, "完全に削除しますか?(元に戻せません)") { perm ->
            api().post("$base/delete", if (pack) trashBody(perm, "kind" to which, "folder" to p.s("file")) else trashBody(perm, "file" to p.s("file"), *(if (mods) arrayOf<Pair<String, Any?>>("which" to "mods") else emptyArray())))
        }
        if (ok) reload()
    }
    fun setRequired(on: Boolean) = scope.go(toast) {
        try {
            api().put("$base/required", jsonOf("required" to on))
            toast((if (on) "リソースパックを強制します" else "リソースパックを強制しません") + restartNote(s))
        } finally { reload() }
    }

    SaveHost(ui)
    val srcs = d?.strs("sources").orEmpty().toMutableList()
    if ("modrinth" in srcs && (d?.get("hangar") as? kotlinx.serialization.json.JsonPrimitive)?.content != "false") srcs.add("hangar")
    if (market && d != null) MarketDialog(name, d, srcs, mods, word, { market = false }) { jobId ->
        market = false
        scope.go(toast) { if (followJob(jobId, toast)) toast("${word}を入れました"); reload() }
    }
    TabScroll {
        if (pack) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { PACKS.forEach { (k, l) -> Chip(l, which == k) { choose(k) } } }
        else if (d?.bool("hybrid") == true) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip("プラグイン(plugins)", !mods) { choose("plugins") }; Chip("Mod(mods)", mods) { choose("mods") }
        }
        if (d == null) { Loading(); return@TabScroll }
        val vanilla = !pack && d.bool("vanilla")
        if (adm && !vanilla) {
            if (pack) Btn("+${word}を追加", Modifier.fillMaxWidth(), Kind.PRIMARY, enabled = online) { pick.launch("*/*") }
            else Box {
                Btn("+ ${word}を追加", Modifier.fillMaxWidth(), Kind.PRIMARY, enabled = online) { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    if (srcs.isNotEmpty()) DropdownMenuItem({ Text(marketLabel(srcs, mods, d)) }, { menu = false; market = true })
                    DropdownMenuItem({ Text("ファイルから追加(アップロード)…") }, { menu = false; pick.launch("*/*") })
                }
            }
        }
        val items = (if (pack) d.a(which) else d.a("plugins")).map { it.obj() }
        val notice = when {
            vanilla -> "Vanilla はプラグインを使えません(Paper なら使えます)。"
            pack && items.any { it.bool("warn") } -> "⚠ の付いたパックは、ワールドの実験的機能(ベータ API など)がオンでないと動きません。サーバーでは切り替えられないので、PCのマイクラでワールドを作るときにオンにして、そのワールドを取り込んでください。"
            srcs.joinToString() == "poggit" -> "Poggit は今は GitHub の保管庫(poggit/release-archive)だけになっていて、新しい更新はありません。このサーバーの PocketMine で動くバージョンだけを出し、Git のハッシュで確かめてから入れます。"
            !pack && d.str("mc_version").isNullOrEmpty() -> "このサーバーのバージョンが分からないため、検索ではバージョンで絞り込めません(取り込んだサーバーなど)。"
            else -> ""
        }
        if (notice.isNotEmpty()) Muted(notice, color = C.warn, size = 13)
        if (pack && which == "resource") Card {
            SetRow("リソースパックを強制する", "オンにすると、入る人はリソースパックのダウンロードを断れません(server.properties の texturepack-required)") {
                Toggle(d.bool("required"), enabled = adm && online) { setRequired(it) }
            }
        }
        Field(q, { q = it }, "${word}を検索")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("all" to "すべて", "on" to "有効だけ", "off" to "無効だけ").forEach { (k, l) -> Chip("フィルター: $l", filter == k) { filter = k } }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("name" to "名前順", "file" to "ファイル名順", "size" to "大きい順").forEach { (k, l) -> Chip("並び替え: $l", sort == k) { sort = k } }
        }
        val t = q.trim().lowercase()
        val rows = items.filter { p ->
            (filter == "all" || (filter == "on") == p.bool("enabled")) &&
                (t.isEmpty() || "${p.s("name")} ${p.s("file")} ${p.strs("authors").joinToString(" ")}".lowercase().contains(t))
        }.sortedWith(
            when (sort) {
                "size" -> compareByDescending<JsonObject> { it.dbl("size") ?: 0.0 }
                "file" -> compareBy<JsonObject> { it.s("file") }
                else -> compareBy<JsonObject> { (it.str("name") ?: it.s("file")).lowercase() }
            },
        )
        if (rows.isEmpty()) Muted(if ((t.isNotEmpty() || filter != "all") && items.isNotEmpty()) "条件に合う${word}はありません。" else "${word}は入っていません。", size = 13)
        listOf("有効" to rows.filter { it.bool("enabled") }, "無効" to rows.filter { !it.bool("enabled") }).filter { it.second.isNotEmpty() }.forEach { (h, g) ->
            Card {
                Title("$h(${g.size})")
                g.forEach { p -> PluginRow(p, pack, adm && online, { setItem(p, it) }) { del(p) } }
            }
        }
    }
}

private fun marketLabel(srcs: List<String>, mods: Boolean, d: JsonObject) =
    if (srcs.joinToString() == "poggit") "探して入れる(Poggit の保管庫)…"
    else if (mods) "探して入れる(Modrinth・${LOADERS[d.s("mod_loader")] ?: ""})…"
    else "探して入れる(Modrinth・Hangar)…"

@Composable
private fun PluginRow(p: JsonObject, pack: Boolean, canEdit: Boolean, onToggle: (Boolean) -> Unit, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Toggle(p.bool("enabled"), enabled = canEdit, onChange = onToggle)
        Column(Modifier.weight(1f)) {
            Text((if (pack && p.bool("warn")) "⚠ " else "") + (p.str("name") ?: "(情報を読めません)") + "  " + (p.str("version") ?: "—"), color = C.text, fontWeight = FontWeight.Bold)
            Muted((p.str("description") ?: "").replace("\n", " ").trim().ifEmpty { "(説明はありません)" }, maxLinesOne = true)
            Muted(p.s("file") + (p.dbl("size")?.takeIf { it > 0 }?.let { "  (${Logic.fmtSize(it)})" } ?: "") + (p.strs("authors").takeIf { it.isNotEmpty() }?.let { "  作者: ${it.joinToString(", ")}" } ?: ""), maxLinesOne = true)
        }
        if (canEdit) SmallBtn("削除…", danger = true, onClick = onDelete)
    }
    Divider()
}
