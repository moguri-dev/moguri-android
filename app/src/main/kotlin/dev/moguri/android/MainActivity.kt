package dev.moguri.android

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback

/**
 * Shows the Moguri mobile client exactly as the computer's phone gateway serves it. Loading it from the gateway, not
 * bundling it, keeps the client on the same protocol version as the desktop and passes the gateway's same-origin check.
 */
class MainActivity : ComponentActivity() {
    private lateinit var origin: String
    private lateinit var webView: WebView
    private lateinit var errorPanel: View
    private var mainFrameFailed = false
    private var webViewDestroyed = false
    private var tailscaleDialog: AlertDialog? = null
    private var updater: AppUpdater? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val stored = GatewayStore(this).origin()
        val startUrl = startUrlFor(intent, stored)
        if (stored == null || startUrl == null) {
            finish()
            return
        }
        origin = stored

        setContentView(R.layout.activity_main)
        findViewById<View>(R.id.root).padForSystemBars()
        webView = findViewById(R.id.web_view)
        errorPanel = findViewById(R.id.error_panel)
        findViewById<View>(R.id.retry).setOnClickListener { load(webView.url ?: "$origin/") }
        findViewById<View>(R.id.change_gateway).setOnClickListener {
            startActivity(Intent(this, SetupActivity::class.java))
        }
        configureWebView()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        })

        if (savedInstanceState == null || webView.restoreState(savedInstanceState) == null) load(startUrl)
        if (savedInstanceState == null) offerTailscale()
        updater = AppUpdater(this).also(AppUpdater::checkDaily)
        // The system may have stopped the connection while the app was away; opening the app is allowed to start it again.
        NotificationService.sync(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        startUrlFor(intent, origin)?.let(::load)
    }

    /**
     * Where to start, or null after handing off to setup. A link or extra for another origin never switches the
     * gateway silently: the person confirms it in [SetupActivity] first.
     */
    private fun startUrlFor(intent: Intent, stored: String?): String? {
        val requested = intent.getStringExtra(EXTRA_START_URL) ?: intent.dataString.takeIf { intent.action == Intent.ACTION_VIEW }
        if (requested != null) {
            val parsed = GatewayUrl.parse(requested)
            if (parsed is GatewayInput.Valid && parsed.origin == stored) return parsed.startUrl
            startActivity(SetupActivity.confirmLink(this, requested))
            return null
        }
        if (stored == null) {
            startActivity(Intent(this, SetupActivity::class.java))
            return null
        }
        return "$stored/"
    }

    // The client is a JavaScript app, only ever loaded from the paired gateway origin; the bridge holds no method that reads data back out.
    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
            userAgentString = "$userAgentString MoguriAndroid/${BuildConfig.VERSION_NAME}"
        }
        webView.webViewClient = GatewayClient()
        // Reachable only from the paired gateway's own pages: every other origin is refused before it loads.
        webView.addJavascriptInterface(NotificationBridge(origin, NotificationStore(this), ::notificationsChanged), NotificationBridge.NAME)
    }

    /** Called on a WebView thread when the page's notification switch changes. */
    private fun notificationsChanged(enabled: Boolean) {
        runOnUiThread {
            if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
            }
            NotificationService.sync(this)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_NOTIFICATIONS && grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, R.string.notify_permission_denied, Toast.LENGTH_LONG).show()
        }
    }

    /** Opening the app without a VPN can't reach the computer, so offer to connect Tailscale (or to get it) once per launch. */
    private fun offerTailscale() {
        val prompt = Tailscale.promptFor(Tailscale.vpnActive(this), Tailscale.installed(this)) ?: return
        val connect = prompt == Tailscale.Prompt.CONNECT
        tailscaleDialog = AlertDialog.Builder(this)
            .setTitle(R.string.tailscale_title)
            .setMessage(if (connect) R.string.tailscale_connect_body else R.string.tailscale_install_body)
            .setPositiveButton(if (connect) R.string.tailscale_connect else R.string.tailscale_install) { _, _ ->
                if (connect) awaitVpn(if (Tailscale.requestConnect(this)) VPN_WAIT_ATTEMPTS else 0)
                else if (!Tailscale.openInstall(this)) Toast.makeText(this, R.string.no_browser, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.not_now, null)
            .show()
    }

    /** Reloads once the VPN is up. If Tailscale did not connect on request, opens it so the person can. */
    private fun awaitVpn(attempts: Int) {
        if (isFinishing || isDestroyed) return
        if (Tailscale.vpnActive(this)) {
            load(webView.url ?: "$origin/")
            return
        }
        if (attempts <= 0) {
            if (!Tailscale.openApp(this)) Toast.makeText(this, R.string.tailscale_open_failed, Toast.LENGTH_LONG).show()
            return
        }
        handler.postDelayed({ awaitVpn(attempts - 1) }, VPN_WAIT_STEP_MS)
    }

    private fun load(url: String) {
        mainFrameFailed = false
        errorPanel.visibility = View.GONE
        webView.loadUrl(url)
    }

    private fun showError(message: CharSequence) {
        mainFrameFailed = true
        findViewById<TextView>(R.id.error_text).text = getString(R.string.load_failed_body, message)
        errorPanel.visibility = View.VISIBLE
    }

    private fun openOutside(uri: Uri) {
        if (uri.scheme != "https" && uri.scheme != "http") {
            Log.w(TAG, "Blocked a navigation to a ${uri.scheme} link.")
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (error: ActivityNotFoundException) {
            Log.w(TAG, "No app can open an outside link.", error)
            Toast.makeText(this, R.string.no_browser, Toast.LENGTH_SHORT).show()
        }
    }

    private inner class GatewayClient : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (GatewayUrl.originOf(request.url.toString()) == origin) return false
            if (request.isForMainFrame) openOutside(request.url)
            return true
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            Log.e(TAG, "Could not load the gateway: ${error.errorCode} ${error.description}")
            showError(error.description)
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            Log.e(TAG, "Refused the gateway's certificate: primary error ${error.primaryError}")
            showError(getString(R.string.load_failed_ssl))
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (!mainFrameFailed) errorPanel.visibility = View.GONE
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            Log.e(TAG, "The WebView renderer stopped (crashed: ${detail.didCrash()}); restarting.")
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
            webViewDestroyed = true
            recreate()
            return true
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::webView.isInitialized && !webViewDestroyed) webView.saveState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized && !webViewDestroyed) {
            webView.onResume()
            // Back from the Tailscale app with the VPN up: the page that could not load gets another try.
            if (mainFrameFailed && Tailscale.vpnActive(this)) load(webView.url ?: "$origin/")
        }
    }

    override fun onPause() {
        if (::webView.isInitialized && !webViewDestroyed) webView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        tailscaleDialog?.dismiss()
        updater?.close()
        if (::webView.isInitialized && !webViewDestroyed) webView.destroy()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "MoguriGateway"
        private const val EXTRA_START_URL = "dev.moguri.android.START_URL"
        private const val REQUEST_NOTIFICATIONS = 1
        private const val VPN_WAIT_ATTEMPTS = 10
        private const val VPN_WAIT_STEP_MS = 500L

        fun open(context: Context, startUrl: String): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_START_URL, startUrl)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
}
