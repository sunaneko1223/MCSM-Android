package io.github.sunaneko1223.mcsm.ui.logic

import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.int
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.s
import kotlinx.serialization.json.JsonObject

/** サーバー作成ウィザードの判断(Web版 create.js / logic.js と同じ)。 */
object CreateLogic {
    class Kind(val key: String, val name: String, val tip: String)
    class Section(val head: String, val desc: String, val items: List<Kind>)

    private fun k(key: String, name: String, tip: String) = Kind(key, name, tip)
    private val JE = listOf(
        Section("Official", "Mojang公式のサーバー。そのままのMinecraft", listOf(k("vanilla", "Vanilla", "Mojang公式のサーバー"))),
        Section("Plugin", "プラグインで機能を足せるサーバー", listOf(
            k("craftbukkit", "CraftBukkit", "プラグインの元祖(Bukkit)を動かすサーバー"), k("spigot", "Spigot", "CraftBukkitを軽くしたもの"),
            k("paper", "Paper", "軽くて速い定番。プラグインが使える(おすすめ)"), k("purpur", "Purpur", "Paperに細かい設定を増やしたもの"))),
        Section("Mod", "Modを入れて遊べるサーバー(参加する人にも同じModが必要です)", listOf(
            k("forge", "Forge", "昔からある定番のModローダー"), k("neoforge", "NeoForge", "Forgeから分かれた新しいModローダー"),
            k("fabric", "Fabric", "軽くて新しいバージョンに早く対応するModローダー"), k("legacy_fabric", "Legacy Fabric", "古いバージョン(1.13以前)用のFabric"),
            k("quilt", "Quilt", "Fabricから分かれたModローダー"))),
        Section("Proxy", "複数のサーバーを1つにつなぐもの(単体では遊べません)", listOf(
            k("velocity", "Velocity", "新しくて速いプロキシ(おすすめ)"), k("bungeecord", "BungeeCord", "昔からある定番のプロキシ"))),
        Section("Plugin+Mod", "プラグインとModを両方使えるサーバー", listOf(
            k("mohist", "Mohist", "Forge+Bukkitのプラグイン(更新は止まっています)"), k("arclight", "Arclight", "Forge / NeoForge / Fabric+Bukkitのプラグイン"))),
    )
    private val BE = listOf(
        Section("Official", "Mojang公式の統合版サーバー", listOf(k("bds", "Bedrock", "Mojang公式の統合版サーバー(Bedrock Dedicated Server)"))),
        Section("Plugin", "統合版でプラグインが使えるサーバー", listOf(
            k("pocketmine", "PocketMine-MP", "PHP製。2026年7月から更新が止まっています"), k("powernukkitx", "PowerNukkitX", "Java製の統合版サーバー"))),
        Section("Proxy", "統合版のサーバーを1つにつなぐもの", listOf(k("waterdogpe", "WaterdogPE", "統合版用のプロキシ"))),
    )

    fun catalog(ed: String): List<Section> = if (ed == "be") BE else JE
    private val ALL = (JE.flatMap { s -> s.items.map { it to "je" } } + BE.flatMap { s -> s.items.map { it to "be" } })
    fun kind(key: String): Kind? = ALL.firstOrNull { it.first.key == key }?.first
    fun edition(type: String): String = ALL.firstOrNull { it.first.key == type }?.second ?: ""

    val PROXY = setOf("velocity", "bungeecord", "waterdogpe")
    fun runtime(t: String) = when (t) { "bds" -> "native"; "pocketmine" -> "php"; else -> "java" }
    fun twoPorts(t: String) = t == "bds" || t == "pocketmine" // IPv4 と IPv6 で別のポート
    fun validBdsVersion(v: String) = Regex("^\\d+\\.\\d+\\.\\d+(\\.\\d+)?$").matches(v)

    val PREPARE = mapOf(
        "build" to ("サーバーをビルドする(公式・おすすめ)" to "SpigotMC 公式の BuildTools で、この PC でサーバーを作ります。どのバージョンでも作れます。数分〜十数分かかります。"),
        "mirror" to ("ミラーサイトからダウンロードする" to "getbukkit.org(公式ではない配布サイト)から取得します。すぐ終わります。新しいバージョンがないことや、中身を確かめられないことがあります。"),
    )
    val BUILD_STEPS = listOf("BuildTools を取得", "Git を用意", "ソースを取得", "ビルド", "仕上げ")
    val STEPS = listOf("サーバーを選択", "サーバー設定", "起動の設定", "確認")
    fun needsPrepare(t: String) = t == "spigot" || t == "craftbukkit"
    val LOADER_NAMES = mapOf("neoforge" to "NeoForge", "forge" to "Forge", "fabric" to "Fabric")

    private val FIX = mapOf("bad_name" to 1, "dup_name" to 1, "dup_dir" to 1, "long_path" to 1, "dir_exists" to 1, "dup_port" to 2, "bad_port" to 2, "invalid" to 2)
    /** 作成に失敗したとき、PC の言葉を出して戻す段(重なった名前は名前の段へ)。 */
    fun fixStep(code: String): Int? = FIX[code]

    /** 人数と種類から、はじめのメモリ(MB)。 */
    fun suggestMemory(players: Int, type: String): Int {
        if (type == "velocity" || type == "bungeecord") return 512
        val base = if (players <= 5) 2048 else if (players <= 10) 3072 else if (players <= 20) 4096 else 6144
        return base + if (type in setOf("fabric", "legacy_fabric", "forge", "neoforge", "quilt")) 1024 else 0
    }

    fun memText(mb: Int) = if (mb % 512 == 0 && mb >= 1024) (mb / 1024.0).toString().removeSuffix(".0") + " GB" else "$mb MB"

    class Agreement(val title: String, val desc: String, val check: String, val links: List<Pair<String, String>>, val note: String = "")

    /** 同意が要るもの(Java版は EULA、統合版公式は利用規約、PowerNukkitX はライセンス。プロキシ・PocketMine はなし)。 */
    fun agreement(t: String): Agreement? = when {
        t == "bds" -> Agreement("Minecraft 利用規約とプライバシーポリシー", "公式サーバーをダウンロードするには、Minecraft の利用規約(EULA)とプライバシーポリシーへの同意が必要です。",
            "利用規約とプライバシーポリシーを読んで、同意します",
            listOf("利用規約を開く" to "https://www.minecraft.net/eula", "プライバシーポリシーを開く" to "https://go.microsoft.com/fwlink/?LinkId=521839"),
            "ダウンロード元: minecraft.net(公式)。公式のチェックサムがないため、ZIPが壊れていないことと bedrock_server.exe が入っていることを確かめてから展開します。")
        t == "powernukkitx" -> Agreement("PowerNukkitX のライセンス", "PowerNukkitX は最初の起動でライセンス(LGPL-3.0)への同意を求めます。ここで同意すると、その画面は出ません。",
            "ライセンスを読んで、同意します", listOf("ライセンスを開く" to "https://github.com/PowerNukkitX/PowerNukkitX/blob/master/LICENSE"))
        t == "pocketmine" || t in PROXY -> null
        else -> Agreement("Minecraft EULA(利用規約)", "サーバーを動かすには、Mojangの EULA への同意が必要です。", "EULAを読んで、同意します", listOf("EULAを開く" to "https://aka.ms/MinecraftEULA"))
    }

    /** 使える Java(必要な版以上・上限以下)を版の順に。(場所, 版) */
    fun okJava(info: JsonObject): List<Pair<String, Int>> {
        val req = info.int("required"); val max = info.int("max")
        return info.a("installs").map { it.obj() }.mapNotNull { j ->
            val m = j.int("major") ?: return@mapNotNull null
            if ((req == null || req == 0 || m >= req) && (max == null || max == 0 || m <= max)) j.s("path") to m else null
        }.sortedBy { it.second }
    }

    fun javaNeed(info: JsonObject): String {
        val req = info.int("required") ?: 0; val max = info.int("max") ?: 0
        return if (max != 0 && req == max) "Java $max" else if (req != 0) "Java $req 以上" else "Java"
    }
}
