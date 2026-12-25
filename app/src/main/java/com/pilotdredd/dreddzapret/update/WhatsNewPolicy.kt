package com.pilotdredd.dreddzapret.update

/** Small, deterministic policy for one-time release notes. */
internal object WhatsNewPolicy {
    fun shouldShow(seenVersion: String?, currentVersion: String, hasPreviousInstall: Boolean): Boolean =
        seenVersion != currentVersion && (seenVersion != null || hasPreviousInstall)
}
