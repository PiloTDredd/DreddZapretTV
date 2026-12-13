package com.pilotdredd.dreddzapret.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.pilotdredd.dreddzapret.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Автообновление с GitHub Releases (как у Windows-версии).
 * Последний релиз: api.github.com/repos/PiloTDredd/DreddZapretTV/releases/latest, файл DreddZapretTV.apk.
 * Android сам проверяет, что новая версия подписана тем же ключом, иначе не установит.
 */
object Updater {
    private const val TAG = "updater"
    const val REPO = "PiloTDredd/DreddZapretTV"
    const val ASSET = "DreddZapretTV.apk"
    /** Проверяем при каждом открытии приложения; чаще раза в 5 минут не дёргаем GitHub (лимит 60 запросов в час). */
    private const val CHECK_EVERY_MS = 5 * 60 * 1000L

    sealed interface State {
        data object Idle : State
        data class Available(val version: String, val url: String, val size: Long) : State
        data class Downloading(val version: String, val progress: Float) : State
        data class Installing(val version: String) : State
        data class Failed(val message: String) : State
    }

    val state = MutableStateFlow<State>(State.Idle)

    /** Сравнение версий вида 0.1.0 / v0.2.10 */
    fun isNewer(remote: String, local: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").split('.', '-').map { it.toIntOrNull() ?: 0 }
        val r = parts(remote); val l = parts(local)
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }; val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("dz", Context.MODE_PRIVATE)

    /** Проверить, есть ли новая версия. force=false — не чаще раза в 5 минут. */
    suspend fun check(ctx: Context, force: Boolean = false) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!force && now - prefs(ctx).getLong("update_checked", 0) < CHECK_EVERY_MS) {
            // Уже проверяли недавно — покажем то, что нашли тогда
            prefs(ctx).getString("update_found", null)?.let { restore(it) }
            return@withContext
        }
        try {
            val c = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 8000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "DreddZapretTV/${BuildConfig.VERSION_NAME}")
            if (c.responseCode != 200) { Log.i(TAG, "check: HTTP ${c.responseCode}"); return@withContext }
            val json = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val tag = json.getString("tag_name")
            val assets = json.getJSONArray("assets")
            var url: String? = null; var size = 0L
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.getString("name") == ASSET) { url = a.getString("browser_download_url"); size = a.optLong("size") }
            }
            prefs(ctx).edit().putLong("update_checked", now).apply()
            if (url != null && isNewer(tag, BuildConfig.VERSION_NAME)) {
                val found = "$tag|$url|$size"
                prefs(ctx).edit().putString("update_found", found).apply()
                restore(found)
                Log.i(TAG, "available $tag")
            } else {
                prefs(ctx).edit().remove("update_found").apply()
                state.value = State.Idle
            }
        } catch (e: Exception) {
            Log.i(TAG, "check failed: ${e.message}")
        }
    }

    private fun restore(found: String) {
        val (tag, url, size) = found.split('|')
        if (isNewer(tag, BuildConfig.VERSION_NAME)) {
            state.value = State.Available(tag.removePrefix("v"), url, size.toLongOrNull() ?: 0)
        }
    }

    /** Можно ли приложению ставить APK (Android 8+: «Установка неизвестных приложений»). */
    fun canInstall(ctx: Context) =
        Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    /** Экран настроек, где пользователь разрешает установку из DreddZapret TV. */
    fun permissionIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Скачать и запустить установку. */
    suspend fun downloadAndInstall(ctx: Context) = withContext(Dispatchers.IO) {
        val a = state.value as? State.Available ?: return@withContext
        val file = File(ctx.cacheDir, "update.apk")
        try {
            state.value = State.Downloading(a.version, 0f)
            val c = URL(a.url).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = true
            c.connectTimeout = 15000; c.readTimeout = 30000
            c.setRequestProperty("User-Agent", "DreddZapretTV/${BuildConfig.VERSION_NAME}")
            val total = if (c.contentLengthLong > 0) c.contentLengthLong else a.size
            c.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) state.value = State.Downloading(a.version, done.toFloat() / total)
                    }
                }
            }
            state.value = State.Installing(a.version)
            install(ctx, file)
        } catch (e: Exception) {
            Log.e(TAG, "download failed", e)
            state.value = State.Failed("Не удалось скачать обновление. Проверь интернет и попробуй ещё раз.")
        }
    }

    /** Установка через PackageInstaller: Android покажет окно «Обновить приложение?». */
    private fun install(ctx: Context, apk: File) {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(ctx.packageName)
        val id = pi.createSession(params)
        pi.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val intent = Intent(ctx, InstallResultReceiver::class.java)
            val sender = PendingIntent.getBroadcast(ctx, id, intent, flags)
            session.commit(sender.intentSender)
        }
    }
}

/** Получает результат установки; если нужно подтверждение пользователя — показывает системное окно. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { context.startActivity(it) }
            }
            PackageInstaller.STATUS_SUCCESS -> Log.i("updater", "installed")
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                Log.e("updater", "install failed: $status $msg")
                Updater.state.value = Updater.State.Failed("Обновление не установилось ($msg)")
            }
        }
    }
}
