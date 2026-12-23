# CLAUDE.md

Guía para Claude Code en este repo. Leela completa antes de proponer cambios.

## Qué es

**wifipad**: usar un celular Android como gamepad de la PC por Wi-Fi. Todo en **Kotlin**, en un solo build de Gradle:

- `:protocol`: módulo Kotlin/JVM puro con el estado del control y el encode/decode de paquetes. Lo usan los otros dos módulos.
- `:app`: app Android cliente. Dibuja botones, sticks y gatillos, y manda el estado por UDP.
- `:server`: app Kotlin/JVM para **Linux**. Recibe los paquetes y crea un gamepad virtual con `uinput` (vía **libevdev + JNA**) que los juegos ven como un control real.
- `docs/protocol.md`: especificación del protocolo. Es la fuente de verdad.

Fuera de alcance por ahora (no agregar sin que lo pida): Bluetooth/HID, soporte para Windows, iOS, Kotlin Multiplatform.

## Cómo trabajamos

- Claude Code escribe el código. Enzo revisa y hace ajustes chicos a mano.
- **Antes de editar un archivo, releelo**: puede tener cambios manuales de Enzo. Respetalos; si te parece que alguno está mal, decilo en vez de pisarlo.
- Antes de cambios grandes (un módulo nuevo o más de ~3 archivos), mostrá un plan corto y esperá el OK.
- Trabajá en pasos chicos y revisables. Después de cada paso, corré los tests y el build del módulo afectado.
- Al terminar, resumí qué cambió y explicá brevemente cualquier decisión no obvia (sobre todo en el interop nativo y el multitouch), para que la revisión sea fácil.
- No hagas `git commit` ni `git push`, ni abras PRs, sin que te lo pida. Cuando te lo pida, usá Conventional Commits.
- No agregues dependencias sin preguntar. Las aprobadas: JNA (`:server`), kotlinx-coroutines (`:app`), kotlin-test/JUnit y, en el build, el plugin `foojay-resolver-convention` (baja los JDK de las toolchains).

## Git y GitHub

- Repo: `github.com/EGCGAP04/wifipad` (público, MIT). Usar `gh` para todo lo de GitHub. Si `gh` tiene más de una cuenta logueada, la activa tiene que ser `EGCGAP04` (`gh auth switch`).
- `main` está protegida con un ruleset: **no se puede pushear directo**, ni hacer force-push, ni borrarla. Todo entra por PR (sin aprobaciones requeridas).
- **Commits firmados en todas las ramas** (ruleset `signed-commits`): GitHub rechaza el push si hay un commit sin firmar. La firma ya está configurada en el `~/.gitconfig` de Enzo (SSH, `commit.gpgsign true`). Nunca usar `--no-gpg-sign`; si un commit sale sin firmar, rehacerlo firmado antes de pushear.
- **CI** (`.github/workflows/ci.yml`): el job `Build and test` corre `./gradlew build` en cada PR y en `main`, y es check obligatorio del ruleset de `main`. Si se cambia el `name:` del job, actualizar el ruleset. Los módulos nuevos entran solos al CI por estar en `build`.
- **CodeQL** (`.github/workflows/codeql.yml`): configuración avanzada, porque el default setup no soporta Kotlin (usa `build-mode: none`). Analiza `java-kotlin` compilando con Gradle y `actions`. El default setup tiene que quedar desactivado, porque si no, GitHub rechaza los resultados del workflow.
- Las actions de los workflows van fijadas por SHA completo con la versión en un comentario (`@<sha> # v7.0.1`). Dependabot las actualiza.
- Dependabot abre PRs de actualización (`build(deps): ...`, `ci(deps): ...`, con label `dependencies`). Los revisa y mergea Enzo; no tocarlos salvo que lo pida. Que Dependabot actualice versiones no cuenta como "agregar dependencias".
- Flujo: rama desde `main` actualizada → commits → `git push -u origin <rama>` → `gh pr create` → squash merge. La rama remota se borra sola al mergear; después, `git switch main && git pull` y borrar la rama local.
- Nombre de rama: `<tipo>/<descripcion-corta>` en inglés, por ejemplo `feat/protocol-encoder` o `fix/server-timeout`.
- Solo se permite **squash merge**: el **título del PR** pasa a ser el mensaje del commit en `main`, así que tiene que seguir Conventional Commits. Tipos: `feat`, `fix`, `docs`, `test`, `refactor`, `build`, `ci`, `chore`. Scopes: `protocol`, `server`, `app`, `docs`. Por ejemplo, `feat(protocol): add packet encoder and decoder`.
- El cuerpo del PR queda como cuerpo del commit: qué cambió, por qué y cómo se verificó (tests y build corridos).
- Labels por módulo: `protocol`, `server`, `app` y `documentation`. Ponerlas al crear el PR (`gh pr create --label ...`).
- Un PR por paso revisable. Los commits dentro de la rama pueden ser chicos; lo que importa es el título del PR.
- **Merge**: Claude mergea solo si Enzo lo pide explícitamente para ese PR (por ejemplo, "mergeá el #9"; puede ser desde el celular). Antes, revisar que el PR esté `MERGEABLE` y que pasen los checks del CI. Usar `gh pr merge <N> --squash --match-head-commit <SHA completo>`, para no mergear commits que nadie revisó. Después, actualizar `main` local y borrar la rama.
- Milestones: una por hito del roadmap (`M0: Setup inicial` … `M8: Windows`). Cada issue y PR va en la milestone del hito al que aporta. Las milestones las cierra Enzo.
- Proyecto: [wifipad](https://github.com/users/EGCGAP04/projects/5) (número 5, dueño `EGCGAP04`). Cada issue y PR va al proyecto. Al empezar algo, pasarlo a `In Progress`; al cerrar un issue o mergear un PR pasa a `Done` solo.
- Todos los issues y PRs se **asignan a Enzo** (`EGCGAP04`). Al crear, asignar también label, milestone y proyecto (lo mismo con `gh issue create`, y con `gh pr edit`/`gh issue edit` para cambiarlos después):
  ```bash
  gh pr create --assignee @me --label protocol --milestone "M1: Protocolo" --project wifipad
  ```
- Lo que se agrega al proyecto pasa a `Todo` solo, aunque tarda unos segundos. Para cambiar el estado:
  ```bash
  gh project item-edit 5 --owner EGCGAP04 --url <url del issue o PR> --field Status --value "In Progress"
  ```
- Un PR que resuelve un issue lleva `Closes #N` en el cuerpo. Las tareas que salen de un issue grande se crean como sub-issues de ese issue (`gh api repos/EGCGAP04/wifipad/issues/<padre>/sub_issues -F sub_issue_id=<id del hijo>`, donde el id es el `.id` del issue, no el número).

## Protocolo

@docs/protocol.md

Reglas:
- Cualquier cambio al formato del paquete se hace **primero** en `docs/protocol.md`, después en `:protocol`, y sube `version`.
- Todo el encode/decode vive en `:protocol`. `:app` y `:server` nunca arman ni leen bytes por su cuenta.
- Los vectores de prueba de `docs/protocol.md` son tests obligatorios de `:protocol`.
- El cliente manda el **estado completo** a frecuencia fija, nunca eventos sueltos.

## Entorno

- PC: Linux Mint (base Ubuntu, `apt`). JDK 25 (el de Android Studio sirve, si está actualizado).
- Android: Android Studio, Gradle con Kotlin DSL y version catalog (`gradle/libs.versions.toml`), `minSdk 26`.
- Las versiones de dependencias y plugins van **siempre** en el version catalog. Única excepción: los plugins del bloque `plugins {}` de `settings.gradle.kts` (foojay), porque ahí el catálogo todavía no está disponible.
- Las toolchains (17 en `:protocol` y `:app`, 25 en `:server`) las resuelve Gradle con foojay: alcanza con tener un JDK 25 para correr Gradle.

## Comandos

```bash
./gradlew :protocol:test                    # tests del protocolo
./gradlew :server:test
./gradlew :server:run --args="--port 7654"  # correr el servidor
./gradlew :server:runFakeClient             # cliente de prueba sin celular (manda un patrón animado)
./gradlew :server:runFakeClient --args="--discover"  # lista los servidores de la red local
./gradlew :server:installDist               # binario en server/build/install/server/bin/
./gradlew :app:assembleDebug
./gradlew :app:installDebug                 # celular por USB o depuración inalámbrica
./gradlew :app:testDebugUnitTest
./gradlew :app:lint
```

Verificar el gamepad virtual en la PC: `evtest` (eventos crudos) y `jstest-gtk` (ejes y botones).

## Arquitectura

Los detalles de cada clase están en sus comentarios. Acá van el reparto y las decisiones que no se ven leyendo un solo archivo.

### `:protocol`
- `GamepadState`: el estado completo, inmutable y todo en `Int`. Valida los rangos al construirse (tira `IllegalArgumentException`): quien lo construye tiene que limitar los valores antes.
- `Protocol` y `Discovery`: encode y decode del paquete del control y de los mensajes de descubrimiento. Los `decode` devuelven `null` si el mensaje es inválido, y aceptan `length` para leer el buffer de recepción sin copiarlo. El nombre de la PC ya sale sin caracteres peligrosos de `decodeReply`; comparar el `nonce` le toca a quien preguntó.
- Sin dependencias, sin I/O, sin APIs que no existan en Android API 26. Compila con `jvmToolchain(17)`.

### `:server`
- `Main.kt`: CLI y loop UDP (`serve`), que también contesta el descubrimiento. Solo el hilo principal toca el `VirtualGamepad`: en Ctrl+C, el shutdown hook cierra el socket y espera a que el loop salga y destruya el dispositivo. `serve` recibe una función para actualizar el gamepad, así se testea con sockets locales y sin `/dev/uinput`.
- `ClientSession`: las reglas del servidor de `docs/protocol.md`. Recibe el tiempo como parámetro, así se testea sin reloj ni socket.
- `VirtualGamepad`: crea el dispositivo, emite lo que cambió y lo destruye al cerrar. `GamepadEvents.kt` tiene el mapeo a evdev y calcula los cambios; es puro, y es lo que se testea, porque el CI no tiene `/dev/uinput`.
- `Evdev.kt` e `InputCodes.kt`: bindings JNA mínimas (solo las funciones que se usan) y las constantes con los nombres de C. Se carga `"evdev"` y, si falla, `libevdev.so.2`, para no exigir el paquete `-dev`.
- `FakeClient.kt` y `Discover.kt`: el cliente de prueba, `runFakeClient`. El patrón es una función pura del tiempo, con tests.
- Reutilizar buffers en el loop. No hace falta optimizar más.

### `:app`
- Sin AndroidX: `Activity` y vistas del framework, más `kotlinx-coroutines`. Kotlin lo compila el soporte integrado de AGP 9 (no hay plugin `kotlin-android`), por eso los tests usan `kotlin-test-junit` explícito. No hay `Dispatchers.Main` (sería otra dependencia): para tocar las vistas desde una corrutina, `runOnUiThread`.
- La lógica va en clases puras con tests de JVM, y las `Activity` y `View` solo conectan y dibujan.
- `ConnectActivity`: las PCs encontradas y, como alternativa, la IP y el puerto a mano. Busca mientras está visible, en el puerto del formulario. `ConnectionSettings` valida (solo IPv4, sin DNS en el hilo principal) y `ConnectionStore` guarda la última PC. `ACCESS_LOCAL_NETWORK` (ver gotchas) se pide al tocar **Buscar** o **Conectar**, no al abrir la app.
- `MotionForm`: la parte de la pantalla de conexión que elige qué hace mover el celular y con qué sensibilidad. `MotionSettings.kt` tiene los modos (`MotionMode`, con el sensor que usa cada uno) y cómo se guardan (`MotionStore`). Un modo sin su sensor aparece deshabilitado.
- `ServerSearch`: el lado cliente del descubrimiento. Pregunta una vez por segundo y publica en un `StateFlow` quién contesta. `ServerList` es la parte pura: una fila por dirección, que se va a los 3,5 s sin respuesta. No hacer `connect()` del socket: la respuesta puede venir de otra IP de la PC.
- `GamepadActivity`: el control, en landscape, pantalla completa y siempre encendida. Corre el `UdpSender` entre `onResume` y `onPause`, y muestra un aviso si la PC no responde o está ocupada. También abre y cierra el editor de controles; mientras tanto se sigue mandando un estado neutro, así la PC no se desconecta. Al girar no se recrea (`configChanges`): si se salía justo en ese momento, la pantalla de conexión podía quedar unos segundos sin responder.
- `UdpSender`: cada ~16 ms manda el último estado del `StateFlow`, sin encolar, y al cancelarse manda uno neutro. Cada `run()` usa un socket nuevo y empieza `seq` en 0: el servidor lo ve como un cliente nuevo. En paralelo corre un `ServerSearch` **en el mismo socket**, porque el servidor distingue a los clientes por dirección y puerto. Los errores de envío se ignoran: el próximo paquete reintenta.
- `MotionReader`: lee el sensor del modo elegido entre `onResume` y `onPause`, y le pasa el resultado a `GamepadView`. Las cuentas están en clases puras:
  - `Steering` (acelerómetro → X del stick izquierdo): mide el ángulo de la pantalla con el horizonte, así que no hay que calibrar. No usa `TYPE_GRAVITY`, porque en muchos celulares depende del giroscopio.
  - `GyroAim` (giroscopio → stick derecho): la velocidad de giro es cuánto se mueve el stick, no la posición, así que el error no se acumula. Arranca en el 20 % del recorrido, para saltear la zona muerta de los juegos.
  - `TouchTracker` lo junta con los dedos: al doblar gana el dedo; al apuntar se suman, sin salir del círculo.
- `GamepadLayout`: dónde va cada control, según la pantalla y lo que cambió el usuario. `LayoutSettings.kt` tiene las piezas que se pueden mover (`Piece`, con su lugar original), dónde quedó cada una (`Placement`) y cómo se guardan (`LayoutStore`).
  - Las posiciones son fracciones de la pantalla y los tamaños, porcentajes del original: un layout sirve en otra resolución. En una pantalla de otra forma puede quedar algún control superpuesto.
  - Los dibujos no se pueden tocar, pero las zonas de toque, 30 % más grandes, sí se pueden cruzar: gana el control más cercano en relación con su tamaño. Si no, casi no habría lugar para agrandar nada.
  - Hay dos zonas sin controles: el centro, para el aviso y el editor, y el hueco sobre Guide, para el botón de editar. `GamepadScreen` pone ahí esas vistas.
- `LayoutEditor`: mueve y agranda las piezas, y rechaza lo que no entra. Recibe los toques en lugar de `TouchTracker` mientras se edita; los dos implementan `TouchHandler`.
- `GamepadView`: dibuja en `Canvas` y pasa los toques a `TouchTracker` o a `LayoutEditor`. Multitouch por **pointer ID**: cada dedo "captura" el control donde empezó el toque hasta que lo levanta.
  - Los botones quedan apretados aunque el dedo se salga; el D-pad, en cambio, sigue al dedo y nunca manda dos direcciones opuestas.
  - L3/R3: doble toque en el stick. Los 300 ms se cuentan desde el **primer toque**, no desde que se levantó, así volver a agarrar el stick después de moverlo no cuenta.
  - Los gatillos son digitales (0 o 255): la pantalla no mide presión.
  - Vibra con `performHapticFeedback` al apretar algo nuevo (`hasNewPress`), no al soltar ni al mover un stick. No necesita permiso y respeta los ajustes del sistema.

## Convenciones

- Código, identificadores y commits en inglés. Documentación en español.
- Paquete base: `io.github.egcgap04.wifipad`, con un subpaquete por módulo (`.protocol`, `.server`, `.app`). El `applicationId` de Android es `io.github.egcgap04.wifipad.app`.
- Estilo oficial de Kotlin. Nada de `!!` salvo que esté justificado en un comentario.
- Cambios enfocados; no mezclar `:app` y `:server` en el mismo PR salvo cambios de protocolo.

## Gotchas conocidos

- **Permisos de `/dev/uinput`**: por defecto es solo root. Instalar `server/udev/70-wifipad-uinput.rules` (ver README). No usar `sudo` como solución. El número del archivo tiene que ser menor a 73: si no, la etiqueta `uaccess` llega tarde y el permiso no se aplica.
- **Structs nativos**: con libevdev no hace falta mapear `input_event` ni `uinput_setup`. Lo único que se pasa por JNA es `input_absinfo` (6 × `int`) para los ejes.
- **Eje Y**: arriba es **negativo** (convención de Linux). Coincide con las coordenadas de pantalla de Android, así que no hay que invertir nada.
- **`seq` da la vuelta** a los 2³²: usar `Protocol.isNewer`, nunca `>`. En Kotlin, `seq` es `UInt`.
- **`ByteBuffer` en `:protocol`**: usar solo los accesos absolutos (`getInt(index)`, `put(index, b)`). Los métodos de `Buffer` (`position`, `flip`, `limit`...) compilados con JDK 9+ apuntan a sobrecargas que las versiones viejas de Android pueden no tener.
- **Timeout**: 250 ms sin paquetes válidos → soltar todo y centrar ejes. Nunca dejar un botón trabado.
- **Emulador de Android**: la PC host es `10.0.2.2`, no `127.0.0.1`. La búsqueda también la encuentra.
- **Sensores en el emulador**: se simulan con `adb emu sensor set acceleration x:y:z` y `adb emu sensor set gyroscope x:y:z`, en los ejes del celular.
- **Ejes de los sensores**: son los del celular en vertical y no giran con la pantalla; los convierte `ScreenAxes`. La rotación se lee en cada muestra, porque pasar de un lado largo al otro no le avisa a la `Activity`.
- **Red local en Android 17**: con `targetSdk 37`, mandar paquetes a la LAN requiere el permiso `ACCESS_LOCAL_NETWORK`, que se pide en tiempo de ejecución (el sistema lo muestra como "dispositivos cercanos"). Sin él, `send` falla con `EPERM` y no llega nada, también en el emulador.
- **Gesto de volver**: con `targetSdk` 36 o más, Android 16 ya no llama a `onBackPressed`. Sin AndroidX hacen falta los dos caminos: `OnBackInvokedCallback` desde Android 13 y `onBackPressed` antes.
- **Firewall**: si `ufw` está activo, `sudo ufw allow 7654/udp`.
- **Reconocimiento en juegos**: el servidor imita un control de Xbox 360 (IDs y códigos de `xpad`) para que SDL/Steam lo mapeen solo.

## Roadmap

- [x] M0: proyecto Android Studio, repo, protocolo y documentación.
- [x] M1: módulo `:protocol` con tests (incluye el vector de prueba). CI con GitHub Actions como check obligatorio de `main` y CodeQL para Kotlin y Actions.
- [x] M2: `:server` funcionando con `runFakeClient`. Verificado con `evtest` y `jstest-gtk`.
- [x] M3: `:app` MVP: campo IP/puerto, stick izquierdo, A/B/X/Y y Start, envío a 60 Hz.
- [x] M4: layout completo (dos sticks, gatillos, D-pad, bumpers), vibración, pantalla siempre encendida.
- [x] M5: descubrimiento automático de la PC en la red local, y aviso en el control si no responde.
- [x] M6: layouts configurables: mover y agrandar los controles desde la pantalla del gamepad.
- [x] M7: sensores de movimiento: inclinar el celular para doblar y girarlo para apuntar, con una sensibilidad para cada uno.
- [ ] M8: evaluar soporte para Windows (ViGEmClient vía JNA).

Al terminar un hito, marcarlo acá (en el último PR del hito) y actualizar el README si cambió cómo se usa. Enzo cierra la milestone en GitHub.
