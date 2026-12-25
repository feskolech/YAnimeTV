package ru.feskolech.yanimetv

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ru.feskolech.yanimetv.data.*
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

/** Вход и синхронизация на поддельном сервере: настоящий аккаунт тестам не нужен. */
class SyncTest {
    private val web = MockWebServer(); private val dir: File = Files.createTempDirectory("sync").toFile(); private val scope = CoroutineScope(Job() + Dispatchers.IO)
    private val seen = CopyOnWriteArrayList<Triple<String, String, String>>()
    @Volatile private var favs = "[]"; @Volatile private var history = "[]"; @Volatile private var broken = 0; @Volatile private var me = 7; @Volatile private var needCaptcha = false; @Volatile private var noDetails = false; @Volatile private var refuse: Pair<Int, String>? = null
    private lateinit var store: Store

    @Before fun start() {
        web.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path!!.substringBefore('?'); val body = request.body.readUtf8(); seen += Triple("${request.method} $path", body, request.getHeader("Authorization").orEmpty())
                fun ok(s: String) = MockResponse().setBody("""{"response":$s}""")
                fun err(c: Int) = MockResponse().setResponseCode(c).setBody("{}")
                if (broken != 0 && path != "/profile/login") return err(broken)
                return when {
                    path == "/profile/login" && refuse != null -> MockResponse().setResponseCode(refuse!!.first).setBody(refuse!!.second)
                    path == "/profile/login" -> if (needCaptcha && "recaptcha_response" !in body) err(420) else if ("\"right\"" in body) ok("""{"success":true,"token":"tok"}""") else err(401)
                    path == "/profile" -> ok("""{"id":$me,"nickname":"Зритель","avatars":{"big":"//img/a.webp"}}""")
                    path.endsWith("/lists/4") -> ok(favs)
                    path == "/video/watch-history" -> ok(history)
                    path == "/anime" -> ok("[]")
                    path.startsWith("/anime/") && request.method == "GET" -> if (noDetails) err(502) else ok("""{"anime_id":${path.substringAfterLast('/')},"title":"T","videos":[${(1..3).joinToString(",") { """{"video_id":${100 + it},"number":"$it","iframe_url":"//x","duration":1400,"data":{"dubbing":"Озвучка A","player":"Плеер Kodik"}}""" }}]}""")
                    else -> ok("true")
                }
            }
        }
        web.start(); store = Store(File(dir, "user.json"), scope)
    }
    @After fun stop() { scope.cancel(); web.shutdown(); dir.deleteRecursively() }

    private fun sync() = Sync(Api(OkHttpClient(), "app", web.url("").toString().trimEnd('/')), store, File(dir, "account.json"), scope)
    private suspend fun until(what: () -> Boolean) = withTimeout(8000) { while (!what()) delay(20) }
    private suspend fun signedIn() = sync().also { assertEquals(LoginResult.Ok, it.login("a@b", "right")); until { it.state.value.syncedAt > 0 } }
    private fun calls(p: String) = seen.filter { it.first == p }

    @Test fun loginAnswers() = runBlocking {
        val s = sync(); assertEquals(LoginResult.Refused("Неверная почта или пароль", true), s.login("a@b", "bad")); assertNull(s.state.value.account)
        needCaptcha = true; assertEquals(LoginResult.Captcha, s.login("a@b", "right")); assertEquals(LoginResult.Ok, s.login("a@b", "right", "cap")); assertEquals("Зритель", s.state.value.account?.name); assertEquals("https://img/a.webp", s.state.value.account?.avatar)
        s.flush(); assertFalse("пароль не должен попасть в файл", File(dir, "account.json").readText().contains("right"))
    }
    /** Тестер видел просто «не работает»: причину, которую назвал сервер, терять нельзя. */
    @Test fun loginSaysWhy() = runBlocking {
        val s = sync()
        refuse = 403 to """{"error":"Пользователь с таким логином не найден","error_code":2,"error_name":"UserNotFoundException"}"""; assertEquals(LoginResult.Refused("Пользователь с таким логином не найден", true), s.login("a@b", "x"))
        refuse = 403 to """{"error":"Error representing captcha error","error_code":5,"error_name":"CaptchaError"}"""; assertEquals(LoginResult.Captcha, s.login("a@b", "x"))
        refuse = 400 to """{"error":"Пройдите капчу"}"""; assertEquals(LoginResult.Captcha, s.login("a@b", "x"))
        refuse = 403 to """{"error":"Слишком часто","error_code":6}"""; assertEquals(LoginResult.Refused("Слишком часто", false), s.login("a@b", "x"))
        refuse = 502 to "<html>Bad gateway</html>"; assertEquals(LoginResult.Offline("502"), s.login("a@b", "x"))
        refuse = 200 to "<html>"; assertTrue(s.login("a@b", "x") is LoginResult.Offline)
        refuse = null; broken = 500; assertEquals(LoginResult.Offline("профиль 500"), s.login("a@b", "right")); assertNull(s.state.value.account)
    }
    @Test fun firstLoginJoinsFavourites() = runBlocking {
        store.toggleFav(Anime(1, "Моё")); favs = """[{"anime_id":2,"title":"С сайта","date":5}]"""
        signedIn(); assertEquals(setOf(1, 2), store.now.fav.map { it.id }.toSet()); assertEquals(1, calls("PUT /anime/1/list/fav").size); assertEquals("Bearer tok", calls("PUT /anime/1/list/fav")[0].third)
    }
    @Test fun laterServerWins() = runBlocking {
        store.toggleFav(Anime(1, "Моё")); favs = """[{"anime_id":1,"title":"Моё"}]"""; val s = signedIn()
        favs = "[]"; assertTrue(s.sync()); assertTrue("убрали на сайте", store.now.fav.isEmpty())
    }
    @Test fun offlineChangesWaitAndSurviveRestart() = runBlocking {
        val s = signedIn(); broken = 503; store.toggleFav(Anime(9, "Новое")); s.fav(9, true); assertFalse(s.sync()); assertEquals(listOf(9), store.now.fav.map { it.id }); s.flush()
        broken = 0; val again = sync(); assertEquals(mapOf(9 to true), again.state.value.favOps); assertTrue(again.sync()); assertTrue(again.state.value.favOps.isEmpty()); assertTrue(calls("PUT /anime/9/list/fav").isNotEmpty())
    }
    @Test fun brokenAnswerKeepsLists() = runBlocking { val s = signedIn(); store.toggleFav(Anime(3, "Моё")); favs = "null"; assertFalse(s.sync()); assertEquals(1, store.now.fav.size) }
    @Test fun expiredTokenKeepsQueue() = runBlocking { val s = signedIn(); broken = 401; s.fav(5, true); assertFalse(s.sync()); assertTrue(s.state.value.expired); assertEquals(mapOf(5 to true), s.state.value.favOps) }
    @Test fun missingTitleDoesNotBlockQueue() = runBlocking { val s = signedIn(); broken = 404; s.fav(5, true); s.sync(); assertTrue(s.state.value.favOps.isEmpty()) }
    @Test fun anotherPersonDoesNotGetMyLists() = runBlocking {
        store.toggleFav(Anime(1, "Моё")); val s = signedIn(); s.logout(); assertEquals("после выхода список остаётся", 1, store.now.fav.size)
        me = 8; seen.clear(); assertEquals(LoginResult.Ok, s.login("c@d", "right")); until { s.state.value.syncedAt > 0 }
        assertTrue(store.now.fav.isEmpty()); assertTrue(calls("PUT /anime/1/list/fav").isEmpty())
    }
    @Test fun secondsAreSentOnce() = runBlocking {
        val s = signedIn(); s.watched(55, 40, 1400, listOf(38, 39, 40)); until { s.state.value.watchOps.isEmpty() }; s.watched(55, 42, 1400, listOf(41, 42)); until { s.state.value.watchOps.isEmpty() }
        val b = calls("PUT /video/55").map { it.second }; assertEquals(2, b.size); assertTrue("[38,39,40]" in b[0]); assertTrue("[41,42]" in b[1])
    }
    @Test fun serverHistoryMovesToNextEpisode() = runBlocking {
        history = """[{"anime_id":4,"title":"T","ep_title":"1","end_time":1390,"duration":1400,"date":1000},{"anime_id":6,"title":"T","ep_title":"3","end_time":1390,"duration":1400,"date":900},{"anime_id":8,"title":"T","ep_title":"2","end_time":600,"duration":1400,"date":800}]"""
        signedIn(); val p = store.now.progress
        assertEquals("2", p[4]!!.ep); assertFalse(p[4]!!.hidden); assertEquals(listOf("1"), p[4]!!.seen); assertTrue("серии кончились", p[6]!!.hidden); assertEquals(600_000L, p[8]!!.pos)
    }
    @Test fun nextEpisodeIsFoundAfterFailure() = runBlocking {
        val s = signedIn(); history = """[{"anime_id":4,"title":"T","ep_title":"1","end_time":1390,"duration":1400,"date":1000}]"""
        noDetails = true; assertFalse(s.sync()); assertTrue(store.now.progress[4]!!.hidden); noDetails = false; assertTrue(s.sync()); assertEquals("2", store.now.progress[4]!!.ep); assertFalse(store.now.progress[4]!!.hidden)
    }
    @Test fun firstLoginUploadsHistory() = runBlocking {
        store.save(Progress(Anime(4, "T"), "2", 300_000, 1_400_000, 5_000_000, listOf("1")), 0); val s = signedIn(); until { s.state.value.watchOps.isEmpty() }
        assertTrue("\"time\":1390" in calls("PUT /video/101")[0].second); assertTrue("\"time\":300" in calls("PUT /video/102")[0].second)
    }

    @Test fun deadKodikNodesAreSkipped() = runBlocking {
        val n = java.util.concurrent.atomic.AtomicInteger(); val node = MockWebServer()
        node.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest): MockResponse {
            fun to(u: String) = MockResponse().setResponseCode(302).setHeader("Location", u)
            return when (request.path) { "/half" -> to(if (n.incrementAndGet() % 3 == 0) "/live.m3u8" else "http://127.0.0.1:1/x"); "/dead" -> to("http://127.0.0.1:1/x"); "/good" -> to("/live.m3u8"); else -> MockResponse().setBody("#EXTM3U") }
        } }
        node.start()
        try {
            val alive = node.url("/live.m3u8").toString(); val streams = Streams(OkHttpClient()); fun u(p: String) = node.url(p).toString()
            assertEquals("один из узлов живой", 720 to alive, streams.live(Stream(mapOf(720 to u("/half")), true), 720, other = false))
            val s = Stream(mapOf(720 to u("/dead"), 480 to u("/good"), 360 to u("/good")), true)
            assertEquals("ближайшее качество", 480 to alive, streams.live(s, 720, other = true)); assertNull("при ручной смене не подменяем", streams.live(s, 720, other = false))
        } finally { node.shutdown() }
    }

    /* правила объединения */
    private val a = Anime(1, "Т")
    private fun w(ep: String, sec: Int, at: Long) = Watched(a, ep, sec, 1400, at)
    @Test fun olderRemoteOnlyAddsSeen() { val p = Progress(a, "5", 100_000, 1_400_000, 9_000_000, listOf("4")); assertEquals(p.copy(seen = listOf("4", "3")), mergeHistory(mapOf(1 to p), listOf(w("3", 1390, 100)))[1]) }
    @Test fun newerRemoteWins() { val p = mergeHistory(mapOf(1 to Progress(a, "2", 100_000, 1_400_000, 1000)), listOf(w("7", 500, 100), w("6", 1390, 90)))[1]!!; assertEquals("7", p.ep); assertEquals(500_000L, p.pos); assertEquals(listOf("6"), p.seen) }
    @Test fun ownEchoKeepsHidden() { val p = Progress(a, "2", 100_000, 1_400_000, 1000, hidden = true); assertEquals(p, mergeHistory(mapOf(1 to p), listOf(w("2", 104, 100)))[1]); val q = Progress(a, "3", 0, 0, 1000, listOf("2")); assertEquals(q, mergeHistory(mapOf(1 to q), listOf(w("2", 1390, 100)))[1]) }
    @Test fun openedAndClosedIsIgnored() = assertTrue(mergeHistory(emptyMap(), listOf(w("1", 4, 100))).isEmpty())
}
