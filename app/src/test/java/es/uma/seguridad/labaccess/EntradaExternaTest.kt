package es.uma.seguridad.labaccess

import es.uma.seguridad.labaccess.ui.EntradaExterna
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** P3.3 y fichaje con QR: las dos puertas de entrada (enlace profundo y QR) con datos anómalos. */
class EntradaExternaTest {

    @Test
    fun enlaceProfundo_soloPositivos() {
        assertEquals(2, EntradaExterna.idRegistro(2))
        assertNull(EntradaExterna.idRegistro(0))
        assertNull(EntradaExterna.idRegistro(-1))
        assertNull(EntradaExterna.idRegistro(Int.MIN_VALUE))
    }

    @Test
    fun navegacion_codigoEmpleado() {
        assertEquals("E000101", EntradaExterna.codigoEmpleado("E000101"))
        listOf(null, "", "e000101", "E00010", "E0001011", "E00010a", "E000101 ", "../E000101", "E٠٠٠١٠١")
            .forEach { assertNull("Debería rechazar: $it", EntradaExterna.codigoEmpleado(it)) }
    }

    @Test
    fun qr_credencialValida() {
        assertEquals("E000101", EntradaExterna.codigoDesdeQr("appsegura://credencial/E000101"))
        assertEquals("E999999", EntradaExterna.codigoDesdeQr("appsegura://credencial/E999999"))
    }

    @Test
    fun qr_rechazaTodoLoDemas() {
        listOf(
            null,
            "",
            "E000101",                                   // solo el código, sin enlace
            "appsegura://credencial/",
            "appsegura://credencial/E00010",             // 5 cifras
            "appsegura://credencial/E0001011",           // 7 cifras
            "appsegura://credencial/e000101",            // minúscula
            "appsegura://credencial/000101",
            "appsegura://credencial/E-00101",
            "appsegura://detalle/2",                     // el QR ya no abre el detalle
            "appsegura://credencial/../../etc/passwd",
            "appsegura://credencial/E000101?fichar=1",
            "appsegura://credencial/E000101#x",
            "appsegura://credencial/E000101/",
            "appsegura://credencial/E000101 ",
            " appsegura://credencial/E000101",
            "APPSEGURA://CREDENCIAL/E000101",
            "appsegura://credencial/E000101\nappsegura://credencial/E000102",
            "https://example.com/credencial/E000101",
            "intent://credencial/E000101#Intent;scheme=appsegura;end",
            "appsegura://credencial/E٠٠٠١٠١",             // cifras árabe-índicas
            "appsegura://credencial/E" + "1".repeat(100),
        ).forEach { assertNull("Debería rechazar: $it", EntradaExterna.codigoDesdeQr(it)) }
    }
}

/** P3.3: la cadena completa del lector, sin cámara: QR -> luminancia -> ZXing -> validación. */
class LectorQrTest {

    private fun fotograma(texto: String, lado: Int = 480): ByteArray {
        val matriz = com.google.zxing.qrcode.QRCodeWriter()
            .encode(texto, com.google.zxing.BarcodeFormat.QR_CODE, lado, lado)
        return ByteArray(lado * lado) { i -> if (matriz.get(i % lado, i / lado)) 0 else -1 }
    }

    private fun leer(texto: String): String? {
        val lado = 480
        val leido = es.uma.seguridad.labaccess.ui.decodificarQr(fotograma(texto, lado), lado, lado, lado)
        return EntradaExterna.codigoDesdeQr(leido)
    }

    @Test
    fun credencialValida_daElCodigoDelEmpleado() = assertEquals("E000101", leer("appsegura://credencial/E000101"))

    @Test
    fun qrAjeno_seRechaza() {
        assertNull(leer("https://example.com/phish"))
        assertNull(leer("appsegura://credencial/../../etc/passwd"))
        assertNull(leer("appsegura://detalle/2"))
    }

    @Test
    fun fotogramaSinCodigo_noDevuelveNada() {
        val lado = 480
        assertNull(es.uma.seguridad.labaccess.ui.decodificarQr(ByteArray(lado * lado) { 127 }, lado, lado, lado))
    }
}
