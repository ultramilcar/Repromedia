package com.bernardofunes.repromedia

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val PIN_MIN = 4
private const val PIN_MAX = 12

@Composable
fun SeccionBoveda(modelo: Modelo, estadoRejilla: LazyGridState) {
    val estado by modelo.boveda.estado.collectAsState()
    if (estado == Boveda.Estado.Abierta) {
        ContenidoBoveda(modelo, estadoRejilla)
    } else {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().padding(top = 96.dp, bottom = ALTO_BARRA).navigationBarsPadding(),
        ) { Puerta(modelo, estado, Modifier.weight(1f)) }
    }
}

/** Crea el PIN la primera vez y después lo pide para entrar. */
@Composable
fun Puerta(modelo: Modelo, estado: Boveda.Estado, modifier: Modifier = Modifier) {
    val act = LocalActividad.current
    val ambito = rememberCoroutineScope()
    if (estado == Boveda.Estado.SinCrear) {
        var primero by remember { mutableStateOf<String?>(null) }
        var nota by remember { mutableStateOf<String?>(null) }
        var fallos by remember { mutableIntStateOf(0) }
        var creando by remember { mutableStateOf(false) }
        Teclado(
            titulo = if (primero == null) "Cree el PIN de su bóveda" else "Repita el PIN",
            nota = nota ?: if (primero == null) "De 4 a 12 números. Nadie puede recuperarlo por usted: guárdelo bien." else "Para confirmar que lo escribió bien.",
            error = nota != null, fallos = fallos, modifier = modifier, activo = !creando, ocupado = creando,
        ) { pin ->
            when {
                primero == null -> {
                    primero = pin
                    nota = null
                }
                primero != pin -> {
                    primero = null
                    nota = "No coinciden. Escríbalo de nuevo."
                    fallos++
                }
                else -> {
                    creando = true
                    ambito.launch {
                        runCatching { modelo.boveda.crear(pin) }.onFailure {
                            primero = null
                            modelo.avisar("No se pudo crear la bóveda. Inténtelo de nuevo.", true)
                        }
                        creando = false
                    }
                }
            }
        }
    } else {
        PedirPin(
            modelo, "Escriba su PIN", modifier, conHuella = true,
            onPin = { modelo.boveda.abrir(it) },
        ) {}
        val hay = remember { modelo.boveda.conHuella && act.hayHuella }
        LaunchedEffect(Unit) {
            if (hay) {
                delay(250)
                abrirConHuella(act, modelo) { c -> ambito.launch { modelo.boveda.abrirConHuella(c) } }
            }
        }
    }
}

private fun abrirConHuella(act: MainActivity, modelo: Modelo, alReconocer: (javax.crypto.Cipher) -> Unit) {
    val c = modelo.boveda.cifradorParaAbrirConHuella()
    if (c == null) modelo.avisar("La huella cambió en el teléfono. Entre con su PIN y actívela de nuevo.", true)
    else act.pedirHuella("Abrir la bóveda", c, alReconocer)
}

@Composable
fun PedirPin(
    modelo: Modelo,
    titulo: String,
    modifier: Modifier = Modifier,
    conHuella: Boolean = false,
    alHuella: () -> Unit = {},
    onPin: suspend (String) -> Boveda.Apertura,
    onBien: (String) -> Unit,
) {
    val act = LocalActividad.current
    val ambito = rememberCoroutineScope()
    var espera by remember { mutableLongStateOf(modelo.boveda.espera()) }
    var nota by remember { mutableStateOf<String?>(null) }
    var fallos by remember { mutableIntStateOf(0) }
    var probando by remember { mutableStateOf(false) }
    LaunchedEffect(espera > 0) {
        while (espera > 0) {
            delay(1000)
            espera = modelo.boveda.espera()
            if (espera == 0L) nota = null
        }
    }
    Teclado(
        titulo,
        nota = if (espera > 0) "Demasiados intentos. Espere ${if (espera >= 60) "${(espera + 59) / 60} min" else "$espera s"}." else nota ?: " ",
        error = nota != null || espera > 0, fallos = fallos, modifier = modifier, activo = espera <= 0 && !probando, ocupado = probando,
        onHuella = if (conHuella && modelo.boveda.conHuella && act.hayHuella) {
            { abrirConHuella(act, modelo) { c -> ambito.launch { if (modelo.boveda.abrirConHuella(c)) alHuella() } } }
        } else null,
    ) { pin ->
        probando = true
        ambito.launch {
            when (val r = onPin(pin)) {
                Boveda.Apertura.Bien -> {
                    nota = null
                    onBien(pin)
                }
                is Boveda.Apertura.Mal -> {
                    nota = if (r.quedan == 1) "PIN incorrecto. Queda 1 intento antes de esperar." else "PIN incorrecto. Quedan ${r.quedan} intentos."
                    fallos++
                }
                is Boveda.Apertura.Espera -> {
                    espera = r.segundos
                    fallos++
                }
                Boveda.Apertura.Fallo -> nota = "No se pudo abrir la bóveda en este teléfono."
            }
            probando = false
        }
    }
}

@Composable
fun Teclado(
    titulo: String,
    nota: String,
    modifier: Modifier = Modifier,
    error: Boolean = false,
    fallos: Int = 0,
    activo: Boolean = true,
    ocupado: Boolean = false,
    onHuella: (() -> Unit)? = null,
    onListo: (String) -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    val sacudida = remember { Animatable(0f) }
    val tacto = LocalHapticFeedback.current
    LaunchedEffect(fallos) {
        if (fallos > 0) {
            tacto.performHapticFeedback(HapticFeedbackType.LongPress)
            for (x in listOf(14f, -12f, 9f, -6f, 0f)) sacudida.animateTo(x, tween(52))
        }
    }
    LaunchedEffect(titulo, fallos) { pin = "" }
    val listo = {
        if (activo && pin.length >= PIN_MIN) onListo(pin)
        Unit
    }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Texto(titulo, tam = 20.sp, peso = FontWeight.Bold, alinear = TextAlign.Center)
        Texto(
            nota, Modifier.padding(horizontal = 36.dp, vertical = 6.dp).heightIn(min = 38.dp), tam = 12.5.sp, alto = 18.sp,
            color = if (error) Paleta.Claro else Paleta.Suave, alinear = TextAlign.Center,
        )
        Row(
            Modifier.height(34.dp).graphicsLayer { translationX = sacudida.value.dp.toPx() },
            horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            if (ocupado) Girando(24.dp) else repeat(maxOf(PIN_MIN, pin.length)) { i ->
                Box(
                    Modifier.size(12.dp).clip(CircleShape).background(if (i < pin.length) Paleta.Claro else Color.Transparent)
                        .border(1.5.dp, if (i < pin.length) Paleta.Claro else Paleta.Gris, CircleShape),
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        for (fila in listOf("123", "456", "789")) {
            Row {
                fila.forEach { d -> Tecla(d.toString(), activo) { if (pin.length < PIN_MAX) pin += d } }
            }
        }
        Row {
            when {
                pin.isNotEmpty() -> TeclaIcono(Ico.Borrado, "Borrar", activo) { pin = pin.dropLast(1) }
                onHuella != null -> TeclaIcono(Ico.Huella, "Usar huella", true, onHuella)
                else -> Spacer(Modifier.size(78.dp, 64.dp))
            }
            Tecla("0", activo) { if (pin.length < PIN_MAX) pin += "0" }
            Box(Modifier.size(78.dp, 64.dp), contentAlignment = Alignment.Center) {
                val puede = activo && pin.length >= PIN_MIN
                Box(
                    Modifier.size(54.dp).toque(puede, "Aceptar") { listo() }.clip(CircleShape).background(if (puede) Paleta.Claro else Paleta.Relieve),
                    contentAlignment = Alignment.Center,
                ) { Icono(Ico.Listo, 23.dp, if (puede) Paleta.Fondo else Paleta.Suave) }
            }
        }
    }
}

@Composable
private fun Tecla(d: String, activo: Boolean, onToque: () -> Unit) {
    Box(Modifier.size(78.dp, 64.dp).toque(activo, d, onToque = onToque), contentAlignment = Alignment.Center) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(Paleta.Panel), contentAlignment = Alignment.Center) {
            Texto(d, tam = 23.sp, peso = FontWeight.Medium)
        }
    }
}

@Composable
private fun TeclaIcono(glifo: String, nombre: String, activo: Boolean, onToque: () -> Unit) {
    Box(Modifier.size(78.dp, 64.dp).toque(activo, nombre, onToque = onToque), contentAlignment = Alignment.Center) { Icono(glifo, 26.dp) }
}

@Composable
private fun ContenidoBoveda(modelo: Modelo, estado: LazyGridState) {
    val act = LocalActividad.current
    val todos by modelo.boveda.elementos.collectAsState()
    var filtro by remember { mutableIntStateOf(0) }
    val lista = remember(todos, filtro) { todos.filter { filtro == 0 || it.esVideo == (filtro == 1) } }
    val elegidos = remember { mutableStateMapOf<String, Elemento>() }
    var borrar by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        RejillaMedios(3, estado, 5.dp) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.padding(top = ALTO_PAISAJE - 92.dp)) {
                    Texto("Bóveda", tam = 32.sp, peso = FontWeight.Bold)
                    Texto(cuenta(todos.size, "archivo protegido", "archivos protegidos"), tam = 13.5.sp, color = Paleta.Suave)
                    Row(Modifier.padding(top = 18.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Selector(listOf("Todo", "Videos", "Imágenes"), filtro, Modifier.weight(1f)) { filtro = it }
                        BotonIcono(Ico.Mas, "Agregar a la bóveda", caja = 42.dp, fondo = Paleta.Claro, color = Paleta.Fondo, tam = 21.dp) {
                            modelo.abrir(Pantalla.Elegir)
                        }
                        BotonIcono(Ico.Candado, "Cerrar la bóveda", caja = 42.dp, fondo = Paleta.Panel, tam = 20.dp) { modelo.cerrarBoveda() }
                    }
                }
            }
            if (lista.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { Vacio(Ico.Boveda, "Toque + para guardar aquí\nvideos o imágenes") }
            }
            items(lista, key = { it.id }) { e ->
                val marcado = e.id in elegidos
                val cambiar = { if (elegidos.remove(e.id) == null) elegidos[e.id] = e }
                Box(
                    Modifier.fillMaxWidth().aspectRatio(1f)
                        .toque(descripcion = if (e.esVideo) "Video protegido" else "Imagen protegida", onLargo = cambiar) {
                            if (elegidos.isNotEmpty()) cambiar() else modelo.abrir(Pantalla.VerBoveda(lista, lista.indexOf(e)))
                        }
                        .clip(RoundedCornerShape(12.dp)).background(Paleta.Panel),
                ) {
                    AsyncImage(MiniaturaBoveda(e.id), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    if (e.esVideo) Duracion(e.duracion, Modifier.align(Alignment.BottomEnd).padding(6.dp))
                    if (elegidos.isNotEmpty()) Marca(marcado, 12.dp)
                }
            }
        }
        if (elegidos.isNotEmpty()) {
            BackHandler { elegidos.clear() }
            val l = elegidos.values.toList()
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Paleta.Relieve).navigationBarsPadding().padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                BotonIcono(Ico.Cerrar, "Cancelar selección") { elegidos.clear() }
                Pildora("Eliminar", Modifier.weight(1f), Ico.Borrar) { borrar = true }
                Pildora("Sacar", Modifier.weight(1f), Ico.Sacar, fuerte = true) { act.acciones.sacarDeBoveda(l) { elegidos.clear() } }
            }
            if (borrar) {
                Confirmar(
                    "¿Eliminar de la bóveda?", "${cuenta(l.size, "archivo se borrará", "archivos se borrarán")} para siempre: lo que está en la bóveda no pasa por la papelera.",
                    "Eliminar", { borrar = false },
                ) { act.acciones.borrarDeBoveda(l) { elegidos.clear() } }
            }
        }
    }
    LaunchedEffect(elegidos.isEmpty()) { modelo.ocultarBarra = elegidos.isNotEmpty() }
    DisposableEffect(Unit) { onDispose { modelo.ocultarBarra = false } }
}

/** Elegir de la galería lo que se va a guardar en la bóveda. */
@Composable
fun ElegirParaBoveda(modelo: Modelo) {
    val act = LocalActividad.current
    var video by remember { mutableStateOf(false) }
    val medios = if (video) modelo.videos else modelo.imagenes
    val lista = remember(medios) { celdas(medios, false) }
    DisposableEffect(Unit) { onDispose { modelo.seleccion.clear() } }
    Box(Modifier.fillMaxSize().background(Paleta.Fondo)) {
        key(video) {
            RejillaMedios(if (video) 2 else 3, rememberLazyGridState(), if (video) 10.dp else 5.dp, 100.dp) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        Cabecera("Agregar a la bóveda", "Se quitarán de la galería") { modelo.atras() }
                        Selector(listOf("Imágenes", "Videos"), if (video) 1 else 0, Modifier.padding(top = 12.dp)) { video = it == 1 }
                    }
                }
                fotos(modelo, lista, medios, marcarSiempre = true)
            }
        }
        VeloSuperior(1f)
        if (modelo.seleccion.isNotEmpty()) {
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Paleta.Relieve).navigationBarsPadding().padding(16.dp)) {
                Pildora("Guardar ${cuenta(modelo.seleccion.size, "archivo", "archivos")}", Modifier.fillMaxWidth(), Ico.Boveda, fuerte = true) {
                    modelo.moverABoveda(act, modelo.seleccion.values.toList()) { modelo.pila.remove(Pantalla.Elegir) }
                }
            }
        }
    }
}

/** Se muestra encima de todo cuando hay que abrir la bóveda para guardar algo en ella. */
@Composable
fun AbrirParaGuardar(modelo: Modelo, medios: List<Medio>) {
    val act = LocalActividad.current
    val estado by modelo.boveda.estado.collectAsState()
    BackHandler { modelo.paraBoveda = null }
    LaunchedEffect(estado) {
        if (estado == Boveda.Estado.Abierta) {
            modelo.paraBoveda = null
            modelo.moverABoveda(act, medios) {
                modelo.pila.removeAll { it is Pantalla.VerVideo || (it is Pantalla.VerImagen && it.lista.size == 1) }
            }
        }
    }
    Column(Modifier.fillMaxSize().background(Paleta.Fondo).safeDrawingPadding()) {
        BotonIcono(Ico.Cerrar, "Cancelar", Modifier.padding(8.dp)) { modelo.paraBoveda = null }
        if (estado != Boveda.Estado.Abierta) Puerta(modelo, estado, Modifier.weight(1f))
    }
}
