package com.pilotdredd.dreddzapret.engine

/** Process.isAlive requires API 26; exitValue is nonblocking and available since API 1. */
internal fun Process.isAliveCompat(): Boolean = try {
    exitValue()
    false
} catch (_: IllegalThreadStateException) {
    true
}
