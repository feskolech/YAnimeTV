package ru.feskolech.yanimetv.ui

import android.annotation.SuppressLint
import android.graphics.Color as AColor
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.feskolech.yanimetv.data.LoginResult

/** Почта и пароль живут только на этом экране, в файлы попадает лишь токен. */
@Composable
fun LoginScreen(ui: Ui) {
    val l = LocalLook.current; val page = LocalPage.current
    var mail by remember { mutableStateOf("") }; var pass by remember { mutableStateOf("") }; var show by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }; var error by remember { mutableStateOf<String?>(null) }
    fun go(captcha: String? = null) {
        if (busy) return
        if (mail.isBlank() || pass.isEmpty()) { error = "Заполните почту и пароль"; return }
        busy = true; error = null
        ui.scope.launch {
            val r = ui.app.sync.login(mail.trim(), pass, captcha); busy = false
            when (r) {
                LoginResult.Ok -> { pass = ""; ui.back(); ui.say("Вы вошли как ${ui.app.sync.state.value.account?.name}") }
                is LoginResult.Refused -> error = r.say.trimEnd('.') + "." + if (r.account) "\nНужны почта и пароль от сайта YummyAnime. Если входите туда через соцсеть, сначала задайте пароль: на сайте есть «Забыли пароль»." else ""
                is LoginResult.Offline -> error = "YummyAnime не отвечает. Проверьте интернет и попробуйте ещё раз.\nДля отчёта об ошибке: ${r.why}"
                LoginResult.Captcha -> ui.show("main") { Captcha { t -> ui.hide(); go(t) } }
            }
        }
    }
    Column(Modifier.padding(start = padStart(), top = padTop(), end = 26.dp), Arrangement.spacedBy(9.dp)) {
        H1("Вход в YummyAnime")
        T("Избранное и история станут общими с сайтом и другими устройствами. То, что уже есть на телевизоре, добавится в аккаунт.", 11.5.sp, Modifier.width(560.dp), l.mut)
        Spacer(Modifier.height(1.dp))
        Field("Почта", mail, "mail", KeyboardType.Email, ContentType.EmailAddress, ImeAction.Next, { page.focus("pass") }) { mail = it }
        Field("Пароль", pass, "pass", KeyboardType.Password, ContentType.Password, ImeAction.Done, { page.focus("go") }, hide = !show) { pass = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Btn(if (busy) "Входим…" else "Войти", { go() }, main = true, key = "go"); Btn(if (show) "Скрыть пароль" else "Показать пароль", { show = !show }, key = "eye")
        }
        error?.let { T(it, 12.5.sp, Modifier.width(560.dp), w = FontWeight.SemiBold) }
        T("Печатать удобнее с телефона: клавиатура есть в приложении Google TV.", 10.5.sp, color = l.mut)
    }
}

/** Поле для пульта: «ОК» открывает системную клавиатуру, стрелки уводят на соседний элемент. */
@Composable
private fun Field(name: String, value: String, key: String, type: KeyboardType, fill: ContentType, ime: ImeAction, next: () -> Unit, hide: Boolean = false, change: (String) -> Unit) {
    val l = LocalLook.current; val page = LocalPage.current; val fr = remember { FocusRequester() }; val kb = LocalSoftwareKeyboardController.current; var edit by remember { mutableStateOf(false) }
    LaunchedEffect(edit) { if (edit) { withFrameNanos { }; runCatching { fr.requestFocus() }; kb?.show() } }
    fun leave(f: () -> Unit) { f(); edit = false; kb?.hide() }
    Tap({ edit = true }, Modifier, key) { on ->
        val hot = on || edit; val fg = if (hot && !l.manga) l.onFoc else if (l.manga && l.theme != "night") Color(0xFF121014) else l.fg
        Column(Modifier.width(380.dp).background(if (hot && !l.manga) l.foc else l.pan, RoundedCornerShape(l.r)).border(if (hot) 3.dp else 2.dp, if (l.manga) (if (hot) l.acc else l.ink) else if (edit) l.acc else Color.Transparent, RoundedCornerShape(l.r)).padding(horizontal = 14.dp, vertical = 7.dp)) {
            T(name, 9.5.sp, color = fg.copy(.65f))
            BasicTextField(value, { change(it.replace("\n", "")) }, Modifier.fillMaxWidth().focusProperties { canFocus = edit }.focusRequester(fr).semantics { contentType = fill }.onPreviewKeyEvent { e ->
                val n = e.nativeKeyEvent; val c = n.keyCode
                when {
                    !edit -> false
                    c == KeyEvent.KEYCODE_DPAD_CENTER -> { if (n.action == KeyEvent.ACTION_UP) kb?.show(); true }
                    c == KeyEvent.KEYCODE_ENTER || c == KeyEvent.KEYCODE_NUMPAD_ENTER -> { if (n.action == KeyEvent.ACTION_UP) leave(next); true }
                    c == KeyEvent.KEYCODE_DPAD_DOWN -> { if (n.action == KeyEvent.ACTION_DOWN) leave(next); true }
                    c == KeyEvent.KEYCODE_DPAD_UP -> { if (n.action == KeyEvent.ACTION_DOWN) leave { page.focus(if (key == "pass") "mail" else key) }; true }
                    else -> false
                }
            }, textStyle = TextStyle(fg, 15.sp, FontWeight.SemiBold, fontFamily = l.body), singleLine = true, cursorBrush = SolidColor(if (l.manga) l.acc else fg),
                visualTransformation = if (hide) PasswordVisualTransformation() else VisualTransformation.None, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = type, imeAction = ime), keyboardActions = KeyboardActions { leave(next) })
        }
    }
}

/* ---------- проверка «я не робот» ---------- */

/** Ключ виджета из описания API: сервер просит проверку после нескольких неудачных входов. */
private const val SITE_KEY = "b1847961-208e-4a90-9671-1e6bba9e0b36"

private class Bridge(val f: (String) -> Unit, val state: (String) -> Unit) { @JavascriptInterface fun done(t: String) { if (t.isNotEmpty()) f(t) }; @JavascriptInterface fun state(t: String) = state.invoke(t) }

/** Виджет hCaptcha с указателем: стрелки двигают его, «ОК» нажимает. Решает проверку сам человек. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun BoxScope.Captcha(done: (String) -> Unit) {
    val l = LocalLook.current; var at by remember { mutableStateOf(Offset(.116f, .13f)) }; val web = remember { arrayOfNulls<WebView>(1) }
    // Пустой белый квадрат выглядит поломкой: говорим, что проверка грузится или не загрузилась
    var state by remember { mutableStateOf("load") }; LaunchedEffect(Unit) { delay(20_000); if (state == "load") state = "fail" }
    fun tap() { val v = web[0] ?: return; val t = SystemClock.uptimeMillis(); val x = at.x * v.width; val y = at.y * v.height
        listOf(MotionEvent.ACTION_DOWN to 0L, MotionEvent.ACTION_UP to 60L).forEach { (a, d) -> MotionEvent.obtain(t, t + d, a, x, y, 0).let { v.dispatchTouchEvent(it); it.recycle() } } }
    Column(Modifier.align(Alignment.Center).background(l.sheet, RoundedCornerShape(l.r)).then(if (l.manga) Modifier.border(3.dp, l.ink) else Modifier).padding(14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        T("Подтвердите, что вы не робот. Стрелки двигают указатель, «ОК» нажимает.", 11.sp)
        Tap(::tap, Modifier.onPreviewKeyEvent { e ->
            val n = e.nativeKeyEvent; val s = .012f * (1 + minOf(n.repeatCount, 12) / 3f)
            val d = when (n.keyCode) { KeyEvent.KEYCODE_DPAD_LEFT -> Offset(-s, 0f); KeyEvent.KEYCODE_DPAD_RIGHT -> Offset(s, 0f); KeyEvent.KEYCODE_DPAD_UP -> Offset(0f, -s); KeyEvent.KEYCODE_DPAD_DOWN -> Offset(0f, s); else -> null }
            if (d != null && n.action == KeyEvent.ACTION_DOWN) at = Offset((at.x + d.x).coerceIn(.01f, .99f), (at.y + d.y).coerceIn(.01f, .99f)); d != null
        }, "main") {
            Box(Modifier.size(440.dp, 440.dp).background(Color.White, RoundedCornerShape(l.r))) {
                AndroidView({ c -> WebView(c).apply {
                    web[0] = this; isFocusable = false; isFocusableInTouchMode = false; setBackgroundColor(AColor.WHITE); settings.javaScriptEnabled = true; settings.domStorageEnabled = true
                    webViewClient = object : WebViewClient() { override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.isForMainFrame }
                    addJavascriptInterface(Bridge({ t -> post { done(t) } }) { t -> post { state = t } }, "App")
                    loadDataWithBaseURL("https://yummyani.me/", "<!doctype html><meta name=viewport content='width=device-width,initial-scale=.72'><style>body{margin:14px}</style><script>function ok(t){App.done(t)}function up(){App.state('ready')}function bad(){App.state('fail')}</script><script src='https://js.hcaptcha.com/1/api.js?hl=ru&onload=up' onerror='bad()' async defer></script><div class=h-captcha data-sitekey='$SITE_KEY' data-callback=ok data-error-callback=bad></div>", "text/html", "utf-8", null)
                } }, Modifier.fillMaxSize().clipToBounds(), onRelease = { web[0] = null; it.destroy() })
                if (state == "load") Column(Modifier.align(Alignment.Center), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) { Dots(color = Color(0xFF121014)); T("Загружаем проверку", 13.sp, color = Color(0xFF121014)) }
                if (state == "fail") T("Проверка hCaptcha не загрузилась. Нажмите «Назад» и попробуйте ещё раз. Если не помогло, её может блокировать провайдер или DNS с фильтром рекламы.", 13.sp, Modifier.align(Alignment.Center).width(330.dp), Color(0xFF121014), align = TextAlign.Center)
                if (state == "ready") Spacer(Modifier.fillMaxSize().drawBehind { val p = Offset(at.x * size.width, at.y * size.height); drawCircle(Color.White, 9.dp.toPx(), p, .85f); drawCircle(Color(0xFFE02D21), 9.dp.toPx(), p, style = Stroke(3.dp.toPx())); drawCircle(Color(0xFFE02D21), 2.dp.toPx(), p) })
            }
        }
    }
}
