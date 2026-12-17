package io.github.sunaneko1223.mcsm.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import io.github.sunaneko1223.mcsm.McsmApp
import io.github.sunaneko1223.mcsm.data.ApiException
import io.github.sunaneko1223.mcsm.data.arr
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.int
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.prim
import io.github.sunaneko1223.mcsm.data.s
import kotlinx.coroutines.launch

/** 画面の行き先。 */
sealed interface Route {
    data object Loading : Route
    data object AddPc : Route
    data class Login(val note: String = "") : Route
    data class Signup(val invite: String) : Route
    data class Waiting(val code: String, val kind: String) : Route
    data class Home(val tab: Int) : Route // 0=ダッシュボード 1=サーバー一覧 2=API&Remote 3=アプリ設定
    data class Server(val name: String) : Route
    data object Create : Route
    data object Pcs : Route
    data object Notify : Route
    data object Java : Route
}

/** 戻る操作もできる、小さな行き先の管理。 */
class Nav(start: Route) {
    val stack = mutableStateListOf(start)
    val top: Route get() = stack.last()
    fun go(r: Route) { stack.add(r) }
    fun replace(r: Route) { stack.clear(); stack.add(r) }
    fun back(): Boolean = if (stack.size > 1) { stack.removeAt(stack.lastIndex); true } else false
}

@Composable
fun AppRoot(openServer: String?) {
    val session = McsmApp.instance.session
    val nav = remember { Nav(Route.Loading) }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val toast: (String) -> Unit = { m -> scope.launch { snack.currentSnackbarData?.dismiss(); snack.showSnackbar(m) } }

    // 起動したとき: PC がなければ追加、あればログインの状態を確かめる
    LaunchedEffect(Unit) { checkAuth(nav, openServer, toast) }

    BackHandler(enabled = nav.stack.size > 1) { nav.back() }

    CompositionLocalProvider(LocalToast provides toast, LocalNav provides nav) {
        Box(Modifier.fillMaxSize().background(C.bg)) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (val r = nav.top) {
                        Route.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = C.accent) }
                        Route.AddPc -> AddPcScreen()
                        is Route.Login -> LoginScreen(r.note)
                        is Route.Signup -> SignupScreen(r.invite)
                        is Route.Waiting -> WaitingScreen(r.code, r.kind)
                        is Route.Home -> when (r.tab) {
                            0 -> DashboardHome()
                            1 -> ServerListScreen()
                            2 -> RemoteScreen()
                            else -> AppSettingsScreen()
                        }
                        is Route.Server -> ServerScreen(r.name)
                        Route.Create -> CreateScreen()
                        Route.Pcs -> PcsScreen()
                        Route.Notify -> NotifyScreen()
                        Route.Java -> JavaScreen()
                    }
                }
                val top = nav.top
                if (top is Route.Home || top is Route.Server) BottomBar(nav, top)
            }
            SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(bottom = androidx.compose.ui.unit.Dp(80f)))
        }
    }
    val pc by session.pc.collectAsState()
    LaunchedEffect(pc?.id) { if (pc != null && nav.top !is Route.Loading) session.restartEvents() }
}

val LocalNav = androidx.compose.runtime.staticCompositionLocalOf<Nav> { error("no nav") }

/** PC にログインの状態を聞いて、行き先を決める。 */
suspend fun checkAuth(nav: Nav, openServer: String? = null, toast: ((String) -> Unit)? = null) {
    val session = McsmApp.instance.session
    val api = session.api ?: run { nav.replace(Route.AddPc); return }
    try {
        val st = api.auth("GET", "/status").obj()
        api.rememberPcId(st.s("pc_id")) // 招待を使わずにつないだ PC でも、次のログインから端末の印を送る
        when (st.s("state")) {
            "ok" -> {
                val acc = st["account"].obj()
                session.saveAccount(acc.s("name"), acc.s("role"), acc.bool("owner"))
                // PC につなげるアドレス(家の中・外)を覚える。今つながっているものは先頭のまま
                session.addUrls(st["addresses"].arr().mapNotNull { it.prim()?.content }, st.s("pc"))
                if ((st.int("api") ?: 0) < 1) toast?.invoke("PC の MCSM が古いようです。PC の MCSM を更新してください")
                session.restartEvents()
                nav.replace(Route.Home(1))
                if (openServer != null) nav.go(Route.Server(openServer))
            }
            "pending" -> nav.replace(Route.Waiting(st.s("code"), st.s("kind")))
            else -> nav.replace(Route.Login())
        }
    } catch (e: ApiException) {
        nav.replace(Route.Login(e.message ?: ""))
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: java.io.IOException) {
        nav.replace(Route.Login("PC につながりません。PC の MCSM が動いているか確かめてください。(${e.javaClass.simpleName}: ${e.message ?: ""})"))
    } catch (e: Exception) {
        nav.replace(Route.Login("うまくいきませんでした(${e.javaClass.simpleName}: ${e.message ?: ""})"))
    }
}

@Composable
private fun BottomBar(nav: Nav, top: Route) {
    val sel = when (top) {
        is Route.Home -> top.tab
        is Route.Server -> 0
        else -> -1
    }
    val items = listOf(
        Triple("ダッシュボード", Icons.Filled.Home, 0),
        Triple("サーバー一覧", Icons.AutoMirrored.Filled.List, 1),
        Triple("API&Remote", Icons.Filled.Share, 2),
        Triple("アプリ設定", Icons.Filled.Settings, 3),
    )
    NavigationBar(containerColor = C.panel) {
        for ((label, icon, i) in items) {
            NavigationBarItem(
                selected = sel == i,
                onClick = {
                    val last = McsmApp.instance.store.lastServer
                    if (i == 0 && last != null) {
                        nav.replace(Route.Home(1))
                        nav.go(Route.Server(last))
                    } else {
                        nav.replace(Route.Home(i))
                    }
                },
                icon = { Icon(icon, contentDescription = null) },
                label = { Text(label, fontSize = 11.sp) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = C.accent, selectedTextColor = C.accent, indicatorColor = C.card,
                    unselectedIconColor = C.muted, unselectedTextColor = C.muted,
                ),
            )
        }
    }
}

/** 「ダッシュボード」: 最後に開いたサーバー。まだなければ一覧。 */
@Composable
private fun DashboardHome() {
    val nav = LocalNav.current
    val last = McsmApp.instance.store.lastServer
    LaunchedEffect(last) {
        if (last != null) {
            nav.replace(Route.Home(1)); nav.go(Route.Server(last))
        } else nav.replace(Route.Home(1))
    }
}
