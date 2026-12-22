package dev.moguri.android

import org.json.JSONException
import org.json.JSONObject

/**
 * What the gateway says about a session. [title] (the session's name) and [body] (the start of the response) come only while the
 * computer's preview setting is on; without them the app shows a fixed sentence.
 */
data class PhoneNotice(val id: String, val kind: Kind, val sessionId: String?, val title: String? = null, val body: String? = null) {
    enum class Kind(val wire: String) { NEEDS_INPUT("needs-input"), FINISHED("finished"), FAILED("failed"), STOPPED("stopped") }
}

/** One frame from `WS /phone/v1/notifications`. `seq` is the position to ask from after a reconnect. */
sealed interface PhoneFrame {
    /** Everything missed has been sent; what follows is live. */
    data class Ready(val seq: Long) : PhoneFrame
    data class Notice(val seq: Long, val notice: PhoneNotice) : PhoneFrame
    /** These were answered, read or overtaken elsewhere. */
    data class Dismiss(val seq: Long, val ids: List<String>) : PhoneFrame
    data object Unknown : PhoneFrame
}

/** The wire format of the gateway's notification socket. Pure, so it is unit tested on the JVM. */
object PhoneNotices {
    private const val MAX_ID_LENGTH = 128
    private const val MAX_TITLE_LENGTH = 200
    private const val MAX_BODY_LENGTH = 500

    /** `wss://host[:port]/phone/v1/notifications` for an `https://` gateway origin, or null for anything else. */
    fun socketUrl(origin: String): String? =
        GatewayUrl.originOf(origin)?.takeIf { it == origin }?.let { "wss://${it.removePrefix("https://")}/phone/v1/notifications" }

    fun authenticate(link: NotificationLink, after: Long): String = JSONObject()
        .put("type", "authenticate").put("protocolVersion", link.protocolVersion).put("token", link.token).put("after", after).put("profileId", link.profileId)
        .toString()

    fun parse(text: String): PhoneFrame {
        val frame = try {
            JSONObject(text)
        } catch (_: JSONException) {
            return PhoneFrame.Unknown
        }
        val seq = frame.optLong("seq", -1).takeIf { it >= 0 } ?: return PhoneFrame.Unknown
        return when (frame.optString("type")) {
            "ready" -> PhoneFrame.Ready(seq)
            "notification" -> frame.optJSONObject("notification")?.let(::notice)?.let { PhoneFrame.Notice(seq, it) } ?: PhoneFrame.Unknown
            "dismiss" -> frame.optJSONArray("ids")?.let { ids -> PhoneFrame.Dismiss(seq, (0 until ids.length()).map(ids::optString).filter(::validId)) } ?: PhoneFrame.Unknown
            else -> PhoneFrame.Unknown
        }
    }

    private fun notice(value: JSONObject): PhoneNotice? {
        val id = value.optString("id").takeIf(::validId) ?: return null
        val kind = PhoneNotice.Kind.entries.firstOrNull { it.wire == value.optString("kind") } ?: return null
        return PhoneNotice(id, kind, if (value.isNull("sessionId")) null else value.optString("sessionId").takeIf(::validId), line(value, "title", MAX_TITLE_LENGTH), line(value, "body", MAX_BODY_LENGTH))
    }

    private fun validId(id: String) = id.isNotEmpty() && id.length <= MAX_ID_LENGTH

    private fun line(value: JSONObject, key: String, limit: Int): String? =
        (value.opt(key) as? String)?.replace(Regex("[\\p{Cntrl}\\s]+"), " ")?.trim()?.take(limit)?.takeIf { it.isNotEmpty() }

    /** The Android tag of a notification. Two computers can use the same ID, so the computer is part of it. */
    fun tag(origin: String, id: String): String = "$origin#$id"

    /** The computer a notification's tag belongs to. An origin has no `#`, so a tag without one is the computer itself. */
    fun originOf(tag: String?): String? = tag?.substringBefore('#')

    /** Seconds to wait before reconnect [attempt] (1-based). A refused credential waits the longest: only the app can fix it. */
    fun retryDelaySeconds(attempt: Int, refused: Boolean): Long =
        if (refused) MAX_DELAY_SECONDS else minOf(MAX_DELAY_SECONDS, 2L shl minOf(attempt.coerceAtLeast(1) - 1, 8))

    const val MAX_DELAY_SECONDS = 300L

    /** The WebSocket close code the gateway uses when it refuses or revokes a device. */
    const val CLOSE_POLICY = 1008
}
