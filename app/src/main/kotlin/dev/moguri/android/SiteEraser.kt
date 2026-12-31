package dev.moguri.android

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.WebChromeClient
import android.webkit.WebStorage
import android.webkit.WebView

/**
 * Deletes what the WebView keeps for one computer: its device token, last chats, cache and service worker. An empty local page with that computer's
 * origin does it, so it works while the computer is off, and no other computer's data can be reached from it.
 */
@SuppressLint("SetJavaScriptEnabled")
class SiteEraser(context: Context, origin: String, private val done: (erased: Boolean) -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private var view: WebView? = WebView(context)

    init {
        view?.apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.blockNetworkLoads = true
            webChromeClient = object : WebChromeClient() {
                override fun onReceivedTitle(view: WebView, title: String?) {
                    if (title == ERASED || title == FAILED) finish(title == ERASED)
                }
            }
            loadDataWithBaseURL("$origin/", PAGE, "text/html", "utf-8", null)
        }
        WebStorage.getInstance().deleteOrigin(origin)
        handler.postDelayed({ finish(false) }, TIMEOUT_MS)
    }

    fun close() {
        handler.removeCallbacksAndMessages(null)
        view?.destroy()
        view = null
    }

    private fun finish(erased: Boolean) {
        if (view == null) return
        if (!erased) Log.e(TAG, "The stored pairing of a removed computer could not be deleted.")
        // Not from inside the WebView's own callback.
        handler.removeCallbacksAndMessages(null)
        handler.post {
            close()
            done(erased)
        }
    }

    private companion object {
        const val TAG = "MoguriGateway"
        const val TIMEOUT_MS = 5_000L
        const val ERASED = "moguri-erased"
        const val FAILED = "moguri-failed"
        const val PAGE = """<!doctype html><script>
            const databases = async () => (await indexedDB.databases()).map((entry) => entry.name);
            const gone = async () => !localStorage.length && !(await databases()).length;
            const report = async () => { document.title = await gone().catch(() => false) ? "$ERASED" : "$FAILED"; };
            (async () => {
            localStorage.clear(); sessionStorage.clear();
            for (const name of await databases()) await new Promise((resolve) => {
                const removal = indexedDB.deleteDatabase(name);
                removal.onsuccess = removal.onerror = removal.onblocked = resolve;
            });
            if (window.caches) for (const key of await caches.keys()) await caches.delete(key);
            if (navigator.serviceWorker) for (const entry of await navigator.serviceWorker.getRegistrations()) await entry.unregister();
        })().then(report, report);</script>"""
    }
}
