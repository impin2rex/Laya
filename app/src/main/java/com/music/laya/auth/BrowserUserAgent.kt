package com.music.laya.auth

private val WEBVIEW_VERSION_TOKEN = Regex("""Version/\d+(\.\d+)*\s*""")

/**
 * Used only if the platform hands us a user agent we don't recognise, so that a
 * blank login page can never be the outcome of the string being unparseable.
 */
private const val FALLBACK_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; SM-S921U; Build/UP1A.231005.007) " +
        "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/129.0.0.0 Mobile Safari/537.36"

/**
 * Strips the two tokens that mark a user agent as coming from a WebView.
 *
 * Some sites read the `; wv` and `Version/4.0` pair as "Android Browser 4.0" —
 * something long unsupported — and serve a shell that never renders the login
 * form, leaving the screen blank.
 *
 * Editing the platform string rather than substituting a constant keeps the
 * real device and the real Chrome version in there, so this doesn't rot into
 * claiming to be a two-year-old browser the next time a site raises the floor.
 */
internal fun browserUserAgent(platformUserAgent: String?): String {
    val stripped = platformUserAgent
        ?.replace("; wv", "")
        ?.replace(WEBVIEW_VERSION_TOKEN, "")
        ?.replace("  ", " ")
        ?.trim()
    return stripped?.takeIf { it.contains("Chrome/") } ?: FALLBACK_USER_AGENT
}
