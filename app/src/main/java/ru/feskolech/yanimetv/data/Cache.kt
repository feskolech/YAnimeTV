package ru.feskolech.yanimetv.data

import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Остаток месячного лимита. Он общий на всех, у кого стоит приложение. [reset] в секундах. */
data class Quota(val limit: Int, val left: Int, val reset: Long) {
    private fun now() = System.currentTimeMillis() / 1000
    /** Осталось меньше 5%: необязательное не грузим, чтобы хватило на просмотр. */
    val low get() = left < limit / 20 && now() < reset
    val out get() = left <= 0 && now() < reset
}

/** Ответы API на диске: сжатый текст и время получения. Старые файлы уходят, когда место кончается. */
class Cache(private val dir: File, private val max: Long = 25L shl 20) {
    class Entry(val at: Long, val text: String)

    private fun file(key: String) = File(dir, MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) })

    fun read(key: String): Entry? = runCatching {
        val f = file(key); if (!f.exists()) return null
        GZIPInputStream(f.inputStream()).bufferedReader().use { r -> Entry(r.readLine().toLong(), r.readText()) }.also { f.setLastModified(System.currentTimeMillis()) }
    }.getOrNull()

    /** Нет места или папку почистила система: просто живём без кэша. */
    @Synchronized fun write(key: String, text: String, at: Long) { runCatching {
        dir.mkdirs(); val f = file(key); val t = File(f.path + ".tmp")
        GZIPOutputStream(t.outputStream()).bufferedWriter().use { it.write("$at\n"); it.write(text) }
        if (!t.renameTo(f)) { f.delete(); t.renameTo(f) }
        val all = dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }; var sum = 0L
        all.forEach { sum += it.length(); if (sum > max && it != f) it.delete() }
    } }
}

private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR

/** Сколько живут ответы. Каждый лишний запрос отнимается у всех зрителей сразу. */
object Ttl {
    const val FEED = 15 * MIN
    const val SCHEDULE = HOUR
    const val LIST = 6 * HOUR
    const val SEARCH = DAY
    const val SIMILAR = 7 * DAY
    const val GENRES = 30 * DAY

    /** Вышедшее почти не меняется. У онгоинга ждём час или до выхода следующей серии. */
    fun details(a: Anime, at: Long, now: Long): Boolean = now - at in 0 until when (a.status) { "ongoing" -> HOUR; "announcement" -> DAY; else -> 7 * DAY } && !(a.nextAt * 1000 in at..now)
}
