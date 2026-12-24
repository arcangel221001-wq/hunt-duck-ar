# Trazo 2 (nativo)

Trazo reescrito como app nativa de Android, para que dibujar sea fluido en la tableta con S Pen. Desde la 2.7 trae
**dos versiones en la misma app**: la **versión tablet** (la nativa) y la **versión completa** (la de fotos, 3D,
texto, filtros y selecciones), y se pasa de una a otra sin salir.

- **Kotlin**, con el lienzo dibujado en la **GPU (OpenGL ES 3)** en su propio hilo, sincronizado con la pantalla.
- El S Pen llega con **todas sus muestras intermedias**, sin esperar al cuadro, y con la **predicción de movimiento** del sistema.
- La interfaz es **Jetpack Compose**: un estudio de dibujo para tableta, con íconos, nombres y colores propios de Trazo (grafito y naranja).
- Paquete `io.github.arcangel221001wq.trazo2`, nombre «Trazo 2». La app «Trazo» de antes (la web sola) ya no hace
  falta: su versión completa viene dentro (ver abajo cómo pasar los dibujos).
- La 2.7 se instala **encima de la 2.6.1, la 2.6, la 2.5, la 2.4, la 2.3, la 2.2.1, la 2.2, la 2.1.1, la 2.1 o la 2.0** (misma firma) y conserva los dibujos y los pinceles propios.

> **Importante:** esta versión se compiló y se probó en la computadora. No se probó en una tableta real. Las pruebas de la computadora son:
> - el motor de dibujo en una GPU por software (Mesa llvmpipe), 70 pruebas;
> - la lectura de pinceles de Photoshop (.abr), comparada campo por campo y píxel por píxel con otro lector de código
>   abierto (ag-psd), con archivos .abr de prueba de cada versión del formato hechos para eso (`engine/src/test/abr-fixtures`),
>   y con archivos cortados o dañados al azar, con otras versiones y subversiones y con secciones corridas.
>   **No se probó con pinceles reales de Photoshop;**
> - en la app, abrir cada archivo por su contenido desde «Importar» en la galería, desde Pinceles y desde otra app:
>   un .abr sin nombre, un .zip con los .abr en carpetas o en otro .zip, nombres hechos en Windows, y los avisos de
>   un .rar, un .psd, una imagen, pinceles de otra app y un archivo dañado;
> - en la app, importar un .abr y un .zip con varios (abiertos desde otra app o compartidos), los grupos, el aviso,
>   cambiar el nombre y eliminar un grupo, y que todo siga al volver a abrir la app;
> - capturas de todas las pantallas de la interfaz con Robolectric, y una prueba de guardar, compartir, importar y borrar
>   pinceles propios;
> - en la interfaz: fijar, plegar y soltar los paneles, cómo se reparten el alto, y los botones junto al vértice;
> - mover, agrandar y despegar paneles con arrastres simulados, y la geometría (pegarse a los bordes, girar la
>   tableta, que entren en la pantalla, guardar y leer el lugar);
> - en el motor, que leer de la GPU sin esperarla (PBO y valla) da los mismos píxeles y las mismas miniaturas, y que
>   abrir otro dibujo descarta lo que venía en camino;
> - en la app, las medidas del indicador (cuadros por segundo, muestras del lápiz), la elección del modo de pantalla
>   con más Hz, que la ventana lo pida al abrirse y que mover la vista no reemplace el estado del documento;
> - las dos versiones (13 pruebas): pasar de una a otra y abrir en la última que se usó, el «atrás» de la versión
>   completa, la página servida desde la app (y nada fuera de ella), su puente (guardar en Imágenes o Descargas,
>   compartir, pantalla completa, pasar el dibujo por partes, cancelar), la página que se cierra y vuelve, los
>   archivos de otras apps, y el .trazo escrito y leído por partes (420 capas);
> - el .trazo entre las dos versiones, en los dos sentidos: uno escrito por la versión tablet se abre en la versión
>   completa (en Chromium, con un puente de prueba) con sus capas, máscaras y píxeles, y uno guardado por la versión
>   completa se lee en la versión tablet (`app/src/test/resources/trazo/completa.trazo`);
> - sin tope de tamaño: un .abr de 267 MB (solo y dentro de un .zip) y un proyecto de 160 MB, leídos por partes en
>   la versión completa.

## Novedades de la 2.7: una app, dos versiones

### Versión tablet y versión completa

- **Versión tablet:** la nativa, hecha para dibujar con el S Pen (rápida, en la GPU).
- **Versión completa:** la de siempre de Trazo, con edición de fotos, 3D, texto, filtros y selecciones. Viene dentro de
  la app y funciona sin conexión.
- **Cambiar de versión:** arriba en la galería, «Tablet | Completa»; en la versión completa, el mismo cambio está en su
  inicio. La app abre en la versión que usaste por última vez.
- **Llevar el dibujo abierto:**
  - de la versión tablet a la completa: Acciones → Compartir → «Abrir este dibujo en la versión completa»;
  - de la completa a la versión tablet: Archivo → «Abrir en la versión tablet».
  El dibujo pasa entero (capas, máscaras, opacidad y modos de fusión) como .trazo y se abre como dibujo nuevo.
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
| `engine/` | El motor, en Kotlin puro sobre una interfaz de OpenGL: documento y capas, pinceles, trazos con máscara, dedo, modos de fusión, máscaras de recorte, historial en la GPU, vista, bote de pintura, formas, selección, transformar, ajustes, guías, cambio de tamaño del lienzo y PSD. |
| `app/` | La app de Android: hilo de OpenGL, entrada del lápiz y de los dedos, gestos, guardado, formas y vértices, interfaz (galería, barras, paneles, acciones, diálogos, rueda de color de 4 dedos). |
| `app/…/FullStudio.kt` | La versión completa: la WebView con la página de `../trazo-rueda-color/index.html` (se copia dentro de la app al compilar) y el puente «TrazoAndroid» (guardar, compartir, pantalla completa, pasar archivos). |
| `app/…/TrazoFile.kt` | El formato .trazo (el mismo en las dos versiones), leído y escrito por partes. |

## Compilar y probar

```sh
./gradlew :engine:test              # motor en GPU real (EGL sin ventana + llvmpipe)
./gradlew :app:testDebugUnitTest    # compone cada pantalla y guarda capturas en app/build/ui-shots
./gradlew assembleRelease           # APK sin firmar en app/build/outputs/apk/release
```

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
- **Guardado automático**, proyectos **.trazo de la versión web**, PNG y JPG en Imágenes/Trazo, compartir y recibir imágenes.

## Qué falta

- grabar el proceso (video del dibujo) y animación;
- licuar, clonar y corregir;
- importar pinceles de otras apps de dibujo (.brush, .brushset); los de Photoshop (.abr) y los de Trazo (.trazopincel) sí;
- texto que se pueda editar después (ahora se vuelve imagen al ponerlo);
- histograma en Curvas;
- estilos de capa y 3D en la versión tablet (se conservan al abrir y guardar un .trazo, pero no se ven ni se editan;
  en la versión completa, sí).
