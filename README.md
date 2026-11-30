# Hunt Duck

Sitio web del videojuego **Hunt Duck** con su experiencia de realidad aumentada, publicado con GitHub Pages.

- **Sitio del juego:** https://arcangel221001-wq.github.io/hunt-duck-ar/
- **Experiencia AR:** https://arcangel221001-wq.github.io/hunt-duck-ar/ar.html (con `?abrir=1` la cámara se abre sola y «✕ Cerrar AR» regresa al sitio)
- **Instagram:** [@huntduck_oficial](https://www.instagram.com/huntduck_oficial)

## Archivos

- `index.html`: sitio con el contenido de la presentación, en este orden: portada, AR, branding, historia, personajes, jugabilidad, arte conceptual, plataforma y compartir (QR).
- `ar.html`: experiencia AR: acciones con animación (incluye el tiroteo con revólver), cámara con foto polaroid y carrete, ayuda de 3 pasos.
- `assets/modelo.glb`: el pato (optimizado, 805 KB). Lo usan las dos páginas, así que se descarga una sola vez.
- `assets/`: imágenes en WebP, logos, favicon e imagen para compartir en redes (`og-hunt-duck.jpg`).

La cámara y la AR requieren HTTPS y permiso del navegador; GitHub Pages cumple con HTTPS.

## Actualizar

Reemplaza los archivos, haz commit y `git push origin main`. Pages se actualiza en uno o dos minutos.
Si cambias `modelo.glb`, sube el número `?v=` donde aparece en `index.html` y `ar.html` para que los navegadores no usen la copia vieja.

## Tráiler e itch.io

- `assets/trailer.mp4`: tráiler (720p, 3.9 MB) con portada `assets/trailer-poster.webp`; sección `#trailer` centrada después de Branding, sin opción de descarga.
- Página del juego: https://leamon-oil.itch.io/duck-hunt (enlazada en el menú, la portada, Tráiler, Plataforma, el cierre y el pie).

## Acomodar al pato y ubicación

- Botón «Acomodar» en la AR: flechas para mover, ⟲ ⟳ para girar, − + para el tamaño y «Enfrente/Centrar». En la AR del piso (WebXR) mueve la escena igual que arrastrar o pellizcar; con la cámara normal o en PC mueve el encuadre. Teclado: flechas, Q/E, + / −.
- Botón «¿Dónde estamos?»: salón B-11, segundo piso (sitio y página de AR).
