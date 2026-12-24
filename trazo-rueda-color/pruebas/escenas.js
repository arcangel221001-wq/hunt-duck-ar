/* escenas que corren igual en la página vieja y en la nueva; cada una parte de un dibujo conocido */
(() => {
  const E = s => __E(s),
    q = s => document.querySelector(s),
    qa = s => [...document.querySelectorAll(s)];
  const espera = async (f, ms = 4000) => {
    const t = performance.now();
    while (!f()) {
      if (performance.now() - t > ms) throw new Error('espera agotada: ' + f);
      await __sleep(10);
    }
  };
  const D = (window.__dlg = {
    on: () => !q('#dlg').hidden,
    ins: () => qa('#dlg input,#dlg select,#dlg textarea'),
    set(i, v) {
      const e = typeof i === 'string' ? q('#dlg ' + i) : D.ins()[i];
      if (!e) throw new Error('sin control ' + i);
      if (e.type === 'checkbox') e.checked = v;
      else e.value = v;
      e.dispatchEvent(new Event('input', { bubbles: true }));
      e.dispatchEvent(new Event('change', { bubbles: true }));
    },
    btn(t) {
      const b = qa('#dlg .acts button').find(b => b.textContent.trim() === t);
      if (!b)
        throw new Error(
          'sin botón ' +
            t +
            ': ' +
            qa('#dlg .acts button')
              .map(b => b.textContent)
              .join('|'),
        );
      b.click();
    },
    async ok() {
      q('#dlg .acts .pri').click();
      await espera(() => q('#dlg').hidden || !E('S.modal'));
      await __libreYa();
    },
  });
  window.__libreYa = async (ms = 6000) => {
    await __raf(1);
    await espera(() => !E('!!(D||S.pw||S.modal)'), ms);
    await __raf(1);
  };
  /* dibujo base con capas, transparencias y colores conocidos */
  window.__base = (k = 'simple', w = 200, h = 150) => {
    __seed(77);
    E(`settle();setDoc(blankDoc(${w},${h}));closeHome();S.fg='#c83214';S.bg='#1464c8';colorUI();S.doc.name='Prueba'`);
    E('hideMenus()');
    const L0 = E('S.doc.layers[0]'),
      x = L0.x;
    const g = x.createLinearGradient(0, 0, w, h);
    g.addColorStop(0, '#e8401c');
    g.addColorStop(0.5, 'rgba(40,160,220,.7)');
    g.addColorStop(1, '#f0e040');
    x.fillStyle = g;
    x.fillRect(20, 15, w - 60, h - 45);
    x.fillStyle = 'rgba(20,20,60,.5)';
    x.beginPath();
    x.arc(w / 2, h / 2, 30, 0, 7);
    x.fill();
    x.clearRect(40, 30, 20, 14);
    E('touch(S.doc.layers[0])');
    if (k === 'multi') {
      const add = (n, f, o) => {
        const L = E(`mkLayer(${JSON.stringify(n)},${w},${h})`);
        f(L.x);
        Object.assign(L, o);
        E('S.doc').layers.push(L);
        return L;
      };
      add(
        'Dos',
        x => {
          x.fillStyle = '#30b060';
          x.fillRect(60, 40, 90, 60);
          x.fillStyle = 'rgba(255,255,255,.4)';
          x.fillRect(70, 50, 30, 80);
        },
        { op: 0.8, blend: 'multiply' },
      );
      add(
        'Tres',
        x => {
          x.fillStyle = '#8030c0';
          x.beginPath();
          x.ellipse(110, 70, 50, 26, 0.4, 0, 7);
          x.fill();
        },
        { clip: true, op: 0.9 },
      );
      const M = add(
        'Cuatro',
        x => {
          x.fillStyle = 'rgba(240,120,30,.85)';
          x.fillRect(10, 70, 150, 50);
          x.fillStyle = '#204080';
          x.fillRect(100, 20, 40, 110);
        },
        {},
      );
      M.mask = E(`mkMask(${w},${h},true)`);
      const m = M.mask.x;
      m.clearRect(0, 0, 60, h);
      const mg = m.createLinearGradient(60, 0, 160, 0);
      mg.addColorStop(0, 'rgba(0,0,0,1)');
      mg.addColorStop(1, 'rgba(0,0,0,0)');
      m.globalCompositeOperation = 'destination-out';
      m.fillStyle = mg;
      m.fillRect(60, 0, 100, h);
      m.globalCompositeOperation = 'source-over';
      E('S.doc.cur=3');
    }
    E('U.s=[];U.r=[];U.b=0;meta();after();fit(1)');
  };
  const sel = (x, y, w, h, f = 0) =>
    E(
      `(()=>{const c=shapeTmp(),X=cx(c);X.fillStyle='#fff';X.beginPath();X.ellipse(${x + w / 2},${y + h / 2},${w / 2},${h / 2},0,0,7);X.fill();combineSel(c,'new',${f},'Selección')})()`,
    );
  const rect = (x, y, w, h) => E(`(()=>{const c=shapeTmp(),X=cx(c);X.fillStyle='#fff';X.fillRect(${x},${y},${w},${h});combineSel(c,'new',0,'Selección')})()`);
  const tool = t => E(`setTool(${JSON.stringify(t)})`),
    opt = (k, v) => E(`OPT[${JSON.stringify(k)}]=${JSON.stringify(v)}`),
    cur = i => E(`selectLayer(${i})`);
  const br = (t, o) => E(`Object.assign(BR[${JSON.stringify(t)}],${JSON.stringify(o)})`);
  const Z = [
    [30, 30, 0.4],
    [70, 60, 0.7],
    [110, 40, 1],
    [150, 100, 0.6],
    [180, 120, 0.3],
  ];
  const S = (window.__ESC = {});
  /* ---------- pinceles ---------- */
  for (const t of ['pincel', 'pluma', 'lapiz', 'rotulador', 'aero', 'reemplazo', 'borrador']) {
    S['trazo ' + t] = async () => {
      __base();
      tool(t);
      br(t, { size: 18 });
      __stroke(Z);
    };
    S['trazo ' + t + ' con selección'] = async () => {
      __base();
      sel(50, 30, 90, 80, 8);
      tool(t);
      br(t, { size: 24 });
      __stroke(Z);
    };
    S['trazo ' + t + ' bloqueada'] = async () => {
      __base();
      E('S.doc.layers[0].lock=true');
      tool(t);
      br(t, { size: 24 });
      __stroke(Z);
    };
    S['trazo ' + t + ' en máscara'] = async () => {
      __base('multi');
      E('S.doc.layers[3].em=true');
      tool(t);
      br(t, { size: 24 });
      __stroke(Z);
    };
    S['trazo ' + t + ' simetría'] = async () => {
      __base();
      E('S.sym||toggleSym()');
      tool(t);
      br(t, { size: 14 });
      __stroke(Z);
      E('S.sym&&toggleSym()');
    };
  }
  for (const t of ['desenf', 'enfocar', 'dedo', 'sobreexp', 'subexp', 'esponja']) {
    S['trazo ' + t] = async () => {
      __base();
      tool(t);
      br(t, { size: 30 });
      __stroke(Z);
    };
    S['trazo ' + t + ' con selección'] = async () => {
      __base();
      sel(50, 30, 90, 80);
      tool(t);
      br(t, { size: 30 });
      __stroke(Z);
    };
  }
  S['clonar'] = async () => {
    __base();
    tool('clon');
    br('clon', { size: 26 });
    E('setCloneSrc(50,60)');
    __stroke([
      [110, 80, 0.8],
      [130, 90, 0.8],
      [150, 95, 0.8],
    ]);
    __stroke([
      [60, 110, 0.8],
      [80, 115, 0.8],
    ]);
  };
  S['corrector'] = async () => {
    __base();
    tool('corrector');
    br('corrector', { size: 26 });
    __stroke([
      [90, 70, 0.8],
      [100, 75, 0.8],
    ]);
    await __libreYa();
  };
  S['toque de pincel'] = async () => {
    __base();
    tool('pincel');
    br('pincel', { size: 40 });
    __tap(80, 60);
    __tap(90, 60, { pressure: 1 });
  };
  /* pinceles de la biblioteca */
  for (let i = 0; i < 13; i++)
    S['pincel de fábrica ' + i] = async () => {
      __base();
      tool('pincel');
      E(`applyPreset(BS.sets[0].presets[${i}])`);
      await espera(() => {
        const P = E('BR[S.tool].tip');
        return true;
      });
      await __sleep(60);
      E('BR[S.tool].size=30');
      __seed(9);
      __stroke(Z);
    };
  /* ---------- relleno, varita, cuentagotas ---------- */
  S['cubeta'] = async () => {
    __base();
    tool('cubeta');
    __tap(5, 5);
  };
  S['cubeta toda la imagen'] = async () => {
    __base('multi');
    tool('cubeta');
    opt('fCont', false);
    opt('fAll', false);
    __tap(5, 5);
    opt('fCont', true);
    opt('fAll', true);
  };
  S['cubeta en selección'] = async () => {
    __base();
    rect(0, 0, 60, 60);
    tool('cubeta');
    __tap(5, 5);
  };
  S['borrador mágico'] = async () => {
    __base();
    tool('borrmag');
    __tap(80, 20);
  };
  S['varita'] = async () => {
    __base();
    tool('varita');
    __tap(5, 5);
  };
  S['varita sumar'] = async () => {
    __base();
    rect(80, 60, 20, 20);
    tool('varita');
    opt('selMode', 'add');
    __tap(50, 36);
    opt('selMode', 'new');
  };
  S['cuentagotas'] = async () => {
    __base('multi');
    tool('gotero');
    __tap(120, 70);
    await __raf();
    return { fg: E('S.fg') };
  };
  /* ---------- selección ---------- */
  for (const t of ['mrect', 'mell', 'lazo'])
    for (const m of ['new', 'add', 'sub', 'int'])
      S['selección ' + t + ' ' + m] = async () => {
        __base();
        if (m !== 'new') rect(40, 40, 80, 60);
        tool(t);
        opt('selMode', m);
        __stroke([
          [60, 20],
          [150, 60],
          [140, 110],
          [70, 120],
        ]);
        opt('selMode', 'new');
      };
  S['selección calada'] = async () => {
    __base();
    tool('mell');
    opt('feather', 12);
    __stroke([
      [40, 20],
      [150, 120],
    ]);
    opt('feather', 0);
  };
  S['lazo poligonal'] = async () => {
    __base();
    tool('lazopol');
    __tap(30, 30);
    __tap(150, 40);
    __tap(120, 120);
    __key('Enter');
  };
  S['máscara rápida'] = async () => {
    __base();
    __key('q');
    tool('pincel');
    br('pincel', { size: 40 });
    __stroke(Z);
    __key('q');
  };
  for (const c of ['Todo', 'Invertir', 'Cargar desde la capa'])
    S['Selección › ' + c] = async () => {
      __base();
      if (c === 'Invertir') sel(40, 30, 80, 60);
      __menu('Selección › ' + c);
    };
  S['Selección › Deseleccionar y volver'] = async () => {
    __base();
    sel(40, 30, 80, 60);
    __menu('Selección › Deseleccionar');
    __menu('Selección › Volver a seleccionar');
  };
  S['Selección › Cargar desde la máscara'] = async () => {
    __base('multi');
    __menu('Selección › Cargar desde la máscara');
  };
  for (const [c, v] of [
    ['Expandir…', 9],
    ['Contraer…', 9],
    ['Borde…', 8],
    ['Suavizar…', 6],
    ['Calar…', 10],
  ])
    S['Selección › ' + c] = async () => {
      __base();
      rect(40, 30, 80, 60);
      __menu('Selección › ' + c);
      await __raf();
      D.set(0, v);
      await D.ok();
    };
  /* ---------- degradado y formas ---------- */
  for (const g of ['lin', 'rad', 'ang', 'ref', 'dia'])
    S['degradado ' + g] = async () => {
      __base();
      tool('degradado');
      opt('gType', g);
      __stroke([
        [30, 30],
        [100, 80],
        [160, 110],
      ]);
      opt('gType', 'lin');
    };
  S['degradado a transparente con selección'] = async () => {
    __base();
    sel(50, 30, 90, 80, 6);
    tool('degradado');
    opt('gCol', 'ft');
    opt('gRev', true);
    opt('gOp', 0.6);
    __stroke([
      [30, 30],
      [160, 110],
    ]);
    opt('gCol', 'fb');
    opt('gRev', false);
    opt('gOp', 1);
  };
  for (const t of ['frect', 'fell', 'flinea', 'fpoli']) {
    S['forma ' + t] = async () => {
      __base();
      tool(t);
      __stroke([
        [30, 30],
        [100, 80],
        [160, 110],
      ]);
      __key('Enter');
    };
    S['forma ' + t + ' contorno'] = async () => {
      __base();
      tool(t);
      opt('shStroke', true);
      opt('shRad', 12);
      opt('shSq', true);
      __stroke([
        [30, 30],
        [100, 80],
        [160, 110],
      ]);
      __key('Enter');
      opt('shStroke', false);
      opt('shRad', 0);
      opt('shSq', false);
    };
  }
  S['vértices con pincel'] = async () => {
    __base();
    tool('fvert');
    for (const p of [
      [30, 30],
      [150, 40],
      [120, 120],
    ])
      __tap(...p);
    __key('Enter');
    __key('Enter');
  };
  S['vértices forma'] = async () => {
    __base();
    tool('fvert');
    opt('vxB', 'forma');
    opt('vxS', true);
    for (const p of [
      [30, 30],
      [150, 40],
      [120, 120],
      [30, 30],
    ])
      __tap(...p);
    __key('Enter');
    opt('vxB', 'pincel');
    opt('vxS', false);
  };
  /* ---------- transformar, mover, recortar ---------- */
  S['mover capa'] = async () => {
    __base('multi');
    tool('mover');
    __stroke([
      [80, 60],
      [90, 70],
      [110, 85],
    ]);
  };
  S['mover con flechas'] = async () => {
    __base();
    tool('mover');
    __key('ArrowRight');
    __key('ArrowDown', { shiftKey: true });
  };
  S['mover selección'] = async () => {
    __base();
    rect(40, 30, 60, 50);
    tool('mover');
    __stroke([
      [60, 50],
      [80, 65],
      [100, 80],
    ]);
  };
  S['transformar mover'] = async () => {
    __base();
    __menu('Edición › Transformación libre');
    __stroke([
      [90, 70],
      [100, 80],
      [120, 90],
    ]);
    __key('Enter');
  };
  S['transformar escalar'] = async () => {
    __base();
    __menu('Edición › Transformación libre');
    const c = E('tfCorners()');
    E('S.x=0');
    const h = E('tfHandles()');
    const a = c[2];
    __stroke([
      [a[0], a[1]],
      [a[0] - 20, a[1] - 10],
      [a[0] - 50, a[1] - 35],
    ]);
    __key('Enter');
  };
  S['transformar cancelar'] = async () => {
    __base();
    __menu('Edición › Transformación libre');
    __stroke([
      [90, 70],
      [120, 90],
    ]);
    __key('Escape');
  };
  for (const c of [
    'Voltear capa en horizontal',
    'Voltear capa en vertical',
    'Girar capa 90° a la derecha',
    'Girar capa 90° a la izquierda',
    'Girar capa 180°',
  ]) {
    S['Edición › ' + c] = async () => {
      __base('multi');
      __menu('Edición › ' + c);
      await __libreYa();
      if (E('!!S.tf')) __key('Enter');
    };
    S['Edición › ' + c + ' con selección'] = async () => {
      __base();
      rect(40, 30, 60, 50);
      __menu('Edición › ' + c);
      if (E('!!S.tf')) __key('Enter');
    };
  }
  S['recortar'] = async () => {
    __base('multi');
    tool('recorte');
    __stroke([
      [0, 0],
      [30, 20],
    ]);
    __key('Enter');
    tool('pincel');
  };
  /* ---------- edición ---------- */
  S['copiar y pegar'] = async () => {
    __base();
    sel(40, 30, 80, 60);
    __menu('Edición › Copiar');
    __menu('Edición › Pegar');
    await __sleep(120);
  };
  S['cortar'] = async () => {
    __base();
    sel(40, 30, 80, 60);
    __menu('Edición › Cortar');
    await __sleep(60);
  };
  S['copiar combinado'] = async () => {
    __base('multi');
    rect(40, 30, 80, 60);
    __menu('Edición › Copiar combinado');
    __menu('Edición › Pegar');
    await __sleep(120);
  };
  S['borrar selección'] = async () => {
    __base();
    sel(40, 30, 80, 60, 6);
    __menu('Edición › Borrar');
  };
  S['borrar capa entera'] = async () => {
    __base('multi');
    __menu('Edición › Borrar');
  };
  S['rellenar'] = async () => {
    __base();
    sel(40, 30, 80, 60);
    __menu('Edición › Rellenar…');
    await __raf();
    await D.ok();
  };
  S['rellenar según el contenido'] = async () => {
    __base();
    rect(80, 60, 20, 16);
    __menu('Edición › Rellenar según el contenido');
    await __sleep(80);
    await __libreYa();
  };
  S['contornear'] = async () => {
    __base();
    sel(40, 30, 80, 60);
    __menu('Edición › Contornear…');
    await __raf();
    await D.ok();
  };
  /* ---------- ajustes y filtros ---------- */
  const AJ = {
    'Imagen › Brillo/Contraste…': [
      [0, 40],
      [1, 30],
    ],
    'Imagen › Niveles… ': null,
    'Imagen › Niveles…': [[0, 20]],
    'Imagen › Curvas…': [],
    'Imagen › Tono/Saturación…': [
      [0, 60],
      [1, 30],
      [2, -10],
    ],
    'Imagen › Equilibrio de color…': [
      [0, 40],
      [1, -30],
      [2, 20],
    ],
    'Imagen › Blanco y negro…': [],
    'Imagen › Filtro de fotografía…': [],
    'Imagen › Umbral…': [[0, 120]],
    'Imagen › Posterizar…': [[0, 4]],
    'Filtro › Desenfoque gaussiano…': [[0, 224]],
    'Filtro › Desenfoque de movimiento…': [
      [0, 30],
      [1, 161],
    ],
    'Filtro › Máscara de enfoque…': [],
    'Filtro › Relieve…': [],
    'Filtro › Añadir ruido…': [],
    'Filtro › Mosaico…': [[0, 124]],
    'Filtro › Remolino…': [[0, 90]],
    'Filtro › Viñeta…': [],
  };
  for (const c in AJ)
    if (AJ[c])
      for (const v of ['', ' con selección', ' en máscara', ' bloqueada'])
        S[c + v] = async () => {
          __base(v === ' en máscara' ? 'multi' : 'simple');
          if (v === ' con selección') sel(40, 30, 90, 80, 8);
          if (v === ' en máscara') E('S.doc.layers[3].em=true');
          if (v === ' bloqueada') E('S.doc.layers[0].lock=true');
          const ok = __menu(c);
          await __raf();
          if (!D.on()) return { abre: false, ok };
          for (const [i, x] of AJ[c]) D.set(i, x);
          await __raf(3);
          await D.ok();
        };
  for (const c of [
    'Imagen › Invertir',
    'Imagen › Tono automático',
    'Imagen › Contraste automático',
    'Filtro › Enfocar',
    'Filtro › Hallar bordes',
    'Filtro › Solarizar',
    'Filtro › Nubes',
  ])
    for (const v of ['', ' con selección', ' en máscara', ' bloqueada'])
      S[c + v] = async () => {
        __base(v === ' en máscara' ? 'multi' : 'simple');
        if (v === ' con selección') sel(40, 30, 90, 80, 8);
        if (v === ' en máscara') E('S.doc.layers[3].em=true');
        if (v === ' bloqueada') E('S.doc.layers[0].lock=true');
        __seed(3);
        __menu(c);
        await __libreYa();
      };
  /* ---------- lienzo ---------- */
  for (const c of [
    'Girar lienzo 90° a la derecha',
    'Girar lienzo 90° a la izquierda',
    'Girar lienzo 180°',
    'Voltear lienzo en horizontal',
    'Voltear lienzo en vertical',
  ])
    S['Imagen › ' + c] = async () => {
      __base('multi');
      sel(20, 30, 70, 50);
      __menu('Imagen › ' + c);
    };
  S['Imagen › Recortar a la selección'] = async () => {
    __base('multi');
    rect(30, 20, 100, 90);
    __menu('Imagen › Recortar a la selección');
  };
  S['Imagen › Quitar bordes transparentes'] = async () => {
    __base();
    __menu('Imagen › Quitar bordes transparentes');
  };
  S['Imagen › Tamaño de imagen…'] = async () => {
    __base('multi');
    __menu('Imagen › Tamaño de imagen…');
    await __raf();
    const w = D.ins().find(e => e.type === 'number');
    w.value = 150;
    w.dispatchEvent(new Event('input', { bubbles: true }));
    await D.ok();
  };
  S['Imagen › Tamaño de lienzo…'] = async () => {
    __base('multi');
    __menu('Imagen › Tamaño de lienzo…');
    await __raf();
    const w = D.ins().filter(e => e.type === 'number');
    w[0].value = 260;
    w[0].dispatchEvent(new Event('input', { bubbles: true }));
    w[1].value = 120;
    w[1].dispatchEvent(new Event('input', { bubbles: true }));
    await D.ok();
  };
  /* ---------- capas ---------- */
  for (const c of [
    'Nueva capa',
    'Duplicar capa',
    'Borrar capa',
    'Capa vía copiar',
    'Capa vía cortar',
    'Mostrar todo',
    'Ocultar todo',
    'Revelar la selección',
    'Pintar la máscara',
    'Desactivar máscara',
    'Invertir máscara',
    'Aplicar máscara',
    'Eliminar máscara',
    'Máscara de recorte',
    'Bloquear transparencia',
    'Traer al frente',
    'Subir',
    'Bajar',
    'Enviar al fondo',
    'Combinar hacia abajo',
    'Combinar visibles',
    'Acoplar imagen',
  ])
    for (const i of [0, 1, 2, 3])
      S['Capa › ' + c + ' en ' + i] = async () => {
        __base('multi');
        cur(i);
        if (/vía|Revelar/.test(c)) sel(40, 30, 90, 70);
        __menu('Capa › ' + c);
        await __libreYa();
        if (D.on()) await D.ok();
      };
  S['Capa › Estilo de capa…'] = async () => {
    __base();
    __menu('Capa › Estilo de capa…');
    await __raf();
    for (const e of D.ins().filter(e => e.type === 'checkbox')) {
      e.checked = true;
      e.dispatchEvent(new Event('input', { bubbles: true }));
      e.dispatchEvent(new Event('change', { bubbles: true }));
    }
    await __raf(2);
    await D.ok();
  };
  /* ---------- texto ---------- */
  S['texto'] = async () => {
    __base();
    await document.fonts.load('700 30px Figtree');
    tool('texto');
    opt('tSize', 30);
    __tap(40, 40);
    await __raf();
    const T = q('#txEd');
    T.value = 'Hola\nTrazo';
    T.dispatchEvent(new Event('input', { bubbles: true }));
    __key('Enter', { ctrlKey: true, target: T });
    await __sleep(80);
    opt('tSize', 120);
  };
  /* ---------- 3D ---------- */
  S['capa 3D'] = async () => {
    __base();
    E('d3New()');
    await __raf(2);
    const v = q('#v3').getBoundingClientRect(),
      P = (x, y) => [v.left + v.width * x, v.top + v.height * y];
    for (const k of ['t', 'c', 'l']) {
      E(`OPT.d3k='${k}'`);
      const o = { t: 0.3, c: 0.5, l: 0.7 }[k],
        pts = [P(0.3, o), P(0.45, o - 0.1), P(0.6, o + 0.05), P(0.7, o)];
      __ev('pointerdown', ...pts[0], { pressure: 0.8 }, '#v3');
      for (const p of pts.slice(1)) __ev('pointermove', ...p, { pressure: 0.8 }, '#v3');
      __ev('pointerup', ...pts[3], { pressure: 0, buttons: 0 }, '#v3');
    }
    E("OPT.d3k='t'");
    E('d3Close(true)');
    await __raf(2);
  };
  /* corre una escena y revisa deshacer y rehacer */
  /* cada escena empieza con los ajustes de fábrica: el resultado no depende de las que se corrieron antes en la misma página */
  window.__fabrica = () =>
    E(
      "for(const k in BR0)BR[k]=JSON.parse(JSON.stringify(BR0[k]));Object.assign(OPT,JSON.parse(JSON.stringify(OPT0)));S.lb='pluma';S.gamma=1;S.sym=false;S.grid=false;S.cs=S.co=S.clip=null;S.recent=[];if(SC)rs(SX)",
    );
  window.__corre = async n => {
    const r = {};
    __fabrica();
    try {
      await Promise.race([
        S[n]().then(x => {
          if (x) r.x = x;
        }),
        __sleep(15000).then(() => {
          throw new Error('tardó demasiado');
        }),
      ]);
      await __libreYa();
      r.a = __estado();
      r.l = __libre();
      let k = 0;
      while (E('U.s.length') && k++ < 100) {
        if (E('undo()') === false) break;
      }
      r.b = __estado();
      while (E('U.r.length') && k++ < 200) {
        if (E('redo()') === false) break;
      }
      r.c = __estado();
    } catch (e) {
      r.err = String((e && e.message) || e);
    }
    try {
      E('if(dlgFin)dlgFin(null)');
      await __sleep(0);
      E('if(S.d3)d3Close(false)');
      E('if(S.te)textCancel()');
      E('S.tf&&tfCancel()');
      E("setTool('pincel')");
    } catch (e) {
      r.err2 = String(e);
    }
    return r;
  };
})();
