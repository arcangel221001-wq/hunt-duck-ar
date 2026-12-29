# Sitio de Doppel

La página de Doppel y su **política de privacidad**, publicadas con GitHub Pages:

- Inicio: <https://arcangel221001-wq.github.io/doppel/>
- Política de privacidad: <https://arcangel221001-wq.github.io/doppel/privacidad.html>.
  Es la dirección que se pone en Google Play Console y la que abre la app en
  *Ajustes → Acerca de Doppel*.

Doppel convierte una tableta Android en tableta de dibujo para la PC. El código de la app y
del programa de la PC está en el repositorio `hunt-duck-ar`, carpeta `doppel/`. Este sitio es
una copia de su carpeta `doppel/sitio/`.

## Publicar cambios

1. Edita los archivos en `doppel/sitio/` de `hunt-duck-ar` y cópialos a la raíz del
   repositorio `doppel` (rama `main`).
2. GitHub Pages los publica en un par de minutos (*Settings → Pages → Deploy from a branch →
   main / (root)*). El archivo vacío `.nojekyll` hace que se sirvan tal cual.

Si cambia la dirección del sitio, cambia también `Links` en
`doppel/android/app/src/main/java/com/doppel/tableta/ui/About.kt` y las direcciones de
`doppel/play/FICHA.md` y `doppel/PUBLICAR.md`.

`icono.png`, `captura-rueda.png` y `grafico-destacado.png` salen de `doppel/play/` (ver
`doppel/play/FICHA.md`).
