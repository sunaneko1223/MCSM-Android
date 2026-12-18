package io.github.sunaneko1223.mcsm.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.int
import io.github.sunaneko1223.mcsm.data.jsonOf
import io.github.sunaneko1223.mcsm.data.o
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.plainMap
import io.github.sunaneko1223.mcsm.data.prim
import io.github.sunaneko1223.mcsm.data.arr
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.data.str
import io.github.sunaneko1223.mcsm.ui.logic.SettingsLogic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

private val SECS = listOf("game" to "ゲーム", "info" to "サーバー情報", "launch" to "起動", "ports" to "ポート")
private val REBUILD = setOf("game", "info", "launch")
private var lastSec = "game" // 選んだ節は、画面を移っても覚えておく(Web版と同じ)
private val PRIO = listOf("normal" to "通常(おすすめ)", "above_normal" to "通常以上", "high" to "高")
private val LAUNCH_LABELS = mapOf("xms_mb" to "最小メモリ(MB)", "xmx_mb" to "最大メモリ(MB)", "java_path" to "Java", "jvm_args" to "JVM引数", "priority" to "優先度", "auto_restart" to "自動再起動")
private const val RUN_NOTE = "起動設定は、サーバーを停止してから変更できます。"
private const val IDLE_NOTE = "変更は自動で保存され、次の起動から使われます。"

/** 起動の設定の入力(打っている途中の値)。saved は PC が持っている値。 */
private class LaunchForm(la: JsonObject) {
    var saved by mutableStateOf(la.plainMap())
    var xms by mutableStateOf(la.s("xms_mb"))
    var xmx by mutableStateOf(la.s("xmx_mb"))
    var java by mutableStateOf(la.s("java_path"))
    var args by mutableStateOf(la.a("jvm_args").joinToString(" ") { it.prim()?.content ?: "" })
    var prio by mutableStateOf(la.str("priority") ?: "normal")
    var auto by mutableStateOf(la["auto_restart"]?.prim()?.content != "false")
    var warn by mutableStateOf<String?>(null)
    var focused by mutableStateOf(false)
    var flush: (() -> Unit)? = null // 書きかけを今すぐ保存する(節を切り替えるとき)

    fun edited(): Map<String, Any?> = mapOf(
        "xms_mb" to SettingsLogic.clampMem(xms, 128), "xmx_mb" to SettingsLogic.clampMem(xmx, 512), "java_path" to java,
        "jvm_args" to SettingsLogic.jvmArgs(args), "priority" to prio, "auto_restart" to auto,
    )
    var saving = false
    val changed get() = edited().any { (k, v) -> saved[k] != v }
    val dirty get() = focused || changed
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsTab(s: JsonObject) {
    val name = s.s("name")
    val adm = can("admin")
    val online = LocalOnline.current
    val toast = LocalToast.current
    val events = LocalServerEvents.current
    val scope = rememberCoroutineScope()
    var d by remember(name) { mutableStateOf<JsonObject?>(null) }
    val snaps = remember(name) { mutableStateMapOf<String, JsonObject>() } // 節ごとに「いま見せている内容」
    val busy = remember(name) { mutableStateMapOf<String, Boolean>() }
    var sec by remember { mutableStateOf(lastSec) }
    var tick by remember(name) { mutableStateOf(0 to true) } // (回数, 入力中の節も作り直すか)
    val gameSnap = snaps["game"]
    val labels = remember(gameSnap) { (gameSnap?.a("items").orEmpty().associate { it.obj().s("key") to it.obj().s("label") }) + LAUNCH_LABELS }
    val ui = rememberSaveUi(labels)
    val edits = remember(gameSnap) { mutableStateMapOf<String, String>() }
    val form = remember(snaps["launch"]) { snaps["launch"]?.o("launch")?.takeIf { it.isNotEmpty() }?.let { LaunchForm(it) } }
    fun reload(force: Boolean) { tick = tick.first + 1 to force }

    // 読み直す。force でなければ、入力の途中の節は作り直さない(消えてしまうため)
    LaunchedEffect(name, tick) {
        val x = try { api().get(sp(name) + "/settings").obj() } catch (e: CancellationException) { throw e } catch (e: Exception) { toast(errText(e)); return@LaunchedEffect }
        d = x
        busy["game"] = edits.isNotEmpty(); busy["launch"] = form?.dirty == true
        for (k in SettingsLogic.rebuild(REBUILD, busy.filterValues { it }.keys, tick.second)) snaps[k] = x
    }
    LaunchedEffect(name) { // 止まったら、サーバーが書き換えた内容を読み直す
        events.filter { it.s("type") == "state" || it.s("type") == "resync" }.collectLatest { delay(300); reload(false) }
    }
    LaunchedEffect(edits.size) { busy["game"] = edits.isNotEmpty() }
    LaunchedEffect(form?.dirty) { busy["launch"] = form?.dirty == true }

    SaveHost(ui)
    TabScroll {
        val x = d
        if (x == null || snaps.isEmpty()) { Loading(); return@TabScroll }
        val secs = SECS.filter { !(it.first == "game" && x.o("kind").bool("proxy")) && !(it.first == "launch" && form == null) }
        val cur = secs.firstOrNull { it.first == sec }?.first ?: secs[0].first
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            secs.forEach { (k, l) -> Chip(l, k == cur) { if (cur == "launch" && k != "launch") form?.flush?.invoke(); sec = k; lastSec = k } }
        }
        if (x.bool("running")) Card { Muted("サーバーが動いています。ゲーム設定は保存できますが、反映は次の再起動からです。", size = 13) }
        when (cur) {
            "game" -> GameSection(s, snaps["game"] ?: x, edits, adm && online, ui) { reload(true) }
            "info" -> InfoSection(name, snaps["info"] ?: x, adm && online) { busy["info"] = it }
            "launch" -> form?.let { LaunchSection(s, x, snaps["launch"] ?: x, it, adm && online, ui, scope) { reload(true) } }
            "ports" -> PortsSection(s, adm, ui)
        }
    }
    DisposableEffect(name) { onDispose { busy.clear() } }
}

// ================= ゲーム =================
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GameSection(s: JsonObject, d: JsonObject, edits: MutableMap<String, String>, can: Boolean, ui: SaveUi, reload: () -> Unit) {
    val name = s.s("name")
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    if (d.s("schema").isEmpty()) { Card { Muted("このサーバーの設定は、PC の MCSM か設定ファイルで変えてください。") }; return }
    if (!d.bool("exists")) {
        Card {
            Muted(if (d.s("schema") == "pnx") "pnx.yml は、最初の起動で PowerNukkitX が作ります。一度起動してから、ここで変更してください。"
            else "まだ ${d.s("config_file").ifEmpty { "server.properties" }} がありません(一度も起動していません)。保存すると新しく作ります。", size = 13)
        }
        if (d.s("schema") == "pnx") return
    }
    var q by remember(d) { mutableStateOf("") }
    var servers by remember(name) { mutableStateOf<List<JsonObject>>(emptyList()) }
    LaunchedEffect(name) { // ほかのサーバーと同じポートか確かめるため
        servers = try { api().get("/servers").arr().map { it.obj() } } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
    }
    val items = d.a("items").map { it.obj() }
    // 管理者でなければ PC は「その他」を送ってこない
    val extra = d.a("extra").map { it.obj() }.sortedBy { it.s("key") }
    val orig = (items + extra).associate { it.s("key") to it.s("value") }
    fun cur(k: String) = edits[k] ?: orig[k].orEmpty()
    fun set(k: String, v: String) { if (v == orig[k]) edits.remove(k) else edits[k] = v }
    fun hit(label: String, desc: String, key: String) = q.isBlank() || q.trim().lowercase().split(Regex("\\s+")).all { "$label $desc $key".lowercase().contains(it) }

    Field(q, { q = it }, "設定を検索(例: 難易度、PvP、port)")
    @Composable
    fun Row1(i: JsonObject, title: String, desc: String, indent: Boolean, on: Boolean, isExtra: Boolean = false) {
        val key = i.s("key"); val v = cur(key)
        val isBool = i.s("kind") == "bool" || (isExtra && (v == "true" || v == "false"))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val head = (if (indent) "↳ " else "") + title
            if (isBool) SetRow(head, desc) { Toggle(v == "true", enabled = can && on) { set(key, it.toString()) } }
            else {
                Text(head, color = C.text, fontWeight = FontWeight.Bold)
                if (desc.isNotEmpty()) Muted(desc)
                if (i.s("kind") == "enum") {
                    val opts = i.a("options").map { it.arr().let { p -> (p.getOrNull(0)?.prim()?.content ?: "") to (p.getOrNull(1)?.prim()?.content ?: "") } }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        opts.forEach { (o, t) -> Chip(t, v == o) { if (can) set(key, o) } }
                        if (opts.none { it.first == v }) Chip("$v(そのまま)", true) {} // 手で書いた値も消さない
                    }
                } else {
                    val n = v.toIntOrNull()
                    val bad = i.s("kind") == "int" && (n == null || (i.int("min")?.let { n < it } == true) || (i.int("max")?.let { n > it } == true))
                    Field(v, { set(key, it) }, key, number = i.s("kind") == "int", enabled = can && on)
                    if (bad) Muted("今の値は範囲外です(${i.int("min")}〜${i.int("max")})", color = C.warn)
                }
            }
            if (key == "server-port") SettingsLogic.portClash(name, v, servers)?.let { Muted(it, color = C.warn) }
            val def = i["default"]?.prim()?.content
            if (can && on && !isExtra && def != null && v != def) SmallBtn("初期値に戻す(初期値: ${SettingsLogic.defText(i)})") { set(key, def) }
            Divider()
        }
    }
    for (g in d.a("groups").mapNotNull { it.prim()?.content }) {
        val gi = items.filter { it.s("group") == g && hit(it.s("label"), it.s("desc"), it.s("key")) }
        if (gi.isEmpty()) continue
        Card { Title(g); gi.forEach { Row1(it, it.s("label"), it.s("desc"), false, true) } }
    }
    if (extra.isNotEmpty() || can) {
        val keys = extra.map { it.s("key") }.toSet()
        val par = extra.associate { it.s("key") to SettingsLogic.parentOf(it.s("key"), keys) }
        val list = extra.filter { par[it.s("key")] == null }.flatMap { e -> listOf(e to false) + extra.filter { par[it.s("key")] == e.s("key") }.map { it to true } }
            .filter { hit(it.first.s("key"), "", it.first.s("key")) }
        if (extra.isNotEmpty()) Card {
            Title("その他")
            Muted("上にない項目です。名前の意味が分からない項目はそのままにしてください。")
            list.forEach { (e, kid) ->
                val p = par[e.s("key")]
                Row1(e, e.s("key"), "", kid, p == null || cur(p) != "false", true) // 親がオフの間は子を触れない
            }
        }
    }
    if (can) {
        val n = edits.size
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn("元に戻す", enabled = n > 0) { edits.clear() }
            Btn(if (n == 0) "変更はありません" else "保存(${n}件)", Modifier.fillMaxWidth(), Kind.PRIMARY, enabled = n > 0) {
                scope.go(toast) {
                    val o = edits.keys.associateWith { orig[it] }
                    when (saveEdit(sp(name) + "/properties", o, edits.toMap(), true, ui)) {
                        SaveResult.Saved -> { toast("保存しました" + restartNote(s)); reload() }
                        SaveResult.Theirs -> reload()
                        else -> {}
                    }
                }
            }
        }
    }
}

// ================= サーバー情報 =================
@Composable
private fun InfoSection(name: String, d: JsonObject, can: Boolean, busy: (Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val running = d.bool("running")
    var nm by remember(d) { mutableStateOf(d.s("name")) }
    var desc by remember(d) { mutableStateOf(d.s("description")) }
    var desc0 by remember(d) { mutableStateOf(d.s("description")) }
    var icon by remember(name) { mutableStateOf<Bitmap?>(null) }
    var focus by remember { mutableStateOf(0) }
    DisposableEffect(Unit) { onDispose { busy(false) } }
    suspend fun sendIcon(png: String?) {
        api().post(sp(name) + "/icon", jsonOf("png_base64" to png))
        icon = png?.let { b -> Base64.decode(b, Base64.DEFAULT).let { BitmapFactory.decodeByteArray(it, 0, it.size) } }
        toast(if (png != null) "アイコンを変えました" else "アイコンを外しました")
    }
    LaunchedEffect(name) {
        icon = try {
            api().get(sp(name) + "/icon").obj().str("png_base64")?.let { b -> Base64.decode(b, Base64.DEFAULT).let { BitmapFactory.decodeByteArray(it, 0, it.size) } }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) scope.go(toast) {
            val png = withContext(Dispatchers.Default) { squarePng(ctx, uri) }
            if (png == null) toast("画像ファイルを選んでください。") else sendIcon(png)
        }
    }
    Column(Modifier.onFocusChanged { busy(it.hasFocus) }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card {
            // 保存ボタンはなし: 入力を終えたら保存(Windows 版と同じ)
            Field(nm, { nm = it }, "サーバー名", Modifier.onFocusChanged { if (!it.isFocused) commitName(name, d, nm, { nm = it }, scope, toast, nav) }, enabled = can && !running,
                onDone = { commitName(name, d, nm, { nm = it }, scope, toast, nav) })
            Muted("名前を変えると、サーバーのフォルダ名も一緒に変わります(停止中のみ)。")
            Field(desc, { desc = it.take(200) }, "説明", Modifier.onFocusChanged {
                if (!it.isFocused && desc != desc0) { val v = desc; scope.go(toast) { api().post(sp(name) + "/info", jsonOf("description" to v)); desc0 = v; toast("保存しました") } }
            }, enabled = can)
            Muted("MCSMの中だけのメモ(例: 友達と遊ぶサバイバル鯖)")
        }
        Card {
            Title("アイコン")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                icon?.let { Image(it.asImageBitmap(), "アイコン", Modifier.size(64.dp)) } ?: Muted("なし")
                if (can) { Btn("画像を選ぶ…") { pick.launch("image/*") }; Btn("外す", enabled = icon != null) { scope.go(toast) { sendIcon(null) } } }
            }
            Muted("64×64 に縮めて server-icon.png として保存します。Minecraftのサーバー一覧にも表示されます。")
        }
    }
}

private fun commitName(name: String, d: JsonObject, v0: String, set: (String) -> Unit, scope: kotlinx.coroutines.CoroutineScope, toast: (String) -> Unit, nav: Nav) {
    val v = v0.trim()
    if (v.isEmpty() || v == d.s("name")) { set(d.s("name")); return }
    scope.go(toast) {
        try {
            val r = api().post(sp(name) + "/info", jsonOf("name" to v)).obj()
            toast("保存しました")
            nav.swap(Route.Server(r.s("name").ifEmpty { v }, "settings")) // 名前が変わったので、そのサーバーの画面を開き直す
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { set(d.s("name")); throw e }
    }
}

/** 中央を正方形に切り抜いて 64×64 の PNG(base64)にする。読めなければ null。 */
private fun squarePng(ctx: android.content.Context, uri: Uri): String? {
    val src = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return null
    val side = minOf(src.width, src.height)
    val sq = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
    val out = java.io.ByteArrayOutputStream()
    Bitmap.createScaledBitmap(sq, 64, 64, true).compress(Bitmap.CompressFormat.PNG, 100, out)
    return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
}

// ================= 起動 =================
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LaunchSection(s: JsonObject, d: JsonObject, snap: JsonObject, f: LaunchForm, can: Boolean, ui: SaveUi, scope: CoroutineScope, reload: () -> Unit) {
    val name = s.s("name")
    val rt = d.o("kind").s("runtime").ifEmpty { "java" }
    val dis = d.bool("running") || !can
    // scope は SettingsTab のもの: 節を切り替えて、この節が消えても保存を最後まで続ける
    val toast = LocalToast.current
    var found by remember(snap) { mutableStateOf<JsonObject?>(null) }
    var dl by remember { mutableStateOf<Int?>(null) }
    var auto by remember(name) { mutableStateOf(false) }
    var presets by remember { mutableStateOf(false) }

    // 入力を確かめて、変えたものだけ送る(打っている途中では呼ばない)
    fun save() {
        if (dis || f.saving) return
        f.warn = SettingsLogic.launchProblem(rt, f.xms, f.xmx)
        if (f.warn != null) return
        val edited = f.edited()
        f.saving = true
        scope.go(toast) {
            val r = try {
                saveEdit(sp(name) + "/launch", f.saved, edited, false, ui).also {
                    if (it == SaveResult.Saved) { f.saved = f.saved + edited; toast("起動設定を保存しました") }
                    if (it == SaveResult.Theirs) reload()
                }
            } finally { f.saving = false }
            if (SettingsLogic.resave(r, f.changed)) save() // 保存の間に変えた分
        }
    }
    fun listJava() = scope.go(toast) {
        val r = api().get("/java/installs").obj()
        found = r
        toast("Javaを ${r.a("managed").size + r.a("others").size} 個見つけました")
    }
    LaunchedEffect(name) {
        if (rt == "java") try { found = api().get("/java/installs").obj() } catch (e: CancellationException) { throw e } catch (_: Exception) {}
        if (d.o("kind").s("key") == "bds") try { auto = api().get(sp(name) + "/bds-update").obj().bool("auto") } catch (e: CancellationException) { throw e } catch (_: Exception) {}
    }
    f.flush = { if (f.changed) save() }
    val blur = Modifier.onFocusChanged { if (!it.isFocused && f.changed) save() } // 欄を離れたとき(打っている途中では保存しない)
    Card(Modifier.onFocusChanged { f.focused = it.hasFocus }) {
        Muted(f.warn ?: if (d.bool("running")) RUN_NOTE else IDLE_NOTE, color = if (f.warn != null) C.warn else C.muted)
        if (rt == "java") Field(f.xms, { f.xms = it.filter(Char::isDigit) }, "最小メモリ(MB)", blur, number = true, enabled = !dis, onDone = ::save)
        if (rt != "native") Field(f.xmx, { f.xmx = it.filter(Char::isDigit) }, if (rt == "php") "メモリの上限(MB)" else "最大メモリ(MB)", blur, number = true, enabled = !dis, onDone = ::save)
        if (rt == "java") {
            Text("Java", color = C.text, fontWeight = FontWeight.Bold)
            // PC が見つけたものだけ。選んだらすぐ保存
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SettingsLogic.javaChoices(f.saved["java_path"] as? String ?: f.java, found ?: JsonObject(emptyMap())).forEach { (p, l) ->
                    Chip(l, f.java == p) { if (!dis) { f.java = p; save() } }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("再検索", enabled = !dis) { listJava() }
                Btn(dl?.let { "$it%" } ?: "ダウンロード…", enabled = !dis && dl == null) {
                    scope.go(toast) {
                        dl = 0
                        try {
                            val r = api().post(sp(name) + "/fix-java", jsonOf("start" to false)).obj()
                            if (followJob(r.o("job").s("id"), toast)) { toast("$name: Java を入れました"); reload() }
                        } finally { dl = null }
                    }
                }
            }
            Divider()
            Field(f.args, { f.args = it }, "JVM引数", blur, enabled = !dis, onDone = ::save) // 打っている途中では保存しない
            Muted("Web版で設定できるのは -XX: などのチューニングだけです。空のままでOK")
            if (!dis) {
                Btn(if (presets) "プリセット ▴" else "プリセット ▾") { presets = !presets }
                if (presets) { // 開いたときの引数とメモリに合わせて作る
                    val cur = SettingsLogic.jvmArgs(f.args)
                    val info = s.o("info")
                    Muted("置き換える")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SettingsLogic.jvmPresets(info.s("type"), info.s("version"), info.int("java_major"), f.xmx.toIntOrNull() ?: 0).forEach { p ->
                            SmallBtn((if (p.args == cur.joinToString(" ")) "✓ " else "") + p.title + if (p.rec) "(おすすめ)" else "") {
                                presets = false; f.args = SettingsLogic.pickPreset(p.args, cur); save()
                            }
                        }
                    }
                    Muted("今の引数に足す")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SettingsLogic.JVM_ADDONS.forEach { (t, a) ->
                            SmallBtn((if (a in cur) "✓ " else "") + t, enabled = a !in cur) { presets = false; f.args = SettingsLogic.addArg(a, cur); save() }
                        }
                    }
                }
            }
        }
        Divider()
        Text("優先度", color = C.text, fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { PRIO.forEach { (v, t) -> Chip(t, f.prio == v) { if (!dis) { f.prio = v; save() } } } }
        if (f.prio == "high") Muted("同じPCでマイクラを遊ぶと、ゲームの方が重くなることがあります。", color = C.warn)
        SetRow("自動再起動", "落ちたら自動で再起動する(10分に3回まで)") { Toggle(f.auto, enabled = !dis) { f.auto = it; save() } }
        if (d.o("kind").s("key") == "bds") SetRow("自動アップデート", "新しいバージョンが出たら、だれも遊んでいないときに自動で入れる(6時間ごとに確かめます)") {
            Toggle(auto, enabled = can) { on ->
                scope.go(toast) { api().put(sp(name) + "/bds-update/auto", jsonOf("auto" to on)); auto = on; toast("自動アップデートを" + if (on) "オンにしました" else "オフにしました") }
            }
        }
    }
}
