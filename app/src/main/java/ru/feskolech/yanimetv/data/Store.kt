package ru.feskolech.yanimetv.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class Settings(
    val style: String = "kino", val kinoTheme: String = "poster", val mangaTheme: String = "mag", val ui: Float = 1f, val menu: String = "names",
    val quality: Int = 1080, val voice: String = "any", val speed: Float = 1f, val step: Int = 10,
    val clock: String = "off", val opening: String = "button", val ending: String = "button", val autonext: Boolean = true,
    /** Филлеры: "mark" помечать, "skip" ещё и пропускать, "off" не трогать. */
    val filler: String = "mark", val shelf: Boolean = true,
)

@Serializable
data class Progress(val anime: Anime, val ep: String, val pos: Long = 0, val dur: Long = 0, val at: Long = 0, val seen: List<String> = emptyList(), val hidden: Boolean = false) {
    val part get() = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
}

@Serializable
data class SavedFilter(val name: String, val filter: Filter)

@Serializable
data class UserData(
    val settings: Settings = Settings(), val fav: List<Anime> = emptyList(), val progress: Map<Int, Progress> = emptyMap(), val dub: Map<Int, String> = emptyMap(),
    val remind: List<Anime> = emptyList(), val filters: List<SavedFilter> = emptyList(), val tab: String = "all", val tabs: Map<String, Filter> = emptyMap(), val watchedMs: Long = 0,
    /** Версия, о которой уже сказали: второй раз окно не показываем. */
    val told: String = "",
)

/** Всё, что хранит приложение, одним файлом JSON. Запись через временный файл, чтобы не потерять данные при обрыве питания. */
@OptIn(FlowPreview::class)
class Store(private val file: File, scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
    private val flow = MutableStateFlow(read())
    val data: StateFlow<UserData> = flow
    val now get() = flow.value

    init { scope.launch { flow.drop(1).debounce(400).collect { write(it) } } }

    private fun read() = runCatching { json.decodeFromString<UserData>(file.readText()) }.getOrDefault(UserData())
    @Synchronized private fun write(d: UserData) { val t = File(file.path + ".tmp"); t.writeText(json.encodeToString(d)); if (!t.renameTo(file)) { file.delete(); t.renameTo(file) } }
    fun flush() = runCatching { write(now) }

    fun update(f: (UserData) -> UserData) = flow.update(f)
    fun settings(f: (Settings) -> Settings) = update { it.copy(settings = f(it.settings)) }
    fun toggleFav(a: Anime): Boolean { val had = now.fav.any { it.id == a.id }; update { d -> d.copy(fav = if (had) d.fav.filter { it.id != a.id } else listOf(a) + d.fav) }; return !had }
    fun toggleRemind(a: Anime): Boolean { val had = now.remind.any { it.id == a.id }; update { d -> d.copy(remind = if (had) d.remind.filter { it.id != a.id } else d.remind + a) }; return !had }
    fun hide(id: Int) = update { d -> d.copy(progress = d.progress.mapValues { (k, v) -> if (k == id) v.copy(hidden = true) else v }) }
    fun advance(id: Int, eps: List<String>, show: Boolean = false) { val p = now.progress[id] ?: return; if (advance(p, eps, show) != p) update { d -> d.progress[id]?.let { d.copy(progress = d.progress + (id to advance(it, eps, show))) } ?: d } }
    fun setDub(id: Int, dub: String) = update { it.copy(dub = it.dub + (id to dub)) }
    fun save(p: Progress, watched: Long) = update { it.copy(progress = it.progress + (p.anime.id to p), watchedMs = it.watchedMs + watched) }
}
