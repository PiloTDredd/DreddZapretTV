package com.pilotdredd.dreddzapret.engine

/** Probe diagnostics describe observed connectivity, not the cause or real video playback. */
internal object ProbeDiagnostics {
    const val CONNECTION_FAILURE = "Соединения с серверами YouTube не устанавливаются. Проверь интернет и повтори подбор позже. Не помогло — пришли лог"
    const val LOCAL_CACHE_FAILURE = "Локальный видеосервер не ответил. Основные проверки соединения прошли — проверь видео. Не идёт — включи обход и нажми «Видео не идёт», не помогло — пришли TXT-лог"

    const val ADDRESS_FAILURE = "Настройку для видео нашёл, но часть адресов YouTube не отвечает. Проверь YouTube. Не открылся — перезагрузи роутер и повтори подбор, не помогло — пришли лог"

    fun sameHostLog(host: String): String =
        "$host не отвечает ни с одним почти рабочим вариантом: останавливаю перебор, оставляю лучший"

    const val ADDRESSES_BUSY = "Часть адресов YouTube сейчас не отвечает, вариант обхода тут ни при чём. Оставил прежний. Подожди 10–20 минут и включи снова"

    const val LOCAL_UNREACHABLE = "Видеосервер провайдера сейчас не принимает соединения, вариант обхода тут ни при чём. Оставил прежний. Подожди 10–20 минут или перезагрузи роутер"

    const val APP_BYPASSES = "YouTube почти не обращался к обходу. Закрой YouTube полностью и открой снова. Не помогло — напиши нам, в каком приложении смотришь"

    fun warning(result: Tester.Result): String = when {
        result.ipBlocked -> CONNECTION_FAILURE
        result.addressLimited -> ADDRESS_FAILURE
        result.addressesToBlame -> ADDRESSES_BUSY
        result.coreOk && result.videoOk > 0 && result.localOk == false -> LOCAL_CACHE_FAILURE
        else -> ""
    }

    fun retryMessage(seconds: Int): String = "Соединения не устанавливаются, повторная проверка через $seconds с…"

    fun connectionFailureLog(result: Tester.Result): String =
        "соединения не устанавливаются (${result.connFails} из ${result.attempts}): причина не установлена"
}
