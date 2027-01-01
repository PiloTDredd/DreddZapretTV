package com.pilotdredd.dreddzapret.engine

import android.content.Context
import android.os.Build
import com.pilotdredd.dreddzapret.AppLog
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/** Запускает byedpi (ciadpi) отдельным процессом как локальный SOCKS5-прокси. */
class ByeDpi(private val ctx: Context, private val preferredPort: Int) {
    /** Порт, на котором движок слушает сейчас. Обычно preferredPort, но тот может быть занят. */
    @Volatile var port: Int = preferredPort
        private set

    /** Порт [SafeDns], куда движок переправляет DNS из туннеля. null — DNS идёт как есть. */
    @Volatile var dnsPort: Int? = null
    /** Объезд: соединения с закрытыми адресами YouTube движок открывает к живому адресу Google. */
    @Volatile var detour: Detour? = null
    /** Просить сервер слать ответ кусками не больше этого (байт). Только для пробы TLS 1.2. */
    @Volatile var mss: Int? = null
    /** Вариант, с которым движок запущен сейчас. */
    @Volatile var strategy: String = ""
        private set
    private var restartLast: (() -> Boolean)? = null

    /** Перезапустить с тем же вариантом: после смены [protectPath]. */
    fun restart(): Boolean = restartLast?.invoke() ?: false

    /**
     * Приложения помнят старые адреса и наш DNS могут не спросить, поэтому подменяем не имя, а само соединение.
     * live — живые адреса Google по порядку: замолчал первый, движок сам переходит к следующему.
     * closed — ведём через живой сразу. known — остальные адреса сайта и превью: через живой, только когда не ответят.
     * Видеосерверы сюда нельзя: обычные адреса Google само видео не отдают (404, проверено 02.01.2027).
     */
    data class Detour(val live: List<String>, val closed: List<String>, val known: List<String> = emptyList()) {
        fun arg() = listOf(live, closed.filter { it !in live }, known.filter { it !in closed })
            .joinToString("=") { it.distinct().joinToString(",") }

        /** Движок нашёл закрытый адрес и ушёл на to: запоминаем, чтобы после перезапуска не ждать его снова. */
        fun learned(from: String, to: String) =
            if (to !in live) this else copy(live = listOf(to) + (live - to), closed = (closed + from).distinct())
    }

    companion object {
        const val TAG = "byedpi"
        private val DETOUR_LINE = Regex("""detour: ([0-9.]+) -> ([0-9.]+)""")

        /** Сокет LoopGuard: движок (и рабочий, и для подбора) выводит через него свои соединения из туннеля. */
        @Volatile var protectPath: String? = null
        /** Сколько соединений движок не принял, потому что кончились места: с включения обхода. */
        val overflows = java.util.concurrent.atomic.AtomicInteger()

        /**
         * Обход применяем только к этим сайтам (и их поддоменам). Остальное, что открывают приложения YouTube —
         * обновления с GitHub, перевод, SponsorBlock, — идёт без изменений: варианты обхода рвали эти соединения.
         */
        val HOSTS = listOf(
            "youtube.com", "youtu.be", "youtube-nocookie.com", "youtubekids.com", "ytimg.com", "ggpht.com",
            "googlevideo.com", "googleapis.com", "googleusercontent.com", "gstatic.com", "gvt1.com",
        )

        fun covers(host: String) = HOSTS.any { host == it || host.endsWith(".$it") }

        /** На этом устройстве нет TCP_MD5SIG: варианты с -S заведомо не работают. */
        @Volatile var noMd5 = false

        /**
         * Порт для запуска. Если он занят (старый движок ещё жив), новый не сможет его открыть,
         * а проверка подключится к старому и решит, что всё запустилось.
         */
        internal fun freePort(preferred: Int): Int {
            val local = InetAddress.getByName("127.0.0.1")
            repeat(5) {
                try {
                    ServerSocket(preferred, 1, local).use { return preferred }
                } catch (_: IOException) {
                    Thread.sleep(60)
                }
            }
            return ServerSocket(0, 1, local).use { it.localPort }
        }

        /** Вариант можно пробовать на этом устройстве. */
        fun supported(strategy: String) = !(noMd5 && strategy.split(Regex("""\s+""")).contains("-S"))
    }

    @Volatile private var process: Process? = null

    val isRunning: Boolean get() = process?.isAliveCompat() == true

    /** allowUdp=false — только TCP (для проверки); в VPN UDP нужен для DNS. */
    fun start(strategy: String, allowUdp: Boolean = false, dnsFakeTtl: Int? = null, onCrash: () -> Unit = {}): Boolean {
        stop()
        this.strategy = strategy
        restartLast = { start(strategy, allowUdp, dnsFakeTtl, onCrash) }
        port = freePort(preferredPort)
        if (port != preferredPort) AppLog.add(TAG, "порт $preferredPort занят, беру $port")
        val bin = File(ctx.applicationInfo.nativeLibraryDir, "libbyedpi.so").absolutePath
        val cmd = mutableListOf(bin, "-i", "127.0.0.1", "-p", port.toString())
        if (!allowUdp) cmd += "-U"
        protectPath?.let { cmd += listOf("-P", it) }
        dnsPort?.let { cmd += listOf("-J", it.toString()) }
        detour?.let { cmd += listOf("-9", it.arg()) }
        mss?.let { cmd += listOf("-k", it.toString()) }
        cmd += listOf("-G", ":" + HOSTS.joinToString(" "))
        // Буфер побольше: меньше системных вызовов на слабых приставках (видео 4K)
        cmd += listOf("-b", "65536")
        // DNS (UDP 53) — отдельной группой: фейки для него включаем, только если ответы подменяют,
        // и не зависим от того, есть ли -a в самой стратегии
        if (allowUdp) {
            cmd += listOf("-Ku", "-V53")
            if (dnsFakeTtl != null) cmd += listOf("-a1", "-t$dnsFakeTtl")
            // Стратегия — только для TCP (TLS и HTTP). UDP, кроме DNS, не попадает ни в одну группу,
            // и byedpi его сбрасывает: так отсекаем QUIC (UDP 443). Провайдеры душат QUIC к YouTube,
            // а приложение ждёт его вместо того, чтобы сразу пойти по TCP, где работает обход.
            cmd += listOf("-An", "-Kt,h")
        }
        cmd += strategy.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
        // Список сайтов всегда один и тот же: в каждой строке лога он не нужен
        AppLog.add(TAG, "start: ${cmd.drop(1).joinToString(" ").replace(" -G :" + HOSTS.joinToString(" "), "").replace(Regex("(-9 [0-9.,]+)=\\S*"), "$1")}")
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        process = p
        Thread({
            try {
                var notsent = false
                var md5 = false
                var poolFull = false
                p.inputStream.bufferedReader().forEachLine {
                    // Старые ядра (Android 8–9) не отдают это поле: byedpi пишет строку на каждое соединение,
                    // работе не мешает, а лог забивает
                    if (it.contains("tcpi_notsent_bytes not provided")) {
                        if (notsent) return@forEachLine
                        notsent = true
                    }
                    // Ядро без MD5-подписи TCP: варианты с -S тут рвут каждое соединение. Запоминаем и
                    // больше их не пробуем; строки на каждое соединение не пишем
                    if (it.contains("TCP_MD5SIG") || (md5 && it.contains("Protocol not available"))) {
                        if (!noMd5) AppLog.add(TAG, "ядро не поддерживает MD5-подпись (-S): такие варианты пропускаю")
                        noMd5 = true
                        md5 = true
                        return@forEachLine
                    }
                    // Каждое соединение к закрытому адресу — строка: пишем только новое
                    DETOUR_LINE.find(it)?.let { m ->
                        val (from, to) = m.destructured
                        val old = detour
                        val new = old?.learned(from, to)
                        if (process === p && new != old) {
                            detour = new
                            AppLog.add(TAG, "адрес $from не отвечает, веду через $to")
                        }
                        return@forEachLine
                    }
                    // Кончились места под соединения: на каждое новое — строка, за минуту они вытесняют весь лог
                    if (it.contains("pool is full")) {
                        overflows.incrementAndGet()
                        if (poolFull) return@forEachLine
                        poolFull = true
                        AppLog.add(TAG, "соединений больше, чем вмещает движок (дальше таких строк не пишу)")
                    }
                    AppLog.add(TAG, it)
                }
            } catch (_: Exception) {}
            val code = try { p.waitFor() } catch (_: InterruptedException) { -1 }
            // stop() обнуляет process до завершения, значит здесь движок упал сам
            if (process === p) {
                AppLog.add(TAG, "движок остановился сам, код $code")
                onCrash()
            }
        }, "byedpi-log-$port").apply { isDaemon = true }.start()
        return waitListening()
    }

    private fun waitListening(): Boolean {
        repeat(40) {
            if (process?.isAliveCompat() != true) return false
            try {
                Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), 100) }
                return process?.isAliveCompat() == true
            } catch (_: Exception) {
                Thread.sleep(50)
            }
        }
        return false
    }

    fun stop() {
        val p = process ?: return
        process = null
        p.destroy()
        // Обычно движок завершается сразу. Завис — убиваем, иначе он останется держать порт
        for (i in 1..30) {
            if (!p.isAliveCompat()) return
            try { Thread.sleep(50) } catch (_: InterruptedException) { break }
        }
        AppLog.add(TAG, "движок не завершился сам, останавливаю принудительно")
        try {
            if (Build.VERSION.SDK_INT >= 26) p.destroyForcibly()
            else p.javaClass.getDeclaredField("pid").apply { isAccessible = true }.getInt(p)
                .let { android.os.Process.killProcess(it) }
        } catch (_: Exception) {}
    }

}
