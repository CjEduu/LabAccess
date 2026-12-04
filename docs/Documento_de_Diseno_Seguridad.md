# Documento de diseño de seguridad · LabAccess

| | |
|---|---|
| **Aplicación** | LabAccess, control de acceso a salas críticas (`es.uma.seguridad.labaccess`) |
| **Equipo** | Jorge Manuel Gutiérrez Melgar, Ignacio Ferrer Téllez, Eduardo Jiliberto Cañizal y Pablo Cervantes Pardo |
| **Estado** | Apartados 2 y 3 redactados (P3.1 y P3.2); 1 y 5 con una primera versión; 4 esbozado, se completa en P3.3 |
| **Lector previsto** | Un grupo auditor que no conoce al equipo y no puede preguntarle |

Este documento describe qué protege LabAccess, de quién, con qué medidas y qué
se ha decidido no proteger. Sustituye al [documento de alcance](Documento_de_Alcance.md)
del Bloque II, que se conserva como entregable de aquel bloque. El
[inventario de datos sensibles](inventario_datos_sensibles.md) es la tabla de
referencia de los datos y se mantiene al día con este documento.

---

## 1. La aplicación y su modelo de amenazas

> Primera versión. Se revisa en P3.2 y P3.3.

### 1.1 Qué hace hoy la aplicación

El personal de seguridad de un laboratorio la usa en los terminales de los
puntos de paso. El vigilante inicia sesión con su usuario y contraseña, consulta
el listado de registros de acceso a la sala (quién entró, con qué detalle y a qué
hora) y abre el detalle de cada uno.

Lo que **existe** hoy, para no confundir al lector con lo previsto:

- La identidad la valida el backend común de la asignatura. No hay integración con un directorio corporativo.
- Los registros se leen del servidor y se guardan en una copia local cifrada que vive lo mismo que la sesión. **No hay cola de fichajes sin conexión**: sin red, la aplicación no registra nada.
- La aplicación pide el permiso de cámara, pero la lectura de códigos QR **no está implementada**.
- No hay claves de apertura ni comunicación con cerraduras.

### 1.2 Activos

| Activo | Por qué importa |
|---|---|
| Token de sesión del vigilante | Quien lo tenga actúa como ese vigilante ante el servidor hasta que caduque |
| Contraseña del vigilante | Da sesiones nuevas, y es probable que se reutilice en otros sistemas |
| Registros de acceso | Dicen quién entra en una sala crítica y a qué hora: sirven para ocultar una entrada o planear una |
| Identidad, nombre y rol del vigilante | Permiten saber quién está de guardia y suplantarlo |
| Metadatos de uso | Revelan horarios y turnos |

### 1.3 Adversarios considerados

1. **Quien tiene el terminal en la mano.** El compañero del relevo o alguien que lo encuentra en la garita, desbloqueado o no, con adb si la depuración está activa.
2. **Una aplicación maliciosa en el mismo terminal**, sin permisos especiales.
3. **Un proceso con privilegios totales** (root) en el terminal.
4. **Alguien conectado a la red del laboratorio**, que escucha o se interpone en el tráfico.
5. **Un vigilante legítimo que quiere ver lo que no le corresponde**, con su propio token y la API del servidor.

### 1.4 Adversarios descartados

> Propuesta del equipo, pendiente de revisar en P3.3.

- **Ataques de hardware al terminal** (extracción del chip, canales laterales contra el TEE): exceden lo que se puede defender desde la aplicación.
- **Compromiso del servidor o de su base de datos**: el backend es el común de la asignatura y no es objeto de este proyecto. Sus fallos conocidos se declaran en el apartado 5.
- **Cadena de suministro de la tienda y del sistema operativo**: se confía en la firma del sistema y en las bibliotecas de AndroidX y Google.

---

## 2. Datos en reposo

LabAccess cifra todo lo que guarda en el terminal con una única clave del
Android Keystore, que exige la huella del vigilante en cada uso. Se implementó en
P3.1 a partir del material de la asignatura, con las ampliaciones marcadas en el
código con `[LabAccess]` o `[P3.1]`.

### 2.1 Qué se cifra y dónde

| Dato | Dónde queda | Cómo |
|---|---|---|
| Token de sesión y usuario | Campo `datos` de `shared_prefs/sesion.xml` | AES-256-GCM, en un único paquete `nonce:cifrado` |
| Contraseña de la base de datos | Dentro del mismo paquete | 32 bytes de `SecureRandom`, nunca en claro en disco |
| Registros de acceso | `databases/labaccess.db` (y `-wal`, `-shm`) | SQLCipher 4.6.1 con esa contraseña, página a página |
| Contraseña del vigilante | No se guarda | — |
| Correo y DNI | No llegan al terminal | — |

### 2.2 La clave y sus condiciones de uso

- La genera el propio Keystore (alias `labaccess_clave_datos`), AES de 256 bits en modo GCM. Su material no sale del almacén: la aplicación solo maneja una referencia.
- `setUserAuthenticationRequired(true)`: cada operación exige pasar por el diálogo biométrico.
- `setInvalidatedByBiometricEnrollment(true)`: si se registra una huella nueva, el sistema destruye la clave.
- El cifrador se entrega al `BiometricPrompt` como `CryptoObject` y solo se usa el que devuelve el diálogo. Saltarse la pantalla no sirve: sin autenticación no hay cifrador utilizable.
- El nonce lo genera el sistema en cada cifrado y la etiqueta GCM de 128 bits detecta cualquier manipulación del paquete.
- La sesión se abre una vez con la huella y desde ahí vive en memoria. Con una sola huella se abren la sesión y la base de datos: no hace falta una segunda clave con ventana de validez.

### 2.3 Cuánto vive cada dato

La copia local vive lo mismo que la sesión. El fichero de la base de datos se
borra entero, con `-wal`, `-shm` y `-journal`:

- al cerrar sesión;
- al invalidarse la clave;
- al iniciar una sesión nueva;
- al arrancar la aplicación sin sesión guardada (base de datos huérfana).

Al cerrar sesión, además, la contraseña de la base de datos se sobrescribe con
ceros en memoria. Al arrancar, la aplicación borra los campos en claro y la base
de datos sin cifrar que dejaba la versión del Bloque II.

### 2.4 Registros del sistema y copias de seguridad

- El interceptor de OkHttp registra solo método, ruta, código y tamaño en depuración (`BASIC`) y nada en publicación (`NONE`).
- `RespuestaLogin.toString()` oculta el token y el repositorio ya no registra la respuesta del inicio de sesión.
- `android:allowBackup="false"`, y `backup_rules.xml` y `data_extraction_rules.xml` excluyen todo en copia en la nube y en transferencia entre dispositivos.

### 2.5 Casos que no son el camino feliz

| Situación | Comportamiento |
|---|---|
| Se registra una huella nueva con sesión guardada | La clave queda invalidada. Se borran sesión, base de datos y clave, y se vuelve al acceso |
| Se registra una huella nueva sin sesión guardada | Al proteger la siguiente sesión se detecta la clave invalidada, se destruye y se crea otra |
| Se retira el bloqueo de pantalla | El sistema destruye la clave: igual que el caso anterior |
| Terminal sin huella ni bloqueo | La aplicación se niega a guardar la sesión y lo avisa, en lugar de cerrarse o guardar sin cifrar |
| Se cancela el diálogo al desbloquear | Se queda en la puerta con un aviso, sin mostrar datos |
| Se cancela el diálogo al proteger la sesión | La sesión sigue solo en memoria y la interfaz no se muestra. Si muere el proceso no queda nada en disco |
| El paquete cifrado se ha manipulado | GCM lo detecta: se descarta todo y se vuelve a pedir el acceso |

Si la clave se invalida solo se pierde la copia local de registros, que también
está en el servidor.

### 2.6 Antes y después

| Dato | Antes de P3.1 | Después de P3.1 | Qué sigue sin proteger |
|---|---|---|---|
| Token de sesión | En claro en `sesion.xml` | AES-256-GCM con clave del Keystore ligada a la huella | En memoria mientras la sesión está abierta. Viaja por la red (apartado 3) |
| Usuario del vigilante | En claro en `sesion.xml` y en la base de datos | Dentro del paquete cifrado y en la base de datos cifrada | En memoria. Se sabe que hay sesión guardada porque el campo `datos` existe |
| Registros de acceso | SQLite legible | SQLCipher, borrados al cerrar sesión | En memoria y en pantalla con la sesión abierta. El borrado no es seguro en la memoria flash |
| Contraseña de la base de datos | No existía | 32 bytes aleatorios dentro del paquete cifrado | En memoria mientras la sesión está abierta |
| Logcat | Contraseña, token, `Authorization` y registros | Método, ruta, código y tamaño en depuración; nada del interceptor en publicación | El tamaño de las respuestas permite análisis de tráfico |
| Copias de seguridad | `allowBackup="true"` y reglas vacías | Desactivadas y todo excluido | — |

### 2.7 Qué queda fuera

- Los secretos están en memoria mientras la sesión está abierta: el cifrado protege el disco, no el proceso.
- La biometría autentica a quien tiene una huella registrada en el terminal, no a un vigilante concreto (apartado 5).
- No se ha comprobado si la clave está respaldada por hardware (TEE o StrongBox).

---

## 3. Datos en tránsito

Toda la comunicación con el backend va por HTTPS a `https://10.0.2.2:8080/`, con
el tráfico en claro prohibido y la clave pública del servidor anclada. Se
implementó en P3.2.

### 3.1 Política de red declarada

La política está en `app/src/main/res/xml/network_security_config.xml` y es la
que lleva el artefacto publicado:

- **Se prohíbe el tráfico en claro** en toda la aplicación (`cleartextTrafficPermitted="false"` en `base-config` y en el dominio). El atributo `usesCleartextTraffic` se ha retirado del manifiesto.
- **Solo se aceptan las autoridades del sistema.** El artefacto publicado no confía en el almacén del usuario ni en ningún certificado propio.
- **Se ancla la clave pública del servidor** en el dominio `10.0.2.2`: dos resúmenes SHA-256 (el certificado en uso y uno de reserva) y caducidad el 30 de junio de 2027.

Las **excepciones de desarrollo** están separadas por variante, no solo por
bloque. La variante de depuración usa su propio fichero,
`app/src/debug/res/xml/network_security_config.xml`, idéntico al anterior más un
bloque `<debug-overrides>` que añade la autoridad de laboratorio del grupo
(`app/src/debug/res/raw/cert_laboratorio.pem`) y el almacén del usuario, donde
se instala la autoridad del proxy de intercepción. Ni ese fichero ni el
certificado entran en la release: se ha comprobado sobre el APK que la release
solo contiene la política sin excepciones y ningún `.pem`.

Las anclas de `<debug-overrides>` desactivan el anclaje para las cadenas que
terminan en ellas. En depuración, por tanto, el anclaje no se evalúa contra el
backend ni contra el proxy. Es lo que permite depurar.

### 3.2 Dirección del backend

La dirección es la misma en las dos variantes: `10.0.2.2`, el alias fijo con el
que el emulador llega a su ordenador, en el puerto 8080. El APK la lleva
compilada y quien lo audite no puede cambiarla, así que no podía ser la IP de la
red local de nadie. El certificado del backend incluye `10.0.2.2` entre sus
nombres alternativos.

El backend se arranca en TLS desde su carpeta:

```
PUERTO=8080 CERT=cert.pem CLAVE=clave.pem python3 servidor.py
```

### 3.3 Decisión sobre el anclaje en producción

> Borrador de redacción, pendiente de la votación del grupo (P3.2 6.2).

Aplicaríamos anclaje en producción. Por el canal viajan las credenciales de los
vigilantes y el registro de quién entra en una sala crítica: un intermediario
que los lea puede suplantar a un vigilante o planear una entrada. El riesgo
habitual del anclaje, dejar sin servicio a los usuarios cuando cambia el
certificado, aquí es menor: la misma organización administra el servidor y la
aplicación, los terminales son corporativos y se actualizan de forma gestionada,
y el certificado no cambia por sorpresa porque lo emite una autoridad propia.
Para no depender de una versión de emergencia, el anclaje lleva un segundo
resumen de reserva y una caducidad. Anclamos la clave pública de la hoja y no la
de la autoridad, porque así un certificado firmado por nuestra autoridad pero
con otra clave tampoco pasa.

### 3.4 Procedimiento de rotación

| | |
|---|---|
| **Dominio anclado** | `10.0.2.2` |
| **Caducidad declarada** | 30 de junio de 2027 |
| **Responsable del certificado del servidor** | Pendiente de asignar |
| **Responsable de publicar la aplicación** | Pendiente de asignar |

1. **Antelación.** El cambio se prepara con al menos 60 días de margen: unos 7 para revisión en la tienda y el resto para que los terminales gestionados instalen la versión nueva. Una rotación planificada nunca se hace en el último mes antes de la caducidad.
2. **Quién avisa a quién.** El responsable del servidor avisa por escrito al responsable de la aplicación antes de tocar el certificado. El cambio en el servidor no se hace hasta que el de la aplicación confirma qué versión publicada lleva los dos resúmenes vigentes.
3. **La rotación en sí.** El servidor pasa a servir `cert_reserva.pem`, cuyo resumen ya está en la aplicación, y nadie pierde el servicio. Después se genera una reserva nueva y se publica una versión con el par actualizado. Los resúmenes se cambian en los dos ficheros de política, el de `main` y el de `debug`.
4. **Usuarios que no actualizan a tiempo.** Mientras el servidor use uno de los dos certificados que conoce su versión, siguen funcionando. Si se usara un tercero, no podrían conectar hasta actualizar. Por eso solo se retira un resumen cuando la versión que lo sustituye está instalada en todos los terminales.
5. **Detección.** El fallo de anclaje se ve en el servidor como conexiones TLS cortadas sin petición. Tras cada cambio de certificado se vigila durante 48 horas el número de inicios de sesión por hora frente al de la semana anterior.
6. **Si nadie interviene.** Al pasar la caducidad, Android deja de aplicar el anclaje y la aplicación vuelve a la validación normal contra las autoridades del sistema. No deja de funcionar, pero pierde la protección del anclaje.

### 3.5 Antes y después

| Aspecto | Antes de P3.2 | Después de P3.2 | Qué sigue sin proteger |
|---|---|---|---|
| Credenciales en tránsito | Visibles en el proxy, en claro por HTTP | Cifradas con TLS y ancladas | Visibles para quien modifique la aplicación o controle el terminal |
| Token de sesión | Visible en cada petición | Cifrado en el canal | Igual que las credenciales |
| Registros de acceso | Visibles en las respuestas | Cifrados en el canal | Igual que las credenciales |
| Metadatos de la conexión | Visibles: ruta, tamaños y horarios | Se ocultan rutas y contenido | Dirección del servidor, tamaño y momento de cada petición |
| Autorización del servidor | Sin comprobar la propiedad | Igual | El servidor sigue entregando registros ajenos a cualquier token válido: cifrar el canal no lo toca (apartado 5) |

### 3.6 Lo que el canal no protege

- **La autorización del servidor.** `GET /api/elementos/{id}` devuelve registros de otros vigilantes y `GET /api/admin/usuarios` no comprueba el rol. Quien tenga un token válido lo consigue por un canal perfectamente cifrado.
- **El propio terminal.** El anclaje impide la intercepción con un proxy, pero no el análisis de quien controla el dispositivo: puede modificar la aplicación o leer su memoria.
- **El análisis de tráfico.** El tamaño y el momento de cada petición siguen siendo visibles.

### 3.7 Cómo entra el grupo auditor

La release solo confía en las autoridades del sistema, así que contra nuestro
backend de laboratorio no conecta en un terminal normal. Es lo que pide P3.2 y
P3.3 lo da por correcto, pero el grupo auditor necesita entrar. No se ha
abierto ninguna excepción en la aplicación para eso: la confianza se añade en
el terminal del auditor, como haría un administrador con una autoridad interna.

- **Almacén del sistema.** En Android 14 o superior las autoridades del sistema
  están en el módulo APEX de Conscrypt (`/apex/com.android.conscrypt/cacerts`),
  de solo lectura. El script `instalar_autoridad_emulador.sh`, que va en la
  carpeta del backend, copia ese almacén a un tmpfs, le añade nuestra autoridad
  y lo monta encima del APEX en zygote y en las aplicaciones en marcha. Requiere
  una imagen Google APIs con `adb root` y no sobrevive a un reinicio.
- **Anclaje.** Tener la autoridad no basta: la aplicación ancla la clave pública
  de la hoja. El auditor tiene que servir nuestro `cert.pem` con `clave.pem`, o
  la reserva. Si vuelve a ejecutar `generar_certificado.sh`, se crean claves
  nuevas y la aplicación deja de conectar.
- **Comprobado** el 4 de diciembre de 2026 en un emulador Google APIs de la
  API 36: sin la autoridad, la release no conecta; con ella, el acceso con
  `ana` llega a la pantalla de proteger la sesión. Un certificado reemitido con
  `clave.pem` y firmado por nuestra autoridad conserva el pin `Bmfuh/Sb…`.

Los pasos están en la [nota de puesta en marcha](Nota_de_puesta_en_marcha.md).
Que la confianza dependa de un terminal con root es una condición del
laboratorio, no de producción: en producción el backend tendría un certificado
de una autoridad pública o la autoridad corporativa iría por la gestión de
dispositivos.

---

## 4. Superficie y endurecimiento

> Se completa en P3.3.

Contenido previsto:

- La lista de verificación de la sección 5 de P3.3, completa, con su estado y su justificación.
- Componentes exportados y validación de la entrada por el enlace profundo `appsegura://detalle/{id}`.
- Justificación de cada permiso, incluido el de cámara.
- Las cinco fugas: pantalla (`FLAG_SECURE`), registros de la versión publicada, copias de seguridad, portapapeles y notificaciones.
- Reducción de código con el motivo de cada regla de conservación, inventario de dependencias y medida de resiliencia con su límite y el tiempo medido.
- Custodia de la clave de firma del grupo.

---

## 5. Riesgos asumidos

> Se amplía a lo largo del bloque. Cada riesgo dice qué queda expuesto y por qué se acepta.

1. **La biometría autentica a quien tiene una huella registrada en el terminal, no a un vigilante concreto.** Si varios guardias registran su huella en el mismo terminal de garita, cualquiera de ellos puede desbloquear la sesión guardada de otro. Lo mitiga el borrado al cerrar sesión, pero no si alguien deja la sesión abierta.
2. **Los secretos están en memoria mientras la sesión está abierta.** Un adversario con root y la aplicación desbloqueada puede leerlos. Defenderse de eso exige medidas del sistema, no de la aplicación.
3. **Basta un toque al abrir la aplicación.** Una vez desbloqueada, la sesión sigue abierta hasta que se cierra o muere el proceso; el botón de inicio no la cierra.
4. **El borrado de ficheros no es seguro a nivel físico**, aunque lo borrado ya estaba cifrado.
5. **No se ha comprobado si la clave está respaldada por hardware.**
6. **El servidor no comprueba la autorización.** `GET /api/elementos/{id}` devuelve registros de otros vigilantes y `GET /api/admin/usuarios` no comprueba el rol. Además guarda las contraseñas sin resumen ni sal. Es el backend común de la asignatura y no se ha modificado; la aplicación no puede compensarlo.
7. **El permiso de cámara se pide sin uso todavía.** La lectura de códigos QR no está implementada. Pendiente de decidir en P3.3 si se justifica o se retira.
