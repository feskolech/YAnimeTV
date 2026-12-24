package ru.feskolech.yanimetv.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.tv.TvContract
import android.media.tv.TvContract.WatchNextPrograms as W
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi

/** Ряд «Продолжить просмотр» на главном экране телевизора. */
class WatchNext(private val ctx: Context, private val target: Class<*>, private val log: (String) -> Unit) {
    /** [shot] — кадр серии, если карточка тайтла уже есть на устройстве. */
    suspend fun sync(list: List<Progress>, shot: suspend (Progress) -> String?) {
        if (Build.VERSION.SDK_INT < 26) return
        // Ряда может не быть вовсе: на приставках без Google TV его никто не показывает
        runCatching { write(list, shot) }.onFailure { log("Главный экран телевизора: $it") }
    }

    private class Row(val uri: Uri, val shown: Boolean, val at: Long)

    @RequiresApi(26)
    private suspend fun write(list: List<Progress>, shot: suspend (Progress) -> String?) {
        val cr = ctx.contentResolver; val rows = HashMap<String, Row>()
        cr.query(W.CONTENT_URI, arrayOf(W._ID, W.COLUMN_INTERNAL_PROVIDER_ID, W.COLUMN_BROWSABLE, W.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS), null, null, null)?.use { c ->
            while (c.moveToNext()) rows[c.getString(1).orEmpty()] = Row(ContentUris.withAppendedId(W.CONTENT_URI, c.getLong(0)), c.getInt(2) != 0, c.getLong(3))
        }
        val want = list.associateBy { "${it.anime.id}" }
        rows.filterKeys { it !in want }.values.forEach { cr.delete(it.uri, null, null) }
        for ((id, p) in want) {
            val old = rows[id]
            // Карточку убрали с главного экрана: вернём, только если тайтл снова смотрели
            if (old != null && !old.shown && old.at >= p.at) continue
            if (old != null && old.shown && old.at == p.at) continue
            if (old != null && !old.shown) cr.delete(old.uri, null, null)
            val v = values(id, p, shot(p)); if (old != null && old.shown) cr.update(old.uri, v, null, null) else cr.insert(W.CONTENT_URI, v)
        }
    }

    @RequiresApi(26)
    private fun values(id: String, p: Progress, shot: String?) = ContentValues().apply {
        val a = p.anime
        put(W.COLUMN_TYPE, if (a.isMovie) W.TYPE_MOVIE else W.TYPE_TV_EPISODE)
        put(W.COLUMN_WATCH_NEXT_TYPE, if (p.pos > 0) W.WATCH_NEXT_TYPE_CONTINUE else W.WATCH_NEXT_TYPE_NEXT)
        put(W.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, p.at)
        put(W.COLUMN_TITLE, a.title); if (!a.isMovie) { put(W.COLUMN_EPISODE_DISPLAY_NUMBER, p.ep); put(W.COLUMN_EPISODE_TITLE, "Серия ${p.ep}") }
        put(W.COLUMN_SHORT_DESCRIPTION, cut(a.desc.replace('\n', ' '), 200))
        put(W.COLUMN_POSTER_ART_URI, shot ?: a.poster); put(W.COLUMN_POSTER_ART_ASPECT_RATIO, if (shot != null) W.ASPECT_RATIO_16_9 else W.ASPECT_RATIO_2_3)
        put(W.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, p.pos.toInt()); if (p.dur > 0) put(W.COLUMN_DURATION_MILLIS, p.dur.toInt()) else putNull(W.COLUMN_DURATION_MILLIS)
        put(W.COLUMN_INTERNAL_PROVIDER_ID, id)
        put(W.COLUMN_INTENT_URI, Intent(ctx, target).setAction(Intent.ACTION_VIEW).setData(Uri.parse("yanimetv://play/$id")).toUri(Intent.URI_INTENT_SCHEME))
    }
}
