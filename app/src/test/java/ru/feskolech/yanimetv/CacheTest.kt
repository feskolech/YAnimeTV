package ru.feskolech.yanimetv

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

/** Лимит запросов общий на всех зрителей, поэтому считаем каждый. */
class CacheTest {
    private val web = MockWebServer(); private val dir: File = Files.createTempDirectory("cache").toFile(); private val scope = CoroutineScope(Job() + Dispatchers.IO)
    private val seen = CopyOnWriteArrayList<Pair<String, String>>()
    @Volatile private var code = 200; @Volatile private var left = 15000; private val reset = System.currentTimeMillis() / 1000 + 86400

    @Before fun start() {
        web.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest): MockResponse {
            val p = request.path!!.substringBefore('?'); seen += "${request.method} $p" to request.body.readUtf8()
            val r = when { p == "/feed" -> """{"new_videos":[{"anime_id":1,"title":"Лента","ep_title":"1"}]}"""; p == "/profile/login" -> """{"token":"t"}"""; p == "/profile" -> """{"id":7,"nickname":"Я"}"""
                p.startsWith("/anime/") && p.last().isDigit() -> """{"anime_id":${p.substringAfterLast('/')},"title":"T","anime_status":{"alias":"released"}}"""; request.method == "PUT" -> "true"; else -> "[]" }
            return MockResponse().setResponseCode(code).setHeader("X-Quota-Limit", "20000").setHeader("X-Quota-Remaining", "$left").setHeader("X-Quota-Reset", "$reset").setBody("""{"response":$r}""")
        } }
        web.start()
    }
    @After fun stop() { scope.cancel(); web.shutdown(); dir.deleteRecursively() }

    private val disk get() = Cache(File(dir, "api"))
    /** Новый объект: как после перезапуска приложения, память пустая. */
    private fun api() = Api(OkHttpClient(), "app", web.url("").toString().trimEnd('/'), disk)
    private fun count(p: String) = seen.count { it.first == p }

    @Test fun titleIsAskedOnceEvenAfterRestart() = runBlocking {
        val a = api(); assertNull("без сети пусто", a.saved(5)); a.details(5); a.details(5); val b = api(); assertEquals("T", b.saved(5)!!.anime.title); b.details(5); assertEquals(1, count("GET /anime/5"))
    }
    @Test fun sameRequestsTogetherAreOne() = runBlocking { val a = api(); List(6) { async(Dispatchers.IO) { a.details(5) } }.awaitAll(); assertEquals(1, count("GET /anime/5")) }
    @Test fun secondStartIsFree() = runBlocking { suspend fun open(a: Api) { a.feed(); a.genres(); a.list(listOf("sort" to "top"), 0); a.schedule() }; open(api()); val n = seen.size; assertEquals(4, n); open(api()); assertEquals(n, seen.size) }
    @Test fun oldAnswerBeatsError() = runBlocking {
        disk.write("/anime/5?need_videos=true", """{"anime_id":5,"title":"Старое"}""", 1000); code = 429; assertEquals("Старое", api().details(5).anime.title)
        code = 200; assertEquals("устарело, сеть есть", "T", api().details(5).anime.title); code = 500; try { api().details(6); assertTrue("нужна ошибка", false) } catch (e: IOException) { }
    }
    @Test fun missingTitleIsNotFaked() = runBlocking { disk.write("/anime/5?need_videos=true", """{"anime_id":5,"title":"Старое"}""", 1000); code = 404; try { api().details(5); assertTrue("нужна ошибка", false) } catch (e: HttpError) { assertEquals(404, e.code) } }
    @Test fun brokenFileIsIgnored() = runBlocking { val a = api(); a.details(5); File(dir, "api").listFiles()!!.forEach { it.writeText("мусор") }; assertEquals("T", api().details(5).anime.title); assertEquals(2, count("GET /anime/5")) }
    @Test fun retryReloadsOnlyOldLinks() = runBlocking {
        val a = api(); a.details(5); a.details(5, fresh = true); assertEquals("только что загружено", 1, count("GET /anime/5"))
        disk.write("/anime/6?need_videos=true", """{"anime_id":6,"title":"Старое","anime_status":{"alias":"released"}}""", System.currentTimeMillis() - 3600_000); assertEquals("Старое", a.details(6).anime.title); assertEquals("T", a.details(6, fresh = true).anime.title)
    }
    @Test fun marksAreLoadedWholeAndOnce() = runBlocking {
        val node = MockWebServer(); var broken = true; val asked = java.util.concurrent.atomic.AtomicInteger()
        node.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest): MockResponse { asked.incrementAndGet(); val two = request.requestUrl!!.queryParameter("page") == "2"
            if (two && broken) return MockResponse().setResponseCode(429)
            return MockResponse().setBody(if (two) """{"pagination":{"has_next_page":false},"data":[{"mal_id":101,"filler":false,"recap":true}]}""" else """{"pagination":{"has_next_page":true},"data":[{"mal_id":1,"filler":false,"recap":false},{"mal_id":2,"filler":true,"recap":false}]}""") } }
        node.start()
        try {
            val m = MarksApi(OkHttpClient(), disk, node.url("").toString().trimEnd('/')); assertNull("половина списка не годится", m.get(20, false)); broken = false
            assertEquals(Marks(101, setOf("2", "101")), m.get(20, false)); val n = asked.get(); assertEquals(Marks(101, setOf("2", "101")), m.get(20, false)); assertEquals(n, asked.get())
        } finally { node.shutdown() }
    }
    @Test fun quotaIsReadFromAnswer() = runBlocking {
        val a = api(); a.feed(); assertFalse(a.quota!!.low); left = 900; a.genres(); assertTrue(a.quota!!.low); assertFalse(a.quota!!.out); left = 0; a.similar(1); assertTrue(a.quota!!.out); assertFalse("новый месяц", Quota(20000, 0, 1).out)
    }
    @Test fun diskDoesNotGrowForever() { val c = Cache(File(dir, "small"), 3000); val r = java.util.Random(1); repeat(30) { i -> c.write("k$i", String(CharArray(600) { 'a' + r.nextInt(26) }), 1); Thread.sleep(3) }; assertTrue(File(dir, "small").listFiles()!!.sumOf { it.length() } <= 3000); assertTrue(c.read("k29") != null); assertNull(c.read("k0")) }

    private val h = 3600_000L
    @Test fun lifetimeDependsOnStatus() {
        val on = Anime(1, "", status = "ongoing"); val now = 100 * 24 * h
        assertTrue(Ttl.details(on, now - h / 2, now)); assertFalse(Ttl.details(on, now - 2 * h, now)); assertTrue(Ttl.details(on.copy(status = "released"), now - 48 * h, now)); assertFalse("часы переводили назад", Ttl.details(on, now + h, now))
        assertFalse("вышла серия", Ttl.details(on.copy(nextAt = (now - h / 4) / 1000), now - h / 2, now)); assertTrue("ещё не вышла", Ttl.details(on.copy(nextAt = (now + h) / 1000), now - h / 2, now))
    }

    /** Серия 24 минуты, плеер сохраняется каждые 10 секунд, в середине пауза. */
    @Test fun episodeCostsFewRequests() = runBlocking {
        var now = 1_800_000_000_000L; val s = Sync(api(), Store(File(dir, "user.json"), scope), File(dir, "account.json"), scope, clock = { now })
        assertEquals(LoginResult.Ok, s.login("a", "b")); withTimeout(8000) { while (s.state.value.syncedAt == 0L) delay(20) }; val before = seen.size
        for (t in 10..1430 step 10) { now += 10_000; s.watched(55, t, 1440, (t - 9..t).toList(), 5 * 60_000); if (t == 700) s.watched(55, t, 1440, emptyList(), 60_000); if (t % 300 < 10) delay(1300) }
        s.watched(55, 1430, 1440, emptyList()); withTimeout(8000) { while (s.state.value.watchOps.isNotEmpty()) delay(20) }
        val puts = seen.drop(before).filter { it.first == "PUT /video/55" }; assertTrue("запросов: ${puts.size}", puts.size in 2..7); assertEquals(puts.size, seen.size - before)
        val secs = puts.flatMap { Regex(""""times":\[([\d,]*)]""").find(it.second)!!.groupValues[1].split(',').filter { x -> x.isNotEmpty() }.map { x -> x.toInt() } }; assertEquals("каждая секунда один раз", (21..1430).toList(), secs.sorted())
    }
}
