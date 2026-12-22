package io.github.sunaneko1223.mcsm.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import io.github.sunaneko1223.mcsm.ui.logic.Logic
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.SecureRandom

/** つなぐ PC(1台ぶん)。urls は試す順(最後につながったものが先頭)。token は端末の鍵(PC で許可されたもの)。 */
@Serializable
data class Pc(
    val id: String,
    val name: String,
    val urls: List<String>,
    val token: String = "",
    val account: String = "",
    val role: String = "",
    val pcId: String = "", // 招待の確認で PC から受け取る。端末の印(DeviceId)に使う
    val owner: Boolean = false, // この PC でのアカウントがオーナーか(通知の承認待ちに使う)
    val notify: Boolean = false, // この PC の通知を受け取るか
    val lastUsed: Long = 0, // 最後に使った時刻(ミリ秒)
)

enum class NotifyMode { LIVE, POLL, OFF }

@Serializable
data class NotifySettings(
    val mode: String = NotifyMode.LIVE.name,
    val serverState: Boolean = true,
    val players: Boolean = true,
    val admin: Boolean = true,
) {
    val modeEnum: NotifyMode get() = runCatching { NotifyMode.valueOf(mode) }.getOrDefault(NotifyMode.LIVE)
}

/** 保存しておくもの(SharedPreferences に JSON で)。 */
class Store(context: Context) {
    private val sp = context.getSharedPreferences("mcsm", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    var pcs: List<Pc>
        get() = sp.getString("pcs", null)?.let { runCatching { json.decodeFromString<List<Pc>>(it) }.getOrNull() } ?: emptyList()
        set(v) = sp.edit().putString("pcs", json.encodeToString(v)).apply()

    var currentId: String?
        get() = sp.getString("current", null)
        set(v) = sp.edit().putString("current", v).apply()

    /** 前回入っていた PC。 */
    var lastPcId: String?
        get() = sp.getString("last_pc", null)
        set(v) = sp.edit().putString("last_pc", v).apply()

    val current: Pc? get() = pcs.firstOrNull { it.id == currentId } ?: pcs.firstOrNull()

    @Synchronized
    fun upsert(pc: Pc) {
        pcs = pcs.filter { it.id != pc.id } + pc
    }

    @Synchronized
    fun remove(id: String) {
        pcs = pcs.filter { it.id != id }
        if (currentId == id) currentId = pcs.firstOrNull()?.id
    }

    @Synchronized
    fun update(id: String, f: (Pc) -> Pc) {
        pcs = pcs.map { if (it.id == id) f(it) else it }
    }

    /** Api からの変更を、今保存されている PC に重ねて保存する。重ねた結果を返す(PC が消えていたら null)。 */
    @Synchronized
    fun mergeFromApi(changed: Pc): Pc? {
        val m = Logic.mergeApiChange(pcs.firstOrNull { it.id == changed.id }, changed) ?: return null
        update(m.id) { m }
        return m
    }

    /** 通知の Intent に付ける印。この端末の中で一度だけ作る。 */
    @Synchronized
    fun openToken(): String = sp.getString("open_token", null) ?: ByteArray(32)
        .also { SecureRandom().nextBytes(it) }
        .joinToString("") { "%02x".format(it) }
        .also { sp.edit().putString("open_token", it).apply() }

    var notify: NotifySettings
        get() = sp.getString("notify", null)?.let { runCatching { json.decodeFromString<NotifySettings>(it) }.getOrNull() } ?: NotifySettings()
        set(v) = sp.edit().putString("notify", json.encodeToString(v)).apply()

    /** 最後に開いたサーバー(下のタブの「ダッシュボード」で開く)。 */
    var lastServer: String?
        get() = sp.getString("last_server", null)
        set(v) = sp.edit().putString("last_server", v).apply()

    /** コンソールで送ったコマンドの履歴(この端末の中だけ。50 件は呼ぶ側で切る)。 */
    var cmdHistory: List<String>
        get() = sp.getString("cmds", null)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() } ?: emptyList()
        set(v) = sp.edit().putString("cmds", json.encodeToString(v)).apply()

    /** 15分ごとの確認で、前回の状態と比べるためのもの(PC の id ごと)。 */
    fun snapshotOf(pcId: String): String =
        runCatching { json.parseToJsonElement(sp.getString("snapshots", "") ?: "").jsonObject[pcId]?.jsonPrimitive?.content }.getOrNull() ?: ""

    @Synchronized
    fun setSnapshot(pcId: String, v: String) {
        val all = runCatching { json.parseToJsonElement(sp.getString("snapshots", "") ?: "").jsonObject }.getOrNull() ?: JsonObject(emptyMap())
        sp.edit().putString("snapshots", JsonObject(all + (pcId to JsonPrimitive(v))).toString()).apply()
    }

    init {
        // 更新前から使っている人: 通知が止まらないよう、一度だけ今の PC をオンにする
        if (!sp.getBoolean("notify_migrated", false)) {
            pcs = Logic.migrateNotify(pcs, currentId)
            sp.edit().putBoolean("notify_migrated", true).apply()
        }
    }
}
