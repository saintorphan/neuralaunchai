package com.saintorphan.switchboard

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.net.InetSocketAddress
import java.net.Socket

object TailscaleCheck {
    private const val MAGIC_DNS = "100.100.100.100"
    private const val MAGIC_DNS_PORT = 53
    private const val PROBE_TIMEOUT_MS = 1500
    const val TAILSCALE_PKG = "com.tailscale.ipn"
    const val PLAY_URL = "https://play.google.com/store/apps/details?id=com.tailscale.ipn"

    /**
     * Returns true iff the Tailscale daemon on this device is reachable AND
     * the user is signed in. The MagicDNS resolver at 100.100.100.100 is only
     * routable when the tailnet is up — VPN off or signed-out = no route.
     *
     * Run off the main thread.
     */
    fun isReady(): Boolean {
        return try {
            Socket().use { s ->
                s.connect(InetSocketAddress(MAGIC_DNS, MAGIC_DNS_PORT), PROBE_TIMEOUT_MS)
                s.isConnected
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Returns true if the Tailscale Android app is installed.
     */
    fun isInstalled(ctx: Context): Boolean {
        return try {
            ctx.packageManager.getPackageInfo(TAILSCALE_PKG, 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Open the Tailscale app, or its Play Store page if not installed. */
    fun openTailscale(ctx: Context) {
        val launch = ctx.packageManager.getLaunchIntentForPackage(TAILSCALE_PKG)
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(launch)
            return
        }
        val play = Intent(Intent.ACTION_VIEW, Uri.parse(PLAY_URL))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(play)
    }
}
