package io.github.sunaneko1223.mcsm.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.sunaneko1223.mcsm.McsmApp
import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.arr
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.dbl
import io.github.sunaneko1223.mcsm.data.fmtMb
import io.github.sunaneko1223.mcsm.data.int
import io.github.sunaneko1223.mcsm.data.jsonOf
import io.github.sunaneko1223.mcsm.data.o
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.prim
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.data.str
import io.github.sunaneko1223.mcsm.data.strs
import io.github.sunaneko1223.mcsm.data.enc
import kotlinx.serialization.json.JsonObject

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

/** スマホのファイルを選んで PC に送る(プラグイン・パック)。 */
@Composable
fun rememberUpload(server: String, kind: String, done: () -> Unit, extra: String = ""): () -> Unit {
    val ctx = LocalContext.current
    val run = rememberRunner()
    val toast = LocalToast.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val fname = nameAndSize(ctx, uri, "file").first
        toast("送っています…")
        // 丸ごとメモリに読まず、送りながら少しずつ読む
        run.run("入れました") {
            // 大きさは渡さない(クラウドのファイルなどは表示の大きさが実際と違うことがある)
            api().upload(server, kind, fname, -1, { ctx.contentResolver.openInputStream(uri) ?: throw java.io.IOException("ファイルを開けません") }, extra)
            done()
        }
    }
    return { launcher.launch("*/*") }
}

// ================= プラグイン・Mod =================
@Composable
fun PluginsTab(s: JsonObject) {
    val name = s.s("name")
    var which by remember(name) { mutableStateOf("plugins") } // ハイブリッド(Mohist・Arclight)は プラグイン / Mod
    val mods = which == "mods"
    val (d, reload) = rememberLoad(name to which, setOf("job")) { api().get(sp(name) + "/plugins" + (if (mods) "?which=mods" else "")).obj() }
    fun body(vararg p: Pair<String, Any?>) = jsonOf(*p, *(if (mods) arrayOf<Pair<String, Any?>>("which" to "mods") else arrayOf()))
    val run = rememberRunner()
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    var market by remember { mutableStateOf(false) }
    ConfirmDialog(confirm) { confirm = null }
    val adm = can("admin")
    val upload = rememberUpload(name, "plugin", reload, if (mods) "&which=mods" else "")
    if (market && d != null) MarketDialog(name, d.strs("sources"), mods) { market = false; reload() }
    TabBody {
        if (s.o("kind").s("key") in setOf("mohist", "arclight")) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("プラグイン", !mods) { which = "plugins" }
                Chip("Mod", mods) { which = "mods" }
            }
        }
        if (d == null) { Loading(); return@TabBody }
        val word = d.str("addon_label") ?: "プラグイン"
        if (d.bool("vanilla")) { Card { Muted("このサーバーはプラグイン・Mod を使えません(Vanilla)。", size = 13) }; return@TabBody }
        if (adm) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("+ ファイルから", Modifier.weight(1f)) { upload() }
                if (d.strs("sources").isNotEmpty()) Btn("探して入れる", Modifier.weight(1f), Kind.PRIMARY) { market = true }
            }
        }
        if (d.bool("running")) Muted("変更はサーバーの再起動から反映されます。", color = C.warn)
        val list = d.a("plugins").map { it.obj() }
        Card {
            Title("$word(${list.size})")
            if (list.isEmpty()) Muted("入っていません")
            list.forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text((p.str("name") ?: p.s("file")) + (p.str("version")?.let { "  $it" } ?: ""), color = C.text, fontWeight = FontWeight.Bold)
                        Muted(p.s("file"))
                    }
                    if (adm) {
                        Toggle(p.bool("enabled")) { on ->
                            run.run(if (on) "有効にしました" else "無効にしました") { api().post(sp(name) + "/plugins/toggle", body("file" to p.s("file"), "enabled" to on)); reload() }
                        }
                        SmallBtn("削除", danger = true) {
                            confirm = Confirm("削除", "${p.str("name") ?: p.s("file")} を削除します(ごみ箱へ)。", "削除", true) {
                                run.run("削除しました") { api().post(sp(name) + "/plugins/delete", body("file" to p.s("file"), "permanent" to false)); reload() }
                            }
                        }
                    } else Muted(if (p.bool("enabled")) "有効" else "無効")
                }
            }
        }
    }
}

private val SOURCE_LABEL = mapOf("modrinth" to "Modrinth", "hangar" to "Hangar", "poggit" to "Poggit(保管庫)", "curseforge" to "CurseForge")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MarketDialog(server: String, sources: List<String>, mods: Boolean, onClose: () -> Unit) {
    var src by remember { mutableStateOf(sources.firstOrNull() ?: "modrinth") }
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<JsonObject>?>(null) }
    var searching by remember { mutableStateOf(0) }
    val installed = remember { mutableStateMapOf<String, String>() }
    val run = rememberRunner()
    LaunchedEffect(src, searching) {
        results = null
        results = runCatching { api().get(sp(server) + "/market/search?source=$src&q=${enc(q)}" + (if (mods) "&which=mods" else "")).obj().a("results").map { it.obj() } }.getOrDefault(emptyList())
    }
    LaunchedEffect(Unit) {
        McsmApp.instance.session.events.collect { e ->
            if (e.s("type") == "job") {
                val j = e.o("job")
                installed.entries.firstOrNull { it.value == j.s("id") }?.let { ent ->
                    if (j.s("state") == "done") installed[ent.key] = "done" else if (j.s("state") in setOf("error", "cancelled")) installed[ent.key] = "error"
                }
            }
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClose) { Text("閉じる", color = C.accent) } },
        title = { Text("探して入れる") },
        containerColor = C.card,
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { sources.forEach { k -> Chip(SOURCE_LABEL[k] ?: k, src == k) { src = k } } }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Field(q, { q = it }, "探す言葉", Modifier.weight(1f))
                    SmallBtn("探す") { searching++ }
                }
                if (src == "poggit") Muted("Poggit は保管庫(新しい更新なし)。このサーバーの PocketMine で動くものだけ出します。", color = C.warn)
                androidx.compose.foundation.lazy.LazyColumn(Modifier.height(380.dp)) {
                    val r = results
                    if (r == null) item { Loading() } else if (r.isEmpty()) item { Empty("見つかりませんでした") }
                    else items(r.size) { i ->
                        val p = r[i]
                        val id = p.s("id")
                        Column(Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(p.s("title"), color = C.text, fontWeight = FontWeight.Bold)
                                    Muted("${p.s("author")} ・ ${p.int("downloads") ?: 0}", maxLinesOne = true)
                                }
                                when {
                                    p.bool("installed") || installed[id] == "done" -> Muted("入っています")
                                    installed[id] == "error" -> Muted("失敗", color = C.danger)
                                    installed[id] != null -> Muted("入れています…")
                                    else -> SmallBtn("入れる") {
                                        installed[id] = "…"
                                        run.run(onError = { installed.remove(id) }) {
                                            val j = api().post(sp(server) + "/market/install", jsonOf("targets" to listOf(mapOf("source" to src, "id" to id)), "which" to (if (mods) "mods" else null))).obj()
                                            installed[id] = j.o("job").s("id")
                                        }
                                    }
                                }
                            }
                            Muted(p.s("description"), maxLinesOne = true)
                            Divider()
                        }
                    }
                }
            }
        },
    )
}

// ================= 統合版公式のアドオン(リソースパック・ビヘイビアーパック)=================
@Composable
fun PacksTab(s: JsonObject) {
    val name = s.s("name")
    val (d, reload) = rememberLoad(name) { api().get(sp(name) + "/packs").obj() }
    val run = rememberRunner()
    var kind by remember { mutableStateOf("resource") }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    ConfirmDialog(confirm) { confirm = null }
    val adm = can("admin")
    val upload = rememberUpload(name, "pack", reload)
    TabBody {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip("リソースパック", kind == "resource") { kind = "resource" }
            Chip("ビヘイビアーパック", kind == "behavior") { kind = "behavior" }
        }
        val word = if (kind == "resource") "リソースパック" else "ビヘイビアーパック"
        if (adm) Btn("+${word}を追加", Modifier.fillMaxWidth()) { upload() }
        if (d == null) { Loading(); return@TabBody }
        if (kind == "resource") {
            Card {
                SetRow("リソースパックを強制する", "参加する人に、このパックを必ず使ってもらいます。") {
                    Toggle(d.bool("required"), enabled = adm) { on -> run.run("変えました") { api().put(sp(name) + "/packs/required", jsonOf("required" to on)); reload() } }
                }
            }
        }
        val items = d.a(kind).map { it.obj() }
        if (items.any { it.bool("warn") }) Muted("⚠ のパックは、ワールドの実験的機能がオンでないと動きません。", color = C.warn)
        Card {
            Title("$word(${items.size})")
            if (items.isEmpty()) Muted("入っていません")
            items.forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text((if (p.bool("warn")) "⚠ " else "") + p.s("name") + "  " + p.s("version"), color = C.text, fontWeight = FontWeight.Bold)
                        Muted(p.s("description"), maxLinesOne = true)
                    }
                    Toggle(p.bool("enabled"), enabled = adm) { on ->
                        run.run("変えました") { api().post(sp(name) + "/packs/toggle", jsonOf("kind" to kind, "folder" to p.s("file"), "enabled" to on)); reload() }
                    }
                    if (adm) SmallBtn("削除", danger = true) {
                        confirm = Confirm("削除", "${p.s("name")} を削除します(ごみ箱へ)。", "削除", true) {
                            run.run("削除しました") { api().post(sp(name) + "/packs/delete", jsonOf("kind" to kind, "folder" to p.s("file"))); reload() }
                        }
                    }
                }
            }
        }
    }
}

// ================= モニター =================
private val RANGES = listOf("600" to "10分", "3600" to "1時間", "86400" to "24時間", "start" to "起動してから")

@Composable
fun MonitorTab(s: JsonObject) {
    val name = s.s("name")
    var range by remember { mutableStateOf("3600") }
    val (d, _) = rememberLoad("$name/$range") { api().get(sp(name) + "/metrics?range=$range").obj() }
    TabBody {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { RANGES.forEach { (k, l) -> Chip(l, range == k) { range = k } } }
        if (d == null) { Loading(); return@TabBody }
        val sm = d.o("summary")
        fun v(k: String, f: (Double) -> String): String {
            val x = sm.o(k)
            val now = x.dbl("now") ?: return "-"
            return "${f(now)}(平均 ${f(x.dbl("avg") ?: 0.0)}・最大 ${f(x.dbl("max") ?: 0.0)})"
        }
        Card {
            KV("メモリ", v("mem_mb") { fmtMb(it) })
            KV("CPU", v("cpu") { "${it.toInt()}%" })
            KV("プレイヤー", v("players") { "${it.toInt()}人" })
            if (d.bool("tps_supported")) KV("TPS", v("tps") { String.format("%.1f", it) })
        }
        val pts = d["points"].arr().map { p -> p.arr().map { it.prim()?.content?.toDoubleOrNull() } }
        val t0 = d.dbl("t0") ?: pts.firstOrNull()?.getOrNull(0) ?: 0.0
        val t1 = d.dbl("t1") ?: pts.lastOrNull()?.getOrNull(0) ?: 1.0
        Chart("メモリ(MB)", pts, t0, t1, 2, d.dbl("xmx_mb"), C.blue)
        Chart("CPU(%)", pts, t0, t1, 1, 100.0, C.accent)
        Chart("プレイヤー", pts, t0, t1, 3, null, C.warn)
        if (d.bool("tps_supported")) Chart("TPS", pts, t0, t1, 4, 20.0, C.accent)
    }
}

@Composable
private fun Chart(title: String, pts: List<List<Double?>>, t0: Double, t1: Double, idx: Int, max: Double?, color: androidx.compose.ui.graphics.Color) {
    Card {
        Muted(title)
        val vals = pts.mapNotNull { it.getOrNull(idx) }
        if (vals.isEmpty()) { Muted("記録がありません"); return@Card }
        val top = (listOf(max ?: 0.0, 1.0) + vals).max() * 1.1
        Canvas(Modifier.fillMaxWidth().height(120.dp)) {
            val w = size.width
            val h = size.height
            for (i in 1..3) drawLine(C.line, Offset(0f, h * i / 4), Offset(w, h * i / 4), 1f)
            val path = Path()
            var first = true
            for (p in pts) {
                val t = p.getOrNull(0) ?: continue
                val v = p.getOrNull(idx)
                if (v == null) { first = true; continue }
                val x = (((t - t0) / (t1 - t0).coerceAtLeast(1.0)) * w).toFloat()
                val y = (h - (v / top) * h).toFloat()
                if (first) path.moveTo(x, y) else path.lineTo(x, y)
                first = false
            }
            drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
        }
    }
}

// ================= 設定(server.properties など)=================
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsTab(s: JsonObject) {
    val name = s.s("name")
    val (d, reload) = rememberLoad(name) { api().get(sp(name) + "/settings").obj() }
    val run = rememberRunner()
    val toast = LocalToast.current
    val adm = can("admin")
    val edits = remember(d) { mutableStateMapOf<String, String>() }
    TabBody {
        if (d == null) { Loading(); return@TabBody }
        val items = d.a("items").map { it.obj() }
        if (items.isEmpty()) {
            Card { Muted(if (!d.bool("exists")) "設定ファイルは最初の起動で作られます。一度起動してから変更してください。" else "このサーバーの設定は、PC の MCSM か設定ファイルで変えてください。", size = 13) }
        }
        for (g in d.strs("groups")) {
            val gi = items.filter { it.s("group") == g }
            if (gi.isEmpty()) continue
            Card {
                Title(g)
                gi.forEach { i ->
                    val key = i.s("key")
                    val cur = edits[key] ?: i.s("value")
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        when (i.s("kind")) {
                            "bool" -> SetRow(i.s("label"), i.s("desc")) { Toggle(cur == "true", enabled = adm) { edits[key] = it.toString() } }
                            "enum" -> {
                                Text(i.s("label"), color = C.text, fontWeight = FontWeight.Bold)
                                if (i.s("desc").isNotEmpty()) Muted(i.s("desc"))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    i.a("options").forEach { o ->
                                        val pair = o.arr()
                                        val v = pair.getOrNull(0)?.prim()?.content ?: ""
                                        val l = pair.getOrNull(1)?.prim()?.content ?: v
                                        Chip(l, cur == v) { if (adm) edits[key] = v }
                                    }
                                }
                            }
                            else -> {
                                Text(i.s("label"), color = C.text, fontWeight = FontWeight.Bold)
                                if (i.s("desc").isNotEmpty()) Muted(i.s("desc"))
                                Field(cur, { edits[key] = it }, key, number = i.s("kind") == "int", enabled = adm)
                            }
                        }
                        Divider()
                    }
                }
            }
        }
        if (adm && items.isNotEmpty()) {
            val changes = edits.filter { (k, v) -> items.firstOrNull { it.s("key") == k }?.s("value") != v }
            Btn(if (changes.isEmpty()) "変更はありません" else "保存(${changes.size}件)", Modifier.fillMaxWidth(), Kind.PRIMARY, enabled = changes.isNotEmpty()) {
                run.run(onError = null) {
                    val r = api().post(sp(name) + "/properties", jsonOf("changes" to changes, "fingerprint" to d.str("fingerprint"))).obj()
                    edits.clear()
                    reload()
                    toast(if (r.bool("restart_needed")) "保存しました。再起動すると反映されます" else "保存しました")
                }
            }
        }
        val launch = d.o("launch")
        if (adm && launch.int("xmx_mb") != null && d.o("kind").s("runtime") != "native") {
            var xmx by remember(launch) { mutableStateOf(launch.int("xmx_mb").toString()) }
            Card {
                Title("起動の設定")
                Field(xmx, { xmx = it.filter(Char::isDigit) }, "最大メモリ(MB)", number = true)
                Muted("Java の場所などは PC の MCSM で変えてください。")
                Btn("保存", enabled = (xmx.toIntOrNull() ?: 0) >= 512) {
                    val x = xmx.toInt()
                    run.run("保存しました") { api().post(sp(name) + "/launch", jsonOf("xmx_mb" to x, "xms_mb" to minOf(x, launch.int("xms_mb") ?: 1024))); reload() }
                }
            }
        }
    }
}

// ================= ポート =================
@Composable
fun PortsTab(s: JsonObject) {
    val name = s.s("name")
    val (d, reload) = rememberLoad(name, setOf("ports"), name) { api().get(sp(name) + "/ports").obj() }
    val run = rememberRunner()
    val adm = can("admin")
    TabBody {
        if (d == null) { Loading(); return@TabBody }
        Card {
            SetRow("自動開放(UPnP)", "サーバーの状態に合わせて、ルーターのポートを開け閉めします。") {
                Toggle(d.bool("upnp"), enabled = adm) { on -> run.run("変えました") { api().post(sp(name) + "/ports", jsonOf("upnp" to on)); reload() } }
            }
        }
        Card {
            Title("使うポート")
            d.a("ports").map { it.obj() }.forEach { p ->
                val st = p.o("status")
                fun l(x: String?) = when (x) { "open" -> "開いている"; "error" -> "失敗"; "closed" -> "閉じている"; else -> "-" }
                Column {
                    Text("${p.s("name")}  ${p.int("port") ?: ""}/${p.s("proto")}", color = C.text, fontWeight = FontWeight.Bold)
                    Muted("IPv4 ${l(st.str("v4"))} ・ IPv6 ${l(st.str("v6"))}")
                }
                Divider()
            }
            d.str("error")?.takeIf { it.isNotBlank() }?.let { Muted(it, color = C.warn) }
        }
        Card {
            Title("外から入れるか")
            val ext = d.o("external")
            if (ext.isEmpty()) Muted("まだ確かめていません")
            listOf("v4" to "IPv4", "v6" to "IPv6").forEach { (k, l) ->
                ext[k]?.let { e -> val o = e.obj(); Muted("$l ${o.s("ip")} ${if (o.bool("ok")) "✅ 入れる" else "❌ 入れない"}", size = 13) }
            }
            if (adm) Btn("接続テスト", enabled = s.s("state") == "RUNNING") { run.run("確かめました") { api().post(sp(name) + "/ports/check"); reload() } }
            if (s.s("state") != "RUNNING") Muted("サーバーを起動してから確かめられます")
        }
        Muted("Windows ファイアウォールの設定は、PC の MCSM から行ってください(PC で管理者の確認が出るため)。")
    }
}
