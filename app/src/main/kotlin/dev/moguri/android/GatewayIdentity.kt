package dev.moguri.android

import android.os.Handler
import android.os.Looper
import android.util.Log
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Asks an address whether Moguri's phone gateway answers there, before any of its pages load. An address outlives the app behind it:
 * Tailscale Serve keeps forwarding to a local port that another app may use once Moguri is closed or removed.
 */
class GatewayIdentity {
    enum class Verdict {
        MOGURI,

        /** Tailscale Serve answered, but nothing listens behind it. */
        NOT_RUNNING,
        OTHER_APP,

        /** Nothing answered, so nothing foreign can load either. The client's own offline screen explains it. */
        UNREACHABLE,
    }

    private val handler = Handler(Looper.getMainLooper())
    private val client by lazy {
        OkHttpClient.Builder().followRedirects(false).callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS).build()
    }
    private var call: Call? = null

    /** Calls [done] on the main thread, unless [cancel] or a newer check comes first. */
    fun check(origin: String, done: (Verdict) -> Unit) {
        cancel()
        val mine = client.newCall(Request.Builder().url("$origin$PATH").build())
        call = mine
        fun finish(verdict: Verdict) = handler.post {
            if (call === mine) {
                call = null
                done(verdict)
            }
        }
        mine.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!call.isCanceled()) Log.w(TAG, "The identity check got no answer: ${e.javaClass.simpleName}")
                finish(Verdict.UNREACHABLE)
            }

            override fun onResponse(call: Call, response: Response) {
                val verdict = try {
                    response.use { verdict(it.code, it.peekBody(MAX_BODY).string()) }
                } catch (error: IOException) {
                    Log.w(TAG, "The identity answer broke off: ${error.javaClass.simpleName}")
                    Verdict.UNREACHABLE
                }
                if (verdict != Verdict.MOGURI) Log.w(TAG, "Not Moguri's gateway: $verdict (HTTP ${response.code})")
                finish(verdict)
            }
        })
    }

    fun cancel() {
        call?.cancel()
        call = null
    }

    companion object {
        private const val TAG = "MoguriIdentity"
        private const val PATH = "/phone/v1/identity"
        private const val TIMEOUT_SECONDS = 10L
        private const val MAX_BODY = 4096L
        private val NO_BACKEND = 502..504

        /** What the gateway answers a request without a device token, by its contract. No other app uses these codes. */
        private val GATEWAY_CODES = setOf("identity_not_allowed", "device_unknown", "origin_denied")

        fun verdict(status: Int, body: String): Verdict {
            if (status in NO_BACKEND) return Verdict.NOT_RUNNING
            val answer = try {
                JSONObject(body)
            } catch (_: JSONException) {
                return Verdict.OTHER_APP
            }
            val named = status == 200 && answer.optString("app") == "moguri"
            val refused = answer.optJSONObject("error")?.optString("code") in GATEWAY_CODES
            return if (named || refused) Verdict.MOGURI else Verdict.OTHER_APP
        }
    }
}
