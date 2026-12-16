package io.github.sunaneko1223.mcsm.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import io.github.sunaneko1223.mcsm.BuildConfig
import io.github.sunaneko1223.mcsm.data.Api
import io.github.sunaneko1223.mcsm.data.JsonCodec
import io.github.sunaneko1223.mcsm.data.a
import io.github.sunaneko1223.mcsm.data.obj
import io.github.sunaneko1223.mcsm.data.s
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

/** アプリの更新: GitHub の MCSM-Android の最新リリースを見て、新しければ APK を入れる。 */
object Updater {
    private const val LATEST = "https://api.github.com/repos/sunaneko1223/MCSM-Android/releases/latest"
    // GitHub のダウンロードは別のホスト(CDN)へ転送されるので、更新だけは転送をたどる(PC の鍵は付けない)
    private val http by lazy { Api.http.newBuilder().followRedirects(true).followSslRedirects(false).build() }
    private const val DOWNLOAD_PREFIX = "https://github.com/sunaneko1223/MCSM-Android/releases/download/"

    data class Release(val version: String, val apkUrl: String, val newer: Boolean)

    /** バージョンを比べる("v0.2.0" > "0.1.10")。 */
    fun isNewer(remote: String, local: String): Boolean {
        fun parts(v: String) = v.trimStart('v', 'V').split('.', '-').mapNotNull { it.toIntOrNull() }
        val a = parts(remote)
        val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    suspend fun check(): Release? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(LATEST).header("Accept", "application/vnd.github+json").header("User-Agent", "MCSM-Android").build()
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@runCatching null
                val o = JsonCodec.parseToJsonElement(r.body?.string().orEmpty()).obj()
                val tag = o.s("tag_name")
                val apk = o.a("assets").map { it.obj() }.firstOrNull { it.s("name").endsWith(".apk") }?.s("browser_download_url") ?: return@runCatching null
                if (!apk.startsWith(DOWNLOAD_PREFIX)) return@runCatching null // 自分のリポジトリの Releases 以外からは入れない
                if (!Regex("^v?\\d+(\\.\\d+){1,3}$").matches(tag)) return@runCatching null // ファイル名に使うので、変な名前のタグは入れない
                Release(tag, apk, isNewer(tag, BuildConfig.VERSION_NAME))
            }
        }.getOrNull()
    }

    /** ダウンロードして、Android のインストール画面を開く。戻り値は画面に出す文。 */
    suspend fun downloadAndInstall(c: Context, r: Release): String {
        if (Build.VERSION.SDK_INT >= 26 && !c.packageManager.canRequestPackageInstalls()) {
            c.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return "「この提供元のアプリを許可」をオンにしてから、もう一度押してください"
        }
        val file = withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(c.cacheDir, "updates").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() } // 前に落とした古い APK を片づける
                val f = File(dir, "mcsm-${r.version}.apk")
                val req = Request.Builder().url(r.apkUrl).header("User-Agent", "MCSM-Android").build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    resp.body?.byteStream()?.use { input -> f.outputStream().use { input.copyTo(it) } }
                }
                f
            }.getOrNull()
        } ?: return "ダウンロードできませんでした"
        val uri = FileProvider.getUriForFile(c, "${c.packageName}.files", file)
        c.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        return "${r.version} を入れる画面を開きました"
    }
}
