/* tiempos de lo que más se usa, en un dibujo grande: node medir.js vieja|nueva */
const { abrir, cerrar, VIEJA, NUEVA } = require('./h'),
  fs = require('fs');
const file = process.argv[2] === 'vieja' ? VIEJA : NUEVA,
  ESC = fs.readFileSync(__dirname + '/escenas.js', 'utf8');
(async () => {
  const p = await abrir(file, {});
  await p.evaluate(ESC);
  await p.evaluate(() => __fabrica());
  const r = await p.evaluate(async () => {
    const VV = document.querySelector('#view').getContext('2d'),
      cuadro = () => {
        const r = window.requestAnimationFrame;
        window.requestAnimationFrame = () => 0;
        try {
          __E('S.dirty=true;frame()');
        } finally {
          window.requestAnimationFrame = r;
        }
        VV.getImageData(0, 0, 1, 1);
      };
    const out = {},
      med = a => {
        a.sort((x, y) => x - y);
        return +a[a.length >> 1].toFixed(2);
      },
      t = () => performance.now(),
      E = s => __E(s);
    E("setDoc(blankDoc(2560,1600));closeHome();S.finger='auto'");
    for (let i = 0; i < 5; i++) {
      const L = E('curL()');
      L.x.fillStyle = ['#c84', '#48c', '#4a6', '#a4c', '#cc3'][i];
      for (let k = 0; k < 60; k++) L.x.fillRect((k * 397) % 2500, (k * 211) % 1500, 90, 60);
      E('touch')(L);
      if (i < 4) E('newLayer()');
    }
    E('meta();U.s=[];after()');
    await __raf(3);
    const trazo = async (tool, size, n = 90) => {
      E("setTool('" + tool + "')");
      E('BR.' + tool + '.size=' + size);
      const mv = [],
        fr = [];
      const a = __scr(400, 400);
      __ev('pointerdown', ...a);
      for (let i = 1; i < n; i++) {
        const q = __scr(400 + i * 18, 400 + 300 * Math.sin(i / 9));
        let z = t();
        __ev('pointermove', ...q, { pressure: 0.3 + 0.5 * Math.abs(Math.sin(i / 14)) });
        mv.push(t() - z);
        z = t();
        cuadro();
        fr.push(t() - z);
        if (i % 15 === 0) await __raf(1);
      }
      const z = t();
      __ev('pointerup', ...__scr(2000, 400), { pressure: 0 });
      return { mover: med(mv), cuadro: med(fr), soltar: +(t() - z).toFixed(1) };
    };
    out.pincel = await trazo('pincel', 40);
    out.pluma = await trazo('pluma', 12);
    out.aero = await trazo('aero', 200);
    out.dedo = await trazo('dedo', 60);
    let z = t();
    for (let i = 0; i < 4; i++) E('undo()');
    out.deshacer = +((t() - z) / 4).toFixed(1);
    z = t();
    for (let i = 0; i < 4; i++) E('redo()');
    out.rehacer = +((t() - z) / 4).toFixed(1);
    const vista = [];
    for (let i = 0; i < 40; i++) {
      E('S.v.x+=7;S.v.y+=3;S.dirty=true');
      z = t();
      cuadro();
      vista.push(t() - z);
    }
    out.moverVista = med(vista);
    z = t();
    E('renderLayers()');
    await __raf(2);
    out.panelCapas = +(t() - z).toFixed(1);
    z = t();
    await E('(typeof flush==="function"?flush():save())');
    out.guardar = Math.round(t() - z);
    E("setTool('pincel')");
    __stroke([
      [300, 300],
      [900, 700],
    ]);
    z = t();
    await E('(typeof flush==="function"?flush():save())');
    out.guardarUnaCapa = Math.round(t() - z);
    z = t();
    const b = await E('projectBlob(S.doc)');
    out.proyecto = Math.round(t() - z);
    /* un .trazo de unos 60 MB */
    const u = new Uint8Array(6e6);
    for (let i = 0; i < u.length; i += 65536) crypto.getRandomValues(u.subarray(i, Math.min(u.length, i + 65536)));
    let s = '';
    for (let i = 0; i < u.length; i += 32768) s += String.fromCharCode(...u.subarray(i, i + 32768));
    const g = 'data:image/png;base64,' + btoa(s),
      f = new File(
        [
          '{"app":"trazo","w":100,"h":100,"layers":[' +
            Array.from({ length: 8 }, (_, i) => '{"name":"C' + i + '","png":"')
              .map((h, i) => (i ? ',' : '') + h + g + '"}')
              .join('') +
            ']}',
        ],
        'x.trazo',
      );
    z = t();
    try {
      await E('readProject')(f);
      out.leer60MB = Math.round(t() - z);
    } catch (e) {
      out.leer60MB = 'error ' + e.message;
    }
    return out;
  });
  console.log(process.argv[2], JSON.stringify(r));
  await cerrar();
})();
