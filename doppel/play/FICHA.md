# Ficha de Doppel en Google Play

Textos e imágenes para *Play Console → Crecimiento → Presencia en la tienda → Ficha
principal de Play Store*. El idioma principal es **español (Latinoamérica), es-419**.
La app está en español, así que no hace falta otra traducción. Si la agregas, aclara
que la app está en español.

Los límites (30, 80 y 4000 caracteres) se comprueban con
`python3 herramientas/revisar_ficha.py`.

## Nombre de la app (máx. 30)

<!-- nombre -->
Doppel: tableta de dibujo
<!-- /nombre -->

## Descripción breve (máx. 80)

<!-- breve -->
Tu tableta Android como tableta de dibujo para la PC, con presión y gestos.
<!-- /breve -->

## Descripción completa (máx. 4000)

<!-- completa -->
Doppel convierte tu tableta Android en una tableta de dibujo para tu computadora: dibujas en la tableta y el trazo aparece en tu programa de dibujo de la PC, con presión e inclinación, como con una tableta gráfica.

LO QUE HACE
• Lápiz con presión, inclinación y hover: el cursor sigue al lápiz sin tocar la pantalla. Funciona con el botón lateral y la punta de borrador (S Pen y otros lápices activos que Android reconoce).
• Rechazo de palma: apoya la mano mientras dibujas.
• Gestos: toca con 2 dedos para deshacer y con 3 para rehacer.
• Rueda de herramientas con 4 dedos: se abre donde tocas y cambia de pincel, borrador, cuentagotas o capas, o manda un atajo de teclado. Tú eliges qué hace cada botón y cómo se ve: cientos de iconos, un emoji o un texto.
• Menú de botones con tus atajos, y perfiles listos para varios programas de dibujo populares.
• Tacto: mueve, gira y haz zoom en el lienzo con dos dedos, como en una pantalla táctil.
• La pantalla de tu PC en la tableta (PC con Windows): ves el lienzo bajo el lápiz y dibujas justo donde ves.
• Por cable USB o por Wi-Fi. Por cable tiene el menor retraso: al conectarlo, Doppel se abre y se conecta sola.
• Va a la frecuencia máxima de tu pantalla (por ejemplo, 120 Hz) y manda cada muestra del lápiz al instante.

QUÉ NECESITAS
• Una tableta o teléfono con Android 8 o posterior. Mejor con un lápiz activo (S Pen, USI, Wacom EMR…); con el dedo también funciona, pero sin presión.
• El programa gratuito de Doppel en tu PC: Windows 10 u 11, Linux o macOS (experimental). Descárgalo en https://arcangel221001-wq.github.io/doppel/
• Para el cable, activar la depuración USB de la tableta (la app te guía paso a paso).
• Un programa de dibujo que acepte lápiz (en Windows, con Windows Ink).

PRECIO
Pruébala gratis 3 días desde la primera vez que la conectas a tu PC. Después, Doppel completo es un pago único dentro de la app: sin suscripción y sin anuncios. Probar el lápiz y los gestos en la tableta siempre es gratis.

PRIVACIDAD
Lo que dibujas y la imagen de tu pantalla viajan solo entre tu tableta y tu PC, por tu red o por el cable. Sin cuentas, sin anuncios y sin rastreadores. La compra la procesa Google Play.

¿Dudas o problemas? Escribe a arcangel221001@gmail.com.
<!-- /completa -->

## Novedades de esta versión (máx. 500)

<!-- novedades -->
Primera versión en Google Play: prueba gratis de 3 días y compra única de Doppel completo, lista para Android 16.
<!-- /novedades -->

## Datos de la ficha

| Campo | Valor |
|---|---|
| Categoría | Aplicación · **Arte y diseño** |
| Etiquetas | Dibujo, Arte, Herramientas de diseño (las que Play ofrezca parecidas) |
| Correo electrónico | arcangel221001@gmail.com |
| Sitio web | https://arcangel221001-wq.github.io/doppel/ |
| Política de privacidad | https://arcangel221001-wq.github.io/doppel/privacidad.html |
| Teléfono | (opcional; déjalo vacío) |

## Imágenes

| Campo de Play Console | Archivo | Requisito de Play |
|---|---|---|
| Icono de la app | `icono-512.png` | 512 × 512, PNG, sin esquinas redondeadas (Play las pone) |
| Gráfico destacado | `grafico-destacado.png` | 1024 × 500, PNG de 24 bits o JPEG |
| Capturas de pantalla del teléfono | `capturas/telefono/1…6` | 2 a 8; 9:16 |
| Capturas de tableta de 7 pulgadas | `capturas/tableta/1…6` | hasta 8; 16:9 |
| Capturas de tableta de 10 pulgadas | `capturas/tableta/1…6` (las mismas) | hasta 8; 16:9, lado de 1080 a 7680 px |

Las capturas son de la app de verdad, con un programa de dibujo de ejemplo en la PC.
Para generarlas de nuevo, por ejemplo después de cambiar la interfaz:

```sh
cd doppel/android
DOPPEL_CAPTURAS_PLAY=/tmp/capturas-play ./gradlew testDebugUnitTest --tests '*ScreensCaptureTest.googlePlay*'
node ../play/herramientas/componer.mjs /tmp/capturas-play   # necesita Playwright con Chromium
python3 ../play/herramientas/aplanar.py ../play             # capturas a JPEG, sin canal alfa
```
