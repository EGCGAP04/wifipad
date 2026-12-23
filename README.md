# wifipad

Usá tu celular Android como gamepad de la PC por Wi-Fi.

La app de Android manda el estado del control por UDP 60 veces por segundo, y un servidor en la PC crea un gamepad virtual en Linux con `uinput`, que los juegos reconocen como un control de Xbox 360. Todo está escrito en Kotlin.

> Estado: en desarrollo. Ver el roadmap en [`CLAUDE.md`](CLAUDE.md).

## Estructura

```
protocol/   Protocolo compartido (Kotlin/JVM)
server/     Servidor para Linux (Kotlin/JVM + libevdev vía JNA)
app/        App Android
docs/       Especificación del protocolo
```

## Servidor (Linux)

### 1. Dependencias

```bash
sudo apt install libevdev2 evtest jstest-gtk
```

Necesitás un JDK 25: `sudo apt install openjdk-25-jdk`. También sirve el que trae Android Studio, si está actualizado.

### 2. Permisos para `/dev/uinput` (una sola vez)

```bash
sudo cp server/udev/70-wifipad-uinput.rules /etc/udev/rules.d/
echo uinput | sudo tee /etc/modules-load.d/uinput.conf
sudo modprobe uinput
sudo udevadm control --reload-rules && sudo udevadm trigger
```

Para comprobarlo, `getfacl /dev/uinput` tiene que mostrar tu usuario con `rw-`. Si no, cerrá sesión y volvé a entrar.

### 3. Correr

```bash
./gradlew :server:run --args="--port 7654"
```

El servidor crea un gamepad virtual llamado `wifipad` y espera al celular. Se corta con Ctrl+C, que también borra el dispositivo. Si dejan de llegar paquetes durante 250 ms, suelta todos los botones y centra los sticks.

Si usás `ufw`: `sudo ufw allow 7654/udp`.

Para tener el servidor sin Gradle: `./gradlew :server:installDist` deja el binario en `server/build/install/server/bin/server`.

### 4. Probar sin celular

Con el servidor corriendo, en otra terminal:

```bash
./gradlew :server:runFakeClient                                      # a 127.0.0.1:7654
./gradlew :server:runFakeClient --args="--host 192.168.0.10 --port 7654"
```

Manda un patrón a 60 Hz: los sticks giran, los gatillos suben y bajan, y los botones y el D-pad se apretan de a uno. Para verlo:

```bash
evtest        # elegí "wifipad" en la lista: muestra los eventos crudos
jstest-gtk    # ejes y botones en una ventana
```

Para ver qué servidores hay en la red local, con su nombre y si están libres:

```bash
./gradlew :server:runFakeClient --args="--discover"
```

Una misma PC puede aparecer varias veces, una por cada red que comparte con la que pregunta.

## App Android

Necesita Android 8.0 o más nuevo. Para instalarla, abrí el proyecto en Android Studio y corré el módulo `app`, o, con el celular conectado por USB o depuración inalámbrica:

```bash
./gradlew :app:installDebug
```

### 1. Conectarse

Con el servidor corriendo y el celular en la misma red que la PC:

1. Abrí la app. En Android 17 o más nuevo, la primera vez tocá **Buscar**: la app pide permiso para encontrar y conectarse a **dispositivos cercanos**, que hace falta para usar la red local. Si lo negaste, habilitalo en los ajustes de la app.
2. Tocá tu PC en la lista. Si comparte más de una red con el celular aparece repetida, y cualquiera sirve. Si dice **En uso**, hay otro celular conectado.
3. Se abre el control en pantalla completa y horizontal. Si la PC no responde o la está usando otro celular, aparece un aviso en el medio de la pantalla.

La pantalla no se apaga mientras el control está abierto. Si salís de la app o la mandás a segundo plano, suelta todo y deja de mandar.

### 2. Controles

La distribución original es la de un control de Xbox, y [se puede cambiar](#3-acomodar-los-controles). Se pueden usar varios dedos a la vez.

| Control | Dónde está | Cómo se usa |
|---|---|---|
| Stick izquierdo | Arriba a la izquierda | Arrastrá el dedo. **Doble toque** rápido y dejá el dedo apoyado para apretar L3. |
| Stick derecho | Abajo a la derecha | Igual que el izquierdo; el doble toque aprieta R3. |
| D-pad | Abajo a la izquierda | Sigue al dedo: deslizalo para cambiar de dirección o ir a una diagonal sin levantarlo. |
| A, B, X, Y | Arriba a la derecha | Quedan apretados hasta que levantás el dedo, aunque se salga del botón. |
| LB/RB y LT/RT | Esquinas de arriba | Los gatillos van a fondo o sueltos: la pantalla no mide presión. |
| Back (⧉), Guide (⌂) y Start (≡) | Arriba en el centro | Más chicos, para no tocarlos sin querer. |

Al apretar un control, el celular vibra un instante si tenés activada la respuesta táctil en los ajustes del sistema.

### 3. Acomodar los controles

Con el control abierto, tocá el lápiz que está arriba en el centro. Mientras editás, la PC recibe el control en reposo.

- **Mover**: arrastrá un control. Si no entra donde está el dedo, se queda en el último lugar donde entraba.
- **Cambiar el tamaño**: tocá un control y usá **−** y **+**, de 70 % a 200 % del original. Si **+** se apaga antes de llegar al máximo, falta lugar: alejá el control de los demás o achicá otro.
- **Listo** guarda los cambios en el celular. **Cancelar** o el gesto de volver los descartan.
- **Restablecer** vuelve al layout original, y también se confirma con **Listo**.

A, B, X e Y se mueven y se agrandan juntos. El centro de la pantalla queda libre para los avisos.

### 4. Mover el celular

En la pantalla de conexión, **Mover el celular** define qué pasa al moverlo mientras jugás:

- **No hace nada**: así viene.
- **Inclinarlo para doblar**: el celular es un volante, para los juegos de autos. Inclinarlo hacia un costado mueve el stick izquierdo hacia ese lado, lo tengas derecho o recostado. Si apoyás un dedo en ese stick, manda el dedo.
- **Girarlo para apuntar**: girarlo hacia los costados, hacia arriba o hacia abajo mueve el stick derecho, que en la mayoría de los juegos es la cámara. Se suma a lo que hace el dedo en ese stick, y con el celular quieto no mueve nada. Necesita giroscopio: si el celular no tiene, la opción aparece deshabilitada.

Cada una tiene su **sensibilidad**, de 50 % a 300 %. Con 100 %, dobla a fondo a los 45°, y el stick derecho llega al tope cuando girás a 120° por segundo. Con más, alcanza con un movimiento más chico o más lento. Al doblar, cuanto más recostado tengas el celular, más hay que girarlo: si no llegás a fondo, subí la sensibilidad.

### 5. Si la PC no aparece

1. Fijate que el servidor esté corriendo y, si usás `ufw`, que el puerto esté abierto.
2. Escribí la IP de la PC (`hostname -I`) y tocá **Conectar**: algunas redes filtran la búsqueda, pero no el resto. El puerto es el del servidor, 7654 si no lo cambiaste, y también el que usa la búsqueda.
3. Si tampoco anda, es probable que la red aísle a los dispositivos entre sí, como suelen hacer las de invitados y las públicas (bares, facultades, oficinas): los dos tienen internet, pero no se ven. Para comprobarlo, hacé ping desde la PC a la IP del celular, que está en sus ajustes, dentro de Acerca del teléfono. Si no responde, usá otra red:
   - **Hotspot del celular**: conectá la PC a la zona Wi-Fi del celular.
   - **Anclaje USB**: con el celular conectado por cable, activá el anclaje USB en sus ajustes de red (en Samsung: Conexiones → Zona Wi-Fi y Anclaje).

   En los dos casos la PC navega con los datos del celular, y su IP cambia.

En el emulador de Android, la IP de la PC es `10.0.2.2`.

## Protocolo

Ver [`docs/protocol.md`](docs/protocol.md).

## Licencia

MIT
