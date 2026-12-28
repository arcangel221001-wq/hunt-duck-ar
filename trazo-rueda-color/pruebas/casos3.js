const { T } = require('./correcciones');

/* ---------- segunda lectura ---------- */
T('W72 la opacidad de la capa se deshace aunque no llegue el aviso de que se soltó el control', async () => {
  __base('multi');
  const i = document.querySelector('#lop'),
    L = __E('curL()'),
    o0 = L.op,
    n = pasos();
  i.value = 40;
  i.dispatchEvent(new Event('input', { bubbles: true }));
  i.value = 30;
  i.dispatchEvent(new Event('input', { bubbles: true }));
  ok(Math.abs(L.op - 0.3) < 0.01, 'opacidad ' + L.op);
  __E('newLayer()');
  eq(pasos(), n + 2);
  __E('undo()');
  ok(Math.abs(L.op - 0.3) < 0.01);
  __E('undo()');
  eq(L.op, o0);
  __E('redo()');
  ok(Math.abs(L.op - 0.3) < 0.01);
});
T('W73 la sombra de una capa recortada sigue a su base', async () => {
  vacio();
  pinta(0, '#c04020', 20, 20, 40, 40);
  capa('Encima', { clip: true });
  pinta(1, '#2040c0', 0, 0, 200, 150);
  cap(1).fx = { ...JSON.parse(JSON.stringify(__E('FX0'))), sh: { on: true, c: '#000000', o: 1, a: 135, d: 20, b: 0 } };
  __E('touch')(cap(1));
  __E('after()');
  comp();
  pinta(0, '#c04020', 110, 60, 40, 40);
  const a = comp();
  cap(1)._fxc = null;
  const b = comp();
  ok(a === b, 'la sombra quedó con la forma anterior de la base');
  __E('S.doc.cur=0');
  __E("addMask('white')");
  comp();
  const M = cap(0).mask;
  M.x.clearRect(0, 0, 100, 150);
  __E('touch')(M);
  const c = comp();
  cap(1)._fxc = null;
  ok(c === comp(), 'no siguió a la máscara de la base');
});
const orilla = `const min = (i, x, y, w, h) => { const d = __px(cap(i).c, x, y, w, h); let m = 255; for (let k = 3; k < d.length; k += 4) m = Math.min(m, d[k]); return m };
  const llena = () => { vacio(); pinta(0, '#c04020', 0, 0, 200, 150) }, borde = t => { __E("setTool('" + t + "')"); Object.assign(__E("BR['" + t + "']"), { size: 40, op: 1, flow: 1, pS: 0, pO: 0 }); __stroke([[2, 15, 1], [2, 60, 1], [2, 110, 1], [2, 148, 1], [80, 148, 1], [198, 148, 1], [198, 60, 1], [198, 2, 1], [100, 2, 1]]) };`;
const con = f => new Function('return (async()=>{' + orilla + f + '})()');
T(
  'W74 desenfocar, enfocar y difuminar no vuelven transparentes ni cambian de color las orillas del lienzo',
  con(`
  for (const t of ['desenf', 'enfocar', 'dedo']) { llena(); borde(t); await __libreYa(); eq(min(0, 0, 0, 200, 150), 255, t); const d = __px(cap(0).c, 0, 0, 200, 150); let e = 0; for (let i = 0; i < d.length; i += 4) e = Math.max(e, Math.abs(d[i] - 0xc0), Math.abs(d[i + 1] - 0x40), Math.abs(d[i + 2] - 0x20)); ok(e <= 4, t + ' cambió el color liso: ' + e) }`),
);
T(
  'W78 los filtros no vuelven transparentes las orillas del lienzo',
  con(`
  for (const [k, P] of [['blur', { r: 8 }], ['blur', { r: 60 }], ['motion', { a: 0, d: 200 }], ['motion', { a: 90, d: 120 }], ['motion', { a: 30, d: 50 }], ['unsharp', { r: 6, a: 150, t: 0 }], ['sharpen', {}], ...[2, 3, 7, 12, 40, 61, 100].map(n => ['mosaic', { n }])]) {
    llena(); __E('window.__p=' + JSON.stringify(P)); __E("runOp('Prueba',OPS." + k + ",__p)"); await __libreYa(); eq(pasos(), 1, k); eq(min(0, 0, 0, 200, 150), 255, k + ' ' + JSON.stringify(P)) }`),
);
T('W75 si la selección sale entera del lienzo al moverla, no queda una selección vacía', async () => {
  __base();
  __E("(()=>{const c=shapeTmp(),X=cx(c);X.fillStyle='#fff';X.fillRect(20,20,60,60);combineSel(c,'new',0,'S')})()");
  const h = __hash(__E('S.sel').c);
  __E("setTool('transf')");
  __E('S.tf').cx += 1000;
  __E('tfApply()');
  eq(__E('S.sel'), null, 'selección');
  __E('undo()');
  ok(__E('S.sel'), 'al deshacer tenía que volver');
  eq(__hash(__E('S.sel').c), h);
  ok(__E('S.selBB'));
  __E('redo()');
  eq(__E('S.sel'), null);
});
T('W76 el primer dedo de un gesto con el cuentagotas no cambia el color', async () => {
  __base();
  __E("S.finger='draw'");
  await __sleep(2200);
  __E("setColor('#123456');setTool('gotero')");
  dedo('pointerdown', 30, 30, 11);
  dedo('pointerdown', 90, 30, 12);
  dedo('pointermove', 60, 60, 11);
  dedo('pointermove', 120, 60, 12);
  dedo('pointerup', 60, 60, 11);
  dedo('pointerup', 120, 60, 12);
  eq(__E('S.fg'), '#123456');
  await __sleep(50);
  __E("setTool('gotero')");
  dedo('pointerdown', 30, 30, 11);
  dedo('pointerup', 30, 30, 11);
  ok(__E('S.fg') !== '#123456', 'un toque sí tiene que elegir');
});
T('W77 el control que se acaba de mover sigue los cambios hechos por otro lado', async () => {
  __base();
  __E("setTool('pincel')");
  const w = [...document.querySelectorAll('#obar label.oc')].find(x => /Tama/.test(x.textContent)),
    i = w.querySelector('input');
  i.focus();
  i.value = 300;
  i.dispatchEvent(new Event('input', { bubbles: true }));
  const v0 = __E('BR.pincel.size');
  eq(+i.value, 300, 'mientras se mueve no se le corrige el lugar');
  __E('BR.pincel.size=' + v0 * 6);
  __E('updSliders()');
  ok(+i.value > 400, 'el control se quedó en ' + i.value);
  ok(document.activeElement === i);
});
T('W79 quitar los bordes transparentes no corta las sombras ni los contornos', async () => {
  vacio();
  pinta(0, '#c04020', 60, 50, 40, 30);
  cap(0).fx = { ...JSON.parse(JSON.stringify(__E('FX0'))), sh: { on: true, c: '#000000', o: 1, a: 135, d: 20, b: 0 } };
  __E('touch')(cap(0));
  __E('after()');
  const bb = __E('contentBB')(__E('compositeCanvas(false)'));
  ok(bb.w > 45, 'sin sombra: ' + bb.w);
  __E('trimEmpty()');
  eq([__E('S.doc.w'), __E('S.doc.h')], [bb.w, bb.h]);
  const b2 = __E('contentBB')(__E('compositeCanvas(false)'));
  eq([b2.x, b2.y, b2.w, b2.h], [0, 0, bb.w, bb.h]);
});
const g3 = `__base(); if (!__E('d3New()')) return; const E3 = __E('S.d3'), cv = document.querySelector('#v3'), r = cv.getBoundingClientRect(); E3.st = [{ c: '#ff0000', w: .2, k: 't', n: [0, 0, 1], p: [-3, 1.5, 0, 1, 3, 1.5, 0, 1] }]; __E("S.finger='draw';d3Tool('borr')"); E3.r = [[]];
  const q = __E('c3Scr')(__E('c3Basis(S.d3.cam)'), [0, 1.5, 0], __E('f3Rect()')), ev = (t, x, y, id, o = {}) => cv.dispatchEvent(new PointerEvent(t, { bubbles: true, cancelable: true, pointerId: id, pointerType: 'touch', isPrimary: id === 5, clientX: r.left + x, clientY: r.top + y, width: 20, height: 20, buttons: t === 'pointerup' ? 0 : 1, ...o }));`;
T(
  'W80 en 3D, el primer dedo de un gesto con la goma no borra trazos',
  new Function(
    'return (async()=>{' +
      g3 +
      `
  ev('pointerdown', q[0], q[1], 5); eq(E3.st.length, 0, 'la goma tenía que tocar el trazo'); ev('pointerdown', q[0] + 80, q[1], 6); ev('pointermove', q[0] + 40, q[1], 5); ev('pointermove', q[0] + 120, q[1], 6); ev('pointerup', q[0] + 120, q[1], 6); ev('pointerup', q[0] + 40, q[1], 5);
  eq([E3.st.length, E3.u.length, E3.r.length], [1, 0, 1], 'trazos, deshacer y rehacer');
  await __sleep(30); ev('pointerdown', q[0], q[1], 5); ev('pointerup', q[0], q[1], 5); eq([E3.st.length, E3.u.length, E3.r.length], [0, 1, 0], 'un toque de un dedo sí borra'); __E('d3Close(false)') })()`,
  ),
);
T('W81 la rueda de color responde aunque se haya cerrado con un dedo apoyado', async () => {
  __base();
  const w = document.querySelector('#cw'),
    ev = (t, x, y, id, o = {}) =>
      w.dispatchEvent(
        new PointerEvent(t, {
          bubbles: true,
          cancelable: true,
          pointerId: id,
          pointerType: 'touch',
          isPrimary: true,
          clientX: x,
          clientY: y,
          buttons: t === 'pointerup' ? 0 : 1,
          ...o,
        }),
      );
  const punto = () => {
    const g = __E('CW.g'),
      R = (g.i2 + g.o2) / 2;
    for (let a = 0; a < 6.3; a += 0.1) {
      const x = g.cx + Math.cos(a) * R,
        y = g.cy + Math.sin(a) * R,
        h = __E('cwHit')(x, y);
      if (h.k === 'sw' && h.c && h.c !== __E('S.fg')) return [x, y, h.c];
    }
    throw new Error('no hay colores');
  };
  __E('cwOpen()');
  await __sleep(400);
  let q = punto();
  ev('pointerdown', q[0], q[1], 5);
  __E('cwClose(true)');
  __E('cwOpen()');
  await __sleep(400);
  q = punto();
  ev('pointerdown', q[0], q[1], 6);
  ev('pointerup', q[0], q[1], 6);
  eq(__E('S.fg'), q[2], 'después de cerrarla con un dedo');
  q = punto();
  ev('pointerdown', q[0], q[1], 7);
  await __sleep(20);
  q = punto();
  ev('pointerdown', q[0], q[1], 8);
  ev('pointerup', q[0], q[1], 8);
  eq(__E('S.fg'), q[2], 'después de perder el final de un dedo');
  /* dos dedos a la vez siguen cambiando el tamaño */
  const s0 = __E('cwUS()'),
    g = __E('CW.g');
  eq(__E('OPT.cwS'), 0);
  ev('pointerdown', g.cx - 60, g.cy, 9);
  ev('pointerdown', g.cx + 60, g.cy, 10, { isPrimary: false });
  ev('pointermove', g.cx + 63, g.cy, 10, { isPrimary: false });
  ev('pointerup', g.cx + 63, g.cy, 10, { isPrimary: false });
  ev('pointerup', g.cx - 60, g.cy, 9);
  eq(__E('OPT.cwS'), 0, 'apoyar dos dedos no es elegir un tamaño');
  ev('pointerdown', g.cx - 60, g.cy, 9);
  ev('pointerdown', g.cx + 60, g.cy, 10, { isPrimary: false });
  ev('pointermove', g.cx + 90, g.cy, 10, { isPrimary: false });
  ev('pointerup', g.cx + 90, g.cy, 10, { isPrimary: false });
  ev('pointerup', g.cx - 60, g.cy, 9);
  eq(__E('OPT.cwS'), Math.round((s0 * 1.25) / 5) * 5, 'pellizcar no la agrandó');
  __E('cwClose(true)');
});
T('W82 el color del fondo se guarda aunque no llegue el aviso final del control', async () => {
  __base();
  await guardado();
  const i = document.querySelector('#paperColor');
  i.value = '#abcdef';
  i.dispatchEvent(new Event('input', { bubbles: true }));
  eq(__E('S.doc.paper'), '#abcdef');
  ok(__E('dirtyDoc(S.doc)'), 'no contaba como cambio');
  await guardado();
  eq((await registro(__E('S.doc.id'))).paper, '#abcdef');
});
T('W83 los tamaños de papel del inicio dicen la resolución con la que se crean', async () => {
  const t = () => [...document.querySelectorAll('#hPre .hd')].map(x => x.textContent).find(x => /ppp/.test(x));
  __E("LS.set('ppp',300);showHome()");
  ok(/300 ppp/.test(t()), t());
  __E("closeHome();LS.set('ppp',150);showHome()");
  ok(/150 ppp/.test(t()), t());
  eq(document.querySelectorAll('#hPre .hp').length, __E('PRE.length') + 1);
});
T(
  'W84 difuminar con simetría no pasa el color de un lado al otro',
  con(`
  vacio(); pinta(0, '#c02020', 0, 0, 100, 150); pinta(0, '#2020c0', 100, 0, 100, 150); __E('S.sym=true;setTool("dedo")'); Object.assign(__E('BR.dedo'), { size: 30, op: 1, flow: 1, pS: 0, pO: 0 }); __stroke([[30, 40, 1], [35, 70, 1], [30, 110, 1]]); __E('S.sym=false'); await __libreYa();
  const a = px(0, 32, 70), b = px(0, 168, 70); ok(Math.abs(a[0] - 0xc0) < 6 && Math.abs(a[2] - 0x20) < 6, 'izquierda ' + a); ok(Math.abs(b[0] - 0x20) < 6 && Math.abs(b[2] - 0xc0) < 6, 'derecha ' + b)`),
);
T(
  'W85 con la transparencia bloqueada, desenfocar, difuminar y corregir no la cambian',
  con(`
  const alfa = () => { const d = __px(cap(0).c, 0, 0, 200, 150), o = []; for (let i = 3; i < d.length; i += 4) o.push(d[i]); return o.join() };
  for (const t of ['desenf', 'dedo', 'corrector']) { vacio(); const x = cap(0).x; x.fillStyle = '#c04020'; x.beginPath(); x.arc(100, 75, 40, 0, 7); x.fill(); x.fillStyle = '#20a040'; x.fillRect(90, 40, 20, 70); __E('touch')(cap(0)); cap(0).lock = true; const a0 = alfa(), h0 = __hash(cap(0).c);
    __E("setTool('" + t + "')"); Object.assign(__E("BR['" + t + "']"), { size: 30, op: 1, flow: 1, pS: 0, pO: 0 }); __stroke([[50, 75, 1], [80, 75, 1], [120, 75, 1], [160, 75, 1]]); await __libreYa(); ok(__hash(cap(0).c) !== h0, t + ' no hizo nada'); ok(alfa() === a0, t + ' cambió la transparencia') }`),
);
T(
  'W86 difuminar entrando desde afuera del lienzo no mete transparencia',
  con(`
  vacio(); pinta(0, '#c04020', 0, 0, 200, 150); __E('setTool("dedo")'); Object.assign(__E('BR.dedo'), { size: 20, op: 1, flow: 1, pS: 0, pO: 0 });
  __stroke([[-60, 40, 1], [-30, 40, 1], [30, 40, 1], [60, 40, 1]]); await __libreYa();
  /* y saliendo del todo y volviendo a entrar */
  __stroke([[180, 90, 1], [240, 90, 1], [260, 110, 1], [180, 110, 1]]); await __libreYa();
  for (const [x, y] of [[0, 40], [5, 40], [30, 40], [199, 90], [199, 110], [185, 110]]) { const c = px(0, x, y); ok(c[3] === 255 && Math.abs(c[0] - 0xc0) < 3 && Math.abs(c[1] - 0x40) < 3, x + ',' + y + ': ' + c) }`),
);
