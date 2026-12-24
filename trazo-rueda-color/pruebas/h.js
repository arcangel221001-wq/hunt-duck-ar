/* Abre una versión de la página en Chromium, con acceso a su interior (__E) y las utilidades de dentro.js.
   «Nueva» es la página de este proyecto; «vieja» es la de Trazo 2.7, que sirve de referencia y sale de la historia del repositorio */
const { chromium } = require('playwright');
const fs = require('fs'),
  path = require('path');
const { execFileSync } = require('child_process');
const RAIZ = path.join(__dirname, '..'),
  SALIDA = path.join(__dirname, 'salida');
const NUEVA = path.join(RAIZ, 'index.html'),
  VIEJA = path.join(SALIDA, '2.7.html');
fs.mkdirSync(SALIDA, { recursive: true });
if (!fs.existsSync(VIEJA))
  try {
    fs.writeFileSync(
      VIEJA,
      execFileSync('git', ['show', '491a09c:trazo-rueda-color/index.html'], { cwd: RAIZ, maxBuffer: 1 << 26, stdio: ['ignore', 'pipe', 'ignore'] }),
    );
  } catch (e) {
    console.warn('Sin la página de la 2.7 (falta la confirmación 491a09c): solo corren las pruebas que no la comparan');
  }
const DENTRO = fs.readFileSync(path.join(__dirname, 'dentro.js'), 'utf8');
let br = null;
async function browser() {
  return br || (br = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'] }));
}
function html(file) {
  let h = fs.readFileSync(file, 'utf8');
  const i = h.lastIndexOf('})();');
  return h.slice(0, i) + ';window.__E=s=>eval(s);\n' + h.slice(i);
}
/* o: {and: puente falso, w, h, query, storage, fonts, lentas} */
async function abrir(file, o = {}) {
  const b = await browser();
  const ctx = await b.newContext({
    viewport: { width: o.w || 1280, height: o.h || 800 },
    deviceScaleFactor: o.dpr || 1,
    hasTouch: true,
    locale: 'es-MX',
    timezoneId: 'America/Mexico_City',
  });
  const page = await montar(ctx, file, o);
  return page;
}
async function montar(ctx, file, o = {}) {
  const body = html(file);
  await ctx.unroute('**/*').catch(() => {});
  await ctx.route('**/*', r => {
    const u = new URL(r.request().url());
    if (u.hostname !== 'localhost') return r.abort();
    if (u.pathname === '/') return r.fulfill({ contentType: 'text/html; charset=utf-8', body });
    if (o.files && o.files[u.pathname]) return r.fulfill({ contentType: 'application/octet-stream', body: o.files[u.pathname] });
    if (o.fonts !== false && u.pathname.startsWith('/fonts/')) {
      const f = path.join(RAIZ, u.pathname);
      const da = () =>
        r.fulfill({ contentType: f.endsWith('.css') ? 'text/css' : 'font/woff2', body: fs.readFileSync(f), headers: { 'access-control-allow-origin': '*' } });
      /* o.lentas: las letras tardan esos milisegundos en llegar */
      if (fs.existsSync(f)) {
        if (o.lentas && !f.endsWith('.css')) {
          setTimeout(() => da().catch(() => {}), o.lentas);
          return;
        }
        return da();
      }
    }
    return r.fulfill({ status: 404, body: '' });
  });
  const page = await ctx.newPage();
  page.errores = [];
  page.on('pageerror', e => page.errores.push('pageerror: ' + (e.stack || e).toString().slice(0, 600)));
  page.on('console', m => {
    const t = m.text();
    if ((m.type() === 'error' || m.type() === 'warning') && !/Failed to load resource|GPU stall|willReadFrequently|fonts\//.test(t))
      page.errores.push(m.type() + ': ' + t.slice(0, 600));
  });
  await page.addInitScript(DENTRO);
  if (o.and) await page.addInitScript(o.and === true ? 'window.__puente()' : o.and);
  if (o.storage)
    await page.addInitScript(s => {
      if (!sessionStorage.__ya) {
        sessionStorage.__ya = 1;
        for (const k in s) localStorage.setItem(k, s[k]);
      }
    }, o.storage);
  await page.goto('http://localhost/' + (o.query || ''));
  await page.waitForFunction(() => window.__E && __E('S.doc') && __E('Store.mode'), null, { timeout: 20000 });
  return page;
}
/* a veces el cierre del navegador no termina: no se espera más de 3 s */
const cerrar = async () => {
  if (br) await Promise.race([br.close(), new Promise(r => setTimeout(r, 3000))]);
  br = null;
  setTimeout(() => process.exit(process.exitCode || 0), 50);
};
module.exports = { abrir, montar, cerrar, browser, VIEJA, NUEVA, SALIDA, html };
