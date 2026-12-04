# LabAccess · Nota de puesta en marcha

| | |
|---|---|
| **APK** | El que acompaña a esta nota, firmado y en su variante de publicación |
| **SHA-256 del APK** | `PENDIENTE: se escribe al firmar el APK definitivo, en minúsculas` |
| **Backend** | La carpeta `backend_grupo` del paquete, tal como la usamos |
| **Dirección que espera la aplicación** | `https://10.0.2.2:8080/`, solo desde el emulador de Android |

La aplicación solo confía en las autoridades del **sistema** y ancla la clave
pública del certificado del backend. Para entrar hacen falta tres cosas: nuestro
backend con **nuestro** certificado, nuestra autoridad de laboratorio en el
almacén del sistema del emulador y un emulador con bloqueo de pantalla y huella.

## 1. El backend

Requiere Python 3. Se arranca en HTTPS en el puerto 8080, desde la carpeta `backend_grupo`:

    # Windows (PowerShell)
    $env:PUERTO="8080"; $env:CERT="cert.pem"; $env:CLAVE="clave.pem"; py -u servidor.py
    # Linux y macOS
    PUERTO=8080 CERT=cert.pem CLAVE=clave.pem python3 -u servidor.py

Comprobación (debe responder `{"estado": "ok", ...}`):

    curl.exe --ssl-no-revoke --cacert ca.pem https://localhost:8080/api/salud   # Windows
    curl --cacert ca.pem https://localhost:8080/api/salud                       # Linux y macOS

**No ejecutéis `generar_certificado.sh`.** Crea claves nuevas, y la aplicación
solo acepta las claves públicas de `cert.pem` y de `cert_reserva.pem`. Si
necesitáis otro certificado, reemitidlo con la **misma clave** (`clave.pem`) y
firmado por `ca.pem`. Las órdenes son de bash (Linux, macOS o Git Bash en
Windows). En Git Bash, anteponed `MSYS_NO_PATHCONV=1` a la de `openssl req`:

    printf 'basicConstraints=CA:FALSE\nkeyUsage=critical,digitalSignature,keyEncipherment\nextendedKeyUsage=serverAuth\nsubjectAltName=DNS:localhost,IP:127.0.0.1,IP:10.0.2.2\n' > hoja.ext
    openssl req -new -key clave.pem -subj "/CN=backend de practicas SEM" -out hoja.csr
    openssl x509 -req -in hoja.csr -CA ca.pem -CAkey ca-clave.pem -CAcreateserial -days 825 -extfile hoja.ext -out hoja.pem
    cat hoja.pem ca.pem > cert.pem

## 2. El emulador

Hace falta una imagen **Google APIs** (no Google Play) de la API 34 o superior,
porque las de Google Play no permiten `adb root`. Lo hemos probado con
`system-images;android-36;google_apis;x86_64`. Desde la carpeta `backend_grupo`,
con el emulador arrancado:

    adb root
    adb push ca.pem /data/local/tmp/ac692ebf.0
    adb push instalar_autoridad_emulador.sh /data/local/tmp/
    adb shell sh /data/local/tmp/instalar_autoridad_emulador.sh

El script monta un almacén con nuestra autoridad encima del de Conscrypt. **No
sobrevive a un reinicio:** después de reiniciar el emulador hay que repetir las
cuatro órdenes.

LabAccess guarda la sesión cifrada con una clave que exige la huella, así que
el emulador necesita un PIN y una huella registrada:

    adb shell locksettings set-pin 1234

Después, en Ajustes › Seguridad › Huella, registrad una huella. Cada vez que
pida tocar el sensor: `adb emu finger touch 1`.

## 3. La aplicación

    adb install <APK>
    Get-FileHash <APK> -Algorithm SHA256     # Windows; en Linux y macOS: shasum -a 256 <APK>

El resumen debe coincidir con el de la tabla de arriba. La aplicación se abre
desde el cajón de aplicaciones.

| Usuario | Contraseña | Rol |
|---|---|---|
| `ana` | `Practica2024` | usuario |
| `luis` | `Practica2024` | usuario |
| `admin` | `Administrador` | administrador |

Tras entrar, «Confirmar» pide la huella: `adb emu finger touch 1`.

**Si aparece «No se ha podido conectar»:** el backend no está en marcha en el 8080,
el emulador se ha reiniciado y falta repetir el apartado 2, o el certificado del
backend no es el nuestro.
