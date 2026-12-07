package app.iqamahub

import java.net.URI

/** Decides what the app does with a link: keep it inside the app, hand it to another app, or drop it. */
object UrlPolicy {
    const val HOME = "https://iqamahub.app/"
    private const val HOST = "iqamahub.app"

    enum class Decision { INTERNAL, EXTERNAL, BLOCKED }

    fun decide(url: String?): Decision {
        if (url.isNullOrBlank()) return Decision.BLOCKED
        val uri = try { URI(url.trim()) } catch (e: Exception) { return Decision.BLOCKED }
        val scheme = uri.scheme?.lowercase() ?: return Decision.BLOCKED
        return when (scheme) {
            "https" -> if (isAppHost(uri)) Decision.INTERNAL else Decision.EXTERNAL
            "mailto", "tel" -> Decision.EXTERNAL
            else -> Decision.BLOCKED // http, javascript:, file:, intent:, data: and the rest never load here
        }
    }

    /** True only for iqamahub.app itself, on the default port and with no user-info trick (https://iqamahub.app@evil.com). */
    fun isAppHost(uri: URI): Boolean =
        uri.host?.lowercase() == HOST && uri.userInfo == null && (uri.port == -1 || uri.port == 443)

    /** Geolocation and similar permissions are offered to the app's own origin only. */
    fun isAppOrigin(origin: String?): Boolean = decide(origin) == Decision.INTERNAL
}
