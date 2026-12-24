/* node azar.js [cuántas semillas] [desde] [pasos] [vieja|nueva] [--d3] [--log] */
const { abrir, browser, cerrar, VIEJA, NUEVA } = require('./h'),
  fs = require('fs');
const a = process.argv.slice(2).filter(x => !x.startsWith('--')),
  N = +a[0] || 40,
  D = +a[1] || 1,
  K = +a[2] || 45,
  file = a[3] === 'vieja' ? VIEJA : NUEVA,
  d3 = process.argv.includes('--d3'),
  verLog = process.argv.includes('--log');
const ESC = fs.readFileSync(__dirname + '/escenas.js', 'utf8'),
  AZ = fs.readFileSync(__dirname + '/azar-dentro.js', 'utf8');
(async () => {
  const t0 = Date.now(),
    L = Array.from({ length: N }, (_, i) => D + i),
    mal = [];
  let pasos = 0;
  await browser();
  await Promise.all(
    [0, 1, 2, 3].map(async () => {
      while (L.length) {
        const s = L.shift();
        let p = null,
          r;
        try {
          p = await abrir(file, {});
          await p.evaluate(ESC);
          await p.evaluate(AZ);
          await p.evaluate(() => __fabrica());
          r = await Promise.race([
            p.evaluate(([s, k, o]) => __azar(s, k, o), [s, K, { d3 }]),
            new Promise((_, j) => setTimeout(() => j(new Error('tardó demasiado')), 45000)),
          ]);
        } catch (e) {
          r = {
            ok: false,
            err: String(e.message || e).slice(0, 300),
            log: p
              ? await Promise.race([p.evaluate(() => window.__log || []), new Promise(r => setTimeout(() => r(['(página trabada)']), 1500))]).catch(() => [])
              : [],
          };
        }
        const e = p ? p.errores.filter(x => !/ServiceWorker|fetching the script/.test(x)) : [];
        if (r.ok && e.length) {
          r.ok = false;
          r.err = 'avisos: ' + e.join(' ; ').slice(0, 700);
        } else if (!r.ok && e.length) r.err += '\n     avisos: ' + e.join(' ; ').slice(0, 500);
        if (r.ok) pasos += r.n;
        else mal.push([s, r]);
        if (p)
          await p
            .context()
            .close()
            .catch(() => {});
      }
    }),
  );
  mal.sort((x, y) => x[0] - y[0]);
  for (const [s, r] of mal)
    console.log(
      '✗ semilla ' + s + ': ' + r.err.split('\n').slice(0, 5).join('\n     ') + '\n     ' + (verLog ? r.log.join(' | ') : '… ' + r.log.slice(-7).join(' | ')),
    );
  console.log(
    N + ' semillas × ' + K + ' acciones: ' + mal.length + ' fallan; ' + pasos + ' pasos deshechos y rehechos; ' + ((Date.now() - t0) / 1000).toFixed(1) + ' s',
  );
  process.exitCode = mal.length ? 1 : 0;
  await cerrar();
})();
