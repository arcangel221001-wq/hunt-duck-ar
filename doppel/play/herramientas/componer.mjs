// Arma las imágenes de la ficha de Google Play con Chromium (Playwright):
//   - icono-512.png: el icono de la app, cuadrado y sin esquinas redondeadas
//     (Google Play las redondea).
//   - grafico-destacado.png: 1024×500.
//   - capturas/tableta/*.png (2560×1440) y capturas/telefono/*.png (1080×1920):
//     las capturas de la app con un título arriba.
//
// Uso (desde doppel/android, después de generar las capturas de la app):
//   DOPPEL_CAPTURAS_PLAY=/tmp/capturas-play ./gradlew testDebugUnitTest --tests '*ScreensCaptureTest.googlePlay*'
//   node ../play/herramientas/componer.mjs /tmp/capturas-play
//   python3 ../play/herramientas/aplanar.py ../play
// (aplanar.py pasa las capturas a JPEG y quita el canal alfa del gráfico: Google Play no
// acepta PNG con alfa ahí).
import { createRequire } from 'node:module';
import { readFileSync, mkdirSync, existsSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

// Playwright como módulo CommonJS: así también se encuentra si está instalado
// de forma global (NODE_PATH).
const { chromium } = createRequire(import.meta.url)('playwright');
const here = dirname(fileURLToPath(import.meta.url));
const out = resolve(here, '..');
const raw = process.argv[2];
if (!raw || !existsSync(raw)) {
  console.error('Uso: node componer.mjs <carpeta con las capturas de la app (tableta/ y telefono/)>');
  process.exit(1);
}

// El icono adaptable de la app (res/drawable/ic_launcher_foreground.xml sobre
// @color/doppel_icon_bg), recortado a la zona que muestran los lanzadores.
const icon = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="18 18 72 72">
  <rect x="0" y="0" width="108" height="108" fill="#1E1B4B"/>
  <path d="M36,73 C44,82 52,64 61,72 S75,82 81,69" stroke="#FF7A59" stroke-width="5" fill="none" stroke-linecap="round" stroke-linejoin="round"/>
  <g transform="rotate(45 54 52)">
    <path fill="#F5F3FF" d="M48,30 L60,30 L60,64 L56,72 L52,72 L48,64 Z"/>
    <path fill="#A5B4FC" d="M48,24 Q48,21 51,21 L57,21 Q60,21 60,24 L60,30 L48,30 Z"/>
    <path fill="#1E1B4B" d="M52,72 L56,72 L54,76 Z"/>
  </g>
</svg>`;

const captions = [
  ['1-rueda', 'Tu tableta, tableta de dibujo para tu PC', 'Lápiz con presión e inclinación, tacto, gestos y rueda de herramientas.'],
  ['2-menu', 'Todo a un toque', 'Herramientas, atajos, monitor y la pantalla de tu PC en la tableta.'],
  ['3-inicio', 'Por cable USB o por Wi-Fi', 'Conecta el cable y Doppel se conecta sola.'],
  ['4-personalizar', 'Cada botón, a tu gusto', 'Elige qué hace y cómo se ve: iconos, emoji o texto.'],
  ['5-menu-de-botones', 'Tu menú de botones', 'Agrega, ordena y cambia los atajos de tu programa de dibujo.'],
  ['6-rueda-de-4-dedos', 'Diseña tu rueda de 4 dedos', 'Cuántos botones, de qué tamaño y con qué estilo de iconos.'],
];

const dataUrl = (file) => 'data:image/png;base64,' + readFileSync(file).toString('base64');
const font = `font-family: Inter, Roboto, 'Noto Sans', 'DejaVu Sans', Arial, sans-serif;`;

function shotPage(kind, img, title, sub) {
  const tablet = kind === 'tableta';
  const [w, h] = tablet ? [2560, 1440] : [1080, 1920];
  const shotW = tablet ? 2000 : 860;
  return `<!doctype html><html><head><meta charset="utf-8"><style>
    html, body { margin: 0; width: ${w}px; height: ${h}px; overflow: hidden; }
    body { ${font} background: radial-gradient(120% 80% at 50% 0%, #2A2560 0%, #16152A 55%, #101018 100%);
           color: #EDEDF5; display: flex; flex-direction: column; align-items: center; }
    h1 { margin: ${tablet ? 70 : 96}px ${tablet ? 120 : 70}px 0; font-size: ${tablet ? 84 : 70}px; line-height: 1.12;
         font-weight: 700; text-align: center; letter-spacing: -0.5px; }
    p { margin: ${tablet ? 18 : 22}px ${tablet ? 160 : 80}px 0; font-size: ${tablet ? 40 : 38}px; line-height: 1.3;
        color: #C9C7DD; text-align: center; }
    .shot { margin-top: ${tablet ? 50 : 60}px; width: ${shotW}px; border-radius: ${tablet ? 36 : 44}px; overflow: hidden;
            box-shadow: 0 30px 90px rgba(0,0,0,.55), 0 0 0 ${tablet ? 14 : 12}px #0B0B12, 0 0 0 ${tablet ? 16 : 14}px #34344A; }
    .shot img { display: block; width: 100%; }
    .accent { color: #FF8A65; }
  </style></head><body>
    <h1>${title}</h1><p>${sub}</p>
    <div class="shot"><img src="${img}"></div>
  </body></html>`;
}

function featurePage(tabletShot) {
  return `<!doctype html><html><head><meta charset="utf-8"><style>
    html, body { margin: 0; width: 1024px; height: 500px; overflow: hidden; }
    body { ${font} color: #EDEDF5; background: radial-gradient(90% 120% at 0% 0%, #2E2868 0%, #17162C 60%, #101018 100%); position: relative; }
    .text { position: absolute; left: 64px; top: 92px; width: 430px; }
    .icon { width: 96px; height: 96px; border-radius: 24px; overflow: hidden; box-shadow: 0 10px 30px rgba(0,0,0,.45); }
    .icon svg { width: 100%; height: 100%; display: block; }
    h1 { margin: 22px 0 0; font-size: 72px; line-height: 1; color: #FF8A65; font-weight: 700; letter-spacing: -1px; }
    p { margin: 16px 0 0; font-size: 27px; line-height: 1.3; color: #E4E2F2; }
    .tablet { position: absolute; left: 520px; top: 70px; width: 560px; height: 360px; border-radius: 30px; background: #0B0B12;
              box-shadow: 0 24px 60px rgba(0,0,0,.6), 0 0 0 2px #34344A; transform: rotate(-4deg); }
    .screen { position: absolute; inset: 16px; border-radius: 16px; overflow: hidden; }
    .screen img { width: 100%; height: 100%; object-fit: cover; object-position: 55% 50%; display: block; }
  </style></head><body>
    <div class="text"><div class="icon">${icon}</div><h1>Doppel</h1>
      <p>Tu tableta Android como tableta de dibujo para tu PC</p></div>
    <div class="tablet"><div class="screen"><img src="${tabletShot}"></div></div>
  </body></html>`;
}

const browser = await chromium.launch();
try {
  const page = await browser.newPage({ deviceScaleFactor: 1 });
  // Icono 512×512.
  await page.setViewportSize({ width: 512, height: 512 });
  await page.setContent(`<html><body style="margin:0">${icon.replace('<svg ', '<svg width="512" height="512" ')}</body></html>`);
  await page.screenshot({ path: join(out, 'icono-512.png'), clip: { x: 0, y: 0, width: 512, height: 512 } });
  // Gráfico destacado 1024×500.
  await page.setViewportSize({ width: 1024, height: 500 });
  await page.setContent(featurePage(dataUrl(join(raw, 'tableta', '1-rueda.png'))));
  await page.screenshot({ path: join(out, 'grafico-destacado.png') });
  // Capturas con título.
  for (const kind of ['tableta', 'telefono']) {
    const [w, h] = kind === 'tableta' ? [2560, 1440] : [1080, 1920];
    mkdirSync(join(out, 'capturas', kind), { recursive: true });
    await page.setViewportSize({ width: w, height: h });
    for (const [name, title, sub] of captions) {
      const file = join(raw, kind, `${name}.png`);
      if (!existsSync(file)) throw new Error(`falta ${file}`);
      await page.setContent(shotPage(kind, dataUrl(file), title, sub));
      await page.screenshot({ path: join(out, 'capturas', kind, `${name}.png`) });
    }
  }
} finally {
  await browser.close();
}
console.log('Listo: icono-512.png, grafico-destacado.png y capturas/ en', out);
