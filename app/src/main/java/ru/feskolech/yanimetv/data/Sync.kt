package ru.feskolech.yanimetv.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/** Вход в YummyAnime. Пароль нигде не хранится, только токен. */
@Serializable
data class Account(val id: Int, val name: String, val avatar: String = "", val token: String, val refreshedAt: Long = 0)

/** Неотправленный просмотр: где остановились, длина и какие секунды посмотрели (сервер их складывает, поэтому каждая уходит один раз). */
@Serializable
data class WatchOp(val time: Int, val dur: Int, val times: List<Int> = emptyList(), val date: Long = 0)

/** [check] — досмотрены на другом устройстве, следующая серия ещё не найдена. [owner] — чьи избранное и история лежат на устройстве; [merge] — после входа местные данные ещё не объединены с аккаунтом. */
@Serializable
data class SyncState(
    val account: Account? = null, val owner: Int = 0, val merge: Boolean = false, val expired: Boolean = false,
    val favOps: Map<Int, Boolean> = emptyMap(), val watchOps: Map<Long, WatchOp> = emptyMap(), val check: List<Int> = emptyList(), val syncedAt: Long = 0,
)

sealed interface LoginResult {
    data object Ok : LoginResult
    data object Captcha : LoginResult
    /** Сервер отказал: [say] его словами, [account] значит, что дело в почте или пароле. */
    data class Refused(val say: String, val account: Boolean) : LoginResult
    /** Ответа нет или он непонятен; [why] помогает разобраться по фотографии экрана. */
    data class Offline(val why: String) : LoginResult
}

private const val HISTORY_PAGE = 100
private const val DAY = 24 * 3600_000L

/**
 * Избранное и история аккаунта. Всё работает и без сети: изменения сразу видны на экране, копятся в очереди и уходят, когда получится.
 * Очередь переживает перезапуск, токен лежит в том же файле, отдельно от остальных данных.
 */
@OptIn(FlowPreview::class)
class Sync(private val api: Api, private val store: Store, private val file: File, private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO), private val log: (String) -> Unit = {}, private val clock: () -> Long = System::currentTimeMillis) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
    private val flow = MutableStateFlow(runCatching { json.decodeFromString<SyncState>(file.readText()) }.getOrDefault(SyncState()))
    val state: StateFlow<SyncState> = flow
    private val working = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = working
    private val lock = Mutex()
    private val kicks = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch { flow.drop(1).debounce(400).collect { write() } }
        // Каждая неудача ждёт вдвое дольше: повторы тоже расходуют общий лимит
        scope.launch { var wait = 30_000L; for (x in kicks) { delay(1000); if (flow.value.expired) continue; if (guarded { push() }) wait = 30_000L else if (!flow.value.expired) { delay(wait); wait = minOf(wait * 2, 30 * 60_000L); kicks.trySend(Unit) } } }
    }

    @Synchronized private fun write() { val t = File(file.path + ".tmp"); t.writeText(json.encodeToString(flow.value)); if (!t.renameTo(file)) { file.delete(); t.renameTo(file) } }
    fun flush() = runCatching { write() }

    suspend fun login(mail: String, password: String, captcha: String? = null): LoginResult {
        var token = ""
        val acc = try {
            token = api.login(mail, password, captcha); api.profile(token)
        } catch (e: HttpError) {
            log("вход: ${if (token.isEmpty()) "login" else "profile"} ${e.code}, ошибка ${e.kind}: ${e.say}")
            return when {
                token.isNotEmpty() -> LoginResult.Offline("профиль ${e.code}")
                e.captcha -> LoginResult.Captcha
                e.code == 429 || e.kind == 6 -> LoginResult.Refused(e.say.ifEmpty { "Слишком много попыток входа. Подождите несколько минут." }, false)
                e.code in 400..499 -> LoginResult.Refused(e.say.ifEmpty { "Неверная почта или пароль" }, true)
                else -> LoginResult.Offline("${e.code}")
            }
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { log("вход: $e"); return LoginResult.Offline(e.javaClass.simpleName) }
        val foreign = flow.value.owner.let { it != 0 && it != acc.id }
        // На устройстве списки другого человека: в новый аккаунт они попасть не должны
        if (foreign) store.update { it.copy(fav = emptyList(), progress = emptyMap(), watchedMs = 0) }
        flow.update { s -> SyncState(acc, acc.id, true, favOps = if (foreign) emptyMap() else s.favOps, watchOps = if (foreign) emptyMap() else s.watchOps) }
        flush(); scope.launch { sync() }
        return LoginResult.Ok
    }

    /** Списки остаются на устройстве. */
    fun logout() { val t = flow.value.account?.token; flow.update { SyncState(owner = it.owner) }; flush(); if (t != null) scope.launch { runCatching { api.logout(t) } } }

    fun fav(id: Int, on: Boolean) { if (flow.value.account == null) return; flow.update { it.copy(favOps = it.favOps + (id to on)) }; kicks.trySend(Unit) }

    @Volatile private var sentAt = 0L
    /** Позиция всегда ложится в очередь, а уходит, только если с прошлой отправки прошло [gap]: лимит запросов один на всех. */
    fun watched(video: Long, sec: Int, dur: Int, seconds: Collection<Int>, gap: Long = 0, at: Long = clock() / 1000) {
        if (flow.value.account == null || video <= 0 || dur < 30 || sec < 30) return
        flow.update { s -> val old = s.watchOps[video]; s.copy(watchOps = s.watchOps + (video to WatchOp(sec.coerceIn(0, dur - 10), dur, (old?.times.orEmpty() + seconds).distinct().sorted(), at))) }
        if (clock() - sentAt >= gap) { sentAt = clock(); kicks.trySend(Unit) }
    }

    /** Приложение вышло на экран: подтянуть то, что смотрели на других устройствах. */
    fun resume() { val s = flow.value; if (s.account != null && !s.expired && System.currentTimeMillis() - s.syncedAt > 10 * 60_000) scope.launch { sync() } }

    suspend fun sync(): Boolean {
        if (flow.value.account == null) return false
        working.value = true
        return try { guarded { refresh(); push(); pull(); push(); flow.update { it.copy(syncedAt = System.currentTimeMillis()) } } } finally { working.value = false }
    }

    private suspend fun guarded(f: suspend () -> Unit): Boolean = lock.withLock {
        try { f(); true } catch (e: HttpError) { log("Синхронизация: ${e.message}"); if (e.code == 401) flow.update { it.copy(expired = it.account != null) }; false }
        catch (e: IOException) { log("Синхронизация: $e"); false } catch (e: IllegalArgumentException) { log("Синхронизация: непонятный ответ"); false }
    }

    private suspend fun refresh() {
        val a = flow.value.account ?: return; if (System.currentTimeMillis() - a.refreshedAt < 2 * DAY) return
        val t = api.refresh(a.token); flow.update { s -> if (s.account?.id == a.id) s.copy(account = s.account.copy(token = t, refreshedAt = System.currentTimeMillis())) else s }
    }

    /** Ошибка самого запроса (тайтл удалён, видео пропало) не должна навсегда запирать очередь. */
    private suspend fun send(f: suspend () -> Unit) = try { f() } catch (e: HttpError) { if (e.code !in 400..499 || e.code in listOf(401, 408, 425, 429)) throw e else Unit }

    private suspend fun push() {
        while (true) {
            val s = flow.value; val t = s.account?.token ?: return
            val f = s.favOps.entries.firstOrNull()
            if (f != null) { send { api.fav(t, f.key, f.value) }; flow.update { if (it.favOps[f.key] == f.value) it.copy(favOps = it.favOps - f.key) else it }; continue }
            // От старых к новым: сервер ставит время записи сам, и последней должна стать последняя серия
            val (id, op) = s.watchOps.minByOrNull { it.value.date } ?: return
            send { api.watched(t, id, op) }
            flow.update { n -> val now = n.watchOps[id]; when (now) { null -> n; op -> n.copy(watchOps = n.watchOps - id); else -> n.copy(watchOps = n.watchOps + (id to now.copy(times = now.times - op.times.toSet()))) } }
        }
    }

    private suspend fun pull() {
        val acc = flow.value.account ?: return; val first = flow.value.merge
        val favs = api.favs(acc.token, acc.id); val history = ArrayList<Watched>()
        for (i in 0 until if (first) 5 else 1) { val p = api.history(acc.token, i * HISTORY_PAGE, HISTORY_PAGE); history += p.second; if (p.first < HISTORY_PAGE) break }
        if (flow.value.account?.id != acc.id) return
        if (first) { val have = favs.map { it.id }.toSet(); flow.update { s -> s.copy(favOps = store.now.fav.filter { it.id !in have }.associate { it.id to true } + s.favOps) } }
        val before = store.now.progress
        store.update { it.copy(fav = mergeFav(it.fav, favs, flow.value.favOps), progress = mergeHistory(it.progress, history)) }
        enrich(store.now.progress.filter { (k, v) -> before[k]?.at != v.at }.values.sortedByDescending { it.at })
        if (first) { upload(history.map { it.anime.id }.toSet()); flow.update { it.copy(merge = false) } }
    }

    /** В истории с сервера нет жанров, типа и числа серий: дозапрашиваем, а у последних тайтлов ищем следующую серию. */
    private suspend fun enrich(fresh: List<Progress>) {
        fresh.map { it.anime.id }.chunked(50).forEach { ids -> val full = runCatching { api.byIds(ids) }.getOrDefault(emptyList()).associateBy { it.id }
            store.update { d -> d.copy(progress = d.progress.mapValues { (k, p) -> full[k]?.takeIf { k in ids }?.let { p.copy(anime = it) } ?: p }) } }
        flow.update { s -> s.copy(check = (fresh.filter { it.part >= DONE }.take(10).map { it.anime.id } + s.check).distinct()) }
        for (id in flow.value.check) {
            // Обрыв связи прервёт синхронизацию, и список дождётся следующей
            try { store.advance(id, api.details(id).episodes, show = true) } catch (e: HttpError) { if (e.code !in 400..499) throw e }
            flow.update { it.copy(check = it.check - id) }
        }
    }

    /** Первый вход: то, что смотрели на телевизоре без аккаунта, уходит в него. Тайтлы, которые там уже есть, не трогаем. */
    private suspend fun upload(known: Set<Int>) {
        val ops = LinkedHashMap<Long, WatchOp>()
        for (p in store.now.progress.values.filter { it.anime.id !in known }.sortedByDescending { it.at }.take(30)) {
            val d = try { api.details(p.anime.id) } catch (e: HttpError) { continue }
            fun op(ep: String, sec: Int?, shift: Int) { val v = d.videos.filter { it.ep == ep && it.duration > 30 }.let { l -> l.firstOrNull { it.dub == store.now.dub[p.anime.id] } ?: l.firstOrNull() } ?: return; ops[v.id] = WatchOp((sec ?: v.duration).coerceIn(0, v.duration - 10), v.duration, date = p.at / 1000 - shift) }
            p.seen.takeLast(100).asReversed().forEachIndexed { i, ep -> op(ep, null, i + 1) }
            if (p.ep !in p.seen && p.pos >= 30_000) op(p.ep, (p.pos / 1000).toInt(), 0)
        }
        flow.update { it.copy(watchOps = ops + it.watchOps) }
    }
}
