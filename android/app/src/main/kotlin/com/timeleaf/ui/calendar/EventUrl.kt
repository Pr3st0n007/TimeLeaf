package com.timeleaf.ui.calendar

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI
import java.util.Locale

internal const val EVENT_URL_ERROR = "Enter a valid website URL or supported link (https, http, ftp, ftps, mailto, tel, geo)."

/** Editor convenience only; the shared API schema remains the authoritative contract.
 * Keep explicit safe schemes intact and never reinterpret an unknown/malformed scheme as a website.
 */
internal fun normalizeEventUrl(input: String): String? {
    val value = input.trim()
    if (value.isEmpty()) return null
    require(value.none { it.isWhitespace() || it.isISOControl() || it == '\\' }) { EVENT_URL_ERROR }

    // A dotted website with a port is not a URI scheme (example.com:8443/path).
    val hostWithPort = Regex("^[^/:?#]+\\.[^/:?#]+:[0-9]+(?:[/?#].*)?$").matches(value)
    val explicitScheme = Regex("^[A-Za-z][A-Za-z0-9+.-]*:").containsMatchIn(value) && !hostWithPort
    val candidate = if (explicitScheme) value else "https://$value"
    val uri = try {
        URI(candidate)
    } catch (_: Exception) {
        throw IllegalArgumentException(EVENT_URL_ERROR)
    }
    val scheme = uri.scheme?.lowercase(Locale.ROOT)
    when (scheme) {
        "http", "https" -> {
            require(!uri.rawAuthority.isNullOrEmpty() && uri.rawUserInfo == null) { EVENT_URL_ERROR }
            val parsed = candidate.toHttpUrlOrNull()
            require(parsed != null) { EVENT_URL_ERROR }
            if (!explicitScheme) {
                val host = parsed.host.removeSuffix(".")
                val domainLabel = Regex("[a-zA-Z0-9](?:[a-zA-Z0-9-]*[a-zA-Z0-9])?")
                require(host == "localhost" || host.contains(':') ||
                    (host.contains('.') && host.split('.').all { domainLabel.matches(it) })) { EVENT_URL_ERROR }
            }
        }
        "ftp", "ftps" -> require(!uri.host.isNullOrEmpty() && uri.rawUserInfo == null &&
            (uri.port == -1 || uri.port in 1..65535)) { EVENT_URL_ERROR }
        "mailto", "tel", "geo" -> require(uri.isOpaque && !uri.rawSchemeSpecificPart.isNullOrBlank()) { EVENT_URL_ERROR }
        else -> throw IllegalArgumentException(EVENT_URL_ERROR)
    }
    return candidate
}
