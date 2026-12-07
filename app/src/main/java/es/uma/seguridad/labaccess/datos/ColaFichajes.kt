package es.uma.seguridad.labaccess.datos

/* ==========================================================================
   COLA DE FICHAJES SIN RED (contrato común, docs/plan_fichaje_qr.md)

   Si al fichar no hay red, el fichaje se guarda aquí y se envía después con
   su hora local. La implementación real (Room sobre la base de datos cifrada
   con SQLCipher) es de Nacho: TODO(Nacho) ColaFichajesRoom.

   Los pendientes van siempre separados por vigilante: los de uno nunca se
   envían con el token de otro.
   ========================================================================== */

/** Un fichaje guardado sin red. horaLocal: "AAAA-MM-DD HH:MM" del terminal. */
data class FichajePendiente(
    val id: Long,
    val codigo: String,
    val horaLocal: String
)

interface ColaFichajes {

    suspend fun encolar(vigilante: String, codigo: String, horaLocal: String)

    /** Pendientes de este vigilante, del más antiguo al más reciente. */
    suspend fun pendientes(vigilante: String): List<FichajePendiente>

    suspend fun quitar(id: Long)

    suspend fun cuantos(vigilante: String): Int

    /**
     * Cola que no guarda nada. Es la que se usa hasta que esté ColaFichajesRoom,
     * y la que reciben las pruebas que no la necesitan. Con ella, un fichaje
     * sin red se pierde.
     */
    object Vacia : ColaFichajes {
        override suspend fun encolar(vigilante: String, codigo: String, horaLocal: String) {}
        override suspend fun pendientes(vigilante: String): List<FichajePendiente> = emptyList()
        override suspend fun quitar(id: Long) {}
        override suspend fun cuantos(vigilante: String): Int = 0
    }
}
