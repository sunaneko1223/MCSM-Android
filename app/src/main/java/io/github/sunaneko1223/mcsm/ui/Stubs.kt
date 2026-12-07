package io.github.sunaneko1223.mcsm.ui

import androidx.compose.runtime.Composable
import kotlinx.serialization.json.JsonObject

// 仮(あとで本物に置き換える)
data class SType(val ed: String, val key: String, val label: String, val desc: String)
val TYPES = listOf(SType("je", "paper", "Paper", ""))
@Composable fun PlayersTab(s: JsonObject) {}
@Composable fun WorldsTab(s: JsonObject) {}
@Composable fun PluginsTab(s: JsonObject) {}
@Composable fun PacksTab(s: JsonObject) {}
@Composable fun BackupsTab(s: JsonObject) {}
@Composable fun SchedulesTab(s: JsonObject) {}
@Composable fun MonitorTab(s: JsonObject) {}
@Composable fun SettingsTab(s: JsonObject) {}
@Composable fun PortsTab(s: JsonObject) {}
@Composable fun CreateScreen() {}
@Composable fun RemoteScreen() {}
@Composable fun AppSettingsScreen() {}
@Composable fun PcsScreen() {}
@Composable fun NotifyScreen() {}
@Composable fun JavaScreen() {}
