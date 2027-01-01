package com.bernardofunes.repromedia

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.ZoomableContentLocation
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState
import me.saket.telephoto.zoomable.zoomable

data class AccionVisor(val glifo: String, val nombre: String, val hacer: () -> Unit)

/** Fila de arriba: volver, título al centro y, a la derecha, el menú con lo que se usa menos. */
@Composable
fun BoxScope.FilaSuperior(titulo: String, onAtras: () -> Unit, onMenu: (() -> Unit)?) {
    Row(
        Modifier.align(Alignment.TopCenter).fillMaxWidth()
            .background(Brush.verticalGradient(0f to Paleta.Fondo.copy(alpha = .85f), .45f to Paleta.Fondo.copy(alpha = .6f), 1f to Paleta.Fondo.copy(alpha = 0f)))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 34.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BotonIcono(Ico.Volver, "Atrás", onToque = onAtras)
        Texto(titulo, Modifier.weight(1f).padding(horizontal = 8.dp), tam = 16.sp, lineas = 1, alinear = TextAlign.Center)
        if (onMenu != null) BotonIcono(Ico.Menu, "Más opciones", onToque = onMenu) else Spacer(Modifier.size(46.dp))
    }
}

/** Menú pequeño de los tres puntos. Se cierra al tocar fuera. */
@Composable
fun MenuVisor(detalles: List<String>, acciones: List<AccionVisor>, onCerrar: () -> Unit) {
    BackHandler(onBack = onCerrar)
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onCerrar() } }) {
        val forma = RoundedCornerShape(20.dp)
        Column(
            Modifier.align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(top = 54.dp, end = 12.dp).width(244.dp).clip(forma).background(Paleta.Panel).borde(forma).padding(vertical = 8.dp),
        ) {
            if (detalles.isNotEmpty()) {
                Column(Modifier.padding(horizontal = 18.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    detalles.forEach { Texto(it, tam = 12.sp, color = Paleta.Suave, lineas = 2) }
                }
            }
            acciones.forEach { a ->
                Row(
                    Modifier.fillMaxWidth().toque(descripcion = a.nombre) {
                        onCerrar()
                        a.hacer()
                    }.padding(horizontal = 18.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icono(a.glifo, 21.dp)
                    Texto(a.nombre, tam = 14.sp, lineas = 1)
                }
            }
        }
    }
}

/** Marco común de los visores: solo iconos sobre la imagen, sin paneles. */
@Composable
fun ControlesVisor(
    visible: Boolean,
    titulo: String,
    detalles: List<String>,
    abajo: List<AccionVisor>,
    menu: List<AccionVisor>,
    onAtras: () -> Unit,
) {
    var abierto by remember { mutableStateOf(false) }
    AnimatedVisibility(visible, enter = fadeIn(tween(160)), exit = fadeOut(tween(160))) {
        Box(Modifier.fillMaxSize()) {
            FilaSuperior(titulo, onAtras, if (menu.isEmpty() && detalles.isEmpty()) null else ({ abierto = true }))
            if (abajo.isNotEmpty()) {
                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(0f to Paleta.Fondo.copy(alpha = 0f), .55f to Paleta.Fondo.copy(alpha = .6f), 1f to Paleta.Fondo.copy(alpha = .85f)))
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                        .padding(start = 52.dp, end = 52.dp, top = 40.dp, bottom = 14.dp),
                    horizontalArrangement = if (abajo.size == 1) Arrangement.Center else Arrangement.SpaceBetween,
                ) {
                    abajo.forEach { a -> BotonIcono(a.glifo, a.nombre, tam = 26.dp, caja = 50.dp, onToque = a.hacer) }
                }
            }
        }
    }
    if (abierto) MenuVisor(detalles, menu) { abierto = false }
}

@Composable
fun VisorImagenes(modelo: Modelo, p: Pantalla.VerImagen) {
    val act = LocalActividad.current
    // Si algo se elimina o se mueve, la lista se actualiza sin cerrar el visor.
    val vivos = modelo.imagenes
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
    var controles by remember { mutableStateOf(true) }
    val m = lista[hojas.currentPage.coerceIn(0, lista.lastIndex)]
    BarrasDelSistema(controles)
    Box(Modifier.fillMaxSize().background(Paleta.Fondo)) {
        HorizontalPager(hojas, Modifier.fillMaxSize(), pageSpacing = 18.dp, key = { lista.getOrNull(it)?.id ?: it }) { i ->
            val foto = lista.getOrNull(i) ?: return@HorizontalPager
            ZoomableAsyncImage(
                model = foto.uri,
                contentDescription = foto.nombre,
                modifier = Modifier.fillMaxSize(),
                state = rememberZoomableImageState(rememberZoomableState(ZoomSpec(maxZoomFactor = 6f))),
                onClick = { controles = !controles },
            )
        }
        ControlesVisor(
            controles, "${hojas.currentPage.coerceIn(0, lista.lastIndex) + 1} de ${lista.size}",
            listOf(m.nombre, textoFecha(fechaDe(m.tomado))),
            abajo = listOf(
                AccionVisor(Ico.Compartir, "Compartir") { act.acciones.compartir(listOf(m)) },
                AccionVisor(Ico.Lapiz, "Editar") { modelo.abrir(Pantalla.EditarImagen(m)) },
            ),
            menu = listOf(
                AccionVisor(Ico.Boveda, "Mover a la bóveda") { modelo.moverABoveda(act, listOf(m)) { if (lista.size == 1) modelo.pila.remove(p) } },
                AccionVisor(Ico.Borrar, "Eliminar") { act.acciones.aPapelera(listOf(m)) { if (lista.size == 1) modelo.pila.remove(p) } },
            ),
        ) { modelo.atras() }
    }
}

/** Foto abierta desde otra aplicación que no está en la galería del teléfono. */
@Composable
fun VisorExterno(modelo: Modelo, p: Pantalla.Externo) {
    val act = LocalActividad.current
    var controles by remember { mutableStateOf(true) }
    BarrasDelSistema(controles)
    Box(Modifier.fillMaxSize().background(Paleta.Fondo)) {
        ZoomableAsyncImage(p.uri, null, Modifier.fillMaxSize(), onClick = { controles = !controles })
        ControlesVisor(
            controles, "Imagen", emptyList(),
            abajo = listOf(AccionVisor(Ico.Compartir, "Compartir") { act.acciones.compartirUris(listOf(p.uri), "image/*") }),
            menu = emptyList(),
        ) { modelo.atras() }
    }
}

/** Visor de la bóveda: descifra en memoria, nunca escribe la imagen en claro. */
@Composable
fun VisorBoveda(modelo: Modelo, p: Pantalla.VerBoveda) {
    val act = LocalActividad.current
    val vivos by modelo.boveda.elementos.collectAsState()
    val lista = remember(vivos, p) {
        val ids = vivos.associateBy { it.id }
        p.lista.mapNotNull { ids[it.id] }
    }
    if (lista.isEmpty()) {
        LaunchedEffect(Unit) { modelo.pila.remove(p) }
        return
    }
    val hojas = rememberPagerState(remember(p) { p.empezarEn(lista.map { it.id }, p.inicio) }) { lista.size }
    LaunchedEffect(hojas.settledPage, lista) { p.recordar(hojas.settledPage, lista.getOrNull(hojas.settledPage)?.id) }
    var controles by remember { mutableStateOf(true) }
    var borrar by remember { mutableStateOf(false) }
    val e = lista[hojas.currentPage.coerceIn(0, lista.lastIndex)]
    AlSalirDelVideo(e.esVideo)
    if (!e.esVideo) BarrasDelSistema(controles)
    Box(Modifier.fillMaxSize().background(Paleta.Fondo)) {
        HorizontalPager(hojas, Modifier.fillMaxSize(), pageSpacing = 18.dp, key = { lista.getOrNull(it)?.id ?: "$it" }) { i ->
            val x = lista.getOrNull(i) ?: return@HorizontalPager
            if (x.esVideo) {
                if (hojas.settledPage != i) {
                    Portada(MiniaturaBoveda(x.id))
                } else {
                    Reproductor(
                        Boveda.uri(x.id), Boveda.Fuente.Fabrica(modelo.boveda), x.nombre, onAtras = { modelo.atras() },
                        portada = MiniaturaBoveda(x.id),
                        detalles = listOf(textoFecha(fechaDe(x.tomado))),
                        menu = listOf(
                            AccionVisor(Ico.Sacar, "Sacar de la bóveda") { act.acciones.sacarDeBoveda(listOf(x)) },
                            AccionVisor(Ico.Borrar, "Eliminar") { borrar = true },
                        ),
                    )
                }
            } else {
                val b by produceState<Bitmap?>(null, x.id) { value = modelo.boveda.imagen(x.id) }
                val zoom = rememberZoomableState(ZoomSpec(maxZoomFactor = 6f))
                b?.let { foto ->
                    LaunchedEffect(foto) {
                        zoom.setContentLocation(ZoomableContentLocation.scaledInsideAndCenterAligned(Size(foto.width.toFloat(), foto.height.toFloat())))
                    }
                    Image(
                        foto.asImageBitmap(), x.nombre, Modifier.fillMaxSize().zoomable(zoom, onClick = { controles = !controles }),
                        contentScale = ContentScale.Fit,
                    )
                } ?: Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Girando() }
            }
        }
        if (!e.esVideo) {
            ControlesVisor(
                controles, "${hojas.currentPage.coerceIn(0, lista.lastIndex) + 1} de ${lista.size}",
                listOf(e.nombre, textoFecha(fechaDe(e.tomado))),
                abajo = listOf(
                    AccionVisor(Ico.Sacar, "Sacar") { act.acciones.sacarDeBoveda(listOf(e)) },
                    AccionVisor(Ico.Borrar, "Eliminar") { borrar = true },
                ),
                menu = emptyList(),
            ) { modelo.atras() }
        }
        if (borrar) {
            Confirmar("¿Eliminar de la bóveda?", "Se borra para siempre: lo que está en la bóveda no pasa por la papelera.", "Eliminar", { borrar = false }) {
                act.acciones.borrarDeBoveda(listOf(e))
            }
        }
    }
}
