package ru.feskolech.yanimetv.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.viewinterop.AndroidView
import ru.feskolech.yanimetv.data.Video

/** Страница, на которой стоит плеер. Домен наш собственный: плеер видит, кто его встроил. */
private const val HOST = "https://yanimetv.feskolech.com/player"

/**
 * Плеер Alloha, встроенный как есть. Видео, качество и связь со своим сервером он держит сам, а мы только говорим ему
 * «играть», «пауза», «перемотать» и слушаем время. [at] — с какого места начать, миллисекунды.
 */
class Embed(val video: Video, val at: Long) {
    internal var view: WebView? = null
    /** Страница загрузилась; пошло видео. */
    var ready = false; var started = false
    /** Плеер ответил «играю». Командой его не запускаем: без нажатия он включает видео без звука. */
    var running = false; var ranAt = 0L
    /** Сколько прошло с открытия и с последнего сообщения о времени. */
    var age = 0L; var idle = 0L; var asked = 0L; var hinted = false

    fun send(api: String, value: Double? = null) { view?.evaluateJavascript("cmd('{\"api\":\"$api\"${value?.let { ",\"value\":$it" } ?: ""}}')", null) }

    /** Нажатие в точке экрана: им закрывают рекламу и открывают меню самого плеера. */
    fun tap(p: Offset) { val v = view ?: return; val t = SystemClock.uptimeMillis(); val x = p.x * v.width; val y = p.y * v.height
        listOf(MotionEvent.ACTION_DOWN to 0L, MotionEvent.ACTION_UP to 60L).forEach { (a, d) -> MotionEvent.obtain(t, t + d, a, x, y, 0).let { v.dispatchTouchEvent(it); it.recycle() } } }
}

private class Ear(val f: (String) -> Unit) { @JavascriptInterface fun msg(s: String) { if (s.length < 500) f(s) } }

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun EmbedView(e: Embed, message: (String) -> Unit, failed: () -> Unit) = AndroidView({ c ->
    // На некоторых приставках WebView вырезан: тогда просто берём другую озвучку
    runCatching<View> { WebView(c).apply {
        if (ru.feskolech.yanimetv.BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
        // Без явного размера WebView считает высоту по содержимому, и плеер сжимается в ноль
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        e.view = this; isFocusable = false; isFocusableInTouchMode = false; setBackgroundColor(AColor.BLACK)
        settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.mediaPlaybackRequiresUserGesture = false
        webChromeClient = object : WebChromeClient() { override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) }
        webViewClient = object : WebViewClient() {
            // Ссылки из плеера никуда не уводят: страница одна
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.isForMainFrame
            override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean { e.view = null; post { failed() }; return true }
        }
        addJavascriptInterface(Ear { s -> post { if (e.view === this) message(s) } }, "App")
        loadDataWithBaseURL(HOST, page(e.video.iframe), "text/html", "utf-8", null)
    } }.getOrElse { View(c).apply { post { failed() } } }
}, Modifier.fillMaxSize(), onRelease = { v -> e.view = null; (v as? WebView)?.run { stopLoading(); loadUrl("about:blank"); destroy() } })

private fun page(url: String) = "<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><style>*{margin:0;background:#000}html,body{height:100%;overflow:hidden}iframe{position:fixed;left:0;top:0;border:0;width:100vw;height:100vh}</style>" +
    "<iframe id=f allow='autoplay;fullscreen;encrypted-media' src=\"${url.replace("&", "&amp;").replace("\"", "%22").replace("<", "%3C")}\"></iframe><script>var f=document.getElementById('f');" +
    "function cmd(s){f.contentWindow.postMessage(s,'*')}addEventListener('message',function(e){if(e.source===f.contentWindow)App.msg(typeof e.data=='string'?e.data:JSON.stringify(e.data))})</script>"
