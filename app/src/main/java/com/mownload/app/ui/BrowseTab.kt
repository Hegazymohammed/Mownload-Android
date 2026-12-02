package com.mownload.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.mownload.app.KidsFilter
import com.mownload.app.KidsMode
import com.mownload.app.R

const val HOME_URL = "https://m.youtube.com/"

/** Holds the browser between tab switches (the WebView itself is kept alive). */
class BrowserState {
    var webView: WebView? = null
    var url by mutableStateOf("")
    var progress by mutableIntStateOf(100)
    var canGoBack by mutableStateOf(false)
    var showHome by mutableStateOf(true)   // start page with site shortcuts
    var title by mutableStateOf("")        // page title: shown instantly on the download card
}

/** Shortcut tiles on the start page (no brand logos: a coloured letter for each site). */
private data class Site(val name: String, val url: String, val color: Color)
private val SITES = listOf(
    Site("YouTube", "https://m.youtube.com/", Color(0xFFE53935)),
    Site("Instagram", "https://www.instagram.com/", Color(0xFFC13584)),
    Site("TikTok", "https://www.tiktok.com/", Color(0xFF111111)),
    Site("Facebook", "https://m.facebook.com/watch/", Color(0xFF1877F2)),
    Site("X", "https://x.com/", Color(0xFF333333)),
    Site("Dailymotion", "https://www.dailymotion.com/", Color(0xFF0066DC)),
    Site("Vimeo", "https://vimeo.com/watch", Color(0xFF1AB7EA)),
    Site("SoundCloud", "https://m.soundcloud.com/", Color(0xFFFF5500)),
    Site("Reddit", "https://www.reddit.com/r/videos/", Color(0xFFFF4500)),
)

// Link helpers use plain java.net.URI (not android.net.Uri) so they run in fast JVM unit tests.
private fun parseUri(url: String): java.net.URI? = try { java.net.URI(url.trim()) } catch (_: Exception) { null }

private fun queryParam(u: java.net.URI, name: String): String? =
    u.rawQuery?.split('&')?.map { it.split('=', limit = 2) }?.firstOrNull { it[0] == name }
        ?.getOrNull(1)?.let { java.net.URLDecoder.decode(it, "UTF-8") }?.takeIf { it.isNotEmpty() }

/** True for pages Mownload can download: a video, a Short, or a playlist (YouTube or other sites). */
fun isDownloadable(url: String): Boolean {
    if (url.isBlank()) return false
    val u = parseUri(url) ?: return false
    val host = u.host.orEmpty()
    val path = u.path.orEmpty()
    if ("youtube.com" in host) {
        return path.startsWith("/watch") || path.startsWith("/shorts/") || queryParam(u, "list") != null
    }
    if ("youtu.be" in host) return path.length > 1
    // other sites: offer it on any real page (yt-dlp decides if there's a video)
    return (u.scheme == "http" || u.scheme == "https") && path.length > 1
}

/** Turns "m.youtube.com/watch?v=ID&pp=..." into a clean "https://www.youtube.com/watch?v=ID" link. */
fun cleanLink(url: String): String {
    val u = parseUri(url) ?: return url
    val host = u.host.orEmpty()
    val path = u.path.orEmpty()
    if ("youtube.com" in host) {
        val v = queryParam(u, "v")
        val list = queryParam(u, "list")
        return when {
            path.startsWith("/shorts/") -> "https://www.youtube.com$path"
            v != null -> "https://www.youtube.com/watch?v=$v"
            list != null -> "https://www.youtube.com/playlist?list=$list"
            else -> url
        }
    }
    if ("youtu.be" in host && path.length > 1) return "https://www.youtube.com/watch?v=" + path.removePrefix("/")
    return url
}

private fun blockedPage(context: Context) =
    "<html><body style='font-family:sans-serif;text-align:center;padding-top:30%'><div style='font-size:64px'>🧒🔒</div><p>" +
        context.getString(R.string.kids_blocked) + "</p></body></html>"

@SuppressLint("SetJavaScriptEnabled")
fun createWebView(context: Context, state: BrowserState): WebView = WebView(context).apply {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.mediaPlaybackRequiresUserGesture = true
    settings.loadWithOverviewMode = true
    settings.useWideViewPort = true
    CookieManager.getInstance().setAcceptCookie(true)
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val scheme = request.url.scheme.orEmpty()
            if (scheme != "http" && scheme != "https") return true   // ignore intent:// / app links, stay in the browser
            val url = request.url.toString()
            if (KidsMode.enabled) {
                if (KidsFilter.isBlocked(url)) { view.loadData(blockedPage(context), "text/html; charset=utf-8", "utf-8"); return true }
                val safe = KidsFilter.withSafeSearch(url)
                if (safe != url) { view.loadUrl(safe); return true }
            }
            return false
        }
        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            state.url = url
            if (KidsMode.enabled) CookieManager.getInstance()
                .setCookie("https://www.youtube.com", KidsFilter.YOUTUBE_RESTRICTED_COOKIE + "; domain=.youtube.com; path=/")
        }
        // YouTube is a single-page app: this fires when you open a video without a full page load
        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            state.url = url; state.canGoBack = view.canGoBack()
            // security fix #10: in-page navigation (no page load) is checked too
            if (KidsMode.enabled && KidsFilter.isBlocked(url)) view.loadData(blockedPage(context), "text/html; charset=utf-8", "utf-8")
        }

        // security fix #10: EVERY request (frames, scripts, images, videos) is filtered in Kids-safe mode,
        // not only the page address — so blocked sites can't be embedded or loaded behind the scenes
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): android.webkit.WebResourceResponse? {
            if (KidsMode.enabled && KidsFilter.isBlocked(request.url.toString())) {
                return android.webkit.WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(),
                    java.io.ByteArrayInputStream(ByteArray(0)))
            }
            return null
        }
    }
    webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) { state.progress = newProgress }
        override fun onReceivedTitle(view: WebView, title: String?) { state.title = title.orEmpty() }
    }
    state.webView = this   // pages load only when the user opens a site (fast start, saves data)
}

@Composable
fun BrowseTab(state: BrowserState, active: Boolean, onPrefetch: (String) -> Unit = {},
              onDownload: (link: String, title: String?) -> Unit) {
    val focus = LocalFocusManager.current
    var text by remember { mutableStateOf("") }
    val web = state.webView

    // Speed: start reading the video in the background as soon as it's opened (after a short pause,
    // so scrolling past videos doesn't start lookups). Tapping ⬇ Download is then instant.
    LaunchedEffect(state.url) {
        if (!state.showHome && isDownloadable(state.url)) {
            kotlinx.coroutines.delay(700)
            onPrefetch(cleanLink(state.url))
        }
    }
    fun open(url: String) {
        state.showHome = false
        val ctx = web?.context ?: return
        when {
            KidsMode.enabled && KidsFilter.isBlocked(url) -> web.loadData(blockedPage(ctx), "text/html; charset=utf-8", "utf-8")
            KidsMode.enabled -> web.loadUrl(KidsFilter.withSafeSearch(url))
            else -> web.loadUrl(url)
        }
    }

    // back button: inside the browser first, then back to the start page
    BackHandler(enabled = active && !state.showHome) {
        if (state.canGoBack) web?.goBack() else state.showHome = true
    }
    // pause videos / timers while another tab is shown
    DisposableEffect(active) {
        if (active) web?.onResume() else web?.onPause()
        onDispose { }
    }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
            IconButton(onClick = { if (state.canGoBack) web?.goBack() else state.showHome = true },
                enabled = !state.showHome) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
            }
            IconButton(onClick = { state.showHome = true }) { Icon(Icons.Default.Home, stringResource(R.string.home)) }
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                placeholder = { Text(stringResource(R.string.browse_hint), fontSize = 14.sp) },
                modifier = Modifier.weight(1f).padding(vertical = 4.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    focus.clearFocus()
                    val t = text.trim()
                    if (t.isNotEmpty()) open(
                        when {
                            t.startsWith("http") -> t
                            t.contains('.') && !t.contains(' ') -> "https://$t"
                            else -> "https://m.youtube.com/results?search_query=" + Uri.encode(t)
                        })
                }),
            )
            IconButton(onClick = { web?.reload() }, enabled = !state.showHome) {
                Icon(Icons.Default.Refresh, stringResource(R.string.reload))
            }
        }
        if (!state.showHome && state.progress < 100) LinearProgressIndicator(
            progress = { state.progress / 100f }, color = Coral, modifier = Modifier.fillMaxWidth().height(2.dp))

        if (state.showHome) StartPage { open(it) }
        else Box(Modifier.weight(1f)) {
            if (web != null) AndroidView(factory = {
                (web.parent as? android.view.ViewGroup)?.removeView(web)
                web
            }, modifier = Modifier.fillMaxSize())
            if (isDownloadable(state.url)) {
                ExtendedFloatingActionButton(
                    onClick = { web?.onPause(); onDownload(cleanLink(state.url), state.title) },
                    containerColor = Coral, contentColor = Color.White,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                ) {
                    Text(stringResource(R.string.btn_download), fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

/** Snaptube-style start page: big friendly tiles for the most-used sites. */
@Composable
private fun StartPage(onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(stringResource(R.string.browse_title), fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Text(stringResource(R.string.browse_tip), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        Spacer(Modifier.height(16.dp))
        // Kids-safe mode hides sites with lots of adult content
        val sites = if (KidsMode.enabled) SITES.filter { it.name != "X" && it.name != "Reddit" } else SITES
        sites.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { site ->
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .clickable { onOpen(site.url) }.padding(vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(Modifier.size(52.dp).clip(CircleShape).background(site.color), contentAlignment = Alignment.Center) {
                            Text(site.name.take(1), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(site.name, fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 1)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
