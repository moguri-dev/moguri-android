package dev.moguri.android

import java.util.Locale

/** The rules of the file picker the page opens with an `<input type="file">`. Pure, so they are unit tested on the JVM. */
object FileChooser {
    private const val ANY_TYPE = "*/*"
    private val mimeType = Regex("""^[a-z0-9][a-z0-9!#$&^_.+-]*/(\*|[a-z0-9][a-z0-9!#$&^_.+-]*)$""")

    /** Only the page of the computer this screen was opened for gets a picker. [pageUrl] is what the main frame shows. */
    fun allowed(pageUrl: String?, origin: String): Boolean = pageUrl != null && GatewayUrl.originOf(pageUrl) == origin

    /**
     * The MIME types to ask the picker for, from the input's `accept` list. An entry can be a type, a file extension such as `.pdf`,
     * or, in some WebViews, the whole attribute in one piece. Without a usable entry the picker offers every file.
     */
    fun mimeTypes(accept: List<String>, typeOfExtension: (String) -> String?): List<String> =
        accept.flatMap { it.split(',') }
            .map { it.trim().lowercase(Locale.ROOT) }
            .mapNotNull { if (it.startsWith(".")) typeOfExtension(it.drop(1)) else it }
            .filter(mimeType::matches)
            .distinct()
            .ifEmpty { listOf(ANY_TYPE) }

    /**
     * What the page gets for one request, or null for nothing. Only `content:` addresses pass: those are what a picker grants. A picker
     * app that answered with a `file:` path could otherwise make the page upload this app's own stored pairings.
     */
    fun <T : Any> picked(ok: Boolean, candidates: List<T?>, multiple: Boolean, scheme: (T) -> String?): List<T>? {
        if (!ok) return null
        val granted = candidates.filterNotNull().filter { scheme(it).equals("content", ignoreCase = true) }.distinct()
        return (if (multiple) granted else granted.take(1)).ifEmpty { null }
    }
}

/**
 * The request the page waits on. A WebView blocks every later file input until the one before is answered, so each request is
 * answered exactly once: with the picked files, or with null when it is cancelled, replaced or the screen closes.
 */
class FileChooserRequests<T : Any> {
    private var pending: ((List<T>?) -> Unit)? = null

    val waiting: Boolean get() = pending != null

    fun begin(answer: (List<T>?) -> Unit) {
        finish(null)
        pending = answer
    }

    fun finish(result: List<T>?) {
        val answer = pending ?: return
        pending = null
        answer(result)
    }
}
