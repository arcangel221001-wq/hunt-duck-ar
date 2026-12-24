/* compara el estado final (a), tras deshacer todo (b) y tras rehacer (c) de cada escena entre la página 2.7 y la nueva.
   node comparar.js [regex] [--px]: con --px vuelve a correr las que difieren en las dos páginas y mide cuánto cambia cada píxel */
const fs = require('fs'),
  { abrir, cerrar, VIEJA, NUEVA, SALIDA } = require('./h');
const px = process.argv.includes('--px'),
  f = process.argv.slice(2).find(a => !a.startsWith('--')),
  re = f && new RegExp(f);
const V = JSON.parse(fs.readFileSync(SALIDA + '/dorado-vieja.json')),
  N = JSON.parse(fs.readFileSync(SALIDA + '/dorado-nueva.json'));
let OK = {};
try {
  OK = require('./explicadas.js');
} catch (e) {}
const campos = (a, b, pre = '') => {
  const r = [];
  if (!a || !b) return a === b ? r : [pre + (a ? 'falta en la nueva' : 'solo en la nueva')];
  for (const k of new Set([...Object.keys(a), ...Object.keys(b)])) {
    const x = a[k],
      y = b[k];
    if (JSON.stringify(x) === JSON.stringify(y)) continue;
    if (k === 'L' && x && y && x.length === y.length) {
      x.forEach((l, i) => r.push(...campos(l, y[i], pre + 'L' + i + '.')));
      continue;
    }
    r.push(
      pre + k + (typeof x === 'object' || k === 'h' || k === 'm' || k.startsWith('comp') || k === 'sel' ? '' : ` ${JSON.stringify(x)}→${JSON.stringify(y)}`),
    );
  }
  return r;
};
const dif = [];
let n = 0;
for (const k of Object.keys(V)) {
  if (re && !re.test(k)) continue;
  if (!(k in N)) {
    console.log('no está en la nueva:', k);
    continue;
  }
  n++;
  const v = V[k],
    w = N[k],
    c = [];
  if (v.err || w.err) c.push(`err ${v.err || '-'} → ${w.err || '-'}`);
  for (const z of ['a', 'b', 'c', 'l', 'x']) {
    const d = campos(v[z], w[z]);
    if (d.length) c.push(z + ': ' + d.join(', '));
  }
  if (w.log) c.push('avisos: ' + w.log.join(' ; ').slice(0, 300));
  if (c.length) dif.push([k, c]);
}
const sin = dif.filter(([k]) => !Object.keys(OK).some(p => new RegExp(p).test(k)));
console.log(n, 'escenas;', dif.length, 'distintas;', sin.length, 'sin explicar');
for (const [k, c] of px ? [] : sin) console.log(' ·', k, '\n     ' + c.join('\n     '));
(async () => {
  if (px && sin.length) {
    const esc = fs.readFileSync(__dirname + '/escenas.js', 'utf8');
    const P = await Promise.all(
        [VIEJA, NUEVA].map(async f => {
          const p = await abrir(f);
          await p.evaluate(esc);
          return p;
        }),
      ),
      aux = await abrir(NUEVA);
    for (const [k, c] of sin) {
      const im = await Promise.all(
        P.map(p =>
          p.evaluate(async k => {
            try {
              await __ESC[k]();
              await __libreYa();
            } catch (e) {
              return String(e);
            }
            const c = __E(
              'S.doc.layers.map(L=>L.c.toDataURL()).concat(S.doc.layers.filter(L=>L.mask).map(L=>L.mask.c.toDataURL()),[compositeCanvas(false).toDataURL()],S.sel?[S.sel.c.toDataURL()]:[])',
            );
            __E('if(dlgFin)dlgFin(null)');
            __E("S.te&&textCancel();S.tf&&tfCancel();setTool('pincel')");
            return c;
          }, k),
        ),
      );
      const r =
        Array.isArray(im[0]) && Array.isArray(im[1]) && im[0].length === im[1].length
          ? await aux.evaluate(async im => {
              const I = async u => {
                const b = new Image();
                b.src = u;
                await b.decode();
                const c = document.createElement('canvas');
                c.width = b.width;
                c.height = b.height;
                c.getContext('2d').drawImage(b, 0, 0);
                return c.getContext('2d').getImageData(0, 0, b.width, b.height);
              };
              const o = [];
              for (let i = 0; i < im[0].length; i++) {
                const a = await I(im[0][i]),
                  b = await I(im[1][i]);
                if (a.width !== b.width || a.height !== b.height) {
                  o.push(`${a.width}x${a.height}→${b.width}x${b.height}`);
                  continue;
                }
                let mx = 0,
                  n = 0,
                  s = 0;
                const M = [0, 0];
                for (let j = 0; j < a.data.length; j += 4) {
                  const A = a.data[j + 3],
                    B = b.data[j + 3];
                  let d = Math.abs(A - B);
                  for (let q = 0; q < 3; q++) d = Math.max(d, Math.abs(a.data[j + q] * A - b.data[j + q] * B) / 255);
                  if (d > 0.5) {
                    n++;
                    s += d;
                    if (d > mx) {
                      mx = d;
                      M[0] = (j / 4) % a.width;
                      M[1] = (j / 4 / a.width) | 0;
                    }
                  }
                }
                o.push(n ? `${n} px, máx ${mx.toFixed(0)} en ${M}, media ${(s / n).toFixed(1)}` : '=');
              }
              return o;
            }, im)
          : ['no comparable ' + im.map(x => (Array.isArray(x) ? x.length : x))];
      console.log(' ·', k, '\n     ' + c.join('\n     ') + '\n     px: ' + r.join(' | '));
    }
  }
  await cerrar();
})();
