package com.pilotdredd.dreddzapret.update

/** Boot is an opt-in and only runs after VPN authorization and a previously verified strategy exist. */
internal object AutoStartPolicy {
    fun shouldStart(enabled: Boolean, vpnAuthorized: Boolean, hasVerifiedStrategy: Boolean): Boolean =
        enabled && vpnAuthorized && hasVerifiedStrategy
}
