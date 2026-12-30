package dev.moguri.android

import android.os.Handler
import android.os.Looper
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Opens Moguri on the paired Mac through Open on Mac, a helper that keeps running there when Moguri is closed.
 * It knows the phone by its Tailscale login, so it never gets a device token.
 */
class MacOpener(private val pollMs: Long = POLL_MS, private val send: (method: String, path: String) -> Answer) {
    data class Answer(val status: Int, val body: String)

    /** False when the computer has no helper, or its helper may not open Moguri for this phone. */
    fun available(): Boolean = try {
        val identity = send("GET", "identity")
        identity.status == 200 && text(identity, "app") == "open-on-mac" && send("GET", APP).status == 200
    } catch (_: IOException) {
        false
    }

    /** Returns null once Moguri runs on the Mac, or why it did not open. An empty reason means that none was given. */
    fun open(): String? = try {
        var answer = send("POST", "$APP/open")
        while (answer.status in 200..299 && text(answer, "state") == "starting") {
            Thread.sleep(pollMs)
            answer = send("GET", APP)
        }
        if (answer.status in 200..299 && text(answer, "state") == "running") null else text(answer, "error").orEmpty()
    } catch (_: IOException) {
        ""
    }

    /** Runs a [MacOpener] off the main thread for one screen, and answers on it until [close]. */
    class Background(origin: String) {
        private val opener = helperFor(origin)?.let { helper -> MacOpener { method, path -> request(helper, method, path) } }
        private val worker: ExecutorService = Executors.newSingleThreadExecutor()
        private val handler = Handler(Looper.getMainLooper())

        fun available(done: (Boolean) -> Unit) = run(done) { it.available() }

        fun open(done: (String?) -> Unit) = run(done) { it.open() }

        private fun <T> run(done: (T) -> Unit, ask: (MacOpener) -> T) {
            val opener = opener ?: return
            if (worker.isShutdown) return
            worker.execute {
                try {
                    val answer = ask(opener)
                    handler.post { if (!worker.isShutdown) done(answer) }
                } catch (_: InterruptedException) {
                    Log.i(TAG, "Stopped waiting for the Mac: the screen was closed.")
                }
            }
        }

        fun close() {
            worker.shutdownNow()
        }
    }

    companion object {
        private const val TAG = "MoguriOpenOnMac"
        private const val APP = "apps/moguri"
        private const val PORT = 8445
        private const val POLL_MS = 1_500L
        private const val TIMEOUT_SECONDS = 10L
        private const val MAX_BODY = 16L * 1024
        private val client by lazy { OkHttpClient.Builder().followRedirects(false).callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS).build() }

        /** Where the helper of the computer at [origin] would be, or null when that is not a Tailscale address. */
        fun helperFor(origin: String): String? {
            val host = GatewayUrl.originOf(origin)?.let { URI(it).host } ?: return null
            return if (host.endsWith(".ts.net")) "https://$host:$PORT" else null
        }

        private fun request(helper: String, method: String, path: String): Answer {
            val body = if (method == "POST") ByteArray(0).toRequestBody() else null
            val request = Request.Builder().url("$helper/api/v1/$path").header("X-Open-On-Mac", "1").method(method, body).build()
            try {
                return client.newCall(request).execute().use { Answer(it.code, it.peekBody(MAX_BODY).string()) }
            } catch (error: IOException) {
                Log.i(TAG, "The Mac's helper did not answer: ${error.javaClass.simpleName}")
                throw error
            }
        }

        /** A text field of the answer, or the message of its error. */
        private fun text(answer: Answer, key: String): String? = try {
            val body = JSONObject(answer.body)
            body.optJSONObject(key)?.optString("message") ?: body.optString(key).takeIf { it.isNotEmpty() }
        } catch (_: JSONException) {
            null
        }
    }
}
