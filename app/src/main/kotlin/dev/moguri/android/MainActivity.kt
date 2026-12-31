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
import android.webkit.MimeTypeMap
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import java.lang.ref.WeakReference

/**
 * Shows the Moguri mobile client exactly as the computer's phone gateway serves it. Loading it from the gateway, not
 * bundling it, keeps the client on the same protocol version as the desktop and passes the gateway's same-origin check.
 */
class MainActivity : ComponentActivity() {
    private lateinit var computers: ComputerStore

    /** The one computer this screen shows. Switching opens a new screen, so a page and its bridge never change computers. */
    private lateinit var origin: String
    private lateinit var webView: WebView
    private lateinit var errorPanel: View
    private var pageName: String? = null
    private var mainFrameFailed = false
    private var webViewDestroyed = false
    private var tailscaleDialog: AlertDialog? = null
    private var deliveryDialog: AlertDialog? = null
    private val updatePrompt = UpdatePrompt(this)
    private val identity = GatewayIdentity()
    private lateinit var openOnMac: Button
    private var mac: MacOpener.Background? = null

    /** The address still to be shown, kept with its fragment while the computer does not answer as Moguri. */
    private var wantedUrl: String? = null
    private val handler = Handler(Looper.getMainLooper())
    private val fileRequests = FileChooserRequests<Uri>()
    private var fileRequestMultiple = false
    private val filePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult(), ::filesPicked)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        computers = ComputerStore(this)
        val startUrl = startUrlFor(intent)
        val computer = computers.current()
        if (computer == null || startUrl == null) {
            finish()
            return
        }
        origin = computer.origin
        open = WeakReference(this)

        setContentView(R.layout.activity_main)
        findViewById<View>(R.id.root).padForSystemBars()
        webView = findViewById(R.id.web_view)
        errorPanel = findViewById(R.id.error_panel)
        findViewById<View>(R.id.retry).setOnClickListener { load(currentUrl()) }
        findViewById<View>(R.id.change_gateway).setOnClickListener {
            startActivity(Intent(this, ComputersActivity::class.java))
        }
        mac = MacOpener.Background(origin)
        openOnMac = findViewById(R.id.open_on_mac)
        openOnMac.setOnClickListener { openMoguriOnMac() }
        configureWebView()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        })

        val saved = savedInstanceState?.takeIf { it.getString(STATE_ORIGIN) == origin }
        if (saved == null) load(startUrl) else whenMoguri(startUrl) { if (webView.restoreState(saved) == null) webView.loadUrl(startUrl) }
        if (savedInstanceState == null) offerTailscale()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val startUrl = startUrlFor(intent) ?: return
        if (GatewayUrl.originOf(startUrl) == origin) return load(startUrl)
        startActivity(open(this, startUrl))
        finish()
    }

    /**
     * Where to start, or null after handing off to setup. A notification or link for one of the person's computers switches to it. An
     * address the app does not know yet is never opened silently: the person confirms it in [SetupActivity] first.
     */
    private fun startUrlFor(intent: Intent): String? {
        val requested = intent.getStringExtra(EXTRA_START_URL) ?: intent.dataString.takeIf { intent.action == Intent.ACTION_VIEW }
        if (requested != null) {
            val parsed = GatewayUrl.parse(requested)
            if (parsed is GatewayInput.Valid && computers.find(parsed.origin) != null) {
                computers.select(parsed.origin)
                return parsed.startUrl
            }
            startActivity(SetupActivity.confirmLink(this, requested))
            return null
        }
        val current = computers.current()
        if (current == null) {
            startActivity(Intent(this, SetupActivity::class.java))
            return null
        }
        return "${current.origin}/"
    }

    // The client is a JavaScript app, only ever loaded from the paired gateway origin; the bridge hands back only this computer's own name.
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
            // The web client reads this token: docs/web-client-contract.md.
            userAgentString = AppInfo.userAgent(userAgentString, BuildConfig.VERSION_NAME)
        }
        webView.webViewClient = GatewayClient()
        webView.webChromeClient = GatewayChrome()
        // Reachable only from the paired gateway's own pages: every other origin is refused before it loads.
        val bridge = NotificationBridge(origin, NotificationStore(this), computers, AppInfo.of(this), ::notificationsChanged, ::openComputers, ::openAbout)
        webView.addJavascriptInterface(bridge, NotificationBridge.NAME)
    }

    /** Called on a WebView thread when the page's computer name is tapped. */
    private fun openComputers() = runOnUiThread { startActivity(Intent(this, ComputersActivity::class.java)) }

    /** Called on a WebView thread when the page asks for the app's own About screen. */
    private fun openAbout() = runOnUiThread { startActivity(Intent(this, AboutActivity::class.java)) }

    /** Called on a WebView thread when the page's notification switch changes, and each time a page with the switch on loads. */
    private fun notificationsChanged(enabled: Boolean, turnedOn: Boolean) {
        runOnUiThread {
            notificationSync.sync()
            if (isFinishing || isDestroyed) return@runOnUiThread
            if (enabled) requestNotifications(REQUEST_NOTIFICATIONS)
            // The page's switch cannot say how late a notification can be once the app is closed, so the app does.
            if (turnedOn) {
                deliveryDialog?.dismiss()
                deliveryDialog = AlertDialog.Builder(this).setTitle(R.string.notify_delivery_title).setMessage(R.string.notify_delivery_body).setPositiveButton(android.R.string.ok, null).show()
            }
        }
    }

    /** Update notifications need the permission too, so it is asked once when a computer first opens. */
    private fun askForUpdateNotices() {
        if (appUpdater.shouldAskForNotices()) requestNotifications(REQUEST_UPDATE_NOTICES)
    }

    private fun requestNotifications(request: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), request)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // Android answers with nothing when another request is still open.
        if (requestCode == REQUEST_NOTIFICATIONS && grantResults.firstOrNull() == PackageManager.PERMISSION_DENIED) {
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
            load(currentUrl())
            return
        }
        if (attempts <= 0) {
            if (!Tailscale.openApp(this)) Toast.makeText(this, R.string.tailscale_open_failed, Toast.LENGTH_LONG).show()
            return
        }
        handler.postDelayed({ awaitVpn(attempts - 1) }, VPN_WAIT_STEP_MS)
    }

    private fun currentUrl(): String = wantedUrl ?: webView.url ?: "$origin/"

    private fun load(url: String) {
        // The check of a new load replaces the one that waits for the Mac.
        setOpeningOnMac(false)
        whenMoguri(url) { webView.loadUrl(url) }
    }

    /** Runs [show] only when no other app answers at the computer's address. */
    private fun whenMoguri(url: String, show: () -> Unit) {
        wantedUrl = url
        identity.check(origin) { verdict ->
            when (verdict) {
                GatewayIdentity.Verdict.OTHER_APP -> showError(getString(R.string.load_failed_other_app))
                GatewayIdentity.Verdict.NOT_RUNNING -> showError(getString(R.string.load_failed_not_running))
                GatewayIdentity.Verdict.MOGURI, GatewayIdentity.Verdict.UNREACHABLE -> {
                    mainFrameFailed = false
                    errorPanel.visibility = View.GONE
                    show()
                }
            }
        }
    }

    private fun showError(message: CharSequence) {
        mainFrameFailed = true
        findViewById<TextView>(R.id.error_title).text = getString(R.string.load_failed_title, computers.find(origin)?.name ?: getString(R.string.app_name))
        findViewById<TextView>(R.id.error_text).text = getString(R.string.load_failed_body, message)
        errorPanel.visibility = View.VISIBLE
        // Only a computer with the helper shows the button.
        if (openOnMac.visibility != View.VISIBLE) mac?.available { if (it) openOnMac.visibility = View.VISIBLE }
    }

    private fun openMoguriOnMac() {
        setOpeningOnMac(true)
        mac?.open { problem ->
            if (problem == null) return@open awaitGateway(GATEWAY_WAIT_ATTEMPTS)
            setOpeningOnMac(false)
            Toast.makeText(this, problem.ifEmpty { getString(R.string.open_on_mac_failed) }, Toast.LENGTH_LONG).show()
        }
    }

    /** Moguri's window opens before its phone gateway answers, so the page waits for the gateway. */
    private fun awaitGateway(attempts: Int) {
        identity.check(origin) { verdict ->
            if (verdict != GatewayIdentity.Verdict.MOGURI && attempts > 0) {
                handler.postDelayed({ awaitGateway(attempts - 1) }, GATEWAY_WAIT_STEP_MS)
                return@check
            }
            setOpeningOnMac(false)
            if (verdict == GatewayIdentity.Verdict.MOGURI) load(currentUrl()) else Toast.makeText(this, R.string.open_on_mac_no_gateway, Toast.LENGTH_LONG).show()
        }
    }

    private fun setOpeningOnMac(opening: Boolean) {
        openOnMac.isEnabled = !opening
        openOnMac.setText(if (opening) R.string.open_on_mac_opening else R.string.open_on_mac)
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

    /**
     * Opens the phone's own picker for a file input of the page. The picker needs no permission: it hands over only what the person
     * picks. Returns false when it could not open.
     */
    private fun pickFiles(params: WebChromeClient.FileChooserParams): Boolean {
        val intent = params.createIntent()
        // Older WebViews leave out `multiple` and all but the first accepted type, or pass a file extension on as a type.
        if (intent.action == Intent.ACTION_GET_CONTENT) {
            val types = FileChooser.mimeTypes(params.acceptTypes.orEmpty().toList(), MimeTypeMap.getSingleton()::getMimeTypeFromExtension)
            intent.type = types.singleOrNull() ?: "*/*"
            if (types.size > 1) intent.putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
            if (fileRequestMultiple) intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        return try {
            filePicker.launch(intent)
            true
        } catch (error: ActivityNotFoundException) {
            Log.w(TAG, "No app can pick a file.", error)
            Toast.makeText(this, R.string.no_file_picker, Toast.LENGTH_LONG).show()
            false
        }
    }

    private fun filesPicked(result: ActivityResult) {
        val data = result.data
        val clip = data?.clipData
        val several = if (clip == null) emptyList() else (0 until clip.itemCount).map { clip.getItemAt(it).uri }
        // Several files come as clip data, one as the intent's own address; anything else is left to the WebView's own reading.
        val candidates = (several + data?.data).filterNotNull().ifEmpty { WebChromeClient.FileChooserParams.parseResult(result.resultCode, data).orEmpty().toList() }
        fileRequests.finish(FileChooser.picked(result.resultCode == RESULT_OK, candidates, fileRequestMultiple, Uri::getScheme))
    }

    private inner class GatewayChrome : WebChromeClient() {
        override fun onShowFileChooser(view: WebView, filePathCallback: ValueCallback<Array<Uri>>, fileChooserParams: FileChooserParams): Boolean {
            // Answers a request that is still waiting first: the page can hold only one.
            fileRequests.begin { uris -> filePathCallback.onReceiveValue(uris?.toTypedArray()) }
            fileRequestMultiple = fileChooserParams.mode == FileChooserParams.MODE_OPEN_MULTIPLE
            if (!FileChooser.allowed(view.url, origin)) {
                Log.w(TAG, "Refused a file picker for a page that is not the gateway's.")
                fileRequests.finish(null)
            } else if (!pickFiles(fileChooserParams)) {
                fileRequests.finish(null)
            }
            return true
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
            if (mainFrameFailed) return
            wantedUrl = null
            errorPanel.visibility = View.GONE
            askForUpdateNotices()
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            Log.e(TAG, "The WebView renderer stopped (crashed: ${detail.didCrash()}); restarting.")
            fileRequests.finish(null)
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
            webViewDestroyed = true
            identity.cancel()
            recreate()
            return true
        }
    }

    private fun closePage() {
        if (webViewDestroyed) return
        identity.cancel()
        fileRequests.finish(null)
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.destroy()
        webViewDestroyed = true
        finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::webView.isInitialized && !webViewDestroyed) {
            outState.putString(STATE_ORIGIN, origin)
            webView.saveState(outState)
        }
    }

    override fun onStart() {
        super.onStart()
        updatePrompt.start()
    }

    override fun onStop() {
        updatePrompt.stop()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized && !webViewDestroyed) {
            webView.onResume()
            // The page shows the name, so one that was changed in the list needs a fresh page.
            val name = computers.find(origin)?.name
            if (pageName != null && name != pageName) whenMoguri(currentUrl()) { webView.reload() }
            pageName = name
            // Back from the Tailscale app with the VPN up: the page that could not load gets another try.
            if (mainFrameFailed && Tailscale.vpnActive(this)) load(currentUrl())
        }
    }

    override fun onPause() {
        if (::webView.isInitialized && !webViewDestroyed) webView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        identity.cancel()
        tailscaleDialog?.dismiss()
        deliveryDialog?.dismiss()
        updatePrompt.close()
        mac?.close()
        // The page must not be left waiting for a picker whose answer has nowhere to go.
        fileRequests.finish(null)
        if (::webView.isInitialized && !webViewDestroyed) webView.destroy()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "MoguriGateway"
        private const val EXTRA_START_URL = "dev.moguri.android.START_URL"
        private const val STATE_ORIGIN = "dev.moguri.android.ORIGIN"
        private const val REQUEST_NOTIFICATIONS = 1
        private const val REQUEST_UPDATE_NOTICES = 2
        private const val VPN_WAIT_ATTEMPTS = 10
        private const val VPN_WAIT_STEP_MS = 500L
        private const val GATEWAY_WAIT_ATTEMPTS = 15
        private const val GATEWAY_WAIT_STEP_MS = 2_000L

        private var open = WeakReference<MainActivity>(null)

        /** Closes the screen of a computer that is being removed. */
        fun close(origin: String) {
            open.get()?.takeIf { it.origin == origin }?.closePage()
        }

        fun open(context: Context, startUrl: String): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_START_URL, startUrl)
                // Only so that two notifications never share one pending intent.
                .setData(Uri.parse(startUrl))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
}
