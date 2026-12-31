package com.bernardofunes.repromedia

import android.app.Application
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil3.SingletonImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Seccion(val titulo: String, val glifo: String) {
    Videos("Videos", Ico.Video),
    Imagenes("Imágenes", Ico.Imagen),
    Boveda("Bóveda", Ico.Boveda),
}

/** Visor donde se pasa de un archivo a otro. Recuerda por cuál iba, para volver ahí después de editar. */
sealed class Hojeable : Pantalla {
    var hoja: Int? = null
    var idActual: Any? = null

    fun empezarEn(ids: List<Any>, inicio: Int): Int =
        ids.indexOf(idActual).takeIf { it >= 0 } ?: (hoja ?: inicio).coerceIn(0, ids.lastIndex)

    fun recordar(i: Int, id: Any?) {
        hoja = i
        idActual = id
    }
}

/** Pantallas que se abren encima de las secciones. */
sealed interface Pantalla {
    data class VerCarpeta(val id: Long, val nombre: String, val video: Boolean) : Pantalla
    data class VerImagen(val lista: List<Medio>, val inicio: Int) : Hojeable()
    data class VerVideo(val lista: List<Medio>, val inicio: Int) : Hojeable()
    data class Externo(val uri: Uri, val video: Boolean) : Pantalla
    data class EditarImagen(val medio: Medio) : Pantalla
    data class EditarVideo(val medio: Medio) : Pantalla
    data class VerBoveda(val lista: List<Elemento>, val inicio: Int) : Hojeable()
    data object Elegir : Pantalla
    data object Papelera : Pantalla
    data object Ajustes : Pantalla
}

data class Aviso(val texto: String, val error: Boolean = false)

/** Tarea larga en curso; `avance` nulo si no se puede medir. */
data class Tarea(val texto: String, val avance: Float? = null)

class Modelo(app: Application) : AndroidViewModel(app) {
    val boveda = (app as Aplicacion).boveda

    var permiso by mutableStateOf(false)
    var parcial by mutableStateOf(false)
    var cargando by mutableStateOf(true)
    var videos by mutableStateOf<List<Medio>>(emptyList())
    var imagenes by mutableStateOf<List<Medio>>(emptyList())

    var seccion by mutableStateOf(Seccion.Videos)
    val pila = mutableStateListOf<Pantalla>()
    val seleccion = mutableStateMapOf<Long, Medio>()

    var aviso by mutableStateOf<Aviso?>(null)
        private set
    var tarea by mutableStateOf<Tarea?>(null)
    var actualizacion by mutableStateOf<EstadoActualizacion?>(null)

    /** La sección muestra su propia barra de acciones. */
    var ocultarBarra by mutableStateOf(false)

    /** El silencio se mantiene al pasar de un video a otro. */
    var mudo by mutableStateOf(false)

    /** Archivos que esperan a que se abra la bóveda para guardarse en ella. */
    var paraBoveda by mutableStateOf<List<Medio>?>(null)

    private var lectura: Job? = null
    private var borrarAviso: Job? = null

    private val vigia = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = releer(350)
    }

    init {
        listOf(false, true).forEach { app.contentResolver.registerContentObserver(Galeria.coleccion(it), true, vigia) }
    }

    override fun onCleared() = getApplication<Application>().contentResolver.unregisterContentObserver(vigia)

    fun releer(espera: Long = 0) {
        if (!permiso) return
        lectura?.cancel()
        lectura = viewModelScope.launch {
            delay(espera)
            val (v, i) = withContext(Dispatchers.IO) {
                runCatching { Galeria.leer(getApplication(), true) to Galeria.leer(getApplication(), false) }
                    .getOrDefault(emptyList<Medio>() to emptyList())
            }
            videos = v
            imagenes = i
            cargando = false
        }
    }

    fun abrir(p: Pantalla) {
        pila.add(p)
    }

    fun atras() {
        pila.removeLastOrNull()
    }

    fun avisar(texto: String, error: Boolean = false) {
        aviso = Aviso(texto, error)
        borrarAviso?.cancel()
        borrarAviso = viewModelScope.launch {
            delay(if (error) 6500 else 4000)
            aviso = null
        }
    }

    fun quitarAviso() {
        aviso = null
    }

    fun marcar(m: Medio) {
        if (seleccion.remove(m.id) == null) seleccion[m.id] = m
    }

    fun moverABoveda(act: MainActivity, medios: List<Medio>, alTerminar: () -> Unit = {}) {
        if (medios.isEmpty()) return
        when (boveda.estado.value) {
            Boveda.Estado.Abierta -> act.acciones.aBoveda(medios) {
                alTerminar()
                if (seccion != Seccion.Boveda) cerrarBoveda()
            }
            else -> paraBoveda = medios
        }
    }

    /** Cierra la bóveda y olvida todo lo que se haya mostrado de ella. */
    fun cerrarBoveda() {
        if (boveda.estado.value != Boveda.Estado.Abierta) return
        boveda.cerrar()
        pila.removeAll { it is Pantalla.VerBoveda }
        SingletonImageLoader.get(getApplication()).memoryCache?.let { c ->
            c.keys.filter { it.key.startsWith("boveda-") }.forEach { c.remove(it) }
        }
    }
}
