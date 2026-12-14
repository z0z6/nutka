package pl.nutka.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.webkit.ScriptHandler
import pl.nutka.app.AdBlock
import pl.nutka.app.Downloads
import pl.nutka.app.UrlUtils

/** Przechowuje WebView między przełączeniami zakładek, żeby nie ładować YouTube od nowa. */
class WebHolder {
    var view: WebView? = null
    var url by mutableStateOf("")
    var pageTitle by mutableStateOf("")
    var canGoBack by mutableStateOf(false)
    var progress by mutableIntStateOf(100)

    /** Uchwyt skryptu blokera dodanego na początek stron (null w starym WebView – wtedy fallback). */
    private var adScript: ScriptHandler? = null
    var adBlockActive = false
        private set

    /** Skrypt trzeba wstrzykiwać ręcznie w onPageStarted (WebView bez DOCUMENT_START_SCRIPT). */
    val adBlockNeedsFallback: Boolean get() = adBlockActive && adScript == null

    /** Włącza/wyłącza bloker w tym WebView. Zwraca true, jeśli stan się zmienił (trzeba przeładować). */
    fun syncAdBlock(webView: WebView, enabled: Boolean): Boolean {
        if (enabled == adBlockActive) return false
        if (enabled) {
            adScript = AdBlock.installScript(webView)
        } else {
            runCatching { adScript?.remove() }
            adScript = null
        }
        adBlockActive = enabled
        return true
    }
}

private const val HOME = "https://m.youtube.com/"

@SuppressLint("SetJavaScriptEnabled")
private fun createWebView(context: Context, holder: WebHolder): WebView =
    WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        )
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = true
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        holder.syncAdBlock(this, AdBlock.enabled)

        webViewClient = object : WebViewClient() {
            // Bloker reklam – filtr sieciowy (wywoływane w wątku w tle dla każdego zasobu strony).
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val url = request?.url?.toString() ?: return null
                return if (AdBlock.shouldBlock(url)) AdBlock.emptyResponse() else null
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                // Starszy WebView nie umie wstrzyknąć skryptu przed stroną – robimy to najszybciej, jak się da.
                if (holder.adBlockNeedsFallback && AdBlock.isYoutubePage(url)) {
                    view?.evaluateJavascript(AdBlock.script(context), null)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (holder.adBlockNeedsFallback && AdBlock.isYoutubePage(url)) {
                    view?.evaluateJavascript(AdBlock.script(context), null)
                }
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                holder.url = url.orEmpty()
                holder.canGoBack = view?.canGoBack() == true
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return true
                val scheme = uri.scheme ?: return true
                // kliknięcie w reklamę nie otwiera strony reklamodawcy
                if (AdBlock.shouldBlock(uri.toString())) return true
                // intent://, vnd.youtube:// itp. blokujemy, żeby strona nie wyrzucała do aplikacji YouTube
                return scheme != "http" && scheme != "https"
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                holder.progress = newProgress
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                holder.pageTitle = title.orEmpty()
            }
        }
        loadUrl(HOME)
    }

@Composable
fun YoutubeScreen(holder: WebHolder) {
    val context = LocalContext.current
    val webView = remember { holder.view ?: createWebView(context, holder).also { holder.view = it } }
    val videoId = UrlUtils.videoId(holder.url)
    val adBlockEnabled by AdBlock.enabledFlow.collectAsStateWithLifecycle()

    // Przełączenie blokera w Ustawieniach – przeładuj stronę, żeby zmiana zadziałała od razu.
    LaunchedEffect(adBlockEnabled) {
        if (holder.syncAdBlock(webView, adBlockEnabled)) webView.reload()
    }

    BackHandler(enabled = holder.canGoBack) { webView.goBack() }

    DisposableEffect(webView) {
        webView.onResume()
        onDispose {
            // wstrzymaj odtwarzanie, gdy opuszczasz zakładkę
            webView.evaluateJavascript("document.querySelectorAll('video').forEach(function(v){v.pause()})", null)
            webView.onPause()
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (holder.progress in 0..99) {
            LinearProgressIndicator(
                progress = { holder.progress / 100f },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Box(Modifier.weight(1f)) {
            AndroidView(
                factory = {
                    (webView.parent as? ViewGroup)?.removeView(webView)
                    webView
                },
                modifier = Modifier.fillMaxSize(),
            )
            if (videoId != null) {
                ExtendedFloatingActionButton(
                    onClick = {
                        val title = holder.pageTitle.removeSuffix(" - YouTube").trim()
                            .takeIf { it.isNotBlank() && it != "YouTube" }
                        Downloads.enqueue(UrlUtils.canonical(videoId), title)
                        Toast.makeText(context, "Dodano do pobierania", Toast.LENGTH_SHORT).show()
                    },
                    icon = { Icon(Icons.Filled.Download, contentDescription = null) },
                    text = { Text("Pobierz") },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = 72.dp),
                )
            }
        }
    }
}
