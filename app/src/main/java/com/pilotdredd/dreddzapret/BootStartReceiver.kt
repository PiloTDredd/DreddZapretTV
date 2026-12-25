package com.pilotdredd.dreddzapret

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.util.Log
import com.pilotdredd.dreddzapret.vpn.DzVpnService
import com.pilotdredd.dreddzapret.update.AutoStartPolicy

/** Starts once after the user's explicit opt-in; never tries to open VPN consent UI from background. */
class BootStartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val enabled = AppState.autoStart(context)
        val authorized = VpnService.prepare(context) == null
        val picked = AppState.hasPicked(context)
        Log.i("dzboot", "boot completed: enabled=$enabled authorized=$authorized savedStrategy=$picked")
        // Android requires the owner to approve VPN at least once. A boot receiver cannot request it.
        if (!AutoStartPolicy.shouldStart(
                enabled = enabled,
                vpnAuthorized = authorized,
                hasVerifiedStrategy = picked
            )) return
        try {
            val service = Intent(context, DzVpnService::class.java).setAction(DzVpnService.ACTION_BOOT_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(service)
            else context.startService(service)
            Log.i("dzboot", "foreground service start requested")
        } catch (_: RuntimeException) {
            // Some Android TV builds restrict background starts; the user can still start it normally.
            Log.w("dzboot", "Android rejected the background service start")
        }
    }
}
