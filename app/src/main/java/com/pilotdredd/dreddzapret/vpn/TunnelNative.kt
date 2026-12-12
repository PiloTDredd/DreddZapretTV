package com.pilotdredd.dreddzapret.vpn

/** JNI к hev-socks5-tunnel (имя класса задано при сборке: PKGNAME/CLSNAME). */
object TunnelNative {
    init { System.loadLibrary("hev-socks5-tunnel") }

    @JvmStatic external fun TProxyStartService(configPath: String, fd: Int): Boolean
    @JvmStatic external fun TProxyStopService(): Boolean
    @JvmStatic external fun TProxyIsRunning(): Boolean
    @JvmStatic external fun TProxyGetStats(): LongArray?
}
