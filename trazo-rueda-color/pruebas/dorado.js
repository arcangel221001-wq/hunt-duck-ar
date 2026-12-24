/* corre todas las escenas en una página y guarda el resultado */
const { abrir, cerrar, VIEJA, NUEVA, SALIDA } = require('./h'),
  fs = require('fs');
(async () => {
  const which = process.argv[2] || 'vieja',
    filt = process.argv[3] ? new RegExp(process.argv[3]) : null,
    t0 = Date.now();
  const esc = fs.readFileSync(__dirname + '/escenas.js', 'utf8'),
    out = {};
  const N = 4,
    pages = [];
  for (let i = 0; i < N; i++) {
    const p = await abrir(which === 'vieja' ? VIEJA : NUEVA);
    await p.evaluate(esc);
    pages.push(p);
  }
  let names = await pages[0].evaluate(() => Object.keys(__ESC));
  if (filt) names = names.filter(n => filt.test(n));
  const L = names.slice();
  await Promise.all(
    pages.map(async p => {
      while (L.length) {
        const n = L.shift();
        p.errores.length = 0;
        out[n] = await p.evaluate(n => __corre(n), n);
        const e = p.errores.filter(x => !/ServiceWorker|fetching the script/.test(x));
        if (e.length) out[n].log = e;
      }
    }),
  );
  const o = {};
  for (const n of names) o[n] = out[n];
  fs.writeFileSync(SALIDA + `/dorado-${which}${filt ? '-parcial' : ''}.json`, JSON.stringify(o));
  const mal = names.filter(n => out[n].err || out[n].err2 || out[n].log);
  console.log(names.length, 'escenas', ((Date.now() - t0) / 1000).toFixed(1) + ' s; con error:', mal.length);
  for (const n of mal) console.log(' ·', n, '→', out[n].err || '', out[n].err2 || '', (out[n].log || []).join(' ; ').slice(0, 300));
  await cerrar();
})();
