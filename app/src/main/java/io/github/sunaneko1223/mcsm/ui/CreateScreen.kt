package io.github.sunaneko1223.mcsm.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sunaneko1223.mcsm.McsmApp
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

/** サーバーの種類(PC版・Web版と同じ)。 */
data class SType(val ed: String, val key: String, val label: String, val desc: String)

val TYPES = listOf(
    SType("je", "paper", "Paper", "軽くて速い定番(おすすめ)"), SType("je", "purpur", "Purpur", "Paperに細かい設定を増やしたもの"),
    SType("je", "vanilla", "Vanilla", "Mojang公式"), SType("je", "spigot", "Spigot", "CraftBukkitを軽くしたもの"),
    SType("je", "craftbukkit", "CraftBukkit", "プラグインの元祖"), SType("je", "fabric", "Fabric", "軽いModローダー"),
    SType("je", "forge", "Forge", "定番のModローダー"), SType("je", "neoforge", "NeoForge", "Forgeから分かれたもの"),
    SType("je", "quilt", "Quilt", "Fabricから分かれたもの"), SType("je", "legacy_fabric", "Legacy Fabric", "1.13以前用のFabric"),
    SType("je", "mohist", "Mohist", "Forge+プラグイン(更新停止)"), SType("je", "arclight", "Arclight", "Mod+プラグイン"),
    SType("je", "velocity", "Velocity", "プロキシ(おすすめ)"), SType("je", "bungeecord", "BungeeCord", "定番のプロキシ"),
    SType("be", "bds", "Bedrock", "Mojang公式の統合版サーバー"), SType("be", "pocketmine", "PocketMine-MP", "PHP製(更新停止)"),
    SType("be", "powernukkitx", "PowerNukkitX", "Java製の統合版サーバー"), SType("be", "waterdogpe", "WaterdogPE", "統合版用のプロキシ"),
)
private val AGREE = mapOf(
    "bds" to ("Minecraft 利用規約とプライバシーポリシー" to "https://www.minecraft.net/eula"),
    "powernukkitx" to ("PowerNukkitX のライセンス(LGPL-3.0)" to "https://github.com/PowerNukkitX/PowerNukkitX/blob/master/LICENSE"),
)
private val NO_AGREE = setOf("pocketmine", "waterdogpe", "velocity", "bungeecord")
private val NO_JAVA = setOf("bds", "pocketmine")
private val PROXY = setOf("velocity", "bungeecord", "waterdogpe")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateScreen() {
    val nav = LocalNav.current
    val run = rememberRunner()
    val ctx = LocalContext.current
    var ed by remember { mutableStateOf("je") }
    var type by remember { mutableStateOf("paper") }
    var defaults by remember { mutableStateOf<JsonObject?>(null) }
    var versions by remember { mutableStateOf<List<JsonObject>?>(null) }
    var version by remember { mutableStateOf("") }
    var snap by remember { mutableStateOf(false) }
    var java by remember { mutableStateOf<JsonObject?>(null) }
    var javaMsg by remember { mutableStateOf("") }
    var javaJob by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("") }
    var mem by remember { mutableStateOf("2048") }
    var players by remember { mutableStateOf("20") }
    var motd by remember { mutableStateOf("") }
    var agree by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf("") }
    var custom by remember { mutableStateOf<Prompt?>(null) }
    PromptDialog(custom) { custom = null }
    val be = ed == "be"

    LaunchedEffect(Unit) { runCatching { defaults = api().get("/create/defaults").obj() } }
    LaunchedEffect(ed, defaults) {
        port = (if (be) defaults?.int("port_be") ?: 19132 else defaults?.int("port") ?: 25565).toString()
        players = if (be) "10" else "20"
    }
    LaunchedEffect(type, snap) {
        versions = null
        version = ""
        runCatching {
            val v = api().get("/catalog/$type?snapshots=$snap").obj().a("versions").map { it.obj() }
            versions = v
            version = v.firstOrNull()?.s("id") ?: ""
        }.onFailure { err = it.message ?: "バージョンを読めませんでした"; versions = emptyList() }
    }
    LaunchedEffect(type, version, javaJob) {
        java = null
        if (type in NO_JAVA) { javaMsg = if (type == "pocketmine") "PocketMine 公式の PHP を一緒に入れます。" else "Java はいりません。"; return@LaunchedEffect }
        if (version.isEmpty() || javaJob != null) return@LaunchedEffect
        javaMsg = "Java を確かめています…"
        runCatching {
            val j = api().get("/java?version=${enc(version)}&type=$type").obj()
            val chosen = j.o("chosen")
            if (chosen.isNotEmpty()) { java = chosen; javaMsg = "Java ${chosen.int("major")} を使います。" }
            else { java = jsonOf("need" to (j.int("download_major") ?: 0)); javaMsg = "合う Java(${j.int("download_major") ?: j.s("required")})がありません。" }
        }.onFailure { javaMsg = it.message ?: "" }
    }
    LaunchedEffect(Unit) {
        McsmApp.instance.session.events.collect { e ->
            if (e.s("type") != "job") return@collect
            val j = e.o("job")
            if (j.s("id") == javaJob && j.s("state") != "running") { javaJob = null; if (j.s("state") != "done") err = j.s("message") }
            if (j.s("id") == job) {
                progress = "${j.s("stage")} ${j.int("percent") ?: 0}%"
                when (j.s("state")) {
                    "done" -> { nav.back(); nav.go(Route.Server(name.trim())) }
                    "running" -> {}
                    else -> { job = null; err = j.str("message") ?: "作れませんでした" }
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Header("新しいサーバー", back = { nav.back() })
        TabBody {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("Java版", ed == "je") { ed = "je"; type = "paper" }
                Chip("統合版", ed == "be") { ed = "be"; type = "bds" }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TYPES.filter { it.ed == ed }.forEach { t ->
                    val on = t.key == type
                    Column(
                        Modifier.width(160.dp).background(if (on) androidx.compose.ui.graphics.Color(0xFF13241E) else C.card, RoundedCornerShape(12.dp))
                            .border(1.dp, if (on) C.accent else C.line, RoundedCornerShape(12.dp)).clickable { type = t.key }.padding(10.dp),
                    ) {
                        Text(t.label, color = C.text, fontWeight = FontWeight.Bold)
                        Muted(t.desc, size = 11)
                    }
                }
            }
            Card {
                Title("バージョン")
                val vs = versions
                if (vs == null) Muted("読み込み中…") else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        vs.take(12).forEach { v ->
                            val id = v.s("id")
                            Chip(if (id == "latest") "最新" else id + if (v.bool("stable")) "" else "(開発版)", version == id) { version = id }
                        }
                        if (vs.none { it.s("id") == version } && version.isNotEmpty()) Chip("$version(番号で指定)", true) {}
                        if (type == "bds") Chip("番号を入力…", false) {
                            custom = Prompt("バージョン番号", "例: 1.21.50.07(参加する人のマイクラと同じに)") { v ->
                                if (Regex("^\\d+\\.\\d+\\.\\d+(\\.\\d+)?$").matches(v.trim())) version = v.trim() else err = "番号の形が正しくありません"
                            }
                        }
                    }
                }
                if (type !in setOf("bungeecord", "waterdogpe")) SetRow(if (type == "bds") "プレビュー版も表示" else "開発版も表示") { Toggle(snap) { snap = it } }
            }
            Card {
                Field(name, { name = it }, "サーバー名")
                if (type !in PROXY) Field(port, { port = it.filter(Char::isDigit) }, if (be) "ポート(UDP)" else "ポート", number = true)
                if (type != "bds") Field(mem, { mem = it.filter(Char::isDigit) }, "メモリ(MB)", number = true)
                Field(players, { players = it.filter(Char::isDigit) }, "最大人数", number = true)
                Field(motd, { motd = it }, if (be) "サーバー一覧に出る名前" else "説明(サーバー一覧で名前の下に出る文)")
            }
            Card {
                Title(if (type in NO_JAVA) "必要なもの" else "Java")
                Muted(if (javaJob != null) "Java をダウンロードしています…" else javaMsg, size = 13)
                val need = java?.int("need")
                if (need != null && need > 0 && javaJob == null) {
                    Btn("Java $need をダウンロード") { run.run { javaJob = api().post("/java/download", jsonOf("major" to need)).obj().o("job").s("id") } }
                }
            }
            val ag = AGREE[type] ?: if (type in NO_AGREE) null else ("Minecraft EULA(利用規約)" to "https://aka.ms/MinecraftEULA")
            if (ag != null) {
                Card {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(agree, { agree = it }, colors = CheckboxDefaults.colors(checkedColor = C.accent))
                        Text("${ag.first} を読んで、同意します", color = C.text, modifier = Modifier.weight(1f), fontSize = 13.sp)
                        SmallBtn("開く") { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ag.second))) }
                    }
                }
            }
            if (err.isNotEmpty()) Muted(err, color = C.danger, size = 13)
            if (job != null) Muted("作っています… $progress", color = C.accent, size = 13)
            Btn("作成", Modifier.fillMaxWidth(), Kind.PRIMARY, enabled = job == null) {
                err = ""
                val jv = java
                when {
                    name.isBlank() -> err = "サーバー名を入れてください"
                    ag != null && !agree -> err = "同意すると作成できます"
                    type !in NO_JAVA && (jv == null || jv.int("major") == null) -> err = "このままでは作成できません。Java をダウンロードしてください。"
                    version.isEmpty() -> err = "バージョンを選んでください"
                    else -> run.run(onError = { err = it.message ?: "作れませんでした" }) {
                        val p = port.toIntOrNull() ?: 25565
                        val m = mem.toIntOrNull() ?: 2048
                        val body = jsonOf(
                            "name" to name.trim(), "server_type" to type, "version" to version, "port" to p,
                            "xmx_mb" to m, "xms_mb" to minOf(1024, m), "max_players" to (players.toIntOrNull() ?: 20), "motd" to motd,
                            "eula" to true, "java_path" to jv?.str("path"), "java_major" to jv?.int("major"),
                            "prepare" to if (type == "spigot" || type == "craftbukkit") "build" else "",
                            "port_v6" to if (type == "bds" || type == "pocketmine") p + 1 else null,
                        )
                        job = api().post("/servers/create", body).obj().o("job").s("id")
                        progress = ""
                    }
                }
            }
        }
    }
}
