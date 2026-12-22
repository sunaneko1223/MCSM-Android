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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import io.github.sunaneko1223.mcsm.McsmApp
import io.github.sunaneko1223.mcsm.data.ApiException
import io.github.sunaneko1223.mcsm.notify.Notifier
import io.github.sunaneko1223.mcsm.data.arr
import io.github.sunaneko1223.mcsm.data.bool
import io.github.sunaneko1223.mcsm.data.dbl
import io.github.sunaneko1223.mcsm.data.int
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.prim
import io.github.sunaneko1223.mcsm.data.s
import io.github.sunaneko1223.mcsm.ui.logic.AuthRetry
import io.github.sunaneko1223.mcsm.ui.logic.RenderGen
import io.github.sunaneko1223.mcsm.ui.logic.Logic
import kotlinx.coroutines.launch

/** 画面の行き先。 */
sealed interface Route {
    data object Loading : Route
    data object PcList : Route
    data object AddPc : Route
    data class Login(val note: String = "") : Route
    data class Signup(val invite: String) : Route
    data class Waiting(val code: String, val kind: String, val expires: Double = 0.0, val name: String = "") : Route
    data object Banned : Route
    data object Dash : Route
    data object List : Route
    data class Server(val name: String, val tab: String = "dash") : Route
    data object Create : Route
    data object Account : Route
    data object Remote : Route
    data object AppSettings : Route
    // 設定の中の画面(あとで AppSettings に畳む)
}

/** 戻る操作もできる、小さな行き先の管理。 */
class Nav(start: Route) {
    val stack = mutableStateListOf(start)
    val top: Route get() = stack.last()
    fun go(r: Route) { stack.add(r) }
    fun replace(r: Route) { stack.clear(); stack.add(r) }
    /** いまの画面を、戻る履歴を増やさずに差し替える(サーバーの中のタブの切り替え)。 */
    fun swap(r: Route) { stack[stack.lastIndex] = r }
    fun back(): Boolean = if (stack.size > 1) { stack.removeAt(stack.lastIndex); true } else false
}

@Composable
fun AppRoot(openServer: String?, opened: Notifier.Open? = null) {
    val session = McsmApp.instance.session
    val nav = remember { Nav(Route.Loading) }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val toast: (String) -> Unit = { m -> scope.launch { snack.currentSnackbarData?.dismiss(); snack.showSnackbar(m) } }
    val jobs = session.jobs
    val sink = remember { EventSink() }
    val pc by session.pc.collectAsState()

    // 起動したとき: 前回の PC に入る(なければ PC の一覧)。ログインの状態は入ってから確かめる
    LaunchedEffect(Unit) {
        if (opened != null) return@LaunchedEffect // 通知から来たときは下で入る
        val store = session.store
        val id = Logic.startRoute(store.pcs, store.lastPcId ?: store.currentId)
        if (id == "pcs") { nav.replace(Route.PcList); return@LaunchedEffect }
        if (session.pc.value?.id != id) store.pcs.firstOrNull { it.id == id }?.let { session.select(it) }
        checkAuth(nav, openServer, toast)
    }

    // 開いている間に通知を押したとき。前の画面を外してから PC を切り替える
    LaunchedEffect(opened) {
        val o = opened ?: return@LaunchedEffect
        nav.replace(Route.Loading)
        session.store.pcs.firstOrNull { it.id == o.pcId }?.let { session.select(it) }
        checkAuth(nav, o.server, toast)
    }

    BackHandler(enabled = nav.stack.size > 1) { nav.back() }

    // 知らせを受けるのはここだけ。サーバーの増減は名前の組に反映し、それ以外は今の画面に渡す
    var namesTick by remember { mutableStateOf(0) }
    val authRetry = remember { AuthRetry() }
    LaunchedEffect(Unit) {
        session.events.collect { e ->
            if (e.s("type") == "auth") { // 知らせが 401: 1 回だけ確かめ直し、続くならその PC のログインへ
                if (authRetry.shouldRecheck(session.pc.value?.id)) checkAuth(nav, toast = toast)
                else { authRetry.reset(); nav.replace(Route.Login(LOGIN_EXPIRED)) }
                return@collect
            }
            if (e.s("type") in listOf("servers", "resync")) namesTick++
            sink.handler?.invoke(e)
        }
    }
    val top = nav.top
    // null = まだ読んでいない
    var names by remember(pc?.id) { mutableStateOf<Set<String>?>(null) }
    val inShell = top.inShell()
    LaunchedEffect(pc?.id, namesTick, inShell) {
        if (!inShell) return@LaunchedEffect
        try {
            names = session.api!!.get("/servers").arr().map { it.obj().s("name") }.toCollection(LinkedHashSet())
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) { if (names == null) names = emptySet() /* 読めなければ前の名前のまま */ }
    }
    // 画面のキーかサーバー名の組が変わったときだけ、画面全体を作り直す
    val renderGen = remember { RenderGen() }
    val gen = renderGen.next((pc?.id + ":" + routeKey(top)) to names)

    CompositionLocalProvider(
        LocalToast provides toast, LocalNav provides nav, LocalJobs provides jobs, LocalEventSink provides sink,
        LocalServerNames provides (names ?: emptySet()),
    ) {
        Box(Modifier.fillMaxSize().background(C.bg)) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                val screen: @Composable () -> Unit = {
                    key(gen) {
                        when (val r = top) {
                            Route.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = C.accent) }
                            Route.PcList -> PcsScreen()
                            Route.AddPc -> AddPcScreen()
                            is Route.Login -> LoginScreen(r.note)
                            is Route.Signup -> SignupScreen(r.invite)
                            is Route.Waiting -> WaitingScreen(r.code, r.kind, r.expires, r.name)
                            Route.Banned -> BannedScreen()
                            Route.Dash -> names?.let { n -> LaunchedEffect(Unit) { nav.openDash(n) } } // 名前を読むまで待つ
                            Route.List -> ServerListScreen()
                            is Route.Server -> ServerScreen(r.name, r.tab)
                            Route.Create -> CreateScreen()
                            Route.Account -> AccountScreen()
                            Route.Remote -> RemoteScreen()
                            Route.AppSettings -> AppSettingsScreen()
                        }
                    }
                }
                if (top.inShell()) Shell(top, screen) else screen()
            }
            SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(bottom = androidx.compose.ui.unit.Dp(80f)))
        }
    }
}

/** 画面のキー(Web版 viewKey の前半)。作成のときはサーバー名の組を見ない。 */
private fun routeKey(r: Route) = when (r) {
    is Route.Server -> "server:${r.name}" // タブを替えても作り直さない(見出しと入力を残す)
    is Route.Create -> "create"
    else -> r.javaClass.simpleName
}

val LocalNav = androidx.compose.runtime.staticCompositionLocalOf<Nav> { error("no nav") }

/** PC にログインの状態を聞いて、行き先を決める。つながらないときは、ログイン済みの PC ならその PC の画面(帯つき)に入る。 */
suspend fun checkAuth(nav: Nav, openServer: String? = null, toast: ((String) -> Unit)? = null) {
    val session = McsmApp.instance.session
    val api = session.api ?: run { nav.replace(Route.AddPc); return }
    val pcId = session.pc.value?.id ?: run { nav.replace(Route.AddPc); return }
    // 聞いている間に通知や一覧から別の PC に替わったら、古い答えで今の PC や画面を書き換えない
    val stale = { !Logic.isSamePc(pcId, session.pc.value?.id) }
    val enter = {
        nav.replace(Route.List)
        if (openServer != null) nav.go(Route.Server(openServer))
    }
    try {
        val st = api.auth("GET", "/status").obj()
        if (stale()) return
        api.rememberPcId(st.s("pc_id")) // 招待を使わずにつないだ PC でも、次のログインから端末の印を送る
        session.addUrls(pcId, emptyList(), st.s("pc")) // ログイン・許可待ちの画面でも IP ではなく PC の名前を出す
        when (st.s("state")) {
            "ok" -> {
                val acc = st["account"].obj()
                session.saveAccount(pcId, acc.s("name"), acc.s("role"), acc.bool("owner"))
                // PC につなげるアドレス(家の中・外)を覚える。今つながっているものは先頭のまま
                session.addUrls(pcId, st["addresses"].arr().mapNotNull { it.prim()?.content }, st.s("pc"))
                if ((st.int("api") ?: 0) < 1) toast?.invoke("PC の MCSM が古いようです。PC の MCSM を更新してください")
                session.restartEvents()
                enter()
            }
            "pending" -> nav.replace(Route.Waiting(st.s("code"), st.s("kind"), st.dbl("expires") ?: 0.0))
            else -> nav.replace(Route.Login())
        }
    } catch (e: ApiException) {
        if (stale()) return
        if (e.code == "banned") nav.replace(Route.Banned) else nav.replace(Route.Login(e.message ?: ""))
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: java.io.IOException) {
        if (stale()) return
        if (session.pc.value?.token.isNullOrEmpty()) {
            nav.replace(Route.Login("PC につながりません。PC の MCSM が動いているか確かめてください。(${e.javaClass.simpleName}: ${e.message ?: ""})"))
        } else {
            session.restartEvents() // つながるまで、つなぎ直し続ける
            enter()
        }
    } catch (e: Exception) {
        if (stale()) return
        nav.replace(Route.Login("うまくいきませんでした(${e.javaClass.simpleName}: ${e.message ?: ""})"))
    }
}
