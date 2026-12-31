package com.bernardofunes.repromedia

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
fun VistaAjustes(modelo: Modelo) {
    val act = LocalActividad.current
    val estado by modelo.boveda.estado.collectAsState()
    var huella by remember { mutableStateOf(modelo.boveda.conHuella) }
    var pedir by remember { mutableStateOf<Pedido?>(null) }
    Box(Modifier.fillMaxSize().background(Paleta.Fondo)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding()) {
            Cabecera("Ajustes") { modelo.atras() }
            Grupo("Bóveda") {
                if (estado == Boveda.Estado.SinCrear) {
                    Fila(Ico.Boveda, "Crear la bóveda", "Guarde videos e imágenes con PIN") {
                        modelo.atras()
                        modelo.seccion = Seccion.Boveda
                    }
                } else {
                    Fila(Ico.Llave, "Cambiar el PIN", if (huella) "Si lo olvidó, puede usar su huella" else null) { pedir = Pedido.CambiarPin }
                    if (act.hayHuella) {
                        Fila(
                            Ico.Huella, "Entrar con huella", if (huella) "Activada" else "Desactivada",
                            fin = { Interruptor(huella) },
                        ) {
                            if (huella) {
                                modelo.boveda.quitarHuella()
                                huella = false
                            } else {
                                pedir = Pedido.ActivarHuella
                            }
                        }
                    }
                }
            }
            Grupo("Archivos") {
                Fila(Ico.Borrar, "Papelera", "Lo eliminado se conserva 30 días") { modelo.abrir(Pantalla.Papelera) }
            }
            Grupo("Repromedia") {
                Fila(Ico.Actualizar, "Buscar actualizaciones", "Tiene la versión ${BuildConfig.VERSION_NAME}") { Actualizador.buscar(modelo) }
            }
            Texto(
                "Bernardo Funes · San Salvador, El Salvador\nIconos Hugeicons (MIT) · Letra Poppins (OFL)",
                Modifier.padding(vertical = 26.dp, horizontal = 6.dp), tam = 11.5.sp, color = Paleta.Gris, alto = 18.sp,
            )
        }
        VeloSuperior(1f)
        pedir?.let { p -> PantallaPin(modelo, p, { pedir = null }) { huella = modelo.boveda.conHuella } }
    }
}

private enum class Pedido { CambiarPin, ActivarHuella }

@Composable
private fun PantallaPin(modelo: Modelo, p: Pedido, onCerrar: () -> Unit, onCambio: () -> Unit) {
    val act = LocalActividad.current
    val ambito = rememberCoroutineScope()
    var autorizado by remember { mutableStateOf(false) }
    var nuevo by remember { mutableStateOf<String?>(null) }
    var nota by remember { mutableStateOf<String?>(null) }
    var fallos by remember { mutableIntStateOf(0) }
    androidx.activity.compose.BackHandler { onCerrar() }
    DisposableEffect(Unit) {
        act.proteger(true)
        onDispose {
            act.proteger(false)
            if (modelo.seccion != Seccion.Boveda) modelo.cerrarBoveda()
        }
    }
    Column(Modifier.fillMaxSize().background(Paleta.Fondo).safeDrawingPadding()) {
        BotonIcono(Ico.Cerrar, "Cancelar", Modifier.padding(8.dp), onToque = onCerrar)
        if (!autorizado) {
            PedirPin(
                modelo, if (p == Pedido.CambiarPin) "Escriba su PIN actual" else "Escriba su PIN para activar la huella", Modifier.weight(1f),
                conHuella = p == Pedido.CambiarPin, alHuella = { autorizado = true }, onPin = { modelo.boveda.abrir(it) },
            ) {
                if (p == Pedido.CambiarPin) {
                    autorizado = true
                } else {
                    runCatching {
                        act.pedirHuella("Activar la huella", modelo.boveda.cifradorParaActivarHuella()) { c ->
                            modelo.boveda.activarHuella(c)
                            modelo.avisar("Ya puede abrir la bóveda con su huella")
                            onCambio()
                            onCerrar()
                        }
                    }.onFailure { modelo.avisar("Este teléfono no permitió usar la huella.", true) }
                }
            }
        } else {
            Teclado(
                if (nuevo == null) "Escriba el PIN nuevo" else "Repita el PIN nuevo", nota ?: "De 4 a 12 números.", Modifier.weight(1f),
                error = nota != null, fallos = fallos,
            ) { pin ->
                when {
                    nuevo == null -> {
                        nuevo = pin
                        nota = null
                    }
                    nuevo != pin -> {
                        nuevo = null
                        nota = "No coinciden. Escríbalo de nuevo."
                        fallos++
                    }
                    else -> ambito.launch {
                        modelo.boveda.ponerPinNuevo(pin)
                        modelo.avisar("PIN cambiado")
                        onCerrar()
                    }
                }
            }
        }
    }
}

@Composable
private fun Grupo(titulo: String, contenido: @Composable ColumnScope.() -> Unit) {
    Texto(titulo, Modifier.padding(start = 6.dp, top = 24.dp, bottom = 8.dp), tam = 13.sp, peso = FontWeight.Medium, color = Paleta.Suave)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).borde(RoundedCornerShape(22.dp)), content = contenido)
}

@Composable
private fun Fila(glifo: String, titulo: String, detalle: String? = null, fin: @Composable () -> Unit = { Icono(Ico.Derecha, 17.dp, Paleta.Gris) }, onToque: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().toque(onToque = onToque).padding(16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icono(glifo, 24.dp)
        Column(Modifier.weight(1f)) {
            Texto(titulo, tam = 14.5.sp, peso = FontWeight.Medium)
            if (detalle != null) Texto(detalle, tam = 12.sp, color = Paleta.Suave)
        }
        fin()
    }
}

@Composable
private fun Interruptor(si: Boolean) {
    Box(
        Modifier.size(46.dp, 27.dp).clip(CircleShape).background(if (si) Paleta.Claro else Paleta.Relieve).padding(4.dp),
        contentAlignment = if (si) Alignment.CenterEnd else Alignment.CenterStart,
    ) { Box(Modifier.size(19.dp).clip(CircleShape).background(if (si) Paleta.Fondo else Paleta.Suave)) }
}

@Composable
fun DialogoActualizacion(modelo: Modelo, e: EstadoActualizacion) {
    val act = LocalActividad.current
    val cerrar = { if (e !is EstadoActualizacion.Descargando) modelo.actualizacion = null }
    Dialogo(cerrar) {
        Texto("Actualizaciones", tam = 18.sp, peso = FontWeight.Bold)
        when (e) {
            EstadoActualizacion.Buscando -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Girando(22.dp)
                Texto("Buscando una versión nueva…", color = Paleta.Suave)
            }
            EstadoActualizacion.AlDia -> Texto("Tiene la última versión de Repromedia (${BuildConfig.VERSION_NAME}).", color = Paleta.Suave)
            is EstadoActualizacion.Error -> Texto(e.texto, color = Paleta.Suave)
            is EstadoActualizacion.Hay -> {
                Texto("Hay una versión nueva: ${e.nueva.version}. Usted tiene la ${BuildConfig.VERSION_NAME}.", color = Paleta.Suave)
                if (e.nueva.notas.isNotEmpty()) {
                    Texto(e.nueva.notas, Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState()), tam = 12.5.sp, color = Paleta.Suave, alto = 18.sp)
                }
            }
            is EstadoActualizacion.Descargando -> {
                Texto("Descargando. Después, Android le pedirá confirmar la instalación.", color = Paleta.Suave)
                Avance(e.avance)
            }
        }
        if (e is EstadoActualizacion.Hay) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pildora("Después", Modifier.weight(1f)) { cerrar() }
                Pildora("Actualizar", Modifier.weight(1.2f), Ico.Descargar, fuerte = true) { Actualizador.descargar(act, modelo, e.nueva) }
            }
        } else if (e !is EstadoActualizacion.Descargando) {
            Pildora("Cerrar", Modifier.fillMaxWidth(), fuerte = true) { cerrar() }
        }
    }
}

@Composable
fun Avance(f: Float) {
    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Paleta.Relieve)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(f.coerceIn(.02f, 1f)).clip(CircleShape).background(Paleta.Claro))
    }
}
