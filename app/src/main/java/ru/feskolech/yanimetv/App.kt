package ru.feskolech.yanimetv

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import okhttp3.OkHttpClient
import ru.feskolech.yanimetv.data.Api
import ru.feskolech.yanimetv.data.Store
import ru.feskolech.yanimetv.data.Streams
import java.io.File
import java.util.concurrent.TimeUnit

class App : Application(), SingletonImageLoader.Factory {
    private val http by lazy { OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build() }
    val api by lazy { Api(http, BuildConfig.YANI_TOKEN) }
    val streams by lazy { Streams(http) }
    val store by lazy { Store(File(filesDir, "user.json")) }

    override fun newImageLoader(context: PlatformContext) = ImageLoader.Builder(context).components { add(OkHttpNetworkFetcherFactory(callFactory = { http })) }.crossfade(180).build()

    companion object { fun of(c: Context) = c.applicationContext as App }
}
