# Dopler: tu tableta Android como tableta de dibujo

Dopler convierte una tableta Android (por ejemplo, una Galaxy Tab con S Pen) en una
tableta de dibujo para la PC, como una Wacom: dibujas en la tableta y el trazo aparece
en el programa de la PC, con presión e inclinación. La tableta no transmite la imagen
de la pantalla; solo manda el lápiz y los dedos, así el retraso es mínimo.

- **Lápiz con presión, inclinación y hover** (el cursor sigue al lápiz sin tocar),
  botón lateral del S Pen y punta de borrador.
- **Rechazo de palma:** mientras el lápiz está cerca (y un momento después), la mano
  no hace nada. También se ignoran los contactos grandes y los que Android marca como palma.
- **Gestos:** toque con **2 dedos = deshacer**, **3 dedos = rehacer** y **4 dedos =
  menú rápido**. Puedes cambiar lo que hace cada uno.
- **Menú rápido personalizable:** botones con herramientas y atajos (pincel, borrador,
  zoom, capas, guardar…). Incluye perfiles para Photoshop, Krita, Clip Studio Paint,
  MediBang y GIMP.
- **Tacto:** dos dedos mueven, giran y hacen zoom en el lienzo como en una pantalla
  táctil. También hay modos pantalla táctil, touchpad y solo gestos.
- **Sin retraso de más:** la pantalla de la tableta va a su frecuencia máxima
  (120 Hz en una Galaxy Tab S). El lápiz se lee sin esperar al siguiente cuadro y
  cada muestra sale de inmediato, por cable USB o por Wi-Fi.

Son dos partes: la **app de la tableta** (`android/`) y el **programa de la PC**
(`pc/`), que recibe el lápiz y lo convierte en un lápiz de Windows Ink (o de Linux o macOS).

```
 Tableta (app Dopler)                               PC (programa dopler)
 ┌──────────────────────┐   cable USB (adb)    ┌───────────────────────────┐
 │ S Pen: presión,      │ ───────────────────► │ lápiz de Windows Ink,     │
 │ inclinación, botón   │   o Wi-Fi (UDP+TCP)  │ táctil, teclas y mouse    │
 │ dedos y gestos       │ ◄─────────────────── │ → Photoshop, Krita, CSP…  │
 └──────────────────────┘                      └───────────────────────────┘
```

## 1. Instalar

### En la PC

| Sistema | Archivo | Notas |
|---|---|---|
| Windows 10/11 (Intel/AMD) | `dopler-windows-amd64.exe` | El más común. |
| Windows en ARM | `dopler-windows-arm64.exe` | Surface Pro X, Snapdragon. |
| Linux | `dopler-linux-amd64` o `dopler-linux-arm64` | Necesita `/dev/uinput` (ver abajo). |
| macOS | `dopler-macos` | Experimental. |

Los archivos salen de la sección *Releases* del repositorio o, en cada cambio, de
los artefactos de GitHub Actions (flujo **Dopler**). También puedes compilarlos (ver
[Compilar](#7-compilar-desde-el-código)).

**Windows.** Abre el `.exe`. Como no está firmado, Windows puede mostrar «Windows
protegió tu PC»: toca *Más información* → *Ejecutar de todas formas*. Si el firewall
pregunta, permite el acceso en **redes privadas**. La presión requiere Windows 10
versión 1809 o posterior; en versiones anteriores el lápiz funciona como mouse.

**Linux.** Dopler crea un lápiz, una pantalla táctil, un teclado y un mouse virtuales
con `uinput`. Una sola vez:

```sh
sudo modprobe uinput
echo 'KERNEL=="uinput", MODE="0660", GROUP="input", OPTIONS+="static_node=uinput", TAG+="uaccess"' | sudo tee /etc/udev/rules.d/99-dopler.rules
sudo udevadm control --reload && sudo udevadm trigger
```

Después cierra sesión y vuelve a entrar (o ejecuta Dopler con `sudo`). Funciona en X11
y en Wayland. Si no tienes `xrandr`, indica el tamaño del escritorio con
`--pantalla 2560x1440`.

**macOS (experimental).** Lápiz con presión e inclinación mediante eventos de tableta
de Quartz; no hay táctil multipunto (los gestos de 2, 3 y 4 dedos sí funcionan, y el
modo touchpad mueve el mouse). La primera vez, autoriza a Dopler en *Ajustes del
Sistema → Privacidad y seguridad → Accesibilidad*.

### En la tableta

Instala `dopler.apk` (en Android, permite *Instalar apps desconocidas* para el
navegador o el administrador de archivos que uses). Requiere Android 8 o posterior.
Funciona con cualquier lápiz activo que Android reconozca (S Pen, USI, Wacom EMR…);
con el dedo también funciona, pero sin presión.

## 2. Conectar

### Por cable USB (el menor retraso)

1. En la tableta activa las **opciones de desarrollador**: *Ajustes → Acerca de la
   tableta → Información de software* → toca 7 veces *Número de compilación*.
2. En *Ajustes → Opciones de desarrollador*, activa **Depuración USB**.
3. Abre Dopler en la PC y conecta el cable. La primera vez, la PC descarga sola las
   herramientas USB oficiales de Google (`adb`, unos 7 MB).
4. En la tableta acepta «¿Permitir depuración USB?» (marca *Permitir siempre*).
5. En la app, la PC aparece marcada **USB**: tócala (o usa *Conectar por USB*).

Por cable no se pide PIN. En Windows, si la PC no detecta la tableta, instala el
controlador USB del fabricante (para Samsung, «Samsung Android USB Driver»).

Si tu tableta ofrece **Anclaje a red por USB** (*Ajustes → Conexiones → Zona Wi-Fi y
anclaje*), también puedes usarlo sin depuración USB: la PC aparece como si fuera por
Wi-Fi, pero el tráfico va por el cable.

### Por Wi-Fi

1. La PC y la tableta deben estar en la **misma red**.
2. Abre Dopler en la PC y en la tableta: la PC aparece sola en la lista. Si no aparece,
   escribe la IP que muestra el programa de la PC (*Conectar por dirección IP*).
3. La primera vez, la PC muestra un **PIN de 6 dígitos**: escríbelo en la tableta. La
   tableta queda emparejada y las siguientes veces se conecta sin PIN.

Para el menor retraso por Wi-Fi: usa la banda de 5 GHz, acércate al router y evita las
redes de invitados o de escuela con «aislamiento de clientes» (no dejan que dos
equipos se vean). Si tu red no deja, comparte internet desde el celular o desde la PC
(*Windows: Configuración → Red e Internet → Zona con cobertura inalámbrica móvil*) y
conecta ambos equipos a esa red. El programa usa el puerto **47800** (TCP y UDP) y el
**47801** (UDP, para encontrar la PC).

## 3. Usar

| Acción | Resultado |
|---|---|
| Punta del lápiz | Dibujar con presión (clic izquierdo en programas sin lápiz). |
| Acercar el lápiz sin tocar | Mueve el cursor (hover). |
| Botón lateral | Botón del lápiz (clic derecho en la mayoría de los programas). Configurable: borrador mientras se mantiene, un atajo o nada. |
| Punta trasera (si el lápiz la tiene) | Borrador. |
| Toque con 2 dedos | Deshacer. |
| Toque con 3 dedos | Rehacer. |
| Toque con 4 dedos | Abre el menú rápido. |
| Dos dedos que se mueven | Mover, girar y hacer zoom en el lienzo (modo *Gestos de navegación*). |
| Botón ☰ en la esquina, o el botón Atrás | Abre el menú rápido. |
| Botones de volumen (opcional) | Bajar = deshacer, subir = rehacer. |

Un «toque» cuenta como gesto solo si todos los dedos se apoyan casi a la vez, no se
mueven y se levantan rápido; así apoyar la mano o reacomodar la tableta no deshace nada.

**Menú rápido.** Botones grandes con tus herramientas y atajos, y además: borrador
sí/no, tacto en la PC sí/no, cambiar de monitor, ajustes y desconectar. Para cambiar
los botones: *Editar menú* (o *Menú rápido* en la pantalla de inicio). Cada botón
manda un atajo (`b`, `mod+z`, `mod+shift+s`, `espacio`, `[`…; `mod` es Ctrl en Windows
y Linux, y Cmd en Mac) o lo mantiene presionado hasta que lo vuelves a tocar (útil para
Espacio = mover el lienzo).

**Ajustes** (en la app): perfil del programa de dibujo y atajos de deshacer/rehacer;
acción de cada gesto; modo de los dedos; rechazo de palma (espera después del lápiz,
tamaño máximo de un dedo, bordes); curva de presión y fuerza mínima; botón lateral;
inclinación; zona activa (toda la tableta o la misma proporción que el monitor);
orientación; y qué se muestra en la tableta.

**Probar lápiz y gestos** (pantalla de inicio): muestra lo que la tableta detecta, sin
PC. Incluye el tipo de herramienta, la presión (cruda y con tu curva), la inclinación,
los botones, las muestras por segundo, el retraso del sensor a la app, las palmas
rechazadas y los gestos reconocidos.

## 4. Configurar los programas de dibujo

En Windows, Dopler crea un **lápiz de Windows Ink** (la misma interfaz que usan las
Surface y las pantallas con lápiz). Los programas deben usar Windows Ink, no WinTab:

- **Photoshop:** usa Windows Ink de forma predeterminada. Si no hay presión, revisa que
  no exista un archivo `PSUserConfig.txt` con `UseSystemStylus 0` en la carpeta de
  ajustes de Photoshop.
- **Krita:** *Configuración → Configurar Krita → Ajustes de la tableta* → *Windows 8+
  Pointer Input (Windows Ink)*.
- **Clip Studio Paint:** *Archivo → Preferencias → Tableta* → servicio de tableta
  **TabletPC**.
- **GIMP:** la versión 3 usa Windows Ink. En la 2.10: *Editar → Preferencias →
  Dispositivos de entrada* → API *Windows Ink*.
- **Otros:** si el programa deja elegir entre WinTab y Windows Ink (o «TabletPC»,
  «Pointer»), elige Windows Ink. Los programas que solo entienden WinTab no reciben la presión.

En Windows también conviene desactivar *Mantener presionado para hacer clic derecho*
del lápiz (*Panel de control → Lápiz y entrada táctil*), para que no aparezca un
círculo cuando dejas el lápiz quieto. Con `--cursor ninguno` o `--cursor indirecto`
cambias cómo Windows dibuja el cursor del lápiz.

### En tabletas Samsung

- **Air command:** si al apretar el botón del S Pen se abre el menú de Samsung,
  desactívalo en *Ajustes → Funciones avanzadas → S Pen → Air command*.
- **120 Hz:** *Ajustes → Pantalla → Fluidez de movimientos → Adaptable*.
- **Capturas por accidente:** desactiva *Ajustes → Funciones avanzadas → Movimientos y
  gestos → Deslizar la palma para capturar*.

## 5. Programa de la PC: opciones

```
dopler [opciones]
  --puerto N        puerto TCP/UDP de la sesión (47800)
  --nombre TEXTO    nombre con el que la tableta ve a esta PC
  --simular         no mover nada en la PC: solo mostrar lo que llega (para probar)
  --sin-udp         enviar todo por TCP (si la red bloquea UDP)
  --sin-adb         no preparar la conexión por cable USB
  --olvidar         borrar las tabletas emparejadas y salir
  --instalar-adb    descargar las herramientas USB oficiales de Google (adb) y salir
  --cursor MODO     Windows: cursor del lápiz (normal, indirecto o ninguno)
  --pantalla AxB    Linux sin xrandr: tamaño del escritorio, p. ej. 2560x1440
  --config RUTA     archivo de configuración
  --version         mostrar la versión
```

La configuración (nombre, tabletas emparejadas) se guarda en la carpeta de
configuración del usuario: `%AppData%\Dopler` en Windows, `~/.config/Dopler` en Linux y
`~/Library/Application Support/Dopler` en macOS.

## 6. Solución de problemas

- **La tableta no encuentra la PC por Wi-Fi.** Revisa en este orden:
  1. El programa debe estar abierto en la PC (su ventana dice «Esperando a la tableta…»).
  2. **Firewall de Windows** (la causa más común: Windows 11 marca las redes nuevas como
     *públicas*). Si la ventana de Dopler dice «ATENCIÓN: el firewall…», escribe `F`, pulsa
     Enter y toca *Sí* en el aviso de Windows. Dopler agrega un permiso que solo acepta
     equipos de la misma red. También puedes escribir `F` aunque no salga el aviso.
     Si la ventana dice «Windows respondió: …», ese es el motivo exacto del rechazo.
  3. **Antivirus con firewall propio** (McAfee, Norton, Avast, ESET, Kaspersky…; muchas
     laptops traen McAfee de fábrica). Ese firewall no usa el permiso de Windows: si la
     ventana de Dopler dice «Aviso: … también tiene firewall», permite a Dopler en ese
     programa o páusalo unos minutos para probar.
  4. **Misma red:** la app muestra la IP de la tableta y la PC muestra la suya; deben ser de
     la misma red (por ejemplo, `192.168.1.…` en las dos). Si no aparece sola, escribe la IP
     de la PC en *Conectar por dirección IP*.
  5. Las redes de **escuela, oficina o invitados** suelen impedir que los equipos se vean
     entre sí: ahí usa el cable USB.
  6. Usa **Dopler en las dos**: el programa viejo «Trazo» no es compatible (la app lo avisa).
- **Por cable USB no conecta.** La PC descarga sola las herramientas de Google (adb) la
  primera vez; necesita internet solo para eso. Luego:
  1. Usa un cable **de datos** (algunos solo cargan).
  2. Activa *Opciones de desarrollador → Depuración USB* en la tableta y toca **Permitir**
     en «¿Permitir depuración USB?» (marca *Permitir siempre*).
  3. En Samsung, apaga *Ajustes → Seguridad y privacidad → Bloqueador automático*: bloquea
     los comandos por USB.
  4. Si la PC con Windows no muestra «USB: … listo» al conectar la tableta, instala el
     [driver USB de Samsung](https://developer.samsung.com/android-usb-driver) y vuelve a
     conectar.
- **«El cable USB está listo, pero el programa Dopler no está abierto en la PC»:** abre
  el programa en la PC (o espera a que diga «USB: … listo»).
- **La PC dice que la tableta «pide permiso»:** acepta el aviso de depuración USB en la tableta.
- **El programa de la PC se queda «congelado»:** ya no pasa al hacer clic en su ventana;
  si usas una versión anterior, pulsa Esc o Enter en la ventana para que siga.
- **No hay presión:** en la tableta, *Probar lápiz y gestos* debe mostrar que la presión
  cambia; en la PC, el programa de dibujo debe usar Windows Ink (sección 4).
- **El lápiz no llega a las esquinas o los círculos salen ovalados:** en *Ajustes →
  Zona activa* elige *Misma proporción que el monitor*, y en el menú rápido elige el
  monitor correcto (*Monitor ▸*).
- **Se siente retraso por Wi-Fi:** usa 5 GHz o el cable USB. El menú rápido muestra
  la conexión y el tiempo de ida y vuelta.
- **Gestos por accidente:** en *Ajustes → Gestos* baja la duración máxima del toque o
  cambia la acción de un gesto a *Nada*.

## 7. Compilar desde el código

**Programa de la PC** (Go 1.22 o posterior, sin dependencias externas):

```sh
cd dopler/pc
go test ./...
go build -o dopler ./cmd/dopler                                  # para tu sistema
GOOS=windows GOARCH=amd64 go build -o dopler.exe ./cmd/dopler     # para Windows desde otro sistema
```

En macOS hace falta cgo (Xcode Command Line Tools); en Windows y Linux, no.

**App de Android** (JDK 17 o posterior y el SDK de Android 35):

```sh
cd dopler/android
./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest   # pruebas
```

Las pruebas incluyen la lógica del lápiz, del rechazo de palma y de los gestos, el
protocolo (con los vectores de `protocolo/vectores.json`, los mismos que usa el
programa de la PC) y las pantallas de la app con Robolectric. Si defines
`DOPLER_SERVER` con la ruta del programa de la PC, también corren las pruebas de punta a
punta. Estas abren el programa en modo `--simular` y comprueban que el trazo, los gestos
y el emparejamiento por PIN lleguen bien:

```sh
(cd ../pc && go build -o /tmp/dopler ./cmd/dopler)
DOPLER_SERVER=/tmp/dopler ./gradlew testDebugUnitTest
```

El flujo `.github/workflows/dopler.yml` hace todo esto en cada cambio. Además prueba la
inyección real del lápiz y del táctil en una máquina con Windows y compila para macOS.
Al subir una etiqueta `dopler-vX.Y.Z` publica una versión con los ejecutables y el APK.

**Estructura:**

```
dopler/
├── protocolo/   especificación del protocolo (PROTOCOLO.md) y vectores de prueba
├── pc/          programa de la PC (Go): red, emparejamiento, inyección por sistema
└── android/     app de la tableta (Kotlin): entrada, palma, gestos, menú, ajustes
```

## 8. Privacidad y seguridad

- Todo funciona en tu red local o por el cable: no hay cuentas, ni servidores, ni
  conexión a internet (salvo la primera vez, para descargar `adb` de Google si no está;
  `--sin-adb` lo evita).
- En Windows, la tecla `F` agrega en el firewall un permiso solo para Dopler y solo para
  equipos de la misma red (subred local); Windows pide confirmación antes.
- Una tableta nueva solo puede conectarse por Wi-Fi si escribe el PIN que muestra la
  PC. Después se identifica con una clave propia (HMAC-SHA256), sin volver a pedirlo.
  `dopler --olvidar` borra los emparejamientos.
- Por cable USB no se pide PIN: esa conexión llega a través de la propia PC
  (`adb reverse`), no por la red.
- El tráfico va autenticado pero **no cifrado**: alguien en tu misma red podría ver
  los movimientos del lápiz y los atajos que mandas (no lo que escribes en la PC).
- La llave con la que se firma el APK está en el repositorio (`android/app/keystore/`)
  para que cualquier compilación pueda actualizar la app sin desinstalarla. Si vas a
  distribuir tu propia versión, crea tu propia llave.
