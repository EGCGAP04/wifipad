# Protocolo wifipad — versión 1

## Transporte

- UDP sobre la red local. Puerto por defecto del servidor: **7654**.
- El cliente manda el **estado completo** del control a **60 Hz** (cada ~16 ms), haya cambios o no.
- Un paquete perdido no importa: el siguiente trae el estado completo.
- Por el mismo puerto van los mensajes de [descubrimiento](#descubrimiento), con los que el cliente encuentra al servidor. Son opcionales: si el cliente ya sabe la IP, puede mandar el estado directamente.

## Formato del paquete

El paquete del control tiene 20 bytes, **little-endian**, sin padding (`ByteBuffer.order(ByteOrder.LITTLE_ENDIAN)`).

| Offset | Tamaño | Campo     | Tipo | Descripción                                     |
|-------:|-------:|-----------|------|-------------------------------------------------|
| 0      | 2      | `magic`   | —    | ASCII `"GP"` (`0x47 0x50`)                      |
| 2      | 1      | `version` | u8   | `1`                                             |
| 3      | 1      | `flags`   | u8   | Reservado, enviar `0`                           |
| 4      | 4      | `seq`     | u32  | Número de secuencia, +1 por paquete, da vuelta  |
| 8      | 2      | `buttons` | u16  | Máscara de bits (ver abajo)                     |
| 10     | 2      | `lx`      | i16  | Stick izquierdo X, −32768..32767 (derecha +)    |
| 12     | 2      | `ly`      | i16  | Stick izquierdo Y, −32768..32767 (**arriba −**) |
| 14     | 2      | `rx`      | i16  | Stick derecho X                                 |
| 16     | 2      | `ry`      | i16  | Stick derecho Y (**arriba −**)                  |
| 18     | 1      | `lt`      | u8   | Gatillo izquierdo, 0..255                       |
| 19     | 1      | `rt`      | u8   | Gatillo derecho, 0..255                         |

El cliente limita cada stick al círculo unitario. La zona muerta la maneja cada juego.

## Botones (`buttons`)

| Bit | Botón       | Bit | Botón        |
|----:|-------------|----:|--------------|
| 0   | A           | 8   | Guide / Home |
| 1   | B           | 9   | L3           |
| 2   | X           | 10  | R3           |
| 3   | Y           | 11  | D-pad arriba |
| 4   | LB          | 12  | D-pad abajo  |
| 5   | RB          | 13  | D-pad izq.   |
| 6   | Back/Select | 14  | D-pad der.   |
| 7   | Start       | 15  | Reservado    |

Si llegan dos direcciones opuestas del D-pad a la vez, el servidor las trata como neutro en ese eje.

## Reglas del servidor

Valen para el paquete del control. Las del descubrimiento están en [su sección](#descubrimiento).

1. Descartar en silencio paquetes con tamaño ≠ 20, `magic` incorrecto o `version` desconocida.
2. Aceptar un paquete solo si `seq` es más nuevo que el último aceptado, usando aritmética de números de serie:
   `((seq - last) mod 2^32)` tiene que estar en `1..2^31-1`.
3. Un solo cliente a la vez: el primer emisor válido queda "enganchado" hasta el timeout.
4. **Timeout**: 250 ms sin paquetes válidos → soltar todos los botones, centrar sticks, gatillos en 0 y liberar el cliente. Al reengancharse, aceptar cualquier `seq`.

## Descubrimiento

El cliente pregunta en la red qué servidores hay, y cada servidor le responde con su nombre y su estado. La pregunta y la respuesta tienen el mismo formato: 42 bytes, **little-endian**, sin padding entre campos.

| Offset | Tamaño | Campo        | Tipo  | Descripción                                                 |
|-------:|-------:|--------------|-------|-------------------------------------------------------------|
| 0      | 2      | `magic`      | —     | ASCII `"GD"` (`0x47 0x44`)                                  |
| 2      | 1      | `version`    | u8    | `1`, la misma versión que el paquete del control            |
| 3      | 1      | `type`       | u8    | `1` = pregunta, `2` = respuesta                             |
| 4      | 4      | `nonce`      | u32   | Número que elige el cliente; la respuesta lo copia          |
| 8      | 1      | `status`     | u8    | Estado del servidor (ver abajo). En la pregunta, enviar `0` |
| 9      | 1      | `nameLength` | u8    | Bytes usados de `name`, 0..32. En la pregunta, enviar `0`   |
| 10     | 32     | `name`       | UTF-8 | Nombre de la PC; los bytes que sobran van en `0`            |

La pregunta ocupa lo mismo que la respuesta a propósito: así el servidor nunca manda más de lo que recibe, y no sirve para amplificar tráfico contra otro equipo.

| `status` | Significado                                                        |
|---------:|--------------------------------------------------------------------|
| 0        | Libre: no hay ningún cliente enganchado                            |
| 1        | El cliente enganchado es quien pregunta (misma dirección y puerto) |
| 2        | Ocupado: hay otro cliente enganchado                               |

### Qué hace el servidor

1. Descartar en silencio mensajes con tamaño ≠ 42, `magic` incorrecto, `version` desconocida o `type` ≠ 1. Como nunca contesta una respuesta, dos servidores no pueden quedar respondiéndose entre sí.
2. Responder a la dirección y al puerto de donde vino la pregunta, desde el mismo puerto en el que escucha.
3. Responder siempre, también con un cliente enganchado. Una pregunta no engancha a nadie, no cuenta para el timeout y no cambia el último `seq`.
4. Si `name` no entra en 32 bytes, cortarlo sin partir un carácter.

### Qué hace el cliente

1. Preguntar al puerto del servidor, en la dirección de **broadcast de cada red activa**. No usar `255.255.255.255`: sale por la ruta por defecto, que puede no ser la de la red local. También se puede preguntar directo a una IP conocida.
2. Preguntar como mucho una vez por segundo a cada dirección.
3. Con el control abierto, preguntar desde el mismo puerto con el que manda el estado: es lo que le permite al servidor contestar `1` o `2`. Recién después de los 250 ms del timeout, porque hasta entonces el servidor puede tener enganchado al puerto que el mismo cliente usó antes.
4. Descartar en silencio mensajes con tamaño ≠ 42, `magic` incorrecto, `version` desconocida, `type` ≠ 2, `status` desconocido o `nameLength` > 32, y las respuestas con un `nonce` que no mandó.
5. La IP del servidor es la de origen de la respuesta. Un mismo servidor puede responder más de una vez.
6. `name` lo puede haber escrito cualquiera de la red: sacarle los caracteres de control, los de formato (por ejemplo, los que invierten el sentido del texto) y los saltos de línea antes de mostrarlo: categorías Unicode `Cc`, `Cf`, `Zl` y `Zp`. Puede quedar vacío.

## Mapeo a Linux (`uinput`)

El dispositivo virtual imita un control de Xbox 360 como lo expone el driver `xpad`, para que SDL y Steam lo reconozcan sin configuración:
`bustype = BUS_USB`, `vendor = 0x045e`, `product = 0x028e`, `version = 0x0110`.

| Protocolo      | Código evdev                          | Rango               |
|----------------|---------------------------------------|---------------------|
| A / B / X / Y  | `BTN_A` / `BTN_B` / `BTN_X` / `BTN_Y` | 0/1                 |
| LB / RB        | `BTN_TL` / `BTN_TR`                   | 0/1                 |
| Back / Start   | `BTN_SELECT` / `BTN_START`            | 0/1                 |
| Guide          | `BTN_MODE`                            | 0/1                 |
| L3 / R3        | `BTN_THUMBL` / `BTN_THUMBR`           | 0/1                 |
| `lx` / `ly`    | `ABS_X` / `ABS_Y`                     | −32768..32767       |
| `rx` / `ry`    | `ABS_RX` / `ABS_RY`                   | −32768..32767       |
| `lt` / `rt`    | `ABS_Z` / `ABS_RZ`                    | 0..255              |
| D-pad          | `ABS_HAT0X` / `ABS_HAT0Y`             | −1..1 (arriba = −1) |

## Vectores de prueba

`:protocol` tiene que codificar y decodificar exactamente esto.

Paquete del control:

- `seq = 1`, botones `A + Start` (`0x0081`)
- `lx = 32767`, `ly = -32768`, `rx = 0`, `ry = 1000`, `lt = 255`, `rt = 0`

```
47 50 01 00 01 00 00 00 81 00 FF 7F 00 80 00 00 E8 03 FF 00
```

Pregunta de descubrimiento, con `nonce = 0x01020304`:

```
47 44 01 01 04 03 02 01 00 00
00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00
00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00
```

Su respuesta, con `status = 2` y `name = "pc-ñandú"` (10 bytes):

```
47 44 01 02 04 03 02 01 02 0A
70 63 2D C3 B1 61 6E 64 C3 BA 00 00 00 00 00 00
00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00
```

## Historial

- **v1**: versión inicial.
- **v1**, diciembre de 2026: se suman los mensajes de descubrimiento. El paquete del control no cambia, así que la versión sigue en 1: un servidor anterior los descarta por el tamaño.
