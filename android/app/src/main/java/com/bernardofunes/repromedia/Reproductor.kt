package com.bernardofunes.repromedia

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Lo que avanza o retrocede cada toque. */
const val SALTO = 15_000L

/** Muestra u oculta la hora y los botones del teléfono junto con los controles. */
@Composable
fun BarrasDelSistema(visibles: Boolean) {
    val act = LocalActividad.current
    val control = remember { WindowCompat.getInsetsController(act.window, act.window.decorView) }
    LaunchedEffect(visibles) {
        control.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (visibles) control.show(WindowInsetsCompat.Type.systemBars()) else control.hide(WindowInsetsCompat.Type.systemBars())
    }
    DisposableEffect(Unit) { onDispose { control.show(WindowInsetsCompat.Type.systemBars()) } }
}

fun crearReproductor(ctx: Context, fuente: DataSource.Factory?): ExoPlayer =
    ExoPlayer.Builder(ctx, DefaultRenderersFactory(ctx).setEnableDecoderFallback(true))
        .apply { if (fuente != null) setMediaSourceFactory(DefaultMediaSourceFactory(fuente)) }
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .setSeekBackIncrementMs(SALTO)
        .setSeekForwardIncrementMs(SALTO)
        .build()

/** La imagen del video, sin controles propios. */
@Composable
fun Lamina(player: Player, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { c ->
            PlayerView(c).apply {
                useController = false
                layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
                setShutterBackgroundColor(0xFF1E1E1E.toInt())
                setBackgroundColor(0xFF1E1E1E.toInt())
            }
        },
        modifier = modifier,
        update = { it.player = player },
        onRelease = { it.player = null },
    )
}

/** La miniatura del video mientras se pasa a él o mientras carga. */
@Composable
fun Portada(modelo: Any) {
    AsyncImage(modelo, null, Modifier.fillMaxSize().background(Paleta.Fondo), contentScale = ContentScale.Fit)
}

/** El giro y el silencio duran mientras se ven videos; al salir, el teléfono vuelve a lo normal. */
@Composable
fun AlSalirDelVideo(enVideo: Boolean = true) {
    val act = LocalActividad.current
    DisposableEffect(enVideo) {
        onDispose {
            if (enVideo) {
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                act.modelo.mudo = false
            }
        }
    }
}

@Composable
fun Reproductor(
    uri: Uri,
    fuente: DataSource.Factory?,
    titulo: String,
    onAtras: () -> Unit,
    portada: Any? = null,
    detalles: List<String> = emptyList(),
    menu: List<AccionVisor> = emptyList(),
    onEditar: (() -> Unit)? = null,
) {
    val act = LocalActividad.current
    val player = remember(uri) {
        crearReproductor(act, fuente).apply {
            setMediaItem(MediaItem.fromUri(uri))
            playWhenReady = true
            volume = if (act.modelo.mudo) 0f else 1f
            prepare()
        }
    }
    var sonando by remember { mutableStateOf(true) }
    var fin by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var conImagen by remember { mutableStateOf(false) }
    var cargando by remember { mutableStateOf(true) }
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var arrastre by remember { mutableStateOf<Float?>(null) }
    var controles by remember { mutableStateOf(true) }
    var menuAbierto by remember { mutableStateOf(false) }
    var volumenAbierto by remember { mutableStateOf(false) }
    var toques by remember { mutableIntStateOf(0) } // reinicia la cuenta para ocultar los controles

    DisposableEffect(player) {
        val oyente = object : Player.Listener {
            override fun onIsPlayingChanged(si: Boolean) {
                act.window.decorView.keepScreenOn = si
            }
            override fun onPlayWhenReadyChanged(si: Boolean, motivo: Int) {
                sonando = si
            }
            override fun onPlaybackStateChanged(e: Int) {
                fin = e == Player.STATE_ENDED
                cargando = e == Player.STATE_BUFFERING
                if (fin) controles = true
            }
            override fun onRenderedFirstFrame() {
                conImagen = true
            }
            override fun onPlayerError(e: PlaybackException) {
                error = when (e.errorCode) {
                    in 3000..3999 -> "Este formato de video no se puede abrir en Android."
                    in 4000..4999 -> "Este teléfono no puede decodificar este video."
                    else -> "No se pudo abrir el video."
                }
            }
        }
        player.addListener(oyente)
        onDispose {
            player.removeListener(oyente)
            player.release()
            act.window.decorView.keepScreenOn = false
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    // No sigue sonando detrás del PIN de la bóveda ni mientras se guarda algo.
    val tapado = act.modelo.paraBoveda != null || act.modelo.tarea != null
    LaunchedEffect(tapado) { if (tapado) player.pause() }
    LaunchedEffect(player) {
        while (true) {
            pos = player.currentPosition
            dur = player.duration.coerceAtLeast(0)
            delay(if (player.isPlaying) 120 else 260)
        }
    }
    LaunchedEffect(controles, sonando, toques, arrastre == null, menuAbierto) {
        if (!controles) volumenAbierto = false
        if (controles && sonando && arrastre == null && !menuAbierto) {
            delay(3200)
            controles = false
        }
    }
    BarrasDelSistema(controles)

    // ── Volumen: el del teléfono, igual que con sus botones ──
    val audio = remember { act.getSystemService(AudioManager::class.java) }
    val volMax = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat() }
    var volumen by remember { mutableFloatStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC) / volMax) }
    var mudo by act.modelo::mudo
    var verVolumen by remember { mutableIntStateOf(0) }
    LaunchedEffect(controles) {
        while (controles) { // también refleja los botones físicos
            val v = audio.getStreamVolume(AudioManager.STREAM_MUSIC) / volMax
            if ((v * volMax).roundToInt() != (volumen * volMax).roundToInt()) volumen = v
            delay(300)
        }
    }
    fun ponerVolumen(v: Float) {
        volumen = v.coerceIn(0f, 1f)
        if (mudo && volumen > 0f) {
            mudo = false
            player.volume = 1f
        }
        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, (volumen * volMax).roundToInt(), 0) }
        toques++
    }
    fun silenciar() {
        mudo = !mudo
        player.volume = if (mudo) 0f else 1f
        toques++
    }

    // ── Saltos de 15 segundos ──
    var destello by remember { mutableStateOf<Pair<Boolean, Int>?>(null) }
    val brillo = remember { Animatable(0f) }
    LaunchedEffect(destello) {
        if (destello != null) {
            brillo.snapTo(1f)
            delay(380)
            brillo.animateTo(0f, tween(260))
            destello = null
        }
    }
    fun saltar(adelante: Boolean, conDestello: Boolean) {
        val d = if (dur > 0) dur else Long.MAX_VALUE
        val nuevo = (player.currentPosition + if (adelante) SALTO else -SALTO).coerceIn(0, d)
        player.setSeekParameters(SeekParameters.EXACT)
        player.seekTo(nuevo)
        pos = nuevo
        toques++
        if (conDestello) destello = adelante to ((destello?.takeIf { it.first == adelante }?.second ?: 0) + 15)
    }
    fun alternar() {
        if (fin) player.seekTo(0)
        if (fin || !sonando) player.play() else player.pause()
        toques++
    }

    Box(Modifier.fillMaxSize().background(Paleta.Fondo)) {
        Lamina(player, Modifier.fillMaxSize())
        if (portada != null && !conImagen && error == null) Portada(portada)

        // Un toque: controles. Doble toque: izquierda retrocede y derecha avanza. Deslizar en la derecha: volumen.
        Box(
            Modifier.fillMaxSize()
                .semantics { contentDescription = "Video" }
                .pointerInput(player) {
                    detectTapGestures(
                        onTap = { controles = !controles },
                        onDoubleTap = { saltar(it.x > size.width / 2, true) },
                    )
                }
                .pointerInput(player) {
                    var activo = false
                    detectVerticalDragGestures(
                        onDragStart = { activo = it.x > size.width / 2 && it.y > size.height * .12f },
                        onDragEnd = { if (activo) verVolumen++ },
                    ) { cambio, dy ->
                        if (activo) {
                            cambio.consume()
                            verVolumen++
                            ponerVolumen(volumen - dy / (size.height * .6f))
                        }
                    }
                },
        )

        destello?.let { (adelante, segundos) ->
            Box(
                Modifier.align(if (adelante) Alignment.CenterEnd else Alignment.CenterStart).fillMaxHeight().fillMaxWidth(.42f)
                    .graphicsLayer { alpha = brillo.value }
                    .clip(MediaLuna(adelante)).background(Paleta.Claro.copy(alpha = .16f)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icono(if (adelante) Ico.Adelantar else Ico.Retroceder, 34.dp)
                    Texto("$segundos s", peso = FontWeight.Medium)
                }
            }
        }

        IndicadorVolumen(verVolumen, if (mudo) 0f else volumen, Modifier.align(Alignment.TopCenter))

        if (error != null) {
            Column(
                Modifier.align(Alignment.Center).padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Icono(Ico.Aviso, 44.dp, Paleta.Suave)
                Texto(error!!, color = Paleta.Suave, alinear = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }

        AnimatedVisibility(controles, enter = fadeIn(tween(150)), exit = fadeOut(tween(200))) {
            Box(Modifier.fillMaxSize()) {
                // Un velo parejo y leve: los iconos se leen también sobre videos claros.
                Box(Modifier.fillMaxSize().background(Paleta.Fondo.copy(alpha = .22f)))
                FilaSuperior(titulo.substringBeforeLast('.'), onAtras, if (menu.isEmpty()) null else ({ menuAbierto = true }))
                // Centro
                if (error == null) {
                    Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                        BotonIcono(Ico.Retroceder, "Retroceder 15 segundos", tam = 42.dp, caja = 64.dp) { saltar(false, false) }
                        Box(
                            Modifier.size(76.dp).toque(descripcion = if (fin) "Repetir" else if (sonando) "Pausar" else "Reproducir") { alternar() },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (cargando && sonando && !fin) Girando(40.dp, Paleta.Claro)
                            else Icono(if (fin) Ico.Repetir else if (sonando) Ico.Pausa else Ico.Reproducir, 54.dp, lleno = !fin)
                        }
                        BotonIcono(Ico.Adelantar, "Avanzar 15 segundos", tam = 42.dp, caja = 64.dp) { saltar(true, false) }
                    }
                }
                // Abajo: una línea fina, el tiempo y tres iconos.
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(0f to Paleta.Fondo.copy(alpha = 0f), .5f to Paleta.Fondo.copy(alpha = .6f), 1f to Paleta.Fondo.copy(alpha = .85f)))
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                        .padding(start = 22.dp, end = 22.dp, top = 40.dp, bottom = 14.dp),
                ) {
                    val v = if (mudo) 0f else volumen
                    val altavoz = if (v == 0f) Ico.Silencio else if (v < .5f) Ico.VolumenBajo else Ico.Volumen
                    AnimatedVisibility(volumenAbierto, Modifier.align(Alignment.End), enter = fadeIn(tween(140)), exit = fadeOut(tween(140))) {
                        Row(Modifier.width(230.dp), verticalAlignment = Alignment.CenterVertically) {
                            BotonIcono(if (mudo) Ico.Silencio else Ico.Volumen, if (mudo) "Activar sonido" else "Silenciar", tam = 21.dp) { silenciar() }
                            LineaTiempo(v, Modifier.weight(1f), "Nivel de volumen", onArrastre = { ponerVolumen(it) }) { ponerVolumen(it) }
                        }
                    }
                    val f = arrastre ?: if (dur > 0) pos.toFloat() / dur else 0f
                    LineaTiempo(f, descripcion = "Línea de tiempo", onArrastre = {
                        arrastre = it
                        player.setSeekParameters(SeekParameters.CLOSEST_SYNC)
                        player.seekTo((it * dur).toLong())
                    }) {
                        player.setSeekParameters(SeekParameters.EXACT)
                        player.seekTo((it * dur).toLong())
                        pos = (it * dur).toLong()
                        arrastre = null
                        toques++
                    }
                    // Los iconos llegan al mismo borde que la línea: su área de toque es más ancha que el dibujo.
                    Row(Modifier.layout { m, c ->
                        val extra = 11.dp.roundToPx()
                        val q = m.measure(c.copy(maxWidth = c.maxWidth + extra, minWidth = 0))
                        layout(c.maxWidth, q.height) { q.placeRelative(0, 0) }
                    }, verticalAlignment = Alignment.CenterVertically) {
                        Texto("${textoTiempo((f * dur).toLong())} / ${textoTiempo(dur)}", Modifier.weight(1f), tam = 13.5.sp, lineas = 1)
                        BotonIcono(altavoz, "Volumen") {
                            volumenAbierto = !volumenAbierto
                            toques++
                        }
                        if (onEditar != null) BotonIcono(Ico.Lapiz, "Editar: guardar un tramo", onToque = onEditar)
                        val acostado = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                        BotonIcono(Ico.Completa, if (acostado) "Salir de pantalla completa" else "Pantalla completa") {
                            act.requestedOrientation =
                                if (acostado) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            toques++
                        }
                    }
                }
            }
        }
        if (menuAbierto) MenuVisor(detalles, menu) { menuAbierto = false }
    }
}

private fun MediaLuna(derecha: Boolean) = GenericShape { s, _ ->
    val c = s.width * .28f
    if (derecha) {
        moveTo(s.width, 0f)
        lineTo(c, 0f)
        quadraticTo(-c, s.height / 2, c, s.height)
        lineTo(s.width, s.height)
    } else {
        moveTo(0f, 0f)
        lineTo(s.width - c, 0f)
        quadraticTo(s.width + c, s.height / 2, s.width - c, s.height)
        lineTo(0f, s.height)
    }
    close()
}

@Composable
private fun IndicadorVolumen(cambio: Int, v: Float, modifier: Modifier) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(cambio) {
        if (cambio > 0) {
            visible = true
            delay(900)
            visible = false
        }
    }
    AnimatedVisibility(visible, modifier, enter = fadeIn(), exit = fadeOut()) {
        Row(
            Modifier.safeDrawingPadding().padding(top = 58.dp).clip(RoundedCornerShape(22.dp)).background(Paleta.Panel).padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icono(if (v == 0f) Ico.Silencio else Ico.Volumen, 20.dp)
            Box(Modifier.width(120.dp).height(4.dp).clip(CircleShape).background(Paleta.Gris)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(v).background(Paleta.Claro))
            }
        }
    }
}

/** Línea plana que se toca o se arrastra; sirve para el tiempo y para el volumen. */
@Composable
fun LineaTiempo(valor: Float, modifier: Modifier = Modifier, descripcion: String, onArrastre: (Float) -> Unit, onSoltar: (Float) -> Unit) {
    val arrastrar by rememberUpdatedState(onArrastre)
    val soltar by rememberUpdatedState(onSoltar)
    Canvas(
        modifier.fillMaxWidth().height(34.dp).semantics { contentDescription = descripcion }
            .pointerInput(Unit) { detectTapGestures { soltar((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) {
                var x = 0f
                detectHorizontalDragGestures(
                    onDragStart = { x = it.x },
                    onDragEnd = { soltar((x / size.width).coerceIn(0f, 1f)) },
                    onDragCancel = { soltar((x / size.width).coerceIn(0f, 1f)) },
                ) { cambio, dx ->
                    cambio.consume()
                    x += dx
                    arrastrar((x / size.width).coerceIn(0f, 1f))
                }
            },
    ) {
        val g = 3.dp.toPx()
        val y = size.height / 2
        val x = size.width * valor.coerceIn(0f, 1f)
        drawRoundRect(Paleta.Claro.copy(alpha = .35f), Offset(0f, y - g / 2), Size(size.width, g), CornerRadius(g))
        drawRoundRect(Paleta.Claro, Offset(0f, y - g / 2), Size(x, g), CornerRadius(g))
        drawCircle(Paleta.Claro, 6.5.dp.toPx(), Offset(x.coerceIn(6.5.dp.toPx(), size.width - 6.5.dp.toPx()), y))
    }
}

/** Videos de la galería: se pasa de uno a otro deslizando, igual que las imágenes. */
@Composable
fun VistaVideo(modelo: Modelo, p: Pantalla.VerVideo) {
    val act = LocalActividad.current
    val vivos = modelo.videos
    val lista = remember(vivos, p) {
        if (p.lista.size == 1 || vivos.isEmpty()) p.lista else {
            val ids = vivos.associateBy { it.id }
            p.lista.mapNotNull { ids[it.id] }
        }
    }
    if (lista.isEmpty()) {
        LaunchedEffect(Unit) { modelo.pila.remove(p) }
        return
    }
    val hojas = rememberPagerState(remember(p) { p.empezarEn(lista.map { it.id }, p.inicio) }) { lista.size }
    LaunchedEffect(hojas.settledPage, lista) { p.recordar(hojas.settledPage, lista.getOrNull(hojas.settledPage)?.id) }
    AlSalirDelVideo()
    HorizontalPager(
        hojas, Modifier.fillMaxSize().background(Paleta.Fondo), pageSpacing = 18.dp, key = { lista.getOrNull(it)?.id ?: it },
    ) { i ->
        val m = lista.getOrNull(i) ?: return@HorizontalPager
        // Solo se reproduce el que quedó en pantalla.
        if (hojas.settledPage != i) {
            Portada(Miniatura(m))
        } else {
            Reproductor(
                m.uri, null, m.nombre, onAtras = { modelo.atras() }, portada = Miniatura(m),
                detalles = listOf(textoFecha(fechaDe(m.tomado))),
                menu = listOf(
                    AccionVisor(Ico.Compartir, "Compartir") { act.acciones.compartir(listOf(m)) },
                    AccionVisor(Ico.Boveda, "Mover a la bóveda") { modelo.moverABoveda(act, listOf(m)) { modelo.pila.remove(p) } },
                    AccionVisor(Ico.Borrar, "Eliminar") { act.acciones.aPapelera(listOf(m)) { modelo.pila.remove(p) } },
                ),
                onEditar = { modelo.abrir(Pantalla.EditarVideo(m)) },
            )
        }
    }
}

/** Video abierto desde otra aplicación que no está en la galería del teléfono. */
@Composable
fun VideoExterno(modelo: Modelo, p: Pantalla.Externo) {
    val act = LocalActividad.current
    AlSalirDelVideo()
    Reproductor(
        p.uri, null, "Video", { modelo.atras() },
        menu = listOf(AccionVisor(Ico.Compartir, "Compartir") { act.acciones.compartirUris(listOf(p.uri), "video/*") }),
    )
}
