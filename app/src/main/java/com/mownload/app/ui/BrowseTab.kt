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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

const val HOME_URL = "https://m.youtube.com/"

/** Holds the browser between tab switches (the WebView itself is kept alive). */
class BrowserState {
    var webView: WebView? = null
    var url by mutableStateOf(HOME_URL)
    var progress by mutableIntStateOf(100)
    var canGoBack by mutableStateOf(false)
}

/** True for pages Mownload can download: a video, a Short, or a playlist (YouTube or other sites). */
fun isDownloadable(url: String): Boolean {
    val u = Uri.parse(url)
    val host = u.host.orEmpty()
    if ("youtube.com" in host || "youtu.be" in host) {
        return u.path.orEmpty().startsWith("/watch") || u.path.orEmpty().startsWith("/shorts/") ||
            u.getQueryParameter("list") != null || "youtu.be" in host
    }
    // other sites: offer it on any real page (yt-dlp decides if there's a video)
    return url.startsWith("http") && u.path.orEmpty().length > 1
}

/** Turns "m.youtube.com/watch?v=ID&pp=..." into a clean "https://www.youtube.com/watch?v=ID" link. */
fun cleanLink(url: String): String {
    val u = Uri.parse(url)
    val host = u.host.orEmpty()
    if ("youtube.com" in host) {
        val v = u.getQueryParameter("v")
        val list = u.getQueryParameter("list")
        return when {
            u.path.orEmpty().startsWith("/shorts/") -> "https://www.youtube.com" + u.path
            v != null && list != null && u.path.orEmpty().startsWith("/playlist") -> "https://www.youtube.com/playlist?list=$list"
            v != null -> "https://www.youtube.com/watch?v=$v"
            list != null -> "https://www.youtube.com/playlist?list=$list"
            else -> url
        }
    }
    return url
}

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
            return scheme != "http" && scheme != "https"   // ignore intent:// / app links, stay in the browser
        }
        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) { state.url = url }
        // YouTube is a single-page app: this fires when you open a video without a full page load
        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            state.url = url; state.canGoBack = view.canGoBack()
        }
    }
    webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) { state.progress = newProgress }
    }
    loadUrl(HOME_URL)
    state.webView = this
}

@Composable
fun BrowseTab(state: BrowserState, active: Boolean, onDownload: (String) -> Unit) {
    val focus = LocalFocusManager.current
    var text by remember { mutableStateOf("") }
    val web = state.webView

    // back button goes back inside the browser first
    BackHandler(enabled = active && state.canGoBack) { web?.goBack() }
    // pause videos / timers while another tab is shown
    DisposableEffect(active) {
        if (active) web?.onResume() else web?.onPause()
        onDispose { }
    }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
            IconButton(onClick = { web?.goBack() }, enabled = state.canGoBack) { Icon(Icons.Default.ArrowBack, "Back") }
            IconButton(onClick = { web?.loadUrl(HOME_URL) }) { Icon(Icons.Default.Home, "YouTube home") }
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                placeholder = { Text("Search YouTube or type a website") },
                modifier = Modifier.weight(1f).padding(vertical = 4.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    focus.clearFocus()
                    val t = text.trim()
                    if (t.isNotEmpty()) web?.loadUrl(
                        when {
                            t.startsWith("http") -> t
                            t.contains('.') && !t.contains(' ') -> "https://$t"
                            else -> "https://m.youtube.com/results?search_query=" + Uri.encode(t)
                        })
                }),
            )
            IconButton(onClick = { web?.reload() }) { Icon(Icons.Default.Refresh, "Reload") }
        }
        if (state.progress < 100) LinearProgressIndicator(
            progress = { state.progress / 100f }, color = Red, modifier = Modifier.fillMaxWidth().height(2.dp))
        Box(Modifier.weight(1f)) {
            if (web != null) AndroidView(factory = {
                (web.parent as? android.view.ViewGroup)?.removeView(web)
                web
            }, modifier = Modifier.fillMaxSize())
            if (isDownloadable(state.url)) {
                ExtendedFloatingActionButton(
                    onClick = { web?.onPause(); onDownload(cleanLink(state.url)) },
                    containerColor = Red, contentColor = Color.White,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                ) { Text("⬇  Download", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium) }
            }
        }
    }
}
