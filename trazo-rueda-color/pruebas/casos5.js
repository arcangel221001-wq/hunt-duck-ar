const { T } = require('./correcciones');

/* ---------- que se vea, se lea y se pueda tocar ----------
   mira la página como la vería una persona: qué está a la vista, cómo se llama, si se lee y si cabe el dedo */
const MIRAR = `(() => {
  const E = s => __E(s), q = s => document.querySelector(s), qa = s => [...document.querySelectorAll(s)];
  window.q = q; window.qa = qa;
  /* el rectángulo de lo que de verdad se ve, o null */
  window.visto = e => {
    const r = e.getBoundingClientRect();
    if (r.width < 1 || r.height < 1 || r.right < 1 || r.bottom < 1 || r.left > innerWidth - 1 || r.top > innerHeight - 1) return null;
    for (let p = e; p; p = p.parentElement) { const s = getComputedStyle(p); if (s.display === 'none' || s.visibility === 'hidden' || +s.opacity < .05) return null }
    const x = Math.min(innerWidth - 1, Math.max(0, r.left + r.width / 2)), y = Math.min(innerHeight - 1, Math.max(0, r.top + r.height / 2)), t = document.elementFromPoint(x, y);
    return t && (t === e || e.contains(t) || t.contains(e)) ? r : null;
  };
  window.entero = e => { const r = visto(e); return !!r && r.left >= -.5 && r.top >= -.5 && r.right <= innerWidth + .5 && r.bottom <= innerHeight + .5 };
  window.nombre = e => (e.getAttribute('aria-label') || (e.innerText || '').trim() || [...(e.labels || [])].map(l => l.textContent.trim()).join(' ') || '').trim();
  const rgb = s => { const v = (s.match(/rgba?\\(([^)]+)\\)/) || [, '0,0,0,0'])[1].split(/[ ,\\/]+/).map(Number); return [v[0], v[1], v[2], v[3] == null ? 1 : v[3]] };
  const f = v => ((v /= 255) <= .03928 ? v / 12.92 : ((v + .055) / 1.055) ** 2.4), lum = c => .2126 * f(c[0]) + .7152 * f(c[1]) + .0722 * f(c[2]);
  const sobre = (a, b) => [0, 1, 2].map(i => a[i] * a[3] + b[i] * (1 - a[3])).concat(1);
  const fondo = e => { const P = []; for (let p = e; p; p = p.parentElement) { const c = rgb(getComputedStyle(p).backgroundColor); if (c[3]) P.push(c); if (c[3] >= 1) break } return P.reverse().reduce((b, c) => sobre(c, b), [35, 36, 40, 1]) };
  /* los textos a la vista que no llegan al contraste mínimo: 4,5, o 3 si son grandes */
  window.malLeidos = () => {
    const mal = [], W = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
    for (let n; (n = W.nextNode()); ) {
      const s = n.nodeValue.trim(), e = n.parentElement;
      if (!s || !e || e.closest('script,style,option,:disabled,.dis,#toast:not(.on),#tip') || !visto(e)) continue;
      const st = getComputedStyle(e), b = fondo(e), c = rgb(st.color), px = parseFloat(st.fontSize);
      let op = c[3];
      for (let p = e; p; p = p.parentElement) op *= +getComputedStyle(p).opacity;
      const a = lum(sobre([c[0], c[1], c[2], op], b)), d = lum(b), k = (Math.max(a, d) + .05) / (Math.min(a, d) + .05);
      if (px < 12) mal.push(s.slice(0, 30) + ' mide ' + px + ' px');
      if (k < (px >= 24 || (px >= 18.66 && +st.fontWeight >= 700) ? 3 : 4.5)) mal.push(s.slice(0, 30) + ' ' + k.toFixed(2));
    }
    return mal;
  };
  /* los controles a la vista sin nombre, o tan chicos que cuesta tocarlos (min px por lado) */
  window.malHechos = (min = 36) => {
    const mal = [];
    for (const e of qa('button,input,select,textarea,[role=slider]')) {
      if (e.type === 'file' || !visto(e)) continue;
      const r = (e.closest('label') || e).getBoundingClientRect(), id = e.id ? '#' + e.id : e.outerHTML.slice(0, 70);
      if (!nombre(e)) mal.push('sin nombre: ' + id);
      /* las muestras de color y los cuadros del primer plano y el fondo son chicos a propósito: van juntos y no se confunden */
      if (e.closest('#sw,#cw') || /^#c(Fg|Bg|Swap|Def)$/.test(id)) continue;
      if (Math.min(r.width, r.height) < min) mal.push(id + ' mide ' + Math.round(r.width) + ' × ' + Math.round(r.height));
    }
    return mal;
  };
  window.editor = (w = 1280, h = 900) => { __base('simple', w, h); E('U.s=[];U.r=[];U.b=0;after()'); E('toEditor()'); E('fit()') };
  window.boton = t => qa('#oact button,#osc button,#dlg .acts button,#menu .it').find(b => b.textContent.trim() === t || b.getAttribute('aria-label') === t);
  /* un toque de verdad: baja, sube y, si nadie lo detiene, hace clic */
  window.tocar = async (e, ms = 0) => {
    const r = e.getBoundingClientRect(), x = r.left + r.width / 2, y = r.top + r.height / 2, o = { pointerId: 21, pointerType: 'touch', isPrimary: true, width: 20, height: 20 };
    __ev('pointerdown', x, y, o, e);
    if (ms) await __sleep(ms);
    __ev('pointerup', x, y, { ...o, buttons: 0, pressure: 0 }, e);
    e.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true, detail: 1 }));
  };
})()`;
const APAISADA = { w: 1205, h: 753 },
  DERECHA = { w: 753, h: 1205 },
  TERCIO = { w: 400, h: 753 },
  TODAS = [APAISADA, DERECHA, TERCIO];
/* una prueba en la ventana que diga o; con node, la maneja desde fuera (puede cambiar de tamaño) */
const V = (n, f, o = {}) =>
  T(
    n,
    async () => {},
    {
      and: true,
      ...APAISADA,
      ...o,
      node: async (p, h) => {
        await p.evaluate(MIRAR);
        await p.evaluate(() => editor());
        await (o.node ? o.node(p, h) : p.evaluate(f));
      },
    },
  );
/* lo mismo en una tableta apaisada, en una de pie y en un tercio de pantalla */
const V3 = (n, f, o = {}) =>
  V(n, null, {
    ...o,
    node: async p => {
      for (const { w, h } of TODAS) {
        await p.setViewportSize({ width: w, height: h });
        await p.evaluate(() => {
          editor();
          return __raf(3);
        });
        await p.evaluate(f, w);
      }
    },
  });

/* ---------- menús ---------- */
V3('los menús y sus opciones caben en la ventana y se llega a todas', async w => {
  const chico = !visto(q('#menus'));
  for (let i = 0; i < 8; i++) {
    __E('openMenu')(i, chico ? q('#bMenu') : qa('#menus button')[i], chico);
    await __raf(2);
    const m = q('#menu'),
      r = m.getBoundingClientRect();
    ok(r.left >= 0 && r.right <= innerWidth && r.top >= 0 && r.bottom <= innerHeight, `${w}: menú ${i} en ${[r.left, r.top, r.right, r.bottom].map(Math.round)}`);
    ok(r.width <= 380.5, `${w}: menú ${i} de ${r.width} px de ancho`);
    for (const e of [m.querySelector('.it'), qa('#menu .it').pop()]) {
      e.scrollIntoView({ block: 'nearest' });
      ok(entero(e), `${w}: menú ${i}: no se ve «${e.textContent}»`);
    }
    __E('hideMenus()');
  }
});
V3('el menú de la máscara, que se abre desde abajo, también entra entero', async w => {
  __E("addMask('all')");
  __E('toggleSide(true)');
  await __raf(2);
  q('#lMask').click();
  await __raf(2);
  const r = q('#menu').getBoundingClientRect();
  ok(r.top >= 0 && r.bottom <= innerHeight && r.right <= innerWidth, w + ': ' + [r.top, r.bottom, r.right].map(Math.round));
  ok(entero(qa('#menu .it').pop()), w + ': la última opción no se ve');
});
V3('la lista de cada grupo de herramientas es angosta y entra en la ventana', async w => {
  const G = qa('#tgrid .more');
  ok(G.length > 8, G.length + ' grupos');
  for (const b of G) {
    __E('openFly')(+b.dataset.g, b);
    await __raf(1);
    const r = q('#fly').getBoundingClientRect();
    ok(r.width <= 320 && r.left >= 0 && r.right <= innerWidth && r.bottom <= innerHeight, `${w}: «${b.title}» de ${Math.round(r.width)} px, hasta ${Math.round(r.right)} × ${Math.round(r.bottom)}`);
    for (const x of qa('#fly button')) ok(entero(x), `${w}: no se ve «${x.textContent}»`);
  }
});
V('los menús se recorren con el teclado', async () => {
  document.documentElement.dataset.pt = 'key';
  __E('openMenu')(0, qa('#menus button')[0]);
  await __raf(1);
  const L = qa('#menu .it:not(:disabled)'),
    f = () => L.indexOf(document.activeElement);
  eq(f(), 0, 'al abrirlo');
  __key('ArrowDown');
  eq(f(), 1);
  __key('ArrowUp');
  __key('ArrowUp');
  eq(f(), L.length - 1, 'de la primera a la última');
  __key('Home');
  eq(f(), 0);
  __key('End');
  eq(f(), L.length - 1);
});

/* ---------- la barra de opciones y la de arriba ---------- */
V3('las acciones de cada herramienta (Cancelar, Aplicar…) están siempre a la vista', async w => {
  const casos = {
    'transformar': [() => __E("setTool('transf')||tfStart();renderOpts()"), ['Cancelar', 'Aplicar']],
    'recortar': [() => __E("setTool('recorte')"), ['Restablecer', 'Recortar']],
    'texto': [() => texto('Hola', 300, 300), ['Cancelar', 'Aceptar']],
    '3D': [() => __E('d3New()'), ['Cancelar', 'Listo']],
    'lazo poligonal': [() => (__E("setTool('lazopol')"), __tap(200, 200), __tap(600, 260), __tap(500, 600)), ['Cancelar', 'Borrar punto', 'Cerrar selección']],
  };
  for (const [n, [f, bs]] of Object.entries(casos)) {
    editor();
    await f();
    await __sleep(60);
    await __raf(2);
    const A = qa('#oact button');
    eq(A.map(b => b.textContent.trim()), bs, w + ' ' + n);
    for (const b of A) ok(entero(b), `${w} ${n}: no se ve «${b.textContent.trim()}»`);
    ok(entero(q('#oti svg')), `${w} ${n}: no se ve el ícono de la herramienta`);
    __key('Escape');
    if (__E('!!S.d3')) __E('d3Close(false)');
    await __raf(1);
  }
});
V('si las opciones no caben, una flecha lleva a las que siguen', async () => {
  __E("setTool('pluma')");
  await __raf(2);
  const s = q('#osc'),
    R = q('#oR'),
    L = q('#oL');
  ok(s.scrollWidth > s.clientWidth + 40, 'en esta ventana tendrían que no caber');
  ok(visto(R) && L.hidden, 'al principio solo hay flecha a la derecha');
  for (let i = 0; i < 9 && !R.hidden; i++) {
    R.click();
    await __sleep(450);
  }
  ok(R.hidden && visto(L), 'al final solo hay flecha a la izquierda');
  ok(entero(s.lastElementChild), 'no se llega a la última opción');
  __E("setTool('texto')");
  await __raf(2);
  eq(s.scrollLeft, 0, 'al cambiar de herramienta se ve desde el principio');
});
V('al transformar, los campos ya dicen el tamaño y el ángulo', async () => {
  __E("setTool('transf')||tfStart();renderOpts()");
  await __raf(2);
  eq(
    qa('#osc input[type=number]').map(i => i.value),
    ['100', '100', '0'],
  );
  boton('Girar 90° a la derecha').click();
  eq(qa('#osc input[type=number]').pop().value, '90');
  ok(entero(boton('Girar 90° a la izquierda')), 'los botones de girar no se ven en una tableta apaisada');
});
V('la barra de arriba entra en cualquier ancho y dice entero si está guardado', null, {
  node: async p => {
    for (let w = 360; w <= 1600; w += 40) {
      await p.setViewportSize({ width: w, height: 753 });
      await p.evaluate(async w => {
        await __raf(1);
        const s = q('#status');
        for (const [l, c] of [
          ['Cambios sin guardar', 'Sin guardar'],
          ['Se guarda solo al dibujar', 'Se guarda solo'],
        ]) {
          __E('setStatus')(l, c);
          ok(!s.offsetWidth || s.scrollWidth <= s.clientWidth + 1, `${w}: «${c}» sale cortado`);
          eq(s.title, l);
        }
        let x = -1;
        for (const e of qa('#mbar>*')) {
          const r = e.getBoundingClientRect();
          if (!r.width || e.classList.contains('sp')) continue;
          ok(r.left >= x - 1 && r.right <= w + 1, `${w}: ${e.id || e.className} en ${Math.round(r.left)}–${Math.round(r.right)}`);
          x = r.right;
        }
      }, w);
    }
  },
});

/* ---------- diálogos ---------- */
V3('en los diálogos los botones de abajo se ven sin deslizar, y todo lo demás se alcanza', async w => {
  for (const c of ['newFlow()', 'exportDlg()', 'settingsDlg()', 'gestDlg()', 'helpDlg()', 'aboutDlg()', 'adjLevels()', 'adjCurves()', 'adjBC()', 'fxDlg()', 'radEdit()']) {
    __E(c);
    await __raf(2);
    const n = w + ' ' + c,
      B = q('#dB');
    ok(!q('#dlg').hidden, n + ': no se abrió');
    for (const b of qa('#dlg .acts button')) ok(entero(b), `${n}: no se ve «${b.textContent}»`);
    ok(B.scrollWidth <= B.clientWidth + 1, n + ': sobra a lo ancho');
    B.scrollTop = 1e6;
    ok(B.scrollTop + B.clientHeight >= B.scrollHeight - 2, n + ': no se llega al final');
    __E('dlgFin(null)');
    await __raf(1);
  }
});
V('con un diálogo abierto, lo de atrás no recibe toques ni teclas', async () => {
  const b = q('#bSide');
  b.focus();
  __E('aboutDlg()');
  await __sleep(80);
  ok(q('#app').inert, 'lo de atrás sigue vivo');
  ok(q('#dlg').contains(document.activeElement), 'el foco no pasó al diálogo');
  __E('dlgFin(null)');
  ok(!q('#app').inert && !q('#home').inert && !q('#gal').inert, 'quedó bloqueado');
  ok(document.activeElement === b, 'el foco no volvió al botón');
  /* los ajustes con vista previa dejan usar el lienzo */
  __E('adjBC()');
  ok(!q('#app').inert, 'un ajuste con vista previa no debe bloquear el lienzo');
  __E('dlgFin(null)');
});
V('en las curvas, los puntos de las esquinas se ven enteros y se dejan arrastrar', async () => {
  const antes = comp();
  __E('adjCurves()');
  await __raf(2);
  const c = q('.cvw canvas'),
    r = c.getBoundingClientRect(),
    M = (18 / 512) * r.width,
    g = c.getContext('2d');
  /* el aro del punto de arriba a la derecha se ve en todas las direcciones */
  for (let a = 0; a < 16; a++) {
    const x = 512 - 18 + 11 * Math.cos((a * Math.PI) / 8),
      y = 18 + 11 * Math.sin((a * Math.PI) / 8),
      d = g.getImageData(Math.round(x), Math.round(y), 1, 1).data;
    ok(d[0] > 150 && d[3] > 150, 'el punto de la esquina está cortado: ' + [Math.round(x), Math.round(y), ...d]);
  }
  const o = { pointerId: 31, pointerType: 'touch', isPrimary: true };
  __ev('pointerdown', r.right - M, r.top + M, o, c);
  __ev('pointermove', r.right - M, r.top + r.height / 2, o, c);
  __ev('pointerup', r.right - M, r.top + r.height / 2, { ...o, buttons: 0 }, c);
  q('#dlg .acts .pri').click();
  await __libreYa();
  ok(comp() !== antes, 'arrastrar la esquina no cambió nada');
});
V('en el estilo de capa, cada efecto muestra sus controles cuando se enciende', async () => {
  __E('fxDlg()');
  await __raf(1);
  const F = q('.fxs'),
    k = F.querySelector('.kv'),
    c = F.querySelector('.row input');
  ok(!visto(k), 'apagado, estorban');
  c.click();
  await __raf(1);
  ok(visto(k), 'encendido, no aparecen');
  __E('dlgFin(null)');
});
V('la ayuda va por temas y se abre uno a la vez', async () => {
  __E('helpDlg()');
  await __raf(1);
  const D = qa('#dB details.tema');
  ok(D.length >= 7, D.length + ' temas');
  ok(D[0].open, 'el primero ya está abierto');
  for (const d of [...D.slice(1), D[0]]) {
    d.querySelector('summary').click();
    await __raf(1);
    ok(d.open, 'no abre: ' + d.textContent.slice(0, 30));
  }
  eq(D.filter(d => d.open).length, 1, 'temas abiertos');
  ok(/Mantenlo presionado/.test(q('#dB').textContent), 'no explica cómo saber qué hace un botón');
});

/* ---------- lo que se lee y lo que se toca ---------- */
const PANTALLAS = {
  'el lienzo': () => {},
  'los pinceles': () => __E("setTab('B')"),
  'la historia': () => __E("setTab('H')"),
  'varias capas': () => __E("newLayer();newLayer();addMask('all')"),
  'el inicio': () => __E('goHome()'),
  'mis dibujos': () => __E('openGal()'),
  'nuevo dibujo': () => void __E('newFlow()'),
  'el S Pen': () => void __E('settingsDlg()'),
  'los gestos': () => void __E('gestDlg()'),
  'el menú radial': () => void __E('radEdit()'),
  'la ayuda': () => void __E('helpDlg()'),
  'los niveles': () => void __E('adjLevels()'),
  'un menú': () => __E('openMenu')(3, qa('#menus button')[3]),
  'un aviso': () => __E("toast('Dibujo borrado',{t:'Deshacer',f(){}})"),
  'el 3D': () => __E('d3New()'),
  'el texto': () => texto('Hola', 300, 300),
};
for (const [n, f] of Object.entries(PANTALLAS))
  V('se lee, se llama por su nombre y se puede tocar: ' + n, null, {
    node: async p => {
      await p.evaluate(f);
      await p.waitForTimeout(500);
      await p.evaluate(() => {
        const a = malLeidos(),
          b = malHechos();
        ok(!a.length, 'no se leen bien: ' + a.slice(0, 6).join(' | '));
        ok(!b.length, b.slice(0, 6).join(' | '));
      });
    },
  });
V('mantener presionado un botón dice su nombre y no lo usa; un toque corto lo usa', async () => {
  const b = q('#lAdd'),
    n = () => __E('S.doc.layers.length'),
    t = q('#tip'),
    c0 = n();
  await tocar(b, 620);
  ok(t.classList.contains('on') && t.textContent === b.title, 'no dice «' + b.title + '»: ' + t.textContent);
  ok(entero(t) || t.getBoundingClientRect().right <= innerWidth, 'el nombre se sale');
  eq(n(), c0, 'capas después de mantenerlo');
  await tocar(b);
  eq(n(), c0 + 1, 'capas después de tocarlo');
  ok(!t.classList.contains('on'), 'el nombre se quedó');
  /* los grupos de herramientas ya abren su lista al mantenerlos */
  const g = q('#tgrid .more');
  await tocar(g, 620);
  ok(!t.classList.contains('on'), 'tapa la lista de herramientas');
});
V('con el dedo ningún botón se queda marcado como si el puntero siguiera encima', async () => {
  const mal = [];
  const ver = R => {
    for (const r of R) {
      if (r.cssRules && r.cssRules.length) ver(r.cssRules);
      if (r.selectorText && /:hover/.test(r.selectorText) && !/data-pt="?touch/.test(r.selectorText)) mal.push(r.selectorText);
    }
  };
  for (const s of document.styleSheets) ver(s.cssRules);
  eq(mal, []);
  __ev('pointerdown', 5, 5, { pointerType: 'touch' }, q('#bSide'));
  eq(document.documentElement.dataset.pt, 'touch');
  __ev('pointermove', 5, 5, { pointerType: 'mouse', buttons: 0 }, q('#bSide'));
  eq(document.documentElement.dataset.pt, 'mouse');
});
V('el control de la izquierda dice cuánto va cambiando', async () => {
  const s = q('#vsSize'),
    r = s.getBoundingClientRect(),
    x = r.left + r.width / 2;
  __ev('pointerdown', x, r.bottom - 10, { pointerType: 'touch' }, s);
  __ev('pointermove', x, r.top + 20, { pointerType: 'touch' }, s);
  const t = document.body.innerText;
  ok(/Tamaño · \d+ px/.test(t), 'no dice el tamaño');
  __ev('pointerup', x, r.top + 20, { pointerType: 'touch', buttons: 0 }, s);
  ok(+s.getAttribute('aria-valuenow') > 50, 'el lector de pantalla no se entera: ' + s.getAttribute('aria-valuenow'));
});

/* ---------- el panel, el inicio y los avisos ---------- */
V('en una tableta apaisada el panel de color y capas entra entero', async () => {
  const s = q('#side');
  ok(s.scrollHeight <= s.clientHeight + 1, s.scrollHeight + ' en ' + s.clientHeight);
  for (const e of ['#lAdd', '#lDel', '#lop', '#lblend', '#llock', '#lclip']) ok(entero(q(e)), 'no se ve ' + e);
});
V('la fila del fondo dice que ahí se cambia su color, y toda ella lo abre', async () => {
  const l = q('.ly.bgr label');
  ok(/Fondo/.test(l.textContent) && /Cambiar color/.test(l.textContent), l.textContent);
  eq(l.control && l.control.id, 'paperColor');
});
V('sin colores usados, su lugar dice para qué es', async () => {
  __E('S.recent=[];swatches()');
  ok(/colores que uses/.test(q('#sw').textContent), q('#sw').textContent);
  __E("S.recent=['#123456'];swatches()");
  ok(!/colores que uses/.test(q('#sw').textContent));
});
V('el aviso sale centrado sobre el lienzo y no tapa el panel', async () => {
  __E("toast('Un aviso largo que ocupa bastante lugar para ver si se mete al panel')");
  await __sleep(250);
  const t = q('#toast').getBoundingClientRect(),
    s = q('#stage').getBoundingClientRect();
  ok(Math.abs((t.left + t.right) / 2 - (s.left + s.right) / 2) < 2, 'no está centrado');
  ok(t.left >= s.left && t.right <= s.right, 'se sale del lienzo');
});
V('el nombre del dibujo también se cambia en Archivo', async () => {
  __E('renameDoc()');
  await __raf(1);
  const i = q('#dB input');
  eq(i.value, 'Prueba');
  i.value = '  Retrato  ';
  i.dispatchEvent(new Event('input', { bubbles: true }));
  q('#dlg .acts .pri').click();
  await espera(() => __E('S.doc.name') === 'Retrato');
  eq(q('#docName').value, 'Retrato');
  ok(/Cambiar nombre/.test(JSON.stringify(__E('menuDefs()')[0])), 'no está en Archivo');
});
V('el nombre de cada capa es un botón: se elige también con el teclado', async () => {
  __E('newLayer()');
  const B = qa('#layers .nb');
  eq(B.length, 2);
  eq(B.map(b => b.getAttribute('aria-current')), ['true', null]);
  B[1].focus();
  B[1].click();
  await __raf(1);
  eq(__E('S.doc.cur'), 0);
  ok(document.activeElement.classList.contains('nb') && document.activeElement.closest('.ly').classList.contains('on'), 'se perdió el foco');
});

/* ---------- la rueda de color ---------- */
V('la rueda se ve entera, también en las esquinas, mientras no se elija otro tamaño', null, {
  node: async p => {
    for (const { w, h } of [APAISADA, DERECHA, { w: 1280, h: 800 }]) {
      await p.setViewportSize({ width: w, height: h });
      await p.evaluate(async () => {
        await __raf(2);
        eq(__E('OPT.cwS'), 0);
        for (const [x, y] of [[innerWidth / 2, innerHeight / 2], [0, 0], [innerWidth, 0], [0, innerHeight], [innerWidth, innerHeight]]) {
          __E('cwOpen')(x, y);
          await __raf(2);
          const g = __E('CW.g'),
            /* hasta dónde llega la punta de la columna más larga, gire lo que gire */
            r = Math.hypot(g.rc + Math.max(...__E('cwData()').cols.map(c => c.sw.length)) * g.h, g.w / 2);
          ok(g.cx - r >= 0 && g.cx + r <= innerWidth && g.cy - r >= 0 && g.cy + r <= innerHeight, `en ${innerWidth} × ${innerHeight}, abierta en ${x}, ${y}: ${[g.cx - r, g.cx + r, g.cy - r, g.cy + r].map(Math.round)}`);
          ok(__E('cwUS()') >= 80, 'muy chica: ' + __E('cwUS()') + ' %');
          __E('cwClose(true)');
        }
      });
    }
    /* donde no cabe ni chica, el tamaño de siempre */
    await p.setViewportSize({ width: 400, height: 753 });
    await p.evaluate(() => eq(__E('cwUS()'), 100));
  },
});
V('un tamaño de la rueda que se eligió se respeta, y «Restablecer» vuelve al que se ve entero', async () => {
  const z = __E('cwUS()');
  ok(z < 100, z + ' %');
  const desliza = () => q('#gcS'),
    dice = () => q('#gcSo').textContent;
  __E('gestDlg()');
  eq(dice(), z + ' %');
  desliza().value = 120;
  desliza().dispatchEvent(new Event('input', { bubbles: true }));
  eq(__E('OPT.cwS'), 120);
  eq(dice(), '120 %');
  q('#gD').click();
  eq(__E('OPT.cwS'), 0);
  eq(dice(), z + ' %');
  /* elegir 100 también es elegir */
  desliza().value = 100;
  desliza().dispatchEvent(new Event('input', { bubbles: true }));
  eq(dice(), '100 %');
});
V('el 100 que se guardaba solo hasta la 2.9 no cuenta como un tamaño elegido', null, {
  node: async (p, h) => {
    const con = async o => {
      await p.evaluate(o => localStorage.setItem('trazo.opt', JSON.stringify(o)), o);
      const q = await h.montar(p.context(), h.which, { and: true });
      const r = await q.evaluate(() => [__E('OPT.cwS'), __E('OPT.wTol')]);
      await q.close();
      return JSON.stringify(r);
    };
    const mal = [];
    for (const [o, r] of [
      [{ cwS: 100, wTol: 7 }, '[0,7]'],
      [{ cwS: 85, wTol: 7 }, '[85,7]'],
      [{ cwS: 100, cwA: 1, wTol: 7 }, '[100,7]'],
    ]) {
      const s = await con(o);
      if (s !== r) mal.push(JSON.stringify(o) + ' → ' + s);
    }
    if (mal.length) throw new Error(mal.join(' ; '));
  },
});

/* ---------- que no se atrase ---------- */
V('enfocar, desenfocar y la esponja siguen al lápiz: cada toque trabaja solo su zona', async () => {
  const mide = async t => {
    __base('simple', 1280, 900);
    __E("setTool('" + t + "')");
    Object.assign(__E("BR['" + t + "']"), { size: 60, pS: 0, pO: 0 });
    const a = performance.now();
    __stroke(Array.from({ length: 12 }, (_, i) => [200 + i * 20, 200, 1]));
    await __libreYa(20000);
    __px(cap(0).c, 0, 0);
    return performance.now() - a;
  };
  await mide('dedo');
  const base = await mide('dedo');
  for (const t of ['desenf', 'esponja', 'enfocar']) {
    const m = await mide(t);
    ok(m < base * 5 + 150, `${t}: ${Math.round(m)} ms; el dedo tarda ${Math.round(base)}`);
  }
});
