package com.music.laya.auth

import android.annotation.SuppressLint
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri

private const val LOGIN_URL =
    "https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F"

private val SPOTIFY_COOKIE_URLS = listOf(
    "https://open.spotify.com",
    "https://accounts.spotify.com",
    "https://www.spotify.com",
    "https://spotify.com",
)

private val LOGIN_HOST_SUFFIXES = listOf(
    "spotify.com", "scdn.co", "google.com", "gstatic.com", "facebook.com", "apple.com",
)

/**
 * WebView arrow keys only scroll; they never move between a page's fields and buttons. This moves focus to the
 * nearest control in the pressed direction and rings it, so a TV remote can work the sign-in pages. Enter (the
 * remote's centre key) then presses the button or opens the keyboard on the field, as the browser already does.
 */
private const val DPAD_NAV_JS = """
(function(){
  if (window.__dpadNav) return; window.__dpadNav = true;
  var st = document.createElement('style');
  st.textContent = ':focus{outline:3px solid #1ed760 !important;outline-offset:2px !important}';
  (document.head || document.documentElement).appendChild(st);
  var SEL = 'a[href],button,input:not([type=hidden]),select,textarea,[role=button],[role=link],[role=checkbox],[tabindex]:not([tabindex="-1"])';
  function shown(e){ var r = e.getBoundingClientRect(); return r.width > 0 && r.height > 0 && !e.disabled && getComputedStyle(e).visibility != 'hidden'; }
  document.addEventListener('keydown', function(ev){
    var d = {ArrowUp:[0,-1], ArrowDown:[0,1], ArrowLeft:[-1,0], ArrowRight:[1,0]}[ev.key];
    if (!d) return;
    var cur = document.activeElement;
    var typing = cur && (cur.tagName == 'TEXTAREA' || (cur.tagName == 'INPUT' && !/^(button|submit|checkbox|radio)$/.test(cur.type)));
    if (typing && d[0] != 0 && cur.value) return;
    var all = Array.prototype.filter.call(document.querySelectorAll(SEL), shown);
    if (!all.length) return;
    var best = null, bestScore = 1e9;
    if (!cur || cur == document.body || all.indexOf(cur) < 0) { best = all[0]; }
    else {
      var a = cur.getBoundingClientRect(), ax = a.left + a.width/2, ay = a.top + a.height/2;
      all.forEach(function(e){
        if (e == cur) return;
        var b = e.getBoundingClientRect(), bx = b.left + b.width/2, by = b.top + b.height/2;
        var along = (bx-ax)*d[0] + (by-ay)*d[1];
        if (along <= 1) return;
        var across = Math.abs((bx-ax)*d[1]) + Math.abs((by-ay)*d[0]);
        var score = along + across*3;
        if (score < bestScore) { bestScore = score; best = e; }
      });
    }
    if (!best) return;
    ev.preventDefault();
    best.focus({preventScroll:true});
    best.scrollIntoView({block:'center', behavior:'smooth'});
  }, true);
})();
"""

private fun hostMatches(uri: Uri?, suffixes: List<String>): Boolean {
    if (uri?.scheme != "https") return false
    val host = uri.host?.lowercase() ?: return false
    return suffixes.any { host == it || host.endsWith(".$it") }
}

private fun isLoginHost(uri: Uri?) = hostMatches(uri, LOGIN_HOST_SUFFIXES)

/**
 * Signs the login WebView out of Spotify. Disconnecting only forgot the
 * stored cookie, and the WebView's own jar would have signed the next
 * "Sign in" straight back in. Only Spotify's cookies go — the same jar holds
 * the YouTube Music sign-in.
 */
fun clearSpotifyWebSession() {
    val cookies = CookieManager.getInstance()
    for (url in SPOTIFY_COOKIE_URLS) {
        val names = cookies.getCookie(url)?.split(";")
            ?.map { it.substringBefore("=").trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        for (name in names) {
            val expired = "$name=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/"
            cookies.setCookie(url, expired)
            cookies.setCookie(url, "$expired; Domain=.spotify.com")
        }
    }
    cookies.flush()
}

/**
 * In-app Spotify sign-in. Lets the real accounts.spotify.com page handle the
 * login, then hands the `sp_dc` cookie to [onConnected] once the page lands on
 * open.spotify.com.
 *
 * Must be hosted as a root overlay, never inside the
 * page content: that subtree is the `hazeSource` and the glass backdrop, both of
 * which record it into a layer and draw it a second time. A WebView drawn twice
 * flickers, drops parts of the page, and on some devices takes the app down in
 * Chromium's draw functor.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SpotifyLoginScreen(
    onConnected: (String) -> Unit,
    modifier: Modifier = Modifier,
    // A TV remote has no touch: the page must take focus itself, or the D-pad never reaches it.
    focusPageOnLoad: Boolean = false,
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }

    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                // MATCH_PARENT, not the WRAP_CONTENT Compose hands a bare view:
                // WRAP_CONTENT makes Chromium force a zero layout viewport,
                // which collapses any page sized off `height: 100%`, and
                // Spotify's is.
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                // The device's own mobile Chrome, minus the WebView markers. A
                // desktop user agent served the desktop layout scaled into a
                // phone, where part of the page fell off screen.
                settings.userAgentString = browserUserAgent(settings.userAgentString)
                setBackgroundColor(0xFF121212.toInt())
                isFocusable = true
                isFocusableInTouchMode = true
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                var sent = false
                webViewClient = object : WebViewClient() {
                    // Spotify's own pages and the identity providers its sign-in
                    // hands off to; anything else is not part of logging in.
                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest,
                    ): Boolean = !isLoginHost(request.url)

                    override fun onPageFinished(view: WebView, url: String?) {
                        canGoBack = view.canGoBack()
                        if (focusPageOnLoad && !sent) {
                            view.requestFocus()
                            view.evaluateJavascript(DPAD_NAV_JS, null)
                        }
                        if (sent || url?.startsWith("https://open.spotify.com") != true) return
                        val raw = CookieManager.getInstance().getCookie("https://open.spotify.com") ?: return
                        val token = raw.split(";")
                            .map { it.trim() }
                            .firstOrNull { it.startsWith("sp_dc=") }
                            ?.substringAfter("=")
                            ?.takeIf { it.isNotBlank() }
                            ?: return
                        sent = true
                        // Hide before handing over, so the web player this
                        // landed on doesn't flash up as the overlay tears down.
                        view.visibility = View.GONE
                        onConnected(token)
                    }
                }
                webView = this
                loadUrl(LOGIN_URL)
            }
        },
        onRelease = { it.destroy() },
    )

    BackHandler(enabled = canGoBack) {
        webView?.goBack()
    }
}
