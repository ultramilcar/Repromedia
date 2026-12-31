package com.bernardofunes.repromedia

import android.Manifest
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import kotlinx.coroutines.CompletableDeferred
import javax.crypto.Cipher

class MainActivity : ComponentActivity() {
    val modelo: Modelo by viewModels()
    val acciones by lazy { Acciones(this, modelo) }

    private var respuesta: CompletableDeferred<Boolean>? = null
    private val confirmador = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        respuesta?.complete(it.resultCode == RESULT_OK)
        respuesta = null
    }
    private val permisos = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { revisarPermiso() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        window.isNavigationBarContrastEnforced = false
        revisarPermiso()
        if (savedInstanceState == null) recibir(intent)
        setContent { Repromedia(modelo, this) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        recibir(intent)
    }

    /** Abre la foto o el video que mandó otra aplicación. */
    private fun recibir(i: Intent?) {
        val uri = i?.data ?: return
        if (i.action != Intent.ACTION_VIEW) return
        val tipo = i.type ?: contentResolver.getType(uri) ?: ""
        val m = if (modelo.permiso) Galeria.buscar(this, uri) else null
        modelo.pila.removeAll { it is Pantalla.Externo || it is Pantalla.VerVideo || it is Pantalla.VerImagen }
        modelo.abrir(
            when {
                m == null -> Pantalla.Externo(uri, tipo.startsWith("video"))
                m.esVideo -> Pantalla.VerVideo(listOf(m), 0)
                else -> Pantalla.VerImagen(listOf(m), 0)
            },
        )
    }

    override fun onStart() {
        super.onStart()
        revisarPermiso()
    }

    override fun onStop() {
        super.onStop()
        // La bóveda se cierra sola al salir de la aplicación, salvo mientras Android pide una confirmación.
        if (respuesta == null && !isChangingConfigurations) modelo.cerrarBoveda()
    }

    // ───────────── Permisos ─────────────

    private fun tiene(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun revisarPermiso() {
        val completo = if (Build.VERSION.SDK_INT >= 33) {
            tiene(Manifest.permission.READ_MEDIA_IMAGES) && tiene(Manifest.permission.READ_MEDIA_VIDEO)
        } else {
            tiene(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        val parcial = !completo && Build.VERSION.SDK_INT >= 34 && tiene(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        modelo.parcial = parcial
        modelo.permiso = completo || parcial
        modelo.releer()
    }

    fun pedirPermiso() {
        val p = buildList {
            if (Build.VERSION.SDK_INT >= 33) {
                add(Manifest.permission.READ_MEDIA_IMAGES)
                add(Manifest.permission.READ_MEDIA_VIDEO)
            } else {
                add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            if (Build.VERSION.SDK_INT >= 34) add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            add(Manifest.permission.ACCESS_MEDIA_LOCATION)
        }
        val yaNegado = getPreferences(MODE_PRIVATE).getBoolean("pedido", false) && p.none { shouldShowRequestPermissionRationale(it) }
        getPreferences(MODE_PRIVATE).edit().putBoolean("pedido", true).apply()
        if (yaNegado && !modelo.permiso) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        } else {
            permisos.launch(p.toTypedArray())
        }
    }

    /** Muestra la confirmación de Android y espera la respuesta del usuario. */
    suspend fun confirmar(p: PendingIntent): Boolean {
        val r = CompletableDeferred<Boolean>()
        respuesta?.complete(false)
        respuesta = r
        confirmador.launch(IntentSenderRequest.Builder(p.intentSender).build())
        return r.await()
    }

    // ───────────── Pantalla protegida y huella ─────────────

    /** Sin capturas y sin vista previa en aplicaciones recientes mientras se ve la bóveda. */
    fun proteger(si: Boolean) {
        if (BuildConfig.DEBUG) return // la versión de pruebas necesita sus capturas
        if (si) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    val hayHuella: Boolean
        get() = getSystemService(BiometricManager::class.java)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    fun pedirHuella(titulo: String, cifrador: Cipher, alReconocer: (Cipher) -> Unit) {
        BiometricPrompt.Builder(this)
            .setTitle(titulo)
            .setNegativeButton("Usar PIN", mainExecutor) { _, _ -> }
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()
            .authenticate(
                BiometricPrompt.CryptoObject(cifrador), CancellationSignal(), mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        result.cryptoObject?.cipher?.let(alReconocer)
                    }
                },
            )
    }
}
