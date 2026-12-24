package ru.feskolech.yanimetv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Выпуск на GitHub: версия, что нового и APK. */
data class Release(val version: String, val notes: String, val url: String, val size: Long, val sha256: String)

/** «0.10.0» новее «0.9.9», а «0.2» и «0.2.0» равны. */
fun newer(a: String, b: String): Boolean {
    fun p(s: String) = s.trimStart('v', 'V').substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val x = p(a); val y = p(b); for (i in 0 until maxOf(x.size, y.size)) { val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }; if (d != 0) return d > 0 }
    return false
}

class Updates(private val http: OkHttpClient, private val latest: String) {
    /** null — выпусков ещё нет. */
    suspend fun check(): Release? = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(latest).header("Accept", "application/vnd.github+json").build()).execute().use { r ->
            if (r.code == 404) return@withContext null
            if (!r.isSuccessful) throw HttpError(r.code)
            val o = Json.parseToJsonElement(r.body!!.string()).jsonObject; val a = o["assets"].arr.mapNotNull { it.obj }.firstOrNull { it["name"].str.endsWith(".apk") } ?: return@withContext null
            Release(o["tag_name"].str.trimStart('v'), cleanText(o["body"].str), a["browser_download_url"].str, a["size"].long, a["digest"].str.removePrefix("sha256:"))
        }
    }

    suspend fun download(x: Release, to: File, progress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        to.parentFile?.mkdirs(); val sum = MessageDigest.getInstance("SHA-256"); val part = File(to.path + ".part")
        http.newCall(Request.Builder().url(x.url).build()).execute().use { r ->
            if (!r.isSuccessful) throw HttpError(r.code)
            val all = r.body!!.contentLength().takeIf { it > 0 } ?: x.size
            r.body!!.byteStream().use { i -> part.outputStream().use { o -> val b = ByteArray(64 * 1024); var n = 0L; while (true) { ensureActive(); val k = i.read(b); if (k < 0) break; o.write(b, 0, k); sum.update(b, 0, k); n += k; if (all > 0) progress(n.toFloat() / all) } } }
        }
        // GitHub сообщает контрольную сумму файла: битую загрузку не отдаём установщику
        if (x.sha256.isNotEmpty() && sum.digest().joinToString("") { "%02x".format(it) } != x.sha256) { part.delete(); throw IOException("Файл повреждён") }
        to.delete(); if (!part.renameTo(to)) throw IOException("Не удалось сохранить файл")
    }
}
