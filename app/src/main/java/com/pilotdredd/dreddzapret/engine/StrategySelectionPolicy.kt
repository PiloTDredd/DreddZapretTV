package com.pilotdredd.dreddzapret.engine

/** Rules for keeping a manual strategy scan from persisting a candidate that failed its probes. */
internal object StrategySelectionPolicy {
    /** A local video cache may fail even when the YouTube UI and video hosts respond. */
    fun enoughForSearch(result: Tester.Result): Boolean = result.usable && result.imagesOk

    fun persistedStrategy(current: String, candidate: String, result: Tester.Result): String =
        if (result.usable) candidate else current

    /** A completed failed scan should not be repeated automatically on the immediately following enable. */
    fun skipImmediateRetry(searchCompleted: Boolean, result: Tester.Result?): Boolean =
        searchCompleted && (result == null || !result.usable)
}
