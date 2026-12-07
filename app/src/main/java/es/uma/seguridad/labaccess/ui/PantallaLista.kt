package es.uma.seguridad.labaccess.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import es.uma.seguridad.labaccess.modelo.*

/**
 * Listado de registros de acceso. ESTÁ TERMINADA: no hace falta tocarla en P2.2.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantallaLista(
    estado: EstadoUi<List<RegistroAcceso>>,
    onRecargar: () -> Unit,
    onSalir: () -> Unit,
    onAbrir: (Int) -> Unit,
    onEscanear: () -> Unit
) {
    /*
     * [P3.3 · paso 5a] La lista enseña nombre, detalle y hora de cada entrada
     * a la sala: igual de sensible que el detalle. No se captura ni aparece en
     * la vista de recientes.
     */
    VentanaSegura()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Registros de acceso") },
                actions = {
                    TextButton(onClick = onRecargar) { Text("Recargar") }
                    TextButton(onClick = onSalir) { Text("Salir") }
                }
            )
        }
    ) { relleno ->
        Column(modifier = Modifier.fillMaxSize().padding(relleno)) {
            /*
             * [P3.3] Antes había aquí un botón «Conceder permiso» que pedía la
             * cámara sin que nada la usara. Ahora el botón lleva al lector QR,
             * y es esa pantalla la que pide el permiso, sólo cuando hace falta.
             */
            Button(
                onClick = onEscanear,
                modifier = Modifier.padding(horizontal = 16.dp)
            ) {
                Text("Escanear QR")
            }
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                when (estado) {
                    is EstadoUi.Reposo -> Text("Pulsa Recargar para cargar los datos")
                    is EstadoUi.Cargando -> CircularProgressIndicator()
                    is EstadoUi.Error -> Text(
                        text = mensajeDeErrorLista(estado.motivo),
                        color = MaterialTheme.colorScheme.error
                    )
                    is EstadoUi.Exito -> LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(16.dp)
                    ) {
                        items(estado.datos) { registro ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp)
                                    .clickable { onAbrir(registro.id) }
                            ) {
                                Column(Modifier.padding(16.dp)) {
                                    Text(registro.persona, style = MaterialTheme.typography.titleMedium)
                                    Spacer(Modifier.height(4.dp))
                                    Text(registro.detalle, style = MaterialTheme.typography.bodyMedium)
                                    Spacer(Modifier.height(4.dp))
                                    Text(registro.fecha, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun mensajeDeErrorLista(motivo: MotivoError): String = when (motivo) {
    MotivoError.SinConexion -> "No se ha podido conectar. Inténtalo de nuevo."
    MotivoError.SesionCaducada -> "La sesión ha caducado. Vuelve a entrar."
    MotivoError.CredencialesNoValidas,
    MotivoError.Desconocido -> "No se han podido cargar los registros."
}
