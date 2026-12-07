package es.uma.seguridad.labaccess

import es.uma.seguridad.labaccess.datos.*
import es.uma.seguridad.labaccess.modelo.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import javax.net.ssl.SSLPeerUnverifiedException

/**
 * Pruebas unitarias de la capa de red y repositorio (API remota + respaldo local).
 * No añaden dependencias externas: usan dobles en memoria sobre ApiServicio,
 * AlmacenSesion y RegistroAccesoDao.
 */
class RepositorioTest {

    private class SesionFalsa(
        var token: String? = null,
        var usuario: String? = null
    ) : AlmacenSesion {
        var sesionesCerradas = 0
        override fun guardarSesion(token: String, usuario: String) {
            this.token = token
            this.usuario = usuario
        }
        override fun obtenerToken(): String? = token
        override fun obtenerUsuario(): String? = usuario
        override fun cerrarSesion() {
            token = null
            usuario = null
            sesionesCerradas++
        }
    }

    private class DaoFalso(inicial: List<RegistroAccesoEntidad> = emptyList()) : RegistroAccesoDao {
        val filas = inicial.associateBy { it.id }.toMutableMap()
        override suspend fun obtenerDe(vigilante: String): List<RegistroAccesoEntidad> =
            filas.values.filter { it.vigilante == vigilante }.sortedByDescending { it.fecha }
        override suspend fun guardar(registros: List<RegistroAccesoEntidad>) {
            registros.forEach { filas[it.id] = it }
        }
        override suspend fun borrarDe(vigilante: String) {
            filas.entries.removeIf { it.value.vigilante == vigilante }
        }
    }

    private class ApiFalsa(
        var onLogin: suspend (PeticionLogin) -> RespuestaLogin = { error("No esperado") },
        var onRegistros: suspend (String) -> RespuestaRegistros = { error("No esperado") },
        var onRegistro: suspend (String, Int) -> RegistroAcceso = { _, _ -> error("No esperado") },
        var onPerfil: suspend (String) -> Perfil = { error("No esperado") },
        var onEmpleado: suspend (String, String) -> Empleado = { _, _ -> error("No esperado") },
        var onFichar: suspend (String, PeticionFichaje) -> Fichaje = { _, _ -> error("No esperado") }
    ) : ApiServicio {
        var llamadas = 0
        override suspend fun login(peticion: PeticionLogin): RespuestaLogin {
            llamadas++
            return onLogin(peticion)
        }
        override suspend fun registros(autorizacion: String): RespuestaRegistros {
            llamadas++
            return onRegistros(autorizacion)
        }
        override suspend fun registro(autorizacion: String, id: Int): RegistroAcceso {
            llamadas++
            return onRegistro(autorizacion, id)
        }
        override suspend fun perfil(autorizacion: String): Perfil {
            llamadas++
            return onPerfil(autorizacion)
        }
        override suspend fun empleado(autorizacion: String, codigo: String): Empleado {
            llamadas++
            return onEmpleado(autorizacion, codigo)
        }
        override suspend fun fichar(autorizacion: String, peticion: PeticionFichaje): Fichaje {
            llamadas++
            return onFichar(autorizacion, peticion)
        }
    }

    private fun errorHttp(codigo: Int): HttpException =
        HttpException(
            Response.error<Any>(
                codigo,
                """{"error":"fallo"}""".toResponseBody("application/json".toMediaType())
            )
        )

    // --- POST /api/login ---

    @Test
    fun iniciarSesion_exito_guardaTokenYUsuarioYOcultaTokenEnToString() = runBlocking {
        val sesion = SesionFalsa()
        val respuesta = RespuestaLogin("tok-secreto-123", "ana", "Ana Ruiz", "usuario")
        val api = ApiFalsa(onLogin = {
            assertEquals("ana", it.usuario)
            assertEquals("Practica2024", it.clave)
            respuesta
        })
        val repo = Repositorio(api, sesion) { null }

        val resultado = repo.iniciarSesion("ana", "Practica2024")

        assertEquals(EstadoUi.Exito(respuesta), resultado)
        assertEquals("tok-secreto-123", sesion.token)
        assertEquals("ana", sesion.usuario)
        assertFalse(respuesta.toString().contains("tok-secreto-123"))
        assertTrue(respuesta.toString().contains("<oculto>"))
    }

    @Test
    fun iniciarSesion_401y404_devuelvenElMismoErrorSinEnumerarUsuarios() = runBlocking {
        val repo401 = Repositorio(ApiFalsa(onLogin = { throw errorHttp(401) }), SesionFalsa()) { null }
        val repo404 = Repositorio(ApiFalsa(onLogin = { throw errorHttp(404) }), SesionFalsa()) { null }

        assertEquals(
            EstadoUi.Error(MotivoError.CredencialesNoValidas),
            repo401.iniciarSesion("ana", "mal")
        )
        assertEquals(
            EstadoUi.Error(MotivoError.CredencialesNoValidas),
            repo404.iniciarSesion("noexiste", "mal")
        )
    }

    @Test
    fun iniciarSesion_errorRedOPinning_devuelveSinConexion() = runBlocking {
        val repoRed = Repositorio(ApiFalsa(onLogin = { throw IOException("timeout") }), SesionFalsa()) { null }
        val repoPin = Repositorio(
            ApiFalsa(onLogin = { throw SSLPeerUnverifiedException("pin mismatch") }),
            SesionFalsa()
        ) { null }

        assertEquals(EstadoUi.Error(MotivoError.SinConexion), repoRed.iniciarSesion("ana", "x"))
        assertEquals(EstadoUi.Error(MotivoError.SinConexion), repoPin.iniciarSesion("ana", "x"))
    }

    // --- GET /api/elementos ---

    @Test
    fun obtenerRegistros_sinToken_devuelveSesionCaducadaSinLlamarApi() = runBlocking {
        val api = ApiFalsa()
        val repo = Repositorio(api, SesionFalsa(token = null)) { null }

        assertEquals(EstadoUi.Error(MotivoError.SesionCaducada), repo.obtenerRegistros())
        assertEquals(0, api.llamadas)
    }

    @Test
    fun obtenerRegistros_exito_enviaBearerYGuardaCopiaLocalDelVigilante() = runBlocking {
        val dao = DaoFalso()
        val sesion = SesionFalsa(token = "abc", usuario = "ana")
        val remotos = listOf(RegistroAcceso(1, "Carlos", "Sala criogénica", "2026-12-01"))
        val api = ApiFalsa(onRegistros = { auth ->
            assertEquals("Bearer abc", auth)
            RespuestaRegistros(remotos)
        })
        val repo = Repositorio(api, sesion) { dao }

        val resultado = repo.obtenerRegistros()

        assertEquals(EstadoUi.Exito(remotos), resultado)
        val guardados = dao.obtenerDe("ana")
        assertEquals(1, guardados.size)
        assertEquals("ana", guardados.first().vigilante)
        assertEquals("Carlos", guardados.first().persona)
    }

    @Test
    fun obtenerRegistros_sinRed_usaCopiaLocalAisladaPorVigilante() = runBlocking {
        val dao = DaoFalso(
            listOf(
                RegistroAccesoEntidad(1, "Entrada Ana", "Sala A", "2026-12-01", vigilante = "ana"),
                RegistroAccesoEntidad(2, "Entrada Luis", "Sala B", "2026-12-02", vigilante = "luis")
            )
        )
        val sesion = SesionFalsa(token = "abc", usuario = "ana")
        val api = ApiFalsa(onRegistros = { throw IOException("sin red") })
        val repo = Repositorio(api, sesion) { dao }

        val resultado = repo.obtenerRegistros()

        assertEquals(
            EstadoUi.Exito(listOf(RegistroAcceso(1, "Entrada Ana", "Sala A", "2026-12-01"))),
            resultado
        )
    }

    @Test
    fun obtenerRegistros_sinRedYSinCopiaLocal_devuelveSinConexion() = runBlocking {
        val sesion = SesionFalsa(token = "abc", usuario = "ana")
        val api = ApiFalsa(onRegistros = { throw IOException("sin red") })
        val repoSinDao = Repositorio(api, sesion) { null }
        val repoDaoVacio = Repositorio(api, sesion) { DaoFalso() }

        assertEquals(EstadoUi.Error(MotivoError.SinConexion), repoSinDao.obtenerRegistros())
        assertEquals(EstadoUi.Error(MotivoError.SinConexion), repoDaoVacio.obtenerRegistros())
    }

    @Test
    fun obtenerRegistros_http401_devuelveSesionCaducadaYNoSirveCache() = runBlocking {
        val dao = DaoFalso(
            listOf(RegistroAccesoEntidad(1, "Viejo", "Sala A", "2026-12-01", vigilante = "ana"))
        )
        val sesion = SesionFalsa(token = "caducado", usuario = "ana")
        val api = ApiFalsa(onRegistros = { throw errorHttp(401) })
        val repo = Repositorio(api, sesion) { dao }

        assertEquals(EstadoUi.Error(MotivoError.SesionCaducada), repo.obtenerRegistros())
    }

    @Test
    fun obtenerRegistros_http500_recurreACopiaLocal() = runBlocking {
        val dao = DaoFalso(
            listOf(RegistroAccesoEntidad(1, "Cache", "Sala A", "2026-12-01", vigilante = "ana"))
        )
        val sesion = SesionFalsa(token = "abc", usuario = "ana")
        val api = ApiFalsa(onRegistros = { throw errorHttp(500) })
        val repo = Repositorio(api, sesion) { dao }

        assertEquals(
            EstadoUi.Exito(listOf(RegistroAcceso(1, "Cache", "Sala A", "2026-12-01"))),
            repo.obtenerRegistros()
        )
    }

    // --- GET /api/elementos/{id} y GET /api/perfil ---

    @Test
    fun obtenerRegistro_manejaExito401404YSinRed() = runBlocking {
        val sesion = SesionFalsa(token = "tok", usuario = "ana")
        val esperado = RegistroAcceso(2, "Cuenta", "Detalle", "2024-04-02")

        val repoOk = Repositorio(
            ApiFalsa(onRegistro = { auth, id ->
                assertEquals("Bearer tok", auth)
                assertEquals(2, id)
                esperado
            }),
            sesion
        ) { null }
        assertEquals(EstadoUi.Exito(esperado), repoOk.obtenerRegistro(2))

        val repo401 = Repositorio(ApiFalsa(onRegistro = { _, _ -> throw errorHttp(401) }), sesion) { null }
        assertEquals(EstadoUi.Error(MotivoError.SesionCaducada), repo401.obtenerRegistro(2))

        val repo404 = Repositorio(ApiFalsa(onRegistro = { _, _ -> throw errorHttp(404) }), sesion) { null }
        assertEquals(EstadoUi.Error(MotivoError.Desconocido), repo404.obtenerRegistro(999))

        val repoRed = Repositorio(ApiFalsa(onRegistro = { _, _ -> throw IOException("down") }), sesion) { null }
        assertEquals(EstadoUi.Error(MotivoError.SinConexion), repoRed.obtenerRegistro(2))
    }

    @Test
    fun obtenerPerfil_maneja401YSinRed() = runBlocking {
        val sesion = SesionFalsa(token = "tok", usuario = "ana")
        val repo401 = Repositorio(ApiFalsa(onPerfil = { throw errorHttp(401) }), sesion) { null }
        val repoRed = Repositorio(ApiFalsa(onPerfil = { throw IOException("down") }), sesion) { null }

        assertEquals(EstadoUi.Error(MotivoError.SesionCaducada), repo401.obtenerPerfil())
        assertEquals(EstadoUi.Error(MotivoError.SinConexion), repoRed.obtenerPerfil())
    }

    // --- ClienteRed y contrato JSON ---

    @Test
    fun clienteRed_usaHttpsYReutilizaInstancia() {
        assertTrue(ClienteRed.BASE_URL.startsWith("https://"))
        assertSame(ClienteRed.crear(), ClienteRed.crear())
    }

    @Test
    fun contratoJson_traduceSerialNameEIgnoraCamposDesconocidos() {
        val json = Json { ignoreUnknownKeys = true }
        val crudo = """
            {
              "elementos": [
                {"id": 2, "titulo": "Ana Ruiz", "contenido": "Sala 3", "fecha": "2026-12-07", "extra": 99}
              ],
              "servidor": "SEM-Practicas/1.0"
            }
        """.trimIndent()

        val respuesta = json.decodeFromString<RespuestaRegistros>(crudo)

        assertEquals(1, respuesta.registros.size)
        assertEquals(RegistroAcceso(2, "Ana Ruiz", "Sala 3", "2026-12-07"), respuesta.registros.first())
    }
}
