# Pruebas de la versión completa

Abren `../index.html` en Chromium (con Playwright) y la usan de verdad: trazos con lápiz y con dedos, menús, capas, texto,
3D, guardado y archivos. No forman parte de la app: la compilación solo copia `index.html` y `fonts/`.

Hacen falta Node y Playwright: `npm install --no-save playwright && npx playwright install chromium`.

```
node todas.js                          # todo, en tres filas a la vez: unos dos minutos
node correcciones.js                   # una prueba por cada error corregido, y las de la interfaz
node correcciones.js nueva W74         # solo las que se llamen así
node correcciones.js vieja             # las mismas en la 2.7: la mayoría tiene que fallar
node dorado.js vieja && node dorado.js nueva && node comparar.js   # la compara con la 2.7
node azar.js 110 1 40                  # acciones al azar: cuántas semillas, desde cuál y cuántas acciones
node azar.js 40 5000 60 --d3           # lo mismo, con capas 3D
node medir.js nueva                    # tiempos de lo que más se usa
```

| Archivo | Qué hace |
| --- | --- |
| `correcciones.js` | Corre `casos.js`, `casos2.js` y `casos3.js`, donde cada prueba lleva el número del error que cuida (W1, W2…), `casos4.js`: ir a la versión tablet y volver con el mismo dibujo (el otro lado se prueba en `trazo-nativo`, en `PasoTest.kt`), y `casos5.js`: que todo se vea, se lea, tenga nombre y se pueda tocar, en una tableta acostada, en vertical y en un tercio de la pantalla; y que las listas, los menús, los nombres y los marcos respondan como se espera; y `casos6.js`: el botón del lápiz, como llega en un navegador y como lo manda la app, con cada cosa que puede hacer, y que el clic que el navegador manda al levantarlo no use lo que se acaba de abrir. |
| `dorado.js` | Repite 332 escenas (cada herramienta, menú, filtro y opción) y guarda una huella de cada capa: al terminar, al deshacer todo y al rehacerlo. |
| `comparar.js` | Compara las huellas con las de la 2.7. Las diferencias que son errores corregidos están en `explicadas.js`; no debe quedar ninguna sin explicar. Con `--px` mide cuánto cambia cada píxel. |
| `azar.js` | Hace acciones al azar y revisa que nada quede a medias, que la vista sea la del dibujo, que deshacer todo devuelva el principio, que rehacer devuelva el final y que guardar y abrir no cambie nada. |
| `h.js`, `dentro.js`, `escenas.js` | Abren la página, simulan el lápiz, los dedos y la app, y describen las escenas. |

La página de la 2.7 sale de la historia del repositorio la primera vez y queda en `salida/`, que no se sube. Los píxeles cambian un poco
de un procesador o un Chromium a otro: si cambia el equipo (se anota en `salida/equipo.txt`), `todas.js` rehace la referencia.

Lo que estas pruebas no pueden ver: una tableta real (presión, palma y velocidad de verdad) y la cuenta de Claude, que se simula.
