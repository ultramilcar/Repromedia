package com.bernardofunes.repromedia

import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import android.view.WindowManager
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.OutputStream

/** Todo lo que cambia archivos. Android pide confirmación al usuario para tocar los que no creó Repromedia. */
class Acciones(private val act: MainActivity, private val modelo: Modelo) {
    private val resolver get() = act.contentResolver

    private fun trabajar(texto: String, f: suspend () -> Unit) {
        if (modelo.tarea != null) return
        modelo.tarea = Tarea(texto)
        act.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        modelo.viewModelScope.launch {
            try {
                f()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                modelo.avisar(e.message?.takeIf { e is IOException } ?: "No se pudo completar la acción.", true)
            } finally {
                modelo.tarea = null
                act.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                modelo.releer()
            }
        }
    }

    fun compartir(medios: List<Medio>) {
        if (medios.isEmpty()) return
        compartirUris(medios.map { it.uri }, if (medios.all { it.esVideo }) "video/*" else if (medios.none { it.esVideo }) "image/*" else "*/*")
    }

    fun compartirUris(uris: List<Uri>, tipo: String) {
        val i = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        i.type = tipo
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        act.startActivity(Intent.createChooser(i, null))
    }

    // ───────────── Papelera ─────────────

    fun aPapelera(medios: List<Medio>, alTerminar: () -> Unit = {}) = pedir(
        medios, { MediaStore.createTrashRequest(resolver, it, true) },
        "${cuenta(medios.size, "archivo movido", "archivos movidos")} a la papelera", alTerminar,
    )

    fun restaurar(medios: List<Medio>, alTerminar: () -> Unit = {}) = pedir(
        medios, { MediaStore.createTrashRequest(resolver, it, false) },
        cuenta(medios.size, "archivo restaurado", "archivos restaurados"), alTerminar,
    )

    fun borrarDelTodo(medios: List<Medio>, alTerminar: () -> Unit = {}) = pedir(
        medios, { MediaStore.createDeleteRequest(resolver, it) },
        cuenta(medios.size, "archivo eliminado", "archivos eliminados"), alTerminar,
    )

    private fun pedir(medios: List<Medio>, pedido: (List<Uri>) -> PendingIntent, dicho: String, alTerminar: () -> Unit) {
        if (medios.isEmpty()) return
        modelo.viewModelScope.launch {
            if (act.confirmar(pedido(medios.map { it.uri }))) {
                modelo.seleccion.clear()
                modelo.avisar(dicho)
                alTerminar()
                modelo.releer()
            }
        }
    }

    // ───────────── Bóveda ─────────────

    fun aBoveda(medios: List<Medio>, alTerminar: () -> Unit = {}) = trabajar("Guardando en la bóveda") {
        val k = modelo.boveda.sesion()
        val listos = ArrayList<Medio>()
        val fallos = ArrayList<String>()
        medios.forEachIndexed { i, m ->
            val texto = if (medios.size == 1) "Guardando en la bóveda" else "Guardando ${i + 1} de ${medios.size}"
            var ultimo = 0L
            try {
                modelo.boveda.guardar(m, k) { a ->
                    val t = System.nanoTime()
                    if (t - ultimo > 60_000_000) {
                        ultimo = t
                        modelo.tarea = Tarea(texto, (i + a) / medios.size)
                    }
                }
                listos += m
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fallos += e.message ?: m.nombre
            }
        }
        modelo.seleccion.clear()
        if (listos.isNotEmpty()) {
            modelo.tarea = Tarea("Confirme para quitarlos de la galería")
            // Se eliminan del todo: en la papelera seguirían a la vista de otras aplicaciones.
            val si = act.confirmar(MediaStore.createDeleteRequest(resolver, listos.map { it.uri }))
            when {
                fallos.isNotEmpty() -> modelo.avisar("${listos.size} guardados; ${fallos.size} no se pudieron guardar. ${fallos[0]}", true)
                si -> modelo.avisar("${cuenta(listos.size, "archivo", "archivos")} en la bóveda")
                else -> modelo.avisar("Guardado en la bóveda, pero el original sigue visible en la galería.", true)
            }
            alTerminar()
        } else {
            modelo.avisar(fallos.firstOrNull() ?: "No se pudo guardar en la bóveda.", true)
        }
    }

    fun sacarDeBoveda(lista: List<Elemento>, alTerminar: () -> Unit = {}) = trabajar("Devolviendo a la galería") {
        val k = modelo.boveda.sesion()
        lista.forEachIndexed { i, e ->
            modelo.tarea = Tarea(if (lista.size == 1) "Devolviendo a la galería" else "Devolviendo ${i + 1} de ${lista.size}", i / lista.size.toFloat())
            guardarNuevo(act, e.nombre, e.mime, e.esVideo, e.ruta, e.tomado) { modelo.boveda.volcar(e, k, it) }
            // Solo se quita de la bóveda cuando la copia ya quedó completa en la galería.
            modelo.boveda.quitar(listOf(e.id), k)
        }
        modelo.avisar("${cuenta(lista.size, "archivo devuelto", "archivos devueltos")} a la galería")
        alTerminar()
    }

    fun borrarDeBoveda(lista: List<Elemento>, alTerminar: () -> Unit = {}) = trabajar("Eliminando") {
        modelo.boveda.quitar(lista.map { it.id }, modelo.boveda.sesion())
        modelo.avisar(cuenta(lista.size, "archivo eliminado", "archivos eliminados"))
        alTerminar()
    }

    // ───────────── Guardar lo editado ─────────────

    /**
     * Guarda el resultado de una edición. Al sustituir, el original va a la papelera de Android (30 días) y el nuevo
     * toma su nombre. `escribir` recibe dónde poner el archivo nuevo.
     */
    fun guardarEdicion(
        original: Medio,
        sustituir: Boolean,
        nombre: String,
        mime: String,
        alTerminar: () -> Unit,
        escribir: suspend (OutputStream) -> Unit,
    ) = trabajar("Guardando") {
        if (!sustituir) {
            guardarNuevo(act, nombre, mime, original.esVideo, original.ruta, original.tomado, escribir)
            modelo.avisar("Guardado como copia")
        } else {
            val nuevo = guardarNuevo(act, nombre, mime, original.esVideo, original.ruta, original.tomado, escribir)
            modelo.tarea = Tarea("Confirme para sustituir el original")
            if (!act.confirmar(MediaStore.createTrashRequest(resolver, listOf(original.uri), true))) {
                resolver.delete(nuevo, null, null)
                modelo.avisar("No se sustituyó: falta su confirmación.", true)
                return@trabajar
            }
            val ext = nombre.substringAfterLast('.', "")
            val final = original.nombre.substringBeforeLast('.') + if (ext.isEmpty()) "" else ".$ext"
            runCatching { resolver.update(nuevo, ContentValues().apply { put(MediaColumns.DISPLAY_NAME, final) }, null, null) }
            val movido = if (rutaPermitida(original.ruta, original.esVideo) != original.ruta) " El nuevo quedó en la carpeta Repromedia." else ""
            modelo.avisar("Original sustituido. El anterior está en la papelera.$movido")
        }
        alTerminar()
    }

    companion object {
        private val PARA_IMAGEN = listOf(Environment.DIRECTORY_DCIM, Environment.DIRECTORY_PICTURES)
        private val PARA_VIDEO = listOf(Environment.DIRECTORY_DCIM, Environment.DIRECTORY_MOVIES, Environment.DIRECTORY_PICTURES)

        /** Android solo permite crear archivos en ciertas carpetas; los demás van a la de Repromedia. */
        fun rutaPermitida(ruta: String, video: Boolean): String {
            val base = ruta.substringBefore('/')
            return when {
                base in (if (video) PARA_VIDEO else PARA_IMAGEN) -> ruta
                video -> "${Environment.DIRECTORY_MOVIES}/Repromedia/"
                else -> "${Environment.DIRECTORY_PICTURES}/Repromedia/"
            }
        }

        /** Crea el archivo oculto, lo escribe completo y solo entonces lo muestra en la galería. */
        suspend fun guardarNuevo(
            ctx: Context,
            nombre: String,
            mime: String,
            video: Boolean,
            ruta: String,
            tomado: Long,
            escribir: suspend (OutputStream) -> Unit,
        ): Uri = withContext(Dispatchers.IO) {
            val r = ctx.contentResolver
            val v = ContentValues().apply {
                put(MediaColumns.DISPLAY_NAME, nombre)
                put(MediaColumns.MIME_TYPE, mime)
                put(MediaColumns.RELATIVE_PATH, rutaPermitida(ruta, video))
                put(MediaColumns.DATE_TAKEN, tomado)
                put(MediaColumns.IS_PENDING, 1)
            }
            val uri = r.insert(Galeria.coleccion(video), v) ?: throw IOException("Android no permitió crear el archivo.")
            try {
                (r.openOutputStream(uri, "w") ?: throw IOException("No se pudo escribir el archivo.")).use { escribir(it) }
                r.update(uri, ContentValues().apply { put(MediaColumns.IS_PENDING, 0) }, null, null)
                uri
            } catch (e: Throwable) {
                withContext(NonCancellable) { runCatching { r.delete(uri, null, null) } }
                throw e
            }
        }
    }
}
