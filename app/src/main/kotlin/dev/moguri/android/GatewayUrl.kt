package dev.moguri.android

import java.net.URI
import java.net.URISyntaxException
import java.net.URLEncoder
import java.util.Locale

/** What the person typed or a link carried, checked as the address of a Moguri phone gateway behind Tailscale Serve. */
sealed interface GatewayInput {
    /** [origin] is `https://host[:port]`; [startUrl] is the client root, keeping a `#pair=CODE` or `#session=ID` fragment. */
    data class Valid(val origin: String, val startUrl: String) : GatewayInput

    data class Invalid(val reason: Reason) : GatewayInput

    enum class Reason { EMPTY, MALFORMED, NOT_HTTPS, NO_HOST, CREDENTIALS }
}

object GatewayUrl {
    private const val HTTPS_DEFAULT_PORT = 443
    private val explicitScheme = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")

    fun parse(input: String): GatewayInput {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return GatewayInput.Invalid(GatewayInput.Reason.EMPTY)
        val withScheme = if (explicitScheme.containsMatchIn(trimmed)) trimmed else "https://$trimmed"
        val uri = try {
            URI(withScheme)
        } catch (_: URISyntaxException) {
            return GatewayInput.Invalid(GatewayInput.Reason.MALFORMED)
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return GatewayInput.Invalid(GatewayInput.Reason.NOT_HTTPS)
        if (uri.rawUserInfo != null) return GatewayInput.Invalid(GatewayInput.Reason.CREDENTIALS)
        // java.net.URI leaves host null for unparsable authorities (spaces, bad ports): tell those apart from a missing one.
        if (uri.host == null) {
            val reason = if (uri.rawAuthority.isNullOrEmpty()) GatewayInput.Reason.NO_HOST else GatewayInput.Reason.MALFORMED
            return GatewayInput.Invalid(reason)
        }
        val origin = originOf(uri) ?: return GatewayInput.Invalid(GatewayInput.Reason.MALFORMED)
        // The client reads only these two fragments: a pairing code, and the session a notification names.
        val fragment = uri.rawFragment?.takeIf { it.startsWith("pair=") || it.startsWith("session=") }?.let { "#$it" } ?: ""
        return GatewayInput.Valid(origin, "$origin/$fragment")
    }

    /** The address and pairing code in a QR code from Moguri's pairing screen, or null for any other code. */
    fun scanned(text: String): GatewayInput.Valid? {
        val parsed = parse(text) as? GatewayInput.Valid ?: return null
        val code = parsed.startUrl.substringAfter("#pair=", "")
        return parsed.takeIf { explicitScheme.containsMatchIn(text.trim()) && code.isNotEmpty() && tailnetHost(parsed.origin) != null }
    }

    /** The host of [origin] when it is a Tailscale address. */
    fun tailnetHost(origin: String): String? = originOf(origin)?.let { URI(it).host }?.takeIf { it.endsWith(".ts.net") }

    /** The client URL that opens one session, as a tapped notification does. */
    fun sessionUrl(origin: String, sessionId: String): String = "$origin/#session=${URLEncoder.encode(sessionId, "UTF-8").replace("+", "%20")}"

    /** The normalized https origin of [url], or null when it is not an https URL with a host. */
    fun originOf(url: String): String? = try {
        originOf(URI(url))
    } catch (_: URISyntaxException) {
        null
    }

    private fun originOf(uri: URI): String? {
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        val host = uri.host?.lowercase(Locale.ROOT)?.trimEnd('.')?.takeIf { it.isNotEmpty() } ?: return null
        val port = uri.port.takeIf { it != -1 && it != HTTPS_DEFAULT_PORT }
        if (port != null && port !in 1..65_535) return null
        return if (port == null) "https://$host" else "https://$host:$port"
    }
}
