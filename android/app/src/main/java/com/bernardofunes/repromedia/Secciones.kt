package com.bernardofunes.repromedia

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage

val ALTO_PAISAJE = 268.dp

/** Celdas de la vista por orden de llegada, separadas por día. */
sealed interface Celda {
    data class Dia(val texto: String) : Celda
    data class Foto(val m: Medio, val grande: Boolean) : Celda
}

fun celdas(l: List<Medio>, destacar: Boolean): List<Celda> {
    val r = ArrayList<Celda>(l.size + 32)
    var dia: java.time.LocalDate? = null
    val hoy = java.time.LocalDate.now()
    l.forEachIndexed { i, m ->
        val d = fechaDe(m.agregado * 1000)
        if (d != dia) {
            r += Celda.Dia(textoFecha(d, hoy))
            dia = d
        }
        r += Celda.Foto(m, destacar && i == 0)
    }
    return r
}

/** Hasta dónde se ha bajado, para mover el paisaje; muy abajo ya no importa. */
fun LazyGridState.desplazado(): Float = if (firstVisibleItemIndex == 0) firstVisibleItemScrollOffset.toFloat() else 100_000f

@Composable
fun SeccionMedios(modelo: Modelo, video: Boolean, estado: LazyGridState, porCarpetas: Boolean, onModo: (Boolean) -> Unit) {
    val medios = if (video) modelo.videos else modelo.imagenes
    val lista = remember(medios) { celdas(medios, destacar = video) }
    val carpetas = remember(medios) { Galeria.carpetas(medios) }
    val columnas = if (porCarpetas) 2 else if (video) 2 else 3
    RejillaMedios(columnas, estado, if (porCarpetas || video) 10.dp else 5.dp) {
        item(span = { GridItemSpan(maxLineSpan) }, contentType = "cabeza") {
            Column(Modifier.padding(top = ALTO_PAISAJE - 92.dp)) {
                Texto(if (video) "Videos" else "Imágenes", tam = 32.sp, peso = FontWeight.Bold)
                Texto(
                    if (modelo.cargando) " " else if (video) cuenta(medios.size, "video", "videos") else cuenta(medios.size, "imagen", "imágenes"),
                    tam = 13.5.sp, color = Paleta.Suave,
                )
                Selector(listOf("Recientes", "Carpetas"), if (porCarpetas) 1 else 0, Modifier.padding(top = 18.dp, bottom = 6.dp)) { onModo(it == 1) }
                if (modelo.parcial) AvisoParcial()
            }
        }
        if (medios.isEmpty() && !modelo.cargando) {
            item(span = { GridItemSpan(maxLineSpan) }) { Vacio(if (video) Ico.Video else Ico.Imagen, if (video) "Aquí aparecerán sus videos" else "Aquí aparecerán sus imágenes") }
        } else if (porCarpetas) {
            items(carpetas, key = { "c${it.id}" }, contentType = { "carpeta" }) { c ->
                TarjetaCarpeta(c, video) { modelo.abrir(Pantalla.VerCarpeta(c.id, c.nombre, video)) }
            }
        } else {
            fotos(modelo, lista, medios)
        }
    }
}

@Composable
private fun AvisoParcial() {
    val act = LocalActividad.current
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(RoundedCornerShape(16.dp)).background(Paleta.Panel).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Texto("Solo ve los archivos que permitió.", Modifier.weight(1f), tam = 12.5.sp, color = Paleta.Suave)
        Pildora("Ver todos") { act.pedirPermiso() }
    }
}

@Composable
fun RejillaMedios(columnas: Int, estado: LazyGridState, hueco: Dp, abajo: Dp = ALTO_BARRA + 14.dp, contenido: LazyGridScope.() -> Unit) {
    val libre = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyVerticalGrid(
        GridCells.Fixed(columnas), Modifier.fillMaxSize(), estado,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = abajo + libre),
        horizontalArrangement = Arrangement.spacedBy(hueco),
        verticalArrangement = Arrangement.spacedBy(hueco),
        content = contenido,
    )
}

fun LazyGridScope.fotos(modelo: Modelo, lista: List<Celda>, medios: List<Medio>, marcarSiempre: Boolean = false) {
    items(
        lista,
        key = { if (it is Celda.Foto) it.m.id else (it as Celda.Dia).texto },
        span = { GridItemSpan(if (it is Celda.Foto && !it.grande) 1 else maxLineSpan) },
        contentType = { if (it is Celda.Dia) "dia" else if ((it as Celda.Foto).grande) "grande" else "foto" },
    ) { c ->
        when (c) {
            is Celda.Dia -> Texto(c.texto, Modifier.padding(top = 12.dp, bottom = 3.dp), tam = 13.5.sp, peso = FontWeight.Medium, color = Paleta.Suave)
            is Celda.Foto -> CeldaFoto(modelo, c.m, c.grande, medios, marcarSiempre)
        }
    }
}

@Composable
private fun CeldaFoto(modelo: Modelo, m: Medio, grande: Boolean, medios: List<Medio>, marcarSiempre: Boolean) {
    val marcada = m.id in modelo.seleccion
    val eligiendo = marcarSiempre || modelo.seleccion.isNotEmpty()
    val radio = if (grande) 26.dp else if (m.esVideo) 18.dp else 12.dp
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(if (grande) 16f / 10 else if (m.esVideo) 4f / 3 else 1f)
            .toque(
                descripcion = (if (m.esVideo) "Video de " else "Imagen de ") + textoFechaHora(m.agregado * 1000),
                onLargo = { modelo.marcar(m) },
            ) {
                when {
                    eligiendo -> modelo.marcar(m)
                    m.esVideo -> modelo.abrir(Pantalla.VerVideo(medios, medios.indexOf(m).coerceAtLeast(0)))
                    else -> modelo.abrir(Pantalla.VerImagen(medios, medios.indexOf(m).coerceAtLeast(0)))
                }
            }
            .clip(RoundedCornerShape(radio))
            .background(Paleta.Panel),
    ) {
        AsyncImage(Miniatura(m), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (m.esVideo) {
            if (grande) {
                Box(Modifier.align(Alignment.Center).size(58.dp).clip(CircleShape).background(Paleta.Claro), contentAlignment = Alignment.Center) {
                    Icono(Ico.Reproducir, 26.dp, Paleta.Fondo, lleno = true)
                }
            }
            Duracion(m.duracion, Modifier.align(Alignment.BottomEnd).padding(if (grande) 14.dp else 8.dp))
        } else if (m.mime == "image/gif") {
            Duracion(-1, Modifier.align(Alignment.BottomEnd).padding(6.dp))
        }
        if (eligiendo) Marca(marcada, radio)
    }
}

@Composable
fun Duracion(ms: Long, modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(Paleta.Fondo.copy(alpha = .78f)).padding(horizontal = 8.dp, vertical = 3.dp)) {
        Texto(if (ms < 0) "GIF" else textoTiempo(ms), tam = 11.sp, peso = FontWeight.Medium)
    }
}

@Composable
fun BoxScope.Marca(marcada: Boolean, radio: Dp) {
    if (marcada) {
        Box(Modifier.matchParentSize().background(Paleta.Fondo.copy(alpha = .45f)).border(3.dp, Paleta.Claro, RoundedCornerShape(radio)))
    }
    Box(
        Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp).clip(CircleShape)
            .background(if (marcada) Paleta.Claro else Paleta.Fondo.copy(alpha = .5f))
            .border(1.5.dp, Paleta.Claro, CircleShape),
        contentAlignment = Alignment.Center,
    ) { if (marcada) Icono(Ico.Listo, 15.dp, Paleta.Fondo) }
}

@Composable
private fun TarjetaCarpeta(c: Carpeta, video: Boolean, onToque: () -> Unit) {
    Column(Modifier.fillMaxWidth().toque(onToque = onToque).clip(RoundedCornerShape(22.dp)).background(Paleta.Panel)) {
        AsyncImage(Miniatura(c.portada), null, Modifier.fillMaxWidth().aspectRatio(1.12f).background(Paleta.Relieve), contentScale = ContentScale.Crop)
        Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
            Texto(c.nombre, tam = 14.sp, peso = FontWeight.Medium, lineas = 1)
            Texto(if (video) cuenta(c.cuenta, "video", "videos") else cuenta(c.cuenta, "imagen", "imágenes"), tam = 12.sp, color = Paleta.Suave)
        }
    }
}

@Composable
fun Vacio(glifo: String, texto: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 60.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Icono(glifo, 44.dp, Paleta.Gris)
        Texto(texto, color = Paleta.Suave, alinear = TextAlign.Center)
    }
}

/** Velo superior para que la hora del teléfono se lea sobre las fotos. */
@Composable
fun VeloSuperior(visible: Float) {
    val alto = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(
        Modifier.fillMaxWidth().height(alto + 20.dp).graphicsLayer { alpha = visible }
            .background(Brush.verticalGradient(.35f to Paleta.Fondo.copy(alpha = .94f), 1f to Paleta.Fondo.copy(alpha = 0f))),
    )
}

/** Barra que aparece abajo al elegir archivos con un toque largo. */
@Composable
fun BarraSeleccion(modelo: Modelo, modifier: Modifier = Modifier) {
    val act = LocalActividad.current
    AnimatedVisibility(
        modelo.seleccion.isNotEmpty(), modifier,
        enter = slideInVertically(tween(220)) { it } + fadeIn(), exit = slideOutVertically(tween(180)) { it } + fadeOut(),
    ) {
        BackHandler { modelo.seleccion.clear() }
        Column(Modifier.fillMaxWidth().background(Paleta.Relieve).navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BotonIcono(Ico.Cerrar, "Cancelar selección") { modelo.seleccion.clear() }
                Texto(cuenta(modelo.seleccion.size, "elegido", "elegidos"), Modifier.weight(1f), peso = FontWeight.Medium)
                BotonIcono(Ico.Compartir, "Compartir") { act.acciones.compartir(modelo.seleccion.values.toList()) }
                BotonIcono(Ico.Boveda, "Mover a la bóveda") { modelo.moverABoveda(act, modelo.seleccion.values.toList()) }
                BotonIcono(Ico.Borrar, "Mover a la papelera") { act.acciones.aPapelera(modelo.seleccion.values.toList()) }
            }
        }
    }
}

/** Una carpeta abierta. */
@Composable
fun VistaCarpeta(modelo: Modelo, p: Pantalla.VerCarpeta) {
    val medios = if (p.video) modelo.videos else modelo.imagenes
    val propios = remember(medios, p.id) { medios.filter { it.carpetaId == p.id } }
    val lista = remember(propios) { celdas(propios, false) }
    LaunchedEffect(propios.isEmpty(), modelo.cargando) { if (propios.isEmpty() && !modelo.cargando) modelo.pila.remove(p) }
    Box(Modifier.fillMaxSize().background(Paleta.Fondo)) {
        RejillaMedios(if (p.video) 2 else 3, rememberLazyGridState(), if (p.video) 10.dp else 5.dp, 90.dp) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Cabecera(p.nombre, if (p.video) cuenta(propios.size, "video", "videos") else cuenta(propios.size, "imagen", "imágenes")) { modelo.atras() }
            }
            fotos(modelo, lista, propios)
        }
        VeloSuperior(1f)
        BarraSeleccion(modelo, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
fun Cabecera(titulo: String, detalle: String? = null, onAtras: () -> Unit) {
    Column(Modifier.statusBarsPadding().padding(top = 12.dp, bottom = 4.dp)) {
        BotonIcono(Ico.Atras, "Atrás", Modifier.offset(x = (-10).dp), onToque = onAtras)
        Texto(titulo, Modifier.padding(top = 6.dp), tam = 28.sp, peso = FontWeight.Bold, lineas = 2)
        if (detalle != null) Texto(detalle, tam = 13.5.sp, color = Paleta.Suave)
    }
}

/** Papelera de Android: lo eliminado se conserva 30 días. */
@Composable
fun VistaPapelera(modelo: Modelo) {
    val act = LocalActividad.current
    var version by remember { mutableIntStateOf(0) }
    val todo by produceState<List<Medio>?>(null, version) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { (Galeria.leer(act, true, true) + Galeria.leer(act, false, true)).sortedByDescending { it.modificado } }.getOrDefault(emptyList())
        }
    }
    DisposableEffect(Unit) { onDispose { modelo.seleccion.clear() } }
    val lista = remember(todo) { todo.orEmpty().map { Celda.Foto(it, false) } }
    Box(Modifier.fillMaxSize().background(Paleta.Fondo)) {
        RejillaMedios(3, rememberLazyGridState(), 5.dp, 100.dp) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Cabecera("Papelera", "Android elimina estos archivos a los 30 días") { modelo.atras() }
            }
            if (todo?.isEmpty() == true) {
                item(span = { GridItemSpan(maxLineSpan) }) { Vacio(Ico.Borrar, "La papelera está vacía") }
            }
            fotos(modelo, lista, todo.orEmpty(), marcarSiempre = true)
        }
        VeloSuperior(1f)
        if (modelo.seleccion.isNotEmpty()) {
            val l = modelo.seleccion.values.toList()
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Paleta.Relieve).navigationBarsPadding().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Pildora("Eliminar", Modifier.weight(1f), Ico.Borrar) { act.acciones.borrarDelTodo(l) { version++ } }
                Pildora("Restaurar", Modifier.weight(1f), Ico.Restaurar, fuerte = true) { act.acciones.restaurar(l) { version++ } }
            }
        }
    }
}
