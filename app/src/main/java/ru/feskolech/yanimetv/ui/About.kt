package ru.feskolech.yanimetv.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import ru.feskolech.yanimetv.BuildConfig
import ru.feskolech.yanimetv.data.Release
import ru.feskolech.yanimetv.data.cut
import ru.feskolech.yanimetv.data.newer
import java.io.File

const val ABOUT_SHORT = "Аниме на телевизоре: новые серии, каталог, расписание и продолжение с места остановки. Без новостей, рекламы приложения и лишних экранов."
private const val ABOUT_LONG = "Тайтлы, серии, расписание и описания приходят из базы YummyAnime. Пометки филлеров берутся из открытой базы Tenrai. Озвучки, которых больше нигде нет, открываются во встроенном плеере Alloha. Остальное видео берётся из плееров Kodik (до 720p), CVH и Aksor (1080p и выше): приложение само выбирает источник под нужное качество и меняет его, если сервер не отвечает.\n\n" +
    "Избранное и история лежат на этом устройстве. После входа в YummyAnime они становятся общими с сайтом: изменения копятся и без сети, а отправляются, когда она появится. Пароль не сохраняется.\n\n" +
    "Два стиля, «Кинозал» и «Манга», у каждого свои темы. Удерживайте «ОК» на карточке, чтобы открыть быстрое меню.\n\nИсходный код: github.com/feskolech/YAnimeTV"

/** Обновление из приложения: проверка, загрузка и передача системному установщику. */
class UpdateModel(private val ui: Ui) {
    var text by mutableStateOf(""); private set
    var found by mutableStateOf<Release?>(null); private set
    var part by mutableStateOf<Float?>(null); private set
    var busy by mutableStateOf(false); private set
    private fun file() = File(ui.app.cacheDir, "update/YAnimeTV.apk"); private var ready = false

    fun check() { if (busy) return; busy = true; text = "Проверяем…"
        ui.scope.launch {
            runCatching { ui.app.updates.check() }.onSuccess { r -> found = r?.takeIf { newer(it.version, BuildConfig.VERSION_NAME) }; ready = false; text = found?.let { "Вышла версия ${it.version}" } ?: "У вас последняя версия" }.onFailure { text = "Не получилось проверить. Проверьте интернет." }
            busy = false
        } }

    private var last = 0L
    /** Сама проверка раз в 12 часов. О каждой версии говорим один раз и не поверх видео; дальше она видна в настройках. */
    fun auto() {
        if (busy || System.currentTimeMillis() - last < 12 * 3600_000L) return
        ui.scope.launch {
            val r = runCatching { ui.app.updates.check() }.onSuccess { last = System.currentTimeMillis() }.getOrNull()?.takeIf { newer(it.version, BuildConfig.VERSION_NAME) } ?: return@launch
            if (busy) return@launch
            if (r != found) { found = r; ready = false; text = "" }
            if (ui.store.now.told == r.version || ui.overlay != null || ui.swap != null || ui.stack.last().screen is Screen.Play) return@launch
            ui.store.update { it.copy(told = r.version) }; ui.show("upd") { UpdatePanel(ui) }
        }
    }

    fun install(ctx: Context) { val r = found ?: return; if (busy) return
        if (ready) { open(ctx); return }
        busy = true; part = 0f; text = "Загружаем ${r.version}"
        ui.scope.launch {
            runCatching { ui.app.updates.download(r, file()) { p -> ui.scope.launch { part = p } } }.onSuccess { ready = true; text = "Загружено. Подтвердите установку на экране."; open(ctx) }.onFailure { text = "Не получилось загрузить. Попробуйте ещё раз." }
            part = null; busy = false
        } }

    private fun open(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            text = "Разрешите установку из YAnimeTV, вернитесь сюда и нажмите «Установить»."
            runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { text = "Разрешите установку неизвестных приложений для YAnimeTV в настройках телевизора." }
            return
        }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file())
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { text = "На этом устройстве не нашёлся установщик приложений." }
    }
}

/** Окно при запуске: вышла новая версия. */
@Composable
private fun BoxScope.UpdatePanel(ui: Ui) {
    val l = LocalLook.current; val m = ui.update; val ctx = LocalContext.current; val r = m.found ?: return
    Column(Modifier.align(Alignment.Center).width(520.dp).background(l.sheet, RoundedCornerShape(l.r)).border(if (l.manga) 3.dp else 1.dp, if (l.manga) l.ink else l.line, RoundedCornerShape(l.r)).padding(26.dp), Arrangement.spacedBy(12.dp)) {
        T("Вышла версия ${r.version}", 21.sp, w = FontWeight.Bold, head = true); T("У вас ${BuildConfig.VERSION_NAME}. Избранное, история и настройки останутся.", 12.5.sp, color = l.mut)
        if (r.notes.isNotEmpty()) T(cut(r.notes, 520), 12.5.sp, lines = 9)
        if (m.text.isNotEmpty()) T(m.text, 12.sp, w = FontWeight.SemiBold); m.part?.let { Bar(it, h = 5.dp) }
        Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp)) { Btn("Обновить", { m.install(ctx) }, main = true, key = "upd"); Btn("Позже", { ui.hide() }, key = "later") }
    }
}

@Composable
fun BoxScope.AboutPanel(ui: Ui) {
    val l = LocalLook.current; val m = ui.update; val ctx = LocalContext.current; var more by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (m.found == null) m.check() }
    Column(Modifier.align(Alignment.Center).width(580.dp).background(l.sheet, RoundedCornerShape(l.r)).border(if (l.manga) 3.dp else 1.dp, if (l.manga) l.ink else l.line, RoundedCornerShape(l.r)).padding(26.dp), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { T("YAnimeTV", 22.sp, w = FontWeight.Bold, head = true); T("Версия ${BuildConfig.VERSION_NAME}", 12.5.sp, w = FontWeight.SemiBold) }
        T(if (more) ABOUT_LONG else ABOUT_SHORT, if (more) 11.5.sp else 13.sp, line = 1.45f)
        val r = m.found; if (r != null && !more && r.notes.isNotEmpty()) T(cut(r.notes, 420), 11.5.sp, color = l.mut, lines = 7)
        if (m.text.isNotEmpty()) T(m.text, 12.sp, w = FontWeight.SemiBold); m.part?.let { Bar(it, h = 5.dp) }
        Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp)) {
            Btn(if (r != null) "Установить ${r.version}" else "Проверить обновление", { if (r != null) m.install(ctx) else m.check() }, main = true, key = "upd")
            Btn(if (more) "Коротко" else "Подробнее", { more = !more }, key = "more"); Btn("Закрыть", { ui.hide() }, key = "close")
        }
    }
}
