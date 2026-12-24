package ru.feskolech.yanimetv

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.feskolech.yanimetv.data.*
import java.io.File
import java.util.Calendar

class RulesTest {
    private val a = Anime(1, "Тест")
    private fun v(ep: String, dub: String, player: String, kind: DubKind = DubKind.Voice, views: Long = 1, end: Skip? = null) = Video(0, ep, dub, kind, player, "https://x/", 1400, null, end, views)

    @Test fun unfinishedEpisodeKeepsPosition() = assertEquals(Progress(a, "2", 500, 1000, 9), nextProgress(null, a, listOf("1", "2", "3"), "2", 500, 1000, 9))
    @Test fun finishedEpisodeMovesToNext() { val p = nextProgress(null, a, listOf("1", "2", "3"), "2", 950, 1000, 9); assertEquals("3", p.ep); assertEquals(0L, p.pos); assertEquals(listOf("2"), p.seen) }
    @Test fun lastEpisodeLeavesContinueRow() = assertTrue(nextProgress(null, a, listOf("1"), "1", 990, 1000, 9).hidden)

    @Test fun voicesSkipUnsupportedPlayersAndPreferKodik() {
        val l = voices(listOf(v("1", "A", "CVH", views = 5), v("1", "A", "Kodik", views = 5), v("1", "B", "Kodik", views = 50), v("1", "C", "Alloha", views = 900), v("2", "D", "Kodik")), "1")
        assertEquals("Alloha в конце, даже если её смотрят чаще", listOf("B", "A", "C"), l.map { it.dub }); assertEquals("Kodik", l[1].player)
        assertEquals("не умеем", emptyList<Video>(), voices(listOf(v("1", "A", "Yummy")), "1")); assertEquals("свой источник важнее встроенного", "CVH", voices(listOf(v("1", "A", "Alloha", views = 99), v("1", "A", "CVH")), "1")[0].player)
    }
    @Test fun embeddedPlayerMessages() {
        assertEquals("timeupdate" to 2.36, embedEvent("""{"event":"timeupdate","time":2.36}""")); assertEquals("boot" to 0.0, embedEvent("""{"__ap":"boot","h":"x","p":0}""")); assertEquals("boot" to 1.0, embedEvent("""{"__ap":"boot","p":1}""")); assertNull(embedEvent("мусор")); assertNull(embedEvent("[1]")); assertNull(embedEvent("{}"))
        assertEquals(DubKind.Dub, dubKind("Озвучка Дублированная")); assertEquals(DubKind.Voice, dubKind("Озвучка AniLibria"))
    }
    @Test fun voiceChoice() {
        val l = listOf(v("1", "A", "Kodik"), v("1", "S", "Kodik", DubKind.Sub))
        assertEquals("S", pickVoice(l, "S", "any")?.dub); assertEquals("S", pickVoice(l, null, "sub")?.dub); assertEquals("A", pickVoice(l, "нет такой", "dub")?.dub); assertNull(pickVoice(emptyList(), null, "any"))
    }
    @Test fun cvhFindsEpisodeAndMovie() {
        fun o(s: String) = Json.parseToJsonElement(s).jsonObject
        val l = listOf(o("""{"episode":1,"voiceStudio":"A","vkId":"1"}"""), o("""{"episode":2,"voiceStudio":"a","vkId":"2"}""")); val film = listOf(o("""{"voiceStudio":"A","vkId":"9"}"""))
        assertEquals(l[1], pickCvh(l, 2, "A")); assertNull(pickCvh(l, 3, "A")); assertEquals(film[0], pickCvh(film, 1, "A")); assertNull(pickCvh(film, 1, "B"))
    }
    @Test fun aksorSkipsEmptyAndEncodesSpaces() = assertEquals(mapOf(1080 to "https://x/JAM%20CLUB/1080.mpd"), parseAksor(Json.parseToJsonElement("""{"q360":null,"q1080":"https://x/JAM CLUB/1080.mpd"}""").jsonObject))
    @Test fun exactYearInFilter() { val y = Filter(year = "2019").params(); assertTrue("from_year" to "2019" in y && "to_year" to "2019" in y) }
    @Test fun versionsCompareByNumbers() { assertTrue(newer("0.10.0", "0.9.9")); assertTrue(newer("v1.0", "0.2.0")); assertTrue(!newer("0.2.0", "0.2")); assertTrue(!newer("0.1.9", "0.2.0")) }
    @Test fun fillersAreSkippedButCurrentStays() {
        val eps = (1..6).map { "$it" }; assertEquals(listOf("1", "4", "6"), line(eps, setOf("2", "3", "5"))); assertEquals(listOf("1", "3", "4", "6"), line(eps, setOf("2", "3", "5"), "3")); assertEquals(eps, line(eps, emptySet()))
        val p = nextProgress(null, a, line(eps, setOf("2", "3"), "1"), "1", 990, 1000, 9); assertEquals("4", p.ep); assertEquals(listOf("1"), p.seen)
    }
    @Test fun marksOfAnotherCutAreIgnored() {
        val m = Marks(12, setOf("3", "20")); assertEquals(setOf("3"), m.fit((1..12).map { "$it" }, false)); assertTrue("серий больше, чем в базе", m.fit((1..24).map { "$it" }, false).isEmpty()); assertEquals(setOf("3", "20"), m.fit((1..24).map { "$it" }, true)); assertTrue("всё подряд филлеры", Marks(2, setOf("1", "2")).fit(listOf("1", "2"), false).isEmpty())
    }
    @Test fun newEpisodesOnlyFromFavourites() {
        val now = 10_000_000L; fun t(id: Int, ep: Int, ago: Long) = Anime(id, "T$id", aired = ep, prevAt = now - ago)
        val s = listOf(t(1, 5, 3600), t(2, 7, 100), t(3, 2, 50), t(4, 9, 20 * 86400L), t(5, 3, 10))
        val seen = mapOf(3 to Progress(s[2], "2", 990, 1000, 1), 5 to Progress(s[4], "4", 0, 0, 1, listOf("1", "2", "3")))
        assertEquals("не избранное, просмотренное и старое не показываем", listOf(2, 1), freshFav(listOf(s[0], s[1], s[2], s[3], s[4]), s + s[0] + t(9, 1, 5), seen, now).map { it.id })
    }
    @Test fun shelfTakesRecentUnfinished() {
        val now = 100L * 86400_000; fun p(id: Int, days: Int, hidden: Boolean = false) = id to Progress(Anime(id, "T"), "1", 5, 10, now - days * 86400_000L, hidden = hidden)
        val d = UserData(progress = mapOf(p(1, 3), p(2, 1), p(3, 1, true), p(4, 70)))
        assertEquals(listOf(2, 1), shelf(d, now).map { it.anime.id }); assertTrue(shelf(d.copy(settings = Settings(shelf = false)), now).isEmpty())
    }
    @Test fun backupNodeKeepsSignature() { val s = Stream(mapOf(1080 to "https://vd1.okcdn.ru/?sig=a_b&id=5"), false, "vd2.okcdn.ru").moved()!!; assertEquals("https://vd2.okcdn.ru/?sig=a_b&id=5", s.urls[1080]); assertNull(s.moved()) }
    @Test fun brokenEndingIsReplaced() { assertEquals(Skip(1390, 1400), endingOf(v("1", "A", "Kodik", end = Skip(10, 90)), 1400)); assertEquals(Skip(1281, 1370), endingOf(v("1", "A", "Kodik", end = Skip(1281, 1370)), 1400)) }

    @Test fun kodikLinkDecodes() {
        val plain = "//cloud.example.com/x/720.mp4:hls:manifest.m3u8"
        val b64 = java.util.Base64.getEncoder().encodeToString(plain.toByteArray())
        val enc = b64.map { c -> when (c) { in 'A'..'Z' -> 'A' + (c - 'A' + 8) % 26; in 'a'..'z' -> 'a' + (c - 'a' + 8) % 26; else -> c } }.joinToString("")
        assertEquals(plain, decodeKodik(enc)); assertEquals(plain, decodeKodik(plain)); assertNull(decodeKodik("мусор")); assertNull(decodeKodik(""))
    }
    @Test fun kodikPageParses() {
        val p = parseKodikPage("""<script src="/assets/js/app.player_single.abc.js"></script> var urlParams = '{"d":"yani.tv","d_sign":"s","ref":"https%3A%2F%2Fyani.tv%2F"}'; vInfo.type = 'seria'; vInfo.hash = 'h'; vInfo.id = '5';""")!!
        assertEquals("https://yani.tv/", p.form["ref"]); assertEquals("5", p.form["id"]); assertNull(parseKodikPage("<html>"))
        assertEquals("/ftor", kodikEndpoint("""url:atob("L2Z0b3I=")"""))
    }
    @Test fun qualityPick() { val s = Stream(mapOf(360 to "a", 720 to "b"), true); assertEquals(720, s.pick(1080)); assertEquals(360, s.pick(480)); assertEquals(360, s.pick(240)) }

    @Test fun parsesDetails() {
        val d = Json.parseToJsonElement("""{"anime_id":7,"title":" Имя ","poster":{"big":"//s/p.webp"},"rating":{"average":8.5},"episodes":{"aired":2,"count":12},"viewing_order":[{"anime_id":8,"title":"Б","rating":7.1,"data":{"text":"сиквел"}}],
            "videos":[{"video_id":1,"number":"10","iframe_url":"//k/1","data":{"dubbing":"Дубляж X","player":"Плеер Kodik"},"skips":{"opening":{"time":5,"length":90}}},{"video_id":2,"number":"2","iframe_url":"//k/2","data":{"dubbing":"Субтитры","player":"Плеер CVH"},"skips":null}]}""").jsonObject.toDetails()
        assertEquals(listOf("2", "10"), d.episodes); assertEquals("https://s/p.webp", d.anime.poster); assertEquals(Skip(5, 95), d.videos[0].opening); assertEquals(DubKind.Sub, d.videos[1].kind); assertEquals("сиквел", d.related[0].relation); assertEquals(7.1, d.related[0].anime.rating, .01)
    }
    @Test fun weekShowsAiredToday() {
        val now = Calendar.getInstance().apply { set(2026, 11, 24, 15, 0, 0) }.timeInMillis
        val w = week(listOf(a.copy(prevAt = now / 1000 - 3600, nextAt = now / 1000 + 7 * 86400, aired = 4), a.copy(id = 2, nextAt = now / 1000 + 86400, aired = 1)), now)
        assertTrue(w[0].items.single().out); assertEquals(4, w[0].items[0].ep); assertEquals(2, w[1].items.single().ep)
    }
    @Test fun filterParams() { val p = Filter(kind = "movie", inc = listOf(3), rate = 9, sort = "rating").params(); assertTrue("types" to "movie" in p); assertTrue("genres" to "3" in p); assertTrue("sort_forward" to "false" in p) }
    @Test fun storeSurvivesRestart() { val f = File.createTempFile("yani", ".json"); Store(f).apply { toggleFav(a); settings { it.copy(style = "manga") }; flush() }; val s = Store(f).now; assertEquals(1, s.fav.size); assertEquals("manga", s.settings.style); f.delete() }
    @Test fun textHelpers() { assertEquals("1:02:03", clock(3723000)); assertEquals("5 серий", "5 ${plural(5, "серия", "серии", "серий")}"); assertEquals("Скоро", whenOut(a.copy(year = 2026, season = 1), 2026, 4)); assertEquals("Зима 2027", whenOut(a.copy(year = 2027, season = 1), 2026, 4)) }
}
