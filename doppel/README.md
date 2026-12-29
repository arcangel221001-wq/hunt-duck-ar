# Doppel: tu tableta Android como tableta de dibujo

Doppel convierte una tableta Android (por ejemplo, una Galaxy Tab con S Pen) en una
tableta de dibujo para la PC, como una Wacom: dibujas en la tableta y el trazo aparece
en el programa de la PC, con presión e inclinación. En Windows, la tableta también
puede mostrar la pantalla de la PC, para dibujar viendo el lienzo bajo el lápiz.

- **Lápiz con presión, inclinación y hover** (el cursor sigue al lápiz sin tocar),
  botón lateral del S Pen y punta de borrador.
- **Rechazo de palma:** mientras el lápiz está cerca (y un momento después), la mano
  no hace nada. También se ignoran los contactos grandes y los que Android marca como palma.
- **Gestos:** toque con **2 dedos = deshacer**, **3 dedos = rehacer** y **4 dedos =
  rueda de herramientas**. Puedes cambiar lo que hace cada uno.
- **Rueda de herramientas:** se abre donde tocaste con los 4 dedos, con dos anillos de
  iconos; tocas uno (o deslizas hasta él y sueltas) para cambiar de herramienta o mandar
  un atajo. Manteniendo presionado un icono eliges qué hace y cómo se ve: 198
  iconos en 4 estilos, un emoji o un texto corto.
- **Menú de botones personalizable:** botones con herramientas y atajos (pincel, borrador,
  zoom, capas, guardar…). Incluye perfiles para Photoshop, Krita, Clip Studio Paint,
  MediBang y GIMP, que también arman la rueda.
- **Tacto:** dos dedos mueven, giran y hacen zoom en el lienzo como en una pantalla
  táctil. También hay modos pantalla táctil, touchpad y solo gestos.
- **Sin retraso de más:** la pantalla de la tableta va a su frecuencia máxima
  (120 Hz en una Galaxy Tab S). El lápiz se lee sin esperar al siguiente cuadro y
  cada muestra sale de inmediato, por cable USB o por Wi-Fi.
- **Pantalla de la PC en la tableta** (PC con Windows): ves el monitor en la tableta
  y el lápiz cae justo donde lo ves. El trazo se dibuja al instante en la tableta y la
  imagen de la PC llega detrás, en unos 20 a 50 ms por cable o por buen Wi-Fi.
- **Cable USB, enchufar y listo:** al conectar el cable, Doppel se abre sola en la
  tableta y se conecta por él; si ya estaba por Wi-Fi, se pasa sola al cable.

Son dos partes: la **app de la tableta** (`android/`), que se instala desde Google Play, y el
**programa de la PC** (`pc/`), que es gratis y recibe el lápiz y lo convierte en un lápiz de
Windows Ink (o de Linux o macOS).

**Precio:** la app se prueba gratis 3 días desde la primera vez que se conecta a la PC.
Después, *Doppel completo* es un pago único con Google Play, sin suscripción ni anuncios.
Probar el lápiz y los gestos en la tableta siempre es gratis. Cómo publicarla y venderla:
[PUBLICAR.md](PUBLICAR.md).

```
 Tableta (app Doppel)                               PC (programa doppel)
 ┌──────────────────────┐   cable USB (adb)    ┌───────────────────────────┐
 │ S Pen: presión,      │ ───────────────────► │ lápiz de Windows Ink,     │
 │ inclinación, botón   │   o Wi-Fi (UDP+TCP)  │ táctil, teclas y mouse    │
 │ dedos y gestos       │                      │ → Photoshop, Krita, CSP…  │
 │                      │ ◄─────────────────── │                           │
 │ pantalla de la PC    │   imagen del monitor │ captura de la pantalla    │
 └──────────────────────┘   (solo lo que cambia)└───────────────────────────┘
```

## 1. Instalar

### En la PC

| Sistema | Archivo | Notas |
|---|---|---|
| Windows 10/11 (Intel/AMD) | `doppel-windows-amd64.exe` | El más común. |
| Windows en ARM | `doppel-windows-arm64.exe` | Surface Pro X, Snapdragon. |
| Linux | `doppel-linux-amd64` o `doppel-linux-arm64` | Necesita `/dev/uinput` (ver abajo). |
| macOS | `doppel-macos` | Experimental. |

Los archivos salen de la sección *Releases* del repositorio o, en cada cambio, de
los artefactos de GitHub Actions (flujo **Doppel**). También puedes compilarlos (ver
[Compilar](#7-compilar-desde-el-código)).

**Windows.** Abre el `.exe`. Como no está firmado, Windows puede mostrar «Windows
protegió tu PC»: toca *Más información* → *Ejecutar de todas formas*. Si el firewall
pregunta, permite el acceso en **redes privadas**. La presión requiere Windows 10
versión 1809 o posterior; en versiones anteriores el lápiz funciona como mouse.
Guarda el `.exe` en una carpeta fija (por ejemplo, *Documentos* o *Descargas*, no dentro
de un ZIP): la primera vez que lo abres, Doppel queda **iniciándose con Windows** para
reconocer la tableta en cuanto la conectes (ver [Detección automática](#detección-automática-al-conectar-la-tableta)).

**Linux.** Doppel crea un lápiz, una pantalla táctil, un teclado y un mouse virtuales
con `uinput`. Una sola vez:

```sh
sudo modprobe uinput
echo 'KERNEL=="uinput", MODE="0660", GROUP="input", OPTIONS+="static_node=uinput", TAG+="uaccess"' | sudo tee /etc/udev/rules.d/99-doppel.rules
sudo udevadm control --reload && sudo udevadm trigger
```

Después cierra sesión y vuelve a entrar (o ejecuta Doppel con `sudo`). Funciona en X11
y en Wayland. Si no tienes `xrandr`, indica el tamaño del escritorio con
`--pantalla 2560x1440`.

**macOS (experimental).** Lápiz con presión e inclinación mediante eventos de tableta
de Quartz; no hay táctil multipunto (los gestos de 2, 3 y 4 dedos sí funcionan, y el
modo touchpad mueve el mouse). La primera vez, autoriza a Doppel en *Ajustes del
Sistema → Privacidad y seguridad → Accesibilidad*.

### En la tableta

Instala **Doppel desde Google Play**
(<https://play.google.com/store/apps/details?id=com.doppel.tableta>). Requiere Android 8
o posterior. Funciona con cualquier lápiz activo que Android reconozca (S Pen, USI, Wacom
EMR…); con el dedo también funciona, pero sin presión. Si conectas por cable una tableta
que no tiene Doppel, la PC abre Google Play en ella, en la página de la app.

La prueba gratis de 3 días empieza la primera vez que la app se conecta a la PC. Al
terminar, la app pide comprar *Doppel completo* antes de conectar. Si ya la compraste con
tu cuenta de Google (por ejemplo, en otra tableta), toca *Ya la compré*. Los pagos que se
confirman después, como en efectivo, desbloquean la app cuando Google los confirma.

Las compilaciones de prueba (el APK de los artefactos de GitHub Actions o el que compilas
tú) se instalan a mano y tienen la misma prueba gratis. La compra solo funciona en la app
instalada desde Google Play. Para pasar de un APK de prueba a la de Google Play, desinstala
el APK primero: tienen firmas distintas.

### Si ya usabas Dopler

Doppel se llamaba **Dopler** hasta la versión 1.3.0 del programa de la PC y 1.4.0 de la
app. Los dos lados cambiaron de nombre y de firma, así que Dopler y Doppel no se conectan
entre sí: cambia los dos.

- **En la PC:** guarda `doppel-windows-amd64.exe` (o el de tu sistema) y ábrelo. Doppel
  toma el lugar de Dopler solo:
  - Cierra el Dopler que esté abierto (junto al reloj o en su ventana).
  - Quita su inicio automático y pone el suyo (si habías quitado el inicio automático de
    Dopler, Doppel tampoco lo pone).
  - Toma el nombre de la PC de su configuración y copia el adb que ya había descargado.
  - Su **controlador USB** (Windows) o su regla USB (Linux) siguen funcionando: Doppel los
    reconoce. Con `U` + Enter, o *Cambiar el controlador USB de Dopler por el de Doppel* en
    el icono, se cambian por los de Doppel (Windows pide permiso una vez). Al poner el
    permiso del firewall de Doppel se quita la regla que había dejado Dopler.
  - Después puedes borrar el `.exe` de Dopler. Su carpeta (`%APPDATA%\Dopler`,
    `~/.config/Dopler` o `~/Library/Application Support/Dopler`) ya no se usa; si al
    borrarla Windows dice que un archivo está en uso, bórrala después de reiniciar.
- **En la tableta:** instala Doppel desde Google Play y desinstala la app Dopler. Es una app nueva:
  la primera conexión pide el PIN otra vez, y la rueda de 4 dedos y los ajustes empiezan
  como vienen (Android no deja que una app lea los datos de otra). Si conectas por
  cable y la tableta solo tiene Dopler, la PC te avisa qué instalar; por Wi-Fi también lo
  avisa cuando la app vieja busca la PC.

## 2. Conectar

### Por cable USB (el menor retraso, recomendado)

Solo se prepara una vez:

1. En la tableta activa las **opciones de desarrollador**: *Ajustes → Acerca de la
   tableta → Información de software* → toca 7 veces *Número de compilación*. (En la app,
   el botón *Activar la depuración USB* te lleva ahí.)
2. En *Ajustes → Opciones de desarrollador*, activa **Depuración USB**.
3. Abre Doppel en la PC y conecta el cable. La primera vez, la PC descarga sola las
   herramientas USB oficiales de Google (`adb`, unos 7 MB).
4. En la tableta acepta «¿Permitir depuración USB?» (marca *Permitir siempre*).

Desde entonces basta con **conectar el cable** con Doppel abierto en la PC: la PC lo
prepara en el momento, **abre Doppel en la tableta y se conecta sola**. Si la app ya
estaba abierta, también se conecta sola; si estabas por Wi-Fi, se pasa sola al cable.
Si desconectas el cable y lo vuelves a conectar, sigue donde ibas. Por cable no se pide PIN.

- La pantalla de inicio de la app dice qué falta (depuración apagada, cable que solo
  carga, aviso de permiso sin aceptar…).
- Para que la PC no abra la app al conectar el cable: `doppel --sin-abrir-app`. Para que
  la app no se conecte sola por cable: *Ajustes → Conexión → Conectarse sola por cable USB*.
- Si otro programa usa adb (Android Studio, scrcpy…), Doppel convive con él: no lo cierra
  ni pelea por la versión, y si ese programa reinicia adb, Doppel vuelve a preparar el
  cable solo.
- Si la PC no puede usar la tableta por cable, Doppel lo avisa **en cuanto la conectas**
  y dice qué falta (ver abajo).

Si tu tableta ofrece **Anclaje a red por USB** (*Ajustes → Conexiones → Zona Wi-Fi y
anclaje*), también puedes usarlo sin depuración USB: la PC aparece como si fuera por
Wi-Fi, pero el tráfico va por el cable.

### Detección automática al conectar la tableta

Doppel se abre solo al iniciar sesión y espera sin ventana: en Windows, con su icono
**junto al reloj**; en Linux y macOS, en segundo plano. Así, al **conectar el cable** la
PC reconoce la tableta en el momento, prepara el cable, abre Doppel en la tableta y se
conecta, sin abrir nada a mano. Al conectarse aparece el aviso «Tableta conectada».

Si algo impide usar el cable, Doppel lo detecta directamente en el sistema (aunque las
herramientas de Google todavía no vean la tableta) y avisa al momento:

| Aviso | Qué hacer |
|---|---|
| **Falta el controlador USB** (Windows) | Haz clic en el aviso, o escribe `U` y Enter en la ventana de Doppel: se instala el [controlador USB de Doppel](#el-controlador-usb-de-doppel-windows). Windows pide permiso una sola vez. |
| **Activa la depuración USB** | La tableta está conectada, pero con la depuración USB apagada: actívala (pasos 1 y 2 de arriba). |
| **Pide permiso** | Toca *Permitir* en «¿Permitir depuración USB?» en la tableta (marca *Permitir siempre*). |
| **No hay permiso para usar…** (Linux) | Escribe `U` y Enter en la ventana de Doppel: instala la regla USB (pide tu contraseña). |
| **Problema con el cable** (Windows) | Desconecta y vuelve a conectar; si sigue, prueba otro cable o puerto. |

Lo único que no se puede hacer desde la PC (por seguridad de Android) es activar la
depuración USB y tocar *Permitir* en la tableta: se hace **una sola vez**.

**El icono junto al reloj** (Windows): clic para abrir la ventana de Doppel; clic
derecho para el menú: *Abrir la ventana*, *Ver el registro*, *Instalar (o quitar) el
controlador USB de Doppel*, *Iniciar con Windows* y *Salir*. Si una tableta nueva se
conecta por Wi-Fi, el PIN aparece en una ventanita encima de todo.

- Al cerrar la ventana de Doppel (o con Ctrl+C), Doppel **sigue junto al reloj**. Para
  cerrarlo del todo: `S` y Enter en la ventana, o *Salir* en el icono.
- Para que no se abra solo: `A` y Enter en la ventana, *Iniciar con Windows* en el icono, o
  `doppel --sin-inicio-automatico`. Para volver a activarlo: `A`, o `doppel --inicio-automatico`.
- Solo hay un Doppel abierto a la vez: si abres el `.exe` mientras está junto al reloj, la
  ventana toma su lugar; si ya hay una ventana, se muestra esa.
- En segundo plano, la app solo se abre sola en la tableta al **conectar** el cable (no
  en la que ya estaba conectada al encender la PC o al cerrar la ventana).
- Lo que pasa queda en el registro `doppel.log`, en la carpeta de configuración.

#### El controlador USB de Doppel (Windows)

Las versiones más recientes de Windows 11 ya traen controlador para la depuración USB
de Android (la tableta aparece como «ADB Device»): ahí no hace falta nada. Windows 10 y
muchas versiones de Windows 11 no lo traen: la tableta aparece con un signo de
advertencia en el *Administrador de dispositivos* y el cable no funciona. Doppel lo
detecta al conectarla, y su controlador lo resuelve para cualquier marca:

- No es un programa nuevo dentro de Windows: es un archivo de instalación (INF) que le
  dice a Windows que use **WinUSB**, el controlador de Microsoft que Windows ya trae, para
  la interfaz de depuración USB de Android. Es lo mismo que hace el controlador de Google.
- Windows exige que esté firmado. Doppel crea en tu PC un certificado propio, firma el
  paquete y **borra la clave en el mismo momento**: nadie (ni Doppel) puede firmar otra
  cosa con ese certificado. El certificado queda en los almacenes de confianza de la PC
  (*Entidades de certificación raíz* y *Editores de confianza*) para que Windows lo instale
  sin advertencias. Es el método de herramientas conocidas como Zadig.
- Si tienes el controlador del fabricante (por ejemplo, el de Samsung), Windows sigue
  usando ese.
- Para quitarlo (con su certificado): *Quitar el controlador USB de Doppel* en el icono, o
  `doppel --quitar-controlador`.

### Por Wi-Fi

1. La PC y la tableta deben estar en la **misma red**.
2. Abre Doppel en la PC y en la tableta: la PC aparece sola en la lista. Si no aparece,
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
| Toque con 4 dedos | Abre la rueda de herramientas donde tocaste. |
| Dos dedos que se mueven | Mover, girar y hacer zoom en el lienzo (modo *Gestos de navegación*). |
| Botón ☰ en la esquina | Abre la rueda de herramientas. |
| Botón Atrás | Abre el menú de botones (o cierra la rueda o el menú que esté abierto). |
| Botones de volumen (opcional) | Bajar = deshacer, subir = rehacer. |

Un «toque» cuenta como gesto solo si todos los dedos se apoyan casi a la vez, no se
mueven y se levantan rápido; así apoyar la mano o reacomodar la tableta no deshace nada.

**Rueda de herramientas.** Toca un icono para usarlo, o desliza el dedo hasta él y
suéltalo (con el lápiz cerca, se ilumina el icono que tiene debajo). Un punto naranja
marca lo que está activo: el borrador, el tacto apagado, la pantalla de la PC o una
tecla mantenida. El botón del centro abre el menú de botones, y un toque fuera de la
rueda la cierra. La rueda se corre sola para caber entera en la pantalla.

- **Cambiar un icono:** mantenlo presionado (una ranura vacía, con «+», basta tocarla).
  En *Qué hace* eliges una herramienta del perfil de tu programa, un botón de tu menú,
  un atajo común, una función de Doppel (borrador, tacto, pantalla de la PC, monitor…)
  o un atajo propio. En *Icono* eliges entre 198 iconos (dibujo, selección, capas,
  vista, edición, color, teclado, formas y símbolos; con buscador) en cuatro estilos
  (redondeado, relleno, contorno o dos tonos), un emoji o hasta 4 letras (como `F5`).
  Los iconos y las letras van en blanco: la rueda no tiene paletas de colores.
- **Rueda de 4 dedos** (pantalla de inicio, o *Editar rueda* en el menú de botones):
  cuántas ranuras tiene cada anillo (interior de 1 a 6, exterior de 4 a 12), el tamaño,
  el estilo de los iconos, la animación de abrir y cerrar, si se cierra al elegir, y
  cargar la rueda de otro programa. Al elegir el perfil de un programa en *Ajustes*
  también cambian la rueda y el menú de botones.

**Menú de botones.** Botones grandes con tus herramientas y atajos, y además: lápiz
borrador sí/no, tacto en la PC sí/no, cambiar de monitor, ajustes y desconectar. Se abre desde
el centro de la rueda o con el botón Atrás. Para cambiar los botones: *Editar menú* (o
*Menú de botones* en la pantalla de inicio). Cada botón (y cada icono de la rueda)
manda un atajo (`b`, `mod+z`, `mod+shift+s`, `espacio`, `[`…; `mod` es Ctrl en Windows
y Linux, y Cmd en Mac) o lo mantiene presionado hasta que lo vuelves a tocar (útil para
Espacio = mover el lienzo). Si quitas un botón por error, toca *Deshacer* en el aviso de
abajo.

**Ajustes** (en la app): perfil del programa de dibujo y atajos de deshacer/rehacer;
acción de cada gesto; modo de los dedos; rechazo de palma (espera después del lápiz,
tamaño máximo de un dedo, bordes); curva de presión y fuerza mínima; botón lateral;
inclinación; zona activa (toda la tableta o la misma proporción que el monitor);
orientación; y qué se muestra en la tableta. *Restablecer todos los ajustes* y *Olvidar
las PCs emparejadas* preguntan antes; al restablecer, las PCs emparejadas se conservan.

**Pantalla de la PC** (PC con Windows 10 u 11). Al conectarte, la tableta muestra el
monitor elegido y la zona activa toma su forma, para que el lápiz caiga justo donde
ves el lienzo. Lo que dibujas aparece **al instante** en la tableta (con la tinta de la
app) y la imagen de la PC llega detrás: en unos **20 a 50 ms** por cable USB o por un
buen Wi-Fi de 5 GHz. Retraso cero no existe (la PC tiene que capturar, comprimir y
enviar cada cuadro), pero el retraso no se acumula: la PC nunca tiene más de dos
cuadros en camino y solo manda lo que cambió. Cuando el lápiz se aleja, se ve la flecha
del mouse de la PC.

- *Ajustes → Pantalla de la PC*: activarla o no, y la calidad: **Rápida** (menos datos,
  para Wi-Fi lento), **Equilibrada** (la normal) o **Nítida** (más detalle en monitores
  4K; mejor por cable).
- En el menú de botones, *Pantalla de la PC* la muestra u oculta al momento (también
  puedes ponerla en la rueda).
- Si Windows muestra la pantalla de bloqueo o un aviso de permisos (UAC), la imagen se
  pausa y vuelve sola. En Linux y macOS por ahora no se envía la pantalla
  (`--sin-pantalla` la desactiva también en Windows).

**Probar lápiz y gestos** (pantalla de inicio): muestra lo que la tableta detecta, sin
PC. Incluye el tipo de herramienta, la presión (cruda y con tu curva), la inclinación,
los botones, las muestras por segundo, el retraso del sensor a la app, las palmas
rechazadas y los gestos reconocidos.

## 4. Configurar los programas de dibujo

En Windows, Doppel crea un **lápiz de Windows Ink** (la misma interfaz que usan las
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
doppel [opciones]
  --puerto N        puerto TCP/UDP de la sesión (47800)
  --nombre TEXTO    nombre con el que la tableta ve a esta PC
  --simular         no mover nada en la PC: solo mostrar lo que llega (para probar)
  --sin-udp         enviar todo por TCP (si la red bloquea UDP)
  --sin-adb         no preparar la conexión por cable USB
  --sin-abrir-app   no abrir la app en la tableta al conectar el cable USB
  --sin-pantalla    no mostrar la pantalla de esta PC en la tableta
  --olvidar         borrar las tabletas emparejadas y salir
  --instalar-adb    descargar las herramientas USB oficiales de Google (adb) y salir
  --segundo-plano   sin ventana: esperar a la tableta (así se abre al iniciar sesión)
  --inicio-automatico      abrir Doppel al iniciar sesión (y salir)
  --sin-inicio-automatico  no abrir Doppel al iniciar sesión (y salir)
  --instalar-controlador   Windows: instalar el controlador USB de Doppel;
                           Linux: la regla USB de Android (y salir)
  --quitar-controlador     quitarlo (y salir)
  --cursor MODO     Windows: cursor del lápiz (normal, indirecto o ninguno)
  --pantalla AxB    Linux sin xrandr: tamaño del escritorio, p. ej. 2560x1440
  --config RUTA     archivo de configuración
  --version         mostrar la versión
```

En la ventana de Doppel, escribe una letra y pulsa Enter: `U` instala el controlador USB
(o la regla USB en Linux), `A` activa o quita el inicio automático, `F` agrega el permiso
del firewall (Windows) y `S` cierra Doppel del todo.

La configuración (nombre, tabletas emparejadas) y el registro (`doppel.log`) se guardan en
la carpeta de configuración del usuario: `%AppData%\Doppel` en Windows, `~/.config/Doppel`
en Linux y `~/Library/Application Support/Doppel` en macOS. El inicio automático está en
`HKEY_CURRENT_USER\Software\Microsoft\Windows\CurrentVersion\Run` (Windows),
`~/.config/autostart/doppel.desktop` (Linux) y `~/Library/LaunchAgents/com.doppel.pc.plist`
(macOS).

## 6. Solución de problemas

- **La tableta no encuentra la PC por Wi-Fi.** Revisa en este orden:
  1. El programa debe estar abierto en la PC (su ventana dice «Esperando a la tableta…»).
  2. **Firewall de Windows** (la causa más común: Windows 11 marca las redes nuevas como
     *públicas*). Si la ventana de Doppel dice «ATENCIÓN: el firewall…», escribe `F`, pulsa
     Enter y toca *Sí* en el aviso de Windows. Doppel agrega un permiso que solo acepta
     equipos de la misma red. También puedes escribir `F` aunque no salga el aviso.
     Si la ventana dice «Windows respondió: …», ese es el motivo exacto del rechazo.
  3. **Antivirus con firewall propio** (McAfee, Norton, Avast, ESET, Kaspersky…; muchas
     laptops traen McAfee de fábrica). Ese firewall no usa el permiso de Windows: si la
     ventana de Doppel dice «Aviso: … también tiene firewall», permite a Doppel en ese
     programa o páusalo unos minutos para probar.
  4. **Misma red:** la app muestra la IP de la tableta y la PC muestra la suya; deben ser de
     la misma red (por ejemplo, `192.168.1.…` en las dos). Si no aparece sola, escribe la IP
     de la PC en *Conectar por dirección IP*.
  5. Las redes de **escuela, oficina o invitados** suelen impedir que los equipos se vean
     entre sí: ahí usa el cable USB.
  6. Usa **Doppel en las dos**: los programas viejos «Dopler» y «Trazo» no son compatibles
     (la app lo avisa; ver [Si ya usabas Dopler](#si-ya-usabas-dopler)).
- **Por cable USB no conecta.** La PC descarga sola las herramientas de Google (adb) la
  primera vez; necesita internet solo para eso. Luego:
  1. Usa un cable **de datos** (algunos solo cargan).
  2. Activa *Opciones de desarrollador → Depuración USB* en la tableta y toca **Permitir**
     en «¿Permitir depuración USB?» (marca *Permitir siempre*).
  3. En Samsung, apaga *Ajustes → Seguridad y privacidad → Bloqueador automático*: bloquea
     los comandos por USB.
  4. Si Doppel avisa «Falta el controlador USB», haz clic en el aviso o escribe `U` en su
     ventana (ver [El controlador USB de Doppel](#el-controlador-usb-de-doppel-windows)). También
     sirve el controlador del fabricante (por ejemplo, el
     [de Samsung](https://developer.samsung.com/android-usb-driver)).
  5. En Linux, si dice «No hay permiso para usar…», escribe `U` en su ventana.
- **«El cable USB está listo, pero el programa Doppel no está abierto en la PC»:** abre
  el programa en la PC (o espera a que diga «USB: … listo»).
- **La PC dice «… no tiene la app Doppel»:** la PC abre Google Play en la tableta: instálala
  desde ahí. Si la tableta no tiene Play Store, la PC te da la dirección de la página.
- **«Esta copia de Doppel no viene de Google Play»:** la compra solo funciona con la app
  instalada desde Google Play. Desinstala la que tienes e instálala desde Play.
- **No se ve la pantalla de la PC:** se necesita Doppel 1.1 o más nueva en la PC y en la tableta, y la
  PC con Windows. Revisa *Ajustes → Pantalla de la PC* y el menú de botones. Si la imagen va
  lenta por Wi-Fi, elige la calidad *Rápida* o usa el cable.
- **La PC dice que la tableta «pide permiso»:** acepta el aviso de depuración USB en la tableta.
- **El programa de la PC se queda «congelado»:** ya no pasa al hacer clic en su ventana;
  si usas una versión anterior, pulsa Esc o Enter en la ventana para que siga.
- **No hay presión:** en la tableta, *Probar lápiz y gestos* debe mostrar que la presión
  cambia; en la PC, el programa de dibujo debe usar Windows Ink (sección 4).
- **El lápiz no llega a las esquinas o los círculos salen ovalados:** en *Ajustes →
  Zona activa* elige *Misma proporción que el monitor*, y en el menú de botones elige el
  monitor correcto (*Cambiar monitor*).
- **Se siente retraso por Wi-Fi:** usa el cable USB (o Wi-Fi de 5 GHz). El menú de
  botones muestra la conexión y el tiempo de ida y vuelta.
- **Gestos por accidente:** en *Ajustes → Gestos* baja la duración máxima del toque o
  cambia la acción de un gesto a *Nada*.

## 7. Compilar desde el código

**Programa de la PC** (Go 1.22 o posterior, sin dependencias externas):

```sh
cd doppel/pc
go test ./...
go build -o doppel ./cmd/doppel                                  # para tu sistema
GOOS=windows GOARCH=amd64 go build -ldflags "-H windowsgui" -o doppel.exe ./cmd/doppel   # Windows
```

En Windows se compila como programa «de ventanas» (`-H windowsgui`) para que no abra una
consola al iniciar sesión; la ventana de texto la crea Doppel cuando hace falta. En macOS
hace falta cgo (Xcode Command Line Tools); en Windows y Linux, no.

**App de Android** (JDK 17 o posterior y el SDK de Android 36):

```sh
cd doppel/android
./gradlew assembleRelease     # APK de prueba: app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest   # pruebas
DOPPEL_UPLOAD_KEYSTORE=/ruta/doppel-subida.p12 DOPPEL_UPLOAD_PASSWORD=… ./gradlew bundleRelease
                              # App Bundle para Google Play (ver PUBLICAR.md)
```

El App Bundle para Google Play se firma con la **llave de subida**, que es privada y no
está en el repositorio. Sin ella, `bundleRelease` se niega a armarlo. El APK de prueba se
firma con la llave pública del repositorio. Las capturas, el icono y los textos de la ficha
de Google Play están en `play/` (cómo regenerarlos: `play/FICHA.md`).

Las pruebas incluyen la lógica del lápiz, del rechazo de palma y de los gestos, el
protocolo (con los vectores de `protocolo/vectores.json`, los mismos que usa el
programa de la PC) y las pantallas de la app con Robolectric. Si defines
`DOPPEL_SERVER` con la ruta del programa de la PC, también corren las pruebas de punta a
punta. Estas abren el programa en modo `--simular` y comprueban que el trazo, los gestos
y el emparejamiento por PIN lleguen bien:

```sh
(cd ../pc && go build -o /tmp/doppel ./cmd/doppel)
DOPPEL_SERVER=/tmp/doppel ./gradlew testDebugUnitTest
```

Las pruebas de la rueda guardan capturas en `app/build/capturas-rueda/` (abriéndose,
abierta, con un dedo encima y los editores). Los iconos de la rueda salen de
`tools/iconos/iconos.txt`: para agregar uno, escribe su renglón y corre
`python3 tools/iconos/generar_iconos.py`, que comprueba que exista en los cuatro estilos.

El flujo `.github/workflows/doppel.yml` hace todo esto en cada cambio. Además, en una
máquina con Windows, prueba la inyección real del lápiz y del táctil, la captura de
pantalla, el firewall, el controlador USB (catálogo, firma e instalación real con una
tableta de software), la detección al conectar, el icono junto al reloj y el paso entre la
ventana y el segundo plano del programa ya compilado, y la mudanza desde Dopler con el
programa de Dopler 1.3.0 de verdad (compilado de esa versión): que Doppel lo cierre, ocupe
su puerto, cambie su inicio automático y reemplace su controlador USB; también compila
para macOS.
Al subir una etiqueta `doppel-vX.Y.Z`, o al crear esa versión desde la página de GitHub
(*Releases → Draft a new release*, ver [PUBLICAR.md](PUBLICAR.md)), publica los programas de la
PC en la versión (la app va por Google Play). Si el repositorio tiene los secretos de la llave de subida, también deja
el App Bundle firmado (artefacto `android-aab-google-play`).

**Estructura:**

```
doppel/
├── protocolo/   especificación del protocolo (PROTOCOLO.md) y vectores de prueba
├── pc/          programa de la PC (Go): red, emparejamiento, inyección por sistema
├── android/     app de la tableta (Kotlin): entrada, palma, gestos, rueda, menú, ajustes, compra
├── play/        ficha de Google Play: textos, icono, gráfico destacado y capturas
├── sitio/       sitio de Doppel y política de privacidad (repositorio doppel, GitHub Pages)
└── PUBLICAR.md  cómo publicar y vender Doppel en Google Play
```

## 8. Privacidad y seguridad

- Todo funciona en tu red local o por el cable: no hay cuentas, ni servidores, ni
  anuncios, ni rastreadores. Solo se usa internet para la compra con Google Play (en la
  tableta) y, la primera vez, para descargar `adb` de Google si no está (`--sin-adb` lo
  evita). Política de privacidad: <https://arcangel221001-wq.github.io/doppel/privacidad.html>.
- En Windows, la tecla `F` agrega en el firewall un permiso solo para Doppel y solo para
  equipos de la misma red (subred local); Windows pide confirmación antes.
- El controlador USB de Doppel (tecla `U`) no agrega código a Windows: usa WinUSB, de
  Microsoft. Su certificado se crea en tu PC y la clave se borra al firmar, así que no
  sirve para firmar nada más. Se quita con `doppel --quitar-controlador`.
- El inicio automático solo afecta a tu cuenta (no pide permiso de administrador).
- Una tableta nueva solo puede conectarse por Wi-Fi si escribe el PIN que muestra la
  PC. Después se identifica con una clave propia (HMAC-SHA256), sin volver a pedirlo.
  `doppel --olvidar` borra los emparejamientos.
- Por cable USB no se pide PIN: esa conexión llega a través de la propia PC
  (`adb reverse`), no por la red.
- El tráfico va autenticado pero **no cifrado**: alguien en tu misma red podría ver
  los movimientos del lápiz y los atajos que mandas (no lo que escribes en la PC).
- La llave con la que se firma el APK de prueba está en el repositorio
  (`android/app/keystore/`) para que cualquier compilación pueda actualizar esa app sin
  desinstalarla. La versión de Google Play la firma Google; la llave de subida es privada.
