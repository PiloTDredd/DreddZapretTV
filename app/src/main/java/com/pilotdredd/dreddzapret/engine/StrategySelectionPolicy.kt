package com.pilotdredd.dreddzapret.engine

/** Rules for keeping a manual strategy scan from persisting a candidate that failed its probes. */
internal object StrategySelectionPolicy {
    /** A local video cache may fail even when the YouTube UI and video hosts respond. */
    fun enoughForSearch(result: Tester.Result): Boolean = result.usable && result.imagesOk

    /** Лучше искать нечего: открылось всё, включая видеосервер человека. */
    fun complete(result: Tester.Result): Boolean = enoughForSearch(result) && result.localOk != false

    /**
     * Часть адресов YouTube уже не принимает соединения. По логам после длинного перебора в таких сетях
     * адресов отвечало ещё меньше (12 из 15 → 4 из 15), поэтому пробуем только самые удачные варианты.
     */
    fun addressesShaky(aliveShare: Int?): Boolean = aliveShare != null && aliveShare < SHAKY_SHARE
    private const val SHAKY_SHARE = 85
    /** Сколько вариантов пробуем в такой сети: сами при включении и по просьбе человека. */
    const val SHAKY_AUTO_TRIES = 4
    const val SHAKY_MANUAL_TRIES = 8
    /** Столько вариантов подряд упёрлись в адреса — ручной подбор останавливаем. */
    const val BLAMED_IN_ROW = 2

    /** Подходит, но не всё открылось: лучше уже искали, при каждом включении не повторяем. */
    fun needsSearchMark(result: Tester.Result): Boolean = enoughForSearch(result) && !complete(result)

    /** Закончить подбор на этом варианте. */
    fun stopSearch(result: Tester.Result): Boolean = result.addressLimited || complete(result)

    /** Столько ещё вариантов проверяем полностью, если подходящий есть, но с ним открылось не всё. */
    const val LOCAL_CACHE_TRIES = 4
    /** Отброшенные сразу считаем отдельно: раньше они съедали все попытки, и до рабочего варианта не доходило. */
    const val QUICK_REJECT_TRIES = 12

    /** Сколько ещё искать вариант лучше, когда подходящий уже есть. */
    class ExtraTries {
        private var full = 0
        private var quick = 0
        /** Учесть проверенный вариант (первый подходящий — тоже). true — попытки кончились. */
        fun spend(result: Tester.Result): Boolean {
            if (result.quickRejected) quick++ else full++
            return full > LOCAL_CACHE_TRIES || quick >= QUICK_REJECT_TRIES
        }
    }

    /** Столько почти рабочих вариантов упёрлись в один и тот же адрес — перебор останавливаем. */
    const val SAME_HOST_TRIES = 4

    /**
     * По логам (TCL, Ростелеком) youtubei.googleapis.com молчал с 15 вариантами подряд, остальное открывалось,
     * а перебор шёл до конца списка. Если адрес хоть раз ответил, считаем заново: дело может быть в варианте.
     */
    class SameHost {
        private val count = mutableMapOf<String, Int>()
        /** Адрес, в который упёрся перебор; null — ещё есть смысл искать. */
        var stuckOn: String? = null
            private set
        /** Учесть проверенный вариант. true — дальше перебирать бесполезно. */
        fun spend(result: Tester.Result): Boolean {
            count.keys.filter(result::coreAnswered).forEach { count.remove(it) }
            val host = result.onlyCoreFailed ?: return false
            val n = (count[host] ?: 0) + 1
            count[host] = n
            if (n >= SAME_HOST_TRIES) stuckOn = host
            return stuckOn != null
        }
    }

    /** Столько проверок подряд видеосервер человека не принял соединение — варианты больше не меняем. */
    const val LOCAL_UNREACHABLE_TRIES = 2

    /**
     * Человек говорит «видео не идёт», а через обход почти ничего не прошло: YouTube открыт в приложении,
     * которое идёт мимо (по логу Яндекс ТВ — 12 КБ за 5 минут). Минуту даём, чтобы успеть его открыть.
     */
    fun appBypassesTunnel(receivedBytes: Long, seconds: Long): Boolean =
        seconds >= 60 && receivedBytes in 0 until 32 * 1024

    /** Сколько YouTube скачал через вариант, пока человек не нажал «Видео не идёт». */
    data class Traffic(val receivedBytes: Long, val seconds: Long)

    /**
     * Круг по «Видео не идёт» закончился, не подошёл никто: возвращаем не последний, а тот, с которым YouTube качал
     * быстрее всех. По логу Sony (02.01.2027) один вариант дал 16 МБ за 40 секунд, а остался другой, случайный.
     * null — ни с одним не скачалось и мегабайта.
     */
    fun bestByTraffic(seen: Map<String, Traffic>): String? = seen
        .filterValues { it.receivedBytes >= 1024 * 1024 && it.seconds > 0 }
        .maxByOrNull { it.value.receivedBytes / maxOf(it.value.seconds, MIN_TRAFFIC_SECONDS) }?.key
    private const val MIN_TRAFFIC_SECONDS = 20L

    /** По кнопке «Видео не идёт» не меняем вариант, с которым открылось всё, на тот, с которым молчит видеосервер. */
    fun worseThanCurrent(current: Tester.Result, candidate: Tester.Result): Boolean =
        complete(current) && !complete(candidate)

    /** Порядок ручного подбора: уже выбранные раньше — в конец, чтобы «Подобрать заново» не возвращал то же самое. */
    fun pickOrder(all: List<String>, pickedEarlier: Set<String>): List<String> =
        all.filter { it !in pickedEarlier } + all.filter { it in pickedEarlier }

    /** Вариант стоит сохранить: YouTube открылся или мешают только адреса, на которые вариант не влияет. */
    fun worthKeeping(result: Tester.Result): Boolean = result.usable || result.addressLimited

    /** Что пробовать по кнопке «Видео не идёт»: по кругу после текущего, без уже отвергнутых. */
    fun nextCandidates(all: List<String>, current: String, rejected: Set<String>): List<String> {
        val i = all.indexOf(current)
        return (all.drop(i + 1) + all.take(i + 1)).filter { it != current && it !in rejected }
    }

    /**
     * Адреса закрыты целиком: соединения не устанавливаются ни с одним вариантом, хотя мы уже ждали.
     * Дальше перебирать бесполезно, а лишние запросы могут продлить блокировку.
     */
    fun addressesClosed(blockedInRow: Int, waits: Int): Boolean =
        blockedInRow >= 3 && waits >= Tester.MAX_WAITS

    fun persistedStrategy(current: String, candidate: String, result: Tester.Result): String =
        if (worthKeeping(result)) candidate else current

    /** A completed failed scan should not be repeated automatically on the immediately following enable. */
    fun skipImmediateRetry(searchCompleted: Boolean, result: Tester.Result?): Boolean =
        searchCompleted && (result == null || !result.usable)
}
