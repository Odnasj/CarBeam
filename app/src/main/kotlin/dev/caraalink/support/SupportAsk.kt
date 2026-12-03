package dev.caraalink.support

import android.content.Context
import java.net.URI
import java.util.Locale

/** PayPal donation configuration and reminder cadence. */
object SupportAsk {
    const val DEFAULT_PAYPAL_URL = "https://paypal.me/odnasj"
    const val INTERVAL_MS = 30L * 24 * 60 * 60 * 1000
    // Weekly on the car: drivers who never open the app only get asked there.
    const val CAR_PAGE_INTERVAL_MS = 7L * 24 * 60 * 60 * 1000

    val PAYPAL_GOLD: Int = 0xFFFFC439.toInt()

    /**
     * Normalizes user-entered PayPal handles or links into a safe HTTPS URL.
     * Accepts:
     * - `https://paypal.me/username` or `http://paypal.me/username`
     * - `https://www.paypal.com/paypalme/username`
     * - `paypal.me/username` or `@username` or `username`
     * Returns null when blank or invalid/non-PayPal.
     */
    fun normalizePaypalUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        if (trimmed.contains(' ')) return null

        val candidate = when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("http://", ignoreCase = true) -> "https://" + trimmed.substring(7)
            trimmed.startsWith("paypal.me/", ignoreCase = true) ||
                trimmed.startsWith("www.paypal.me/", ignoreCase = true) ||
                trimmed.startsWith("paypal.com/", ignoreCase = true) ||
                trimmed.startsWith("www.paypal.com/", ignoreCase = true) -> "https://$trimmed"
            trimmed.startsWith("@") -> {
                val handle = trimmed.removePrefix("@")
                if (!handle.matches(HANDLE_REGEX)) return null
                "https://paypal.me/$handle"
            }
            trimmed.matches(HANDLE_REGEX) -> "https://paypal.me/$trimmed"
            else -> return null
        }

        val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (host !in ALLOWED_PAYPAL_HOSTS) return null
        val path = uri.rawPath.orEmpty().trimEnd('/')
        if (path.isEmpty() || path == "/") return null
        return "https://$host$path"
    }

    fun effectivePaypalUrl(@Suppress("UNUSED_PARAMETER") context: Context): String = DEFAULT_PAYPAL_URL

    fun paypalDisplayLabel(url: String): String {
        val uri = runCatching { URI(url) }.getOrNull() ?: return url
        val host = uri.host?.removePrefix("www.") ?: return url
        val path = uri.rawPath.orEmpty().trimEnd('/')
        return "$host$path"
    }

    /** A clock moved backwards counts as due, so a wrong date can't silence the ask for months. */
    fun isDue(helped: Boolean, supported: Boolean, lastShownAt: Long, now: Long, interval: Long = INTERVAL_MS): Boolean =
        helped && !supported && (lastShownAt == 0L || now < lastShownAt || now - lastShownAt >= interval)

    private val ALLOWED_PAYPAL_HOSTS = setOf("paypal.me", "www.paypal.me", "paypal.com", "www.paypal.com")
    private val HANDLE_REGEX = Regex("^[a-zA-Z0-9._-]{2,64}$")
}
