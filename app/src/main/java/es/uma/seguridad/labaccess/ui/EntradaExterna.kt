package es.uma.seguridad.labaccess.ui

/* ==========================================================================
   VALIDACIÓN DE LO QUE ENTRA DE FUERA · P3.3 (pasos 4 y permiso de cámara)
   Responsable: Pablo Cervantes Pardo.

   La aplicación tiene dos puertas por las que llega un identificador de
   registro escrito por alguien que no es la propia aplicación:

     1. El enlace profundo appsegura://detalle/{id} (P2.3). Cualquier
        aplicación del terminal puede invocarlo.
     2. El código QR que lee la cámara. Cualquiera puede imprimir un QR y
        ponerlo delante del terminal de la garita.

   Las dos pasan por aquí, así que hay un único sitio donde se decide qué es
   un identificador válido. NavType.IntType ya descarta lo que no es un
   entero en el enlace profundo, pero no comprueba el rango; y el QR llega
   como texto libre, sin ningún tipo que filtre nada.

   Lo que esto NO hace: decidir si el registro es de este vigilante. Eso es
   autorización y vive en el servidor (documento de diseño, apartado 5).
   ========================================================================== */
object EntradaExterna {

    /** Un QR de credencial de LabAccess no necesita más que esto. */
    private const val LONGITUD_MAXIMA_QR = 64

    /**
     * Formato del QR de credencial: el mismo enlace del detalle, con un
     * identificador decimal de 1 a 9 cifras sin signo ni ceros a la izquierda.
     * Se compara entero (matches), sin espacios, mayúsculas ni parámetros.
     */
    private val FORMATO_QR = Regex("^appsegura://detalle/([1-9][0-9]{0,8})$")

    /**
     * Valida un identificador que ya es un entero (enlace profundo).
     * Devuelve null si no es positivo.
     */
    fun idRegistro(valor: Int): Int? = valor.takeIf { it > 0 }

    /**
     * Código de empleado de una credencial: "E" y 6 cifras (contrato común,
     * docs/plan_fichaje_qr.md). Se usa al llegar a la ruta credencial/{codigo}
     * para no confiar en lo que trae la navegación. Devuelve null si no encaja.
     */
    private val FORMATO_CODIGO_EMPLEADO = Regex("^E[0-9]{6}$")

    fun codigoEmpleado(valor: String?): String? =
        valor?.takeIf { FORMATO_CODIGO_EMPLEADO.matches(it) }

    /**
     * Valida el texto leído de un QR. Devuelve el identificador si el código
     * es una credencial de LabAccess, o null para cualquier otra cosa: URL de
     * otra web, otro esquema, texto, números fuera de rango...
     *
     * El contenido rechazado NO se muestra ni se registra: puede ser cualquier
     * cosa que alguien haya decidido imprimir.
     */
    fun idDesdeQr(texto: String?): Int? {
        if (texto == null || texto.length > LONGITUD_MAXIMA_QR) return null
        val cifras = FORMATO_QR.matchEntire(texto)?.groupValues?.get(1) ?: return null
        return cifras.toIntOrNull()?.let(::idRegistro)
    }
}
