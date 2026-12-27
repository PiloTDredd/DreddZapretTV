package com.pilotdredd.dreddzapret.engine

/** Rules for keeping a manual strategy scan from persisting a candidate that failed its probes. */
internal object StrategySelectionPolicy {
    /** A local video cache may fail even when the YouTube UI and video hosts respond. */
    fun enoughForSearch(result: Tester.Result): Boolean = result.usable && result.imagesOk

    /** Столько ещё вариантов пробуем, если всё открылось, кроме видеосервера, с которого пойдёт видео. */
    const val LOCAL_CACHE_TRIES = 4

    /** Закончить подбор на этом варианте. extraTries — сколько вариантов уже попробовали сверх первого подходящего. */
    fun stopSearch(result: Tester.Result, extraTries: Int): Boolean =
        enoughForSearch(result) && (result.localOk != false || extraTries >= LOCAL_CACHE_TRIES)

    /**
     * Адреса закрыты целиком: соединения не устанавливаются ни с одним вариантом, хотя мы уже ждали.
     * Дальше перебирать бесполезно, а лишние запросы могут продлить блокировку.
     */
    fun addressesClosed(blockedInRow: Int, waits: Int): Boolean =
        blockedInRow >= 3 && waits >= Tester.MAX_WAITS

    fun persistedStrategy(current: String, candidate: String, result: Tester.Result): String =
        if (result.usable) candidate else current

    /** A completed failed scan should not be repeated automatically on the immediately following enable. */
    fun skipImmediateRetry(searchCompleted: Boolean, result: Tester.Result?): Boolean =
        searchCompleted && (result == null || !result.usable)
}
