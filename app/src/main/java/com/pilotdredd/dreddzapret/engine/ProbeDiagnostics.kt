package com.pilotdredd.dreddzapret.engine

/** Probe diagnostics describe observed connectivity, not the cause or real video playback. */
internal object ProbeDiagnostics {
    const val CONNECTION_FAILURE = "Соединения с серверами YouTube не устанавливаются. Проверь интернет и повтори подбор позже. Не помогло — пришли лог"
    const val LOCAL_CACHE_FAILURE = "Локальный видеосервер не ответил. Основные проверки соединения прошли — проверь видео. Не идёт — включи обход и нажми «Видео не идёт», не помогло — пришли TXT-лог"

    const val ADDRESS_FAILURE = "Настройку для видео нашёл, но часть адресов YouTube не отвечает. Проверь YouTube. Не открылся — перезагрузи роутер и повтори подбор, не помогло — пришли лог"

    fun warning(result: Tester.Result): String = when {
        result.ipBlocked -> CONNECTION_FAILURE
        result.addressLimited -> ADDRESS_FAILURE
        result.coreOk && result.videoOk > 0 && result.localOk == false -> LOCAL_CACHE_FAILURE
        else -> ""
    }

    fun retryMessage(seconds: Int): String = "Соединения не устанавливаются, повторная проверка через $seconds с…"

    fun connectionFailureLog(result: Tester.Result): String =
        "соединения не устанавливаются (${result.connFails} из ${result.attempts}): причина не установлена"
}
