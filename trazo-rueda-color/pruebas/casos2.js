const { T } = require('./correcciones'),
  fs = require('fs'),
  path = require('path');
const RAIZ = path.join(__dirname, '../../trazo-nativo/app/');
const COMPLETA = path.join(RAIZ, 'src/test/resources/trazo/completa.trazo'),
  NATIVO = path.join(__dirname, 'muestras/nativo.trazo');
const otra = async (p, h, o = {}) => {
  const q = await h.montar(p.context(), h.which, o);
  await q.evaluate(h.ESC);
  await q.evaluate(h.UTIL);
  return q;
};

/* ---------- la app (puente TrazoAndroid) ---------- */
T(
  'un dibujo de la versión tablet se abre, se puede seguir y vuelve con sus datos',
  async () => {
    await window.trazoRecibir('/llevar/a/nativo.trazo', 'nativo.trazo');
    await espera(() => __E('S.doc.w') === 40);
    const d = __E('S.doc');
    eq([d.w, d.h, d.name, d.dpi], [40, 30, 'Prueba «ñ»', 300]);
    ok(window.__AND.log.includes('soltar /llevar/a/nativo.trazo'), 'no avisó que lo leyó');
    eq(d.layers.map(l => [l.name, l.op, l.vis, l.blend]).slice(0, 2), [
      ['Fondo', 1, true, 'source-over'],
      ['Tinta "1" «ñ»', 0.5, false, 'multiply'],
    ]);
    const o0 = JSON.parse(await (await fetch('/llevar/a/nativo.trazo')).text());
    __E('selectLayer(0)');
    __E("setTool('pincel')");
    __stroke([
      [5, 5],
      [30, 20],
    ]);
    await __E('toTablet(true)');
    const f = window.__AND.done.pop();
    eq([f.mode, f.fn], ['tablet', 'Prueba «ñ».trazo']);
    const bin = f.b.map(atob).join(''),
      o = JSON.parse(new TextDecoder().decode(Uint8Array.from(bin, c => c.charCodeAt(0))));
    eq(o.layers.length, o0.layers.length);
    const pocos = ['id', 'a', 'png', 'mask', 'blend', 'lock', 'clip', 'em', 'text', 'fx', 'd3'];
    o0.layers.forEach((l, i) => {
      for (const k in l) if (!pocos.includes(k)) eq(o.layers[i][k], l[k], 'capa ' + i + '.' + k);
    });
    for (const k in o0) if (!['v', 'layers', 'cur', 'updated', 'created'].includes(k)) eq(o[k], o0[k], k);
  },
  { and: true, files: { '/llevar/a/nativo.trazo': fs.readFileSync(NATIVO) } },
);
T(
  'un .trazo de la versión completa anterior se abre igual',
  async () => {
    await window.trazoRecibir('/llevar/c.trazo', 'c.trazo');
    await espera(() => __E('S.doc.w') === 64);
    const o = JSON.parse(await (await fetch('/llevar/c.trazo')).text()),
      d = __E('S.doc');
    eq(
      d.layers.map(l => l.name),
      o.layers.map(l => l.name),
    );
    eq(
      d.layers.map(l => l.op),
      o.layers.map(l => l.op),
    );
    eq(
      d.layers.map(l => !!l.mask),
      o.layers.map(l => !!l.mask),
    );
  },
  { and: true, files: { '/llevar/c.trazo': fs.readFileSync(COMPLETA) } },
);
T(
  'si la app no puede guardar un archivo, avisa y suelta lo empezado',
  async () => {
    __base('simple', 900, 700);
    const A = window.TrazoAndroid;
    for (const [f, v] of [
      ['begin', ''],
      ['chunk', false],
      ['end', 'error: disco'],
      ['end', ''],
    ]) {
      const g = A[f];
      A[f] =
        f === 'begin'
          ? () => v
          : (...a) => {
              if (f === 'end') g(...a);
              return v;
            };
      const n = window.__AND.log.length;
      await __E('saveProject()');
      ok(/No se pudo/.test(aviso()), f + ': ' + aviso());
      if (f !== 'begin')
        ok(
          window.__AND.log.slice(n).some(x => /^abort/.test(x)),
          f + ' sin abort',
        );
      A[f] = g;
      sinAviso();
    }
    await __E('saveProject()');
    eq(aviso(), 'Guardado');
  },
  { and: true, avisos: true },
);
T(
  'un archivo grande pasa a la app por partes y llega completo',
  async () => {
    __base('simple', 1400, 1100);
    const x = cap(0).x,
      g = x.createImageData(1400, 1100);
    let s = 7;
    for (let i = 0; i < g.data.length; i++) {
      s = (Math.imul(s, 1103515245) + 12345) & 0x7fffffff;
      g.data[i] = i % 4 === 3 ? 255 : (s >> 16) & 255;
    }
    x.putImageData(g, 0, 0);
    __E('touch')(cap(0));
    __E('meta()');
    const h = __hash(cap(0).c);
    await __E('saveProject()');
    const f = window.__AND.done.pop();
    ok(f.b.length > 2, 'partes: ' + f.b.length);
    const u = f.b.map(b => Uint8Array.from(atob(b), c => c.charCodeAt(0))),
      o = JSON.parse(await new Blob(u).text()),
      i = await createImageBitmap(await (await fetch(o.layers[0].png)).blob()),
      c = document.createElement('canvas');
    c.width = 1400;
    c.height = 1100;
    c.getContext('2d').drawImage(i, 0, 0);
    eq(__hash(c), h);
  },
  { and: true },
);
T(
  'el botón «atrás» cierra lo que esté abierto, de a uno, y en el inicio deja salir',
  async () => {
    __base('multi');
    const b = () => window.trazoBack();
    __E('openMenu(1,document.querySelector("#menus button"))');
    eq([b(), document.querySelector('#menu').hidden], [true, true]);
    __E('adjBC()');
    await __raf(1);
    eq([b(), document.querySelector('#dlg').hidden], [true, true]);
    await __libreYa();
    __E('openGal()');
    await __sleep(50);
    eq([b(), document.querySelector('#gal').hidden], [true, true]);
    __E('radOpen()');
    ok(b());
    await __sleep(300);
    ok(document.querySelector('#rad').hidden, 'menú radial');
    __E("setTool('frect');OPT.shFill=true");
    __stroke([
      [70, 20],
      [90, 40],
      [110, 60],
    ]);
    eq([b(), !!__E('S.vs')], [true, false]);
    __E("setTool('transf')");
    eq([b(), !!__E('S.tf')], [true, false]);
    __E("setTool('lazopol')");
    __tap(20, 20);
    eq([b(), !!__E('S.poly')], [true, false]);
    eq([b(), document.querySelector('#home').hidden], [true, false]);
    eq(b(), false);
  },
  { and: true },
);
T('la app sabe si se está dibujando, y al recrearse vuelve al mismo dibujo', null, {
  and: true,
  node: async (p, h) => {
    const a = await p.evaluate(async () => {
      __base('multi');
      __E("setTool('pincel')");
      __stroke([
        [30, 30],
        [120, 90],
      ]);
      window.trazoFlush();
      await __E('chain');
      return { id: __E('S.doc.id'), e: __estado(), log: window.__AND.log };
    });
    if (!a.log.includes('ed true')) throw new Error('no avisó: ' + a.log);
    const q = await otra(p, h, { and: true, query: '?reanudar=1' });
    await q.waitForFunction(id => __E('S.doc.id') === id, a.id, { timeout: 8000 });
    const b = await q.evaluate(() => ({ e: __estado(), home: !document.querySelector('#home').hidden, m: !!__E('S.modal') }));
    for (const k of ['u', 'r', 'sel', 'qm']) {
      delete a.e[k];
      delete b.e[k];
    }
    for (const l of [...a.e.L, ...b.e.L]) delete l.em;
    if (JSON.stringify(a.e) !== JSON.stringify(b.e)) throw new Error('no es el mismo dibujo');
    if (b.home || b.m) throw new Error('quedó en el inicio o trabado');
  },
});
T('mientras se abre el dibujo al volver no se puede pintar en el lienzo vacío', null, {
  and: true,
  node: async (p, h) => {
    const id = await p.evaluate(async () => {
      __base('multi', 900, 700);
      window.trazoFlush();
      await __E('chain');
      return __E('S.doc.id');
    });
    const q = await h.montar(p.context(), h.which, {
      and: `window.__puente();(()=>{const f=IDBObjectStore.prototype.get;IDBObjectStore.prototype.get=function(...a){window.__lee=1;return f.apply(this,a)};const g=window.createImageBitmap;window.createImageBitmap=async(...a)=>{await new Promise(r=>setTimeout(r,250));return g.apply(window,a)}})()`,
      query: '?reanudar=1',
    });
    await q.evaluate(h.ESC);
    await q.evaluate(h.UTIL);
    const r = await q.evaluate(async id => {
      const antes = __E('S.doc.id');
      __E("setTool('pincel')");
      __stroke([
        [30, 30],
        [120, 90],
      ]);
      const n = __E('U.s.length');
      await espera(() => __E('S.doc.id') === id, 9000);
      return { antes: antes !== id, n, u: __E('U.s.length') };
    }, id);
    if (!r.antes) throw new Error('la prueba llegó tarde');
    if (r.n || r.u) throw new Error('se pintó: ' + JSON.stringify(r));
  },
});
T('los ajustes, la herramienta y los colores se recuerdan al volver a abrir', null, {
  node: async (p, h) => {
    await p.evaluate(async () => {
      __base();
      __E("setTool('rotulador');setColor('#12ab56');setBg('#fe1200')");
      const i = document.querySelector('#obar input[type=range]');
      i.value = +i.min + (i.max - i.min) * 0.4;
      i.dispatchEvent(new Event('input', { bubbles: true }));
      i.dispatchEvent(new Event('change', { bubbles: true }));
      window.__s = __E('JSON.stringify([S.tool,S.fg,S.bg,BR.rotulador])');
      window.trazoFlush();
      await __E('chain');
    });
    const a = await p.evaluate(() => window.__s),
      q = await otra(p, h),
      b = await q.evaluate(() => __E('JSON.stringify([S.tool,S.fg,S.bg,BR.rotulador])'));
    if (a !== b) throw new Error(a + ' → ' + b);
  },
});
T('los datos guardados por la 2.7 se abren en la nueva', null, {
  node: async (p, h) => {
    const v = await h.montar(p.context(), h.VIEJA, {});
    await v.evaluate(h.ESC);
    await v.evaluate(h.UTIL);
    const a = await v.evaluate(async () => {
      __base('multi');
      __E("setTool('pincel')");
      __stroke([
        [30, 30],
        [120, 90],
      ]);
      await __E('(typeof flush==="function"?flush():save())');
      await __sleep(200);
      return { id: __E('S.doc.id'), e: __estado() };
    });
    const r = await p.evaluate(async id => {
      await __E('openDrawing')(id);
      return __estado();
    }, a.id);
    for (const k of ['u', 'r', 'sel', 'qm']) {
      delete a.e[k];
      delete r[k];
    }
    for (const l of [...a.e.L, ...r.L]) delete l.em;
    if (JSON.stringify(a.e) !== JSON.stringify(r)) throw new Error('cambió: ' + JSON.stringify(a.e).slice(0, 300) + ' → ' + JSON.stringify(r).slice(0, 300));
  },
});
T('lo que guarda la nueva se abre en la 2.7 (por si hay que volver atrás)', null, {
  node: async (p, h) => {
    const a = await p.evaluate(async () => {
      __base('multi');
      __E("setTool('pincel')");
      __stroke([
        [30, 30],
        [120, 90],
      ]);
      await __E('flush()');
      return { id: __E('S.doc.id'), e: __estado() };
    });
    const v = await h.montar(p.context(), h.VIEJA, {});
    await v.evaluate(h.ESC);
    const r = await v.evaluate(async id => {
      await __E('openDrawing')(id);
      return __estado();
    }, a.id);
    for (const k of ['u', 'r', 'sel', 'qm']) {
      delete a.e[k];
      delete r[k];
    }
    for (const l of [...a.e.L, ...r.L]) delete l.em;
    if (JSON.stringify(a.e) !== JSON.stringify(r)) throw new Error('cambió');
  },
});

/* ---------- guardado en la cuenta (simulado) ---------- */
const NUBE = `(() => { const falla = { n: 0 }; window.__falla = falla; const cod = c => Object.assign(new Error(c), { code: c }), op = async (...a) => { if (falla.n > 0) { falla.n--; throw cod(falla.c || 'store_unavailable') } return JSON.parse(await window.__nubeOp(JSON.stringify(a)) || 'null') };
  const snap = (id, d) => ({ id, exists: d != null, data: () => d && JSON.parse(JSON.stringify(d)) }), doc = id => ({ get: async () => snap(id, await op('get', id)), set: async o => { await op('set', id, o) }, delete: async () => { await op('del', id) } });
  const lista = { orderBy: () => lista, limit: () => lista, get: async () => ({ docs: (await op('all')).map(([k, v]) => snap(k, v)) }) };
  const cosas = { db: { collection: p => { window.__ruta = p; return { doc, orderBy: () => lista } } }, assets: { upload: async (b, o) => { const u = await new Promise(r => { const f = new FileReader(); f.onload = () => r(f.result); f.readAsDataURL(b) }); return { id: await op('up', u, o && o.type) } }, delete: async id => { await op('rm', id) } }, user: { id: async () => 'u1' }, downloads: { save: async o => { window.__baja = o } } };
  window.claude = { use: async n => cosas[n] } })()`;
const nube = () => {
  const docs = new Map(),
    files = {},
    tipo = {},
    log = [];
  let n = 0;
  return {
    docs,
    files,
    tipo,
    log,
    falta: new Set(),
    op: s => {
      const [k, ...a] = JSON.parse(s);
      log.push(k);
      if (k === 'get') return JSON.stringify(docs.get(a[0]) || null);
      if (k === 'set') {
        docs.set(a[0], a[1]);
        return '';
      }
      if (k === 'del') {
        docs.delete(a[0]);
        return '';
      }
      if (k === 'all') return JSON.stringify([...docs].sort((x, y) => y[1].updated - x[1].updated));
      if (k === 'up') {
        const id = 'b' + ++n;
        files['/_blob/' + id] = Buffer.from(a[0].slice(a[0].indexOf(',') + 1), 'base64');
        tipo[id] = a[1];
        return JSON.stringify(id);
      }
      if (k === 'rm') {
        delete files['/_blob/' + a[0]];
        return '';
      }
    },
  };
};
const enNube = f => ({
  avisos: true,
  node: async (p, h) => {
    const N = nube(),
      ctx = p.context();
    await ctx.exposeFunction('__nubeOp', s => N.op(s));
    const q = await otra(p, h, { and: NUBE, files: N.files });
    if ((await q.evaluate(() => __E('Store.mode'))) !== 'cloud') throw new Error('no entró en la cuenta');
    await f(q, N, h, p);
  },
});
const igual = (a, b, m) => {
  a = JSON.parse(JSON.stringify(a));
  b = JSON.parse(JSON.stringify(b));
  for (const k of ['u', 'r', 'sel', 'qm']) {
    delete a[k];
    delete b[k];
  }
  for (const l of [...a.L, ...b.L]) delete l.em;
  if (JSON.stringify(a) !== JSON.stringify(b)) throw new Error(m + ': no es el mismo dibujo');
};
T(
  'en la cuenta: guarda, reabre igual, solo sube lo que cambió y no deja archivos sueltos',
  null,
  enNube(async (p, N) => {
    const a = await p.evaluate(async () => {
      __base('multi');
      await __E('flush()');
      return { id: __E('S.doc.id'), n: 0 };
    });
    const n1 = N.log.filter(x => x === 'up').length;
    if (n1 !== 6) throw new Error('subió ' + n1 + ' archivos (4 capas, 1 máscara y la miniatura)');
    const e = await p.evaluate(async () => {
      __E('selectLayer(0)');
      __E("setTool('pincel')");
      __stroke([
        [30, 30],
        [120, 90],
      ]);
      await __E('flush()');
      return __estado();
    });
    if (N.log.filter(x => x === 'up').length !== n1 + 2) throw new Error('volvió a subir lo que no cambió');
    if (Object.keys(N.files).length !== 6) throw new Error('quedaron archivos sueltos: ' + Object.keys(N.files).length);
    igual(
      e,
      await p.evaluate(async id => {
        await __E('newSized(30,30)');
        await __E('openDrawing')(id);
        return __estado();
      }, a.id),
      'reabrir',
    );
    await p.evaluate(id => __E('delDrawing')(id), a.id);
    if (N.docs.has(a.id) || Object.keys(N.files).length) throw new Error('borrarlo dejó ' + Object.keys(N.files));
  }),
);
T(
  'en la cuenta: si falla la conexión, se reintenta y no se pierde nada',
  null,
  enNube(async (p, N) => {
    await p.evaluate(async () => {
      __base('multi');
      window.__falla.n = 99;
      const f = __E('flush()');
      await f;
    });
    if (N.docs.size) throw new Error('guardó');
    const r = await p.evaluate(async () => {
      const t = aviso();
      window.__falla.n = 0;
      __E('retry(0)');
      await __sleep(80);
      await __E('chain');
      return { t, sucio: __E('dirtyDoc(S.doc)') };
    });
    if (!/No se pudo guardar/.test(r.t)) throw new Error('no avisó: ' + r.t);
    if (r.sucio || N.docs.size !== 1) throw new Error('no se guardó al volver');
  }),
);
T(
  'en la cuenta: una capa que no baja no se borra del dibujo guardado',
  null,
  enNube(async (p, N) => {
    const a = await p.evaluate(async () => {
      __base('multi');
      await __E('flush()');
      const id = __E('S.doc.id');
      await __E('newSized(30,30)');
      return id;
    });
    const antes = JSON.stringify(N.docs.get(a)),
      capa1 = N.docs.get(a).layers[1].a,
      f = N.files['/_blob/' + capa1];
    delete N.files['/_blob/' + capa1];
    await p.evaluate(async id => {
      const o = __E('openDrawing')(id);
      await espera(() => __dlg.on());
      __dlg.btn('Abrir una copia');
      await o;
      __E('selectLayer(0)');
      __E("setTool('pincel')");
      __stroke([
        [30, 30],
        [120, 90],
      ]);
      await __E('flush()');
    }, a);
    if (JSON.stringify(N.docs.get(a)) !== antes) throw new Error('cambió el original');
    N.files['/_blob/' + capa1] = f;
    if (N.docs.get(a).layers.some(l => !N.files['/_blob/' + l.a])) throw new Error('se borraron archivos del original');
  }),
);
T(
  'en la cuenta: la escena 3D vuelve editable, y si no baja no se pierde',
  null,
  enNube(async (p, N) => {
    const a = await p.evaluate(async () => {
      __base();
      __E('d3New()');
      const c = document.querySelector('#v3').getBoundingClientRect(),
        P = (t, x, y) => __ev(t, c.left + x, c.top + y, { pressure: t === 'pointerup' ? 0 : 0.6, buttons: t === 'pointerup' ? 0 : 1 }, '#v3');
      P('pointerdown', 300, 200);
      for (let i = 1; i < 9; i++) {
        P('pointermove', 300 + i * 20, 200 + i * 9);
        await __sleep(12);
      }
      P('pointerup', 460, 272);
      __E('d3Close(true)');
      await __E('flush()');
      return { id: __E('S.doc.id'), e: __estado() };
    });
    const l = N.docs.get(a.id).layers[1];
    if (!l.d3a || l.d3) throw new Error('la escena no se subió aparte');
    igual(
      a.e,
      await p.evaluate(async id => {
        await __E('newSized(30,30)');
        await __E('openDrawing')(id);
        return __estado();
      }, a.id),
      '3D',
    );
    const f = N.files['/_blob/' + l.d3a];
    delete N.files['/_blob/' + l.d3a];
    const t = await p.evaluate(async id => {
      await __E('newSized(31,31)');
      const o = __E('openDrawing')(id);
      await espera(() => __dlg.on());
      const t = document.querySelector('#dlg').textContent;
      __dlg.btn('Cancelar');
      await o;
      return t;
    }, a.id);
    if (!/escena 3D/.test(t)) throw new Error(t);
    if (N.docs.get(a.id).layers[1].d3a !== l.d3a) throw new Error('cambió');
    N.files['/_blob/' + l.d3a] = f;
  }),
);
