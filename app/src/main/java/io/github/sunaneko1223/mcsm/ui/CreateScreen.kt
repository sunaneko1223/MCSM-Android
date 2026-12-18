package io.github.sunaneko1223.mcsm.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.ui.logic.CreateLogic
import io.github.sunaneko1223.mcsm.ui.logic.Logic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/** 作成の書きかけ。段を行き来しても残るよう、ここに持つ(サーバーの増減で画面が作り直されても消えない: needsFullRender は create を見ない)。 */
class Wiz(val scope: CoroutineScope) {
    var step by mutableStateOf(0)
    var mode by mutableStateOf("beginner")
    var ed by mutableStateOf("je")
    var type by mutableStateOf("paper")
    var prepare by mutableStateOf("")
    var loader by mutableStateOf("")
    var name by mutableStateOf("")
    var motd by mutableStateOf("")
    var players by mutableStateOf("10")
    var icon by mutableStateOf("") // PNG(base64)
    var iconBmp by mutableStateOf<Bitmap?>(null)
    var version by mutableStateOf("")
    var versions by mutableStateOf<List<JsonObject>?>(null)
    var versionsKey = ""
    var snap by mutableStateOf(false)
    var mem by mutableStateOf("2048")
    var memTouched = false
    var port by mutableStateOf("25565")
    var port6 by mutableStateOf("25566")
    var portEd = ""
    var php by mutableStateOf("8.2")
    var jvm by mutableStateOf("")
    var agree by mutableStateOf(false)
    var java by mutableStateOf<Pair<String, Int>?>(null)
    var javaInfo by mutableStateOf<JsonObject?>(null)
    var javaErr by mutableStateOf(false)
    var javaKey = ""
    var javaTick by mutableStateOf(0)
    var javaJob by mutableStateOf<JsonObject?>(null) // id・percent・stage
    var autoTried = false
    var job by mutableStateOf<JsonObject?>(null)
    var err by mutableStateOf("")
    var creating by mutableStateOf(false) // 二度押しで POST が 2 回飛ばないように
    var defaults by mutableStateOf<JsonObject?>(null)

    val adv get() = mode == "advanced"
    val isProxy get() = type in CreateLogic.PROXY
    val rt get() = CreateLogic.runtime(type)
    val playersN get() = maxOf(1, players.toIntOrNull() ?: 1)

    fun pickType(k: String) {
        if (k == type) return
        type = k; version = ""; versions = null; versionsKey = ""; javaInfo = null; java = null; javaKey = ""; loader = ""; agree = false
        prepare = if (CreateLogic.needsPrepare(k)) "build" else ""
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateScreen() {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val w = remember { Wiz(scope) }
    val online = LocalOnline.current
    LaunchedEffect(Unit) { runCatching { w.defaults = api().get("/create/defaults").obj() } }
    Column(Modifier.fillMaxSize()) {
        Header("サーバーを作成", back = { nav.back() })
        // 作っている間は、段の表示も戻る・次へもない(PC では続き、作業の帯にも出る)
        if (w.job != null) { TabScroll { FollowCard(w) }; return@Column }
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CreateLogic.STEPS.forEachIndexed { i, t ->
                Text("${i + 1}. $t", color = if (i == w.step) C.accent else if (i < w.step) C.text else C.muted, fontSize = 11.sp, fontWeight = if (i == w.step) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
            }
        }
        Column(Modifier.weight(1f)) {
            TabScroll {
                when (w.step) {
                    0 -> PickStep(w)
                    1 -> ServerStep(w)
                    2 -> LaunchStep(w)
                    else -> ConfirmStep(w)
                }
                if (w.err.isNotEmpty()) Muted(w.err, color = C.danger, size = 13)
            }
        }
        Row(Modifier.fillMaxWidth().background(C.panel).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (w.step > 0) Btn("戻る") { w.err = ""; w.step-- }
            Row(Modifier.weight(1f)) {}
            if (w.step < 3) Btn("次へ", kind = Kind.PRIMARY) { next(w) }
            else Btn("作成", kind = Kind.PRIMARY, enabled = online && canCreate(w)) { create(w) }
        }
    }
}

private fun canCreate(w: Wiz) = !w.creating && (CreateLogic.agreement(w.type) == null || w.agree) && (w.rt != "java" || (w.java != null && w.javaJob == null))

private fun next(w: Wiz) {
    w.err = ""
    // 段 0 では、バージョンはまだ決まらない(段 2 で選ぶ)ので、あとで決めるという印を渡す
    val e = Logic.nextStep(w.step, mapOf("type" to if (CreateLogic.edition(w.type) == w.ed) w.type else "", "version" to if (w.step == 0) "latest" else w.version, "name" to w.name))
    if (e != null) { w.err = e; return }
    if (w.step == 2) {
        val p = launchProblem(w)
        if (p != null) { w.err = p; return }
    }
    w.step++
}

private fun launchProblem(w: Wiz): String? {
    if (w.version.isEmpty()) return "バージョンを選んでください(一覧の読み込みに失敗した場合は、少し待ってから選び直してください)。"
    if (w.rt != "native" && (w.mem.toIntOrNull() ?: 0) < 512) return "メモリは 512 MB 以上にしてください。"
    if (!w.isProxy && (w.port.toIntOrNull() ?: 0) !in 1..65535) return "ポートは 1〜65535 の数で入れてください。"
    return null
}

// ---------- 1. サーバーを選択 ----------
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PickStep(w: Wiz) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Muted("作り方")
        Chip("初心者向け", w.mode == "beginner") { w.mode = "beginner" }
        Chip("上級者向け", w.mode == "advanced") { w.mode = "advanced" }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Chip("Java版", w.ed == "je") { w.ed = "je"; if (CreateLogic.edition(w.type) != "je") w.pickType("") }
        Chip("統合版", w.ed == "be") { w.ed = "be"; if (CreateLogic.edition(w.type) != "be") w.pickType("") }
    }
    CreateLogic.catalog(w.ed).forEach { sec ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Text(sec.head, color = C.text, fontWeight = FontWeight.Bold); Muted(sec.desc) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                sec.items.forEach { t ->
                    val on = t.key == w.type
                    Column(
                        Modifier.width(150.dp).background(if (on) androidx.compose.ui.graphics.Color(0xFF13241E) else C.card, RoundedCornerShape(12.dp))
                            .border(1.dp, if (on) C.accent else C.line, RoundedCornerShape(12.dp)).clickable { w.pickType(t.key) }.padding(10.dp),
                    ) { Text(t.name, color = C.text, fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
    val sel = CreateLogic.kind(w.type)
    if (sel != null && CreateLogic.edition(w.type) == w.ed) {
        Muted("選択中: ${sel.name} ― ${sel.tip}", size = 13)
        if (CreateLogic.needsPrepare(w.type)) Card {
            Title("${sel.name} の用意のしかた")
            Muted("${sel.name} は公式から jar が配られていないため、どちらかの方法で用意します。")
            CreateLogic.PREPARE.forEach { (k, v) ->
                Row(Modifier.clickable { w.prepare = k }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(w.prepare == k, { w.prepare = k }, colors = RadioButtonDefaults.colors(selectedColor = C.accent))
                    Column { Text(v.first, color = C.text, fontWeight = FontWeight.Bold); Muted(v.second) }
                }
            }
        }
    } else Muted("種類を選んでください。", size = 13)
}

// ---------- 2. サーバー設定 ----------
@Composable
private fun ServerStep(w: Wiz) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val png = withContext(Dispatchers.Default) { squarePng(ctx, uri) }
            if (png == null) w.err = "画像ファイルを選んでください。" else {
                w.icon = png; w.err = ""
                val b = Base64.decode(png, Base64.DEFAULT); w.iconBmp = BitmapFactory.decodeByteArray(b, 0, b.size)
            }
        }
    }
    Card {
        Field(w.name, { w.name = it; w.err = "" }, "サーバー名")
        Muted("例: サバイバル鯖")
        if (!w.isProxy) {
            Field(w.motd, { w.motd = it }, "説明(MOTD)")
            Muted(if (w.type in setOf("bds", "pocketmine", "powernukkitx")) "サーバー一覧に出る名前" else "サーバー一覧で名前の下に出る文。空なら「名前 (MCSM)」")
            Field(w.players, { w.players = it.filter(Char::isDigit).take(4); w.memTouched = false }, "最大人数", number = true)
        }
        Text("アイコン", color = C.text, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            w.iconBmp?.let { Image(it.asImageBitmap(), "アイコンの見本", Modifier.size(64.dp)) } ?: Muted("なし")
            Btn("画像を選ぶ…") { pick.launch("image/*") }
            Btn("外す", enabled = w.icon.isNotEmpty()) { w.icon = ""; w.iconBmp = null }
        }
    }
    if (w.isProxy) Muted("プロキシは MOTD・最大人数を自分の設定ファイルで決めるので、名前とアイコンだけです。")
}
