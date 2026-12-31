package com.bernardofunes.repromedia

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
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

/** Marco común de los visores: arriba volver y título, abajo una sola barra plana con las acciones. */
@Composable
fun ControlesVisor(visible: Boolean, titulo: String, detalle: String?, acciones: List<AccionVisor>, onAtras: () -> Unit) {
    AnimatedVisibility(visible, enter = fadeIn(tween(160)), exit = fadeOut(tween(160))) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(.3f to Paleta.Fondo.copy(alpha = .8f), 1f to Paleta.Fondo.copy(alpha = 0f)))
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(start = 8.dp, end = 16.dp, top = 6.dp, bottom = 26.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BotonIcono(Ico.Atras, "Atrás", onToque = onAtras)
                    Column(Modifier.weight(1f)) {
                        Texto(titulo, tam = 15.sp, peso = FontWeight.Medium, lineas = 1)
                        if (detalle != null) Texto(detalle, tam = 11.5.sp, color = Paleta.Suave, lineas = 1)
                    }
                }
            }
            if (acciones.isNotEmpty()) {
                Row(
                    Modifier.align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                        .padding(horizontal = 16.dp, vertical = 12.dp).widthIn(max = 460.dp).fillMaxWidth()
                        .clip(RoundedCornerShape(26.dp)).background(Paleta.Panel.copy(alpha = .94f)).borde(RoundedCornerShape(26.dp)).padding(vertical = 8.dp),
                ) {
                    acciones.forEach { a ->
                        Column(
                            Modifier.weight(1f).toque(descripcion = a.nombre, onToque = a.hacer).padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icono(a.glifo, 23.dp)
                            Texto(a.nombre, tam = 11.sp, color = Paleta.Suave, lineas = 1, alinear = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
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
            controles, textoFecha(fechaDe(m.tomado)), m.nombre,
            listOf(
                AccionVisor(Ico.Compartir, "Compartir") { act.acciones.compartir(listOf(m)) },
                AccionVisor(Ico.Editar, "Editar") { modelo.abrir(Pantalla.EditarImagen(m)) },
                AccionVisor(Ico.Boveda, "Bóveda") { modelo.moverABoveda(act, listOf(m)) { if (lista.size == 1) modelo.pila.remove(p) } },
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
            controles, "Imagen", null,
            listOf(AccionVisor(Ico.Compartir, "Compartir") { act.acciones.compartirUris(listOf(p.uri), "image/*") }),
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
                        extra = {
                            BotonIcono(Ico.Sacar, "Sacar de la bóveda") { act.acciones.sacarDeBoveda(listOf(x)) }
                            BotonIcono(Ico.Borrar, "Eliminar") { borrar = true }
                        },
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
                controles, textoFecha(fechaDe(e.tomado)), e.nombre,
                listOf(
                    AccionVisor(Ico.Sacar, "Sacar") { act.acciones.sacarDeBoveda(listOf(e)) },
                    AccionVisor(Ico.Borrar, "Eliminar") { borrar = true },
                ),
            ) { modelo.atras() }
        }
        if (borrar) {
            Confirmar("¿Eliminar de la bóveda?", "Se borra para siempre: lo que está en la bóveda no pasa por la papelera.", "Eliminar", { borrar = false }) {
                act.acciones.borrarDeBoveda(listOf(e))
            }
        }
    }
}
