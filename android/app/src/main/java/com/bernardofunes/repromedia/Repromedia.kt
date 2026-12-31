package com.bernardofunes.repromedia

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

val LocalActividad = staticCompositionLocalOf<MainActivity> { error("Sin actividad") }

@Composable
fun Repromedia(modelo: Modelo, act: MainActivity) {
    CompositionLocalProvider(LocalActividad provides act) {
        Box(Modifier.fillMaxSize().background(Paleta.Fondo)) {
            if (modelo.permiso) Inicio(modelo) else if (modelo.pila.isEmpty()) PedirPermiso(act)

            // Lo que se abre encima: visor, reproductor, carpeta, editores.
            AnimatedContent(
                modelo.pila.lastOrNull(), Modifier.fillMaxSize(), transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(150)) }, label = "pantallas",
            ) { p ->
                if (p == null) {
                    Spacer(Modifier.fillMaxSize())
                } else {
                    BackHandler { modelo.atras() }
                    // La pantalla de abajo no recibe toques.
                    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) { Abierta(modelo, p) }
                }
            }
            modelo.paraBoveda?.let { AbrirParaGuardar(modelo, it) }
            Avisos(modelo)
            modelo.tarea?.let { EnCurso(it) }
            modelo.actualizacion?.let { DialogoActualizacion(modelo, it) }
        }
        // Mientras se ve algo de la bóveda no hay capturas ni vista previa en aplicaciones recientes.
        val privada = modelo.paraBoveda != null || modelo.pila.lastOrNull() is Pantalla.VerBoveda ||
            (modelo.pila.isEmpty() && modelo.seccion == Seccion.Boveda)
        LaunchedEffect(privada) { act.proteger(privada) }
    }
}

@Composable
private fun Abierta(modelo: Modelo, p: Pantalla) = when (p) {
    is Pantalla.VerCarpeta -> VistaCarpeta(modelo, p)
    is Pantalla.VerImagen -> VisorImagenes(modelo, p)
    is Pantalla.VerVideo -> VistaVideo(modelo, p)
    is Pantalla.Externo -> if (p.video) VideoExterno(modelo, p) else VisorExterno(modelo, p)
    is Pantalla.EditarImagen -> EditorImagen(modelo, p.medio)
    is Pantalla.EditarVideo -> EditorVideo(modelo, p.medio)
    is Pantalla.VerBoveda -> VisorBoveda(modelo, p)
    Pantalla.Elegir -> ElegirParaBoveda(modelo)
    Pantalla.Papelera -> VistaPapelera(modelo)
    Pantalla.Ajustes -> VistaAjustes(modelo)
}

@Composable
private fun Inicio(modelo: Modelo) {
    val ambito = rememberCoroutineScope()
    val rejillas = List(3) { rememberLazyGridState() }
    val carpetas = remember { mutableStateListOf(false, false) }
    val rejillasCarpetas = List(2) { rememberLazyGridState() }
    val s = modelo.seccion
    val estadoBoveda by modelo.boveda.estado.collectAsState()
    val cerradaVista = s == Seccion.Boveda && estadoBoveda != Boveda.Estado.Abierta
    val actual = if (s != Seccion.Boveda && carpetas[s.ordinal]) rejillasCarpetas[s.ordinal] else rejillas[s.ordinal]
    BackHandler(s != Seccion.Videos) {
        modelo.seleccion.clear()
        modelo.seccion = Seccion.Videos
    }
    // Al salir de la sección, la bóveda vuelve a quedar con llave.
    LaunchedEffect(s) { if (s != Seccion.Boveda && modelo.tarea == null) modelo.cerrarBoveda() }

    Box(Modifier.fillMaxSize()) {
        AnimatedContent(
            s, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(120)) }, label = "seccion",
        ) { sec ->
            when (sec) {
                Seccion.Videos, Seccion.Imagenes -> {
                    val i = sec.ordinal
                    SeccionMedios(modelo, sec == Seccion.Videos, if (carpetas[i]) rejillasCarpetas[i] else rejillas[i], carpetas[i]) { carpetas[i] = it }
                }
                Seccion.Boveda -> SeccionBoveda(modelo, rejillas[2])
            }
        }
        val velo by remember(actual, cerradaVista) { derivedStateOf { if (cerradaVista) 0f else (actual.desplazado() / 500f).coerceIn(0f, 1f) } }
        VeloSuperior(velo)
        if (velo < .5f) {
            BotonIcono(
                Ico.Ajustes, "Ajustes", Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = 16.dp, top = 22.dp).borde(color = Paleta.Gris),
                caja = 44.dp, tam = 22.dp,
            ) { modelo.abrir(Pantalla.Ajustes) }
        }
        if (modelo.seleccion.isEmpty() && !modelo.ocultarBarra) {
            BarraCurva(s, Modifier.align(Alignment.BottomCenter)) {
                if (it == s) ambito.launch { actual.animateScrollToItem(0) } else modelo.seccion = it
            }
        }
        if (modelo.pila.isEmpty()) BarraSeleccion(modelo, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun PedirPermiso(act: MainActivity) {
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.align(Alignment.Center).padding(bottom = 150.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Seccion.entries.forEach { Box(Modifier.size(76.dp).borde(color = Paleta.Gris), contentAlignment = Alignment.Center) { Icono(it.glifo, 30.dp) } }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Texto("Repromedia", tam = 34.sp, peso = FontWeight.Bold)
            Texto(
                "Para mostrar sus videos e imágenes, permita el acceso a ellos. No salen de su teléfono.",
                color = Paleta.Suave, alinear = TextAlign.Center, alto = 21.sp,
            )
            Pildora("Permitir acceso", Modifier.fillMaxWidth().padding(top = 12.dp), fuerte = true) { act.pedirPermiso() }
        }
    }
}

@Composable
private fun BoxScope.Avisos(modelo: Modelo) {
    val a = modelo.aviso
    var ultimo by remember { mutableStateOf<Aviso?>(null) }
    if (a != null) ultimo = a
    AnimatedVisibility(
        a != null, Modifier.align(Alignment.TopCenter), enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut(),
    ) {
        ultimo?.let {
            Row(
                Modifier.statusBarsPadding().padding(16.dp).widthIn(max = 520.dp).toque { modelo.quitarAviso() }
                    .clip(RoundedCornerShape(20.dp)).background(Paleta.Claro).padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icono(if (it.error) Ico.Aviso else Ico.Hecho, 21.dp, Paleta.Fondo)
                Texto(it.texto, color = Paleta.Fondo, tam = 13.5.sp, peso = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun EnCurso(t: Tarea) {
    BackHandler { } // hay que dejar que termine
    Box(
        Modifier.fillMaxSize().background(Paleta.Fondo.copy(alpha = .8f)).pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(36.dp).widthIn(max = 340.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Paleta.Panel).borde(RoundedCornerShape(26.dp)).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (t.avance == null) Girando(32.dp) else Avance(t.avance)
            Texto(t.texto, peso = FontWeight.Medium, alinear = TextAlign.Center)
        }
    }
}
