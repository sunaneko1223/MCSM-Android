package io.github.sunaneko1223.mcsm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.sunaneko1223.mcsm.data.ApiException
import io.github.sunaneko1223.mcsm.data.o
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.data.strs
import io.github.sunaneko1223.mcsm.ui.logic.Logic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject

/** 保存の結果。Theirs は「相手の内容を読み直す」(呼んだ側が読み直して、自分の入力は捨てる)。 */
enum class SaveResult { Saved, NoChange, Theirs, Cancelled, Failed }

/** 問い合わせの答え。index は押したボタン(0 から)、閉じたら -1。 */
class Answer(val index: Int, val values: List<String>, val checked: Boolean)

/** 保存まわりの画面(競合・入力の問題・確認)を、処理の途中から開いて答えを待つ入れ物。SaveHost を同じ画面に置く。 */
class SaveUi(val labels: Map<String, String>, val toast: (String) -> Unit) {
    class Ask(
        val title: String, val lines: List<String>, val buttons: List<Pair<String, Boolean>>,
        val fields: List<Pair<String, String>>, val toggle: String?, val conflict: Boolean,
    ) { val result = CompletableDeferred<Answer>() }

    var pending by mutableStateOf<Ask?>(null)
        private set
    private val gate = Mutex() // 同時に 2 つ聞かない: 後からの問い合わせは、前の答えが出るまで待つ

    /** buttons は (文字, 危ない操作か)。fields は (名前, 初めの値)。待っている間に画面が閉じたら、そのまま止まる。 */
    suspend fun ask(
        title: String, lines: List<String>, buttons: List<Pair<String, Boolean>>,
        fields: List<Pair<String, String>> = emptyList(), toggle: String? = null, conflict: Boolean = false,
    ): Answer {
        gate.withLock {
            val a = Ask(title, lines, buttons, fields, toggle, conflict)
            pending = a
            try {
                return a.result.await()
            } finally {
                if (pending === a) pending = null
            }
        }
    }

    suspend fun confirm(title: String, text: String, ok: String, danger: Boolean = false): Boolean =
        ask(title, listOf(text), listOf(ok to danger)).index == 0

    /** 1 行入れてもらう。やめたら null。 */
    suspend fun text(title: String, label: String, initial: String = "", ok: String = "OK"): String? {
        val r = ask(title, emptyList(), listOf(ok to false), listOf(label to initial))
        return if (r.index == 0) r.values[0] else null
    }
}

@Composable
fun rememberSaveUi(labels: Map<String, String> = emptyMap()): SaveUi {
    val toast by rememberUpdatedState(LocalToast.current)
    return remember(labels) { SaveUi(labels) { toast(it) } }
}

@Composable
fun SaveHost(ui: SaveUi) {
    val a = ui.pending ?: return
    var values by remember(a) { mutableStateOf(a.fields.map { it.second }) }
    var checked by remember(a) { mutableStateOf(false) }
    fun done(i: Int) { a.result.complete(Answer(i, values, checked)) }
    if (a.conflict) { ConflictDialog(a.title, a.lines, ::done); return }
    AlertDialog(
        onDismissRequest = { done(-1) }, containerColor = C.card, title = { Text(a.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                a.lines.forEach { Text(it, color = C.text) }
                a.fields.forEachIndexed { i, (label, _) -> Field(values[i], { v -> values = values.toMutableList().also { it[i] = v } }, label) }
                a.toggle?.let { t -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { Toggle(checked) { checked = it }; Text(t, color = C.text) } }
            }
        },
        confirmButton = { Row { a.buttons.forEachIndexed { i, (t, danger) -> TextButton({ done(i) }) { Text(t, color = if (danger) C.danger else C.accent) } } } },
        dismissButton = { TextButton({ done(-1) }) { Text("キャンセル", color = C.muted) } },
    )
}

/** 「ほかの人が先に変えました」: 0 = 相手の内容を見る、1 = 上書きする、閉じたら -1。 */
@Composable
fun ConflictDialog(title: String, lines: List<String>, onPick: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = { onPick(-1) }, containerColor = C.card, title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { lines.forEach { Text("・$it", color = C.text) } } },
        confirmButton = { Row { TextButton({ onPick(0) }) { Text("相手の内容を見る", color = C.accent) }; TextButton({ onPick(1) }) { Text("上書きする", color = C.danger) } } },
        dismissButton = { TextButton({ onPick(-1) }) { Text("キャンセル", color = C.muted) } },
    )
}

fun errText(e: Exception): String = when (e) {
    is ApiException -> e.message ?: "エラー"
    is java.io.IOException -> "PC につながりません(${e.message ?: "通信エラー"})"
    else -> e.message ?: "エラー"
}

/**
 * 設定のまとまりを保存する(変えた項目と元の値を送る)。何も変えていなければ送らない。
 * 409: 項目の競合は ConflictDialog(上書きは force で 1 回だけ送り直す)、ファイルが外で変わったときは読み直し、それ以外はその文言。
 */
suspend fun saveEdit(
    path: String, orig: Map<String, Any?>, edit: Map<String, Any?>, wrap: Boolean, ui: SaveUi, method: String = "POST",
): SaveResult {
    val (changes, base) = Logic.changedOnly(orig, edit)
    if (changes.isEmpty()) { ui.toast("変更はありません"); return SaveResult.NoChange }
    suspend fun send(force: Boolean) {
        val body = Logic.saveBody(changes, base, wrap, force)
        if (method == "PUT") api().put(path, body) else api().post(path, body)
    }
    try {
        send(false)
        return SaveResult.Saved
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        when (Logic.conflictKind(e.status, e.body)) {
            null -> return failed(e, ui)
            Logic.ConflictKind.OTHER -> { ui.toast(e.message ?: "エラー"); return SaveResult.Failed }
            Logic.ConflictKind.FILE -> {
                // 読み直すのは「読み込み直す」を押したときだけ(閉じたら何もしない)
                val r = ui.ask("設定ファイルが変更されています", listOf("設定ファイルが外で変更されています。読み込み直してください。"), listOf("読み込み直す" to false))
                return if (r.index == 0) SaveResult.Theirs else SaveResult.Cancelled
            }
            Logic.ConflictKind.FIELDS -> {
                val det = (e.body ?: JsonObject(emptyMap())).o("detail")
                val now = System.currentTimeMillis() / 1000
                val lines = det.strs("keys").map { k -> Logic.conflictLine(k, ui.labels[k] ?: k, det["last"] as? JsonObject, changes, now) }
                when (ui.ask("ほかの人が先に変えました", lines, listOf("相手の内容を見る" to false, "上書きする" to true), conflict = true).index) {
                    0 -> return SaveResult.Theirs
                    1 -> {}
                    else -> return SaveResult.Cancelled
                }
            }
        }
    } catch (e: Exception) {
        ui.toast(errText(e)); return SaveResult.Failed
    }
    // 「上書きする」: force で、もう 1 回だけ
    return try {
        send(true); SaveResult.Saved
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        failed(e, ui)
    } catch (e: Exception) {
        ui.toast(errText(e)); SaveResult.Failed
    }
}

/** 入力の問題(400)は項目ごとに並べ、それ以外は文言を出す。 */
private suspend fun failed(e: ApiException, ui: SaveUi): SaveResult {
    val d = (e.body ?: JsonObject(emptyMap())).o("detail")
    if (e.status == 400 && d.isNotEmpty()) {
        ui.ask("入力に問題があります", d.map { (k, v) -> "${ui.labels[k] ?: k}: ${(v as? kotlinx.serialization.json.JsonPrimitive)?.content ?: v}" }, listOf("OK" to false))
    } else ui.toast(e.message ?: "エラー")
    return SaveResult.Failed
}
