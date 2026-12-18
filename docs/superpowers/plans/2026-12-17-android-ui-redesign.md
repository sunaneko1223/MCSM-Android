# Android アプリの画面の作り直し 実装計画

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Android アプリの画面を、Web版(MCSM `design/web-ui`)と同じ分け方・並び・文言にし、Android 用のアプリ設定(PC ごとの通知の選択を含む)を置く。

**Architecture:** 通信(`data/Api.kt`)・保存(`data/Store.kt`)・通知(`notify/`)・更新(`update/`)は今のものを使い、`ui/` を作り直す。判断のロジックは画面から切り離した `ui/logic/` の普通の Kotlin に置き、JUnit で確かめる(Web版の `logic.js` に当たる)。409 の扱いと知らせの受け方は 1 か所ずつにまとめる。

**Tech Stack:** Kotlin、Jetpack Compose(Material 3、BOM 2024.12.01)、OkHttp、kotlinx.serialization、WorkManager、JUnit4。`minSdk 26`、`compileSdk 35`、JDK 17。

**Spec:** `docs/superpowers/specs/2026-12-17-android-ui-redesign-design.md`(このリポジトリ)。基準の Web版は MCSM リポジトリの `design/web-ui` ブランチの `mcsm/web/*.js` と `docs/superpowers/specs/2026-12-17-web-ui-redesign-design.md`。

## Global Constraints

- 新しいライブラリは足さない。
- PC との窓口は `/web/api/auth/*`、`/web/api/v1/*`、`/web/api/me/*`、`/web/api/events`、`/web/api/upload/*`、`/web/api/export/*`、`/web/api/download/*`。形は変えない(PC 側のコードは触らない)。
- 権限は PC が決める。アプリは出し分けるだけ。役割は `admin` / `operator` / `viewer`、オーナーは `account.owner`。
- 画面の文言は Web版の JS の文字列をそのまま写す。新しく書く文は、人が書いた普通の日本語。
- 1 ファイル 800 行まで。
- PC の MCSM は `/me/*`、招待の役割・期限、`base`/`force`、`/jobs` がある新しい版が前提。古い PC は考えない。
- 署名鍵とそのパスワードは GitHub の secrets だけ。`.jks` やパスワードをリポジトリに入れない。
- コミット: `git -c user.name=Claude -c user.email=noreply@anthropic.com commit`、短い日本語の題、空行のあと `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`。`--amend` はフックで止まる(使わない)。push しない。
- 確かめるコマンド(全タスク共通): `./gradlew --no-daemon testDebugUnitTest assembleDebug`。期待: `BUILD SUCCESSFUL`。

## Review Focus

1. 入力中に知らせ(状態の変化・つなぎ直し)が来る → 打っているコマンドや設定の欄が消えない。(Task 4 `needsFullRender`、Task 7・9 の手での確認)
2. アップロード中に PC を切り替える → 送信を止めて「やめました」と出し、前の PC への送信を続けない。(Task 4 `JobsState`)
3. 起動したとき前回の PC のログインが切れている、またはつながらない → その PC のログイン画面か、その PC の画面と「PC につながっていません」の帯。落ちない。(Task 4 `startRoute`)
4. サーバー名に空白・日本語・`/`・`%` がある → 道(パス)に入れるときは必ず `enc()`。(Task 1 `serverPath`)
5. 409 の 3 種類(`conflict` で `detail.keys` あり / `detail` が空 / ほかのエラー)→ それぞれ別の扱い。(Task 1 `conflictKind`)

---

## ファイルの分け方

| ファイル | 役目 |
|---|---|
| `ui/logic/Logic.kt`(新規) | 判断だけの関数。Compose も Android も使わない |
| `ui/logic/Jobs.kt`(新規) | 作業の帯の状態(`JobsState`) |
| `ui/Shell.kt`(新規) | PC に入ったあとの枠: 上の `🖥 ▾`、下のメニュー、つながらないときの帯、作業の帯 |
| `ui/PcsScreen.kt`(新規。今 `AppRoot.kt` などにある PC 一覧を移す) | 登録した PC の一覧、追加、切り替えのシート |
| `ui/AuthScreens.kt`(書き直し) | ログイン・招待・許可待ち・BAN |
| `ui/ServerListScreen.kt`(書き直し) | サーバー一覧 |
| `ui/ServerScreen.kt`(書き直し) | サーバーの見出しと 8 つのタブの帯 |
| `ui/TabLive.kt`(新規) | ダッシュボード(モニター込み)・コンソール・プレイヤー |
| `ui/TabFiles.kt`(新規) | ワールド・プラグイン(Mod・Addon) |
| `ui/TabBackup.kt`(新規) | バックアップ・スケジュール |
| `ui/TabSettings.kt`(新規) | 設定(ポート込み) |
| `ui/SaveEdit.kt`(新規) | 保存と 409 の扱い、競合の画面 |
| `ui/CreateScreen.kt`(書き直し) | サーバー作成の 4 段 |
| `ui/AccountScreen.kt`(新規) | アカウント |
| `ui/RemoteScreen.kt`(書き直し) | API & Remote |
| `ui/AppSettingsScreen.kt`(書き直し) | アプリ設定 |
| `ui/Tabs1.kt`・`ui/Tabs2.kt` | Task 12 で消す |

---

### Task 1: 判断のロジック

**Files:**
- Create: `app/src/main/java/io/github/sunaneko1223/mcsm/ui/logic/Logic.kt`
- Test: `app/src/test/java/io/github/sunaneko1223/mcsm/ui/logic/LogicTest.kt`

**Interfaces:**
- Produces(すべて `object Logic` の中。Web版 `mcsm/web/logic.js` の同名の関数と同じ結果にする。迷ったら JS を正とする):
  - `data class Me(val name: String, val role: String, val owner: Boolean, val servers: List<String>)`
  - `can(me: Me?, need: String): Boolean`。`need` は `"view"|"operate"|"admin"|"owner"`。
  - `changedOnly(orig: Map<String, Any?>, edit: Map<String, Any?>): Pair<Map<String, Any?>, Map<String, Any?>>`。(変えた項目, その元の値 = base)
  - `ago(epochSec: Long, nowSec: Long): String`。JS の `ago` と同じ区切りと文言(「たった今」「N 分前」…)。
  - `whereText(ip: String): String`。JS の `whereText`(この PC / 家の中 / 家の外 / Tailscale)。
  - `historyPush(list: List<String>, cmd: String, max: Int = 50): List<String>`
  - `innerTabs(kind: String, proxy: Boolean, bds: Boolean, mods: Boolean): List<Pair<String, String>>`。(キー, ラベル)。キーは `dash, console, players, worlds, plugins, backups, schedules, settings`。プロキシは players・worlds なし。ラベルは JS と同じ(Addon / Mod / プラグイン)。
  - `listMeta(s: JsonObject): String`、`listState(s: JsonObject): String`、`listButtons(s: JsonObject, me: Me?): List<String>`(`"start"|"stop"|"delete"` の並び)。JS の同名と同じ。
  - `nextStep(step: Int, draft: Map<String, String>): String?`。進めないときはその理由の文言、進めるときは null。名前は空でなければよい(JS と同じ)。
  - `checkName`・`checkPassword`・`fmtUptime` など、Task 5〜11 で要る JS の関数は、要るタスクで同じ形で足してよい(テストを付ける)。
  - `enum class ConflictKind { FIELDS, FILE, OTHER }`、`conflictKind(status: Int, body: JsonObject?): ConflictKind?`。409 以外は null。`error=="conflict"` かつ `detail.keys` が空でない → FIELDS、`error=="conflict"` かつ `detail` が空 → FILE、それ以外の 409 → OTHER。
  - `serverPath(name: String, rest: String = ""): String` → `"/servers/" + enc(name) + rest`。

- [ ] **Step 1: 失敗するテストを書く**

`LogicTest.kt` に、少なくとも次を書く(値は MCSM の `tests/web/logic.test.js` から写してよい):
```kotlin
@Test fun canRespectsRoles() {
    val op = Logic.Me("a", "operator", false, listOf("*"))
    assertTrue(Logic.can(op, "operate")); assertFalse(Logic.can(op, "admin")); assertFalse(Logic.can(op, "owner"))
    assertTrue(Logic.can(Logic.Me("o", "admin", true, listOf("*")), "owner")); assertFalse(Logic.can(null, "view"))
}
@Test fun changedOnlyReturnsBase() {
    val (c, b) = Logic.changedOnly(mapOf("motd" to "a", "pvp" to "true"), mapOf("motd" to "b", "pvp" to "true"))
    assertEquals(mapOf("motd" to "b"), c); assertEquals(mapOf("motd" to "a"), b)
}
@Test fun conflictKinds() {
    val f = Json.parseToJsonElement("""{"error":"conflict","detail":{"keys":["motd"],"last":null}}""").jsonObject
    val e = Json.parseToJsonElement("""{"error":"conflict","detail":{}}""").jsonObject
    val o = Json.parseToJsonElement("""{"error":"not_allowed","message":"x"}""").jsonObject
    assertEquals(Logic.ConflictKind.FIELDS, Logic.conflictKind(409, f))
    assertEquals(Logic.ConflictKind.FILE, Logic.conflictKind(409, e))
    assertEquals(Logic.ConflictKind.OTHER, Logic.conflictKind(409, o))
    assertNull(Logic.conflictKind(400, f))
}
@Test fun serverPathEncodes() {
    assertEquals("/servers/my%20world%2F%25/start", Logic.serverPath("my world/%", "/start"))
    assertEquals("/servers/%E3%81%82", Logic.serverPath("あ"))
}
@Test fun innerTabsHideForProxy() {
    assertEquals(listOf("dash","console","players","worlds","plugins","backups","schedules","settings"), Logic.innerTabs("paper", false, false, false).map { it.first })
    assertFalse(Logic.innerTabs("velocity", true, false, false).any { it.first == "players" || it.first == "worlds" })
}
@Test fun historyPushCapsAndSkipsRepeat() { /* 同じものを続けて足さない、51 件目で古いものを捨てる */ }
@Test fun agoWording() { /* たった今 / 分前 / 時間前 / 日前 の境目。JS と同じ */ }
@Test fun whereTextKinds() { /* 127.0.0.1→この PC、192.168.1.5→家の中、100.64.0.1→Tailscale、8.8.8.8→家の外 */ }
@Test fun listButtonsByRole() { /* viewer→[]、operator 停止中→[start]、admin 停止中→[start,delete]、稼働中→[stop] */ }
@Test fun nextStepNeedsName() { /* 名前が空や空白だけ → 文言、"a" → null */ }
```

- [ ] **Step 2: 失敗を確かめる**

Run: `./gradlew --no-daemon testDebugUnitTest --tests "*LogicTest*"`
Expected: FAIL(`Logic` がない、のコンパイルエラー)

- [ ] **Step 3: `Logic.kt` を書く**

MCSM の `mcsm/web/logic.js` を読み、上の関数を同じ結果になるように移す。`enc` は `data/Api.kt` のものを使う。

- [ ] **Step 4: 通ることを確かめる**

Run: `./gradlew --no-daemon testDebugUnitTest --tests "*LogicTest*"`
Expected: PASS

- [ ] **Step 5: コミット** — 題「画面から切り離した判断のロジックを足す」

---

### Task 2: データの足し算(ApiException の本文、Pc のオーナー・通知・最後に使った日)

**Files:**
- Modify: `app/src/main/java/io/github/sunaneko1223/mcsm/data/Api.kt:34`(`ApiException`)、`:102-112`(`parse`)
- Modify: `app/src/main/java/io/github/sunaneko1223/mcsm/data/Store.kt`(`Pc`、`lastPcId`)
- Modify: `app/src/main/java/io/github/sunaneko1223/mcsm/McsmApp.kt`(`Session.saveAccount`、`select`)
- Modify: `app/src/main/java/io/github/sunaneko1223/mcsm/ui/AppRoot.kt:119`(`checkAuth`)
- Test: `app/src/test/java/io/github/sunaneko1223/mcsm/data/StoreJsonTest.kt`

**Interfaces:**
- Produces:
  - `class ApiException(val status: Int, val code: String, message: String, val body: JsonObject? = null)`。`parse()` はエラーの本文を `body` に入れる。
  - `Pc` に `val owner: Boolean = false`、`val notify: Boolean = false`、`val lastUsed: Long = 0` を足す(古い保存データは既定値で読める)。
  - `Session.saveAccount(name: String, role: String, owner: Boolean)`。`checkAuth` は `/auth/status` の `account.owner` を渡す。
  - `Store.lastPcId: String?`(前回入っていた PC)。`Session.select` で更新し、`lastUsed` も今の時刻にする。
  - PC を初めて登録したときは `notify = true`、2 台目以降は `false`(設計 5.8 の「最初は今使っている PC だけオン」)。
  - `Logic.notifyTargets(pcs: List<Pc>): List<Pc>` → `pcs.filter { it.notify }`、`Logic.pendingNotifyAllowed(pc: Pc): Boolean` → `pc.owner`(Task 3 が使う。ここで足してテストする)。

- [ ] **Step 1: 失敗するテストを書く**
```kotlin
@Test fun oldPcJsonStillDecodes() {
    val old = """[{"id":"p1","name":"自宅","urls":["http://192.168.1.2:8790"],"token":"t","account":"a","role":"admin"}]"""
    val pcs = Json { ignoreUnknownKeys = true }.decodeFromString<List<Pc>>(old)
    assertEquals(false, pcs[0].owner); assertEquals(false, pcs[0].notify); assertEquals(0L, pcs[0].lastUsed)
}
@Test fun apiExceptionKeepsBody() {
    val b = Json.parseToJsonElement("""{"error":"conflict","detail":{"keys":["motd"]}}""").jsonObject
    assertEquals(b, ApiException(409, "conflict", "x", b).body)
}
@Test fun notifyOnlyChosenPcs() {
    val a = Pc("a","A",listOf("http://192.168.1.2"), notify = true); val b = Pc("b","B",listOf("http://192.168.1.3"), notify = false)
    assertEquals(listOf("a"), Logic.notifyTargets(listOf(a, b)).map { it.id })
}
@Test fun pendingNotifyOnlyForOwner() {
    assertFalse(Logic.pendingNotifyAllowed(Pc("a","A",emptyList(), role = "admin", owner = false)))
    assertTrue(Logic.pendingNotifyAllowed(Pc("a","A",emptyList(), role = "admin", owner = true)))
}
```

- [ ] **Step 2: 失敗を確かめる** — Run: `./gradlew --no-daemon testDebugUnitTest --tests "*StoreJsonTest*"` / Expected: FAIL(`owner` がない)
- [ ] **Step 3: 上の Interfaces のとおりに足す**
- [ ] **Step 4: 通ることを確かめる** — 同じコマンド / Expected: PASS。続けて全体の確かめるコマンドも通す。
- [ ] **Step 5: コミット** — 題「エラーの本文と、PC のオーナー・通知の印を覚える」

---

### Task 3: PC ごとの通知と、許可待ちの通知をオーナーだけに

**Files:**
- Modify: `app/src/main/java/io/github/sunaneko1223/mcsm/notify/Workers.kt:56-75`(`EventService.loop`)、`:84-128`(`PollWorker.doWork`)
- Modify: `app/src/main/java/io/github/sunaneko1223/mcsm/notify/Notifier.kt:50-66`(`applyMode`)、`:74-128`(見出しに PC の名前)
- Modify: `app/src/main/java/io/github/sunaneko1223/mcsm/data/Store.kt`(`snapshot` を PC ごとに)

**Interfaces:**
- Consumes: `Logic.notifyTargets`、`Logic.pendingNotifyAllowed`、`Pc.notify`、`Pc.owner`(Task 2)。
- Produces: `Notifier.post(c, channel, title, text, server: String? = null, pcId: String? = null)`。見出しは `「<PC の名前>」<今の見出し>`(登録した PC が 1 台だけのときは付けない)。通知を押したら、その PC に切り替えてサーバーを開く。

- [ ] **Step 1: 直す**
  - 常駐の知らせ(`EventService`): `notifyTargets(store.pcs)` の PC ごとに `Api(pc).events()` をつなぐ。つなぎ直しの待ち方は今の `loop` と同じ。オンの PC が 0 台なら常駐をやめる。
  - 15 分ごと(`PollWorker`): 同じく PC ごとに確かめる。`snapshot` は PC の id ごとに分けて持つ(`Store.snapshot` を `Map<pcId, String>` の JSON にする。古い値は読めなければ捨ててよい)。
  - `/web/overview` を見るのは `pendingNotifyAllowed(pc)` のときだけ(今の `pc.role == "admin"` をやめる)。
- [ ] **Step 2: 確かめる** — 全体の確かめるコマンド / `BUILD SUCCESSFUL`
- [ ] **Step 3: コミット** — 題「通知を PC ごとに受け取り、許可待ちはオーナーだけにする」

---

### Task 4: 枠(PC の一覧から入る形、上の 🖥 ▾、下のメニュー、帯)

**Files:**
- Create: `ui/Shell.kt`、`ui/PcsScreen.kt`、`ui/logic/Jobs.kt`
- Modify: `ui/AppRoot.kt`(`Route` を作り直す、`BottomBar` を消して `Shell` へ)
- Test: `app/src/test/java/io/github/sunaneko1223/mcsm/ui/logic/JobsTest.kt`、`LogicTest.kt` に追記

**Interfaces:**
- Consumes: `Logic.can`、`Store.lastPcId`、`Session`(Task 2)。
- Produces:
  - `sealed interface Route`: `Loading, PcList, AddPc, Login(note), Signup(invite), Waiting(code, kind), Banned, Dash, List, Server(name, tab = "dash"), Create, Account, Remote, AppSettings`。
  - `Logic.startRoute(pcs: List<Pc>, lastPcId: String?): String` → `"pcs"`(PC がない・前回の PC がない)か、前回の PC の id。ログインの状態は、選んだあとに今の `checkAuth` で調べる(切れていればその PC の `Login`、つながらなければその PC の画面と帯)。
  - `Logic.needsFullRender(old: Pair<String, Set<String>>?, new: Pair<String, Set<String>>): Boolean`。(画面のキー, サーバー名の組)。作成画面ではサーバー名の組を見ない(Web版 `viewKey` と同じ)。
  - `class JobsState`: `val items: StateFlow<List<JobItem>>`、`fun startLocal(id: String, label: String, cancel: () -> Unit)`、`fun progress(id: String, done: Long, total: Long)`、`fun finish(id: String, ok: Boolean, message: String)`、`fun mergeRemote(jobs: List<JsonObject>)`(PC の `/jobs`)、`fun switchPc()`(送信中のものをすべて `cancel()` して state を `"cancelled"`、文言「やめました」にする)。`data class JobItem(val id: String, val label: String, val percent: Int?, val state: String, val local: Boolean)`。
  - `@Composable fun Shell(route: Route, content: @Composable () -> Unit)`: 上に `🖥 <PC の名前> ▾`(押すと `PcSwitchSheet`)、つながらないときの帯「PC につながっていません」、作業の帯、下のメニュー。下のメニューは「ダッシュボード / サーバー一覧 / アカウント / API & Remote / アプリ設定」。API & Remote は `can(me,"owner")` のときだけ。ダッシュボードは `Store.lastServer`(なければ最初のサーバー、0 台なら一覧)。
  - `LocalOnline: ProvidableCompositionLocal<Boolean>`。書く操作のボタンはこれが false のとき押せない(Web版の `needs-online`)。
  - 知らせは `Session.events` を `AppRoot` で 1 か所だけ受け、今の画面が登録した受け取り口(`LocalEventSink`)に渡す。画面全体を作り直すのは `needsFullRender` が true のときだけ。

- [ ] **Step 1: 失敗するテストを書く**
```kotlin
@Test fun startsAtLastPc() {
    val a = Pc("a","A",emptyList()); val b = Pc("b","B",emptyList())
    assertEquals("b", Logic.startRoute(listOf(a, b), "b")); assertEquals("pcs", Logic.startRoute(listOf(a, b), "gone"))
    assertEquals("pcs", Logic.startRoute(emptyList(), null))
}
@Test fun fullRenderOnlyWhenKeyOrSetChanges() {
    assertFalse(Logic.needsFullRender("list" to setOf("a"), "list" to setOf("a")))
    assertTrue(Logic.needsFullRender("list" to setOf("a"), "list" to setOf("a","b")))
    assertFalse(Logic.needsFullRender("create" to setOf("a"), "create" to setOf("a","b")))
}
// JobsTest
@Test fun switchPcCancelsLocalUploads() {
    var cancelled = false; val j = JobsState()
    j.startLocal("u1", "ワールドを送信", { cancelled = true }); j.switchPc()
    assertTrue(cancelled); assertEquals("cancelled", j.items.value.single().state)
}
@Test fun remoteJobsMergeWithoutDroppingLocal() { /* mergeRemote が送信中のローカルを消さない */ }
```
- [ ] **Step 2: 失敗を確かめる** — `./gradlew --no-daemon testDebugUnitTest` / FAIL
- [ ] **Step 3: 作る**
  - `PcsScreen.kt`: 一覧(名前・アドレス・最後に使った日)、「＋ PC を追加(QR を読む)」(今の `AddPcScreen` を使う)。`PcSwitchSheet` は同じ一覧を下から出すシート。
  - 作業の帯は `/jobs` を 2 秒ごとに見る(画面が見えていて、つながっているときだけ)。Web版 `shell.js` と同じ。押すと詳しい一覧。
  - PC を切り替えたら `JobsState.switchPc()` を呼ぶ。
  - 中身の画面(一覧・サーバーなど)は、この時点では今の画面をそのまま `Shell` の中に置いてよい(後のタスクで作り直す)。
- [ ] **Step 4: 通ることを確かめる** — 全体の確かめるコマンド / `BUILD SUCCESSFUL`。エミュレーターがあれば、PC の切り替えと下のメニューを触って確かめる。
- [ ] **Step 5: コミット** — 題「PC の一覧から入る枠と、下のメニュー・作業の帯を作る」

---

### Task 5: ログイン・招待・許可待ち・BAN

**Files:**
- Modify: `ui/AuthScreens.kt`(書き直し)
- 参考: MCSM `mcsm/web/auth.js`、`docs/superpowers/specs/2026-12-17-web-ui-mockups/login.html`

**Interfaces:**
- Consumes: `Route.Login/Signup/Waiting/Banned`、`Api.auth(...)`、`Logic.checkName`・`checkPassword`(なければここで足し、テストを付ける。JS と同じ)。

- [ ] **Step 1: 足りないロジックのテストを書いて失敗を確かめる** — `./gradlew --no-daemon testDebugUnitTest --tests "*LogicTest*"`
- [ ] **Step 2: 画面を書き直す**
  - 文言・順番は `auth.js` と同じ: ログイン(名前・パスワード・「この端末でログインしたままにする」(最初からオン)→ `remember` を送る)、まちがえた・まちがえすぎた(PC の文言をそのまま)・ログインが切れた、招待 ①②③、使えない招待、BAN。
  - 許可待ちの確認は 2 秒ごと。画面を離れたら止める。前の確認が終わるまで次を始めない。画面が変わったあとに届いた返事は捨てる(Web版で直した点)。
  - 名前の欄で確定キーを押してもログインする。
  - 端末の名乗り(`X-MCSM-Device`)は今の `Api.auth` のまま。
- [ ] **Step 3: 確かめる** — 全体の確かめるコマンド。手元で MCSM(`design/web-ui`)を動かせるなら、エミュレーターからログイン・まちがい・招待を通す。
- [ ] **Step 4: コミット** — 題「ログインと招待の画面を Web版と同じにする」

---

### Task 6: サーバー一覧

**Files:**
- Modify: `ui/ServerListScreen.kt`(書き直し)
- 参考: MCSM `mcsm/web/list.js`

**Interfaces:**
- Consumes: `Logic.listMeta`・`listState`・`listButtons`・`serverPath`、`LocalOnline`、`LocalEventSink`(Task 4)。
- Produces: `Logic.kindLabel(key: String): String`(JS の `create.js` CATALOG と同じ表示名。Task 10 でも使う。テストを付ける)。

- [ ] **Step 1: `kindLabel` のテストを書き、失敗を確かめてから足す**
- [ ] **Step 2: 書き直す**
  - 1 行: 状態の点・名前・種類(`kindLabel`)・バージョン・ポート・状態の言葉と人数。押すとサーバーのダッシュボード。
  - 起動・停止・削除は `listButtons` のとおり。削除は Windows 版と同じ確認(名前を打つ)、`POST /servers/<name>/delete {confirm_name}`。`no_trash` のときは完全に消すかを聞く。成功したら一覧を読み直す。
  - 管理者には「+ サーバーを作成」。
  - 状態の知らせ(`state`)では、その行だけ書き換える。
- [ ] **Step 3: 確かめる** — 全体の確かめるコマンド。手で: 起動・停止・削除の確認。
- [ ] **Step 4: コミット** — 題「サーバー一覧を Web版と同じにする」

---

### Task 7: サーバーの見出しと、ダッシュボード・コンソール・プレイヤー

**Files:**
- Modify: `ui/ServerScreen.kt`(書き直し。8 つのタブの帯と見出し)
- Create: `ui/TabLive.kt`
- 参考: MCSM `mcsm/web/server.js`、`mcsm/web/tab_live.js`

**Interfaces:**
- Consumes: `Logic.innerTabs`・`can`・`historyPush`・`serverPath`、`Route.Server(name, tab)`。
- Produces: `fun interface TabBody { @Composable fun Draw(server: JsonObject) }` と、`ServerScreen` の `BODY: Map<String, TabBody>`(Task 8・9 がここに足す)。まだ作っていないタブは、今の画面(`Tabs1.kt`・`Tabs2.kt` の同じタブ)を一時的に使う。

- [ ] **Step 1: 書き直す**
  - 見出しのボタン: 起動 / 再起動・停止 / 起動中…(このときは再起動・停止を出さない)/ 停止中…。強制終了は管理者だけ、小さな別のボタン、確認あり。見るだけには出さない。
  - ダッシュボード: Web版 `dashTab` の項目と並び。モニターのグラフ(範囲 10 分 / 1 時間 / 24 時間 / 起動してから)もここ。5 秒ごとの読み直しは、この画面を離れたら止める。
  - コンソール: 最大 3000 行(超えたら古いものをまとめて捨てる)。`[MCSM] ` で始まる行は `#60a5fa`。コマンドの入力欄は、知らせや読み直しで作り直さない。履歴 50 件は端末の中(SharedPreferences)に保存し、↑↓で出す。
  - プレイヤー: Web版 `playersTab` と同じ。
- [ ] **Step 2: 確かめる** — 全体の確かめるコマンド。手で: コマンドを打ちかけのまま、別の端末(ブラウザ)から起動して、入力が消えないこと。
- [ ] **Step 3: コミット** — 題「サーバーのダッシュボード・コンソール・プレイヤーを作り直す」

---

### Task 8: 保存と競合の画面、ワールド・プラグイン・バックアップ・スケジュール

**Files:**
- Create: `ui/SaveEdit.kt`、`ui/TabFiles.kt`、`ui/TabBackup.kt`
- Modify: `ui/ServerScreen.kt`(`BODY` に足す)
- 参考: MCSM `mcsm/web/tab_settings.js` の `saveEdit`・`showConflict`、`tab_files.js`、`tab_backup.js`

**Interfaces:**
- Consumes: `ApiException.body`(Task 2)、`Logic.conflictKind`・`changedOnly`・`ago`、`JobsState`。
- Produces:
  - `Logic.saveBody(changes: Map<String, Any?>, base: Map<String, Any?>, wrap: Boolean, force: Boolean): JsonObject`。`wrap = true` は `{"changes":…,"base":…}`(properties)、false は `{…changes,"base":…}`(launch・backup・schedule)。`force` が true のときだけ `"force":true`。
  - `suspend fun saveEdit(path: String, orig: Map<String, Any?>, edit: Map<String, Any?>, wrap: Boolean, ui: SaveUi): SaveResult`。何も変えていなければ送らず `NoChange`(「変更はありません」)。
  - `enum class SaveResult { Saved, NoChange, Theirs, Cancelled, Failed }`。
  - 409 の扱い(`conflictKind`): FIELDS → `ConflictDialog`(だれが・いつ(`ago`。「たった今」のときは「に」を付けない)・前の値 → 相手の値・自分の値。「上書きする」→ `force: true` で 1 回だけ送り直す。「相手の内容を見る」→ `Theirs`)。FILE → 「設定ファイルが外で変更されています。読み込み直してください。」と読み直し。OTHER → その文言を出す。
- [ ] **Step 1: 失敗するテストを書く** — `saveBody` の 4 通り(wrap あり/なし × force あり/なし)の JSON を確かめる。
- [ ] **Step 2: 失敗を確かめる** — `./gradlew --no-daemon testDebugUnitTest --tests "*LogicTest*"` / FAIL
- [ ] **Step 3: 作る**
  - ワールド・プラグイン(Mod・Addon、ハイブリッドは切り替え)・バックアップ・スケジュールを Web版と同じ項目・並び・権限で。追加はスマホのファイル選択、書き出しは保存先を選ぶ(今の `Api.upload`・`uploadWorld`・`exportWorld`・`download` を使う)。送信中は `JobsState.startLocal` で作業の帯に出し、「やめる」で止められる。
  - 消す・復元・リセットは確認してから。PC のフォルダを開く操作は出さない。
  - スケジュールとバックアップの設定は `saveEdit`(flat)。日の指定の「間隔」モードで、選んでいない日を勝手に全部に変えない(Web版で直した点)。
- [ ] **Step 4: 通ることを確かめる** — 全体の確かめるコマンド。手で: ブラウザとアプリで同じスケジュールを変えて競合の画面が出ること。
- [ ] **Step 5: コミット** — 題「保存の競合の画面と、ワールド・プラグイン・バックアップ・スケジュールを作り直す」

---

### Task 9: 設定タブ(ポート込み)

**Files:**
- Create: `ui/TabSettings.kt`
- Modify: `ui/ServerScreen.kt`(`BODY` に足す)
- 参考: MCSM `mcsm/web/tab_settings.js`

**Interfaces:**
- Consumes: `saveEdit`(Task 8)、`Logic.changedOnly`。

- [ ] **Step 1: 作る**
  - 項目と並びは `tab_settings.js` と同じ(ゲームの設定・起動の設定(メモリ・JVM 引数・Java)・情報・アイコン・ポート・その他)。管理者でなければ PC が返すもの(`clean_settings`)だけを出す。
  - ゲームの設定は `saveEdit(..., wrap = true)`、起動の設定は `wrap = false`。JVM 引数は入力を確定したとき(フォーカスが外れたとき)に保存し、打っている途中では保存しない。メモリが空・0 なら保存せず注意を出す。
  - 知らせで読み直すとき、入力中の欄がある節は作り直さない。
  - ポートの UPnP・接続テストは Web版と同じ。
  - Java は PC が見つけたもの(`/java/installs` の `managed`・`others`)だけ選べる。
- [ ] **Step 2: 確かめる** — 全体の確かめるコマンド。手で: 同じ項目の競合、違う項目は両方残ること。
- [ ] **Step 3: コミット** — 題「設定タブを作り直す」

---

### Task 10: サーバーの作成

**Files:**
- Modify: `ui/CreateScreen.kt`(書き直し)
- 参考: MCSM `mcsm/web/create.js`

**Interfaces:**
- Consumes: `Logic.nextStep`・`kindLabel`、`JobsState`、`Route.Create`。

- [ ] **Step 1: 書き直す** — `create.js` と同じ 4 段・同じ文言。名前が重なったら名前の段に戻る。作成の作業は作業の帯にも出る。Java が合わないときのダウンロードも同じ流れ。管理者だけ。
- [ ] **Step 2: 確かめる** — 全体の確かめるコマンド。
- [ ] **Step 3: コミット** — 題「サーバーの作成を 4 段にする」

---

### Task 11: アカウントと API & Remote

**Files:**
- Create: `ui/AccountScreen.kt`
- Modify: `ui/RemoteScreen.kt`(書き直し)
- 参考: MCSM `mcsm/web/account.js`、`mcsm/web/remote.js`

**Interfaces:**
- Consumes: `Api.me(...)`、`Logic.checkPassword`・`whereText`・`can`。

- [ ] **Step 1: アカウント** — 名前と役割、パスワードの変更(`POST /web/api/me/password`。429 は PC の文言、成功で「ほかの端末はログアウトしました」)、端末(`GET /web/api/me/devices`、📱/🌐、「この端末」、ほかだけログアウト `DELETE /web/api/me/devices/{id}`)、Discord(今の画面を移す)、ログアウト。
- [ ] **Step 2: API & Remote(オーナーだけ)** — 許可待ち(番号・`whereText`・役割は pending の役割を最初から・サーバー、許可・拒否。管理者の許可待ちは許可を出さず「管理者の招待(端末)は PC の MCSM から許可してください。」)、アカウント(管理者には操作を出さない)、招待(役割はオペレーター・見るだけ、サーバー、期限 1/24/168 時間、`POST /web/invites {role, servers, hours}`、リンクのコピーと Android の共有、「QR は PC の MCSM の招待で出せます」)、BAN の一覧と解除。新しい許可待ちが来ても選びかけを消さない(行を id で使い回し、新しい行だけ足す)。
- [ ] **Step 3: 確かめる** — 全体の確かめるコマンド。手で: オーナー以外にメニューが出ないこと、招待の共有。
- [ ] **Step 4: コミット** — 題「アカウントと API & Remote を Web版と同じにする」

---

### Task 12: アプリ設定と片付け

**Files:**
- Modify: `ui/AppSettingsScreen.kt`(書き直し)
- Delete: `ui/Tabs1.kt`、`ui/Tabs2.kt`、ほかに使われなくなった画面
- Modify: `CHANGELOG.md`(いちばん上に「## 未リリース」。バージョンは上げない)

**Interfaces:**
- Consumes: `Store.notify`、`Pc.notify`、`Updater`、`PcsScreen`、`Notifier.applyMode`。

- [ ] **Step 1: アプリ設定を書き直す**
  - 通知: すぐ届く(常駐) / 15 分ごと / オフ、知らせる内容(サーバーが落ちた・起動した / 入った・出た / 確認が必要なこと)。「確認が必要なこと」は、オーナーの PC が 1 台もなければ出さない。
  - 通知する PC: 登録した PC ごとのオン・オフ。下に「オンの PC が増えるほど、裏でつながる数が増えて、電池と通信を多く使います。」。変えたら `Notifier.applyMode` を呼び直す。
  - アプリの更新(今の `Updater`)、PC の一覧(追加・切り替え・削除)、アプリについて(バージョン・MIT License)。
  - 「入っている Java を見る」「アカウント・端末・招待リンク」「基本設定」はここから外す(移した先: 作成と設定、アカウント、API & Remote)。
- [ ] **Step 2: 古い画面を消す** — `grep` で参照がないことを確かめてから消す。
- [ ] **Step 3: CHANGELOG** — 「## 未リリース」に、今回変えたことを人が書いた普通の文で(Web版と同じ並びになった、下のメニュー、PC の切り替え、競合の知らせ、通知する PC を選べる、許可待ちの通知はオーナーだけ、など)。
- [ ] **Step 4: 確かめる** — 全体の確かめるコマンド / `BUILD SUCCESSFUL`。手で: Web版設計の `proto.html` の流れ(ログイン・招待・許可・サーバー操作・競合)をエミュレーターか実機で通す。
- [ ] **Step 5: コミット** — 題「アプリ設定を作り直し、古い画面を消す」
