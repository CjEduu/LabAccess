package es.uma.seguridad.labaccess.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import es.uma.seguridad.labaccess.datos.Registro
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/* ==========================================================================
   LECTOR DE CÓDIGOS QR · P3.3 (permiso peligroso justificado)
   Responsable: Pablo Cervantes Pardo.

   Es la función que justifica android.permission.CAMERA. Hasta P3.3 el
   permiso se pedía desde el listado y nada lo usaba; ahora:

   - Se pide AQUÍ, en contexto: sólo cuando el vigilante pulsa «Escanear QR».
     Quien no escanee nunca no verá nunca el diálogo del permiso.
   - Si se deniega, el resto de la aplicación sigue igual (degradación
     elegante). Si se deniega para siempre, se ofrece abrir los ajustes.
   - La cámara sólo está abierta mientras esta pantalla está visible: se
     liga al ciclo de vida y se desliga al salir.
   - No se guarda ninguna imagen. Sólo se usa Preview (en pantalla) e
     ImageAnalysis (en memoria, fotograma a fotograma). No hay ImageCapture,
     ni ficheros, ni red: ZXing decodifica en el propio terminal.
   - Lo leído es una entrada externa y se valida en EntradaExterna.idDesdeQr.
     Un QR válido NO lanza ningún Intent: navega dentro de la aplicación a la
     misma pantalla de detalle, que sigue pidiendo el registro al servidor
     con el token del vigilante. Un QR no autoriza nada por sí mismo.
   ========================================================================== */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantallaEscaner(
    onCodigoValido: (Int) -> Unit,
    onVolver: () -> Unit
) {
    val contexto = LocalContext.current
    var concedido by remember { mutableStateOf(tienePermisoCamara(contexto)) }
    var denegadoParaSiempre by remember { mutableStateOf(false) }
    var codigoRechazado by remember { mutableStateOf(false) }

    val lanzador = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { resultado ->
        concedido = resultado
        // Tras una denegación, si el sistema ya no deja explicar el motivo es
        // que el vigilante marcó «no volver a preguntar» (o lo denegó dos veces).
        denegadoParaSiempre = !resultado &&
            contexto.actividad()?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Escanear credencial") },
                navigationIcon = { TextButton(onClick = onVolver) { Text("Volver") } }
            )
        }
    ) { relleno ->
        Column(
            modifier = Modifier.fillMaxSize().padding(relleno).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (concedido) {
                Text(
                    "Enfoca el código QR de la credencial del empleado.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(12.dp))
                VistaCamara(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    onLeido = { texto ->
                        val id = EntradaExterna.idDesdeQr(texto)
                        if (id != null) onCodigoValido(id) else codigoRechazado = true
                    }
                )
                if (codigoRechazado) {
                    Spacer(Modifier.height(12.dp))
                    // Mensaje genérico: no se repite lo que dice el código.
                    Text(
                        "Código no reconocido. Sólo se aceptan credenciales de LabAccess.",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            } else {
                Text(
                    "Para leer el código QR de la credencial del empleado, LabAccess necesita " +
                        "usar la cámara. Las imágenes no se guardan ni salen del terminal.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(16.dp))
                if (denegadoParaSiempre) {
                    Text(
                        "El permiso está denegado. Puedes activarlo en los ajustes de la aplicación.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { contexto.abrirAjustesDeLaAplicacion() }) {
                        Text("Abrir ajustes")
                    }
                } else {
                    Button(onClick = { lanzador.launch(Manifest.permission.CAMERA) }) {
                        Text("Permitir cámara")
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Sin la cámara el resto de la aplicación sigue funcionando.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

/**
 * Vista previa de la cámara trasera con análisis de fotogramas.
 * Avisa UNA sola vez por cada código distinto, para no navegar en bucle.
 */
@Composable
private fun VistaCamara(modifier: Modifier, onLeido: (String) -> Unit) {
    val contexto = LocalContext.current
    val cicloDeVida = LocalLifecycleOwner.current
    val vistaPrevia = remember { PreviewView(contexto) }
    val alLeer by rememberUpdatedState(onLeido)

    DisposableEffect(cicloDeVida) {
        val ejecutor: ExecutorService = Executors.newSingleThreadExecutor()
        val futuro = ProcessCameraProvider.getInstance(contexto)
        var proveedor: ProcessCameraProvider? = null

        futuro.addListener({
            val p = futuro.get()
            proveedor = p

            val preview = Preview.Builder().build().also {
                it.surfaceProvider = vistaPrevia.surfaceProvider
            }
            val analisis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { it.setAnalyzer(ejecutor, AnalizadorQr { texto ->
                    ContextCompat.getMainExecutor(contexto).execute { alLeer(texto) }
                }) }

            try {
                p.unbindAll()
                p.bindToLifecycle(cicloDeVida, CameraSelector.DEFAULT_BACK_CAMERA, preview, analisis)
            } catch (e: Exception) {
                // Terminal sin cámara trasera o cámara ocupada: se queda en negro.
                Registro.w("Escaner", "No se ha podido abrir la cámara: ${e.javaClass.simpleName}")
            }
        }, ContextCompat.getMainExecutor(contexto))

        onDispose {
            proveedor?.unbindAll()
            ejecutor.shutdown()
        }
    }

    AndroidView(factory = { vistaPrevia }, modifier = modifier)
}

/**
 * Analizador de CameraX: pasa el plano de luminancia (Y) de cada fotograma a
 * decodificarQr. No copia la imagen a ningún sitio fuera de este método.
 */
private class AnalizadorQr(private val alDetectar: (String) -> Unit) : ImageAnalysis.Analyzer {

    private var ultimo: String? = null

    override fun analyze(imagen: ImageProxy) {
        try {
            val plano = imagen.planes[0]
            val buffer = plano.buffer.also { it.rewind() }
            val datos = ByteArray(buffer.remaining()).also { buffer.get(it) }
            val texto = decodificarQr(datos, plano.rowStride, imagen.width, imagen.height)
            if (texto != null && texto != ultimo) {
                ultimo = texto
                alDetectar(texto)
            }
        } finally {
            imagen.close()
        }
    }
}

/**
 * Decodifica un QR con ZXing a partir de un plano de luminancia de 8 bits.
 * Sólo QR (no otros formatos). Devuelve null si no hay código legible.
 * Es interna para poder probarla en la JVM sin cámara (EntradaExternaTest).
 */
internal fun decodificarQr(datos: ByteArray, paso: Int, ancho: Int, alto: Int): String? {
    val fuente = PlanarYUVLuminanceSource(datos, paso, alto, 0, 0, ancho, alto, false)
    return try {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(fuente)), PISTAS_QR).text
    } catch (e: NotFoundException) {
        null
    } catch (e: Exception) {
        // ChecksumException / FormatException: código dañado o parcial
        null
    }
}

private val PISTAS_QR = mapOf(
    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
    DecodeHintType.TRY_HARDER to true
)

private fun tienePermisoCamara(contexto: Context): Boolean =
    ContextCompat.checkSelfPermission(contexto, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED

/** Intent con destino explícito: la ficha de ESTA aplicación en Ajustes. */
private fun Context.abrirAjustesDeLaAplicacion() {
    startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}

private fun Context.actividad(): Activity? {
    var actual = this
    while (actual is ContextWrapper) {
        if (actual is Activity) return actual
        actual = actual.baseContext
    }
    return null
}
