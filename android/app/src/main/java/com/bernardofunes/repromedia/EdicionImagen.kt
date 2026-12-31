package com.bernardofunes.repromedia

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** Rectángulo en proporción de la imagen: 0 es el borde izquierdo o superior y 1 el opuesto. */
data class Caja(val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
    val ancho get() = x1 - x0
    val alto get() = y1 - y0

    companion object {
        val TODO = Caja(0f, 0f, 1f, 1f)
    }
}

data class MarcoDibujado(val c: Caja, val color: Color, val grosor: Int)

sealed interface Paso {
    data object GirarDerecha : Paso
    data object GirarIzquierda : Paso
    data class Recortar(val c: Caja) : Paso
    data class Marco(val m: MarcoDibujado) : Paso
}

/**
 * Las mismas operaciones se aplican a la vista previa y, al guardar, a la imagen completa:
 * por eso todo se guarda en proporciones y no en píxeles.
 */
object EdicionImagen {
    val COLORES = listOf(Color(0xFFE53935), Color(0xFFFDD835), Color(0xFF1E88E5), Color.White, Color(0xFF222222))
    private val GROSORES = floatArrayOf(.0025f, .005f, .010f)

    fun grosorPx(indice: Int, w: Float, h: Float) = (maxOf(w, h) * GROSORES[indice]).coerceAtLeast(1.5f + indice)

    fun leer(ctx: Context, uri: Uri, lado: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val mayor = maxOf(info.size.width, info.size.height)
            if (mayor > lado) {
                val e = lado / mayor.toFloat()
                d.setTargetSize((info.size.width * e).toInt().coerceAtLeast(1), (info.size.height * e).toInt().coerceAtLeast(1))
            }
        }

    /** Devuelve la imagen girada y recortada, y los marcos en las proporciones finales. */
    fun aplicar(base: Bitmap, pasos: List<Paso>): Pair<Bitmap, List<MarcoDibujado>> {
        var b = base
        var marcos = emptyList<MarcoDibujado>()
        fun nueva(n: Bitmap) {
            if (b !== base && n !== b) b.recycle()
            b = n
        }
        fun mover(f: (Caja) -> Caja) {
            marcos = marcos.map { it.copy(c = f(it.c)) }
        }
        pasos.forEach { p ->
            when (p) {
                Paso.GirarDerecha -> {
                    nueva(Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(90f) }, false))
                    mover { Caja(1 - it.y1, it.x0, 1 - it.y0, it.x1) }
                }
                Paso.GirarIzquierda -> {
                    nueva(Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(-90f) }, false))
                    mover { Caja(it.y0, 1 - it.x1, it.y1, 1 - it.x0) }
                }
                is Paso.Recortar -> {
                    val c = p.c
                    val x = (c.x0 * b.width).toInt().coerceIn(0, b.width - 1)
                    val y = (c.y0 * b.height).toInt().coerceIn(0, b.height - 1)
                    val w = (c.ancho * b.width).toInt().coerceIn(1, b.width - x)
                    val h = (c.alto * b.height).toInt().coerceIn(1, b.height - y)
                    nueva(Bitmap.createBitmap(b, x, y, w, h))
                    mover { Caja((it.x0 - c.x0) / c.ancho, (it.y0 - c.y0) / c.alto, (it.x1 - c.x0) / c.ancho, (it.y1 - c.y0) / c.alto) }
                }
                is Paso.Marco -> marcos = marcos + p.m
            }
        }
        return b to marcos
    }

    fun radio(g: Float, w: Float, h: Float) = (g * 1.6f).coerceAtMost(minOf(w, h) / 2)

    private fun dibujar(b: Bitmap, marcos: List<MarcoDibujado>): Bitmap {
        if (marcos.isEmpty()) return b
        val s = if (b.isMutable && b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, true)
        val lienzo = Canvas(s)
        val (w, h) = s.width.toFloat() to s.height.toFloat()
        marcos.forEach { m ->
            val g = grosorPx(m.grosor, w, h)
            val r = RectF(m.c.x0 * w, m.c.y0 * h, m.c.x1 * w, m.c.y1 * h)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = g
                color = m.color.toArgb()
            }
            val k = radio(g, r.width(), r.height())
            lienzo.drawRoundRect(r, k, k, p)
        }
        return s
    }

    /** Formato en que se guarda: el mismo si Android sabe escribirlo; si no, JPG (o PNG si no era una foto). */
    fun salida(m: Medio): Pair<String, String> = when (m.mime) {
        "image/png" -> "png" to "image/png"
        "image/webp" -> "webp" to "image/webp"
        "image/gif", "image/bmp", "image/x-ms-bmp", "image/svg+xml" -> "png" to "image/png"
        else -> "jpg" to "image/jpeg"
    }

    fun guardar(ctx: Context, m: Medio, pasos: List<Paso>, salida: OutputStream) {
        val base = try {
            leer(ctx, m.uri, 12_000)
        } catch (_: OutOfMemoryError) {
            leer(ctx, m.uri, 5_000)
        }
        val (b, marcos) = aplicar(base, pasos)
        val lista = dibujar(b, marcos)
        val (ext, _) = salida(m)
        val tmp = File.createTempFile("edicion", ".$ext", ctx.cacheDir)
        try {
            val formato = when (ext) {
                "png" -> Bitmap.CompressFormat.PNG
                "webp" -> Bitmap.CompressFormat.WEBP_LOSSLESS
                else -> Bitmap.CompressFormat.JPEG
            }
            if (!tmp.outputStream().use { lista.compress(formato, 95, it) }) throw IOException("No se pudo guardar la imagen.")
            if (ext == "jpg") runCatching { copiarExif(ctx, m.uri, tmp, lista.width, lista.height) }
            tmp.inputStream().use { it.copyTo(salida) }
        } finally {
            tmp.delete()
            if (lista !== base) lista.recycle()
            base.recycle()
        }
    }

    /** Conserva fecha, cámara y ubicación; la orientación ya quedó aplicada. */
    private fun copiarExif(ctx: Context, uri: Uri, a: File, w: Int, h: Int) {
        val r = ctx.contentResolver
        val e = runCatching { r.openInputStream(MediaStore.setRequireOriginal(uri)) }.getOrNull() ?: r.openInputStream(uri) ?: return
        val de = e.use { ExifInterface(it) }
        val para = ExifInterface(a)
        ETIQUETAS.forEach { t -> de.getAttribute(t)?.let { para.setAttribute(t, it) } }
        para.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        para.setAttribute(ExifInterface.TAG_PIXEL_X_DIMENSION, w.toString())
        para.setAttribute(ExifInterface.TAG_PIXEL_Y_DIMENSION, h.toString())
        para.saveAttributes()
    }

    private val ETIQUETAS = listOf(
        ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
        ExifInterface.TAG_SUBSEC_TIME, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_SOFTWARE, ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT,
        ExifInterface.TAG_IMAGE_DESCRIPTION, ExifInterface.TAG_USER_COMMENT, ExifInterface.TAG_LENS_MAKE, ExifInterface.TAG_LENS_MODEL,
        ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_FOCAL_LENGTH,
        ExifInterface.TAG_FLASH, ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_EXPOSURE_PROGRAM, ExifInterface.TAG_METERING_MODE,
        ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF, ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_PROCESSING_METHOD,
    )
}
