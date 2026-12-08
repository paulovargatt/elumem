package com.paulo.elumem.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.paulo.elumem.BuildConfig
import com.paulo.elumem.R
import com.paulo.elumem.ui.brand.ElumemMark
import com.paulo.elumem.ui.brand.MarkState
import com.paulo.elumem.ui.components.EmptyState
import com.paulo.elumem.ui.components.LumenIcons
import com.paulo.elumem.ui.components.QuietButton
import com.paulo.elumem.ui.components.RoundButton
import com.paulo.elumem.ui.theme.Elumem
import com.paulo.elumem.ui.theme.Lumen
import java.io.ByteArrayInputStream

/** What the screen has of a page: being fetched, its document, gone from the server, or the server not reached. */
sealed interface PageState {
    data object Loading : PageState
    data class Ready(val html: String) : PageState
    data object Gone : PageState
    data object Offline : PageState
}

interface PageActions {
    fun back() {}
    fun retry() {}
}

/**
 * How a page Elumem wrote is shown: shut in. A page is HTML the model made, so it gets JavaScript and nothing
 * else of the phone or the network. This is the app's one WebView (the single exception to "no WebView"), and the
 * only thing it ever loads is a page's document, handed to it as text:
 *
 * - no network: every load is blocked, and any request that still comes is answered empty;
 * - no session: the document has no origin (about:blank), no cookies, no storage, and the app's token never
 *   reaches the WebView (the app fetched the document itself);
 * - no files, no content providers, no bridge to the app's code, no new windows, no downloads;
 * - it goes nowhere: a link the user taps opens in the phone's browser, anything else is dropped.
 *
 * The document comes from the server with a small script of its own first (Pages.ts SHIM): with storage off here,
 * it gives the page a localStorage that lasts while it is open, so a script that reads it still runs.
 */
internal object PageSandbox {
    /**
     * What the document itself may do, said to the WebView as its first tag (the server says the same to a browser,
     * plus what only a header can say: its sandbox and frame-ancestors).
     */
    const val POLICY = "default-src 'none'; script-src 'unsafe-inline' 'unsafe-eval'; style-src 'unsafe-inline'; " +
        "img-src data: blob:; media-src data: blob:; font-src data:; form-action 'none'; base-uri 'none'"

    private const val TAG = "ElumemPage"

    /** Whether a debug build was let inspect the page from the PC (chrome://inspect): said once, for the whole app. */
    private var inspectable = false

    private val META = "<meta http-equiv=\"Content-Security-Policy\" content=\"$POLICY\">"
    private val DOCTYPE = Regex("^\\s*<!doctype[^>]*>", RegexOption.IGNORE_CASE)

    /**
     * The document with [POLICY] as the first thing it says: right after its doctype (a meta there opens the head,
     * and nothing the document writes later can come before it), or after one given to it when it has none.
     */
    fun seal(html: String): String {
        val doctype = DOCTYPE.find(html) ?: return "<!doctype html>$META$html"
        return html.substring(0, doctype.range.last + 1) + META + html.substring(doctype.range.last + 1)
    }

    /** [open]: a link the user tapped (http or https), for the phone's browser. */
    @SuppressLint("SetJavaScriptEnabled") // the page's own inline scripts; it reaches nothing (see above)
    fun configure(view: WebView, open: (Uri) -> Unit) {
        with(view.settings) {
            javaScriptEnabled = true
            blockNetworkLoads = true
            blockNetworkImage = true
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
            mediaPlaybackRequiresUserGesture = true
            cacheMode = WebSettings.LOAD_NO_CACHE
        }
        runCatching {
            CookieManager.getInstance().setAcceptCookie(false)
            CookieManager.getInstance().setAcceptThirdPartyCookies(view, false)
        }
        view.webViewClient = PageClient(open)
        // alert() and confirm() of a page's own; the defaults grant no permission (camera, microphone, location)
        view.webChromeClient = PageChrome()
        view.setDownloadListener { _, _, _, _, _ -> }
        if (!inspectable) {
            inspectable = true
            runCatching { WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG) }
        }
    }

    /** The defaults, and in a debug build what the page says to its console, in the log (a script that died says why). */
    internal class PageChrome : WebChromeClient() {
        override fun onConsoleMessage(message: ConsoleMessage): Boolean {
            if (BuildConfig.DEBUG) Log.d(TAG, "${message.messageLevel()} line ${message.lineNumber()}: ${message.message()}")
            return super.onConsoleMessage(message)
        }
    }

    /** No base address: the document's origin is none, and a relative link leads nowhere. */
    fun load(view: WebView, html: String) {
        view.loadDataWithBaseURL(null, seal(html), "text/html", "utf-8", null)
    }
}

/** Nothing is fetched and the page never leaves: a tapped link goes to the phone's browser. */
internal class PageClient(private val open: (Uri) -> Unit) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url
        if (request.isForMainFrame && request.hasGesture() && (url.scheme == "https" || url.scheme == "http")) open(url)
        return true
    }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val scheme = request.url.scheme
        if (scheme == "data" || scheme == "blob" || scheme == "about") return null
        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
    }
}

/** A page Elumem wrote, full screen under a bar with its [title] and the way back. */
@Composable
fun PageScreen(title: String, state: PageState, actions: PageActions, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().background(Lumen.Ground).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 8.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            RoundButton(LumenIcons.ArrowLeft, stringResource(R.string.cd_back), actions::back)
            Text(title, style = Elumem.type.title, color = Lumen.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).semantics { heading() })
        }
        when (state) {
            PageState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ElumemMark(MarkState.Thinking, 96.dp) }
            // above the keyboard when it is up, so what the page asks to be typed stays in view
            is PageState.Ready -> PageView(state.html, Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)))
            PageState.Gone -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(stringResource(R.string.page_gone_title), stringResource(R.string.page_gone_body), mark = { ElumemMark(MarkState.Idle, 120.dp) })
            }
            PageState.Offline -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(
                    stringResource(R.string.page_offline_title), stringResource(R.string.page_offline_body),
                    mark = { ElumemMark(MarkState.Idle, 120.dp) },
                    extra = { QuietButton(stringResource(R.string.page_retry), actions::retry, color = Lumen.Accent) },
                )
            }
        }
    }
}

@Composable
private fun PageView(html: String, modifier: Modifier) {
    AndroidView(
        factory = { ctx ->
            WebView(ctx).also { view ->
                PageSandbox.configure(view) { url ->
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }
        },
        update = { view ->
            if (view.tag != html) {
                view.tag = html
                PageSandbox.load(view, html)
            }
        },
        onRelease = { view ->
            view.stopLoading()
            view.destroy()
        },
        modifier = modifier,
    )
}
