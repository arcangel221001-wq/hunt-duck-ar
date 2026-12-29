# Trazo 2 (nativo)

Trazo reescrito como app nativa de Android, para que dibujar sea fluido en la tableta con S Pen. Desde la 2.7 trae
**dos versiones en la misma app**: la **versión tablet** (la nativa) y la **versión completa** (la de fotos, 3D,
texto, filtros y selecciones), y se pasa de una a otra sin salir, también desde el lienzo y con el mismo dibujo.

- **Kotlin**, con el lienzo dibujado en la **GPU (OpenGL ES 3)** en su propio hilo, sincronizado con la pantalla.
- El S Pen llega con **todas sus muestras intermedias**, sin esperar al cuadro, y con la **predicción de movimiento** del sistema.
- La interfaz es **Jetpack Compose**: un estudio de dibujo para tableta, con íconos, nombres y colores propios de Trazo (grafito y naranja).
- Paquete `io.github.arcangel221001wq.trazo2`, nombre «Trazo 2». La app «Trazo» de antes (la web sola) ya no hace
  falta: su versión completa viene dentro (ver abajo cómo pasar los dibujos).
- La 2.11 se instala **encima de la 2.10 y de cualquier Trazo 2 anterior** (firmada con el mismo certificado) y conserva los
  dibujos y los pinceles propios.

> **Importante:** esta versión se compiló y se probó en la computadora y en dos tabletas Android **virtuales**. No se probó en
> una tableta real ni con pinceles reales de Photoshop: falta ver allí la presión y el botón del S Pen, la palma y la rapidez.
> Las pruebas son:
> - **el motor, 128 pruebas** en una GPU por software (Mesa llvmpipe): una por cada error corregido; acciones al azar en las
>   que deshacer todo tiene que devolver el principio y rehacer, el final (también con la memoria de la GPU casi llena); y un
>   control que detiene la prueba si se usa mal OpenGL;
> - **la app, 250 pruebas:** el lápiz y su botón, los dedos, los gestos, las herramientas y los menús, dibujando de verdad con esa misma
>   GPU; y lo que puede salir mal: quedarse sin espacio, un guardado a medias, una capa dañada, que Android cierre la app o
>   reinicie la GPU, que otra app mande un archivo mientras dibujas;
> - **la versión completa, 196 pruebas** en Chromium, 332 escenas comparadas con la 2.7 y acciones al azar
>   (`../trazo-rueda-color/pruebas/LEEME.md`);
> - **ir y volver de una versión a la otra,** desde los dos lados: con cambios, sin cambios, cambiado en las dos, borrado en una,
>   dañado, sin espacio, tocando el botón dos veces o «Atrás» mientras pasa;
> - **el motor contra el de la 2.7:** 882 imágenes (853 idénticas; las demás son errores corregidos o redondeos de 1 a 3
>   niveles). Se comparó con la 2.8, y desde entonces no cambió;
> - la lectura de pinceles de Photoshop (.abr), comparada campo por campo y píxel por píxel con otro lector de código
>   abierto (ag-psd), con archivos .abr de prueba de cada versión del formato hechos para eso (`engine/src/test/abr-fixtures`),
>   y con archivos cortados o dañados al azar;
> - el .trazo entre las dos versiones, en los dos sentidos, y los dibujos tal como los guardaba la 2.7, abiertos y vueltos a
>   guardar con la 2.8;
> - **la interfaz de la versión tablet, pantalla por pantalla:** 73 pantallas (paneles, barras, cuadros y menús) en ocho ventanas
>   (acostada, en vertical, en media pantalla y en un tercio; oscura y clara; con la letra normal y al 130 %). En cada una, todo
>   lo que se toca mide lo suficiente, se ve entero, dice cómo se llama y no pisa a otro botón, y todos los textos se leen bien
>   sobre su fondo, sin cortarse; y cada deslizador y cada interruptor enseña lo que se elige con él. Lo mismo, en la versión
>   completa, en tres ventanas;
> - archivos grandes, en las dos versiones, con la 2.8: un .abr de 269 MB (solo y dentro de un .zip) y un proyecto de 191 MB (en
>   la versión tablet, con 512 MB de memoria);
> - **Android 10 virtual,** con la app reducida como se entrega. Con la 2.11: instalarla encima de la 2.10 sin perder dibujos, y el
>   botón del lápiz en las dos versiones, al tocar y sin tocar la pantalla, con los avisos que manda una Samsung (Android 13 o
>   anterior) y con los que arma Android para un lápiz conectado; elegir lo que hace en una versión y encontrarlo elegido en la otra.
>   Con la 2.10: instalarla encima de la 2.9 sin perder dibujos; dibujar con lápiz; foto en una capa, un ajuste, capas, PNG, JPG,
>   PSD, .trazo y compartir; los nombres de los botones, la rueda de color, los cuadros y los paneles con el teclado en pantalla, el
>   texto, mover y agrandar algo pequeño, la pantalla completa y la interfaz clara; la versión completa (WebView 113): dibujar, sus
>   listas y sus menús, el código de color con el teclado; ir y volver entre las dos con el mismo dibujo, el mismo color y la
>   pantalla completa; y cerrarla de golpe y volver a abrirla.
>   Con la 2.8 y la 2.9, además: licuar, la cámara, la tableta en vertical, media pantalla y un tercio, la letra grande, y en la
>   versión completa el 3D, importar pinceles y exportar;
> - **Android 14 virtual,** con la 2.8: la versión tablet (dibujar, licuar, alto rendimiento, pantalla completa, PNG, cerrar y
>   volver); y con la 2.11, instalarla encima sin perder el dibujo, y en la versión tablet el botón del lápiz: elegir lo que hace,
>   probarlo en sus ajustes y usarlo, al tocar y sin tocar la pantalla. La versión completa no se pudo ver ahí: el WebView de ese
>   emulador se cierra con cualquier página.

## Novedades de la 2.11: el botón del lápiz hace lo que tú elijas

- **Dónde se elige:** en **«Ajustes del S Pen»**, lo primero de todo. En la versión tablet, en Acciones → Preferencias; en la
  completa, en Archivo. Lo que elijas en una vale en la otra.
- **Mientras lo aprietas:** Cuentagotas (como hasta ahora), Borrar, Difuminar, Mover la vista o Nada. Al soltarlo sigues con tu
  herramienta: no hay que volver a elegirla.
- **Cada vez que lo aprietas:** Deshacer, Rehacer, Rueda de color (se abre en la punta del lápiz), Pincel o borrador, Intercambiar
  colores, Elegir pincel, Capas o Ajustar a la pantalla. En la versión completa, también Menú radial. Se hacen al tocar con el
  botón apretado (y ese toque no dibuja), o al apretarlo y soltarlo con el lápiz cerca de la pantalla, sin tocarla.
- **Se puede probar ahí mismo:** una línea se enciende cuando Trazo nota que lo aprietas.
- **Ahora el botón responde en más tabletas y en las dos versiones.** Las Samsung con Android 13 o anterior mandan los toques con el
  botón apretado de una forma propia, y Trazo no los entendía: no pasaba nada. En la versión completa el botón no llegaba nunca,
  porque el navegador que lleva dentro se lo quedaba.
- **En 3D,** el botón gira la vista; con «Borrar» borra trazos, con «Mover la vista» la mueve, y con «Pincel o borrador» cambia
  entre dibujar y borrar sin salir del 3D.
- Con el tampón de clonar (versión completa), el botón siempre fija el origen, como antes.
- Si al apretarlo sin tocar la pantalla se abre un menú de la tableta, se apaga en los ajustes de la tableta, en la parte del S Pen.
- Con un teclado conectado, el marco blanco que dice en qué botón estás se ve entero también en las opciones que tienen borde.

## Novedades de la 2.10: más fácil de ver, de tocar y de entender

Se revisó la interfaz de las dos versiones, pantalla por pantalla, como lo haría un profesional de UX y UI, y se corrigió lo que
se encontró. Las funciones, los dibujos, los pinceles y los archivos son los mismos.

### En las dos versiones

- **Se lee mejor.** El texto sobre el naranja ahora es oscuro (en blanco costaba leerlo), los grises y los rojos tienen más
  contraste, también con la interfaz clara, y no quedan letras diminutas.
- **Se toca mejor.** Botones, deslizadores y casillas son más grandes, y todo se aclara mientras lo aprietas.
- **¿Qué hace este botón?** Mantenlo apretado, o acércale el S Pen sin tocarlo, y sale su nombre. Así no hace nada más.
- **La rueda de color se ve entera.** Con la tableta acostada quedaba cortada arriba y abajo. Mientras no le elijas un tamaño, es
  la más grande que cabe, y si la abres junto a un borde se corre lo que haga falta. El tamaño que hayas elegido se respeta.
- **El teclado no tapa lo que escribes.** Los cuadros y los paneles se acomodan arriba de él, con sus botones a la vista. Un
  nombre se escribe de una vez: el cuadro se abre con el cursor puesto y el nombre elegido, y la tecla ✓ lo guarda.
- **Lo pequeño también se puede mover y cambiar de tamaño.** Antes, al transformar algo de unos milímetros, los puntos quedaban
  uno encima del otro. Ahora el marco se abre para que quepa el dedo, y si lo agarras cerca del centro, se mueve. Lo mismo, con
  las formas. Nada salta al agarrarlo.
- **Es una sola app:** al pasar de una versión a la otra sigues con el mismo color y con la pantalla completa como estaba.
- **En pantalla completa, nada se mueve** al abrir un cuadro, un menú o el teclado.
- **La ayuda va por temas:** toca uno para leerlo.
- **Los botones que terminan** («Listo», «Aplicar», «Crear») están siempre a la vista, a la derecha. Los que borran para siempre
  van en rojo.

### Versión tablet

- **Al deslizar una lista ya no cambias valores sin querer.** Antes, si el dedo pasaba sobre un deslizador (en el editor de
  pinceles, por ejemplo), lo movía. Ahora hay que ir hacia los lados, o tocarlo.
- **Las listas que siguen se desvanecen en el borde**, para que se note que hay más.
- **Lo que está elegido se marca igual en toda la app,** y las opciones y el modo de una capa dicen arriba de qué capa son.
- **El nombre del dibujo se cambia también desde el lienzo:** toca el nombre, en la barra de arriba, o usa Acciones → Lienzo →
  «Cambiar el nombre del dibujo». Antes, solo en la galería.
- **«Nuevo dibujo»:** primero van las medidas y después los «Tamaños listos».
- **«Agregar texto»** muestra lo que escribes como va a quedar: con su letra (también la condensada, la negrita y la cursiva) y a la
  izquierda, al centro o a la derecha. Cada letra se elige viéndola.
- **La interfaz clara es clara entera:** también lo que rodea al papel, que seguía casi negro. Y la hora y la batería se leen (eran
  blancas sobre un fondo casi blanco).
- **Un PSD con el mismo nombre que otro** se guarda como «dibujo (1).psd». En Android 10 quedaba «dibujo.psd (1)», y otras apps no
  lo reconocían.
- **Ajustes:** «Restablecer» deja el ajuste como al empezar, sin salir de él.
- **Ajustes de gestos y de la rueda:** también tiene «Restablecer».
- **Preferencias** va por temas: la interfaz, los paneles fijos, el lápiz y los gestos, y el rendimiento.
- **Cada cosa se llama igual en todos lados y dice qué hace:** «Agregar» (antes, a veces «Añadir»), «Voltear» (antes «Reflejar H»
  y «Reflejar V»), «Suavizar» (antes «Bilineal» y «Vecino»), «Bote de pintura» (antes «Relleno»), «Difuminar» (en la rueda decía
  «Dedo»), «Estirar el dibujo al tamaño nuevo» (antes «Remuestrear»), «Ancho ↔ alto» (antes «Girar»), «Cerrar forma» y «Abrir
  forma», «Quitar vértice».
- **En una ventana angosta o con la letra grande** nada se corta ni se pisa: la barra lateral se corre si la barra de una forma la
  taparía, y «+», «Listo» y «Aplicar» quedan siempre a la vista.

### Versión completa

- **La barra de opciones** deja siempre a la vista la herramienta y sus acciones («Cancelar», «Aplicar»…). Si lo del medio no
  cabe, una flecha lleva a lo que sigue.
- **Los cuadros** ya no dejan sus botones fuera de la pantalla, y lo de atrás no recibe toques mientras están abiertos.
- **Los menús, la lista de cada grupo de herramientas y el panel de color y capas** caben enteros en la ventana.
- **Las listas para elegir** (el modo, la letra, las unidades…) son de la app: grafito, con lo elegido marcado y cada letra con su
  forma. Antes eran las blancas del sistema, y «Atrás» no las cerraba.
- **Cerrar un menú o una lista tocando el lienzo** ya no deja un punto en el dibujo.
- **Recortar:** el marco no salta al agarrar un borde o una esquina.
- **Mientras se abre** dice «Abriendo…», y no deja la pantalla vacía.
- **Eliminar un grupo de pinceles** pregunta antes, y el botón va en rojo.
- Los nombres son los mismos que en la versión tablet: «Difuminar» (antes «Dedo»), «Girar la vista», «Voltear la vista», «Ruido». Lo
  que ya tenías en el menú radial sigue ahí.
- **Desenfocar, enfocar y la esponja** siguen al lápiz sin atrasarse: trabajan solo la zona del pincel.
- El nombre del dibujo se cambia también en Archivo → «Cambiar nombre…», y al transformar se ven las medidas desde el principio.

## Novedades de la 2.9: un botón en el lienzo para pasar de una versión a la otra

- **Dónde está:** en la barra de arriba, mientras dibujas. En la versión tablet es **«Completa»**, después de Transformar (la
  flecha); en la versión completa es **«Tablet»**, junto al logotipo. En una ventana angosta queda solo el ícono, dos
  flechas.
- **Qué hace:** sigue en la otra versión el dibujo que tienes abierto, y en el mismo botón, allá, vuelves.
- **Es el mismo dibujo.** Antes, cada vez que un dibujo pasaba quedaba una copia nueva en la otra galería. Ahora es el mismo en
  las dos: al volver se actualiza el que ya estaba, y sigues en el mismo lugar del lienzo (zoom y giro).
- **Si no cambiaste nada,** pasa en seguida: se abre el que ya está del otro lado, sin copiarlo otra vez.
- **Nada se pierde al ir y volver:**
  - si cambiaste el dibujo en las dos versiones sin pasarlo, se conservan los dos: un aviso dice cómo se llama el otro
    («Gato (tablet)» o «Gato (completa)»);
  - el que estaba se reemplaza recién cuando el que llega queda guardado entero;
  - si el que llega no se puede leer entero, se abre aparte y no toca al otro;
  - si no se puede pasar (por ejemplo, no queda espacio), avisa por qué y sigues con el dibujo abierto.
- **Deshacer** empieza de nuevo al pasar, igual que cuando sales de un dibujo y lo vuelves a abrir.
- Siguen estando «Abrir este dibujo en la versión completa» (Acciones → Compartir) y «Abrir en la versión tablet» (Archivo), que
  ahora hacen lo mismo que el botón. Lo que abres a mano con «Importar» o «Abrir proyecto (.trazo)» es siempre un dibujo nuevo.

## Novedades de la 2.8: licuar, y todo el código rehecho

### Licuar (versión tablet)

- **Dónde está:** la varita → **Licuar**. Deforma la capa activa, o solo lo seleccionado, como si la pintura estuviera fresca.
- **Qué hace el pincel:** **Empujar**, **Inflar**, **Encoger**, **Remolino** (con «Al revés») y **Restaurar**, que devuelve lo
  que tocas a como estaba. Con más presión, más efecto; con el lápiz quieto, sigue (menos al empujar).
- **Tamaño** (10 a 1000 px) y **Fuerza:** abajo, y también en la barra lateral. El tamaño se ve sobre el lienzo al elegirlo.
- **Deshacer** quita un trazo a la vez; «Restablecer» deja la capa como al principio, y «Listo» lo aplica como un solo paso.
- La goma del lápiz restaura. Con la simetría, deforma todos los lados. Con el bloqueo alfa, se mueve el color y la silueta
  queda igual.
- El color sale siempre de la capa original: por más que insistas, no se va poniendo borrosa.

### El código, de nuevo

Se volvió a escribir la app entera, buscando errores: el motor, la versión tablet y la versión completa. Las funciones, los
nombres, los ajustes guardados, los dibujos y los archivos son los mismos. Cada error corregido tiene una prueba para que no
vuelva.

**Errores que podían hacer perder parte de un dibujo:**

- Versión tablet:
  - borrar una capa, volver a abrir el dibujo y seguir dibujando podía dejar **otra** capa vacía;
  - borrar una capa, esperar a que se guardara solo y deshacer: al volver a abrir, la capa estaba vacía;
  - si faltaba espacio o la app se cerraba a mitad de un guardado, podían quedar capas viejas y nuevas mezcladas. Ahora el
    guardado anterior queda entero hasta que el nuevo está completo;
  - una sola capa dañada no dejaba abrir el dibujo. Ahora se abre lo demás, y avisa cuál es;
  - combinar hacia abajo perdía píxeles con capas recortadas, y no respetaba ni las ocultas ni las bloqueadas;
  - difuminar en diagonal borraba partes de la capa;
  - voltear o cambiar el tamaño del lienzo no guardaba las máscaras.
- Versión completa:
  - si la imagen de una capa no se podía leer, el guardado siguiente la perdía para siempre. Ahora se abre una copia y el
    original no se toca;
  - lo que no se pudo guardar por falta de espacio se perdía al cambiar de dibujo. Ahora se reintenta, y avisa;
  - cambiar el tamaño del lienzo mientras se guardaba mezclaba capas de dos tamaños.

**Otros errores corregidos que se notan:**

- Versión tablet: achicar mucho (transformar o cambiar el tamaño) dejaba dientes; las formas con relleno no se repetían con la
  simetría; difuminar metía transparencia desde la orilla del lienzo y no respetaba el bloqueo alfa; al apoyar un segundo dedo,
  una forma o una selección hecha con el dedo quedaba vacía; la palma podía volver «perfecta» una forma; si Android reiniciaba
  la GPU, el lienzo quedaba negro; al volver desde «Recientes» a un archivo que había mandado otra app, se importaba otra vez;
  mientras se leían los dibujos, la galería decía que estaba vacía; al transformar algo que llega al borde de arriba del lienzo
  (como una foto recién insertada), el asa de girar quedaba debajo de la barra: ahora sale por un costado donde se pueda tocar;
  en media pantalla no se podía crear un dibujo (el «+» de la galería quedaba sin ancho), y en ventanas angostas o con paneles
  fijos a los dos lados desaparecían «Listo» y otros botones; con el sistema en árabe o hebreo, las barras se daban vuelta;
  «Foto», en la galería, abría el selector de imágenes en vez de la cámara; en Android 10, la franja del reloj quedaba negra en
  el lienzo, y vacía en pantalla completa (en las dos versiones).
- Versión completa: «Guardar proyecto (.trazo)» dejaba en Descargas un «.trazo.json», y el aviso decía otro nombre; las nueve
  tipografías no venían dentro de la app (sus archivos habían quedado fuera); un ajuste abierto dejaba cambiar la capa por
  detrás; un toque que Android cancelaba (la palma) quedaba pintado; si se perdía el final de un trazo, no se podía volver a
  dibujar; desenfocar, difuminar y los filtros volvían transparentes las orillas; el texto recién escrito podía quedar fuera de
  lo que se exportaba o se pasaba a la versión tablet.

### Lo que cambia al usarla

- **Lo que está a medias también se guarda solo:** si Android cierra la app mientras transformas, ajustas o licúas, al volver
  está como se veía. También sale en lo que exportas.
- Si Android cerró la app en segundo plano, al volver se abre el dibujo en el que estabas.
- Si un dibujo no se puede guardar, Trazo pregunta antes de salir de él.
- **«Atrás»** cierra primero lo que esté abierto: un panel, la herramienta en uso (transformar, licuar o un ajuste, que quedan
  aplicados como con «Listo») o el modo «Seleccionar» de la galería. Antes salía directo del dibujo, o de la app.
- **En una ventana angosta** (media pantalla, un tercio, la tableta en vertical) todo queda a mano: la barra de la galería usa dos
  filas; las de herramientas se deslizan, con ✕ y «Listo» siempre a la vista; las opciones de una capa salen en lugar de la
  lista; y si los paneles fijos no dejan lugar, el dibujo usa todo el ancho y las barras van encima. A pantalla completa se ve
  igual que antes. Con la letra del sistema grande, los nombres usan dos renglones o se achican, en vez de cortarse.
- «Cortar y pegar» es un solo paso de deshacer, y las formas con relleno se repiten con la simetría.
- En la versión completa: pintar sobre un texto es un solo paso de deshacer; los toques de un dedo valen al levantarlo (así un
  gesto de dos dedos no deja manchas); lo que se agrega dentro de un grupo de recorte queda recortado, y lo que se agrega sobre
  su base va encima del grupo.
- La versión completa necesita «Android System WebView» 88 (de 2021) o más nuevo. Con uno más viejo se abría rota, sin lienzo ni
  herramientas; ahora avisa qué pasa, y sigues en la versión tablet con el dibujo abierto.

## Novedades de la 2.7: una app, dos versiones

### Versión tablet y versión completa

- **Versión tablet:** la nativa, hecha para dibujar con el S Pen (rápida, en la GPU).
- **Versión completa:** la de siempre de Trazo, con edición de fotos, 3D, texto, filtros y selecciones. Viene dentro de
  la app y funciona sin conexión.
- **Cambiar de versión:** arriba en la galería, «Tablet | Completa»; en la versión completa, el mismo cambio está en su
  inicio. La app abre en la versión que usaste por última vez.
- **Llevar el dibujo abierto:** con el botón del lienzo (ver la 2.9), o:
  - de la versión tablet a la completa: Acciones → Compartir → «Abrir este dibujo en la versión completa»;
  - de la completa a la versión tablet: Archivo → «Abrir en la versión tablet».
  El dibujo pasa entero (capas, máscaras, opacidad y modos de fusión), como .trazo.
- **Cada versión tiene su galería.** Los dibujos de la app «Trazo» de antes no se pueden leer desde otra app: para
  traerlos, ábrelos allá y usa Archivo → «Guardar proyecto (.trazo)»; después, en «Completa», Archivo → «Abrir
  proyecto (.trazo)» (o ábrelo desde la app de archivos). Cuando los tengas, puedes desinstalar la app de antes.
- **Archivos de otras apps:** lo que se abre o se comparte con Trazo va a la versión que esté abierta (un pincel
  .trazopincel siempre va a la versión tablet). Los .trazo guardados por la versión completa (que Android ve como
  JSON) también se pueden abrir con Trazo desde la app de archivos.
- Lo que la versión completa guarda va a **Imágenes › Trazo** (imágenes) o **Descargas › Trazo** (lo demás), como en
  la app de antes. Si Android cierra la página por falta de memoria, se vuelve a abrir con lo último guardado.

### Sin tope de tamaño ni de cantidad al importar

- **Versión tablet:** se quitaron los topes de 1,5 GB para los .abr y los .zip, de 300 capas al abrir un .trazo, y
  de tamaño para las puntas y texturas de un .trazopincel (las muy grandes se achican al leerlas). Los .trazo se leen y se escriben por partes (capa por
  capa), y las imágenes se leen desde una copia en la tableta, achicadas al leerlas si son más grandes que el lienzo.
  El único límite es el espacio libre (y la memoria de la tableta).
- **Versión completa:** se quitaron los topes de 256 MB por archivo de pinceles, de 3000 pinceles por archivo y de 300
  capas por proyecto. Los .abr y los .zip se leen por partes (también los .zip grandes, «zip64»), y los proyectos
  .trazo se leen y se escriben capa por capa.

## 2.6.1: arreglo al importar pinceles de Photoshop

Al importar un .abr podía salir un error que decía que no era un archivo de Trazo. Ahora:

- **El archivo se reconoce por lo que es, no por el botón.** Un .abr elegido desde «Importar» en la galería (que
  antes solo aceptaba proyectos .trazo) se importa como pinceles, y también uno que llega sin nombre o sin la
  extensión (de la nube o de Descargas). La galería tiene además «Importar» → «Pinceles (.abr o .trazopincel)».
- **El panel de Pinceles fijo y angosto** también tiene el botón de importar.
- **Lector más tolerante:** acepta otras versiones y subversiones del formato con secciones «8BIM», y archivos cuyas
  secciones no vienen alineadas.
- **Más .zip:** con los .abr en carpetas, dentro de otro .zip o con nombres hechos en Windows.
- **Avisos que dicen qué pasa y qué hacer**, en un cuadro en lugar de un mensaje que se va: un .rar o un .7z (hay que
  descomprimirlo primero), un dibujo .psd, una imagen, pinceles de otra app, un archivo dañado o a medio descargar.
- La versión web (Trazo 1.3, en `trazo-rueda-color/`) tiene el mismo arreglo en su «Importar .abr»: el lector más
  tolerante, los .zip y los mismos avisos.

## Novedades de la 2.6: pinceles de Photoshop (.abr)

Trazo abre los pinceles de Photoshop y los convierte en pinceles propios, que pintan en el lienzo como los demás.

- **Cómo importarlos:** en Pinceles, el botón de importar (la flecha hacia abajo) abre un archivo **.abr**, o un
  **.zip** con varios. También se pueden abrir desde la app de archivos o compartirlos con Trazo 2.
- **Cada archivo, su grupo.** Los pinceles quedan en la biblioteca, en un grupo con el nombre del archivo (o uno por
  carpeta, si el archivo trae carpetas), entre «Mis pinceles» y los de Trazo. Si ese nombre ya está, el grupo nuevo
  se llama «… 2». Mantén apretado un grupo (o toca «⋯») para cambiarle el nombre o eliminarlo con sus pinceles.
- **Qué pasa:** la punta (la imagen del pincel, también de 16 bits y volteada si así venía), el tamaño, la
  separación, el ángulo, la redondez y la dureza; el tamaño y la opacidad con la presión del S Pen; la dispersión y
  la cantidad; la variación de tamaño y de ángulo; la textura, que queda como grano propio del pincel (con su escala,
  brillo, contraste e inversión); la opacidad, el flujo y la estabilización; y los pinceles para difuminar.
- **Lo que se aproxima:** lo que Trazo no tiene igual. El pincel doble usa solo la punta principal; la inclinación y
  la rueda del lápiz pasan a la presión; las cerdas usan la punta «Cerdas» de Trazo; la punta que se gasta queda fija;
  el mezclador pinta como un pincel normal; el color dinámico, los bordes húmedos y el aerógrafo no se usan. Al
  terminar, un aviso dice qué se aproximó y en cuántos pinceles. Todo se puede retocar en el editor de pinceles.
- Lee las versiones 1, 2, 6, 7, 9 y 10 del formato, con puntas grandes y archivos de cientos de pinceles: se
  convierten de a uno y las imágenes se guardan en la tableta, no en la memoria; se cargan cuando un pincel las usa.
- **Textura propia en el editor:** la pestaña Grano muestra la textura que vino con el pincel, con «Usar el papel»
  para volver al grano de Trazo, y la escala del grano va de ×0,05 a ×10.
- Un pincel con textura que se comparte como .trazopincel lleva su textura.

## Novedades de la 2.5: modo de aceleración por hardware

Trazo ya dibujaba todo con la GPU (OpenGL ES 3). El modo nuevo exprime más el hardware de la tableta:
**Acciones → Preferencias → Aceleración por hardware → Modo de alto rendimiento**.

- **Pantalla a su frecuencia más alta.** La ventana pide el modo de la pantalla con más Hz (120 Hz en las tabletas que
  lo tienen) y la superficie del lienzo vota por esa frecuencia. Si la pantalla se queda en 60 Hz, en los Ajustes de
  la tableta: Pantalla → Fluidez de movimientos → Adaptable.
- **El procesador al ritmo de la pantalla** (Android 12 o más nuevo): una sesión de rendimiento le dice al sistema
  cuánto tiempo tiene cada cuadro y cuánto tardó, para que suba el ritmo antes de que se pierda un cuadro.
- **Guardar sin pausas.** El guardado automático y las miniaturas se copian de la GPU sin esperarla: la copia va a
  un búfer de la GPU y el hilo de dibujo sigue con sus cuadros; el disco lee los píxeles cuando están.
- Gasta algo más de batería. Apagado, todo funciona como antes.
- **Mostrar rendimiento:** junto al zoom, la frecuencia de la pantalla, los cuadros por segundo mientras algo se
  mueve, lo que tarda cada cuadro y cuántas muestras por segundo manda el S Pen. Quieto, el lienzo no dibuja
  («en reposo»). Se pone naranja si se pierden cuadros.
- **Información de la GPU:** el nombre de la GPU, la versión de OpenGL ES, la textura más grande, la precisión del
  trazo, la frecuencia de la pantalla y lo que hace el modo en esta tableta.
- Para todos (con o sin el modo): mover, girar o hacer zoom ya no vuelve a armar los paneles y las capas en cada
  cuadro, y las miniaturas se hacen sin volver a dibujar la pantalla.

## Novedades de la 2.4: mover los paneles y cambiarles el tamaño

- **Mover:** arrastra el título de un panel fijo (donde están los puntitos) y suéltalo donde quieras. Cerca de un
  costado, de la barra lateral o de otro panel, el borde se pega, para armar columnas ordenadas.
- **Tamaño:** cada panel fijo tiene una franja abajo. Las esquinas cambian el ancho y el alto; el medio, solo el alto.
  El contenido se acomoda: el disco de color crece con el panel, y la biblioteca de pinceles ancha muestra los grupos
  al costado, como cuando se abre desde la barra.
- **Despegar:** arrastra el título de Pinceles, Color o Capas abierto desde la barra, y queda fijo donde lo sueltes.
  Un arrastre corto no lo despega.
- Se recuerda el lugar y el tamaño de cada panel, y de qué costado quedó: al girar la tableta sigue de ese lado y
  siempre entra en la pantalla. El último que tocas queda encima.
- Mientras no los mueves, los paneles fijos siguen en la columna del costado, repartiéndose el alto.
  **Acciones → Preferencias → Volver a acomodarlos al costado** devuelve todos a la columna.
- Los paneles pegados a un costado (o a la barra lateral) apartan el lienzo al ajustarlo y centran las barras en lo
  que queda libre; los que dejas en el medio flotan encima del dibujo.
- Fijas, las opciones de una capa y su modo de fusión se abren dentro del mismo panel, con «Volver a las capas».

## Novedades de la 2.3: paneles fijos y botones junto al vértice

### Paneles siempre a la vista
- **Pinceles**, **Color** y **Capas** tienen una **chincheta** en su título. Tócala y el panel queda **fijo al costado**
  mientras dibujas, en vez de cerrarse al tocar el lienzo. También se activan en **Acciones → Preferencias →
  Siempre a la vista**.
- Se pueden fijar los tres a la vez: quedan uno debajo del otro y se reparten el alto (el disco de color se achica para
  entrar entero; las listas de pinceles y capas se deslizan).
- La **flecha** pliega un panel fijo hasta dejar solo su título. Su botón de la barra de arriba (el pincel, las capas o
  el círculo de color) también lo pliega o lo despliega.
- En la columna fija, los pinceles van en filas más bajas (nombre y muestra en la misma fila) para que quepan más, y los
  grupos se eligen en una fila que se desliza.
- El lienzo se ajusta y las barras se centran en el espacio que queda libre. Con la barra lateral a la derecha, los
  paneles van a la izquierda.
- Los paneles fijos y los plegados se recuerdan al cerrar la app.

### Botones junto al vértice
- En **Vértices**, toca un vértice para elegirlo: a su lado aparece una pastilla con dos botones, **en punta** o
  **en curva**, que cambian solo ese vértice, y la **papelera** para quitarlo.
- En el primero o el último punto de una línea abierta, los botones dejan los **extremos redondos** o **en punta**.
- La pastilla sale debajo del vértice (arriba, si no cabe) y lo sigue al mover o hacer zoom en el lienzo.

## 2.2.1: el lienzo se abre a la vista, como lo dejaste

- **Qué pasaba:** la primera vez que se abría un lienzo después de abrir la app, la vista se ajustaba antes de que
  existiera la ventana del lienzo (que todavía medía 1 × 1 px). El dibujo quedaba diminuto (al 2 %) en la esquina de
  arriba, debajo de la barra, y la pantalla parecía vacía. Pasaba también con un lienzo nuevo.
- **Arreglo:** la vista espera el tamaño real de la ventana y se ajusta cuando llega. Si no la moviste, también se
  reajusta al girar la tableta o al ocultar las barras; si la moviste, el mismo punto del dibujo queda en el centro.
- **Cada dibujo se abre como lo dejaste:** se guardan el zoom, el giro, el volteo y el punto del centro. Si lo dejaste
  ajustado, o la vista quedó fuera del dibujo, se abre ajustado. Para ver el lienzo entero, toca el porcentaje de zoom.
- Un dibujo nuevo o recién abierto ya no hereda el volteo del anterior.
- Pruebas nuevas: 5 de la vista y 1 del motor con GPU (abrir sin ventana).

## Novedades de la 2.2: pinceles propios y vértices en curva o en punta

### Pinceles propios

- **Crear pincel:** en Pinceles, «Crear» hace uno nuevo y abre el **Editor de pinceles**. Los tuyos quedan en
  **Mis pinceles**, el primer grupo de la biblioteca.
- **Menú de cada pincel:** mantenlo apretado (o toca «⋯») para Editar, Duplicar, Compartir, Cambiar nombre y Eliminar. En
  los de fábrica, Restablecer.
- **Editor de pinceles:**
  - arriba hay una **zona para probar** el pincel con el lápiz o el dedo; la pinta el motor, igual que en el lienzo;
  - **Forma:** la punta (Redonda, Cuadrada, Tiza, Carbón, Salpicadura, Cerdas, Hoja, Estrella o **una imagen tuya**),
    dureza, redondez, ángulo, giro al azar y **seguir el trazo** (la punta gira con la línea);
  - **Trazo:** espaciado, dispersión, cantidad de estampas, variación de tamaño y de tinta, estabilización;
  - **Afilado:** al empezar y al terminar el trazo;
  - **Grano:** la textura del papel y su escala;
  - **Presión:** tamaño y opacidad con la presión, tamaño mínimo;
  - **General:** tamaño, opacidad y flujo.
- **Una imagen como punta:** se recorta a la forma y lo oscuro (o lo opaco) es la tinta. «Invertir» la da vuelta.
- **Compartir e importar:** «Compartir» manda el pincel como archivo **.trazopincel**, con su punta. Para agregarlo a «Mis
  pinceles» en otra tableta, ábrelo con Trazo 2 o usa «Importar» en la biblioteca.
- **Pinceles de fábrica:** también se ajustan en el editor. «Restablecer» los deja como venían y «Duplicar» crea una copia
  tuya.
- **Muestras reales:** la biblioteca muestra cada pincel dibujado por el motor, con sus ajustes de ahora.
- **Pinceles nuevos de fábrica:**
  - Pluma afilada (Entintado);
  - Pincel seco y Tiza gruesa (Texturas);
  - el grupo **Efectos**: Follaje, Salpicaduras y Estrellas.

### Vértices: curva o punta

- **Cada vértice** puede ser **Punta** (la línea hace una esquina) o **Curva** (la línea pasa suave).
- **En la barra:**
  - sin un vértice elegido, «Punta | Curva» cambia todos, y también los que pongas después;
  - toca un vértice para cambiar **solo ese**, o tócalo dos veces seguidas;
  - «A todos» copia su tipo a los demás y «Quitar» lo borra.
- **Extremos:** el inicio y el final de una línea abierta quedan **Redondos** o **En punta** (afilados). Si el pincel tiene su
  propio afilado y es más largo, se usa ese.
- **En la pantalla:** las puntas se ven como rombos y las curvas como círculos.
- **Formas rápidas:** lo mismo sirve para la polilínea y el polígono.

## 2.1.1: arreglo del «fantasma» al dibujar con Vértices

- **Qué pasaba:** al mover un vértice (o al cambiar una forma antes de aplicarla), en la pantalla quedaban restos de las
  posiciones anteriores de la línea, como un fantasma. En la capa no quedaban: era solo la pantalla.
- **Por qué:** mientras se edita, la forma es un trazo pendiente que se vuelve a pintar en cada cambio. Al borrar la versión
  anterior, el motor volvía a componer esa zona con una copia de la capa que no estaba al día, y la línea vieja seguía ahí.
- **Arreglo:** antes de volver a componer una zona con un trazo pendiente, esa copia se pone al día (`StrokeRenderer.syncLive`).
- También afectaba a las **formas rápidas** y a las herramientas **Rectángulo, Elipse, Línea y Polígono**, y podía hacer
  reaparecer en la pantalla un trazo deshecho. Hay tres pruebas nuevas del motor para esto.

## Novedades de la 2.1: interfaz de estudio

- **Galería:**
  - tarjetas con la miniatura en la forma del dibujo;
  - **Seleccionar** para duplicar o borrar varios;
  - **Importar** (proyecto .trazo o imagen) y **Foto** (con la cámara);
  - **«+»** con lienzos listos (Pantalla, Cuadrado, 4K, A4, A5, Carta, Postal, Cómic, Publicación vertical, Historia de móvil, Video Full HD) y tamaño personalizado.
- **Barra de arriba:**
  - a la izquierda: Galería, **Acciones** (llave), **Ajustes** (varita), **Selección** (lazo) y **Transformar** (flecha);
  - a la derecha: **Pincel**, **Difuminar**, **Borrador**, **Capas** y el **Color**;
  - tocar otra vez la herramienta abre la biblioteca de pinceles.
- **Barra lateral flotante:** tamaño, cuentagotas, opacidad, deshacer y rehacer. Puede ir a la izquierda o a la derecha, con el largo ajustable.
- **Biblioteca de pinceles:**
  - 24 pinceles en grupos: Bocetos, Entintado, Pintura, Aerógrafos, Caligrafía, Texturas, Borrar y difuminar;
  - grano de papel y punta elíptica (redondez y ángulo);
  - **Ajustes del pincel** con vista previa del trazo.
- **Capas:**
  - deslizar a la izquierda para **Bloquear**, **Duplicar** o **Eliminar**;
  - mantener y arrastrar para cambiar el orden;
  - tocar la miniatura para las opciones: cambiar nombre, seleccionar, copiar, rellenar, borrar, bloqueo alfa, máscara de recorte, invertir, referencia, combinar hacia abajo;
  - tocar la letra para el modo de fusión y la opacidad;
  - la capa recortada va corrida, con una flecha hacia la de abajo;
  - fila del **color de fondo**.
- **Color:**
  - **Disco**, **Clásico**, **Armonía** (complementario, complementario dividido, análogo, triádico y tetrádico), **Valores** (tono, saturación, brillo, RGB y hexadecimal) y **Paletas** (propias y «Mis colores»);
  - **arrastrar el círculo del color** al lienzo rellena la zona; sin soltar, deslizar a los lados cambia el umbral.
- **Acciones:**
  - **Añadir:** foto, cámara, texto, cortar, copiar, copiar todo, pegar y herramientas de formas;
  - **Lienzo:** recortar y cambiar el tamaño, guía de dibujo, voltear, papel e información;
  - **Compartir:** imagen, PNG, JPG, **PSD con capas** y proyecto .trazo;
  - **Preferencias:** interfaz clara, barra a la derecha, pantalla completa, cuentagotas al mantener el dedo, formas rápidas y gesto de cuatro dedos;
  - **Ayuda.**
- **Ajustes** con vista previa en vivo:
  - tono, saturación y brillo; balance de color; curvas; mapa de degradado; invertir;
  - opacidad, desenfoque gaussiano y de movimiento, nitidez, ruido, resplandor, aberración cromática, semitono y pixelar;
  - deslizar el dedo o el lápiz sobre el lienzo cambia la intensidad.
- **Selección:**
  - automática, mano alzada (también polígono por toques), rectángulo y elipse;
  - añadir, quitar, invertir, todo, copiar y pegar, desvanecer, rellenar y deseleccionar;
  - borde animado.
- **Transformar:**
  - libre, uniforme y distorsionar;
  - reflejar, girar 45°, ajustar, interpolación y restablecer;
  - la foto o el texto que se inserta queda listo para moverlo.
- **Guía de dibujo:** cuadrícula, isométrica y simetría (vertical, horizontal, cuadrantes, radial y rotacional).
- **Gestos:**
  - 2 dedos: tocar deshace, mantener deshace seguido;
  - 3 dedos: tocar rehace, frotar borra la capa, deslizar hacia abajo abre Copiar y pegar;
  - pellizco rápido: encaja el lienzo en la pantalla;
  - mantener un dedo quieto: cuentagotas con lupa;
  - 4 dedos: rueda de color o esconder la interfaz.
- **PSD:** capas con nombre, opacidad, modo de fusión, visibilidad, recorte, bloqueo alfa y máscara, más la imagen combinada.
- **Texto:** cinco tipos de letra, negrita, cursiva y alineación. Va a una capa nueva, listo para transformarlo.
- **Fotos derechas:** se respeta la orientación de la cámara (EXIF).
- **Correcciones:**
  - sin ventana (en la galería), el hilo de dibujo ya no pide cuadros sin parar, así gasta menos batería;
  - las asas de transformar ya no se vuelven a pintar en cada cuadro;
  - cerrar un polígono de selección al cambiar de herramienta;
  - el bloqueo de capa se guarda con el dibujo.

## Estructura

| Carpeta | Qué hay |
|---|---|
| `engine/` | El motor, en Kotlin puro sobre una interfaz de OpenGL: documento y capas, pinceles, trazos con máscara, dedo, modos de fusión, máscaras de recorte, historial en la GPU, vista, bote de pintura, formas, selección, transformar, licuar, ajustes, guías, cambio de tamaño del lienzo y PSD. |
| `app/` | La app de Android: hilo de OpenGL, entrada del lápiz y de los dedos, gestos, guardado, formas y vértices, interfaz (galería, barras, paneles, acciones, diálogos, rueda de color de 4 dedos). |
| `app/…/PenButton.kt` | El botón del lápiz: lo que puede hacer, y lo que manda cada tableta (también las Samsung, que usan números propios) vuelto siempre igual para la app y para la página. |
| `app/…/FullStudio.kt` | La versión completa: la WebView con la página de `../trazo-rueda-color/index.html` (se copia dentro de la app al compilar) y el puente «TrazoAndroid» (guardar, compartir, pantalla completa, pasar archivos). |
| `app/…/TrazoFile.kt` | El formato .trazo (el mismo en las dos versiones), leído y escrito por partes. |
| `app/…/Pass.kt` | El mismo dibujo en las dos versiones: las marcas con que cada una sabe si el que llega es el que ya tiene, uno más nuevo o uno que cambió por su lado. |
| `app/…/Store.kt` | Los dibujos en la tableta. Una capa que cambió va siempre a un archivo nuevo, y `doc.json` se reemplaza al final: un guardado a medias nunca rompe el anterior. |
| `../trazo-rueda-color/` | La versión completa (`index.html`), sus tipografías con sus licencias (`fonts/`) y sus pruebas (`pruebas/`). |

## Compilar y probar

```sh
./gradlew :engine:test              # motor en GPU real (EGL sin ventana + llvmpipe)
./gradlew :app:testDebugUnitTest    # usa la app, compone cada pantalla y guarda capturas en app/build/ui-shots
TRAZO_CAPTURAS=/una/carpeta ./gradlew :app:testDebugUnitTest --tests '*Revision*'   # la revisión de la interfaz, con sus capturas
./gradlew assembleRelease           # APK sin firmar en app/build/outputs/apk/release
node ../trazo-rueda-color/pruebas/todas.js   # la versión completa, en Chromium
```

Las dos primeras dibujan con Mesa: hacen falta `libegl1`, `libegl-mesa0` y `libgles2`. Si el proceso de las pruebas se cierra
solo (código 132), prueba con `GALLIUM_OVERRIDE_CPU_CAPS=avx`: algunas computadoras anuncian instrucciones que no tienen.

La compilación toma la versión completa de `../trazo-rueda-color/index.html` (la página de Trazo de este mismo
repositorio).

## Lo que ya tenía la 2.0

- **Ajustes de cada pincel:** tamaño, opacidad, dureza, flujo, estabilización, separación, tamaño mínimo, variación y presión.
- **Vista:** mover, girar y hacer zoom con dos dedos; ajustar, 100 %, girar a 0° y voltear.
- **Rueda de color de 4 dedos:** muestras, HSL y RGB, anillo de herramientas, color secundario y tamaño con pellizco.
- **Formas rápidas:**
  - deja el lápiz quieto al final de un trazo para convertirlo en forma;
  - sin soltar el lápiz, gira o cambia el tamaño; un dedo en la pantalla la hace perfecta;
  - después edítala con nodos, «+», tipo, «Perfecta» y «Curva».
- **Herramientas de formas:** rectángulo, elipse, línea y polígono, con relleno opcional, y la herramienta **Vértices**.
- **Bote de pintura** y **cuentagotas** (también con el botón del lápiz).
- **Rechazo de la palma** y modo del dedo: automático, dibujar o solo mover.
- **Guardado automático**, proyectos **.trazo de la versión web**, PNG y JPG en Imágenes › Trazo, compartir y recibir imágenes.

## Qué falta

- grabar el proceso (video del dibujo) y animación;
- clonar y corregir (la versión completa sí);
- importar pinceles de otras apps de dibujo (.brush, .brushset); los de Photoshop (.abr) y los de Trazo (.trazopincel) sí;
- texto que se pueda editar después (ahora se vuelve imagen al ponerlo);
- histograma en Curvas;
- estilos de capa y 3D en la versión tablet (se conservan al abrir y guardar un .trazo, pero no se ven ni se editan;
  en la versión completa, sí).
