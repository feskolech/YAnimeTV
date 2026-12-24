package ru.feskolech.yanimetv.ui

import android.view.KeyEvent
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import ru.feskolech.yanimetv.data.*
import java.util.Calendar

val SPEEDS = listOf(.75f to "0,75×", 1f to "1×", 1.25f to "1,25×", 1.5f to "1,5×", 1.75f to "1,75×", 2f to "2×")

@OptIn(UnstableApi::class)
class PlayerVm(private val ui: Ui, private val id: Int, first: String?) {
    val exo: ExoPlayer = ExoPlayer.Builder(ui.app).setMediaSourceFactory(DefaultMediaSourceFactory(DefaultHttpDataSource.Factory().setUserAgent(BROWSER_UA).setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(5000).setReadTimeoutMs(8000)))
        .setHandleAudioBecomingNoisy(true).setAudioAttributes(androidx.media3.common.AudioAttributes.Builder().setUsage(androidx.media3.common.C.USAGE_MEDIA).setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE).build(), true).build()
    private val set get() = ui.store.now.settings
    var d by mutableStateOf<Details?>(null); private set
    var ep by mutableStateOf(first.orEmpty()); private set
    var voices by mutableStateOf<List<Video>>(emptyList()); private set
    var video by mutableStateOf<Video?>(null); private set
    var stream by mutableStateOf<Stream?>(null); private set
    var quality by mutableIntStateOf(0); private set
    var speed by mutableFloatStateOf(set.speed); private set
    var playing by mutableStateOf(true); private set
    var busy by mutableStateOf(true); private set
    var error by mutableStateOf<String?>(null); private set
    var pos by mutableLongStateOf(0L); private set
    var dur by mutableLongStateOf(0L); private set
    var seekTo by mutableStateOf<Long?>(null); private set
    /** Что предложить поверх видео: "op" пропустить опенинг, "next" следующая серия. */
    var offer by mutableStateOf<String?>(null); private set
    var countdown by mutableFloatStateOf(0f); private set
    var finished by mutableStateOf(false); private set
    private var want = set.quality; private var refused = HashSet<String>(); private var job: Job? = null; private var seekJob: Job? = null
    private var tried = HashSet<Long>(); private var retries = 0; private var watched = 0L; private var savedAt = 0L; private var good = 0L

    val next get() = d?.episodes?.let { it.getOrNull(it.indexOf(ep) + 1) }
    val prev get() = d?.episodes?.let { it.getOrNull(it.indexOf(ep) - 1) }

    init {
        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(s: Int) { busy = s == Player.STATE_BUFFERING || s == Player.STATE_IDLE && error == null; if (s == Player.STATE_READY) dur = exo.duration.coerceAtLeast(0); if (s == Player.STATE_ENDED) ended() }
            override fun onPlayWhenReadyChanged(p: Boolean, r: Int) { playing = p }
            override fun onPlayerError(e: PlaybackException) = failed()
        })
        load(first, null)
        ui.scope.launch { var last = System.currentTimeMillis(); while (isActive && !released) { delay(250); val n = System.currentTimeMillis(); tick(n - last); last = n } }
    }
    private var released = false; private var stalled = 0L; private var lastBuffered = 0L

    private fun load(want: String?, at: Long?) {
        job?.cancel(); error = null; busy = true; offer = null; refused.clear(); tried.clear(); retries = 0
        job = ui.scope.launch {
            val x = d ?: runCatching { ui.api.details(id) }.getOrElse { ensureActive(); error = ERR; busy = false; return@launch }.also { d = it }
            val p = ui.store.now.progress[id]; val e = want?.takeIf { it in x.episodes } ?: p?.ep?.takeIf { it in x.episodes } ?: x.episodes.firstOrNull()
            if (e == null) { error = "Серий пока нет"; busy = false; return@launch }
            ep = e; pos = 0; dur = 0; voices = voices(x.videos, e)
            val v = pickVoice(voices, ui.store.now.dub[id], set.voice)
            if (v == null) { error = "Для этой серии нет плеера, который умеет открывать приложение"; busy = false; return@launch }
            start(v, at ?: if (p?.ep == e && p.part < DONE) p.pos else 0L)
        }
    }

    /** Пробует выбранную озвучку, потом её же у другого источника, потом остальные. */
    private suspend fun start(v: Video, at: Long, play: Boolean = true) {
        busy = true; error = null
        val all = d!!.videos.filter { it.ep == ep && it.supported() }
        val queue = (listOf(v) + all.filter { it.dub == v.dub } + voices).distinctBy { it.id }.filter { it.id !in tried }.take(5)
        for (x in queue) {
            tried += x.id
            val s = runCatching { ui.app.streams.resolve(x) }.getOrNull()
            // Серию уже переключили: отменённая загрузка не должна показывать ошибку поверх новой
            currentCoroutineContext().ensureActive(); if (s == null) continue
            if (x.dub != v.dub) ui.say("Озвучка ${v.dub} не открылась, включена ${x.dub}")
            video = x; stream = s; run(s, s.pick(want), at, play); return
        }
        exo.stop(); busy = false; error = "Не получилось открыть видео. Попробуйте другую озвучку или повторите позже."
    }

    private fun run(s: Stream, q: Int, at: Long, play: Boolean = true) {
        quality = q; pos = at; stalled = 0
        exo.setMediaItem(MediaItem.Builder().setUri(s.urls.getValue(q)).setMimeType(if (s.hls) MimeTypes.APPLICATION_M3U8 else MimeTypes.VIDEO_MP4).build(), at); exo.setPlaybackSpeed(speed); exo.prepare(); exo.playWhenReady = play
    }

    private fun failed() {
        val v = video ?: return; val s = stream ?: return; val at = seekTo ?: pos; val play = exo.playWhenReady; busy = true; stalled = 0; retries++; good = 0
        android.util.Log.w("YAnimeTV", "Обрыв ${v.player} ${v.dub}, попытка $retries")
        job?.cancel()
        // 1: тот же адрес, балансировщик выдаст другой сервер; 2: новая ссылка; дальше другой источник или озвучка
        if (retries == 1) run(s, quality, at, play) else job = ui.scope.launch { if (retries == 2) tried.remove(v.id); start(v, at, play) }
    }

    fun retry() { tried.clear(); retries = 0; val v = video; if (d == null || v == null) load(ep.ifEmpty { null }, null) else { job?.cancel(); job = ui.scope.launch { start(v, pos) } } }
    fun voice(v: Video) { ui.store.setDub(id, v.dub); if (v.dub == video?.dub && error == null) return; tried.clear(); retries = 0; val at = pos; job?.cancel(); job = ui.scope.launch { start(v, at) } }
    fun quality(q: Int) { want = q; val s = stream ?: return; if (q != quality) run(s, q, pos) }
    fun speed(x: Float) { speed = x; exo.setPlaybackSpeed(x) }
    fun toggle() { exo.playWhenReady = !exo.playWhenReady; if (!exo.playWhenReady) save() }
    fun episode(e: String?) { if (e == null) return; save(); load(e, null) }

    fun seek(dir: Int, repeat: Int) {
        if (dur <= 0) return; val k = 1 + minOf(repeat / 6, 8)
        val t = ((seekTo ?: pos) + dir * set.step * 1000L * k).coerceIn(0, dur - 1000); seekTo = t; refused.clear(); countdown = 0f
        seekJob?.cancel(); seekJob = ui.scope.launch { delay(420); exo.seekTo(t); pos = t; delay(500); seekTo = null }
    }

    private fun tick(ms: Long) {
        if (error != null) return
        // Сервер может принять соединение и замолчать: ExoPlayer тогда ждёт бесконечно
        if (exo.playbackState == Player.STATE_BUFFERING && exo.bufferedPosition <= lastBuffered) { stalled += ms; if (stalled > 7000) { failed(); return } } else stalled = 0
        lastBuffered = exo.bufferedPosition
        if (exo.playbackState == Player.STATE_READY || exo.playbackState == Player.STATE_ENDED) { if (seekTo == null) pos = exo.currentPosition; dur = exo.duration.coerceAtLeast(0) }
        if (exo.isPlaying) { watched += ms; savedAt += ms; good += ms; if (good > 15_000) retries = 0; if (savedAt > 10_000) save() }
        val v = video ?: return; if (dur <= 0 || seekTo != null) return
        val sec = (pos / 1000).toInt(); val op = v.opening; val end = endingOf(v, (dur / 1000).toInt())
        val inOp = op != null && sec in op.start until op.end - 2; val inEnd = sec >= end.start && next != null
        when {
            inOp && "op" !in refused && set.opening != "off" -> if (set.opening == "auto") { refused += "op"; exo.seekTo(op!!.end * 1000L); ui.say("Опенинг пропущен") } else offer = "op"
            inEnd && "next" !in refused && set.ending != "off" -> if (set.ending == "auto" && hasEnding(v, (dur / 1000).toInt())) { ui.say("Эндинг пропущен"); goNext() } else { offer = "next"; if (set.autonext && exo.isPlaying) { countdown += ms / 8000f; if (countdown >= 1f) goNext() } }
            else -> { offer = null; countdown = 0f }
        }
    }

    fun skipOpening() { video?.opening?.let { refused += "op"; offer = null; exo.seekTo(it.end * 1000L); pos = it.end * 1000L } }
    fun stay() { refused += "next"; offer = null; countdown = 0f }
    /** Переход с титров считает серию досмотренной. */
    fun goNext() { val n = next ?: return; countdown = 0f; save(done = true); load(n, 0) }
    private fun ended() { val n = next; if (n != null && set.autonext) goNext() else { save(done = true); finished = true } }

    fun save(done: Boolean = false) {
        val x = d ?: return; if (dur <= 0 || ep.isEmpty() || !done && pos < 5000) return
        val a = x.anime; ui.store.save(nextProgress(ui.store.now.progress[id], a, x.episodes, ep, if (done) dur else pos, dur, System.currentTimeMillis()), watched); watched = 0; savedAt = 0
    }
    fun pause() { exo.playWhenReady = false; save() }
    fun release() { save(); released = true; job?.cancel(); seekJob?.cancel(); exo.release() }
}

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(ui: Ui, id: Int, first: String?) {
    val l = LocalLook.current; val page = LocalPage.current; val vm = remember { PlayerVm(ui, id, first) }
    var shown by remember { mutableStateOf(true) }; var panel by remember { mutableStateOf<String?>(null) }; var target by remember { mutableStateOf("pp") }; var touched by remember { mutableLongStateOf(0L) }
    val root = remember { FocusRequester() }; val offer = vm.offer; val err = vm.error != null; val visible = shown || err || panel != null
    fun leave() { ui.back() }
    DisposableEffect(Unit) { onDispose { vm.release() } }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) { val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) vm.pause() }; owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) } }
    val view = LocalView.current; val awake = vm.playing && !err; DisposableEffect(awake) { view.keepScreenOn = awake; onDispose { view.keepScreenOn = false } }
    LaunchedEffect(vm.finished) { if (vm.finished) leave() }
    LaunchedEffect(visible, panel, offer, err) {
        withFrameNanos { }; withFrameNanos { }
        when { panel != null -> page.focus("sel") || page.focus("opt:0"); err -> page.focus("retry"); offer != null && !shown -> page.focus("offer"); shown -> { page.focus(target) || page.focus("pp"); target = "pp" }; else -> runCatching { root.requestFocus() } }
    }
    LaunchedEffect(shown, panel, vm.playing, vm.busy, touched, err) { if (shown && panel == null && vm.playing && !vm.busy && !err) { delay(4500); shown = false } }
    BackHandler { when { panel != null -> { target = "panel:$panel"; panel = null }; shown && vm.playing && !err && !vm.busy -> shown = false; else -> leave() } }

    Box(Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent { e ->
        val n = e.nativeKeyEvent; val down = n.action == KeyEvent.ACTION_DOWN; if (down) touched = n.eventTime
        when (n.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> { if (down && n.repeatCount == 0) vm.toggle(); return@onPreviewKeyEvent true }
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_CHANNEL_UP -> { if (down) vm.episode(vm.next); return@onPreviewKeyEvent true }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_CHANNEL_DOWN -> { if (down) vm.episode(vm.prev); return@onPreviewKeyEvent true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { if (down) vm.seek(1, n.repeatCount); return@onPreviewKeyEvent true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { if (down) vm.seek(-1, n.repeatCount); return@onPreviewKeyEvent true }
        }
        if (visible) return@onPreviewKeyEvent false
        when (n.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (offer == "next") false else { if (down) vm.seek(if (n.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1, n.repeatCount); true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> if (offer != null) false else { if (!down) { vm.toggle(); shown = true }; true }
            KeyEvent.KEYCODE_DPAD_UP -> { if (down) shown = true; true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { if (down) { target = if (vm.d?.anime?.isMovie == true) "panel:dub" else "panel:eps"; shown = true }; true }
            else -> false
        }
    }) {
        AndroidView({ c -> PlayerView(c).apply { useController = false; player = vm.exo; isFocusable = false; descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS; setShutterBackgroundColor(android.graphics.Color.BLACK) } }, Modifier.fillMaxSize(), onRelease = { it.player = null })
        Box(Modifier.size(1.dp).focusRequester(root).focusable())
        if (vm.busy && !err) Dots(Modifier.align(Alignment.Center), Color.White)
        if (l.manga && !vm.playing && panel == null && !err && !vm.busy) Outlined("Пауза", 88.sp, if (l.theme == "night") Color.White else l.bg, Modifier.align(Alignment.Center).offset(y = (-40).dp).graphicsLayer { rotationZ = -7f })
        AnimatedVisibility(vm.seekTo != null && !visible, Modifier.align(Alignment.Center), fadeIn(), fadeOut()) { T(clock(vm.seekTo ?: vm.pos), 44.sp, color = Color.White, w = FontWeight.Bold, head = true) }
        AnimatedVisibility(visible, Modifier.fillMaxSize(), fadeIn(), fadeOut()) { Controls(ui, vm, panel, { p -> target = "panel:$panel"; panel = p }) }
        if (offer != null && panel == null && !err) Row(Modifier.align(Alignment.BottomEnd).padding(end = 34.dp, bottom = if (visible) 136.dp else 40.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
            if (offer == "op") Offer("Пропустить опенинг", 0f, "offer") { vm.skipOpening() }
            else { Column(Modifier.background(Color(0xCC000000), RoundedCornerShape(l.r)).padding(horizontal = 12.dp, vertical = 5.dp)) { T("Дальше", 10.sp, color = Color.White); T("Серия ${vm.next}", 13.sp, color = Color.White, w = FontWeight.Bold) }; Offer("Включить", vm.countdown, "offer") { vm.goNext() }; Offer("Досмотреть титры", 0f, "stay") { vm.stay() } }
        }
    }
}

@Composable
private fun Offer(text: String, part: Float, key: String, onClick: () -> Unit) { val l = LocalLook.current
    Tap(onClick, key = key) { on -> Box(Modifier.height(36.dp).background(if (on) (if (l.manga) l.acc else Color.White) else Color(0xCC000000), RoundedCornerShape(l.r)).then(if (l.manga) Modifier.border(2.5.dp, Color(0xFF121014)) else Modifier).drawBehind { if (part > 0) drawRect(Color.Black.copy(.18f), size = Size(size.width * part, size.height)) }.padding(horizontal = 16.dp), Alignment.Center) { T(text, 12.5.sp, color = if (on && !l.manga) Color(0xFF111111) else Color.White, w = FontWeight.Bold) } }
}

@Composable
private fun Controls(ui: Ui, vm: PlayerVm, panel: String?, open: (String?) -> Unit) {
    val l = LocalLook.current; val a = vm.d?.anime; val movie = a?.isMovie == true; val ink = Color(0xFF121014)
    Box(Modifier.fillMaxSize().drawBehind { drawRect(Brush.verticalGradient(0f to Color(0xB0000000), .24f to Color.Transparent, .52f to Color.Transparent, 1f to Color(0xEE000000))) }) {
        val end = Calendar.getInstance().apply { timeInMillis += ((vm.dur - vm.pos) / vm.speed).toLong() }; val ends = "%02d:%02d".format(end.get(Calendar.HOUR_OF_DAY), end.get(Calendar.MINUTE))
        if (l.manga) { Row(Modifier.padding(start = 26.dp, top = 22.dp, end = 160.dp), verticalAlignment = Alignment.CenterVertically) { T(a?.title.orEmpty(), 15.sp, Modifier.weight(1f, false).background(Color.White).border(2.5.dp, ink).padding(horizontal = 13.dp, vertical = 7.dp), ink, head = true, lines = 1); if (!movie && vm.ep.isNotEmpty()) T(vm.ep, 23.sp, Modifier.graphicsLayer { rotationZ = 4f }.background(l.acc).border(2.5.dp, ink).padding(horizontal = 10.dp, vertical = 3.dp), Color.White, head = true, line = 1.15f) }
            if (vm.dur > 0) T("До $ends", 11.5.sp, Modifier.align(Alignment.TopEnd).padding(26.dp).background(ink).padding(horizontal = 10.dp, vertical = 5.dp), Color.White, FontWeight.SemiBold)
        } else Row(Modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 26.dp), Arrangement.SpaceBetween) { Column(Modifier.weight(1f)) { T(a?.title.orEmpty(), 19.sp, color = Color.White, w = FontWeight.Bold, head = true, lines = 1); T(listOf(if (movie || vm.ep.isEmpty()) "" else "Серия ${vm.ep}", vm.video?.dub.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · "), 12.sp, color = Color.White.copy(.8f)) }; if (vm.dur > 0) T("Закончится в $ends", 12.sp, color = Color.White.copy(.8f)) }

        if (vm.error != null && panel == null) Column(Modifier.align(Alignment.Center).width(480.dp).background(if (l.manga) Color.White else Color(0xF01B1A1E), RoundedCornerShape(l.r)).then(if (l.manga) Modifier.border(3.dp, ink) else Modifier).padding(24.dp), Arrangement.spacedBy(16.dp)) {
            T(vm.error!!, 14.sp, color = if (l.manga) ink else Color.White); Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) { Btn("Повторить", { vm.retry() }, main = true, key = "retry"); if (vm.voices.size > 1) Btn("Другая озвучка", { open("dub") }, key = "panel:dub"); if (vm.next != null) Btn("Следующая серия", { vm.episode(vm.next) }, key = "enext") }
        }
        if (vm.error == null) Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = if (l.manga) 26.dp else 36.dp, end = if (l.manga) 26.dp else 36.dp, bottom = 22.dp).graphicsLayer { alpha = if (panel == "eps" && !l.manga) 0f else 1f }) {
            Timeline(vm); Spacer(Modifier.height(9.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                Ctl(if (vm.playing) Ic.Pause else Ic.Play, "", "pp") { vm.toggle() }
                if (!movie) { Ctl(Ic.Prev, "", "prev") { if (vm.prev != null) vm.episode(vm.prev) else ui.say("Это первая серия") }; Ctl(Ic.Next, "", "next") { if (vm.next != null) vm.episode(vm.next) else ui.say("Это последняя вышедшая серия") } }
                val items = listOfNotNull(if (movie) null else Triple("eps", Ic.List, "Серии"), Triple("dub", Ic.Mic, cut(vm.video?.dub ?: "Озвучка", 18)), Triple("q", Ic.Hd, if (vm.quality > 0) "${vm.quality}p" else "Качество"), Triple("sp", Ic.Speed, SPEEDS.firstOrNull { it.first == vm.speed }?.second ?: "${vm.speed}×"))
                items.forEach { (k, i, t) -> Box { Ctl(i, t, "panel:$k") { open(k) }; if (l.manga && panel == k) Box(Modifier.above()) { Bubble(vm, k) { open(null) } } } }
            }
        }
        if (!l.manga && panel != null) { if (panel == "eps") EpStrip(vm) { open(null) } else Column(Modifier.align(Alignment.CenterEnd).width(290.dp).fillMaxHeight().background(if (l.theme == "day") Color(0xFF1B1A1E) else l.sheet).padding(20.dp).trap()) { T(NAMES.getValue(panel), 17.sp, color = Color.White, w = FontWeight.Bold, head = true); Spacer(Modifier.height(12.dp)); Options(vm, panel, 440) { open(null) } } }
    }
}

private val NAMES = mapOf("eps" to "Какая серия?", "dub" to "Озвучка", "q" to "Качество", "sp" to "Скорость")

/** Кладёт окно над своей кнопкой, не раздвигая ряд. */
private fun Modifier.above() = layout { m, c -> val p = m.measure(androidx.compose.ui.unit.Constraints()); layout(0, 0) { p.place(0, -p.height - 12.dp.roundToPx()) } }

@Composable
private fun Ctl(i: Ic, t: String, key: String, onClick: () -> Unit) { val l = LocalLook.current; val ink = Color(0xFF121014)
    Tap(onClick, key = key) { on ->
        val fg = if (l.manga) (if (on) Color.White else ink) else if (on) Color(0xFF111111) else Color.White; val round = RoundedCornerShape(if (l.manga) 0.dp else 20.dp)
        Row(Modifier.offset(y = if (l.manga && on) (-3).dp else 0.dp).height(36.dp).background(if (l.manga) (if (on) l.acc else Color.White) else if (on) Color.White else Color.White.copy(if (key == "pp") .2f else 0f), round).then(if (l.manga) Modifier.border(2.5.dp, ink) else Modifier).padding(horizontal = if (t.isEmpty()) 12.dp else 13.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Icon(i, fg, 15.dp); if (t.isNotEmpty()) T(t, 11.5.sp, color = fg, w = FontWeight.SemiBold, lines = 1) }
    }
}

@Composable
private fun Timeline(vm: PlayerVm) {
    val l = LocalLook.current; val pos = vm.seekTo ?: vm.pos; val k = if (vm.dur > 0) (pos.toFloat() / vm.dur).coerceIn(0f, 1f) else 0f; val sec = vm.dur / 1000f; val acc = l.acc; val ink = Color(0xFF121014)
    val marks = listOfNotNull(vm.video?.opening, vm.video?.takeIf { hasEnding(it, sec.toInt()) }?.ending)
    Tap({ vm.toggle() }, Modifier.fillMaxWidth().onPreviewKeyEvent { e -> val n = e.nativeKeyEvent; if (n.keyCode == KeyEvent.KEYCODE_DPAD_LEFT || n.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) { if (n.action == KeyEvent.ACTION_DOWN) vm.seek(if (n.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1, n.repeatCount); true } else false }, "tl") { on ->
        if (l.manga) Box(Modifier.fillMaxWidth().height(28.dp).background(Color.White).border(if (on) 4.dp else 2.5.dp, if (on) l.bg.takeIf { l.theme != "night" } ?: Color(0xFFFFD21F) else ink).padding(2.5.dp).drawBehind {
            drawRect(acc, size = Size(size.width * k, size.height)); if (sec > 0) marks.forEach { m -> drawRect(ink.copy(.28f), Offset(size.width * m.start / sec, 0f), Size(size.width * (m.end - m.start) / sec, size.height)) }
        }) { T(clock(pos), 11.5.sp, Modifier.align(Alignment.CenterStart).padding(start = 7.dp).background(Color.White).padding(horizontal = 4.dp), ink, FontWeight.Bold, line = 1.2f); T("−" + clock(vm.dur - pos), 11.5.sp, Modifier.align(Alignment.CenterEnd).padding(end = 7.dp).background(Color.White).padding(horizontal = 4.dp), ink, FontWeight.Bold, line = 1.2f) }
        else Column {
            Box(Modifier.fillMaxWidth().height(16.dp).drawBehind {
                val h = (if (on) 7 else 4).dp.toPx(); val y = (size.height - h) / 2; val r = androidx.compose.ui.geometry.CornerRadius(h / 2); drawRoundRect(Color.White.copy(.28f), Offset(0f, y), Size(size.width, h), r)
                if (sec > 0) marks.forEach { m -> drawRect(Color.White.copy(.4f), Offset(size.width * m.start / sec, y), Size(size.width * (m.end - m.start) / sec, h)) }
                drawRoundRect(acc, Offset(0f, y), Size(size.width * k, h), r); if (on) drawCircle(Color.White, 8.dp.toPx(), Offset(size.width * k, size.height / 2))
            })
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { T(clock(pos), 11.5.sp, color = Color.White); T("−" + clock(vm.dur - pos), 11.5.sp, color = Color.White) }
        }
    }
}

@Composable
private fun Options(vm: PlayerVm, k: String, max: Int, close: () -> Unit) {
    val l = LocalLook.current; val ink = Color(0xFF121014)
    class O(val t: String, val s: String, val sel: Boolean, val f: () -> Unit)
    val total = vm.d?.episodes?.size ?: 0
    val list = when (k) {
        "dub" -> vm.voices.map { v -> val n = vm.d!!.videos.filter { it.dub == v.dub && it.supported() }.distinctBy { it.ep }.size; O(v.dub, v.kind.label + if (total > 1) " · $n из $total" else "", v.dub == vm.video?.dub) { vm.voice(v) } }
        "q" -> vm.stream?.urls?.keys?.sortedDescending().orEmpty().map { q -> O("${q}p", when { q >= 1080 -> "Для большого экрана"; q >= 720 -> "Если 1080p подтормаживает"; q >= 480 -> "Медленный интернет"; else -> "Экономия трафика" }, q == vm.quality) { vm.quality(q) } }
        else -> SPEEDS.map { (s, n) -> O(n, if (s == 1f) "Обычная" else "Серия за ${(vm.dur / s / 60000).toInt()} мин", s == vm.speed) { vm.speed(s) } }
    }
    val st = rememberLazyListState((list.indexOfFirst { it.sel } - 2).coerceAtLeast(0))
    KeepInView(.2f) { LazyColumn(Modifier.heightIn(max = max.dp), st, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        itemsIndexed(list) { i, o -> Tap({ o.f(); close() }, Modifier.fillMaxWidth(), if (o.sel) "sel" else "opt:$i") { on ->
            val fg = if (l.manga) (if (on || o.sel) Color.White else ink) else if (on) Color(0xFF111111) else Color.White
            Column(Modifier.fillMaxWidth().background(if (l.manga) (if (on) l.acc else if (o.sel) ink else Color.White) else if (on) Color.White else Color.Transparent, RoundedCornerShape(l.r)).then(if (l.manga) Modifier.border(2.dp, ink) else if (o.sel && !on) Modifier.border(1.5.dp, l.acc, RoundedCornerShape(l.r)) else Modifier).padding(horizontal = 12.dp, vertical = 6.dp)) { T(o.t, 12.5.sp, color = fg, w = FontWeight.SemiBold, lines = 1); T(o.s, 10.sp, color = fg.copy(.85f), lines = 1) }
        } }
    } }
}

@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Bubble(vm: PlayerVm, k: String, close: () -> Unit) {
    val ink = Color(0xFF121014); val shape = RoundedCornerShape(15.dp)
    Column(Modifier.width(290.dp).background(Color.White, shape).border(2.5.dp, ink, shape).padding(13.dp).trap()) {
        T(if (k == "dub") "Кто говорит?" else NAMES.getValue(k), 15.sp, color = ink, head = true); Spacer(Modifier.height(8.dp))
        if (k != "eps") Options(vm, k, 270, close)
        else KeepInView(.2f) { Column(Modifier.heightIn(max = 270.dp).verticalScroll(rememberScrollState()).padding(4.dp)) { FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { val e = vm.d?.episodes.orEmpty(); val i = e.indexOf(vm.ep)
            // Длинные сериалы: в пузыре соседние серии, весь список есть в карточке
            e.subList(maxOf(0, i - 30), minOf(e.size, i + 50)).forEach { x -> BubbleNum(x, x == vm.ep) { vm.episode(x); close() } } } } }
    }
}
@Composable
private fun BubbleNum(ep: String, cur: Boolean, onClick: () -> Unit) { val l = LocalLook.current; val ink = Color(0xFF121014)
    Tap(onClick, key = if (cur) "sel" else "e:$ep") { on -> Box(Modifier.graphicsLayer { if (on) { scaleX = 1.12f; scaleY = 1.12f } }.widthIn(min = 38.dp).height(38.dp).background(if (on) l.acc else if (cur) ink else Color.White).border(2.dp, ink).padding(horizontal = 5.dp), Alignment.Center) { T(ep, 13.sp, color = if (on || cur) Color.White else ink, head = true) } }
}

@Composable
private fun BoxScope.EpStrip(vm: PlayerVm, close: () -> Unit) {
    val d = vm.d ?: return; val l = LocalLook.current; val start = d.episodes.indexOf(vm.ep).coerceAtLeast(0)
    Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(bottom = 26.dp).trap()) {
        T("Серии", 17.sp, Modifier.padding(start = 36.dp, bottom = 10.dp), Color.White, FontWeight.Bold, head = true)
        Strip(d.episodes, 36.dp, 11.dp, start, bleed = true) { i, ep, mod, f -> val cur = ep == vm.ep
            Tap({ if (cur) close() else { vm.episode(ep); close() } }, mod.width(170.dp), if (cur) "sel" else "e:$ep", onFocus = f) { on -> Column {
                Box(Modifier.fillMaxWidth().aspectRatio(16 / 9f).then(if (on) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp)) else Modifier).padding(if (on) 4.dp else 0.dp).clip(RoundedCornerShape(6.dp)).background(Color.DarkGray)) { Img(d.shot(ep) ?: d.shots.getOrNull(i % maxOf(1, d.shots.size))?.second, Modifier.fillMaxSize(), d.anime.poster, top = true) }
                Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(6.dp)) { T("Серия $ep", 11.5.sp, color = Color.White, w = FontWeight.SemiBold); if (cur) T("идёт сейчас", 11.5.sp, color = l.acc) }
            } }
        }
    }
}
