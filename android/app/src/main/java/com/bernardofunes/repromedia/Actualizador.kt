package com.bernardofunes.repromedia

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

sealed interface EstadoActualizacion {
    data object Buscando : EstadoActualizacion
    data object AlDia : EstadoActualizacion
    data class Hay(val nueva: Nueva) : EstadoActualizacion
    data class Descargando(val avance: Float) : EstadoActualizacion
    data class Error(val texto: String) : EstadoActualizacion
}

data class Nueva(val version: String, val notas: String, val url: String, val tam: Long, val sha256: String)

/** Actualizaciones desde GitHub. Solo se consulta cuando el usuario pulsa el botón. */
object Actualizador {
    private const val REPO = "ultramilcar/Repromedia"
    private const val MARCA = "android-v"
    private const val APK = "Repromedia.apk"

    private fun conexion(url: String): HttpURLConnection {
        check(url.startsWith("https://"))
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "Repromedia/${BuildConfig.VERSION_NAME}")
        }
    }

    private fun partes(v: String) = v.split('.').map { it.toIntOrNull() ?: 0 }.let { p -> List(3) { p.getOrElse(it) { 0 } } }

    fun esMayor(a: String, b: String): Boolean {
        val (x, y) = partes(a) to partes(b)
        for (i in 0..2) if (x[i] != y[i]) return x[i] > y[i]
        return false
    }

    /** En el repositorio también se publican las versiones de Windows: aquí solo cuentan las de Android. */
    fun interpretar(json: String, actual: String): Nueva? {
        val a = JSONArray(json)
        var mejor: Nueva? = null
        for (i in 0 until a.length()) {
            val p = a.getJSONObject(i)
            val etiqueta = p.getString("tag_name")
            if (!etiqueta.startsWith(MARCA) || p.optBoolean("draft") || p.optBoolean("prerelease")) continue
            val v = etiqueta.removePrefix(MARCA)
            if (!esMayor(v, mejor?.version ?: actual)) continue
            val archivos = p.getJSONArray("assets")
            for (k in 0 until archivos.length()) {
                val f = archivos.getJSONObject(k)
                val url = f.getString("browser_download_url")
                val sha = f.optString("digest").removePrefix("sha256:")
                if (f.getString("name") == APK && sha.length == 64 &&
                    url.startsWith("https://github.com/$REPO/releases/download/", ignoreCase = true)
                ) {
                    mejor = Nueva(v, p.optString("body").trim(), url, f.getLong("size"), sha)
                }
            }
        }
        return mejor
    }

    fun buscar(modelo: Modelo) {
        modelo.actualizacion = EstadoActualizacion.Buscando
        modelo.viewModelScope.launch {
            modelo.actualizacion = try {
                val t = withContext(Dispatchers.IO) {
                    val c = conexion("https://api.github.com/repos/$REPO/releases?per_page=30")
                    c.setRequestProperty("Accept", "application/vnd.github+json")
                    try {
                        when (c.responseCode) {
                            200 -> c.inputStream.use { it.readBytes().decodeToString() }
                            403, 429 -> throw IOException("GitHub limitó las consultas por un rato. Intente en una hora.")
                            else -> throw IOException("GitHub no respondió. Intente más tarde.")
                        }
                    } finally {
                        c.disconnect()
                    }
                }
                interpretar(t, BuildConfig.VERSION_NAME)?.let { EstadoActualizacion.Hay(it) } ?: EstadoActualizacion.AlDia
            } catch (e: Exception) {
                val propio = e.message?.takeIf { it.startsWith("GitHub") }
                EstadoActualizacion.Error(propio ?: "No se pudo consultar. Revise su conexión a internet.")
            }
        }
    }

    fun descargar(act: MainActivity, modelo: Modelo, n: Nueva) {
        if (!act.packageManager.canRequestPackageInstalls()) {
            modelo.avisar("Permita que Repromedia instale su actualización y vuelva a intentarlo.")
            act.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", act.packageName, null)))
            return
        }
        modelo.actualizacion = EstadoActualizacion.Descargando(0f)
        modelo.viewModelScope.launch {
            try {
                val f = withContext(Dispatchers.IO) { bajar(act, n) { modelo.actualizacion = EstadoActualizacion.Descargando(it) } }
                withContext(Dispatchers.IO) { instalar(act, f) }
                modelo.actualizacion = null
            } catch (e: Exception) {
                modelo.actualizacion = EstadoActualizacion.Error("La descarga no se completó o llegó dañada. Intente de nuevo.")
            }
        }
    }

    private fun bajar(ctx: Context, n: Nueva, avance: (Float) -> Unit): File {
        val f = File(ctx.cacheDir, APK)
        val h = MessageDigest.getInstance("SHA-256")
        val c = conexion(n.url)
        try {
            c.inputStream.use { e ->
                f.outputStream().use { s ->
                    val b = ByteArray(1 shl 16)
                    var total = 0L
                    while (true) {
                        val k = e.read(b)
                        if (k < 0) break
                        h.update(b, 0, k)
                        s.write(b, 0, k)
                        total += k
                        avance(total.toFloat() / n.tam.coerceAtLeast(1))
                    }
                }
            }
        } finally {
            c.disconnect()
        }
        if (h.digest().joinToString("") { "%02x".format(it) } != n.sha256.lowercase()) {
            f.delete()
            throw IOException("huella distinta")
        }
        return f
    }

    /** Android verifica además que la actualización tenga la misma firma que la aplicación instalada. */
    internal fun instalar(ctx: Context, f: File) {
        val i = ctx.packageManager.packageInstaller
        val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        p.setAppPackageName(ctx.packageName)
        val s = i.openSession(i.createSession(p))
        s.use {
            s.openWrite("apk", 0, f.length()).use { o ->
                f.inputStream().use { e -> e.copyTo(o) }
                s.fsync(o)
            }
            val r = PendingIntent.getBroadcast(
                ctx, 1, Intent(ctx, RespuestaInstalacion::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            s.commit(r.intentSender)
        }
        f.delete()
    }
}

/** Android responde aquí: pide abrir su ventana de instalación. */
class RespuestaInstalacion : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        if (i.getIntExtra(PackageInstaller.EXTRA_STATUS, 0) == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val abrir = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
            ctx.startActivity(abrir.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
