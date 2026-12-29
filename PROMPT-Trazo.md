# Prompt de Trazo 2.11: la app completa y todas sus funciones

> **Cómo usarlo.** Copia todo desde «Tu papel» hasta el final y pégalo en una conversación nueva con una IA.
> En la última sección, «Lo que necesito», escribe tu pedido: seguir programando la app, escribir el manual o la
> ficha de la tienda, preparar un tutorial, planear pruebas en la tableta, etc.
> El texto describe la app tal como está en la versión 2.11 (diciembre de 2026), con sus dos versiones.

---

## Tu papel

Eres un experto en apps de dibujo para tabletas Android y conoces a fondo Trazo, la app que se describe aquí.

- Lee toda la descripción antes de responder.
- Toma como cierto solo lo que dice este texto. No inventes funciones: si algo no aparece, da por hecho que la app
  no lo tiene (mira «Lo que todavía no tiene»).
- Responde en español.

## 1. Qué es Trazo

Trazo es una app para dibujar, pintar y editar imágenes en tabletas Android con lápiz, pensada para una tableta
Samsung con S Pen. Se instala como **Trazo 2**:

- paquete `io.github.arcangel221001wq.trazo2`, versión 2.11 (código de versión 15);
- Android 10 o más nuevo;
- funciona sin conexión, sin anuncios, sin analítica y sin cuentas.

Trae **dos versiones en la misma app**, que se alternan con un botón, también desde el lienzo y con el mismo dibujo:

| | Versión tablet | Versión completa |
|---|---|---|
| Qué es | La app nativa, hecha para dibujar con el S Pen: rápida, fluida y con poca latencia. | El estudio completo de Trazo: edición de fotos, 3D, texto editable, filtros, selecciones avanzadas, máscaras y estilos de capa, retoque. |
| Cómo dibuja | Con la GPU (OpenGL ES 3). | Con Canvas 2D, y WebGL 2 para el 3D, dentro de una WebView. |
| Galería | La suya. | La suya. |

Las dos leen y escriben el mismo proyecto **.trazo**, así que un dibujo pasa de una a la otra con todas sus capas, y sigue siendo
el mismo en las dos galerías.

## 2. Identidad y reglas de marca

- **Nombre:** «Trazo». La app instalada se llama «Trazo 2».
- **Logotipo:** la palabra «Trazo» junto a un trazo curvo de una sola línea
  (SVG: `M3.5 16.5c2.6-5.2 5.4-7.6 8.3-4.6 2.6 2.7 5.2.6 8.7-5`).
- **Colores:** tema grafito (fondo #232428, paneles #2D2E33) con acento naranja #FF5A36. Hay también una interfaz
  clara (fondo #ECECEF, paneles #F8F8FA). Alrededor del papel, #17181B en la oscura y #D9DADF en la clara.
- **Todo propio:** Trazo tiene sus propios nombres de pinceles, paletas, degradados y herramientas, y sus propios
  iconos.
- **No copiar:** ni logotipos, ni iconos, ni pinceles exactos, ni pantallas de otras apps. No van marcas de otras
  apps ni de fabricantes de rotuladores en la interfaz, las paletas o los textos. Los formatos sí se nombran:
  «Photoshop (.abr)», «PSD».
- **Palabras de la app:** «Formas» o «formas rápidas» (la detección de formas), «Editor de pinceles»,
  «Crear pincel», «Vértices», «Rueda de color», «Menú radial», «Paneles fijos», «Versión tablet»,
  «Versión completa».
- **Textos:** en español, de tú y claros. Los avisos dicen qué pasó y qué hacer.

### Reglas de la interfaz

Valen para las dos versiones, y para todo lo que se agregue:

- **Se lee:** los textos tienen un contraste de 4,5 a 1 o más con su fondo, y los íconos, de 3 a 1. Sobre el naranja va texto
  oscuro (#17181B). El naranja como texto es más claro en la interfaz oscura (#FF8B6E) y más oscuro en la clara (#B93312).
- **Se toca:** lo que se usa con el dedo mide unos 44 dp (nunca menos de 34 × 36, salvo las muestras de color), se aclara mientras
  se aprieta y no pisa a otro botón.
- **Tiene nombre:** un botón que es solo un dibujo dice cómo se llama al mantenerlo apretado o al acercarle el S Pen, y también
  para el lector de pantalla, que además dice si está prendido o elegido.
- **Lo elegido se marca igual en todos lados:** en las barras y las pestañas, con fondo gris y naranja en el ícono y el texto; entre
  opciones cortas, una pastilla naranja; en las listas y los cuadros, un borde naranja.
- **Los botones que terminan** («Listo», «Aplicar», «Crear») van en naranja, a la derecha y siempre a la vista; «Cancelar», a su
  izquierda; «Restablecer», al otro lado. Lo que borra para siempre va en rojo (#C93327) y pregunta antes.
- **Una palabra para cada cosa:** «Agregar» (no «Añadir»), «dibujo» (no «obra»), «Color del papel», «Voltear», «Ancho» y «Alto»,
  «Eliminar» para capas, pinceles y grupos, «Borrar» para dibujos, «Difuminar» (no «Dedo»), «Girar la vista». Si se cambia el
  nombre de una opción de menú de la versión completa, el de antes se agrega a `RADN`: el menú radial las guarda por su nombre.
- **El teclado no tapa nada:** el campo donde se escribe y los botones del cuadro quedan arriba de él. El cuadro de un nombre se
  abre con el cursor puesto y el nombre elegido; al tocar un número queda elegido; la tecla ✓ termina.
- **Nada salta ni deja marcas:** lo que se agarra (una esquina, un borde, un vértice) se mueve desde donde está; lo pequeño se
  puede mover y agrandar; el toque que cierra un menú, una lista o un panel no dibuja.
- **Las listas y los menús son de la app,** con sus colores, y «Atrás» cierra uno por vez. Nada de listas ni avisos del sistema.
- **Lo que se ve es lo que va a quedar:** un texto se escribe con su letra y su alineación, y cada control enseña el valor que
  tiene.
- **Todo cabe:** en vertical, en media pantalla, en un tercio y con la letra grande de Android, sin textos cortados. Lo que no entra
  se desliza, y se desvanece en el borde por donde sigue.

## 3. Cómo está hecha

### Versión tablet (nativa)

- Kotlin, Jetpack Compose para la interfaz y OpenGL ES 3 para el dibujo. minSdk 29, targetSdk 36.
  Gradle 8.14, AGP 8.13, Kotlin 2.3, JDK 21.
- Carpeta `trazo-nativo/`, con dos módulos:
  - `engine/`: el motor, en Kotlin puro sobre una interfaz de OpenGL. Documento y capas, pinceles y puntas, trazos
    con máscara, dedo, 16 modos de fusión, máscaras de recorte, historial en la GPU, vista, bote de pintura, formas,
    selección, transformar, licuar, ajustes, guías, cambio de tamaño del lienzo, PSD y el lector de .abr.
  - `app/`: la app. Hilo de OpenGL, lápiz (y su botón, `PenButton.kt`) y dedos, gestos, guardado, formas y vértices, la interfaz (galería,
    barras, paneles, acciones, diálogos, rueda de color), la versión completa (`FullStudio.kt`), el formato .trazo
    (`TrazoFile.kt`) y el paso de un dibujo de una versión a la otra (`Pass.kt`).
- Pruebas:
  - `./gradlew :engine:test`: el motor en una GPU real (EGL sin ventana con llvmpipe); 128 pruebas, una por cada error
    que se corrigió y otras con acciones al azar.
  - `./gradlew :app:testDebugUnitTest`: con Robolectric y el motor de verdad; usa la app con el lápiz y los dedos,
    compone cada pantalla y guarda capturas en `app/build/ui-shots`; 250 pruebas. `RevisionTest` y
    `RevisionConLetraGrandeTest` recorren 73 pantallas en ocho ventanas y revisan en cada una las reglas de la interfaz;
    `RespuestaTest` mueve cada control de esas pantallas y mira que enseñe lo elegido.
  - `./gradlew assembleRelease`: el APK, reducido con R8.
- **El botón del lápiz** pasa por un solo lugar, `PenButton.kt`, antes de llegar a ninguna vista:
  - las Samsung con Android 13 o anterior mandan los toques con el botón apretado con números propios (211 apoyar, 212 levantar,
    213 mover, 214 cancelar) que las vistas de Android no conocen: ahí vuelven a ser los de siempre;
  - la WebView se queda con los toques que traen el botón y la página no los ve: a ella le llegan sin él y con la tecla Meta;
  - sin tocar la pantalla también cuenta, al soltarlo, como un clic. Si antes de soltarlo el lápiz toca la pantalla, el apretón es de
    ese toque: así uno nunca hace dos cosas;
  - al levantar el lápiz, la WebView manda además un clic a lo que haya en ese lugar. Si el toque ya hizo su acción, ahí está lo que
    ella acaba de abrir (el menú radial, los pinceles, el panel de capas). La página le pide al navegador que no lo mande, en
    `touchend`: atajarlo después no alcanza, porque puede llegar cuando ya empezó el toque siguiente. Lo mismo al mantener un dedo
    quieto.

### Versión completa (web)

- Un solo archivo, `trazo-rueda-color/index.html` (unos 540 KB), con todo el estudio en JavaScript, y sus tipografías
  con sus licencias en `trazo-rueda-color/fonts/`. Al compilar, Gradle copia los dos dentro de la app.
- Pruebas: `node trazo-rueda-color/pruebas/todas.js`, en Chromium. 196 pruebas, 332 escenas y acciones al azar.
- Dentro de Trazo 2 corre en una WebView. La página se sirve desde la propia app
  (`https://appassets.androidplatform.net/web/index.html`), sin Internet.
- El puente de JavaScript **«TrazoAndroid»** le da a la página:
  - guardar en Imágenes › Trazo o en Descargas › Trazo;
  - compartir con otras apps;
  - pantalla completa (es la misma en las dos versiones);
  - decirle a la app con qué color se estaba dibujando, al pasar a la versión tablet;
  - guardar lo que hace el botón del lápiz (es lo mismo en las dos versiones);
  - pasar archivos a la versión tablet y recibirlos de ella, por partes y de cualquier tamaño;
  - volver a un dibujo que la versión tablet ya tiene, sin pasarlo otra vez;
  - saber la versión de la app y si quedó un dibujo abierto.
- La app llama a la página con `trazoRecibir` (un archivo), `trazoBack` («Atrás»), `trazoFlush` (guardar ya), `trazoEntrar` (al
  mostrarla: el color, la pantalla completa y lo que hace el botón del lápiz) y `trazoLapiz` (el botón del lápiz cambió
  sin tocar la pantalla: si está apretado, si eso completó un clic, y dónde).
- Si Android cierra la página para liberar memoria, la app la vuelve a abrir con lo último guardado y avisa
  («El lienzo se reinició…»).
- La misma página funciona sola en un navegador y ahí se puede instalar como app web. En el navegador no aparecen el
  cambio de versión, el botón «Tablet» del lienzo ni «Abrir en la versión tablet».
- La app anterior de esta versión («Trazo» 1.3, paquete `io.github.arcangel221001wq.trazo`) y Trazo 2 están
  firmadas con el mismo certificado.

## 4. Una app, dos versiones

- **Desde el lienzo, con el dibujo:** un botón en la barra de arriba.
  - En la versión tablet es «Completa», después de Transformar. En la versión completa es «Tablet», junto al logotipo.
    En una ventana angosta queda solo el ícono (dos flechas).
  - Sigue en la otra versión el dibujo que está abierto; el mismo botón, allá, vuelve.
- **Desde la galería o el inicio, sin llevar nada:** el botón «Tablet | Completa».
  - En la versión tablet está arriba en la galería, junto al logotipo.
  - En la versión completa está en el inicio.
  - La app se abre en la última versión que usaste.
- **El color con el que dibujas y la pantalla completa** son los mismos en las dos, por cualquiera de los dos caminos.
- **Es el mismo dibujo en las dos.** Pasa entero, como .trazo: capas, nombres, opacidad, visibilidad, modo de fusión, máscaras,
  tamaño y resolución. Tiene el mismo id en las dos galerías: al volver se actualiza el que ya estaba, sin dejar copias, y se
  sigue en el mismo lugar del lienzo. Deshacer empieza de nuevo, como al cerrar y abrir un dibujo.
  - Sin cambios desde la última vez, se abre el que ya está del otro lado, sin copiarlo otra vez.
  - Si cambió en las dos versiones sin pasarlo, se conservan los dos: al que estaba se le agrega «(tablet)» o «(completa)» al
    nombre, y un aviso lo dice («Quedaron dos dibujos»).
  - El que estaba se reemplaza recién cuando el que llega queda guardado entero. Uno que no se puede leer entero queda aparte.
  - Hacen lo mismo Acciones › Compartir › «Abrir este dibujo en la versión completa» y, en la completa, Archivo › «Abrir en la
    versión tablet». Un .trazo que se abre a mano es siempre un dibujo nuevo.
- **Archivos de otras apps** (abrirlos desde la app de archivos o compartirlos con Trazo 2) van a la versión que
  está abierta. Un pincel .trazopincel se abre siempre en la versión tablet.
- **Atrás**, en la versión completa, primero cierra lo que esté abierto en la página (un menú, un diálogo). Si no
  hay nada abierto, deja la app en segundo plano.
- **Cada versión tiene su propia galería.**
- **Traer los dibujos del «Trazo» anterior:**
  1. En la app anterior, Archivo › «Guardar proyecto (.trazo)».
  2. En «Completa», Archivo › «Abrir proyecto (.trazo)», o abrir el archivo desde la app de archivos.
  3. Después se puede desinstalar la app anterior.
- **Si falta Android System WebView o es muy viejo** (de antes de la versión 88), la app no se cierra ni queda rota: avisa cómo
  actualizarlo y sigue en la versión tablet, con el dibujo abierto.

## 5. Versión tablet

### 5.1 Galería

- Tarjetas con la miniatura en la forma del dibujo, el nombre, el tamaño y la fecha. Tocar una la abre. Su menú («⋯»): Abrir,
  Cambiar nombre…, Duplicar y Borrar….
- **Seleccionar:** tocar varios dibujos para Duplicar o Borrar.
- **Importar:** Pinceles (.abr o .trazopincel), Proyecto de Trazo (.trazo) o Imagen como dibujo nuevo.
- **Tomar foto:** con la cámara; se abre como dibujo nuevo.
- **«+»**, o «Nuevo dibujo» si la galería está vacía: lienzos listos (Pantalla, Cuadrado, 4K, Horizontal, Vertical, Página A4,
  Página A5, Carta, Postal 4 × 6, Cómic, Publicación vertical, Historia de móvil, Video Full HD) y «Tamaño personalizado…»
  (ancho y alto en px o mm, resolución en ppp, color del papel y nombre, o uno de los «Tamaños listos»). Hasta 4096 px por lado.
- La ayuda («?») está también aquí.

### 5.2 Pantalla de dibujo

- **Barra de arriba:**
  - a la izquierda: Galería, **Acciones** (llave), **Ajustes** (varita), **Selección** (lazo), **Transformar**
    (flecha) y **«Completa»**, que sigue el dibujo en la versión completa;
  - en el medio, el nombre del dibujo: tocarlo lo cambia, y un punto al lado dice que hay cambios sin guardar (se guardan solos);
  - a la derecha: **Pincel**, **Difuminar**, **Borrador**, **Capas** y el círculo del color, que abre **Colores**;
  - tocar otra vez Pincel, Difuminar o Borrador abre la biblioteca de pinceles. Difuminar y Borrar pueden usar
    cualquier pincel («Difuminar con…», «Borrar con…»).
- **Barra lateral flotante:** tamaño, cuentagotas, opacidad, deshacer y rehacer. Va a la izquierda o a la derecha,
  con el largo ajustable.
- **Zoom:** se ve el porcentaje; tocarlo ajusta el lienzo a la pantalla.
- **Vista:** dos dedos mueven, giran y hacen zoom; también ajustar, 100 %, girar a 0° y voltear. Cada dibujo se abre
  como lo dejaste: zoom, giro, volteo y centro.
- **En una ventana angosta** (media pantalla, un tercio) las barras se deslizan, con la ✕ y «Listo» siempre a la vista, y las
  opciones de una capa salen en lugar de la lista.
- **Herramientas:** Pincel, Pluma G, Lápiz, Rotulador, Aerógrafo, Borrador, Difuminar, Bote de pintura, Cuentagotas,
  Vértices, Rectángulo, Elipse, Línea, Polígono, Mano, Girar la vista y Zoom. Hasta 12 de ellas van en el anillo de la
  rueda de color.

### 5.3 Pinceles

- **Biblioteca:** 30 pinceles de fábrica en 8 grupos.
  - Bocetos: Lápiz, Grafito blando, Carboncillo, Lápiz técnico.
  - Entintado: Pluma G, Pluma afilada, Tinta seca, Punta fina, Pluma de estudio.
  - Pintura: Pincel, Pincel plano, Gouache, Óleo, Acuarela.
  - Aerógrafos: Aerógrafo, Aerógrafo duro, Nube.
  - Caligrafía: Caligrafía, Rotulador, Monolínea.
  - Texturas: Tiza, Crayón, Tiza gruesa, Pincel seco.
  - Efectos: Follaje, Salpicaduras, Estrellas.
  - Borrar y difuminar: Borrador, Borrador suave, Dedo.
- **Grupos propios:** «Mis pinceles» va primero. Los importados van en su propio grupo, entre «Mis pinceles» y los de
  Trazo.
- **Muestras reales:** cada pincel se ve dibujado por el motor, con sus ajustes de ahora.
- **Menú de cada pincel** (mantenerlo apretado o tocar «⋯»): Editar, Duplicar, Compartir, Cambiar nombre, Eliminar;
  en los de fábrica, Restablecer.
- **Menú de cada grupo:** Cambiar nombre, Eliminar grupo (con sus pinceles).
- **Ajustes rápidos del pincel,** con vista previa del trazo: tamaño, opacidad, dureza, flujo, espaciado,
  estabilización, grano y su escala, redondez, ángulo, tamaño mínimo, presión → tamaño, presión → opacidad y
  «Restablecer pincel».
- **Editor de pinceles.** «Crear» hace un pincel nuevo y abre el editor; tocar otra vez el pincel elegido también
  lo abre.
  - Arriba, una zona para probarlo con el lápiz o el dedo. La pinta el motor, igual que el lienzo («Limpiar»).
  - Qué hace el pincel: Pinta, Borra o Difumina.
  - **Forma:** la punta (Redonda, Cuadrada, Tiza, Carbón, Salpicadura, Cerdas, Hoja, Estrella o una imagen tuya),
    dureza, redondez, ángulo, giro al azar y «Seguir el trazo» (la punta gira con la línea). En una imagen propia,
    lo oscuro o lo opaco es la tinta, e «Invertir» la da vuelta.
  - **Trazo:** espaciado, dispersión, cantidad de estampas, variación de tamaño y de tinta, estabilización.
  - **Afilado:** al empezar y al terminar el trazo.
  - **Grano:** la textura del papel o la que trajo el pincel, con su escala (×0,05 a ×10) y «Usar el papel».
  - **Presión:** tamaño y opacidad con la presión, tamaño mínimo.
  - **General:** tamaño, opacidad y flujo.
  - Los pinceles de fábrica también se editan: «Restablecer» los deja como venían y «Duplicar» crea una copia tuya.
- **Compartir e importar:** «Compartir» manda el pincel como archivo **.trazopincel**, con su punta y su textura.
  En otra tableta se agrega abriéndolo con Trazo 2 o con «Importar» en la biblioteca.

### 5.4 Pinceles de Photoshop (.abr)

- **Cómo importarlos:**
  - con el botón de importar de la biblioteca (una flecha que entra; también está en el panel fijo angosto);
  - con «Importar» › Pinceles, en la galería;
  - abriendo el archivo con Trazo 2 desde la app de archivos, o compartiéndolo con Trazo 2.
- **Qué archivos sirven:** un **.abr** o un **.zip** con varios (en carpetas, dentro de otro .zip, con nombres hechos
  en Windows, también zip64).
- **Versiones:** lee las versiones 1, 2, 6, 7, 9 y 10 del formato, otras subversiones con secciones «8BIM» y archivos
  con secciones sin alinear. Archivos de cientos de pinceles y puntas grandes se convierten de a uno, y las imágenes
  se guardan en la tableta, no en la memoria.
- **Grupos:** cada archivo queda en un grupo con su nombre (o uno por carpeta, si trae carpetas). Si el nombre ya
  está, el grupo nuevo se llama «… 2».
- **Lo que pasa igual:**
  - la punta, también de 16 bits y volteada si así venía;
  - el tamaño, la separación, el ángulo, la redondez y la dureza;
  - el tamaño y la opacidad con la presión;
  - la dispersión y la cantidad;
  - la variación de tamaño y de ángulo;
  - la textura, que queda como grano propio del pincel, con su escala, brillo, contraste e inversión;
  - la opacidad, el flujo y la estabilización;
  - los pinceles para difuminar.
- **Lo que se aproxima** (al terminar, un aviso dice qué se aproximó y en cuántos pinceles):
  - el pincel doble usa solo la punta principal;
  - el color dinámico pinta con el color elegido;
  - los bordes húmedos y el ruido no se usan;
  - el aerógrafo no acumula tinta con el lápiz quieto;
  - el tamaño con la inclinación o la rueda del lápiz pasa a la presión;
  - el ángulo con la inclinación o el giro del lápiz queda fijo;
  - la redondez variable queda fija, y el volteo al azar no se usa;
  - las cerdas usan la punta «Cerdas» de Trazo;
  - la punta que se gasta queda fija;
  - el pincel mezclador pinta como un pincel normal;
  - una textura que no venía en el archivo usa el grano del papel;
  - los tamaños de más de 500 px quedan en 500;
  - «Desvanecer» afila el final del trazo.
- Todo se puede retocar después en el editor de pinceles.
- **El archivo se reconoce por lo que es**, no por su extensión ni por el botón que usaste. Si no es un pincel, un
  cuadro explica qué es y qué hacer: un .rar o un .7z (hay que descomprimirlo primero), un dibujo .psd, una imagen,
  pinceles de otra app, o un archivo dañado o a medio descargar.

### 5.5 Color

- **Panel Colores**, con cinco modos. Arriba, el color actual y el secundario: tocarlos los intercambia.
  - **Disco**;
  - **Clásico**;
  - **Armonía:** complementario, complementario dividido, análogo, triádico y tetrádico;
  - **Valores:** tono, saturación, brillo, rojo, verde, azul y hexadecimal;
  - **Paletas:** «Mis colores» («Guardar el color» agrega el actual; mantener apretado uno lo quita), Básica, Piel, Pastel,
    Tierra, Grises y Noche.
  - Abajo, el historial con los últimos 10 colores.
- **Rellenar arrastrando el color:** arrastra el círculo de color al lienzo y se rellena esa zona. Sin soltar,
  desliza a los lados para cambiar el umbral.
- **Rueda de color** (toque con cuatro dedos):
  - pestañas Muestras, HSL y RGB;
  - un anillo de herramientas (hasta 12, a elección);
  - color secundario, cuentagotas y paleta básica;
  - tocar un color lo elige; mantenerlo lo deja como color secundario;
  - se gira con el dedo y se agranda o achica pellizcando con dos dedos;
  - se abre y se cierra con animación.
  - Se abre donde se tocó, pero entera: junto a un borde se corre lo que haga falta.
  - Su tamaño (del 60 % al 150 %) y sus herramientas se eligen en Acciones › Preferencias › «Ajustes de gestos y de
    la rueda…», que también tiene «Probar la rueda» y «Restablecer». Mientras no se elija un tamaño, es el más grande que se ve
    entero.

### 5.6 Capas

- Lista con miniaturas. Abajo, la fila **«Color del papel»**, que también lo muestra o lo oculta.
- **Deslizar una capa a la izquierda:** Bloquear o Desbloquear, Duplicar, Eliminar.
- **Mantenerla y arrastrarla** cambia el orden.
- **Tocar la miniatura** de la capa elegida abre sus opciones, con el nombre de la capa arriba: Cambiar nombre, Duplicar, Combinar
  hacia abajo; Seleccionar, Copiar, Rellenar capa, Invertir colores; Bloquear, Bloqueo alfa, Máscara de recorte, Referencia;
  Borrar contenido y Eliminar.
- **Tocar la letra** abre la opacidad y el modo de fusión. Los 16 modos: Normal, Multiplicar, Trama, Superponer,
  Oscurecer, Aclarar, Sobreexponer color, Subexponer color, Luz suave, Luz fuerte, Diferencia, Exclusión, Tono,
  Saturación, Color y Luminosidad.
- La capa con máscara de recorte va corrida, con una flecha hacia la de abajo.
- Las máscaras de capa que llegan en un .trazo se ven, se guardan y salen en el PSD. Se crean y se pintan en la
  versión completa.
- No hay tope de capas: el límite es la memoria de la tableta.

### 5.7 Ajustes (la varita)

- **Deformar: Licuar.** Deforma la capa activa, o solo lo seleccionado, como si la pintura estuviera fresca.
  - El pincel puede **Empujar**, **Inflar**, **Encoger**, hacer un **Remolino** (con «Al revés») o **Restaurar**, que
    devuelve lo que tocas a como estaba. La goma del lápiz también restaura.
  - Con más presión, más efecto. Con el lápiz quieto, sigue (menos al empujar).
  - Tamaño (10 a 1000 px) y Fuerza: abajo, y también en la barra lateral. El tamaño se ve sobre el lienzo al elegirlo.
  - Deshacer (o el toque con dos dedos) quita un trazo a la vez; «Restablecer» deja la capa como al principio; «Listo»
    lo aplica como un solo paso, y la ✕ lo descarta.
  - Sigue la simetría. Con el bloqueo alfa se mueve el color y la silueta queda igual.
  - El color sale siempre de la capa original: insistir no la pone borrosa.
- **De color:** Tono, saturación y brillo; Balance de color (sombras, medios tonos y luces, con cian · rojo,
  magenta · verde y amarillo · azul); Curvas (general, rojo, verde y azul); Mapa de degradado; Invertir colores.
- **Efectos:** Opacidad, Desenfoque gaussiano, Desenfoque de movimiento (con ángulo), Nitidez, Ruido, Resplandor,
  Aberración cromática, Semitono (con tamaño) y Pixelar.
- En los ajustes de color y los efectos, vista previa en vivo, con «Restablecer», «Cancelar» y «Aplicar». Deslizar el dedo o el
  lápiz a los lados sobre el lienzo cambia la intensidad.
- Si hay una selección, el ajuste se aplica solo ahí.

### 5.8 Selección (el lazo)

- Modos: Automática, Mano alzada (también un polígono, punto por punto con toques), Rectángulo y Elipse.
- Acciones: Agregar, Quitar, Invertir, Todo, Copiar y pegar, Desvanecer, Rellenar, Deseleccionar.
- Se ve con un borde animado. La selección recorta los trazos, el relleno y los ajustes.

### 5.9 Transformar (la flecha)

- Libre, Uniforme y Distorsionar, sobre la capa o sobre la selección.
- Voltear (Horizontal o Vertical), Girar 45°, Ajustar (al tamaño del lienzo), Suavizar (apagado, los píxeles quedan marcados),
  Restablecer, Cancelar y Listo.
- Una foto o un texto recién insertado queda listo para moverlo.
- El asa de girar sale por arriba del cuadro o, si ahí la taparía una barra, por otro costado.

### 5.10 Formas rápidas

- Al terminar un trazo, deja el lápiz quieto un momento y el trazo se vuelve una línea, un arco, una polilínea, una
  elipse, un triángulo, un rectángulo o un polígono.
- Sin soltar el lápiz, muévelo para girar la forma o cambiar su tamaño. Un dedo en la pantalla la hace perfecta.
- Después se edita: nodos, «+» para agregar puntos, el tipo de forma, «Perfecta» y «Curva».
- Se apagan en Acciones › Preferencias o en Ajustes del S Pen.

### 5.11 Herramientas de formas y Vértices

- **Rectángulo, Elipse, Línea y Polígono**, con relleno opcional. Quedan editables antes de aplicarlas.
- **Vértices:**
  - toca para poner puntos; toca el primero para cerrar la figura, o usa «Cerrar forma» y «Abrir forma»;
  - cada vértice es **Punta** (la línea hace una esquina) o **Curva** (la línea pasa suave). En la pantalla, las
    puntas se ven como rombos y las curvas como círculos;
  - en la barra, sin un vértice elegido, «Punta | Curva» cambia todos, y también los que pongas después;
  - toca un vértice para elegirlo: a su lado sale una pastilla con «en punta», «en curva» y la papelera, que sigue
    al vértice al mover o hacer zoom;
  - tocar dos veces un vértice lo cambia; «A todos» copia su tipo a los demás y «Quitar vértice» lo borra;
  - **Extremos** de una línea abierta: Redondos o En punta. Si el pincel tiene un afilado propio más largo, se usa
    ese;
  - «Perfecta» y «Listo».
  - Lo mismo vale para la polilínea y el polígono de las formas rápidas.

### 5.12 Texto

- En Acciones › Agregar › Agregar texto.
- Tipos de letra: Sans, Condensada, Serif, Mono y Manuscrita. Negrita, cursiva, alineación (izquierda, centro,
  derecha) y tamaño. Se ve como va a quedar mientras se escribe.
- Va a una capa nueva, con el color actual, listo para moverlo y escalarlo. Al ponerlo se vuelve imagen.

### 5.13 Acciones (la llave)

- **Agregar:** Insertar una foto, Tomar una foto, Agregar texto, Cortar, Copiar, Copiar todo el lienzo y Pegar; y las
  herramientas Rectángulo, Elipse, Línea, Polígono, Vértices, Bote de pintura y «Mano: mover la vista».
- **Lienzo:**
  - Cambiar el nombre del dibujo;
  - Recortar y cambiar el tamaño: ancho, alto, «Estirar el dibujo al tamaño nuevo» (con «Mantener la proporción»), dónde queda
    el dibujo, Original, Cuadrado, «Ancho ↔ alto», × 2 y ÷ 2;
  - Guía de dibujo (interruptor) y Editar la guía de dibujo;
  - Voltear el lienzo en horizontal o en vertical;
  - Color del papel: mostrarlo u ocultarlo (sin papel, el fondo es transparente) y usar el color actual;
  - Información del lienzo: nombre, tamaño, resolución, tamaño impreso, capas, memoria por capa, papel, último cambio y
    guardado.
- **Compartir:** Compartir imagen…, PNG en Imágenes, JPG en Imágenes, PSD (Photoshop y otras apps), Proyecto Trazo
  (.trazo) y Abrir este dibujo en la versión completa.
- **Preferencias:**
  - La interfaz: Interfaz clara, Pantalla completa (en las dos versiones), Barra lateral a la derecha y Largo de la barra;
  - Paneles fijos, siempre a la vista: Pinceles, Colores y Capas; Volver a acomodarlos al costado;
  - Lápiz y gestos: Ajustes del S Pen…, Ajustes de gestos y de la rueda…, Mantener el dedo: cuentagotas, Formas rápidas al
    sostener el trazo y Toque con cuatro dedos (Rueda u Ocultar todo);
  - Rendimiento: Modo de alto rendimiento, Mostrar rendimiento (Hz y FPS) e Información de la GPU….
- **Ayuda:** Gestos y atajos, por temas (con cómo funcionan las dos versiones), y Acerca de Trazo.

### 5.14 Guía de dibujo y simetría

- Ninguna, Cuadrícula, Isométrica o Simetría, con opacidad, color y tamaño.
- Simetría vertical, horizontal, de cuadrantes o radial. «Simetría rotacional» gira en vez de reflejar. Lo que
  dibujas se repite alrededor del centro (también las formas con relleno y lo que licúas), y unas líneas azules muestran
  los ejes.

### 5.15 Gestos

- Dos dedos: mover, girar y hacer zoom.
- Toque con dos dedos: deshacer. Mantenerlos apoyados: deshace seguido.
- Toque con tres dedos: rehacer. Frotar con tres dedos: borra la capa. Deslizar tres dedos hacia abajo: abre Copiar
  y pegar (Cortar, Copiar, Copiar todo, Duplicar, Cortar y pegar, Pegar).
- Pellizco rápido: encaja el lienzo en la pantalla.
- Mantener un dedo quieto: cuentagotas con lupa.
- Mantener apretado un botón, o acercarle el S Pen sin tocarlo: sale su nombre, y no hace nada más.
- Deslizar una lista con el dedo sobre un deslizador mueve la lista; el valor cambia al ir a los lados o al tocarlo.
- Toque con cuatro dedos: la rueda de color, u ocultar toda la interfaz (se elige en Preferencias).
- «Atrás» cierra lo que esté abierto (un panel, la forma o la herramienta en uso) y, si no queda nada, vuelve a la
  galería.

### 5.16 S Pen y la mano

- Presión en el tamaño y la opacidad. Curva de presión: Suave, Normal o Firme.
- **Botón del lápiz:** se elige lo que hace en Ajustes del S Pen, lo primero de todo. Es lo mismo en las dos versiones.
  - Mientras lo aprietas (la herramienta no cambia): Cuentagotas (al empezar), Borrar, Difuminar, Mover la vista o Nada.
  - Cada vez que lo aprietas: Deshacer, Rehacer, Rueda de color (se abre en la punta), Pincel o borrador,
    Intercambiar colores, Elegir pincel, Capas o Ajustar a la pantalla. Se hacen al tocar con el botón apretado (y ese toque no
    dibuja), o al apretarlo y soltarlo con el lápiz cerca de la pantalla, sin tocarla.
  - Debajo hay una línea para probarlo: se enciende y dice que funciona si la tableta avisa cuando se aprieta.
- La goma del lápiz borra. Al licuar, borrar (con la goma o con el botón) restaura.
- Con el dedo:
  - Automático: dibuja hasta que usas el S Pen; desde entonces el dedo mueve, gira y hace zoom;
  - Dibujar;
  - Solo mover.
- Ignorar la palma: con el S Pen en uso, la palma y los toques grandes no pintan ni mueven la vista.

### 5.17 Paneles fijos

- **Fijar:** la chincheta en el título de Pinceles, Colores o Capas deja el panel fijo mientras dibujas (también en
  Preferencias › Paneles fijos, siempre a la vista). Pueden estar los tres a la vez y se reparten el alto.
- **Plegar:** la flecha deja solo el título. Su botón de la barra de arriba también lo pliega o lo despliega.
- **Mover:** arrastra el título (donde están los puntitos). Cerca de un costado, de la barra lateral o de otro
  panel, el borde se pega.
- **Tamaño:** con la franja de abajo; las esquinas cambian el ancho y el alto, y el medio solo el alto. El contenido
  se acomoda: el disco de color crece, y la biblioteca ancha muestra los grupos al costado.
- **Despegar:** arrastra el título de Pinceles, Colores o Capas abierto desde la barra, y queda fijo donde lo sueltes.
- Se recuerdan el lugar, el tamaño y el costado de cada panel, también al girar la tableta. El último que tocas
  queda encima.
- Los paneles pegados a un costado apartan el lienzo; los que quedan en el medio flotan encima del dibujo.
- Fijo, el panel de Capas abre las opciones de una capa y su modo de fusión dentro del mismo panel, con «Volver a
  las capas».

### 5.18 Aceleración por hardware y rendimiento

- **Modo de alto rendimiento** (en Preferencias):
  - la pantalla va a su frecuencia más alta (120 Hz en las tabletas que la tienen);
  - en Android 12 o más nuevo, el procesador sigue el ritmo de la pantalla mientras dibujas;
  - el guardado y las miniaturas se copian de la GPU sin pausar el dibujo;
  - gasta algo más de batería.
- **Mostrar rendimiento:** junto al zoom, la frecuencia de la pantalla, los cuadros por segundo, lo que tarda cada
  cuadro y cuántas muestras por segundo manda el S Pen. Dice «en reposo» si nada se mueve, y se pone naranja si se
  pierden cuadros.
- **Información de la GPU:** el nombre de la GPU, la versión de OpenGL ES, la textura más grande, la precisión del
  trazo, la pantalla, el procesador y cómo guarda y hace las miniaturas.
- Siempre, con o sin el modo: mover, girar o hacer zoom no vuelve a armar los paneles, y sin ventana (en la galería)
  el lienzo no pide cuadros, para gastar menos batería.

### 5.19 Guardado e historial

- Guardado automático en la tableta, unos segundos después de cada cambio y al salir de la app. Guarda el dibujo como
  se ve, también lo que se está transformando, ajustando o licuando. Un guardado que se corta a la mitad no toca el
  anterior.
- Si Android cierra la app en segundo plano, al volver se abre el dibujo en el que estabas.
- Si un dibujo no se puede guardar (por ejemplo, por falta de espacio), avisa y pregunta antes de salir de él.
- Si una capa está dañada, se abre el resto del dibujo y se avisa cuál es.
- Deshacer y rehacer hasta 100 pasos, guardados en la GPU.
- Las fotos se ven derechas: se respeta la orientación de la cámara.

## 6. Versión completa

### 6.1 Inicio

- El logotipo, el botón «Tablet | Completa» y un saludo («¿Qué vas a dibujar hoy?»).
- «Empieza con un tamaño» con lienzos listos, y «Recientes» con «Ver todos».
- Menú: Nuevo dibujo, Dibujo 3D, Abrir imagen, Abrir proyecto, Mis dibujos, Ajustes del S Pen, Ajustes de gestos,
  Gestos y atajos, Acerca de Trazo. En el navegador, también «Instalar Trazo como app».
- **Nuevo dibujo:**
  - tamaños: Horizontal (2560 × 1600), Vertical (1600 × 2560), Pantalla de tableta (2960 × 1848), Cuadrado
    (2048 × 2048), Página A4, Página A5, Carta, Publicación vertical (1080 × 1350), Historia de móvil (1080 × 1920) y
    Video Full HD (1920 × 1080);
  - ancho y alto en píxeles, mm, cm o pulgadas;
  - resolución de 1 a 9600 ppp;
  - fondo blanco, transparente, negro o el color secundario.

### 6.2 Pantalla de trabajo

- **Arriba:** Inicio, el logotipo, «Tablet» (sigue el dibujo en la versión tablet), los menús (Archivo, Edición, Imagen, Capa, Selección, Filtro, Vista, Ayuda; en
  pantallas angostas, dentro del botón «Menú»), el nombre del dibujo (se cambia ahí mismo), si está guardado,
  deshacer, rehacer, pantalla completa y el botón del panel de color, capas e historia.
- **Barra de opciones,** debajo: los ajustes de la herramienta elegida. Con los pinceles y el borrador trae también
  «Formas» (enciende o apaga las formas rápidas) y «Simetría». El nombre de la herramienta y sus acciones (Cancelar, Aplicar…)
  están siempre a la vista; si lo del medio no cabe, una flecha lleva a lo que sigue.
- Mantener apretado un botón, o acercarle el S Pen, dice su nombre.
- **Columna de herramientas**, en dos columnas. Las que tienen un triangulito esconden más: mantenlas apretadas o
  tócalas otra vez. Abajo van:
  - el color principal y el secundario, intercambiar (X) y negro y blanco (D);
  - el botón «Máscara rápida»;
  - dos deslizadores verticales: tamaño y opacidad.
- **Panel lateral:**
  - el color: cuadro de saturación y brillo, barra de tono, hexadecimal, 8 colores recientes y 16 colores base.
    Mantener uno lo deja como color secundario;
  - tres pestañas: **Capas**, **Pinceles** e **Historia**. Historia muestra todos los pasos desde «Estado inicial»;
    tocar uno vuelve a él, hacia atrás o hacia adelante.

### 6.3 Herramientas (con su tecla)

1. **Mover** (V) y **Transformación libre** (Ctrl+T): mantener la proporción; las flechas mueven 1 px, y con Mayús
   10 px.
2. **Marco rectangular** y **Marco elíptico** (M).
3. **Lazo** y **Lazo poligonal** (L).
4. **Varita mágica** (W): tolerancia, contiguo, todas las capas.
5. **Recortar** (C): proporción; Intro aplica; Restablecer.
6. **Cuentagotas** (I): todas las capas o la capa actual, tamaño de la muestra.
7. **Pincel corrector puntual** (J) y **Tampón de clonar** (S): alineado, todas las capas; el botón del lápiz fija
   el origen.
8. **Pincel**, **Pluma G**, **Lápiz**, **Rotulador**, **Aerógrafo** y **Sustitución de color** (B).
9. **Borrador** y **Borrador mágico** (E). El mágico tiene tolerancia, contiguo, todas las capas y opacidad.
10. **Degradado** y **Bote de pintura** (G).
    - Degradado: lineal, radial, angular o reflejado; principal → secundario, principal → transparente o negro →
      blanco; invertir, opacidad y modo.
    - Bote: tolerancia, contiguo, todas las capas, expandir y opacidad.
11. **Desenfocar**, **Enfocar** y **Difuminar**.
12. **Sobreexponer**, **Subexponer** y **Esponja** (O).
13. **Texto** (T).
14. **Formas** (U): Rectángulo, Elipse, Línea, Polígono y Vértices.
15. **Mano** (H) y **Girar la vista** (R): gira de 15° en 15°; Restablecer el giro; Voltear la vista.
16. **Zoom** (Z): tocar acerca; arrastrar a los lados hace un zoom continuo; Acercar, Alejar y Ajustar.

### 6.4 Pinceles

- Cada herramienta de pintura recuerda sus ajustes: tamaño (1 a 500 px), opacidad, dureza, flujo, suavizado,
  presión → tamaño, presión → opacidad, tamaño mínimo, separación, modo de fusión (Normal, Detrás y los 16 modos) y
  el pincel de la biblioteca que usa.
- Sustitución de color pinta en modo Color, Tono, Saturación o Luminosidad. La Esponja satura o desatura.
- **Simetría:** un espejo de izquierda a derecha para pintar, borrar, difuminar y retocar (en la barra de opciones o
  en Vista › Simetría).
- **Biblioteca de pinceles** (la pestaña Pinceles, o el botón del pincel en la barra de opciones): buscar pinceles e
  «Importar .abr» (o un .zip que los traiga).
- El importador de .abr lee por partes archivos de cualquier tamaño (también zip64), es tan tolerante como el de la
  versión tablet y da los mismos avisos claros.

### 6.5 Rueda de color y menú radial

- **Rueda de color** (toque con cuatro dedos):
  - muestras con tonos y claridades parejos (OKLCH), en familias de tono en el sentido del reloj: de más a menos
    saturadas, y de oscuro (adentro) a claro (afuera);
  - grises neutros, tintados, cálidos y fríos;
  - un anillo interior con la paleta elegida, blanco, negro y los colores recientes;
  - un anillo de herramientas (hasta 12; la activa va marcada en naranja; con el S Pen encima se ve su nombre);
  - en el centro, el color actual y el anterior;
  - deslizadores en anillo de HSL y RGB;
  - tocar un color lo elige (con un saltito); mantenerlo lo deja como secundario;
  - se gira con el dedo, se pellizca para cambiar su tamaño, y se abre y se cierra con animación;
  - se abre donde se tocó, pero entera. Mientras no se elija un tamaño, es el más grande que se ve entero.
  - En Archivo › Ajustes de gestos: Tamaño, Separación (el espacio entre el centro y los colores), «Herramientas de
    la rueda…» y «Probar la rueda de color».
- **Menú radial:**
  - herramientas, pinceles, colores, paletas y comandos a mano;
  - se toca un espacio, o se desliza el dedo o el lápiz hasta él y se suelta;
  - se configura desde su centro o en Archivo › Menú radial…;
  - por defecto: Pincel, Borrador, Cuentagotas, Lazo, Mover, la paleta de recientes, la paleta básica y Capa nueva;
  - los colores recientes se pueden guardar como paleta.

### 6.6 Menús

- **Archivo:** Inicio; Nuevo… (Ctrl+N); Abrir imagen… (Ctrl+O); Mis dibujos…; Colocar imagen como capa…; Guardar
  ahora (Ctrl+S); Cambiar nombre…; Exportar como… (Mayús+Ctrl+S); Guardar proyecto (.trazo); Abrir proyecto (.trazo)…; Abrir en la
  versión tablet; Instalar Trazo como app… (solo en el navegador); Ajustes del S Pen… (Ctrl+K); Ajustes de
  gestos…; Menú radial….
- **Edición:** Deshacer (Ctrl+Z); Rehacer (Mayús+Ctrl+Z); Cortar (Ctrl+X); Copiar (Ctrl+C); Copiar combinado
  (Mayús+Ctrl+C); Pegar (Ctrl+V); Borrar (Supr); Rellenar…; Rellenar según el contenido; Contornear…;
  Transformación libre (Ctrl+T); Voltear capa en horizontal o en vertical; Girar capa 90° a la derecha, 90° a la
  izquierda o 180°.
- **Imagen:** Brillo/Contraste…; Niveles… (Ctrl+L); Curvas… (Ctrl+M); Tono/Saturación… (Ctrl+U); Equilibrio de
  color… (Ctrl+B); Blanco y negro… (Mayús+Ctrl+U); Filtro de fotografía…; Invertir (Ctrl+I); Umbral…;
  Posterizar…; Tono automático (Mayús+Ctrl+L); Contraste automático (Alt+Mayús+Ctrl+L); Tamaño de imagen…
  (Alt+Ctrl+I); Resolución (ppp)…; Tamaño de lienzo… (Alt+Ctrl+C); Girar lienzo 90° a la derecha, 90° a la
  izquierda o 180°; Voltear lienzo en horizontal o en vertical; Recortar a la selección; Quitar bordes
  transparentes.
- **Capa:** Nueva capa (Mayús+Ctrl+N); Nueva capa 3D; Duplicar capa; Borrar capa; Cambiar nombre…; Capa vía copiar
  (Ctrl+J); Capa vía cortar (Mayús+Ctrl+J); la máscara de capa (Mostrar todo, Ocultar todo, Revelar la selección,
  Pintar la máscara, Desactivar máscara, Invertir máscara, Aplicar máscara, Eliminar máscara); Estilo de capa…;
  Máscara de recorte (Alt+Ctrl+G); Bloquear transparencia; Editar en 3D; Exportar modelo 3D (.glb); Rasterizar
  capa; Traer al frente (Mayús+Ctrl+]); Subir (Ctrl+]); Bajar (Ctrl+[); Enviar al fondo (Mayús+Ctrl+[); Combinar
  hacia abajo (Ctrl+E); Combinar visibles (Mayús+Ctrl+E); Acoplar imagen.
- **Selección:** Todo (Ctrl+A); Deseleccionar (Ctrl+D); Volver a seleccionar (Mayús+Ctrl+D); Invertir
  (Mayús+Ctrl+I); Cargar desde la capa; Cargar desde la máscara; Expandir…; Contraer…; Borde…; Suavizar…; Calar…;
  Modo máscara rápida (Q).
- **Filtro:** Desenfoque gaussiano…; Desenfoque de movimiento…; Máscara de enfoque…; Enfocar; Relieve…; Hallar
  bordes; Solarizar; Ruido…; Mosaico…; Remolino…; Nubes; Viñeta….
- **Vista:** Acercar (Ctrl++); Alejar (Ctrl+−); Ajustar a la pantalla (Ctrl+0); Tamaño real (100 %) (Ctrl+1);
  Restablecer el giro; Voltear la vista (F); Cuadrícula (Ctrl+'); Simetría; Panel de color y capas; Pantalla completa;
  Menú radial.
- **Ayuda:** Gestos y atajos… (por temas); Instalar en la tableta…; Acerca de Trazo.

### 6.7 Capas, máscaras y estilos

- Botones del panel de capas: nueva capa, duplicar, agregar máscara, estilo de capa, combinar con la de abajo, entre
  otros.
- Arrastrar una miniatura cambia el orden. Tocar dos veces el nombre lo cambia.
- Cada capa: opacidad, modo de fusión, mostrar u ocultar, máscara de recorte y bloquear transparencia.
- **Máscaras de capa:** toca la miniatura negra de la máscara para pintarla (negro oculta, blanco muestra). Se
  pueden desactivar, invertir, aplicar, eliminar y cargar como selección.
- **Estilo de capa,** que se ve en vivo mientras se ajusta:
  - Sombra paralela: color, opacidad, ángulo, distancia y desenfoque;
  - Resplandor exterior: color, opacidad y tamaño;
  - Trazo: color y grosor;
  - Superposición de color: color y opacidad.

### 6.8 Selecciones

- Modo de cada selección nueva: Nueva, Sumar, Restar o Cruzar.
- Herramientas: marco rectangular o elíptico, lazo, lazo poligonal y varita mágica.
- **Máscara rápida** (Q): pinta la selección; blanco suma y negro quita, y lo rojo no está seleccionado.
- Después: expandir, contraer, borde, suavizar, calar, invertir, volver a seleccionar, cargar desde la capa o desde
  la máscara, recortar a la selección, rellenar, contornear y rellenar según el contenido.

### 6.9 Formas rápidas y Vértices

- **Formas rápidas:** al terminar un trazo, deja el lápiz quieto un momento y se vuelve una línea, un arco, una
  polilínea, una elipse, un triángulo, un rectángulo, un cuadrilátero o un polígono.
  - Sin soltar, mueve el lápiz para girarla o cambiar su tamaño.
  - Apoya un dedo en la pantalla (o aprieta Mayús) para la versión perfecta: círculo, cuadrado, triángulo
    equilátero o polígono regular; las líneas quedan en ángulos de 15°. Mientras el dedo sigue apoyado, gira de 15°
    en 15°.
  - La espera se cambia en Ajustes de gestos, y se apagan con «Formas» en la barra de opciones.
- **Editar una forma:** al soltar sale «Elipse creada · Editar forma» (o se ven sus puntos enseguida, si así se
  elige en Ajustes de gestos).
  - Aparecen sus puntos azules y una barra con los tipos a los que puede pasar (Elipse o Círculo; Cuadrilátero,
    Rectángulo o Cuadrado; Línea, Arco o Polilínea…) y sus acciones.
  - Arrastrar un punto la ajusta, el borde la escala y el interior la mueve. Mientras arrastras se ve el largo y el
    ángulo, o el tamaño.
  - Con un dedo apoyado, o con «15°» encendido, los ángulos van de 15° en 15°.
  - En las formas de vértices: el «+» de cada lado agrega un vértice; elegir un vértice y tocar «Quitar punto» (o
    Supr) lo quita; «Curva» une los vértices con una curva suave; «Cerrar» o «Abrir» unen o separan el último con el
    primero.
  - «Listo», Intro o tocar fuera la dejan; Esc, la papelera o deshacer la descartan; «Trazo libre» vuelve al trazo
    original.
  - Lo que dibujan las herramientas de forma (U) también queda editable.
- **Vértices (U):**
  - toca el lienzo para poner un vértice tras otro, unidos con rectas (o con una curva, si «Curva» está encendida);
  - toca el primero para cerrar la forma, o toca dos veces el último (o «Terminar») para dejarla abierta;
  - deshacer quita el último vértice, y con un dedo apoyado los lados van de 15° en 15°;
  - pinta con el último pincel que usaste en la capa actual, o como forma con relleno y contorno en una capa nueva;
  - al terminar, queda para editarla.
- **Opciones de las formas:** relleno, contorno, grosor, radio de las esquinas, cantidad de lados y proporción fija.

### 6.10 Texto

- La herramienta Texto (T) escribe sobre el lienzo. La capa de texto sigue editable («Editar texto»,
  «Borrar texto»), y «Rasterizar capa» la vuelve imagen.
- Fuentes: Figtree, Bebas Neue, Anton, Bangers, Pacifico, Caveat, Playfair Display, Merriweather y Roboto Mono, con
  licencia SIL Open Font License 1.1. Tamaño, negrita, cursiva y alineación.

### 6.11 Dibujo 3D

- Se empieza con «Dibujo 3D» en el inicio o con Capa › Nueva capa 3D. Hace falta WebGL 2.
- **Herramientas:** Dibujar en 3D (B), Borrar trazos (E), Girar la vista (R) y Mover la vista (H).
- **Vistas:** Frente, Lado, Arriba y 3/4 (teclas 1 a 4); Centrar los trazos (F); Girar sola; Ver las capas de abajo.
- **El trazo:** Tubo (redondo, con volumen), Cinta (plano) o Línea (grosor parejo, sin sombra); tamaño; grosor con
  la presión del S Pen.
- **Dónde se dibuja:** el plano Pantalla, Frente, Lado o Piso, con su profundidad.
  - «Imán»: si empiezas sobre un trazo, el nuevo sale desde ese punto.
  - «Simetría»: refleja cada trazo de izquierda a derecha.
  - Las formas rápidas también funcionan en 3D.
- **Gestos:** con el S Pen, un dedo gira la vista y dos dedos la mueven y la acercan. Si dibujas con el dedo, dos
  dedos giran y tres mueven. El botón del lápiz gira la vista; con «Borrar» borra trazos, y con «Mover la vista» la mueve.
- «Listo» (Intro) pasa la vista a la capa; «Cancelar» descarta lo hecho en esa sesión. El botón 3D de la capa, o
  Capa › Editar en 3D, la vuelve a abrir.
- El modelo se descarga como **.glb** (botón de la vista 3D o Capa › Exportar modelo 3D).

### 6.12 S Pen, mano y gestos

- **Ajustes del S Pen:**
  - botón del lápiz: lo mismo que en la versión tablet (5.16), y además Menú radial (en la versión tablet abre la rueda de color).
    «Capas» abre aquí el panel de color y capas. Con el tampón de clonar, el botón siempre fija el origen;
  - con el dedo: Automático, Dibujar, o Mover y hacer zoom;
  - la presión: de suave a firme;
  - la mano: Ignorarla (normal), Ignorarla (estricto) o No ignorarla;
  - con qué mano dibujas: la derecha o la izquierda;
  - una zona de prueba: apoya la mano y toca con los dedos; verde se usa y rojo se ignora.
  - Con el S Pen en uso, Trazo ignora los contactos grandes (la palma) y los que caen junto al lápiz, del lado de tu
    mano. Si la mano deja una marca justo antes de que apoyes el lápiz, se borra sola.
- **Ajustes de gestos** (cada uno se elige):
  - toque con dos dedos (deshacer), con tres (rehacer) y con cuatro (rueda de color);
  - mantener un dedo quieto (nada, cuentagotas bajo el dedo, menú radial…);
  - botón del lápiz: el mismo ajuste de Ajustes del S Pen;
  - las acciones posibles: Deshacer, Rehacer, Menú radial, Rueda de color, Cuentagotas, Pincel o borrador,
    Intercambiar colores, Elegir pincel, Capa nueva, Panel de color y capas, Ajustar a la pantalla, Voltear la vista y
    Pantalla completa;
  - también la rueda de color, las formas rápidas, «Configurar el menú radial…» y «Restablecer».
- Pellizcar con dos dedos siempre mueve, gira y hace zoom.

### 6.13 Atajos de teclado

- **Herramientas:** V mover · M marco · L lazo · W varita · C recortar · I cuentagotas · J corrector · S tampón ·
  B pincel · E borrador · G degradado · O sobreexponer · T texto · U formas · H mano · R girar la vista · Z zoom.
  Mayús + letra cambia dentro del grupo.
- **Otros:** X intercambia colores · D negro y blanco · [ y ] tamaño · 1 a 0 opacidad · espacio + arrastrar mueve la
  vista · Q máscara rápida · F voltear la vista.
- Y los de cada menú (Ctrl+Z, Ctrl+T, Ctrl+J, Ctrl+D, Mayús+Ctrl+I, Ctrl+L, Ctrl+M, Ctrl+U…).

### 6.14 Guardar y exportar

- Guardado automático en su galería («Mis dibujos») y «Guardar ahora» (Ctrl+S). Si quedó un dibujo abierto, al
  volver sigue ahí.
- Si un dibujo no se puede leer entero, se abre una copia y el original no se toca. Si no se puede guardar, se reintenta
  y se pregunta antes de dejarlo.
- **Exportar imagen:**
  - PNG (con transparencia), JPG o WebP, con su calidad;
  - tamaño: 25 %, 50 %, 100 % o 200 %;
  - fondo transparente;
  - PNG y JPG guardan la resolución en ppp y dicen cuánto mide en papel (WebP no la guarda);
  - «Guardar» lo deja en Imágenes › Trazo y «Compartir» lo manda a otra app.
- **Proyecto .trazo:** se guarda en Descargas › Trazo. Se escribe y se lee por partes, capa por capa.
- **Modelo 3D:** .glb.

## 7. Formatos de archivo

| Formato | Versión tablet | Versión completa |
|---|---|---|
| .trazo (proyecto de Trazo: JSON con cada capa en PNG) | Abre y guarda | Abre y guarda |
| PNG | Exporta; abre como dibujo nuevo o inserta como foto | Exporta (con transparencia y ppp); abre o coloca como capa |
| JPG | Exporta; abre | Exporta (con calidad y ppp); abre |
| WebP y otras imágenes | Abre | Exporta WebP; abre |
| PSD | Exporta con capas: nombre, opacidad, modo de fusión, visibilidad, recorte, bloqueo alfa, máscara y la imagen combinada | No (avisa que es un dibujo y no pinceles) |
| .abr (pinceles de Photoshop) | Importa | Importa |
| .zip con .abr | Importa | Importa |
| .trazopincel (pincel de Trazo) | Importa y comparte | Se abre en la versión tablet |
| .glb (modelo 3D) | No | Exporta |
| .rar, .7z | Avisa que hay que descomprimirlo | Avisa que hay que descomprimirlo |

- El .trazo guarda nombre, ancho, alto, resolución y cada capa (nombre, opacidad, visibilidad, modo, máscara). Los
  datos que la versión tablet no usa (estilos de capa, 3D, texto editable) se conservan al abrir y guardar, para no
  perderlos.
- Al pasar de una versión a la otra lleva además un campo `passes`, «id:marca,marca…», una marca por cada vez que pasó con
  cambios: con ellas cada versión sabe si el que llega es el que ya tiene, uno más nuevo o uno que cambió por su lado. Los .trazo
  que se exportan no lo llevan, y al abrir uno a mano se ignora.

## 8. Sin límites al importar

- No hay tope de tamaño ni de cantidad: el límite es el espacio libre y la memoria de la tableta.
- **Versión tablet:**
  - sin el tope de 1,5 GB para .abr y .zip;
  - sin el tope de 300 capas por proyecto;
  - sin tope de tamaño para las puntas y texturas de un .trazopincel (las muy grandes se achican al leerlas);
  - las imágenes se leen desde una copia y se achican si hace falta;
  - los .trazo se leen y se escriben capa por capa.
- **Versión completa:** sin el tope de 256 MB por archivo de pinceles, sin el de 3000 pinceles por archivo y sin el de
  300 capas; también zip64.
- Probado en las dos versiones con un .abr de 269 MB (suelto y dentro de un .zip) y con un proyecto de 191 MB.
- Si falta espacio o memoria, lo dice: «No hay espacio en la tableta…», «No hay memoria suficiente…».

## 9. Privacidad y datos

- Todo se guarda en la tableta. Nada sale de ahí, salvo lo que exportes o compartas.
- Sin anuncios, sin analítica, sin cuentas. Las dos versiones funcionan sin conexión; la versión completa se sirve
  desde la propia app.

## 10. Lo que todavía no tiene

- Grabar el proceso (video del dibujo) ni animación.
- Licuar en la versión completa (la versión tablet sí lo tiene).
- En la versión tablet: clonar y corregir (la versión completa sí tiene el tampón de clonar y el pincel corrector),
  texto editable después de ponerlo, estilos de capa, 3D, crear o pintar máscaras de capa (se conservan y se ven;
  se editan en la versión completa) e histograma en Curvas.
- Importar pinceles .brush o .brushset de otras apps (sí .abr y .trazopincel).
- Abrir archivos PSD (la versión tablet solo los exporta).
- Una galería común: cada versión tiene la suya (un dibujo que pasa de una a la otra es el mismo en las dos).
- No se probó en una tableta real ni con pinceles reales de Photoshop. Las pruebas son automáticas, y la app se usó en tabletas
  virtuales: con Android 10 (las dos versiones) y, la 2.8, con Android 14 (la versión tablet).

## 11. Si vas a programar

- Mantén el paquete `io.github.arcangel221001wq.trazo2`, el nombre «Trazo 2» y el mismo certificado de firma, para que
  cada versión se instale encima de la anterior sin perder dibujos. Sube versionCode y versionName en
  `app/build.gradle.kts`.
- Nunca subas al repositorio llaves de firma, contraseñas ni secretos.
- El .trazo debe seguir sirviendo en las dos direcciones. Conserva los datos que una versión no use, para que la otra
  no los pierda.
- La versión completa es `trazo-rueda-color/index.html`, y la compilación la copia a la app. No cambies los nombres
  de los métodos del puente «TrazoAndroid» (`version`, `setImmersive`, `setEditor`, `soltar`, `modo`, `volver`,
  `color`, `boton`, `begin`, `chunk`, `end`, `abort`): la página los usa, y las reglas de `proguard-rules.pro` hacen que R8 los conserve.
- Corre las pruebas del motor, de la app y de la versión completa antes de entregar, y mira las capturas de
  `app/build/ui-shots`. Cada error corregido tiene su prueba: si cambias algo y una falla, el error volvió.
- Una pantalla nueva tiene que cumplir las reglas de la interfaz (sección 2): agrégala al recorrido de `RevisionTest.kt`.
- Respeta las reglas de marca de la sección 2 y escribe la interfaz en español.
- Di con claridad lo que no se pudo probar en una tableta real.

## 12. Lo que necesito

[Escribe aquí tu pedido. Por ejemplo: «Agrega clonar y corregir a la versión tablet», «Escribe el manual de usuario de las dos
versiones», «Escribe la ficha para la tienda de apps», «Prepara un plan de pruebas para hacer en la tableta».]
