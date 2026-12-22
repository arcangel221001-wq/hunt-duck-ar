# Protocolo Dopler v1

Protocolo binario entre la app de la tableta (cliente) y el servidor de la PC.
Todo es **little-endian**. Las cadenas (`str`) son `u16 longitud` + bytes UTF-8 (máx. 1024 bytes).

Las coordenadas viajan **normalizadas** a `0..65535` dentro del área activa de la
tableta; la PC las convierte a píxeles del monitor elegido. Así la tableta no
necesita conocer la resolución de la PC para dibujar y no se pierde precisión
(65 536 niveles por eje ≈ 1/25 de píxel en un monitor 4K).

## Puertos

| Puerto      | Uso                                                                 |
|-------------|---------------------------------------------------------------------|
| TCP 47800   | Sesión: control, emparejamiento y copia confiable de la entrada     |
| UDP 47800   | Ruta rápida de lápiz y táctil (solo red; por USB/adb va todo por TCP) |
| UDP 47801   | Descubrimiento automático de PCs en la red                          |

El puerto UDP de la ruta rápida que vale es el que anuncia WELCOME: normalmente el
mismo número que el TCP, pero si ese está ocupado la PC usa otro libre.

### Cable USB

Por cable, la PC le pide al servidor de adb (`127.0.0.1:5037`, con su protocolo de
pedidos `%04x` + texto) la lista de dispositivos con `host:track-devices-l`, que avisa en
el momento en que se conecta uno. A cada tableta lista le pone
`reverse:forward:tcp:47800;tcp:47800` (lo mismo que `adb reverse`), así la app llega a la
PC conectándose a `127.0.0.1:47800` en la propia tableta. Si no hay otra sesión, la PC
abre la app con `am start -n com.dopler.tableta/.ui.MainActivity -f 0x34000000
--ez com.dopler.tableta.USB true`, y la app se conecta sola a `127.0.0.1`.

Mientras usa Wi-Fi, si se conecta el cable y la misma PC (mismo id de servidor en
SERVER_HELLO) responde en `127.0.0.1`, la app cierra la sesión por Wi-Fi y abre una por
el cable.

## Mensajes TCP

Cada mensaje: `u32 longitud` (de tipo + carga) · `u8 tipo` · carga.

### Saludo y autenticación

1. La tableta abre la conexión; la PC envía de inmediato **SERVER_HELLO (0x80)**:
   `[4]"DPLR"` · `u16 versión` · `[16] id del servidor` · `str nombre` · `u8 SO` ·
   `str versión de la app` · `[32] nonce`.
   SO: 1 = Windows, 2 = Linux, 3 = macOS, 0 = otro.
2. La tableta responde **HELLO (0x01)**:
   `[4]"DPLR"` · `u16 versión` · `[16] id del dispositivo` · `str nombre` ·
   `u16 ancho px` · `u16 alto px` · `f32 ancho mm` · `f32 alto mm` · `f32 Hz de pantalla` ·
   `u32 capacidades` (bit0 lápiz detectado, bit1 UDP disponible) · `u8 tipo de auth` ·
   `[32] HMAC` (solo si tipo de auth = 1).
   HMAC = HMAC-SHA256(token, `"DPLR-AUTH"` ‖ nonce ‖ id del dispositivo).
3. La PC acepta sin PIN las conexiones locales (`127.0.0.1`, es decir USB con `adb reverse`)
   y las de tabletas ya emparejadas con HMAC válido. Si no, envía **PAIR_NEEDED (0x82)**
   `u8 intentos` y muestra un PIN de 6 dígitos en su consola.
4. La tableta envía **PAIR (0x03)** `str pin`. Respuesta: **PAIRED (0x83)** `[32] token`
   o **PAIR_FAIL (0x84)** `u8 intentos` · `str mensaje`. Con 0 intentos la PC cierra.
5. Al aceptar, la PC envía **WELCOME (0x85)**:
   `[8] token UDP` · `u16 puerto UDP` (0 = sin UDP) · `u8 banderas` ·
   `u8 monitor elegido` (255 = todo el escritorio) · `u8 n` · `n × monitor`.
   Banderas: bit0 conexión local (USB), bit1 presión nativa disponible, bit2 táctil disponible,
   bit3 la PC puede enviar su pantalla.
   Monitor: `i32 x` · `i32 y` · `i32 ancho` · `i32 alto` · `u8 banderas` (bit0 principal) · `str nombre`.

### Tableta → PC

| Tipo | Nombre | Carga |
|------|--------|-------|
| 0x10 | PEN    | lote de lápiz (abajo) |
| 0x11 | TOUCH  | cuadro táctil (abajo) |
| 0x12 | KEYS   | `u8 acción` (0 pulsar, 1 mantener, 2 soltar, 3 soltar todo) · `str combinación` (p. ej. `mod+shift+z`) |
| 0x13 | MOUSE  | `u8 tipo` · `u8 botón` · `u8 estado` · `u8 0` · `f32 a` · `f32 b` (tipos: 1 mover a=dx b=dy en px; 2 botón; 3 rueda a=vertical b=horizontal en muescas, positivo = arriba/derecha) |
| 0x14 | CONFIG | `u8 monitor` (255 = todos) · `u8 0` · `u16 x0` · `u16 y0` · `u16 x1` · `u16 y1` (subárea normalizada) |
| 0x15 | SCREEN_START | `u16 ancho máx` · `u16 alto máx` · `u8 fps máx` (0 = los del monitor) · `u8 calidad JPEG` (1..100, 0 = la de la PC) · `u8 banderas` · `u8 0` |
| 0x16 | SCREEN_STOP  | — |
| 0x17 | SCREEN_ACK   | `u32 cuadro` (ya se mostró en la tableta) |
| 0x20 | PING   | `u32 secuencia` · `u32 último RTT en µs` |
| 0x30 | BYE    | — |

### PC → tableta

| Tipo | Nombre  | Carga |
|------|---------|-------|
| 0x86 | SCREENS | `u8 monitor elegido` · `u8 n` · `n × monitor` |
| 0x87 | UDP_OK  | — (llegó el primer datagrama UDP válido de la sesión) |
| 0x88 | SCREEN_FORMAT | `u32 flujo` · `u16 ancho` · `u16 alto` · `u16 mosaico` · `u8 escala` · `u8 método` · `i32 x` · `i32 y` · `i32 ancho` · `i32 alto` (zona del escritorio) |
| 0x89 | SCREEN_TILE   | `u32 flujo` · `u32 cuadro` · `u16 x` · `u16 y` · `u16 ancho` · `u16 alto` · `u8 tipo` · datos |
| 0x8A | SCREEN_FRAME  | `u32 flujo` · `u32 cuadro` · `u16 mosaicos` · `i32 cursor x` · `i32 cursor y` · `u8 banderas` (bit0 cursor visible) · `u8 0` |
| 0x8B | SCREEN_STATUS | `u8 código` (0 bien, 1 no disponible en este sistema, 2 en pausa, 3 error) · `str mensaje` |
| 0xA0 | PONG    | `u32 secuencia` |
| 0xA2 | NOTICE  | `str mensaje` |
| 0xFF | ERROR   | `u16 código` (1 versión, 2 ocupado, 3 emparejamiento, 4 autenticación, 5 interno) · `str mensaje` |

## Lote de lápiz

`u32 índice del primero` · `u8 n` (1..64) · `n × muestra` de 14 bytes:

| Campo | Tipo | Notas |
|-------|------|-------|
| tiempo | u32 | µs del reloj de la tableta (da la vuelta cada ~71 min) |
| x, y | u16, u16 | 0..65535 en el área activa |
| presión | u16 | 0..65535, ya con la curva de presión aplicada |
| inclinación X, Y | i8, i8 | grados, −90..90 (positivo = la parte de arriba del lápiz hacia la derecha / hacia el usuario) |
| banderas | u8 | 0x01 en rango (hover), 0x02 contacto, 0x04 botón lateral, 0x08 botón 2, 0x10 borrador, 0x20 trazo cancelado |
| distancia | u8 | altura del hover (0..254), 255 = desconocida |

Los índices son consecutivos dentro del lote y crecen durante toda la sesión.
La PC procesa solo muestras con índice mayor que el último procesado, así que la
misma muestra puede llegar por UDP y por TCP sin duplicarse. **Cada muestra lleva
el estado completo**, por lo que perder una nunca deja el lápiz "pegado".

## Cuadro táctil

`u32 índice` · `u32 tiempo µs` · `u8 n` (0..10) · `n × contacto` de 8 bytes:
`u8 id` · `u8 banderas` (0x01 cancelado) · `u16 x` · `u16 y` · `u8 tamaño` (cuartos de mm) · `u8 0`.

El cuadro lista **todos** los contactos activos; un contacto que deja de aparecer
se levantó. Solo se envían los toques que la tableta decidió reenviar (no los
toques rechazados como palma ni los toques de gestos).

## UDP de entrada (puerto 47800)

`u8 0xD7` · `u8 tipo` (1 lápiz, 2 táctil, 3 sonda sin carga) · `[8] token UDP` · carga (lote o cuadro).
La tableta manda sondas hasta recibir **UDP_OK** por TCP; mientras tanto envía
todo por TCP, así funciona aunque un firewall bloquee UDP.
La PC solo acepta datagramas del mismo IP que la sesión TCP y con el token correcto.
Cada datagrama de lápiz repite las últimas muestras (hasta 8) para recuperar
paquetes perdidos sin retransmisión. Las transiciones (bajar/levantar el lápiz,
entrar/salir de rango, cambios en los dedos) se copian además por TCP.

## Descubrimiento (UDP 47801)

- Consulta (difusión desde la tableta): `"DPLD"` · `u8 1` · `u8 1`.
- Respuesta (unicast de la PC): `"DPLD"` · `u8 1` · `u8 2` · `u16 puerto TCP` · `u8 SO` ·
  `[16] id del servidor` · `str nombre` · `str versión`.

## Pantalla duplicada

La tableta pide la pantalla con **SCREEN_START** indicando el tamaño en píxeles con el
que la va a mostrar (su área activa); repetirlo cambia la calidad o el tamaño y hace
que la PC reenvíe la imagen completa. La PC muestra la misma zona del escritorio que
cubre el lápiz (el monitor elegido y la subárea de CONFIG), así que el lápiz cae
exactamente sobre lo que se ve.

- **SCREEN_FORMAT** empieza un flujo: tamaño de la imagen (`ancho`×`alto`), lado de la
  cuadrícula de mosaicos y `escala` (la imagen es la zona del escritorio dividida entre
  ese número; la PC la reduce si es mucho más grande que la tableta). Todo lo que llegue
  con otro número de flujo se descarta. Método: 0 simulado, 1 Desktop Duplication, 2 GDI.
- **SCREEN_TILE** trae un rectángulo de la imagen. Tipo 1: un JPEG del tamaño del
  rectángulo. Tipo 2: `u32` color `0xAARRGGBB` para todo el rectángulo. Los rectángulos
  nunca cruzan la cuadrícula y se pintan sobre lo que ya había.
- **SCREEN_FRAME** cierra el cuadro: ya llegaron sus `mosaicos` y la tableta lo muestra
  de una vez (sin mezclar cuadros). Un cuadro sin mosaicos solo mueve el cursor.
- La tableta responde **SCREEN_ACK** al mostrar cada cuadro. La PC deja como máximo 2
  cuadros sin acuse: si la red se atrasa, no hace cola sino que espera y manda el estado
  más nuevo, así el retraso nunca crece.
- Solo se envían los mosaicos que cambiaron. Los que dejan de cambiar se reenvían un
  momento después con más calidad, así la imagen queda nítida en cuanto se deja de mover.
- **SCREEN_STATUS** avisa cuando la pantalla no se puede enviar (por ejemplo, con la PC
  bloqueada) y con código 0 cuando vuelve.

## Tiempos

- La tableta reenvía el estado actual cada 100 ms mientras el lápiz está en rango
  o hay dedos activos (aunque no se mueva nada).
- La PC suelta el lápiz si pasan 500 ms sin datos de lápiz, y cancela los toques
  si pasan 500 ms sin cuadros táctiles.
- PING cada segundo; la PC cierra la sesión tras 6 s sin recibir nada.
- Al cerrarse la sesión la PC suelta todo: lápiz, dedos, teclas y botones.
