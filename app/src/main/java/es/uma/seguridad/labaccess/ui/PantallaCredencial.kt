package es.uma.seguridad.labaccess.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import es.uma.seguridad.labaccess.modelo.Empleado
import es.uma.seguridad.labaccess.modelo.EstadoUi
import es.uma.seguridad.labaccess.modelo.ResultadoFichaje

/**
 * Pantalla de la credencial leída con el QR: quién es el empleado y el botón
 * para registrar su entrada o su salida.
 *
 * Contrato común (docs/plan_fichaje_qr.md). TODO(pcp): la pantalla completa,
 * con VentanaSegura(), los datos del empleado, la confirmación del vigilante
 * y el resultado del fichaje.
 *
 * @param codigo código ya validado con EntradaExterna.codigoEmpleado, o null.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantallaCredencial(
    codigo: String?,
    estadoEmpleado: EstadoUi<Empleado>,
    estadoFichaje: EstadoUi<ResultadoFichaje>,
    onConsultar: (String) -> Unit,
    onFichar: (String) -> Unit,
    onVolver: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Credencial") },
                navigationIcon = {
                    IconButton(onClick = onVolver) {
                        Icon(
                            imageVector = Iconos.Volver,
                            contentDescription = "Volver",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            )
        }
    ) { relleno ->
        Box(
            modifier = Modifier.fillMaxSize().padding(relleno),
            contentAlignment = Alignment.Center
        ) {
            Text(if (codigo == null) "Credencial no válida" else "Credencial leída")
        }
    }
}
