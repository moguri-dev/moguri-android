package dev.moguri.android

import org.json.JSONException
import org.json.JSONObject

/** What the gateway says about a session: never a title, prompt, path or output. */
data class PhoneNotice(val id: String, val kind: Kind, val sessionId: String?) {
    enum class Kind(val wire: String) { NEEDS_INPUT("needs-input"), FINISHED("finished"), FAILED("failed") }
}

/** One frame from `WS /phone/v1/notifications`. */
sealed interface PhoneFrame {
    data object Ready : PhoneFrame
    data class Notice(val notice: PhoneNotice) : PhoneFrame
    data object Unknown : PhoneFrame
}

/** The wire format of the gateway's metadata-only notification socket. Pure, so it is unit tested on the JVM. */
object PhoneNotices {
    private const val MAX_ID_LENGTH = 128

    /** `wss://host[:port]/phone/v1/notifications` for an `https://` gateway origin, or null for anything else. */
    fun socketUrl(origin: String): String? =
        GatewayUrl.originOf(origin)?.takeIf { it == origin }?.let { "wss://${it.removePrefix("https://")}/phone/v1/notifications" }

    fun authenticate(token: String, profileId: String, protocolVersion: Int): String = JSONObject()
        .put("type", "authenticate").put("protocolVersion", protocolVersion).put("token", token).put("after", 0).put("profileId", profileId)
        .toString()

    fun parse(text: String): PhoneFrame {
        val frame = try {
            JSONObject(text)
        } catch (_: JSONException) {
            return PhoneFrame.Unknown
        }
        return when (frame.optString("type")) {
            "ready" -> PhoneFrame.Ready
            "notification" -> frame.optJSONObject("notification")?.let(::notice)?.let(PhoneFrame::Notice) ?: PhoneFrame.Unknown
            else -> PhoneFrame.Unknown
        }
    }

    private fun notice(value: JSONObject): PhoneNotice? {
        val id = value.optString("id").takeIf { it.isNotEmpty() && it.length <= MAX_ID_LENGTH } ?: return null
        val kind = PhoneNotice.Kind.entries.firstOrNull { it.wire == value.optString("kind") } ?: return null
        val sessionId = if (value.isNull("sessionId")) null else value.optString("sessionId").takeIf { it.isNotEmpty() && it.length <= MAX_ID_LENGTH }
        return PhoneNotice(id, kind, sessionId)
    }

    /** Seconds to wait before reconnect [attempt] (1-based). A refused credential waits the longest: only the app can fix it. */
    fun retryDelaySeconds(attempt: Int, refused: Boolean): Long =
        if (refused) MAX_DELAY_SECONDS else minOf(MAX_DELAY_SECONDS, 2L shl minOf(attempt.coerceAtLeast(1) - 1, 8))

    const val MAX_DELAY_SECONDS = 300L

    /** The WebSocket close code the gateway uses when it refuses or revokes a device. */
    const val CLOSE_POLICY = 1008
}
