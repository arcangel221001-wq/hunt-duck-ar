# Trazo 2 (nativo)

Trazo reescrito como app nativa de Android, para que dibujar sea fluido en la tableta con S Pen.

- **Kotlin**, con el lienzo dibujado en la **GPU (OpenGL ES 3)** en su propio hilo, sincronizado con la pantalla.
- El S Pen llega con **todas sus muestras intermedias**, sin esperar al cuadro, y con la **predicción de movimiento** del sistema.
- La interfaz es **Jetpack Compose**, con los colores y la distribución de la versión web.
- Se instala **junto a** la versión web (paquete `io.github.arcangel221001wq.trazo2`, nombre «Trazo 2»), sin tocar sus dibujos.

> **Importante:** esta versión se compiló y se probó en la computadora. No se probó en una tableta real. Las pruebas de la computadora son:
> - el motor de dibujo en una GPU por software (Mesa llvmpipe);
> - capturas de todas las pantallas de la interfaz con Robolectric.

## Estructura

| Carpeta | Qué hay |
|---|---|
| `engine/` | El motor, en Kotlin puro sobre una interfaz de OpenGL: documento y capas, pinceles, trazos con máscara, dedo, modos de fusión, máscaras de recorte, historial en la GPU, vista (mover, girar, zoom, voltear), bote de pintura, reconocimiento de formas. |
| `app/` | La app de Android: hilo de OpenGL, entrada del lápiz y de los dedos, guardado, herramienta de formas y vértices, interfaz (galería, barras, panel, diálogos, rueda de color de 4 dedos). |

## Compilar y probar

```sh
./gradlew :engine:test              # motor en GPU real (EGL sin ventana + llvmpipe)
./gradlew :app:testDebugUnitTest    # compone cada pantalla y guarda capturas en app/build/ui-shots
./gradlew assembleRelease           # APK sin firmar en app/build/outputs/apk/release
```

## Qué tiene

- **Pinceles:** pincel, pluma G, lápiz, rotulador, aerógrafo, borrador y dedo.
- **Ajustes de cada pincel:** tamaño, opacidad, dureza, flujo, estabilización, separación, tamaño mínimo, variación y presión.
- **Capas:** crear, duplicar, combinar, mover, ocultar, opacidad, modos de fusión, bloquear transparencia, máscara de recorte y cambiar nombre, con miniaturas.
- **Historial:** deshacer y rehacer (toque con 2 y 3 dedos).
- **Vista:** mover, girar y hacer zoom con dos dedos; ajustar, 100 %, girar a 0° y voltear.
- **Rueda de color de 4 dedos** (como la web):
  - muestras, HSL y RGB;
  - anillo de herramientas;
  - mantener presionado un color para el color secundario;
  - pellizcar para cambiar su tamaño.
- **Formas rápidas:**
  - Deja el lápiz quieto al final de un trazo para convertirlo en forma.
  - Sin soltar el lápiz, gira o cambia el tamaño de la forma; un dedo en la pantalla la hace perfecta.
  - Después edítala con nodos, «+», tipo, «Perfecta» y «Curva».
- **Herramientas de formas:** rectángulo, elipse, línea y polígono, con relleno opcional, y la herramienta **Vértices**.
- **Bote de pintura:** tolerancia, contiguo y elegir entre todas las capas o la capa actual. **Cuentagotas**, también con el botón del lápiz.
- **Simetría vertical.**
- **Rechazo de la palma** y modo del dedo: automático, dibujar o solo mover.
- **Guardado automático** en el dispositivo.
- **Galería** con miniaturas: abrir, cambiar nombre, duplicar y borrar.
- **Archivos:**
  - abrir y guardar proyectos **.trazo de la versión web**;
  - abrir una imagen o colocarla como capa;
  - exportar a PNG o JPG en Imágenes/Trazo;
  - compartir;
  - recibir imágenes con «Compartir» desde otras apps.

## Qué falta (siguientes fases)

- **Selecciones, transformar y recortar:**
  - selecciones y transformar (mover, escalar, girar, deformar);
  - recortar y cambiar el tamaño del lienzo.
- **Retoque y efectos:**
  - ajustes de color y filtros;
  - degradado;
  - clonar y corregir;
  - sobreexponer, subexponer, esponja, desenfocar y enfocar;
  - borrador mágico y reemplazo de color.
- **Capas y archivos:**
  - texto;
  - editar máscaras de capa;
  - estilos de capa y 3D (se conservan al abrir y guardar un .trazo, pero no se ven ni se editan);
  - importar pinceles.
- **Interfaz:**
  - menú radial;
  - panel de historial;
  - ajuste de separación de la rueda.
