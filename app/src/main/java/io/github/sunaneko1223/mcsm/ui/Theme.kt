package io.github.sunaneko1223.mcsm.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// PC版と同じ色
object C {
    val bg = Color(0xFF0F1115)
    val panel = Color(0xFF15181E)
    val card = Color(0xFF1B1F27)
    val line = Color(0xFF262B35)
    val border = Color(0xFF3A4150)
    val text = Color(0xFFE6E8EC)
    val muted = Color(0xFFAAB3C2)
    val dim = Color(0xFF5B6475)
    val accent = Color(0xFF34D399)
    val blue = Color(0xFF60A5FA)
    val warn = Color(0xFFFBBF24)
    val danger = Color(0xFFF87171)
    val console = Color(0xFF0B0D10)
    val consoleText = Color(0xFFCFD6E0)
}

/** 状態 → (表示, 文字の色, 背景)。 */
fun stateStyle(state: String): Triple<String, Color, Color> = when (state) {
    "RUNNING" -> Triple("稼働中", C.accent, Color(0xFF123A2C))
    "STARTING" -> Triple("起動中", C.warn, Color(0xFF3D3214))
    "STOPPING" -> Triple("停止中…", C.warn, Color(0xFF3D3214))
    "CRASHED" -> Triple("クラッシュ", C.danger, Color(0xFF3D1A1A))
    "UNMANAGED" -> Triple("管理外", C.blue, Color(0xFF1A2A3D))
    else -> Triple("停止中", C.muted, Color(0xFF2A2F3A))
}

@Composable
fun McsmTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.accent,
            onPrimary = C.bg,
            secondary = C.blue,
            background = C.bg,
            onBackground = C.text,
            surface = C.card,
            onSurface = C.text,
            surfaceVariant = C.panel,
            onSurfaceVariant = C.muted,
            outline = C.border,
            error = C.danger,
        ),
        content = content,
    )
}
