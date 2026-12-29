const { T } = require('./correcciones');

/* ---------- el botón del lápiz ----------
   en un navegador llega en el toque (buttons & 2); en la app, como la tecla Meta, porque el navegador se queda con los toques que traen
   el botón (se comprobó en la WebView de una tableta virtual) */
const AYUDA = `(() => {
  const q = s => document.querySelector(s);
  window.q = q;
  window.APP = { metaKey: true }; window.WEB = { buttons: 3 };
  window.uso = a => __E("OPT.gp='" + a + "'");
  window.lista = (w = 1280, h = 800) => { __base('simple', w > 400 ? 200 : w, 150); __E("setTool('pincel')"); Object.assign(__E('BR.pincel'), { size: 12, pS: 0, pO: 0, op: 1, flow: 1, hard: 1 }); Object.assign(__E('BR.borrador'), { size: 20, pS: 0, pO: 0, op: 1, flow: 1, hard: 1 }) };
  window.raya = (o, y = 60) => __stroke(Array.from({ length: 10 }, (_, i) => [40 + i * 10, y]), o);
  /* sin tocar la pantalla (en px del dibujo): aprieta, suelta después de haberla tocado, y suelta sin haberla tocado, que es un clic */
  const aire = (on, clic, X, Y) => { const p = __scr(X, Y), k = devicePixelRatio; return trazoLapiz(on, clic, p[0] * k, p[1] * k) };
  window.aprieta = (X = 80, Y = 60) => aire(true, false, X, Y);
  window.suelta = (X = 80, Y = 60) => aire(false, false, X, Y);
  window.clic = (X = 80, Y = 60) => { if (aprieta(X, Y) !== false) throw new Error('al apretarlo todavía no se hace nada'); return aire(false, true, X, Y) };
  window.dicho = r => __AND.log.filter(l => r.test(l));
  /* un toque entero como lo cuenta la WebView (se vio en una tableta virtual): al levantarlo, manda además un clic a lo que haya en ese lugar */
  const ahi = (x, y) => document.elementFromPoint(x, y);
  window.levanta = (x, y, o = {}) => {
    __ev('pointerup', x, y, { ...o, buttons: 0, pressure: 0 }, ahi(x, y));
    for (const t of ['mousedown', 'mouseup', 'click']) ahi(x, y).dispatchEvent(new MouseEvent(t, { bubbles: true, cancelable: true, clientX: x, clientY: y, detail: 1 }));
  };
  window.toca = (x, y, o = APP) => { __ev('pointerdown', x, y, o, ahi(x, y)); levanta(x, y, o) };
  window.centro = e => { const r = (typeof e === 'string' ? q(e) : e).getBoundingClientRect(); return [r.left + r.width / 2, r.top + r.height / 2] };
})()`;
const B = (n, f, o = {}) =>
  T('botón del lápiz: ' + n, null, {
    and: true,
    ...o,
    node: async p => {
      await p.evaluate(AYUDA);
      await p.evaluate(f);
    },
  });

B('en la app llega como la tecla Meta, y fuera de ella no', async () => {
  lista();
  raya(APP);
  eq(pasos(), 0, 'no dibuja');
  ok(__E('S.fg') !== '#c83214', 'toma el color');
  eq(__E('S.tool'), 'pincel');
});
B(
  'en un navegador, la tecla Meta es del teclado',
  async () => {
    lista();
    raya(APP);
    eq(pasos(), 1, 'dibuja');
    eq(__E('S.fg'), '#c83214');
    raya(WEB, 100);
    eq(pasos(), 1, 'con el botón, no');
    ok(__E('S.fg') !== '#c83214');
  },
  { and: false },
);
B('lo que dura mientras se aprieta: borra, difumina, mueve la vista o nada', async () => {
  for (const o of [APP, WEB]) {
    lista();
    uso('tmp');
    raya(o);
    eq(px(0, 80, 60)[3], 0, 'borra');
    eq(pasos(), 1);
    eq(__E('S.tool'), 'pincel');

    lista();
    pinta(0, '#00ff00', 0, 0, 90, 150);
    pinta(0, '#0000ff', 90, 0, 110, 150);
    uso('smudge');
    raya(o);
    const c = px(0, 97, 60);
    ok(c[1] > 20 && c[2] > 20, 'difumina: ' + c);
    eq(pasos(), 1);

    lista();
    uso('pan');
    const h = comp(),
      v = { ...__E('S.v') };
    raya(o);
    ok(Math.hypot(__E('S.v.x') - v.x, __E('S.v.y') - v.y) > 20, 'mueve la vista');
    eq(comp(), h);
    eq(pasos(), 0);

    lista();
    uso('none');
    raya(o);
    eq(pasos(), 1);
    const d = px(0, 80, 60);
    ok(Math.abs(d[0] - 200) + Math.abs(d[1] - 50) + Math.abs(d[2] - 20) < 6, 'dibuja: ' + d);
    eq(__E('S.fg'), '#c83214');
  }
});
B('lo de una vez se hace al apretar, y ese toque no dibuja', async () => {
  const con = (a, antes) => {
    lista();
    if (antes) antes();
    uso(a);
    const n = pasos();
    raya(APP);
    eq(__E('!!D||!!ST'), false, a + ' no deja nada a medias');
    return pasos() - n;
  };
  eq(con('undo', () => raya()), -1, 'deshacer');
  eq(con('redo', () => (raya(), __E('undo()'))), 1, 'rehacer');
  eq(con('swap'), 0);
  eq([__E('S.fg'), __E('S.bg')], ['#1464c8', '#c83214'], 'colores');
  eq(con('erase'), 0);
  eq(__E('S.tool'), 'borrador');
  uso('erase');
  raya(APP);
  eq(__E('S.tool'), 'pincel', 'y vuelve');
  eq(con('fit', () => __E('setZoom(.3)')), 0);
  ok(__E('S.fitted'), 'ajusta');
  const l = q('#side').classList.contains('off');
  eq(con('side'), 0);
  eq(q('#side').classList.contains('off'), !l, 'panel');
  eq(con('brushes'), 0);
  ok(!q('#bpop').hidden, 'pinceles');
  __E('hideMenus()');
  eq(con('color'), 0);
  ok(!q('#cw').hidden, 'rueda');
  __E('cwClose(true)');
  eq(con('radial'), 0);
  ok(!q('#rad').hidden, 'menú radial');
});
B('sin tocar la pantalla cuenta al soltarlo, y nunca hace dos cosas', async () => {
  lista();
  for (const y of [30, 60, 90, 120]) raya({}, y);
  eq(pasos(), 4);
  uso('undo');
  ok(clic(), 'un clic en el aire');
  eq(pasos(), 3);
  ok(clic(), 'otro, enseguida');
  eq(pasos(), 2);
  /* si en el medio toca la pantalla, el apretón es de ese toque */
  eq(aprieta(), false);
  raya(APP);
  eq(pasos(), 1, 'lo hace el toque, que no dibuja');
  eq(suelta(), false);
  eq(pasos(), 1, 'y al soltarlo no se repite');
  raya();
  eq(pasos(), 2, 'suelto, dibuja');
  /* lo que dura mientras se aprieta espera al toque */
  for (const a of ['pick', 'tmp', 'smudge', 'pan', 'none']) {
    uso(a);
    eq(clic(), false, a);
  }
  eq(pasos(), 2);
});
B('en el aire no hace nada con un cuadro abierto, en el inicio o a mitad de un trazo', async () => {
  lista();
  raya();
  uso('undo');
  __E('settingsDlg()');
  eq(clic(), false);
  __E('dlgFin(null)');
  const a = __scr(40, 90);
  __ev('pointerdown', ...a);
  eq(clic(), false);
  __ev('pointerup', ...a, { buttons: 0, pressure: 0 });
  __E('goHome()');
  await espera(() => __E('homeOn()'));
  eq(clic(), false);
  eq(pasos(), 2);
});
B('la rueda de color y el menú radial se abren en la punta, y se cierran con otro apretón', async () => {
  lista();
  for (const [a, e] of [
    ['color', '#cw'],
    ['radial', '#rad'],
  ]) {
    uso(a);
    ok(clic(), a);
    ok(!q(e).hidden, 'se abre');
    const p = __scr(80, 60),
      o = a === 'color' ? __E('[CW.x,CW.y]') : __E('[RS.x,RS.y]');
    ok(Math.hypot(o[0] - p[0], o[1] - p[1]) < 2, 'en la punta: ' + o + ' / ' + p);
    ok(clic());
    await espera(() => q(e).hidden);
  }
});
B('el menú radial, al tocar con el botón: se desliza hasta un espacio y se suelta', async () => {
  lista();
  uso('radial');
  const p = __scr(80, 60),
    toca = (tipo, x, y, o) => __ev(tipo, x, y, { ...APP, ...o }, '#rad');
  __ev('pointerdown', ...p, APP);
  ok(!q('#rad').hidden, 'se abre donde toca');
  /* levantarlo ahí mismo no elige nada, y no abre su configuración */
  toca('pointerup', ...p, { buttons: 0 });
  await __sleep(250);
  eq([q('#rad').hidden, q('#dlg').hidden], [false, true]);
  __E('radClose(true)');
  __ev('pointerdown', ...p, APP);
  await Promise.all(q('#rad').getAnimations({ subtree: true }).map(a => a.finished)); /* termina de abrirse */
  const b = [...document.querySelectorAll('#rad .rs')].find(b => /Lazo/.test(b.title)).getBoundingClientRect(),
    x = b.left + b.width / 2,
    y = b.top + b.height / 2;
  toca('pointermove', x, y);
  toca('pointerup', x, y, { buttons: 0 });
  eq(__E('S.tool'), 'lazo');
});
B('al levantarlo no se usa lo que se acaba de abrir', async () => {
  lista();
  /* el menú radial: justo debajo queda el botón de su configuración */
  uso('radial');
  const p = __scr(80, 60);
  toca(...p);
  await __sleep(450);
  eq([q('#rad').hidden, q('#dlg').hidden], [false, true], 'el menú, y nada más');
  /* un toque de verdad ahí sí la abre */
  toca(...centro('#rad .rc'), {});
  eq(q('#dlg').hidden, false, 'su configuración');
  __E('dlgFin(null)');
  await espera(() => q('#rad').hidden);

  /* el panel: la capa que sale debajo no se oculta, y la lista de modos no se abre */
  uso('side');
  __E('toggleSide(true)');
  const S = [centro('#layers [data-n="0"] .vis'), centro('#lblend')];
  for (const s of S) {
    __E('toggleSide(false)');
    toca(...s);
    eq([q('#side').classList.contains('off'), cap(0).vis, q('#sl').hidden], [false, true, true], 'el panel, y nada más');
  }
  toca(...S[0], {});
  eq(cap(0).vis, false, 'un toque de verdad sí la oculta');
  __E('undo()');

  /* los pinceles: no se elige el que queda debajo */
  uso('brushes');
  __E('openBrushPick()');
  const b = [...q('#bpop').querySelectorAll('.bp:not(.on)')].map(centro).find(c => document.elementFromPoint(...c).closest('#bpop .bp:not(.on)'));
  __E('hideMenus()');
  const antes = __E('BR.pincel.pre');
  toca(...b);
  eq([q('#bpop').hidden, __E('BR.pincel.pre')], [false, antes], 'los pinceles, y nada más');
  __E('hideMenus()');
});
B('el toque que ya hizo lo suyo no estorba a lo demás', async () => {
  lista();
  uso('side');
  __E('toggleSide(true)');
  const p = __scr(80, 60),
    lado = () => !q('#side').classList.contains('off');
  /* si no llega ningún clic (lo mantuvo apoyado), los botones siguen andando: con el teclado y con el toque siguiente */
  const sinClic = () => (__ev('pointerdown', ...p, APP), __ev('pointerup', ...p, { buttons: 0, pressure: 0 }));
  sinClic();
  eq(lado(), false);
  q('#bSide').click();
  eq(lado(), true, 'con el teclado');
  sinClic();
  eq(lado(), false);
  toca(...centro('#bSide'), {});
  eq(lado(), true, 'con otro toque');
  /* lo que se estaba escribiendo queda escrito */
  uso('undo');
  const h = q('#hex');
  h.focus();
  h.select();
  document.execCommand('insertText', false, '#00ff00');
  toca(...p);
  ok(document.activeElement !== h, 'suelta el campo');
  eq(__E('S.fg'), '#00ff00');
  /* y lo que dura mientras se aprieta, y el lápiz sin el botón, no gastan el toque */
  for (const [a, o] of [['pick', APP], ['undo', {}]]) {
    uso(a);
    __ev('pointerdown', ...p, o);
    __ev('pointerup', ...p, { ...o, buttons: 0, pressure: 0 });
    eq(__E('SPENT'), false, a);
  }
});
B('mantener un dedo quieto: al levantarlo tampoco', async () => {
  lista();
  __E("S.finger='nav';OPT.gh='radial'");
  const p = __scr(80, 60),
    o = { pointerType: 'touch', pointerId: 11 };
  __ev('pointerdown', ...p, o);
  await espera(() => !q('#rad').hidden);
  await __sleep(450);
  levanta(...p, o);
  await __sleep(250);
  eq([q('#rad').hidden, q('#dlg').hidden], [false, true]);
});
/* con toques de verdad, que pasan por el navegador: con la página ocupada, el clic de un toque llega cuando ya empezó el siguiente */
T('botón del lápiz: ese clic tampoco llega tarde, con el toque siguiente ya empezado', null, {
  and: true,
  node: async p => {
    await p.evaluate(AYUDA);
    const c = await p.context().newCDPSession(p),
      t = (type, q) => c.send('Input.dispatchTouchEvent', { type, touchPoints: q ? [{ x: q[0], y: q[1] }] : [] });
    const [ojo, otro, papel] = await p.evaluate(() => {
      lista();
      /* el dedo quieto, que pasa por el mismo camino que el lápiz: el navegador de las pruebas no sabe tocar con un lápiz */
      __E("S.finger='nav';OPT.gh='side';toggleSide(true)");
      const L = [centro('#layers [data-n="0"] .vis'), centro('#tabH')];
      __E('toggleSide(false)');
      return [...L, __scr(80, 60)];
    });
    await t('touchStart', ojo);
    await p.evaluate(() => {
      __E('holdFire()');
      eq(q('#side').classList.contains('off'), false, 'sale el panel');
      setTimeout(() => { for (const t0 = performance.now(); performance.now() - t0 < 300; ); }, 20);
    });
    await new Promise(r => setTimeout(r, 60));
    await Promise.all([t('touchEnd'), t('touchStart', otro), t('touchEnd')]);
    await p.evaluate(async () => {
      await espera(() => q('#tabH').getAttribute('aria-selected') === 'true');
      eq(cap(0).vis, true, 'la capa que quedó debajo sigue a la vista');
      /* lo que se estaba escribiendo queda escrito, aunque ese clic ya no salga */
      __E("OPT.gh='radial'");
      const h = q('#hex');
      h.focus();
      h.select();
      document.execCommand('insertText', false, '#00ff00');
    });
    await t('touchStart', papel);
    await p.evaluate(() => __E('holdFire()'));
    await t('touchEnd');
    await p.evaluate(() => {
      eq([q('#rad').hidden, __E('S.fg')], [false, '#00ff00']);
      ok(document.activeElement !== q('#hex'), 'suelta el campo');
    });
  },
});
B(
  'la app manda px de la pantalla, no de la página',
  async () => {
    lista();
    uso('color');
    trazoLapiz(false, true, 600, 400);
    eq(__E('[CW.x,CW.y]'), [300, 200]);
  },
  { dpr: 2 },
);
B('con el tampón de clonar siempre fija el origen', async () => {
  for (const a of ['pick', 'undo', 'pan', 'smudge', 'none']) {
    lista();
    raya();
    __E("setTool('clon');S.cs=null");
    uso(a);
    eq(clic(), false, a + ' en el aire');
    __tap(80, 60, APP);
    ok(__E('S.cs'), a);
    eq(pasos(), 1);
  }
});
B('mientras se transforma o se recorta, mueve la vista sin soltar lo que se hace', async () => {
  for (const [t, k] of [
    ['transf', 'tf'],
    ['recorte', 'crop'],
  ]) {
    lista();
    __E("setTool('" + t + "')");
    if (t === 'transf') __tap(80, 60);
    ok(__E('!!S.' + k), t);
    const v = __E('S.v.x'),
      s = () => {
        const o = __E('S.' + k);
        return JSON.stringify([o.cx, o.cy, o.sx, o.x, o.y, o.w, o.h]);
      },
      a = s();
    uso('pan');
    raya(APP);
    ok(Math.abs(__E('S.v.x') - v) > 20, 'la vista');
    eq(s(), a, 'lo demás');
    ok(__E('!!S.' + k));
  }
});
B('difuminar largo no se pierde si se interrumpe', async () => {
  lista();
  uso('smudge');
  const o = { ...APP };
  __ev('pointerdown', ...__scr(30, 60), o);
  for (let i = 1; i < 12; i++) {
    __ev('pointermove', ...__scr(30 + i * 9, 60), o);
    await __sleep(32);
  }
  __E('interrupt()');
  eq(pasos(), 1);
});
B('en 3D: gira, borra, mueve la vista o dibuja, y «Pincel o borrador» no sale de ahí', async () => {
  lista();
  __E('d3New()');
  await espera(() => __E('!!S.d3'));
  const c = q('#v3').getBoundingClientRect(),
    x = c.left + c.width / 2,
    y = c.top + c.height / 2,
    toca = () => {
      __ev('pointerdown', x, y, APP, '#v3');
      const t = __E('P3.D&&P3.D.t');
      __ev('pointermove', x + 30, y + 20, APP, '#v3');
      __ev('pointerup', x + 30, y + 20, { buttons: 0 }, '#v3');
      return t;
    };
  for (const [a, t] of [
    ['pick', 'gir'],
    ['smudge', 'gir'],
    ['tmp', 'borr'],
    ['pan', 'mov'],
    ['none', 'dib'],
  ]) {
    uso(a);
    eq(toca(), t, a);
  }
  eq(__E('S.d3.st.length'), 1);
  uso('undo');
  toca();
  eq(__E('S.d3.st.length'), 0, 'deshace el trazo');
  uso('erase');
  toca();
  eq(__E('S.d3&&S.d3.tool'), 'borr');
  ok(clic(10, 10));
  eq(__E('S.d3&&S.d3.tool'), 'dib');
});
B('tocar la miniatura de una capa con el botón apretado la elige: no es Ctrl', async () => {
  lista();
  capa('Dos');
  __E('renderLayers()');
  const toca = o => q('#layers [data-n="0"] .lt').dispatchEvent(new MouseEvent('click', { bubbles: true, ...o }));
  __E('S.doc.cur=1');
  toca(APP);
  eq(__E('[S.doc.cur,!!S.sel]'), [0, false]);
  toca({ ctrlKey: true });
  eq(__E('!!S.sel'), true);
});

/* ---------- elegirlo ---------- */
B('se elige en «Ajustes del S Pen», lo primero, y se le cuenta a la app', async () => {
  lista();
  __E('settingsDlg()');
  const s = q('#dlg select');
  eq([s.id, s.closest('label').firstChild.textContent, s.value], ['pbS', 'Botón del lápiz', 'pick']);
  const claves = [...s.options].map(o => o.value);
  eq(claves, __E('GPEN'));
  eq(new Set([...s.options].map(o => o.textContent)).size, claves.length, 'cada una con su nombre');
  /* la lista, en sus dos grupos */
  __E('slOpen')(s);
  const G = [...q('#sl').querySelectorAll('[role=group]')];
  eq(
    G.map(g => [g.getAttribute('aria-label'), g.querySelector('.hd').textContent, g.querySelectorAll('.it').length]),
    [
      ['Mientras lo aprietas', 'Mientras lo aprietas', 5],
      ['Cada vez que lo aprietas', 'Cada vez que lo aprietas', claves.length - 5],
    ],
  );
  eq([...q('#sl').querySelectorAll('.it')].map(b => b.textContent), [...s.options].map(o => o.textContent));
  eq(q('#sl .on').textContent, 'Cuentagotas');
  G[1].querySelector('.it').click();
  eq([__E('OPT.gp'), s.value, q('#sl').hidden], ['undo', 'undo', true]);
  ok(/cerca de la pantalla/.test(q('#pbN').textContent), 'en la app, también en el aire');
  __AND.log.length = 0;
  const notas = new Set();
  for (const a of claves.slice(1).concat('pick')) {
    s.value = a;
    s.dispatchEvent(new Event('change', { bubbles: true }));
    eq(__E('OPT.gp'), a);
    ok(q('#pbN').textContent.length > 20, a);
    notas.add(q('#pbN').textContent);
  }
  eq(notas.size, 6, 'dice qué hace');
  eq(dicho(/^boton/), claves.slice(1).concat('pick').map(a => 'boton ' + a));
});
B('se puede probar ahí mismo', async () => {
  lista();
  __E('settingsDlg()');
  const t = q('#pbT'),
    r = t.getBoundingClientRect(),
    x = r.left + 20,
    y = r.top + 10,
    pide = t.textContent;
  __ev('pointerdown', x, y, {}, t);
  eq([t.className, t.textContent], ['pbt', pide], 'sin el botón, nada');
  __ev('pointerup', x, y, { buttons: 0 }, t);
  __ev('pointerdown', x, y, APP, t);
  ok(t.matches('.on.ok'), t.className);
  ok(/Funciona/.test(t.textContent));
  __ev('pointerup', x, y, { buttons: 0, metaKey: true }, t);
  eq(t.className, 'pbt ok', 'soltarlo la apaga, y queda dicho que anda');
  /* y sin tocar la pantalla */
  __E('dlgFin(null)');
  __E('settingsDlg()');
  eq(q('#pbT').className, 'pbt');
  aprieta();
  eq(q('#pbT').className, 'pbt on ok');
  __ev('pointermove', x, y, { buttons: 0, pressure: 0 }, q('#pbT'));
  eq(q('#pbT').className, 'pbt on ok', 'moverse no la apaga');
  suelta();
  eq(q('#pbT').className, 'pbt ok');
});
B(
  'y en un navegador que avise del botón en el aire',
  async () => {
    lista();
    uso('undo');
    __E('settingsDlg()');
    ok(!/cerca/.test(q('#pbN').textContent), 'aquí lo hace solo al tocar');
    const t = q('#pbT'),
      mueve = b => __ev('pointermove', 10, 10, { buttons: b, pressure: 0 }, t);
    mueve(2);
    eq(t.className, 'pbt on ok');
    mueve(0);
    eq(t.className, 'pbt ok');
  },
  { and: false },
);
B('también en «Ajustes de gestos», y al restablecerlos vuelve el cuentagotas', async () => {
  lista();
  uso('swap');
  __E('gestDlg()');
  const s = q('#dlg select[data-g=gp]');
  eq([s.closest('label').firstChild.textContent, s.value], ['Botón del lápiz', 'swap']);
  s.value = 'pan';
  s.dispatchEvent(new Event('change', { bubbles: true }));
  eq([__E('OPT.gp'), dicho(/^boton/)], ['pan', ['boton pan']]);
  q('#gD').click();
  eq([__E('OPT.gp'), s.value, dicho(/^boton/)], ['pick', 'pick', ['boton pan', 'boton pick']]);
});
B('es lo mismo en las dos versiones', async () => {
  lista();
  /* lo que se eligió en la versión tablet */
  trazoEntrar('', false, 'smudge');
  eq([__E('OPT.gp'), dicho(/^boton/)], ['smudge', []]);
  /* allá nunca se eligió nada: vale lo de aquí, y se le cuenta */
  trazoEntrar('', false, '');
  eq([__E('OPT.gp'), dicho(/^boton/)], ['smudge', ['boton smudge']]);
  /* (salvo que aquí tampoco se haya elegido) */
  uso('pick');
  trazoEntrar('', false, '');
  eq(dicho(/^boton/).length, 1);
  /* algo que esta página no conoce no cambia nada, y una app anterior no dice nada */
  trazoEntrar('', false, 'zzz');
  trazoEntrar('#112233', false);
  eq([__E('OPT.gp'), __E('S.fg')], ['pick', '#112233']);
});
B('lo elegido se recuerda, y lo que no existe vuelve al cuentagotas', null, {
  node: async (p, { montar, which }) => {
    const v = o => p.evaluate(o);
    await v(AYUDA);
    await v(() => (__E("penSet('pan')"), __E('optNow()')));
    await p.reload();
    await p.waitForFunction(() => window.__E && __E('!!S.doc'));
    if ((await v(() => __E('OPT.gp'))) !== 'pan') throw new Error('no lo recuerda');
    await v(() => (__E("OPT.gp='zzz'"), __E('saveOpt()'), __E('optNow()')));
    await p.reload();
    await p.waitForFunction(() => window.__E && __E('!!S.doc'));
    if ((await v(() => __E('OPT.gp'))) !== 'pick') throw new Error('se quedó con algo que no existe');
  },
});
