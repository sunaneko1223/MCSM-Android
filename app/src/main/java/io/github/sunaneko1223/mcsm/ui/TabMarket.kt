package io.github.sunaneko1223.mcsm.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.enc
import io.github.sunaneko1223.mcsm.data.int
import io.github.sunaneko1223.mcsm.data.jsonOf
import io.github.sunaneko1223.mcsm.data.o
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.data.str
import kotlinx.serialization.json.JsonObject

private val SOURCES = mapOf("modrinth" to "Modrinth", "hangar" to "Hangar", "poggit" to "Poggit(保管庫)", "curseforge" to "CurseForge")
private const val PAGE = 20

/** 「探して入れる」。左の一覧から選ぶと、入れるバージョンと前提のものを選べる。入れると決めたら onInstall(仕事の id)。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MarketDialog(server: String, d: JsonObject, srcs: List<String>, mods: Boolean, word: String, onClose: () -> Unit, onInstall: (String) -> Unit) {
    val w = if (mods) "&which=mods" else ""
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    val uri = LocalUriHandler.current
    val poggit = srcs.joinToString() == "poggit"
    var src by remember { mutableStateOf(srcs.firstOrNull() ?: "modrinth") }
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf("downloads") }
    val results = remember { mutableStateListOf<JsonObject>() }
    var more by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var cur by remember { mutableStateOf<JsonObject?>(null) }
    var rel by remember { mutableStateOf<JsonObject?>(null) }
    var verIdx by remember { mutableStateOf(0) }
    var verMenu by remember { mutableStateOf(false) }
    val deps = remember { mutableStateMapOf<String, Boolean>() }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    ConfirmDialog(confirm) { confirm = null }

    fun search(reset: Boolean) {
        if (busy && !reset) return
        if (reset) { results.clear(); searched = false }
        busy = true
        val offset = results.size
        scope.go(toast) {
            try {
                val r = api().get(sp(server) + "/market/search?source=$src&q=${enc(query.trim())}&sort=$sort&offset=$offset$w").obj().a("results").map { it.obj() }
                results.addAll(r); more = r.size >= PAGE; searched = true
            } finally { busy = false }
        }
    }
    fun pickOne(p: JsonObject) {
        cur = p; rel = null; verIdx = 0; deps.clear()
        scope.go(toast) {
            val r = api().get(sp(server) + "/market/releases?source=${enc(p.s("source"))}&project_id=${enc(p.s("id"))}$w").obj()
            if (cur !== p) return@go
            rel = r
            val best = r.o("best").str("version")
            verIdx = r.a("releases").indexOfFirst { it.obj().s("version") == best }.coerceAtLeast(0)
        }
    }
    androidx.compose.runtime.LaunchedEffect(src, sort) { search(true) }

    AlertDialog(
        onDismissRequest = onClose, containerColor = C.card, title = { Text("${word}を探して入れる") },
        confirmButton = { TextButton(onClose) { Text("閉じる", color = C.accent) } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val p = cur
                if (p == null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        srcs.forEach { k -> Chip(SOURCES[k] ?: k, src == k) { src = k } }
                        Chip("人気順", sort == "downloads") { sort = "downloads" }
                        Chip(if (poggit) "名前順" else "新しい順", sort == "newest") { sort = "newest" }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Field(query, { query = it }, "${word}を検索(空なら人気のもの)", Modifier.weight(1f), onDone = { search(true) })
                        SmallBtn("検索", enabled = !busy) { search(true) }
                    }
                    if (src == "poggit") Muted("Poggit は保管庫(新しい更新なし)。このサーバーの PocketMine で動くものだけ出します。", color = C.warn)
                    if (searched && results.isEmpty()) Empty("見つかりませんでした(このサーバーのバージョンに対応したものだけを出しています)")
                    if (!searched) Loading()
                    results.forEach { r ->
                        Column(Modifier.fillMaxWidth().clickable { pickOne(r) }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(r.s("title") + if (r.bool("installed")) "(導入済み)" else "", color = C.text, fontWeight = FontWeight.Bold)
                            Muted("${r.s("author")} ・ ${r.int("downloads") ?: 0} DL", maxLinesOne = true)
                            Muted(r.s("description").take(90), maxLinesOne = true)
                            Divider()
                        }
                    }
                    if (more) SmallBtn("もっと見る", enabled = !busy) { search(false) }
                } else Detail(p, rel, verIdx, verMenu, deps, { verMenu = it }, { verIdx = it }, { cur = null },
                    page = p.s("page_url").takeIf { it.startsWith("http://") || it.startsWith("https://") }?.let { u -> { uri.openUri(u) } },
                ) { r ->
                    val targets = listOf(mapOf("source" to p.s("source"), "id" to p.s("id"), "title" to p.s("title"), "version" to r.s("version"))) +
                        r.a("dependencies").map { it.obj() }.filter { it.s("id").isNotEmpty() && deps[it.s("id")] == true }.map { mapOf("source" to it.s("source"), "id" to it.s("id"), "title" to it.s("title")) }
                    confirm = Confirm("${word}を入れる", "次の${word}を入れます。\n" + targets.joinToString("\n") { "・" + (it["title"] ?: it["id"]) }, "入れる", false) {
                        scope.go(toast) {
                            val j = api().post(sp(server) + "/market/install", jsonOf("targets" to targets, *(if (mods) arrayOf<Pair<String, Any?>>("which" to "mods") else emptyArray()))).obj()
                            onInstall(j.o("job").s("id"))
                        }
                    }
                }
            }
        },
    )
    androidx.compose.runtime.LaunchedEffect(rel, verIdx) { // 前提のものは、必須のものを初めからオンにする(Hangar のものは手動)
        deps.clear()
        rel?.a("releases")?.getOrNull(verIdx)?.obj()?.a("dependencies")?.map { it.obj() }?.forEach { x ->
            if (x.s("id").isNotEmpty()) deps[x.s("id")] = x.bool("required") && x.s("source") != "hangar"
        }
    }
}

@Composable
private fun Detail(
    p: JsonObject, rel: JsonObject?, verIdx: Int, verMenu: Boolean, deps: MutableMap<String, Boolean>,
    setMenu: (Boolean) -> Unit, setIdx: (Int) -> Unit, back: () -> Unit, page: (() -> Unit)?, install: (JsonObject) -> Unit,
) {
    SmallBtn("← 一覧へ", onClick = back)
    Title(p.s("title"))
    Muted(p.s("description"))
    val rs = rel?.a("releases")?.map { it.obj() }
    if (rel == null) { Muted("バージョンを調べています…"); return }
    if (rs.isNullOrEmpty()) { Muted("このサーバーのバージョン(${rel.str("mc_version") ?: "不明"})に対応したバージョンがありません。"); return }
    val best = rel.o("best").str("version")
    fun label(x: JsonObject) = x.s("version") + (if (x.bool("stable")) "" else "(開発版)") + if (x.s("version") == best) "(おすすめ)" else ""
    val r = rs.getOrElse(verIdx) { rs.first() }
    Muted("入れるバージョン")
    Box {
        SmallBtn(label(r) + " ▾") { setMenu(true) }
        DropdownMenu(verMenu, { setMenu(false) }) { rs.forEachIndexed { i, x -> DropdownMenuItem({ Text(label(x)) }, { setMenu(false); setIdx(i) }) } }
    }
    if (!r.bool("installable")) Muted("このバージョンはファイルが外部サイトにあるため、自動では入れられません。「配布ページを開く」から入れてください。", color = C.warn)
    else {
        Muted("ファイル: ${r.s("filename")}" + if (r.bool("stable")) "" else "\n開発版です。不安定な場合があります。")
        val ds = r.a("dependencies").map { it.obj() }.filter { it.s("id").isNotEmpty() }
        if (ds.isNotEmpty()) Muted("前提プラグイン(一緒に入れる)")
        ds.forEach { x ->
            val hg = x.s("source") == "hangar" // Hangar のものは手動で入れてもらう
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Toggle(deps[x.s("id")] == true, enabled = !hg) { deps[x.s("id")] = it }
                Text(x.s("title") + if (x.bool("required")) (if (hg) "(必須・手動で入れてください)" else "(必須)") else "(任意)", color = C.text)
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        page?.let { SmallBtn("配布ページを開く", onClick = it) }
        if (r.bool("installable")) Btn("入れる", kind = Kind.PRIMARY) { install(r) }
    }
}
