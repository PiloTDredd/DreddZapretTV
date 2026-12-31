package com.pilotdredd.dreddzapret.update

import java.util.Calendar

/** Когда показывать новогоднее поздравление. Каждое — один раз. */
object HolidayPolicy {
    /** [year] — наступающий или уже наступивший год. */
    data class Greeting(val year: Int, val arrived: Boolean) {
        /** Отметка «уже показывали»: у «с наступающим» и «с Новым годом» — своя. */
        val key get() = "$year-${if (arrived) "new" else "eve"}"
    }

    private const val EVE_FROM_DAY = 28
    private const val NEW_YEAR_TO_DAY = 10

    /** null — не праздники. */
    fun greeting(now: Calendar): Greeting? {
        val day = now.get(Calendar.DAY_OF_MONTH)
        val year = now.get(Calendar.YEAR)
        return when (now.get(Calendar.MONTH)) {
            Calendar.DECEMBER -> if (day >= EVE_FROM_DAY) Greeting(year + 1, arrived = false) else null
            Calendar.JANUARY -> if (day <= NEW_YEAR_TO_DAY) Greeting(year, arrived = true) else null
            else -> null
        }
    }

    fun toShow(now: Calendar, seen: Set<String>): Greeting? = greeting(now)?.takeIf { it.key !in seen }

    /** Сколько осталось до 1 января года [year] по часам устройства. */
    fun millisLeft(now: Calendar, year: Int): Long {
        val midnight = (now.clone() as Calendar).apply { clear(); set(year, Calendar.JANUARY, 1) }
        return (midnight.timeInMillis - now.timeInMillis).coerceAtLeast(0)
    }

    fun countdown(millis: Long): String {
        // Вверх: ноль на часах — это уже полночь
        val s = (millis + 999) / 1000
        val days = s / 86_400
        val clock = listOf(s / 3600 % 24, s / 60 % 60, s % 60).joinToString(":") { it.toString().padStart(2, '0') }
        return if (days > 0) "$days д  $clock" else clock
    }
}
