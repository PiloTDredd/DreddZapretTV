package com.pilotdredd.dreddzapret

import android.content.Context
import com.pilotdredd.dreddzapret.engine.Strategies
import com.pilotdredd.dreddzapret.engine.StrategySelectionPolicy
import kotlinx.coroutines.flow.MutableStateFlow

enum class Status { OFF, STARTING, ON, ERROR }

/** Общее состояние приложения (один процесс: UI и VPN-сервис). */
object AppState {
    val status = MutableStateFlow(Status.OFF)
    val message = MutableStateFlow("")
    /** Обход включён, но проверка после включения не прошла. Пусто — всё хорошо. */
    val problem = MutableStateFlow("")
    val autoStartEnabled = MutableStateFlow(false)
    /** Ручной подбор только что не нашёл рабочего варианта: при ближайшем включении сами не перебираем. */
    @Volatile var allTried = false
    /** Только что законченный ручной подбор упёрся в этот адрес: служба покажет ту же причину. */
    @Volatile var stuckOnHost: String? = null
    /** Варианты, про которые человек сказал «Видео не идёт»: по этой кнопке их больше не предлагаем. */
    val videoRejected: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Сколько скачал YouTube с каждым из них. */
    internal val videoTraffic: MutableMap<String, StrategySelectionPolicy.Traffic> = java.util.concurrent.ConcurrentHashMap()

    /** Что уже выбирал ручной подбор и что человек отверг: «Подобрать заново» пробует это последним. */
    val pickedEarlier: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("dz", Context.MODE_PRIVATE)

    fun strategy(ctx: Context): String =
        prefs(ctx).getString("strategy", null) ?: Strategies.DEFAULT

    fun setStrategy(ctx: Context, s: String) =
        prefs(ctx).edit().putString("strategy", s).apply()

    fun hasPicked(ctx: Context) = prefs(ctx).contains("strategy")

    fun autoStart(ctx: Context) = prefs(ctx).getBoolean("auto_start", false)

    fun setAutoStart(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean("auto_start", enabled).apply()
        autoStartEnabled.value = enabled
    }

    fun loadPreferences(ctx: Context) {
        autoStartEnabled.value = autoStart(ctx)
    }
}
