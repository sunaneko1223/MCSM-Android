package io.github.sunaneko1223.mcsm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.enc
import io.github.sunaneko1223.mcsm.data.int
import io.github.sunaneko1223.mcsm.data.jsonOf
import io.github.sunaneko1223.mcsm.data.o
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.data.str
import io.github.sunaneko1223.mcsm.ui.logic.CreateLogic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive

private const val LOG_MAX = 200_000

/** 作っているところ: 段階と進み具合(BuildTools のときは、段の流れと出力)。画面を閉じても PC では続き、作業の帯にも出る。 */
@Composable
fun FollowCard(w: Wiz) {
    val nav = LocalNav.current
    val toast = LocalToast.current
    val online = LocalOnline.current
    val job0 = w.job ?: return
    val id = job0.s("id")
    var cur by remember { mutableStateOf(job0) }
    var fin by remember { mutableStateOf<kotlinx.serialization.json.JsonObject?>(null) }
    var log by remember { mutableStateOf("") }
    var secs by remember { mutableStateOf(0) }
    var cancelling by remember { mutableStateOf(false) }
    var made by remember { mutableStateOf(false) }
    val name = w.name.trim()
    // ビルドの出力の増えた分(WebSocket)
    OnEvent { e ->
        if (e.s("type") != "job") return@OnEvent
        val j = e.o("job")
        if (j.s("id").isNotEmpty() && j.s("id") != id) return@OnEvent
        val lines = j.a("lines").mapNotNull { (it as? JsonPrimitive)?.content }
        if (lines.isNotEmpty()) log = (log + lines.joinToString("\n") + "\n").takeLast(LOG_MAX)
    }
    LaunchedEffect(id) { while (fin == null) { delay(1000); secs++ } }
    LaunchedEffect(id) {
        val j = watchJob(id) { cur = it }
        if (j.s("state") == "left") return@LaunchedEffect
        if (j.s("state") == "done") {
            if (w.icon.isNotEmpty()) try { api().post("/servers/${enc(name)}/icon", jsonOf("png_base64" to w.icon)) } catch (e: CancellationException) { throw e } catch (e: Exception) { toast("アイコンは保存できませんでした: ${e.message}") }
            made = true
        }
        fin = j
    }
    val x = fin ?: cur
    val state = fin?.s("state")
    Card {
        Text(
            when {
                made -> "作成しました!"
                state == "cancelled" -> "取り消しました。途中まで作ったファイルは片付けました。"
                state == "unknown" -> "状態が分かりません。作業の帯かサーバー一覧で確かめてください。"
                state != null && x.s("code") == "mirror_missing" -> "ミラーサイトにこのバージョンがありません"
                state != null -> "作成に失敗しました"
                cancelling -> "取り消しています…"
                else -> x.s("stage").ifEmpty { "準備中…" }
            },
            color = if (state != null && !made && state != "cancelled" && state != "unknown" && x.s("code") != "mirror_missing") C.danger else C.text,
            fontWeight = FontWeight.Bold, fontSize = 16.sp,
        )
        LinearProgressIndicator({ (if (made) 100 else x.int("percent") ?: 0) / 100f }, Modifier.fillMaxWidth(), color = C.accent, trackColor = C.line)
        if (x.bool("build")) {
            Muted("経過 ${secs / 60}:${(secs % 60).toString().padStart(2, '0')}")
            val step = x.int("step") ?: 0
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Column { CreateLogic.BUILD_STEPS.forEachIndexed { i, n -> Text("${if (i < step) "✓" else if (i == step) "●" else "○"} $n", color = if (i == step) C.text else C.muted, fontSize = 12.sp) } } }
            val sc = rememberScrollState()
            LaunchedEffect(log) { sc.scrollTo(sc.maxValue) }
            SelectionContainer { Text(log, Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(sc), color = C.consoleText, fontSize = 11.sp, fontFamily = FontFamily.Monospace) }
        }
        if (state == null) Muted("この画面を閉じても、作成は PC で続きます(作業の帯で見られます)。")
        fin?.str("message")?.takeIf { it.isNotEmpty() && !made }?.let { Muted(it, color = C.danger, size = 13) }
        if (state == null) Btn("作成を取り消す", kind = Kind.DANGER, enabled = online && !cancelling) {
            cancelling = true
            w.scope.launch { try { api().post("/jobs/$id/cancel", jsonOf()) } catch (e: CancellationException) { throw e } catch (e: Exception) { toast(e.message ?: "取り消せませんでした") } }
        }
        if (made) Btn("サーバーの画面を開く", kind = Kind.PRIMARY) { nav.back(); nav.go(Route.Server(name)) }
        else if (state != null) {
            Btn("確認に戻る") { w.job = null; w.step = 3 }
            if (x.s("code") == "mirror_missing") {
                Btn("バージョンを選び直す") { w.job = null; w.step = 2 }
                Btn("ビルドする(数分〜十数分)", kind = Kind.PRIMARY, enabled = online) { w.prepare = "build"; w.job = null; w.step = 3; create(w) }
            }
        }
    }
}
