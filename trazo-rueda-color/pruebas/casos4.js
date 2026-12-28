const { T } = require('./correcciones');

/* ---------- el mismo dibujo en la versión tablet y en la completa ---------- */
const otra = async (p, h, o = {}) => {
  const q = await h.montar(p.context(), h.which, o);
  await q.evaluate(h.ESC);
  await q.evaluate(h.UTIL);
  await q.evaluate(TABLET);
  return q;
};
/* la versión tablet, en miniatura: lo que le llega, y un dibujo suyo que vuelve */
const TABLET = `(() => {
  const P = window.__AND;
  window.id = () => __E('S.doc.id');
  window.archivos = () => P.done.filter(f => f.mode === 'tablet').length;
  window.llego = () => { const f = P.done[P.done.length - 1]; return JSON.parse(new TextDecoder().decode(Uint8Array.from(f.b.map(atob).join(''), c => c.charCodeAt(0)))) };
  window.marcas = o => o.passes.split(':')[1].split(',');
  /* pasa a la tablet, que se queda con el dibujo. Devuelve lo que le llegó */
  window.pasar = async () => { const n = archivos(); await __E('toTablet(true)'); if (archivos() === n) return null; const o = llego(); P.tablet[id()] = marcas(o); return o };
  /* la tablet le pinta una mancha (en x, 10) y lo devuelve, con su marca */
  window.manchar = async (o, x, col = '#00ff00') => {
    const i = await createImageBitmap(await (await fetch(o.layers[0].png)).blob()), c = document.createElement('canvas');
    c.width = o.w; c.height = o.h; const g = c.getContext('2d'); g.drawImage(i, 0, 0); g.fillStyle = col; g.fillRect(x, 10, 10, 10);
    const n = JSON.parse(JSON.stringify(o)); n.layers[0].png = c.toDataURL(); n.passes += ',tablet' + String(x).padStart(4, '0');
    return n;
  };
  window.traer = o => window.trazoRecibir(URL.createObjectURL(new Blob([JSON.stringify(o)])), o.name + '.trazo');
  window.verde = x => px(0, x + 3, 13).join() === '0,255,0,255';
  window.boton = () => document.querySelector('#bTab');
  window.tapado = () => !document.querySelector('#wait').hidden;
  window.preguntan = () => document.querySelector('#dlg').hidden ? '' : document.querySelector('#dT').textContent + ': ' + document.querySelector('#dB').textContent;
  /* un dibujo de 200 × 150 con un cuadro rojo, guardado */
  window.dibujo = async (n = 'Mío') => { vacio(); __E('S.doc').name = n; pinta(0, '#ff0000', 100, 60, 40, 40); __E('meta()'); await guardado(); return id() };
})()`;
const P2 = (n, f, o = {}) =>
  T(
    n,
    async () => {},
    {
      and: true,
      ...o,
      node: async (p, h) => {
        await p.evaluate(TABLET);
        await (o.node ? o.node(p, h) : p.evaluate(f));
      },
    },
  );

P2('en la app, el botón de la barra lleva el dibujo a la versión tablet', async () => {
  await dibujo('Gato');
  __E('toEditor()');
  const b = boton();
  ok(!b.hidden && b.offsetWidth > 60, 'no se ve');
  ok(/Tablet/.test(b.textContent));
  b.click();
  ok(tapado(), 'mientras pasa no se tapa el lienzo');
  await espera(() => archivos() === 1 && !tapado());
  const o = llego();
  eq([o.name, o.w, o.h, o.layers.length], ['Gato', 200, 150, 1]);
  ok(new RegExp('^' + id() + ':[0-9a-z]{6,40}$').test(o.passes), o.passes);
  eq((await registro(id())).passes, o.passes);
});
T('fuera de la app no hay botón para pasar a la versión tablet', async () => {
  const b = document.querySelector('#bTab');
  ok(b.hidden && !b.offsetWidth);
  ok(!__menu('Archivo › Abrir en la versión tablet'));
});
P2('ir y volver con cambios es siempre el mismo dibujo, sin copias', async () => {
  const a = await dibujo();
  let n = 0;
  for (const x of [10, 30, 50]) {
    const o = await pasar();
    eq(marcas(o).length, ++n);
    await traer(await manchar(o, x));
    n++;
    eq([id(), aviso(), preguntan(), tapado(), __E('homeOn()')], [a, '', '', false, false]);
    ok(verde(x), 'falta lo de la tablet');
    eq(px(0, 110, 70), [255, 0, 0, 255]);
    pinta(0, '#0000ff', x, 100, 10, 10);
    await guardado();
  }
  for (const x of [10, 30, 50]) ok(verde(x) && px(0, x + 3, 103)[2] === 255, 'se perdió algo en ' + x);
  eq((await registros()).map(r => r.id), [a]);
});
P2('sin cambios no se manda otra vez: se vuelve al que ya está allá', async () => {
  await dibujo();
  const o = await pasar();
  eq(await pasar(), null);
  eq(window.__AND.log.filter(x => /^volver/.test(x)), ['volver true']);
  eq(archivos(), 1);
  /* allá se borró: hay que mandarlo, y es el mismo */
  window.__AND.tablet = {};
  const p = await pasar();
  eq([p.passes, archivos()], [o.passes, 2]);
  /* con cambios, siempre */
  pinta(0, '#0000ff', 0, 0, 10, 10);
  eq(marcas(await pasar()).length, 2);
  __E('S.doc').name = 'Otro nombre';
  __E('meta()');
  eq(marcas(await pasar()).length, 3);
  eq(await pasar(), null);
});
P2('si no cambió en la tablet, la página sigue como estaba, con todo para deshacer', async () => {
  const a = await dibujo();
  __E('selectLayer(0)');
  __E("setTool('pincel')");
  __stroke([
    [20, 20],
    [60, 60],
  ]);
  const n = pasos();
  ok(n > 0);
  const m = marcas(await pasar());
  __E('showHome()');
  eq(window.trazoSeguir(a, m[0]), true);
  eq([id(), pasos(), __E('homeOn()')], [a, n, false]);
  __E('undo()');
  /* y si aquí ya se siguió dibujando, también */
  eq(window.trazoSeguir(a, m[0]), true);
  eq(window.trazoSeguir(a, 'otramarca'), false);
  eq(window.trazoSeguir('otrodibujo', m[0]), false);
  await __E('newSized(50,50)');
  eq(window.trazoSeguir(a, m[0]), false);
});
P2('si cambió en los dos lados, quedan los dos dibujos y se explica', async () => {
  const a = await dibujo('Casa');
  const o = await pasar();
  pinta(0, '#0000ff', 0, 0, 10, 10);
  await traer(await manchar(o, 30));
  ok(/^Quedaron dos dibujos.*«Casa \(completa\)»/.test(preguntan()), preguntan());
  eq([id(), __E('S.doc.name'), verde(30), px(0, 5, 5)[3]], [a, 'Casa', true, 0]);
  __E('dlgFin(true)');
  await guardado();
  const l = await registros();
  eq(l.length, 2);
  const b = l.find(r => r.id !== a);
  eq([b.name, 'passes' in b, 'passSame' in b], ['Casa (completa)', false, false]);
  /* el que quedó aparte tiene lo que se hizo aquí, y es otro dibujo */
  await __E('openDrawing')(b.id);
  eq([id(), verde(30), px(0, 5, 5)], [b.id, false, [0, 0, 255, 255]]);
  eq(marcas(await pasar()).length, 1);
});
P2('si el de aquí siguió desde el que llega, se abre el de aquí', async () => {
  const a = await dibujo();
  const o = await pasar(),
    v = await manchar(o, 30);
  await traer(v);
  pinta(0, '#0000ff', 0, 0, 10, 10);
  await guardado();
  await traer(v);
  eq([id(), px(0, 5, 5), pasos()], [a, [0, 0, 255, 255], 0]);
  await __E('newSized(50,50)');
  await traer(v);
  eq([id(), px(0, 5, 5), verde(30)], [a, [0, 0, 255, 255], true]);
  eq((await registros()).length, 1);
});
P2('vuelve aunque aquí haya otro dibujo abierto, que queda guardado', async () => {
  const a = await dibujo('Uno'),
    o = await pasar(),
    b = await dibujo('Dos');
  pinta(0, '#0000ff', 0, 0, 10, 10);
  await traer(await manchar(o, 30));
  eq([id(), __E('S.doc.name'), verde(30)], [a, 'Uno', true]);
  await guardado();
  eq((await registros()).map(r => r.id).sort(), [a, b].sort());
  await __E('openDrawing')(b);
  eq(px(0, 5, 5), [0, 0, 255, 255]);
});
P2('si aquí se borró, vuelve a estar', async () => {
  const a = await dibujo(),
    o = await pasar();
  await __E('delDrawing')(a);
  eq((await registros()).length, 0);
  await traer(await manchar(o, 30));
  await guardado();
  eq([id(), verde(30), (await registros()).length], [a, true, 1]);
});
P2(
  'uno que no se puede leer entero queda aparte y no reemplaza al de aquí',
  async () => {
    const a = await dibujo(),
      v = await manchar(await pasar(), 30);
    v.layers.push({ name: 'Rota', png: v.layers[0].png.slice(0, 80) + '%%%' });
    await traer(v);
    ok(id() !== a);
    ok(/no se pudo leer la capa «Rota»/.test(aviso()), aviso());
    await guardado();
    eq((await registros()).length, 2);
    eq(__E('S.doc.ps'), null);
    await __E('openDrawing')(a);
    eq([verde(30), px(0, 110, 70)], [false, [255, 0, 0, 255]]);
    /* uno más grande que lo que entra aquí se achica: tampoco */
    const c = document.createElement('canvas');
    c.width = 5000;
    c.height = 10;
    const g = { ...v, w: 5000, h: 10, layers: [{ name: 'A', png: c.toDataURL() }] };
    await traer(g);
    ok(id() !== a && __E('S.doc.w') === 4096);
    /* y uno que no es un proyecto no cierra nada */
    const b = id();
    await window.trazoRecibir(URL.createObjectURL(new Blob(['hola'])), 'a.trazo');
    eq([id(), tapado(), __E('!!S.modal')], [b, false, false]);
  },
  { avisos: true },
);
P2('un cambio que todavía se está guardando no se pisa', async () => {
  const a = await dibujo('Uno'),
    v = await manchar(await pasar(), 30);
  /* cambia, y se abre otro antes de que termine de guardarse */
  pinta(0, '#0000ff', 0, 0, 10, 10);
  const put = __E('IDB').put;
  __E('IDB').put = async function (...x) {
    await __sleep(150);
    return put.apply(this, x);
  };
  __E('setDoc(blankDoc(60,60))');
  await traer(v);
  __E('IDB').put = put;
  ok(/«Uno \(completa\)»/.test(preguntan()), preguntan());
  __E('dlgFin(true)');
  await guardado();
  const b = (await registros()).find(r => r.id !== a);
  await __E('openDrawing')(b.id);
  eq(px(0, 5, 5), [0, 0, 255, 255]);
});
P2(
  'un cambio que no se pudo guardar tampoco se pisa',
  async () => {
    const a = await dibujo('Uno'),
      v = await manchar(await pasar(), 30);
    const d = __E('S.doc'),
      put = __E('IDB').put;
    pinta(0, '#0000ff', 0, 0, 10, 10);
    __E('IDB').put = () => Promise.reject(new Error('disco'));
    __E('setDoc(blankDoc(60,60))');
    await espera(() => __E('PEND.size') === 1);
    __E('IDB').put = put;
    await traer(v);
    ok(id() !== a && verde(30), 'tenía que quedar aparte');
    ok(!d.gone);
    __E('retry(0)');
    await espera(() => !__E('PEND.size'));
    await guardado();
    eq((await registros()).length, 2);
    await __E('openDrawing')(a);
    eq(px(0, 5, 5), [0, 0, 255, 255]);
  },
  { avisos: true },
);
P2('lo que se exporta no lleva las marcas, y lo que se abre a mano es un dibujo nuevo', async () => {
  const a = await dibujo(),
    o = await pasar();
  await __E('saveProject()');
  const s = llego();
  eq(['passes' in s, 'passSame' in s], [false, false]);
  await __E('openProject')(new File([JSON.stringify(await manchar(o, 30))], 'a.trazo'));
  ok(id() !== a && verde(30));
  eq(aviso(), 'Proyecto abierto');
  await guardado();
  eq((await registros()).length, 2);
  ok(!('passes' in (await registro(id()))));
  ok(!('_x' in (await registro(id()))));
});
P2('las marcas siguen al recargar la página', null, {
  node: async (p, h) => {
    const [a, m] = await p.evaluate(async () => {
      const a = await dibujo();
      __E('toEditor()');
      return [a, marcas(await pasar())];
    });
    const q = await otra(p, h, { and: true, query: '?reanudar=1' });
    await q.waitForFunction(a => __E('S.doc.id') === a, a);
    await q.evaluate(
      async ([a, m]) => {
        eq(window.trazoSeguir(a, m[0]), true);
        window.__AND.tablet[a] = m;
        eq(await pasar(), null);
        eq(window.__AND.log.includes('volver true'), true);
        pinta(0, '#0000ff', 0, 0, 10, 10);
        await guardado();
      },
      [a, m],
    );
    const r = await otra(p, h, { and: true, query: '?reanudar=1' });
    await r.waitForFunction(a => __E('S.doc.id') === a, a);
    await r.evaluate(
      async ([a, m]) => {
        window.__AND.tablet[a] = m;
        const o = await pasar();
        eq(marcas(o).length, 2);
        eq(marcas(o)[0], m[0]);
      },
      [a, m],
    );
  },
});
P2('un lienzo en blanco también pasa, y vuelve sin copias', async () => {
  const a = id(),
    o = await pasar();
  eq((await registros()).length, 0);
  eq(await pasar(), null);
  await traer(await manchar(o, 30));
  await guardado();
  eq([id(), verde(30), (await registros()).length], [a, true, 1]);
});
P2('mientras pasa no se puede dibujar ni salir, y no pasa dos veces', async () => {
  await dibujo();
  __E('toEditor()');
  const n = pasos(),
    dos = [__E('toTablet(true)'), __E('toTablet(true)')];
  boton().click();
  ok(tapado());
  eq(window.trazoBack(), true);
  eq(__E('homeOn()'), false);
  __E('newLayer()');
  eq([pasos(), __E('S.doc.layers.length')], [n, 1]);
  await Promise.all(dos);
  eq([archivos(), tapado(), __E('!!S.modal')], [1, false, false]);
  __E('newLayer()');
  eq(__E('S.doc.layers.length'), 2);
});
P2(
  'si no se puede pasar, avisa, y el dibujo sigue aquí y puede pasar después',
  async () => {
    const a = await dibujo(),
      end = window.TrazoAndroid.end;
    window.TrazoAndroid.end = id => (end(id), 'error: disco');
    await __E('toTablet(true)');
    ok(/No se pudo pasar el dibujo a la versión tablet/.test(aviso()), aviso());
    eq([id(), tapado(), __E('!!S.modal')], [a, false, false]);
    window.TrazoAndroid.end = end;
    window.__AND.done.length = 0;
    const o = await pasar();
    eq([o.passes, (await registro(a)).passes], [o.passes, o.passes]);
  },
  { avisos: true },
);
P2('con un ajuste abierto no pasa: primero hay que terminarlo', async () => {
  await dibujo();
  __E('adjBC()');
  await espera(() => __E('!!S.modal'));
  await __E('toTablet(true)');
  eq([archivos(), tapado()], [0, false]);
  ok(/Primero acepta o cancela/.test(aviso()), aviso());
});
P2('al volver se sigue en el mismo lugar del lienzo', async () => {
  await dibujo();
  const o = await pasar();
  __E('zoomAt(300,200,2.5)');
  __E('S.v').r = 0.4;
  const v = JSON.stringify(__E('S.v'));
  await traer(await manchar(o, 30));
  eq([JSON.stringify(__E('S.v')), __E('S.fitted')], [v, false]);
  __E('fit()');
  await traer(await manchar(llego(), 50));
  eq(__E('S.fitted'), true);
});
P2('los nombres largos y los píxeles casi transparentes no cambian al ir y volver', async () => {
  await dibujo('N'.repeat(60));
  const L = cap(0),
    g = L.x.createImageData(200, 150);
  L.name = 'Capa con un nombre largo '.repeat(3).slice(0, 60);
  let s = 7;
  for (let i = 0; i < g.data.length; i++) {
    s = (Math.imul(s, 1103515245) + 12345) & 0x7fffffff;
    /* sin el lugar donde la tablet pinta */
    g.data[i] = Math.floor(i / 800) < 25 ? 0 : (s >> 16) & 255;
  }
  L.x.putImageData(g, 0, 0);
  __E('touch')(L);
  __E('meta()');
  const abajo = () => px(0, 0, 25, 200, 125).join(),
    h = abajo();
  for (let i = 0; i < 6; i++) await traer(await manchar(await pasar(), 10 + i * 20));
  eq([__E('S.doc.name'), cap(0).name], ['N'.repeat(60), 'Capa con un nombre largo '.repeat(3).slice(0, 60)]);
  ok(abajo() === h, 'cambiaron los píxeles');
});
P2('el botón se ve en todos los anchos y no tapa a los demás', null, {
  node: async p => {
    await p.evaluate(() => __E('toEditor()'));
    for (const [w, h] of [
      [1280, 800],
      [1205, 753],
      [753, 1205],
      [597, 753],
      [400, 753],
    ]) {
      await p.setViewportSize({ width: w, height: h });
      await p.evaluate(async w => {
        await __raf(3);
        const r = boton().getBoundingClientRect();
        ok(r.width >= 40 && r.left >= 0 && r.right <= w, w + ': ' + r.left + '–' + r.right);
        const m = document.elementFromPoint((r.left + r.right) / 2, (r.top + r.bottom) / 2);
        ok(boton().contains(m), w + ': lo tapa ' + m.id);
        for (const b of document.querySelectorAll('#mbar button, #mbar input')) {
          if (b === boton() || !b.offsetWidth) continue;
          const q = b.getBoundingClientRect();
          ok(q.right <= r.left + 1 || q.left >= r.right - 1, w + ': se encima con ' + b.id);
          ok(q.left >= 0 && q.right <= w + 1, w + ': no entra ' + b.id + ' ' + q.right);
        }
        eq(/Tablet/.test(boton().innerText), w > 480, 'el nombre a ' + w);
        /* está siempre en el mismo lugar: lo que dice la barra cambia solo (se guarda, se cambia el nombre), y no se puede correr
           justo cuando se va a tocar */
        for (const t of ['', 'Guardando…', 'Guardado en este dispositivo', 'Sin guardado: exporta tu imagen'])
          for (const n of ['x', 'N'.repeat(60)]) {
            document.querySelector('#status').textContent = t;
            document.querySelector('#docName').value = n;
            const q = boton().getBoundingClientRect();
            eq([q.left, q.right, q.top], [r.left, r.right, r.top], w + ': se corre con «' + t + '»');
          }
      }, w);
    }
  },
});
T(
  'una apertura que se cancela no deja el lienzo bloqueado',
  async () => {
    vacio();
    pinta(0, '#ff0000', 10, 10, 20, 20);
    __E('meta()');
    await guardado();
    const a = __E('S.doc.id');
    __E('setDoc(blankDoc(60,60))');
    const p = __E('openDrawing')(a, 1);
    ok(__E('!!S.modal'));
    /* mientras se abre, se pide otro que ya no existe */
    await __E('openDrawing')('noexiste', 1);
    await p;
    eq(__E('!!S.modal'), false);
    __E('newLayer()');
    eq(__E('S.doc.layers.length'), 2);
  },
  { avisos: true },
);
