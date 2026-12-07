# Plan de trabajo · Fichaje de entradas y salidas con QR

Grupo: LabAccess · Fecha: 7 de diciembre de 2026

Este documento reparte el trabajo para que los cuatro avancemos **a la vez**,
cada uno con su IA y sus agentes, **sin tocar los mismos ficheros**, de forma
que todo se junte sin conflictos. Pasadle este fichero entero a vuestro
agente y decidle cuál es vuestro apartado.

**Trabajamos los cuatro en la misma rama: `feature/qr-register`**, creada desde
`main`. Cada uno sube ahí sus commits, y al terminar se abre **un solo PR**
de `feature/qr-register` a `main`.

## Qué vamos a hacer

El vigilante escanea la credencial QR de un empleado. La aplicación consulta
al backend quién es, el vigilante confirma, se registra la **entrada o la
salida** y el fichaje aparece en la lista de registros. Si no hay red, el
fichaje se guarda cifrado en una cola y se envía después.

Es lo que dice el README desde el principio: consulta de autorizaciones,
envío de eventos de acceso y cola de fichajes cuando cae la red.

| Quién | Rol (README) | Parte |
|---|---|---|
| Pablo Cervantes Pardo (pcp) | Permiso peligroso (cámara) | Paso 0 y apartado 1 |
| Eduardo Jiliberto Cañizal (Edu) | API remota | Apartado 2 |
| Ignacio Ferrer Téllez (Nacho) | Almacenamiento local | Apartado 3 |
| Jorge Manuel Gutiérrez Melgar (diyi) | Autenticación | Apartado 4 |

---

## Paso 0 · Contrato (pcp, antes que nada)

El primer commit de `feature/qr-register`: solo deja **preparadas las piezas
compartidas**, con funciones vacías marcadas `TODO(responsable)`. **Esperad a
que esté subido y haced `git pull` antes de empezar.** A partir de ahí, nadie toca los
ficheros de otro: si alguien necesita un cambio fuera de los suyos, se lo pide
al dueño.

### Formato del QR

`appsegura://credencial/E` seguido de 6 cifras (por ejemplo,
`appsegura://credencial/E000101`). El QR **ya no** abre el detalle. El enlace
profundo `appsegura://detalle/{id}` se queda como está.

### API nueva

Las dos rutas exigen `Authorization: Bearer <token>`.

**`GET /api/empleados/{codigo}`**

- `200` → `{"codigo": "E000101", "nombre": "...", "departamento": "...", "autorizado": true, "dentro": false}`
- `404` → `{"error": "Credencial no reconocida"}` (también si el código no tiene el formato)
- `401` → sin token o con un token no válido

**`POST /api/fichajes`** con cuerpo `{"codigo": "E000101", "hora_local": null}`

- `201` → `{"id": 7, "codigo": "E000101", "nombre": "...", "tipo": "ENTRADA", "fecha_hora": "2026-12-07 18:05", "diferido": false}`
- `404` si el código no existe, `403` si el empleado no está autorizado, `401` sin sesión.
- **El servidor decide** si es `ENTRADA` o `SALIDA` (según `dentro`) y pone la hora.
- El vigilante sale del token, nunca del cuerpo.
- `hora_local` solo llega en los fichajes enviados desde la cola sin red, y el servidor los marca como `diferido: true`.
- Cada fichaje se añade también a los `elementos` del vigilante, con `titulo` = nombre, `contenido` = «Entrada · E000101» (o «Salida · …») y `fecha` = «AAAA-MM-DD HH:MM». Así la lista y el detalle actuales los muestran sin cambios.

### Lo que deja el contrato en el código

- `modelo/Modelo.kt`:
  - `Empleado(codigo, nombre, departamento, autorizado, dentro)`
  - `PeticionFichaje(codigo, @SerialName("hora_local") horaLocal: String? = null)`
  - `Fichaje(id, codigo, nombre, tipo, @SerialName("fecha_hora") fechaHora, diferido)`
  - `ResultadoFichaje` con dos casos: `Registrado(fichaje)` y `Pendiente(codigo)`
  - `MotivoError.CredencialDesconocida` y `MotivoError.NoAutorizado`
- `datos/ApiServicio.kt`:
  - `@GET("api/empleados/{codigo}") suspend fun empleado(@Header("Authorization") autorizacion: String, @Path("codigo") codigo: String): Empleado`
  - `@POST("api/fichajes") suspend fun fichar(@Header("Authorization") autorizacion: String, @Body peticion: PeticionFichaje): Fichaje`
- `datos/ColaFichajes.kt` (nuevo):
  - la interfaz `ColaFichajes` con `encolar(vigilante, codigo, horaLocal)`, `pendientes(vigilante)`, `quitar(id)` y `cuantos(vigilante)`;
  - una versión vacía `ColaFichajes.Vacia`.
- `datos/Repositorio.kt`:
  - parámetro nuevo `cola: ColaFichajes = ColaFichajes.Vacia` (con valor por defecto para no romper `RepositorioTest`);
  - funciones vacías `consultarEmpleado(codigo)`, `fichar(codigo)` y `sincronizarPendientes()`.
- `VistaModelo.kt`: `estadoEmpleado`, `estadoFichaje` y `pendientes` (flujos de estado), más `consultarEmpleado`, `fichar`, `limpiarFichaje` y `sincronizar`.
- `ui/Navegacion.kt`: la ruta `credencial/{codigo}`, que vuelve a validar el código al llegar, como hace el detalle. **Sin enlace profundo** para esa ruta: solo se llega desde el lector.
- `ui/PantallaCredencial.kt`: una pantalla vacía.

---

## 1 · pcp · QR y cámara

**Ficheros:** `ui/EntradaExterna.kt`, `EntradaExternaTest.kt`, `ui/PantallaEscaner.kt` y `ui/PantallaCredencial.kt`.

- **Validación del QR:** `EntradaExterna.codigoDesdeQr(texto)` acepta solo `^appsegura://credencial/(E[0-9]{6})$` y como mucho 64 caracteres. Se retira la lectura de `detalle` por QR.
  - Pruebas con el formato bueno, un código de otra aplicación, un id de detalle, cadenas largas, `../`, espacios y mayúsculas.
- **Lector:** al leer un código válido navega a `credencial/{codigo}`.
  - Un mismo código no se vuelve a procesar hasta pasados unos segundos, para no fichar dos veces.
  - El mensaje de rechazo no repite lo que dice el código.
- **PantallaCredencial:**
  - lleva `VentanaSegura()`, porque muestra una identidad;
  - enseña nombre, departamento y si el empleado está dentro o fuera;
  - tiene un botón de confirmación: «Registrar ENTRADA» o «Registrar SALIDA»;
  - muestra el resultado: registrado, guardado sin conexión, no autorizado, credencial desconocida o sesión caducada.
  - **No se ficha nada sin que el vigilante lo confirme.**
- **Nada al logcat:** ni el código ni el nombre (`Registro` solo escribe en depuración).
- **Documento de diseño:**
  - 4.4: formato nuevo y pruebas;
  - 4.3: frase del permiso CAMERA;
  - riesgo 7: contenido del QR;
  - riesgo nuevo: **una credencial QR se puede fotografiar y reutilizar**. Mitigación: la confirmación del vigilante con la persona delante, que el servidor compruebe `autorizado` y que todo quede registrado.
- **Al final:**
  - generar QRs de prueba (válido, no autorizado, desconocido y ajeno);
  - probarlo todo en el emulador con la cámara virtual: con red, sin red, con el empleado no autorizado y con el QR ajeno;
  - volver a medir el 4.6 y el 4.7 sobre el APK definitivo.

## 2 · Edu · API remota

**Ficheros:** `servidor.py` de `backend_grupo` (se reparte por privado, **nunca al repo**), la parte nueva de `datos/ApiServicio.kt`, `datos/Repositorio.kt` y `RepositorioTest.kt`.

- **Backend:** los dos endpoints del contrato, con un diccionario `EMPLEADOS` de al menos 3 personas (dos autorizadas y una **no autorizada**).
  - Validar el formato del código también en el servidor.
  - Errores genéricos, sin decir por qué falla.
  - La hora la pone el servidor y el vigilante sale del token.
  - Añadir cada fichaje a `ELEMENTOS`.
  - **No ejecutar `generar_certificado.sh`, no cambiar el certificado ni las claves.**
- **Repositorio:**
  - `consultarEmpleado`: 404 → `CredencialDesconocida`, 401 → `SesionCaducada`, sin red → `SinConexion`.
  - `fichar`: 201 → `Registrado`, 403 → `NoAutorizado`, 404 → `CredencialDesconocida`, 401 → `SesionCaducada`. Sin red (`IOException`) → `cola.encolar(...)` y devolver `Pendiente`. Un 5xx no se encola.
  - `sincronizarPendientes()`: envía la cola con `hora_local` y quita lo enviado. Se llama al cargar la lista.
- **Pruebas** en `RepositorioTest`, con una API y una cola falsas, para cada uno de esos casos.
- **Documento de diseño:** apartado 3, que recoja los endpoints nuevos. Todo pasa por el mismo HTTPS anclado; no se cambian pines ni `10.0.2.2:8080`.
- **Inventario:** mandadle a diyi el texto de la columna de tránsito para los fichajes.

## 3 · Nacho · Almacenamiento local

**Ficheros:** `datos/BaseDatos.kt`, la implementación en `datos/ColaFichajes.kt` y `ColaFichajesTest.kt` (nuevo).

- **Tabla nueva** `fichajes_pendientes` en la misma base cifrada con SQLCipher: `id`, `vigilante`, `codigo`, `hora_local`.
  - Room pasa a la versión 2. Vale con migración destructiva, porque la base ya se borra en cada sesión.
  - Debe aguantar que la base no exista todavía (sesión sin desbloquear), igual que ahora con `dao?`.
- **`ColaFichajesRoom`**, que implementa `ColaFichajes` y separa los pendientes por vigilante.
- **Decidir y documentar qué pasa con los pendientes al cerrar sesión.** Propuesta:
  - la aplicación avisa antes de salir;
  - si el vigilante sale igualmente, se borran con todo lo demás (no puede quedar nada en claro ni huérfano);
  - si se invalida la clave, se pierden, como ya pasa con los registros.
- **Documento de diseño:** apartado 2 (tabla nueva, cuánto vive, casos en 2.5).
- **Inventario:** mandadle a diyi el texto de la columna de reposo para los fichajes.
- **Comprobación con root**, como en P3.1 6.1: tras fichar sin red, la `.db` sigue sin poder abrirse y no aparece ningún código de empleado en claro.

## 4 · diyi · Autenticación, integración y documento

**Ficheros:** `ui/PantallaLista.kt`, `ui/PantallaDetalle.kt`, `ui/Navegacion.kt` (después del contrato es el único que la toca), `README.md`, `docs/Nota_de_puesta_en_marcha.md`, `docs/inventario_datos_sensibles.md` y los apartados 1 y 5 del documento de diseño.

- **Lista:**
  - contador de fichajes pendientes (`pendientes`), y «Recargar» llama también a `sincronizar()`;
  - «Salir» con pendientes → diálogo de aviso;
  - distinguir entrada y salida en cada fila (por el texto de `contenido`).
- **Sesión:** un 401 durante el fichaje lleva al login. Los pendientes de la cola se envían en la siguiente sesión de ese mismo vigilante y nunca con el token de otro.
- **Documento y README:**
  - apartado 1: la aplicación ahora ficha, y hay amenazas nuevas (suplantación con un QR copiado, fichajes falsos con la hora manipulada);
  - apartado 5: consolidar los riesgos;
  - inventario: filas «Fichajes» y «Datos de empleado», con el texto que manden Edu y Nacho;
  - README: requisitos;
  - nota de puesta en marcha: códigos de empleado de prueba y el `servidor.py` nuevo.
- **Reparte el `backend_grupo` actualizado** por privado.
- **Al final abre el PR** de `feature/qr-register` a `main`, cuando estén las cuatro partes y la prueba en el emulador.

---

## Reglas para todos (también para vuestros agentes)

- Todos en `feature/qr-register`, **después del commit del contrato**, y solo con vuestros ficheros. Del documento de diseño, solo vuestro apartado.
- Antes de empezar y antes de cada `git push`, haced `git pull --rebase` (solo reordena vuestros commits que aún no estén subidos). **Nunca `git push --force`** en esta rama.
- Commits pequeños y con el nombre de la parte delante (por ejemplo, `QR: …`, `API: …`, `Cola: …`, `Sesión: …`).
- Antes de cada `git push`, esto tiene que terminar en `BUILD SUCCESSFUL`, sin errores de lint, para no romper la rama a los demás:

  ```powershell
  .\gradlew.bat testDebugUnitTest assembleRelease lintRelease
  ```

- Un solo PR de `feature/qr-register` a `main` al final, revisado por todos.
- **Nunca al repo:** `backend_grupo`, claves `.pem`, `claves.properties` ni `*.jks`.
- **Nunca:** ejecutar `generar_certificado.sh`, cambiar los pines o `10.0.2.2:8080`, ni firmar con la clave del grupo.
- Nada de datos de empleados ni códigos en el logcat de la release.
- Lo de grupo sigue igual y va **al final**: clave y custodia, votación del 3.3, responsables del 3.4, firma, etiqueta y SHA-256.
