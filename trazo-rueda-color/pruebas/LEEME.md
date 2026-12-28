# Pruebas de la versión completa

Abren `../index.html` en Chromium (con Playwright) y la usan de verdad: trazos con lápiz y con dedos, menús, capas, texto,
3D, guardado y archivos. No forman parte de la app: la compilación solo copia `index.html` y `fonts/`.

Hacen falta Node y Playwright: `npm install --no-save playwright && npx playwright install chromium`.

```
node todas.js                          # todo, un minuto
node correcciones.js                   # una prueba por cada error corregido
node correcciones.js nueva W74         # solo las que se llamen así
node correcciones.js vieja             # las mismas en la 2.7: la mayoría tiene que fallar
node dorado.js vieja && node dorado.js nueva && node comparar.js   # la compara con la 2.7
node azar.js 110 1 40                  # acciones al azar: cuántas semillas, desde cuál y cuántas acciones
node azar.js 40 5000 60 --d3           # lo mismo, con capas 3D
node medir.js nueva                    # tiempos de lo que más se usa
```

| Archivo | Qué hace |
| --- | --- |
| `correcciones.js` | Corre `casos.js`, `casos2.js` y `casos3.js`, donde cada prueba lleva el número del error que cuida (W1, W2…), y `casos4.js`: ir a la versión tablet y volver con el mismo dibujo (el otro lado se prueba en `trazo-nativo`, en `PasoTest.kt`). |
| `dorado.js` | Repite 332 escenas (cada herramienta, menú, filtro y opción) y guarda una huella de cada capa: al terminar, al deshacer todo y al rehacerlo. |
| `comparar.js` | Compara las huellas con las de la 2.7. Las diferencias que son errores corregidos están en `explicadas.js`; no debe quedar ninguna sin explicar. Con `--px` mide cuánto cambia cada píxel. |
| `azar.js` | Hace acciones al azar y revisa que nada quede a medias, que la vista sea la del dibujo, que deshacer todo devuelva el principio, que rehacer devuelva el final y que guardar y abrir no cambie nada. |
| `h.js`, `dentro.js`, `escenas.js` | Abren la página, simulan el lápiz, los dedos y la app, y describen las escenas. |

La página de la 2.7 sale de la historia del repositorio la primera vez y queda en `salida/`, que no se sube.

Lo que estas pruebas no pueden ver: una tableta real (presión, palma y velocidad de verdad) y la cuenta de Claude, que se simula.
