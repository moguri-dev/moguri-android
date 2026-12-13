package dev.moguri.android

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.util.Log

/**
 * The Tailscale app carries every connection to the computer. Moguri can only ask it to connect: installing it, signing
 * in and Android's own VPN permission stay with the person.
 */
object Tailscale {
    const val PACKAGE = "com.tailscale.ipn"
    private const val RECEIVER = "com.tailscale.ipn.IPNReceiver"
    private const val ACTION_CONNECT = "com.tailscale.ipn.CONNECT_VPN"
    private const val DOWNLOAD_PAGE = "https://tailscale.com/download/android"
    private const val TAG = "MoguriTailscale"

    enum class Prompt { CONNECT, INSTALL }

    /** What to offer when the app opens, or null when a VPN is already up. */
    fun promptFor(vpnActive: Boolean, installed: Boolean): Prompt? = when {
        vpnActive -> null
        installed -> Prompt.CONNECT
        else -> Prompt.INSTALL
    }

    /** True while any VPN is up. Android does not say which app owns it, so another VPN also counts as connected. */
    fun vpnActive(context: Context): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val isVpn = { capabilities: NetworkCapabilities? -> capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
        if (isVpn(manager.getNetworkCapabilities(manager.activeNetwork))) return true
        @Suppress("DEPRECATION")
        return manager.allNetworks.any { isVpn(manager.getNetworkCapabilities(it)) }
    }

    fun installed(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /** Asks the Tailscale app to connect. It may ignore the request, so the caller checks [vpnActive] afterwards. */
    fun requestConnect(context: Context): Boolean = try {
        context.sendBroadcast(Intent(ACTION_CONNECT).setClassName(PACKAGE, RECEIVER))
        true
    } catch (error: SecurityException) {
        Log.w(TAG, "Tailscale refused the connect request.", error)
        false
    }

    fun openApp(context: Context): Boolean {
        val launch = context.packageManager.getLaunchIntentForPackage(PACKAGE) ?: return false
        return start(context, launch)
    }

    fun openInstall(context: Context): Boolean =
        start(context, Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$PACKAGE"))) ||
            start(context, Intent(Intent.ACTION_VIEW, Uri.parse(DOWNLOAD_PAGE)))

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (error: ActivityNotFoundException) {
        Log.w(TAG, "No app can open ${intent.data ?: intent.component}.", error)
        false
    }
}
