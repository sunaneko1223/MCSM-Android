package io.github.sunaneko1223.mcsm.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sunaneko1223.mcsm.data.ApiException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 画面の下に短いお知らせを出す。 */
val LocalToast = compositionLocalOf<(String) -> Unit> { {} }

/** PC と話す処理を走らせる。失敗したらお知らせに出す。 */
class Runner(private val scope: CoroutineScope, private val toast: (String) -> Unit) {
    fun run(ok: String? = null, onError: ((Exception) -> Unit)? = null, block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
                if (ok != null) toast(ok)
            } catch (e: ApiException) {
                onError?.invoke(e) ?: toast(e.message ?: "エラー")
            } catch (e: java.io.IOException) {
                onError?.invoke(e) ?: toast("PC につながりません(${e.message ?: "通信エラー"})")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                onError?.invoke(e) ?: toast(e.message ?: "エラー")
            }
        }
    }
}

@Composable
fun rememberRunner(): Runner {
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    return remember(scope) { Runner(scope, toast) }
}

@Composable
fun Card(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(12.dp), onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier
            .fillMaxWidth()
            .background(C.card, shape)
            .border(1.dp, C.line, shape)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
fun Title(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = C.text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier, size: Int = 12, color: Color = C.muted) {
    Text(text, modifier, color = color, fontSize = size.sp)
}

@Composable
fun Pill(text: String, fg: Color, bg: Color) {
    Text(
        text,
        Modifier.background(bg, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 1.dp),
        color = fg,
        fontSize = 11.sp,
    )
}

@Composable
fun StatePill(state: String, label: String? = null) {
    val (t, fg, bg) = stateStyle(state)
    Pill(label ?: t, fg, bg)
}

enum class Kind { PRIMARY, NORMAL, DANGER }

@Composable
fun Btn(text: String, modifier: Modifier = Modifier, kind: Kind = Kind.NORMAL, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    if (kind == Kind.PRIMARY) {
        Button(
            onClick, modifier.heightIn(min = 44.dp), enabled = enabled, shape = shape,
            colors = ButtonDefaults.buttonColors(containerColor = C.accent, contentColor = C.bg),
            contentPadding = PaddingValues(horizontal = 14.dp),
        ) { Text(text, fontWeight = FontWeight.Bold) }
    } else {
        OutlinedButton(
            onClick, modifier.heightIn(min = 44.dp), enabled = enabled, shape = shape,
            border = BorderStroke(1.dp, if (kind == Kind.DANGER) Color(0xFF5B2A2A) else C.border),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = if (kind == Kind.DANGER) C.danger else C.text),
            contentPadding = PaddingValues(horizontal = 14.dp),
        ) { Text(text, fontWeight = FontWeight.Bold) }
    }
}

@Composable
fun SmallBtn(text: String, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(
        onClick, Modifier.heightIn(min = 36.dp), enabled = enabled, shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, C.border),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = if (danger) C.danger else C.text),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
    ) { Text(text, fontSize = 13.sp) }
}

@Composable
fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    number: Boolean = false,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    onDone: (() -> Unit)? = null,
) {
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = singleLine,
        enabled = enabled,
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = when {
                password -> KeyboardType.Password
                number -> KeyboardType.Number
                else -> KeyboardType.Text
            },
            imeAction = if (onDone != null) androidx.compose.ui.text.input.ImeAction.Done else androidx.compose.ui.text.input.ImeAction.Default,
        ),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onDone?.invoke() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = C.accent, unfocusedBorderColor = C.border,
            focusedContainerColor = C.card, unfocusedContainerColor = C.card,
        ),
        shape = RoundedCornerShape(10.dp),
    )
}

/** 名前と説明が左、スイッチなどが右の1行(PC版のアプリ設定と同じ)。 */
@Composable
fun SetRow(title: String, desc: String = "", onClick: (() -> Unit)? = null, right: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = C.text, fontWeight = FontWeight.Bold)
            if (desc.isNotEmpty()) Muted(desc)
        }
        right()
    }
}

@Composable
fun Divider() = HorizontalDivider(color = C.line)

@Composable
fun Toggle(checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Switch(
        checked, onChange, enabled = enabled,
        colors = SwitchDefaults.colors(checkedTrackColor = C.accent, checkedThumbColor = Color.White, uncheckedTrackColor = C.border),
    )
}

/** 「〜しますか?」の確認。 */
class Confirm(val title: String, val text: String, val ok: String = "OK", val danger: Boolean = false, val action: () -> Unit)

@Composable
fun ConfirmDialog(c: Confirm?, onDismiss: () -> Unit) {
    if (c == null) return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(c.title) },
        text = { Text(c.text) },
        confirmButton = {
            TextButton({ onDismiss(); c.action() }) { Text(c.ok, color = if (c.danger) C.danger else C.accent) }
        },
        dismissButton = { TextButton(onDismiss) { Text("キャンセル", color = C.muted) } },
        containerColor = C.card,
    )
}

/** 1行入れてもらう(理由・名前など)。 */
class Prompt(val title: String, val label: String, val initial: String = "", val ok: String = "OK", val action: (String) -> Unit)

@Composable
fun PromptDialog(p: Prompt?, onDismiss: () -> Unit) {
    if (p == null) return
    var v by remember(p) { mutableStateOf(p.initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(p.title) },
        text = { Field(v, { v = it }, p.label) },
        confirmButton = { TextButton({ onDismiss(); p.action(v) }) { Text(p.ok, color = C.accent) } },
        dismissButton = { TextButton(onDismiss) { Text("キャンセル", color = C.muted) } },
        containerColor = C.card,
    )
}

@Composable
fun Empty(text: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) { Muted(text, size = 13) }
}
