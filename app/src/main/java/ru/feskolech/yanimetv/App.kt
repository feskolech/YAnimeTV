package ru.feskolech.yanimetv

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import ru.feskolech.yanimetv.data.Api
import ru.feskolech.yanimetv.data.Cache
import ru.feskolech.yanimetv.data.Store
import ru.feskolech.yanimetv.data.Streams
import ru.feskolech.yanimetv.data.Sync
import ru.feskolech.yanimetv.data.Updates
import java.io.File
import java.util.concurrent.TimeUnit

class App : Application(), SingletonImageLoader.Factory {
    private val http by lazy { OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build() }
    /** Лента листается быстро: постеров нужно много сразу, а зависшее подключение не должно держать очередь. */
    private val images by lazy { http.newBuilder().connectTimeout(4, TimeUnit.SECONDS).dispatcher(Dispatcher().apply { maxRequests = 48; maxRequestsPerHost = 16 }).build() }
    val updates by lazy { Updates(http, BuildConfig.UPDATES) }
    val api by lazy { Api(http, BuildConfig.YANI_TOKEN, BuildConfig.API_BASE, Cache(File(cacheDir, "api"))) }
    val streams by lazy { Streams(http) }
    val store by lazy { Store(File(filesDir, "user.json")) }
    val sync by lazy { Sync(api, store, File(filesDir, "account.json"), log = { android.util.Log.w("YAnimeTV", it) }) }

    override fun newImageLoader(context: PlatformContext) = ImageLoader.Builder(context).components { add(OkHttpNetworkFetcherFactory(callFactory = { images })) }.crossfade(180).build()

    companion object { fun of(c: Context) = c.applicationContext as App }
}
