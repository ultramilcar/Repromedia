package com.bernardofunes.repromedia

import android.app.Application
import android.content.Context
import android.util.Size
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.gif.AnimatedImageDecoder
import coil3.key.Keyer
import coil3.memory.MemoryCache
import coil3.request.Options
import coil3.request.crossfade
import coil3.size.pxOrElse

class Aplicacion : Application(), SingletonImageLoader.Factory {
    val boveda by lazy { Boveda(this) }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(MiniaturaClave())
                add(MiniaturaCarga.Fabrica(this@Aplicacion))
                add(BovedaMiniaturaClave())
                add(BovedaMiniaturaCarga.Fabrica(boveda))
                add(AnimatedImageDecoder.Factory())
            }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.25).build() }
            // Las fotos ya están en el teléfono: no hace falta otra copia en disco.
            .diskCache(null)
            .crossfade(140)
            .build()
}

/** Miniatura que ya tiene preparada Android: rápida y sin leer el archivo completo. */
data class Miniatura(val medio: Medio)

private class MiniaturaClave : Keyer<Miniatura> {
    override fun key(data: Miniatura, options: Options) = "mini-${data.medio.uri}-${data.medio.modificado}"
}

private class MiniaturaCarga(private val ctx: Context, private val m: Medio, private val o: Options) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val lado = maxOf(o.size.width.pxOrElse { 512 }, o.size.height.pxOrElse { 512 }).coerceIn(160, 1280)
        val b = ctx.contentResolver.loadThumbnail(m.uri, Size(lado, lado), null)
        return ImageFetchResult(b.asImage(), isSampled = true, dataSource = DataSource.DISK)
    }

    class Fabrica(private val ctx: Context) : Fetcher.Factory<Miniatura> {
        override fun create(data: Miniatura, options: Options, imageLoader: ImageLoader): Fetcher = MiniaturaCarga(ctx, data.medio, options)
    }
}

/** Miniatura cifrada de la bóveda; solo se puede leer con la bóveda abierta. */
data class MiniaturaBoveda(val id: String)

private class BovedaMiniaturaClave : Keyer<MiniaturaBoveda> {
    override fun key(data: MiniaturaBoveda, options: Options) = "boveda-${data.id}"
}

private class BovedaMiniaturaCarga(private val b: Boveda, private val id: String) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val m = b.miniatura(id) ?: return null
        return ImageFetchResult(m.asImage(), isSampled = false, dataSource = DataSource.DISK)
    }

    class Fabrica(private val b: Boveda) : Fetcher.Factory<MiniaturaBoveda> {
        override fun create(data: MiniaturaBoveda, options: Options, imageLoader: ImageLoader): Fetcher = BovedaMiniaturaCarga(b, data.id)
    }
}
