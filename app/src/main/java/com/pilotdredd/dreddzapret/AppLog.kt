package com.pilotdredd.dreddzapret

import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Короткий журнал в памяти для экрана «Лог». Сам никуда не отправляется: только по кнопке «Отправить лог». */
object AppLog {
    private const val MAX = 1500
    private val lines = ArrayDeque<String>()
    private val time = SimpleDateFormat("HH:mm:ss", Locale.US)

    @Synchronized
    fun add(tag: String, text: String) {
        Log.i(tag, text)
        lines.addLast("${time.format(Date())} $tag: $text")
        while (lines.size > MAX) lines.removeFirst()
    }

    @Synchronized
    fun snapshot(): List<String> = lines.toList()
}
