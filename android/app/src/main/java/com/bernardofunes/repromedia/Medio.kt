package com.bernardofunes.repromedia

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Una foto o un video del teléfono. */
data class Medio(
    val id: Long,
    val uri: Uri,
    val esVideo: Boolean,
    val nombre: String,
    /** Cuándo entró al dispositivo, en segundos. */
    val agregado: Long,
    /** Cuándo se tomó, en milisegundos (o cuándo entró, si no se sabe). */
    val tomado: Long,
    val modificado: Long,
    val ancho: Int,
    val alto: Int,
    val duracion: Long,
    val tam: Long,
    val carpetaId: Long,
    val carpeta: String,
    val ruta: String,
    val mime: String,
)

data class Carpeta(val id: Long, val nombre: String, val portada: Medio, val cuenta: Int)

object Galeria {
    private val COLUMNAS = arrayOf(
        MediaColumns._ID, MediaColumns.DISPLAY_NAME, MediaColumns.DATE_ADDED, MediaColumns.DATE_TAKEN, MediaColumns.DATE_MODIFIED,
        MediaColumns.WIDTH, MediaColumns.HEIGHT, MediaColumns.SIZE, MediaColumns.BUCKET_ID, MediaColumns.BUCKET_DISPLAY_NAME,
        MediaColumns.RELATIVE_PATH, MediaColumns.MIME_TYPE, MediaColumns.DURATION, MediaColumns.ORIENTATION,
    )

    fun coleccion(video: Boolean): Uri =
        if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI

    /** Lo más nuevo en llegar al teléfono va primero. */
    fun leer(ctx: Context, video: Boolean, soloPapelera: Boolean = false, uri: Uri = coleccion(video)): List<Medio> {
        val args = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${MediaColumns.DATE_ADDED} DESC, ${MediaColumns._ID} DESC")
            if (soloPapelera) putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)
        }
        val lista = ArrayList<Medio>()
        ctx.contentResolver.query(uri, COLUMNAS, args, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val agregado = c.getLong(2)
                val girado = c.getInt(13) % 180 != 0
                val (w, h) = c.getInt(5) to c.getInt(6)
                lista += Medio(
                    id = id,
                    uri = ContentUris.withAppendedId(coleccion(video), id),
                    esVideo = video,
                    nombre = c.getString(1) ?: "",
                    agregado = agregado,
                    tomado = c.getLong(3).takeIf { it > 0 } ?: (agregado * 1000),
                    modificado = c.getLong(4),
                    ancho = if (girado) h else w,
                    alto = if (girado) w else h,
                    duracion = c.getLong(12),
                    tam = c.getLong(7),
                    carpetaId = c.getLong(8),
                    carpeta = nombreCarpeta(c.getString(9)),
                    ruta = c.getString(10) ?: "",
                    mime = c.getString(11) ?: if (video) "video/*" else "image/*",
                )
            }
        }
        return lista
    }

    private fun nombreCarpeta(n: String?): String = when (n) {
        null, "", "0" -> "Almacenamiento"
        "Camera" -> "Cámara"
        "Screenshots" -> "Capturas de pantalla"
        "ScreenRecordings", "Screen recordings", "Screenrecorder" -> "Grabaciones de pantalla"
        "Download", "Downloads" -> "Descargas"
        "Pictures" -> "Imágenes"
        "Movies" -> "Películas"
        "WhatsApp Images" -> "WhatsApp"
        "WhatsApp Video" -> "WhatsApp"
        "WhatsApp Animated Gifs" -> "WhatsApp GIF"
        else -> n
    }

    /** Las carpetas con lo más reciente van primero. */
    fun carpetas(medios: List<Medio>): List<Carpeta> =
        medios.groupBy { it.carpetaId }.map { (id, l) -> Carpeta(id, l[0].carpeta, l[0], l.size) }

    /** Un archivo abierto desde otra aplicación, si la galería lo conoce. */
    fun buscar(ctx: Context, uri: Uri): Medio? = runCatching {
        val u = if (uri.authority == MediaStore.AUTHORITY) uri else MediaStore.getMediaUri(ctx, uri) ?: return null
        val id = ContentUris.parseId(u)
        val video = ctx.contentResolver.getType(uri)?.startsWith("video") ?: u.path.orEmpty().contains("video")
        leer(ctx, video, uri = ContentUris.withAppendedId(coleccion(video), id)).firstOrNull()
    }.getOrNull()
}

private val ES = Locale("es", "SV")
private val DIA = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", ES)
private val DIA_ANIO = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", ES)
private val HORA = DateTimeFormatter.ofPattern("h:mm a", ES)

fun fechaDe(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

fun textoFecha(d: LocalDate, hoy: LocalDate = LocalDate.now()): String = when {
    d == hoy -> "Hoy"
    d == hoy.minusDays(1) -> "Ayer"
    d.year == hoy.year -> d.format(DIA).replaceFirstChar { it.uppercase() }
    else -> d.format(DIA_ANIO)
}

fun textoFechaHora(ms: Long): String =
    textoFecha(fechaDe(ms)) + ", " + Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(HORA)

fun textoTiempo(ms: Long, decimas: Boolean = false): String {
    val t = ms.coerceAtLeast(0)
    val s = t / 1000
    val base = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    return if (decimas) base + "." + (t % 1000 / 100) else base
}

fun cuenta(n: Int, uno: String, varios: String): String = if (n == 1) "1 $uno" else "%,d %s".format(ES, n, varios)
