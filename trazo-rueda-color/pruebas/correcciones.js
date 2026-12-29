/* una prueba por cada error corregido de la versión completa.
   node correcciones.js [vieja|nueva] [regex]: en la 2.7 («vieja») la mayoría tiene que fallar */
const { abrir, montar, browser, cerrar, VIEJA, NUEVA } = require('./h'),
  fs = require('fs');
const which = process.argv[2] === 'vieja' ? VIEJA : NUEVA,
  filt = process.argv[3] && new RegExp(process.argv[3]);
const ESC = fs.readFileSync(__dirname + '/escenas.js', 'utf8');
/* utilidades dentro de la página */
const UTIL = `(() => {
  const E = s => __E(s);
  window.ok = (c, m) => { if (!c) throw new Error(m || 'no se cumple') };
  window.eq = (a, b, m) => { const x = JSON.stringify(a), y = JSON.stringify(b); if (x !== y) throw new Error((m ? m + ': ' : '') + 'esperaba ' + String(y).slice(0, 200) + ' y salió ' + String(x).slice(0, 200)) };
  window.cap = i => E('S.doc.layers[' + i + ']');
  window.px = (i, x, y) => __px(cap(i).c, x, y);
  window.comp = () => __hash(E('compositeCanvas(true)'));
  window.pasos = () => E('U.s.length');
  window.aviso = () => { const t = document.querySelector('#toast'); return t.classList.contains('on') ? t.firstChild.textContent : '' };
  window.sinAviso = () => document.querySelector('#toast').classList.remove('on', 'act');
  window.espera = async (f, ms = 4000) => { const t0 = performance.now(); while (!f()) { if (performance.now() - t0 > ms) throw new Error('no llegó: ' + f); await __sleep(10) } };
  window.pedir = (r) => new Promise((res, rej) => { r.onsuccess = () => res(r.result); r.onerror = () => rej(r.error) });
  /* toques con el dedo; el primero es el principal */
  window.dedo = (t, X, Y, id = 11, o = {}) => { const p = __scr(X, Y); __ev(t, p[0], p[1], { pointerId: id, pointerType: 'touch', isPrimary: id === 11, pressure: t === 'pointerup' ? 0 : .5, buttons: t === 'pointerup' ? 0 : 1, width: 20, height: 20, ...o }) };
  window.dedoP = (t, x, y, id = 11, o = {}) => __ev(t, x, y, { pointerId: id, pointerType: 'touch', isPrimary: id === 11, pressure: t === 'pointerup' ? 0 : .5, buttons: t === 'pointerup' ? 0 : 1, width: 20, height: 20, ...o });
  window.pinta = (i, col, x, y, w, h) => { const L = cap(i); L.x.fillStyle = col; L.x.fillRect(x, y, w, h); __E('touch')(L) };
  window.capa = (n, o = {}) => { const d = E('S.doc'), L = E('mkLayer')(n, d.w, d.h); Object.assign(L, o); d.layers.push(L); return L };
  window.texto = (s, X, Y) => { E("setTool('texto')"); __tap(X, Y); const T = document.querySelector('#txEd'); T.value = s; T.dispatchEvent(new Event('input', { bubbles: true })) };
  window.guardado = async () => { await E('flush()'); await espera(() => !E('dirtyDoc(S.doc)')) };
  window.registro = id => E('IDB.get(' + JSON.stringify(id) + ')');
  window.registros = () => E('IDB.all()');
  window.vacio = (w = 200, h = 150) => { __base('simple', w, h); E('(()=>{const L=S.doc.layers[0];L.x.clearRect(0,0,S.doc.w,S.doc.h);touch(L);U.s=[];U.r=[];U.b=0;after()})()') };
})()`;
const P = {},
  T = (n, f, o = {}) => {
    P[n] = { f, o };
  };
module.exports = { P, T };
require('./casos.js');
require('./casos2.js');
require('./casos3.js');
require('./casos4.js');
require('./casos5.js');
require('./casos6.js');
if (require.main === module)
  (async () => {
    const t0 = Date.now(),
      names = Object.keys(P).filter(n => !filt || filt.test(n)),
      L = names.slice(),
      out = {};
    await browser();
    await Promise.all(
      [0, 1, 2, 3].map(async () => {
        while (L.length) {
          const n = L.shift(),
            { f, o } = P[n];
          let p = null;
          try {
            p = await abrir(which, o);
            await p.evaluate(ESC);
            await p.evaluate(UTIL);
            await p.evaluate(() => __fabrica());
            await Promise.race([
              o.node ? o.node(p, { montar, which, UTIL, ESC, VIEJA, NUEVA }) : p.evaluate(f),
              new Promise((_, r) => setTimeout(() => r(new Error('tardó demasiado')), 25000)),
            ]);
            const e = p.errores.filter(x => !/ServiceWorker|fetching the script/.test(x));
            if (e.length && !o.avisos) throw new Error('avisos: ' + e.join(' ; ').slice(0, 500));
            out[n] = '';
          } catch (e) {
            out[n] = String(e.message || e)
              .replace(/^page\.evaluate: (Error: )?/, '')
              .split('\n')
              .slice(0, 2)
              .join(' ')
              .slice(0, 420);
          }
          if (p)
            await p
              .context()
              .close()
              .catch(() => {});
        }
      }),
    );
    const mal = names.filter(n => out[n]);
    for (const n of names) console.log((out[n] ? '✗ ' : '✓ ') + n + (out[n] ? '\n     ' + out[n] : ''));
    console.log(names.length + ' pruebas, ' + mal.length + ' fallan, ' + ((Date.now() - t0) / 1000).toFixed(1) + ' s');
    process.exitCode = mal.length && which === NUEVA ? 1 : 0;
    await cerrar();
  })();
