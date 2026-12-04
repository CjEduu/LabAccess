package es.uma.seguridad.labaccess

import es.uma.seguridad.labaccess.ui.EntradaExterna
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** P3.3: las dos puertas de entrada (enlace profundo y QR) con datos anómalos. */
class EntradaExternaTest {

    @Test
    fun enlaceProfundo_soloPositivos() {
        assertEquals(2, EntradaExterna.idRegistro(2))
        assertNull(EntradaExterna.idRegistro(0))
        assertNull(EntradaExterna.idRegistro(-1))
        assertNull(EntradaExterna.idRegistro(Int.MIN_VALUE))
    }

    @Test
    fun qr_credencialValida() {
        assertEquals(2, EntradaExterna.idDesdeQr("appsegura://detalle/2"))
        assertEquals(999999999, EntradaExterna.idDesdeQr("appsegura://detalle/999999999"))
    }

    @Test
    fun qr_rechazaTodoLoDemas() {
        listOf(
            null,
            "",
            "2",
            "appsegura://detalle/",
            "appsegura://detalle/0",
            "appsegura://detalle/-1",
            "appsegura://detalle/02",
            "appsegura://detalle/1234567890",          // fuera de rango
            "appsegura://detalle/99999999999999999999",
            "appsegura://detalle/../../etc/passwd",
            "appsegura://detalle/2?token=x",
            "appsegura://detalle/2 ",
            " appsegura://detalle/2",
            "APPSEGURA://DETALLE/2",
            "appsegura://detalle/2\nappsegura://detalle/3",
            "https://example.com/detalle/2",
            "intent://detalle/2#Intent;scheme=appsegura;end",
            "appsegura://detalle/٢",                    // cifra árabe-índica
            "appsegura://detalle/" + "1".repeat(100),
        ).forEach { assertNull("Debería rechazar: $it", EntradaExterna.idDesdeQr(it)) }
    }
}

/** P3.3: la cadena completa del lector, sin cámara: QR -> luminancia -> ZXing -> validación. */
class LectorQrTest {

    private fun fotograma(texto: String, lado: Int = 480): ByteArray {
        val matriz = com.google.zxing.qrcode.QRCodeWriter()
            .encode(texto, com.google.zxing.BarcodeFormat.QR_CODE, lado, lado)
        return ByteArray(lado * lado) { i -> if (matriz.get(i % lado, i / lado)) 0 else -1 }
    }

    private fun leer(texto: String): Int? {
        val lado = 480
        val leido = es.uma.seguridad.labaccess.ui.decodificarQr(fotograma(texto, lado), lado, lado, lado)
        return EntradaExterna.idDesdeQr(leido)
    }

    @Test
    fun credencialValida_abreSuRegistro() = assertEquals(2, leer("appsegura://detalle/2"))

    @Test
    fun qrAjeno_seRechaza() {
        assertNull(leer("https://example.com/phish"))
        assertNull(leer("appsegura://detalle/../../etc/passwd"))
    }

    @Test
    fun fotogramaSinCodigo_noDevuelveNada() {
        val lado = 480
        assertNull(es.uma.seguridad.labaccess.ui.decodificarQr(ByteArray(lado * lado) { 127 }, lado, lado, lado))
    }
}
