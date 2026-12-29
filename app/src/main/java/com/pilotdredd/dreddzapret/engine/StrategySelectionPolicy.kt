package com.pilotdredd.dreddzapret.engine

/** Rules for keeping a manual strategy scan from persisting a candidate that failed its probes. */
internal object StrategySelectionPolicy {
    /** A local video cache may fail even when the YouTube UI and video hosts respond. */
    fun enoughForSearch(result: Tester.Result): Boolean = result.usable && result.imagesOk

    /** Лучше искать нечего: открылось всё, включая видеосервер человека, а на старых Android — и по TLS 1.2. */
    fun complete(result: Tester.Result): Boolean =
        enoughForSearch(result) && result.localOk != false && result.tls12Ok != false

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
