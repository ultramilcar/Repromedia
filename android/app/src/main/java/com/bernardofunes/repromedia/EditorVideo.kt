package com.bernardofunes.repromedia

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.InAppMp4Muxer
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.abs

object Tramo {
    const val MINIMO = 200L

    /**
     * Guarda de `ini` a `fin` sin volver a comprimir: es casi inmediato y no pierde calidad. El MP4 lleva una marca
     * para que el video empiece justo en el punto elegido. Si el formato no lo permite, se recodifica.
     */
    suspend fun cortar(ctx: Context, m: Medio, ini: Long, fin: Long, avance: (Float) -> Unit): File {
        val f = File.createTempFile("tramo", ".mp4", ctx.cacheDir)
        try {
            try {
                exportar(ctx, m, ini, fin, f, true, avance)
            } catch (_: ExportException) {
                exportar(ctx, m, ini, fin, f, false, avance)
            } catch (_: IllegalStateException) {
                exportar(ctx, m, ini, fin, f, false, avance)
            }
        } catch (e: ExportException) {
            f.delete()
            throw IOException("Este video no se pudo cortar en este teléfono.", e)
        }
        return f
    }

    private suspend fun exportar(ctx: Context, m: Medio, ini: Long, fin: Long, f: File, directo: Boolean, avance: (Float) -> Unit) =
        withContext(Dispatchers.Main) {
            val listo = CompletableDeferred<Unit>()
            val item = MediaItem.Builder().setUri(m.uri).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setStartPositionMs(ini).setEndPositionMs(fin).build(),
            ).build()
            val t = Transformer.Builder(ctx)
                .apply {
                    if (directo) {
                        setMuxerFactory(InAppMp4Muxer.Factory())
                        experimentalSetMp4EditListTrimEnabled(true)
                    }
                }
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        listo.complete(Unit)
                    }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        listo.completeExceptionally(exportException)
                    }
                })
                .build()
            t.start(EditedMediaItem.Builder(item).build(), f.path)
            try {
                val h = androidx.media3.transformer.ProgressHolder()
                while (!listo.isCompleted) {
                    if (t.getProgress(h) == Transformer.PROGRESS_STATE_AVAILABLE) avance(h.progress / 100f)
                    delay(120)
                }
                listo.await()
            } finally {
                if (!listo.isCompleted) t.cancel()
            }
        }

    fun cuadros(ctx: Context, m: Medio, n: Int, onCuadro: (Int, Bitmap) -> Unit) {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, m.uri)
            for (i in 0 until n) {
                val t = m.duracion * 1000 * (2 * i + 1) / (2 * n)
                r.getScaledFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 220, 220)?.let { onCuadro(i, it) }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { r.release() }
        }
    }
}

@Composable
fun EditorVideo(modelo: Modelo, m: Medio) {
    val act = LocalActividad.current
    val player = remember {
        crearReproductor(act, null).apply {
            setMediaItem(MediaItem.fromUri(m.uri))
            setSeekParameters(SeekParameters.EXACT)
            prepare()
        }
    }
    DisposableEffect(Unit) { onDispose { player.release() } }
    var dur by remember { mutableLongStateOf(m.duracion.coerceAtLeast(1)) }
    var ini by remember { mutableLongStateOf(0L) }
    var fin by remember { mutableLongStateOf(minOf(m.duracion.coerceAtLeast(1), 10_000L)) }
    var pos by remember { mutableLongStateOf(0L) }
    var sonando by remember { mutableStateOf(false) }
    var escribir by remember { mutableStateOf<Boolean?>(null) } // true: inicio; false: fin
    val cuadros = remember { mutableStateMapOf<Int, Bitmap>() }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { Tramo.cuadros(act, m, 8) { i, b -> cuadros[i] = b } }
    }
    LaunchedEffect(Unit) {
        while (true) {
            if (player.duration > 0 && player.duration != dur) {
                if (fin == dur) fin = player.duration
                dur = player.duration
                fin = fin.coerceAtMost(dur)
            }
            pos = player.currentPosition
            sonando = player.isPlaying
            // La prueba se detiene justo al final marcado.
            if (player.isPlaying && pos >= fin) {
                player.pause()
                player.seekTo(ini)
            }
            delay(40)
        }
    }

    fun poner(esInicio: Boolean, t: Long) {
        val min = minOf(Tramo.MINIMO, dur)
        if (esInicio) {
            ini = t.coerceIn(0, dur - min)
            if (fin < ini + min) fin = ini + min
        } else {
            fin = t.coerceIn(min, dur)
            if (ini > fin - min) ini = fin - min
        }
        player.pause()
        player.seekTo(if (esInicio) ini else fin)
    }
    fun guardar(sustituir: Boolean) {
        player.pause()
        val (a, b) = ini to fin
        act.acciones.guardarEdicion(
            m, sustituir, "${m.nombre.substringBeforeLast('.')} (recorte).mp4", "video/mp4", { modelo.atras() },
        ) { salida ->
            val f = Tramo.cortar(act, m, a, b) { modelo.tarea = Tarea("Guardando", it) }
            try {
                f.inputStream().use { it.copyTo(salida) }
            } finally {
                f.delete()
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Paleta.Fondo).safeDrawingPadding()) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BotonIcono(Ico.Cerrar, "Salir de la edición") { modelo.atras() }
            Texto("Guardar un tramo", Modifier.weight(1f).padding(start = 6.dp), tam = 17.sp, peso = FontWeight.Bold)
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(22.dp))) {
            Lamina(player, Modifier.fillMaxSize())
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(28.dp)).background(Paleta.Panel).borde(RoundedCornerShape(28.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Tira(cuadros, dur, ini, fin, pos, { es, t -> poner(es, t) }) { player.seekTo(it) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CampoTiempo("Inicio", ini, Modifier.weight(1f)) { escribir = true }
                Box(
                    Modifier.size(54.dp).toque(descripcion = if (sonando) "Pausar" else "Probar el tramo") {
                        if (sonando) player.pause() else {
                            if (pos < ini || pos >= fin - 60) player.seekTo(ini)
                            player.play()
                        }
                    }.clip(CircleShape).background(Paleta.Claro),
                    contentAlignment = Alignment.Center,
                ) { Icono(if (sonando) Ico.Pausa else Ico.Reproducir, 24.dp, Paleta.Fondo, lleno = true) }
                CampoTiempo("Fin", fin, Modifier.weight(1f)) { escribir = false }
            }
            Texto("Dura ${textoTiempo(fin - ini, true)}", Modifier.fillMaxWidth(), tam = 12.sp, color = Paleta.Suave, alinear = TextAlign.Center)
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pildora("Sustituir", Modifier.weight(1f), Ico.Sustituir) { guardar(true) }
            Pildora("Guardar copia", Modifier.weight(1.25f), Ico.Copia, fuerte = true) { guardar(false) }
        }
    }
    escribir?.let { es ->
        EscribirTiempo(if (es) "Inicio del tramo" else "Fin del tramo", if (es) ini else fin, dur, { escribir = null }) { poner(es, it) }
    }
}

@Composable
private fun CampoTiempo(nombre: String, t: Long, modifier: Modifier, onToque: () -> Unit) {
    Column(
        modifier.toque(descripcion = "$nombre ${textoTiempo(t, true)}", onToque = onToque).clip(RoundedCornerShape(16.dp)).background(Paleta.Relieve)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Texto(nombre, tam = 11.sp, color = Paleta.Suave)
        Texto(textoTiempo(t, true), tam = 16.sp, peso = FontWeight.Medium)
    }
}

@Composable
private fun EscribirTiempo(titulo: String, t: Long, dur: Long, onCerrar: () -> Unit, onListo: (Long) -> Unit) {
    val s = t / 1000
    var min by remember { mutableStateOf(TextFieldValue("${s / 60}", TextRange(0, 9))) }
    var seg by remember { mutableStateOf(TextFieldValue("%02d".format(s % 60), TextRange(0, 9))) }
    val valor = ((min.text.toLongOrNull() ?: 0) * 60 + (seg.text.toLongOrNull() ?: 0)) * 1000
    Dialogo(onCerrar) {
        Texto(titulo, tam = 18.sp, peso = FontWeight.Bold)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Numero(min, "Minutos") { min = it }
            Texto(":", Modifier.padding(horizontal = 10.dp), tam = 26.sp, peso = FontWeight.Bold)
            Numero(seg, "Segundos") { seg = it }
        }
        Texto("El video dura ${textoTiempo(dur)}", Modifier.fillMaxWidth(), tam = 12.5.sp, color = Paleta.Suave, alinear = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pildora("Cancelar", Modifier.weight(1f)) { onCerrar() }
            Pildora("Listo", Modifier.weight(1f), fuerte = true, activo = valor <= dur + 999) {
                onListo(valor.coerceAtMost(dur))
                onCerrar()
            }
        }
    }
}

@Composable
private fun Numero(v: TextFieldValue, nombre: String, onCambio: (TextFieldValue) -> Unit) {
    BasicTextField(
        v, { if (it.text.length <= 3 && it.text.all(Char::isDigit)) onCambio(it) },
        Modifier.width(86.dp).clip(RoundedCornerShape(16.dp)).background(Paleta.Relieve).padding(vertical = 12.dp).semantics { contentDescription = nombre },
        textStyle = TextStyle(Paleta.Claro, 24.sp, FontWeight.Medium, fontFamily = Poppins, textAlign = TextAlign.Center),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        cursorBrush = SolidColor(Paleta.Claro),
    )
}

/** Tira de cuadros del video con los dos extremos que se arrastran. */
@Composable
private fun Tira(cuadros: Map<Int, Bitmap>, dur: Long, ini: Long, fin: Long, pos: Long, onMover: (Boolean, Long) -> Unit, onIr: (Long) -> Unit) {
    val mover by rememberUpdatedState(onMover)
    val ir by rememberUpdatedState(onIr)
    val limites by rememberUpdatedState(Triple(ini, fin, dur))
    Box(Modifier.fillMaxWidth().height(62.dp)) {
        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 5.dp).clip(RoundedCornerShape(10.dp)).background(Paleta.Relieve)) {
            for (i in 0 until 8) {
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    cuadros[i]?.let { Image(remember(it) { it.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
            }
        }
        Canvas(
            Modifier.fillMaxSize().semantics { contentDescription = "Tramo elegido" }.pointerInput(Unit) {
                val mg = 14.dp.toPx()
                val w = size.width - mg * 2
                awaitEachGesture {
                    val a = awaitFirstDown()
                    a.consume()
                    val (i, f, d) = limites
                    val (xi, xf) = mg + w * i / d to mg + w * f / d
                    val cerca = 30.dp.toPx()
                    val di = abs(a.position.x - (xi - mg / 2))
                    val df = abs(a.position.x - (xf + mg / 2))
                    val cual = if (minOf(di, df) > cerca) null else di < df
                    fun t(x: Float) = (((x - mg) / w).coerceIn(0f, 1f) * d).toLong()
                    if (cual == null) ir(t(a.position.x))
                    drag(a.id) {
                        it.consume()
                        if (cual == null) ir(t(it.position.x)) else mover(cual, t(it.position.x))
                    }
                }
            },
        ) {
            val mg = 14.dp.toPx()
            val w = size.width - mg * 2
            val x0 = mg + w * ini / dur
            val x1 = mg + w * fin / dur
            val velo = Paleta.Panel.copy(alpha = .72f)
            drawRect(velo, Offset(mg, 5.dp.toPx()), Size(x0 - mg, size.height - 10.dp.toPx()))
            drawRect(velo, Offset(x1, 5.dp.toPx()), Size(mg + w - x1, size.height - 10.dp.toPx()))
            val g = 3.dp.toPx()
            drawRoundRect(Paleta.Claro, Offset(x0 - mg, g / 2), Size(x1 - x0 + mg * 2, size.height - g), CornerRadius(12.dp.toPx()), Stroke(g))
            for (x in listOf(x0 - mg, x1)) {
                drawRoundRect(Paleta.Claro, Offset(x, g / 2), Size(mg, size.height - g), CornerRadius(8.dp.toPx()))
                drawRoundRect(Paleta.Gris, Offset(x + mg / 2 - 1.dp.toPx(), size.height / 2 - 8.dp.toPx()), Size(2.dp.toPx(), 16.dp.toPx()), CornerRadius(2f))
            }
            if (pos in ini..fin) {
                val x = mg + w * pos / dur
                drawLine(androidx.compose.ui.graphics.Color.White, Offset(x, 2.dp.toPx()), Offset(x, size.height - 2.dp.toPx()), 2.dp.toPx())
            }
        }
    }
}
