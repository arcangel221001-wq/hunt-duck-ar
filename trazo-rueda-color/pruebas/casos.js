const { T } = require('./correcciones');

/* ---------- trazos, texto y píxeles ---------- */
T('W1 el degradado no hereda la opacidad del trazo anterior', async () => {
  const f = async con => {
    __base();
    if (con) {
      __E("setTool('pincel');Object.assign(BR.pincel,{size:20,hard:.5,flow:.2,op:1})");
      __stroke([
        [30, 120, 0.1],
        [60, 120, 0.1],
      ]);
    }
    __E("setTool('degradado')");
    __stroke([
      [10, 5],
      [100, 5],
      [190, 5],
    ]);
    await __raf(1);
    return px(0, 10, 5);
  };
  const a = await f(false),
    b = await f(true);
  eq(b, a);
});
T('W2 el texto queda en su capa en el acto y en un solo paso', async () => {
  __base();
  texto('Hola', 40, 60);
  __E('settle()');
  eq(__E('S.doc.layers.length'), 2);
  eq(cap(1).text.s, 'Hola');
  eq(pasos(), 1);
});
T('W3 vaciar el texto de la única capa la deja vacía, y se deshace', async () => {
  vacio();
  __E("setTool('texto')");
  texto('Hola', 40, 60);
  __E('settle();S.doc.layers.shift();S.doc.cur=0;U.s=[];after()');
  const h = __hash(cap(0).c);
  __E('textOpen(S.doc.layers[0])');
  const A = document.querySelector('#txEd');
  A.value = '';
  A.dispatchEvent(new Event('input'));
  __E('settle()');
  await __sleep(50);
  eq(__E('S.doc.layers.length'), 1);
  eq(cap(0).text, null);
  ok(__E('contentBB(S.doc.layers[0].c)') === null, 'la capa tenía que quedar vacía');
  eq(pasos(), 1);
  __E('undo()');
  eq(__hash(cap(0).c), h);
  eq(cap(0).text.s, 'Hola');
});
T('W4 mover una capa de texto con máscara mueve también la máscara', async () => {
  __base();
  texto('Hola', 60, 60);
  __E('settle()');
  __E("addMask('white')");
  const M = cap(1).mask;
  M.x.clearRect(0, 0, 80, 150);
  __E('touch')(M);
  cap(1).em = false;
  __E('U.s=[];after()');
  const h0 = __hash(M.c),
    t0 = cap(1).text.x;
  __E("setTool('mover')");
  __stroke([
    [100, 70],
    [120, 80],
    [130, 90],
  ]);
  eq(cap(1).text.x, t0 + 30);
  const a = __px(cap(1).mask.c, 100, 50)[3],
    b = __px(cap(1).mask.c, 115, 50)[3];
  eq([a, b], [0, 255]);
  eq(pasos(), 1);
  __E('undo()');
  eq(__hash(cap(1).mask.c), h0);
});
T(
  'W5 un texto dibujado con letra de reemplazo se vuelve a dibujar cuando llega la suya',
  async () => {
    vacio(400, 200);
    __E("OPT.tFont='Bangers';OPT.tSize=60");
    texto('Trazo', 60, 100);
    __E('settle()');
    await __sleep(30);
    const a = __hash(__E('S.doc.layers[1].c')),
      n = pasos();
    await espera(() => [...document.fonts].some(f => /Bangers/.test(f.family) && f.status === 'loaded'), 6000);
    await __sleep(250);
    ok(__hash(__E('S.doc.layers[1].c')) !== a, 'seguía con la letra de reemplazo');
    eq(pasos(), n);
    await guardado();
  },
  { lentas: 900 },
);
T('W9 el corrector trabaja hasta el borde del lienzo', async () => {
  vacio();
  pinta(0, '#7090c0', 0, 0, 200, 150);
  pinta(0, '#101010', 0, 60, 8, 12);
  __E("setTool('corrector');Object.assign(BR.corrector,{size:30})");
  __stroke([
    [2, 62, 0.8],
    [3, 70, 0.8],
  ]);
  await __libreYa();
  const p = px(0, 0, 66);
  ok(Math.abs(p[0] - 0x70) < 12 && Math.abs(p[1] - 0x90) < 12 && Math.abs(p[2] - 0xc0) < 12, 'quedó la mancha: ' + p);
});
T('W13 recortar a menos de 16 px se guarda y se abre igual', async () => {
  __base();
  __E('cropTo({x:40,y:40,w:10,h:8})');
  await guardado();
  const id = __E('S.doc.id');
  await __E('newSized(100,100)');
  await __E('openDrawing')(id);
  eq([__E('S.doc.w'), __E('S.doc.h')], [10, 8]);
  eq([cap(0).c.width, cap(0).c.height], [10, 8]);
});
T('W14 «Volver a seleccionar» no trae una selección de otro tamaño', async () => {
  __base();
  __E("(()=>{const c=shapeTmp(),X=cx(c);X.fillStyle='#fff';X.fillRect(20,20,60,60);combineSel(c,'new',0,'S')})()");
  __E('deselect()');
  __E('cropTo({x:0,y:0,w:120,h:90})');
  __key('d', { ctrlKey: true, shiftKey: true });
  const s = __E('S.sel');
  ok(!s || s.c.width === 120, 'selección de ' + (s && s.c.width));
});
T('W15 quitar la selección apaga la máscara rápida', async () => {
  __base();
  __E("(()=>{const c=shapeTmp(),X=cx(c);X.fillStyle='#fff';X.fillRect(20,20,60,60);combineSel(c,'new',0,'S')})()");
  __E('toggleQM()');
  ok(__E('S.qm'));
  __E('undo()');
  ok(!__E('S.sel') && !__E('S.qm'), 'seguía en máscara rápida sin selección');
  eq(document.querySelector('#bQm').getAttribute('aria-pressed'), 'false');
});
T('W24 el remolino no oscurece las orillas', async () => {
  vacio();
  const x = cap(0).x;
  x.fillStyle = '#fff';
  x.beginPath();
  x.arc(100, 75, 40, 0, 7);
  x.fill();
  __E('touch')(cap(0));
  __E("runOp('Remolino',OPS.twirl,{a:300})");
  await __libreYa();
  ok(pasos() === 1, 'no se aplicó');
  const d = px(0, 0, 0),
    a = __px(cap(0).c, 0, 0, 200, 150);
  let mn = 255;
  for (let i = 0; i < a.length; i += 4) if (a[i + 3] > 8) mn = Math.min(mn, a[i], a[i + 1], a[i + 2]);
  ok(mn >= 250, 'mínimo ' + mn);
});

/* ---------- compuerta: con un ajuste abierto no se cambia el dibujo ---------- */
T('W6 con un ajuste abierto, las demás acciones avisan y no cambian nada', async () => {
  __base('multi');
  const e0 = JSON.stringify(__estado());
  __E('adjBC()');
  await __raf(2);
  ok(__E('!!S.modal'));
  for (const f of [
    'newLayer()',
    'dupLayer()',
    'delLayer()',
    'mergeDown()',
    'flatten()',
    'toggleClip()',
    'toggleLock()',
    'selAll()',
    'layerVia(false)',
    "addMask('white')",
    'maskInvert()',
    'cropTo({x:0,y:0,w:50,h:50})',
    'clearSel()',
    "fillWith('#ff0000','source-over',1,'x')",
    'nudge(5,0)',
    "(typeof layerBottom==='function'?layerBottom:()=>moveLayerTo(0))()",
    'selectLayer(0)',
    'cutSel()',
    "tfQuick(90,'x')",
    'd3New()',
    'toggleQM()',
    'setDpi(72)',
    'histTo(0)',
    'renameLayer(curL())&&0',
  ]) {
    if (f.startsWith('rename')) continue;
    try {
      __E(f);
    } catch (e) {
      throw new Error(f + ': ' + e.message);
    }
    ok(__E('!!S.modal'), f + ' cerró el ajuste');
  }
  const s = document.querySelector('#lop');
  s.value = 10;
  s.dispatchEvent(new Event('input', { bubbles: true }));
  __E('dlgFin(null)');
  await __raf(1);
  eq(JSON.stringify(__estado()), e0);
});
T('W11 cambiar el color no escribe en el almacenamiento a cada movimiento, y no se pierde al salir', async () => {
  __base();
  let n = 0;
  const f = Storage.prototype.setItem;
  Storage.prototype.setItem = function (k, v) {
    if (k === 'trazo.color') n++;
    return f.call(this, k, v);
  };
  for (let i = 0; i < 40; i++) __E('setColor')('#' + (0x204060 + i).toString(16));
  ok(n < 3, n + ' escrituras');
  window.trazoFlush();
  eq(JSON.parse(localStorage.getItem('trazo.color')), '#' + (0x204060 + 39).toString(16));
});
T('W12 deshacer solo vuelve a dibujar las miniaturas que cambiaron', async () => {
  __base('multi');
  await __raf(2);
  __E('selectLayer(0)');
  __E("setTool('pincel')");
  __stroke([
    [30, 30],
    [80, 60],
  ]);
  await __raf(2);
  await __sleep(400);
  __E('(()=>{const f=thumbTo;window.__n=0;thumbTo=function(...a){window.__n++;return f(...a)}})()');
  __E('undo()');
  await __raf(2);
  ok(window.__n <= 2, window.__n + ' miniaturas');
});

/* ---------- capas ---------- */
T('W16 combinar hacia abajo deja el dibujo igual (con recortes, máscaras y opacidad)', async () => {
  const dif = (a, b) => {
    let m = 0;
    for (let i = 0; i < a.length; i++) m = Math.max(m, Math.abs(a[i] - b[i]));
    return m;
  };
  for (const [cl, cur, ops] of [
    [[0, 1, 1], 2, [1, 0.8, 0.6]],
    [[0, 1, 1], 1, [1, 0.7, 0.5]],
    [[0, 0, 1], 2, [0.6, 0.8, 1]],
    [[0, 1, 0], 2, [1, 0.5, 0.7]],
    [[1, 1, 1], 2, [0.5, 0.6, 0.7]],
    [[0, 0, 0], 2, [0.4, 0.5, 0.6]],
  ]) {
    __base();
    const c = [
      ['#c04020', 10, 10, 120, 90],
      ['#20a050', 50, 30, 120, 60],
      ['#3040c0', 80, 5, 60, 140],
    ];
    __E('S.doc.layers.length=0');
    c.forEach(([k, x, y, w, h], i) => {
      const L = capa('C' + i, { clip: !!cl[i], op: ops[i] });
      L.x.fillStyle = k;
      L.x.fillRect(x, y, w, h);
      L.x.globalAlpha = 0.5;
      L.x.fillRect(x - 8, y - 8, w + 16, h + 16);
      L.x.globalAlpha = 1;
    });
    const M = (cap(1).mask = __E('mkMask(200,150,true)'));
    M.x.clearRect(100, 40, 30, 20);
    __E('S.doc.cur=' + cur + ';U.s=[];meta();after()');
    const a = __px(__E('compositeCanvas(true)'), 0, 0, 200, 150),
      jun = cl[1] && cl[2],
      B = __px(cap(0).c, 0, 0, 200, 150);
    __E('mergeDown()');
    await __raf(1);
    eq(__E('S.doc.layers.length'), 2, 'capas ' + cl);
    const b = __px(__E('compositeCanvas(true)'), 0, 0, 200, 150),
      /* dos capas recortadas a una base semitransparente no caben en una sola que dé exactamente lo mismo: ahí no se compara */
      m = dif(jun ? a.filter((_, i) => B[i | 3] % 255 === 0) : a, jun ? b.filter((_, i) => B[i | 3] % 255 === 0) : b);
    ok(m <= 3, `recortes ${cl} actual ${cur}: cambia hasta ${m}`);
    eq(pasos(), 1);
    __E('undo()');
    eq(dif(a, __px(__E('compositeCanvas(true)'), 0, 0, 200, 150)), 0, 'deshacer');
  }
});
T('W18 cortar con la máscara activa corta los píxeles que se copiaron', async () => {
  __base('multi');
  const L = cap(3);
  L.em = true;
  const m = __hash(L.mask.c);
  __E("(()=>{const c=shapeTmp(),X=cx(c);X.fillStyle='#fff';X.fillRect(100,40,30,30);combineSel(c,'new',0,'S')})()");
  __E('U.s=[];cutSel()');
  await __raf(1);
  eq(__hash(cap(3).mask.c), m, 'la máscara cambió');
  eq(__px(L.c, 110, 50), [0, 0, 0, 0]);
  eq(pasos(), 1);
  const C = __E('contentBB(S.clip.c)');
  eq([C.w, C.h], [30, 30]);
});
T('W19 una imagen de afuera del mismo tamaño que lo copiado va al centro y es la de afuera', async () => {
  vacio();
  pinta(0, '#ff0000', 0, 0, 40, 20);
  __E("(()=>{const c=shapeTmp(),X=cx(c);X.fillStyle='#fff';X.fillRect(0,0,40,20);combineSel(c,'new',0,'S')})()");
  __E('copySel(false)');
  const c = document.createElement('canvas');
  c.width = 40;
  c.height = 20;
  const x = c.getContext('2d');
  x.fillStyle = '#0000ff';
  x.fillRect(0, 0, 40, 20);
  const b = await new Promise(r => c.toBlob(r)),
    pegar = async b => {
      const n = __E('S.doc.layers.length'),
        t = new DataTransfer();
      t.items.add(new File([b], 'image.png', { type: 'image/png' }));
      document.body.dispatchEvent(new ClipboardEvent('paste', { bubbles: true, cancelable: true, clipboardData: t }));
      await espera(() => __E('S.doc.layers.length') > n);
      await __libreYa();
    };
  await pegar(b);
  eq(px(1, 100, 75), [0, 0, 255, 255]);
  eq(px(1, 5, 5)[3], 0);
  /* lo copiado en Trazo, que vuelve por el portapapeles del sistema, sí regresa a su lugar */
  await pegar(await __E('toBlob(S.clip.c)'));
  eq(px(2, 5, 5), [255, 0, 0, 255]);
});
T('W20 lo copiado de un lienzo grande se ve al pegarlo en uno chico', async () => {
  vacio(400, 300);
  pinta(0, '#ff0000', 350, 250, 40, 40);
  __E("(()=>{const c=shapeTmp(),X=cx(c);X.fillStyle='#fff';X.fillRect(350,250,40,40);combineSel(c,'new',0,'S')})()");
  __E('copySel(false)');
  await __E('newSized(100,80)');
  __E('pasteAny()');
  await __raf(1);
  eq(__E('S.doc.layers.length'), 2);
  eq(px(1, 50, 40), [255, 0, 0, 255]);
});
T('W21 mientras se rellena según el contenido no se puede cambiar el dibujo', async () => {
  __base();
  pinta(0, '#000', 90, 60, 12, 12);
  __E("(()=>{const c=shapeTmp(),X=cx(c);X.fillStyle='#fff';X.fillRect(86,56,20,20);combineSel(c,'new',0,'S')})()");
  __E('U.s=[];contentFill()');
  __E('newLayer()');
  __E('deselect()');
  eq(__E('S.doc.layers.length'), 1);
  await espera(() => pasos() === 1);
  await __libreYa();
  ok(px(0, 96, 66)[0] > 30, 'no rellenó');
  ok(__E('!S.modal'));
});
T('W42 colocar una imagen que no se puede poner no cambia el nombre de la capa', async () => {
  __base();
  __E('adjBC()');
  const c = document.createElement('canvas');
  c.width = c.height = 10;
  const b = await new Promise(r => c.toBlob(r));
  await __E('placeImageFile')(new File([b], 'foto.png', { type: 'image/png' }));
  eq(cap(0).name, 'Capa 1');
  eq(__E('S.tool') === 'transf', false);
  __E('dlgFin(null)');
});
T('W46 texto, formas, imágenes y pegado van encima del grupo de recorte', async () => {
  __base('multi');
  __E('selectLayer(1)');
  const b = await new Promise(r => cap(0).c.toBlob(r));
  await __E('placeImageFile')(new File([b], 'foto.png', { type: 'image/png' }));
  __E("setTool('pincel')");
  eq(__E('S.doc.layers.map(L=>L.name)'), ['Capa 1', 'Dos', 'Tres', 'foto', 'Cuatro']);
  __E('undo();selectLayer(1)');
  __E("setTool('frect');OPT.shFill=true");
  __stroke([
    [70, 20],
    [90, 40],
    [110, 60],
  ]);
  __key('Enter');
  eq(__E('S.doc.cur'), 3);
  eq(cap(2).name, 'Tres');
  __E('undo();selectLayer(1)');
  texto('A', 50, 50);
  __E('settle()');
  eq(__E('S.doc.cur'), 3);
});
T('W48 las capas de formas no repiten nombre', async () => {
  __base();
  __E("setTool('frect');OPT.shFill=true");
  const f = () => {
    __stroke([
      [70, 20],
      [90, 40],
      [110, 60],
    ]);
    __key('Enter');
  };
  f();
  f();
  __E('selectLayer(1);delLayer()');
  f();
  const n = __E('S.doc.layers.map(L=>L.name)');
  eq(new Set(n).size, n.length, n.join());
});
T('W49 girar una capa 90° y volver la deja idéntica', async () => {
  for (const [w, h] of [
    [61, 40],
    [60, 41],
    [61, 41],
    [60, 40],
  ]) {
    vacio();
    const g = cap(0).x.createImageData(w, h);
    for (let i = 0; i < g.data.length; i++) g.data[i] = i % 4 === 3 ? 255 : (i * 37) & 255;
    cap(0).x.putImageData(g, 50, 40);
    __E('touch')(cap(0));
    const a = __hash(cap(0).c);
    __E("tfQuick(90,'a')");
    __E('S.tf&&tfApply()');
    __E("tfQuick(-90,'b')");
    __E('S.tf&&tfApply()');
    eq(__hash(cap(0).c), a, w + '×' + h);
  }
});
T('W50 abrir un texto y aceptarlo igual no cuenta como cambio; cancelar una transformación lo deja como texto', async () => {
  __base();
  texto('Hola', 60, 60);
  __E('settle()');
  __E('U.s=[];after()');
  __E('textOpen(S.doc.layers[1])');
  __E('settle()');
  await __sleep(40);
  eq(pasos(), 0);
  __E("setTool('transf')");
  ok(__E('!!S.tf'));
  __E('tfCancel()');
  ok(!!cap(1).text, 'dejó de ser texto');
  eq(pasos(), 0);
});
T('W51 mover la vista con dos dedos sobre un texto no lo convierte en píxeles', async () => {
  __base();
  texto('Hola', 60, 60);
  __E("settle();S.finger='draw';setTool('pincel');U.s=[];after()");
  dedo('pointerdown', 60, 60, 11);
  dedo('pointerdown', 100, 60, 12);
  dedo('pointermove', 70, 70, 11);
  dedo('pointermove', 110, 70, 12);
  dedo('pointerup', 70, 70, 11);
  dedo('pointerup', 110, 70, 12);
  ok(!!cap(1).text);
  eq(pasos(), 0);
});
T('W52 cancelar un ajuste sobre un texto lo deja como texto; aplicarlo es un solo paso', async () => {
  __base();
  texto('Hola', 60, 60);
  __E('settle();U.s=[];after()');
  __E('adjBC()');
  await __raf(1);
  __E('dlgFin(null)');
  ok(!!cap(1).text);
  eq(pasos(), 0);
  __E('adjBC()');
  await __raf(1);
  __dlg.set(0, 60);
  await __dlg.ok();
  ok(!cap(1).text);
  eq(pasos(), 1);
  __E('undo()');
  ok(!!cap(1).text);
});
T('pintar sobre un texto es un solo paso de deshacer', async () => {
  __base();
  texto('Hola', 60, 60);
  __E("settle();setTool('pincel');U.s=[];after()");
  const h = __hash(cap(1).c);
  __stroke([
    [60, 60],
    [90, 80],
  ]);
  ok(!cap(1).text);
  eq(pasos(), 1);
  __E('undo()');
  ok(!!cap(1).text);
  eq(__hash(cap(1).c), h);
});
T('W58 guardar con «Estilo de capa» abierto guarda el estilo que tenía', async () => {
  __base();
  __E('fxDlg()');
  await __raf(1);
  __dlg.set(0, true);
  await __raf(1);
  __E('meta()');
  await __E('flush()');
  const r = await registro(__E('S.doc.id'));
  ok(!r.layers[0].fx, 'guardó ' + JSON.stringify(r.layers[0].fx));
  __E('dlgFin(null)');
});
T('W59 elegir una capa con un texto a medias elige la que se tocó', async () => {
  __base('multi');
  __E('selectLayer(0)');
  texto('Nuevo', 50, 50);
  __E('selectLayer(3)');
  eq(__E('curL().name'), 'Cuatro');
});
T('W61 subir una capa con un texto a medias mueve la capa, no otra', async () => {
  __base('multi');
  __E('selectLayer(0)');
  const n0 = __E('S.doc.layers.length');
  texto('Nuevo', 50, 50);
  __key(']', { ctrlKey: true, target: document.body });
  __E('settle()');
  eq(__E('S.doc.layers.length'), n0 + 1);
  eq(__E('S.doc.layers.map(L=>L.name)').indexOf('Capa 1'), 0);
});
T('ir a un punto de la historia descarta la forma a medias', async () => {
  __base();
  __E("setTool('pincel')");
  __stroke([
    [30, 30],
    [80, 60],
  ]);
  __E("setTool('frect');OPT.shFill=true");
  __stroke([
    [70, 20],
    [90, 40],
    [110, 60],
  ]);
  ok(__E('!!S.vs'));
  __E('histTo(0)');
  ok(!__E('S.vs'));
  eq(__E('S.doc.layers.length'), 1);
  eq([__E('U.s.length'), __E('U.r.length')], [0, 1]);
});

/* ---------- lápiz, dedos y teclado ---------- */
T('W7 un trazo del dedo que Android cancela al empezar no queda', async () => {
  __base();
  __E("S.finger='draw';setTool('pincel')");
  const h = __hash(cap(0).c);
  dedo('pointerdown', 40, 40);
  dedo('pointermove', 50, 50);
  dedo('pointercancel', 50, 50);
  eq(__hash(cap(0).c), h);
  eq(pasos(), 0);
  ok(__E('!D&&!ST&&!S.lv'));
});
T('W8 si no llega el final de un trazo, el siguiente se dibuja igual', async () => {
  __base();
  __E("setTool('pincel')");
  const a = __scr(30, 30),
    b = __scr(90, 60);
  __ev('pointerdown', ...a);
  __ev('pointermove', ...b);
  await __sleep(320);
  __ev('pointermove', b[0] + 5, b[1]);
  __stroke([
    [30, 120],
    [120, 120],
  ]);
  eq(pasos(), 2);
  ok(__E('!D&&!ST'));
});
T('W25 cancelar el arrastre de un vértice deja la forma y lo elegido como estaban', async () => {
  __base();
  __E("setTool('fvert')");
  for (const p of [
    [30, 30],
    [150, 40],
    [120, 120],
  ])
    __tap(...p);
  __key('Enter');
  ok(__E('!!S.vs'));
  __E('S.vs.sel=1');
  const g = JSON.stringify(__E('S.vs.g'));
  const p = __scr(30, 30);
  __ev('pointerdown', ...p);
  __ev('pointermove', p[0] + 30, p[1] + 30);
  __E('interrupt()');
  eq(JSON.stringify(__E('S.vs.g')), g);
  eq(__E('S.vs.sel'), 1);
  __E('vsCancel()');
});
T('W44 el primer dedo de un gesto de dos no rellena; un toque sí', async () => {
  __base();
  __E("S.finger='draw';setTool('cubeta')");
  const h = __hash(cap(0).c);
  dedo('pointerdown', 60, 60, 11);
  dedo('pointerdown', 100, 60, 12);
  dedo('pointermove', 50, 60, 11);
  dedo('pointermove', 120, 60, 12);
  dedo('pointerup', 50, 60, 11);
  dedo('pointerup', 120, 60, 12);
  eq(__hash(cap(0).c), h);
  eq(pasos(), 0);
  await __sleep(20);
  dedo('pointerdown', 5, 5, 11);
  dedo('pointerup', 5, 5, 11);
  eq(pasos(), 1);
  ok(__hash(cap(0).c) !== h);
});
T('W45 un gesto de dos dedos no deja un punto de más en el lazo poligonal', async () => {
  __base();
  __E("S.finger='draw';setTool('lazopol')");
  for (const p of [
    [20, 20],
    [100, 30],
  ]) {
    dedo('pointerdown', ...p);
    dedo('pointerup', ...p);
    await __sleep(400);
  }
  eq(__E('S.poly.pts.length'), 2);
  dedo('pointerdown', 120, 100, 11);
  dedo('pointerdown', 150, 100, 12);
  dedo('pointermove', 60, 100, 11);
  dedo('pointermove', 190, 100, 12);
  dedo('pointerup', 60, 100, 11);
  dedo('pointerup', 190, 100, 12);
  eq(__E('S.poly.pts.length'), 2);
  __E('polyCancel()');
});
T('W47 la barra espaciadora no queda apretada al cambiar de ventana', async () => {
  __base();
  __E("setTool('pincel')");
  document.body.dispatchEvent(new KeyboardEvent('keydown', { key: ' ', bubbles: true }));
  window.dispatchEvent(new Event('blur'));
  __stroke(
    [
      [30, 30],
      [90, 60],
    ],
    { pointerType: 'mouse' },
  );
  eq(pasos(), 1);
});
T('W53 los vértices que se van poniendo se mueven con la vista', async () => {
  __base('multi');
  __E("S.fg='#00ff00';OPT.vxB='forma';OPT.shW=14;setTool('fvert')");
  __tap(20, 140);
  __tap(190, 140);
  await __raf(2);
  __E('S.v.y-=40;S.dirty=true');
  await __raf(2);
  __E('S.v.y-=3;S.dirty=true');
  await __raf(1);
  const V = document.querySelector('#view'),
    q = __E('toScr(105,140)'),
    p = [...V.getContext('2d').getImageData(q[0], q[1], 1, 1).data];
  ok(p[1] > 200 && p[0] < 90, 'en pantalla ' + p);
  __E('vxCancel()');
});
T('W54 al levantar uno de tres dedos la vista no salta', async () => {
  __base();
  const S0 = [
    [300, 300],
    [500, 300],
    [400, 600],
  ];
  S0.forEach((p, i) => dedoP('pointerdown', p[0], p[1], 11 + i));
  dedoP('pointermove', 310, 305, 11);
  dedoP('pointermove', 400, 640, 13);
  const a = { ...__E('S.v') };
  dedoP('pointerup', 310, 305, 11);
  dedoP('pointermove', 501, 300, 12);
  const b = __E('S.v');
  ok(Math.abs(a.s - b.s) / a.s < 0.03 && Math.hypot(a.x - b.x, a.y - b.y) < 12, JSON.stringify([a, b]));
  dedoP('pointerup', 501, 300, 12);
  dedoP('pointerup', 400, 640, 13);
});
T('W55 un borrado largo con el botón del lápiz no se pierde si se interrumpe', async () => {
  __base();
  __E("OPT.gp='tmp';setTool('pincel');Object.assign(BR.borrador,{size:20})");
  const a = __scr(30, 60),
    o = { buttons: 3, button: 0 };
  __ev('pointerdown', ...a, { ...o, button: 2, buttons: 3 });
  for (let i = 1; i < 12; i++) {
    const p = __scr(30 + i * 9, 60);
    __ev('pointermove', ...p, o);
    await __sleep(32);
  }
  __E('interrupt()');
  eq(pasos(), 1);
  eq(__px(cap(0).c, 80, 60)[3], 0);
});
T('W56 acercar con dos dedos no suelta la forma que se está editando', async () => {
  __base();
  __E("S.finger='draw';setTool('frect');OPT.shFill=true");
  __stroke([
    [70, 50],
    [90, 70],
    [110, 90],
  ]);
  ok(__E('S.vs&&S.vs.ed'));
  await __sleep(2200); /* que no parezca la palma */
  dedo('pointerdown', 5, 5, 11);
  dedo('pointerdown', 190, 140, 12);
  dedo('pointermove', 25, 25, 11);
  dedo('pointermove', 170, 120, 12);
  dedo('pointerup', 25, 25, 11);
  dedo('pointerup', 170, 120, 12);
  ok(__E('!!S.vs'), 'soltó la forma');
  eq(pasos(), 0);
  await __sleep(20);
  dedo('pointerdown', 5, 5, 11);
  dedo('pointerup', 5, 5, 11);
  ok(!__E('S.vs'), 'un toque afuera tenía que soltarla');
  eq(pasos(), 1);
});
T('W57 el primer dedo de un gesto no mueve lo que se transforma ni el recorte', async () => {
  __base();
  __E("S.finger='draw';setTool('transf')");
  const c = __E('[S.tf.cx,S.tf.cy]');
  dedo('pointerdown', 90, 70, 11);
  dedo('pointermove', 98, 78, 11);
  dedo('pointerdown', 150, 70, 12);
  eq(__E('[S.tf.cx,S.tf.cy]'), c);
  dedo('pointerup', 98, 78, 11);
  dedo('pointerup', 150, 70, 12);
  __E('tfCancel()');
  __E("setTool('recorte')");
  dedo('pointerdown', 0, 0, 11);
  dedo('pointermove', 20, 20, 11);
  dedo('pointerdown', 150, 70, 12);
  eq(__E('[S.crop.x,S.crop.y,S.crop.w,S.crop.h]'), [0, 0, 200, 150]);
  dedo('pointerup', 20, 20, 11);
  dedo('pointerup', 150, 70, 12);
});
T(
  'W60 si algo falla a mitad de un trazo, el siguiente funciona',
  async () => {
    __base();
    __E("setTool('pincel')");
    __E("(()=>{const f=HB.move;let n=0;HB.move=function(...a){if(n++===1)throw new Error('prueba');return f.apply(this,a)}})()");
    __stroke([
      [30, 30],
      [50, 40],
      [80, 60],
      [90, 70],
    ]);
    ok(__E('!D&&!ST&&!S.lv'), 'quedó a medias');
    ok(/salió mal/.test(aviso()), aviso());
    const n = pasos();
    __stroke([
      [30, 120],
      [120, 120],
    ]);
    eq(pasos(), n + 1);
  },
  { avisos: true },
);

/* ---------- 3D ---------- */
const D3 = `__E("d3New()");const cv=document.querySelector('#v3'),R=cv.getBoundingClientRect(),P=(t,x,y,o={})=>__ev(t,R.left+x,R.top+y,{pressure:t==='pointerup'?0:.5,buttons:t==='pointerup'?0:1,...o},'#v3');const tr=async(fin='pointerup',o={})=>{P('pointerdown',400,300,o);for(let i=1;i<14;i++){P('pointermove',400+i*14,300+i*6,o);await __sleep(28)}P(fin,582,378,o)};`;
T(
  'W38 en 3D, un contacto cancelado o sin final no deja el lápiz trabado',
  new Function(
    'return (async()=>{__base();' +
      D3 +
      `
  await tr();eq(__E('S.d3.st.length'),1);P('pointerdown',300,300);P('pointermove',340,320);await __sleep(330);for(let i=0;i<8;i++)P('pointermove',350+i*14,330+i*5);
  await tr();eq(__E('S.d3.st.length'),3);ok(!__E('P3.D')&&!__E('S.d3.live'));
  __E("S.finger='draw'");P('pointerdown',300,200,{pointerId:11,pointerType:'touch'});P('pointermove',310,210,{pointerId:11,pointerType:'touch'});P('pointercancel',310,210,{pointerId:11,pointerType:'touch',pressure:0,buttons:0});eq(__E('S.d3.st.length'),3);ok(!__E('P3.D')&&!__E('S.d3.live'));__E('d3Close(true)');eq(__E('S.doc.layers.length'),2)})()`,
  ),
);
T(
  'W37 si el 3D no se puede pintar al cambiar el tamaño, la capa conserva su imagen',
  new Function(
    'return (async()=>{__base();' +
      D3 +
      `await tr();__E('d3Close(true)');const L=cap(1);ok(__E('contentBB(S.doc.layers[1].c)')!==null,'no pintó');__E("g3Export=()=>{throw new Error('webgl')}");__menu('Imagen › Tamaño de imagen…');await __raf(1);__dlg.set('#isw',100);await __dlg.ok();eq(__E('S.doc.w'),100);ok(__E('contentBB(S.doc.layers[1].c)')!==null,'la capa quedó vacía')})()`,
  ),
  { avisos: true },
);
T(
  'si el 3D del aparato se cae, los trazos quedan en la capa y se pintan cuando vuelve',
  new Function(
    'return (async()=>{__base();' +
      D3 +
      `await tr();__E("window.__g3=g3Export;G3.lost=true;g3Export=()=>{throw new Error('webgl')}");__E('d3Close(true)');eq(__E('S.doc.layers.length'),2);eq(cap(1).d3.st.length,1);__E('G3.lost=false;g3Export=window.__g3;d3Late()');ok(__E('contentBB(S.doc.layers[1].c)')!==null,'no la pintó')})()`,
  ),
  { avisos: true },
);

/* ---------- guardado ---------- */
T('W26 la forma a medias se queda en su dibujo y no pasa al siguiente', async () => {
  __base();
  __E("setTool('frect');OPT.shFill=true");
  __stroke([
    [70, 20],
    [90, 40],
    [110, 60],
  ]);
  ok(__E('!!S.vs'));
  const id = __E('S.doc.id'),
    d = __E('S.doc');
  __E('setDoc(blankDoc(100,80))');
  await __raf(1);
  ok(!__E('S.vs') && !__E('S.lv'));
  eq(document.querySelector('#vsp').hidden, true);
  eq(d.layers.length, 2);
  await __E('chain');
  const r = await registro(id);
  eq(r.layers.length, 2);
});
T(
  'W27 lo que no se pudo guardar se reintenta aunque ya no esté abierto',
  async () => {
    __base();
    await guardado();
    const id = __E('S.doc.id');
    __E("setTool('pincel')");
    __stroke([
      [30, 120],
      [120, 120],
    ]);
    __E("(()=>{const f=IDB.put;let n=0;IDB.put=function(...a){if(n++<1)return Promise.reject(new Error('prueba'));return f.apply(this,a)}})()");
    const h = __hash(cap(0).c);
    await __E('flush()');
    ok(/No se pudo guardar/.test(aviso()), aviso());
    __E('setDoc(blankDoc(50,50))');
    await __E('chain');
    __E('retry(0)');
    await __sleep(50);
    await __E('chain');
    const r = await registro(id),
      i = await createImageBitmap(r.layers[0].b),
      c = document.createElement('canvas');
    c.width = 200;
    c.height = 150;
    c.getContext('2d').drawImage(i, 0, 0);
    eq(__hash(c), h);
  },
  { avisos: true },
);
T(
  'un guardado que falla en un cambio solo de píxeles se repite',
  async () => {
    __base();
    await guardado();
    __E("setTool('pincel')");
    __stroke([
      [30, 120],
      [120, 120],
    ]);
    __E("(()=>{const f=IDB.put;let n=0;IDB.put=function(...a){if(n++<1)return Promise.reject(new Error('prueba'));return f.apply(this,a)}})()");
    await __E('flush()');
    ok(__E('dirtyDoc(S.doc)'), 'dice que ya está guardado');
    await __E('flush()');
    ok(!__E('dirtyDoc(S.doc)'));
  },
  { avisos: true },
);
T(
  'W62 sin espacio, lo dice; y al borrar un dibujo se guarda solo',
  async () => {
    __base();
    await guardado();
    const viejo = __E('S.doc.id');
    await __E('newSized(60,60)');
    __E("setTool('pincel')");
    __stroke([
      [10, 10],
      [40, 40],
    ]);
    __E("IDB.__put=IDB.put;IDB.put=()=>Promise.reject(new DOMException('lleno','QuotaExceededError'))");
    await __E('flush()');
    ok(/Se llenó el espacio/.test(aviso()), aviso());
    __E('IDB.put=IDB.__put');
    await __E('delDrawing')(viejo);
    await __sleep(60);
    await __E('chain');
    ok(!__E('dirtyDoc(S.doc)'), 'no se guardó solo');
  },
  { avisos: true },
);
T(
  'W28 una capa dañada no destruye el dibujo guardado',
  async () => {
    __base('multi');
    await guardado();
    const id = __E('S.doc.id');
    await __E('newSized(50,50)');
    const r = await registro(id),
      n = r.layers.length,
      bueno = r.layers[1].b;
    r.layers[1].b = bueno.slice(0, bueno.size >> 1, 'image/png');
    await __E('r=>IDB.put(r)')(r);
    const p = __E('openDrawing')(id);
    await espera(() => __dlg.on());
    ok(/Dos/.test(document.querySelector('#dlg').textContent));
    __dlg.btn('Abrir una copia');
    await p;
    ok(__E('S.doc.id') !== id);
    ok(/recuperado/.test(__E('S.doc.name')));
    eq(__E('S.doc.layers.length'), n);
    __E('selectLayer(0)');
    __E("setTool('pincel')");
    __stroke([
      [30, 120],
      [120, 120],
    ]);
    await guardado();
    const q = await registro(id);
    eq(
      q.layers.map(l => l.b.size),
      r.layers.map(l => l.b.size),
    );
  },
  { avisos: true },
);
T('W29 abrir la galería dos veces seguidas no repite los dibujos', async () => {
  __base();
  await guardado();
  __E('openGal()');
  __E('openGal()');
  await espera(() => document.querySelectorAll('#cards .card').length > 0);
  await __sleep(150);
  eq(document.querySelectorAll('#cards .card').length, 1);
  eq(document.querySelectorAll('#gNew').length, 1);
  __E('closeGal()');
});
T('W30 si se tocan dos dibujos seguidos queda el último', async () => {
  __base('simple', 900, 700);
  __E('U.s=[]');
  await guardado();
  const a = __E('S.doc.id');
  await __E('newSized(60,60)');
  __E("setTool('pincel')");
  __stroke([
    [10, 10],
    [40, 40],
  ]);
  await guardado();
  const b = __E('S.doc.id');
  await __E('newSized(70,70)');
  const p = [__E('openDrawing')(a), __E('openDrawing')(b)];
  await Promise.all(p);
  await __sleep(200);
  eq(__E('S.doc.id'), b);
});
T('W31 se sigue guardando si otra ventana hizo cerrar la base de datos', async () => {
  __base();
  await guardado();
  const db = await __E('IDB.open()');
  db.onversionchange();
  __E("setTool('pincel')");
  __stroke([
    [30, 120],
    [120, 120],
  ]);
  await __E('flush()');
  ok(!__E('dirtyDoc(S.doc)'));
  (await __E('IDB.open()')).close();
  __stroke([
    [30, 100],
    [120, 100],
  ]);
  await __E('flush()');
  ok(!__E('dirtyDoc(S.doc)'));
});
T('W32 lo que se exporta es el dibujo de un momento, no una mezcla', async () => {
  vacio(900, 700);
  const B = capa('Dos');
  pinta(0, '#ff0000', 0, 0, 900, 700);
  __E('meta();after()');
  const p = __E('projectBlob(S.doc)');
  await __sleep(0);
  __E('(()=>{const[a,b]=S.doc.layers;b.x.drawImage(a.c,0,0);a.x.clearRect(0,0,900,700);touch(a);touch(b);meta()})()');
  const m = JSON.parse(await (await p).text());
  const uno = async u => {
    const i = await createImageBitmap(await (await fetch(u)).blob()),
      c = document.createElement('canvas');
    c.width = 900;
    c.height = 700;
    c.getContext('2d').drawImage(i, 0, 0);
    return __px(c, 5, 5)[3];
  };
  const v = [await uno(m.layers[0].png), await uno(m.layers[1].png)];
  ok(v[0] !== v[1], 'salió mezclado: ' + v);
});
T('W34 una capa sin opacidad escrita se ve', async () => {
  const c = document.createElement('canvas');
  c.width = c.height = 20;
  c.getContext('2d').fillRect(0, 0, 20, 20);
  const d = await __E('buildDoc')('x', { w: 20, h: 20, layers: [{ name: 'A', op: null, png: c.toDataURL() }] }, l => l.png);
  eq(d.layers[0].op, 1);
  eq(__px(d.layers[0].c, 5, 5), [0, 0, 0, 255]);
});
T('W35 después de exportar con cambios sin guardar no dice «Guardado»', async () => {
  __base();
  await guardado();
  __E("setTool('pincel')");
  __stroke([
    [30, 120],
    [120, 120],
  ]);
  __E('deliver=async()=>{}');
  const p = __E('exportDlg()');
  await __raf(1);
  __dlg.btn('Guardar');
  await p;
  const s = document.querySelector('#status').textContent;
  ok(!/^Guardado/.test(s) || !__E('dirtyDoc(S.doc)'), s);
});
T('W36 al exportar con el fondo oculto, desmarcar «Fondo transparente» lo incluye', async () => {
  vacio();
  __E("S.doc.paper='#336699';S.doc.paperOn=false;deliver=async(b)=>{window.__b=b}");
  const p = __E('exportDlg()');
  await __raf(1);
  __dlg.set('#xt', false);
  __dlg.btn('Guardar');
  await p;
  const i = await createImageBitmap(window.__b),
    c = document.createElement('canvas');
  c.width = 200;
  c.height = 150;
  c.getContext('2d').drawImage(i, 0, 0);
  eq(__px(c, 5, 5), [0x33, 0x66, 0x99, 255]);
});
T('W40 si se cambia el tamaño mientras se guarda, no se guardan capas de dos tamaños', async () => {
  __base('multi', 900, 700);
  const p = __E('flush()');
  await __sleep(5);
  __E('cropTo({x:0,y:0,w:300,h:200})');
  await p;
  const r = await registro(__E('S.doc.id'));
  if (r)
    for (const l of r.layers) {
      const i = await createImageBitmap(l.b);
      eq([i.width, i.height], [r.w, r.h]);
    }
});
T('W41 las tipografías de los textos cargan', async () => {
  for (const f of ['Bangers', 'Pacifico', 'Anton', 'Caveat', 'Bebas Neue', 'Playfair Display', 'Merriweather', 'Roboto Mono', 'Figtree']) {
    await document.fonts.load('30px "' + f + '"', 'Hola');
    ok(document.fonts.check('30px "' + f + '"', 'Hola') && [...document.fonts].some(x => x.family.replace(/"/g, '') === f && x.status === 'loaded'), f);
  }
});
T(
  'W71 si no hay lugar para unos pinceles importados, los demás se siguen guardando y borrando',
  async () => {
    const r = { presets: [{ name: 'A', tip: 1, size: 20, sp: 0.2 }], samples: [{ id: 1, w: 8, h: 8, ow: 8, oh: 8, data: new Uint8Array(64).fill(200) }] };
    __E("IDB.__put=IDB.put;IDB.put=()=>Promise.reject(new DOMException('lleno','QuotaExceededError'))");
    await __E('abrBuild')(r, 'uno.abr');
    __E('IDB.put=IDB.__put');
    ok(!__E('BS.noDB'), 'dejó de guardar todos');
    await __E('abrBuild')(r, 'dos.abr');
    eq((await __E("IDB.all('b')")).length, 1);
  },
  { avisos: true },
);
T('borrar el dibujo abierto mientras se guarda no lo resucita', async () => {
  __base('multi', 900, 700);
  const id = __E('S.doc.id');
  __E('flush()');
  await __sleep(3);
  await __E('delDrawing')(id);
  await __sleep(100);
  await __E('chain');
  ok(!(await registro(id)), 'volvió');
  ok(__E('S.doc.id') !== id);
});
T(
  'un dibujo que no se puede guardar no se cierra sin preguntar',
  async () => {
    __base();
    __E("IDB.put=()=>Promise.reject(new Error('prueba'))");
    const id = __E('S.doc.id'),
      p = __E('newSized(50,50)');
    await espera(() => __dlg.on());
    __dlg.btn('Quedarme en este dibujo');
    eq(await p, false);
    eq(__E('S.doc.id'), id);
    const q = __E('newSized(50,50)');
    await espera(() => __dlg.on());
    __dlg.btn('Seguir y perderlo');
    eq(await q, true);
    ok(__E('S.doc.id') !== id);
    eq(__E('PEND.size'), 0);
  },
  { avisos: true },
);
T('al salir de la página se guarda el trazo y la forma a medias', async () => {
  __base();
  __E("setTool('frect');OPT.shFill=true");
  __stroke([
    [70, 20],
    [90, 40],
    [110, 60],
  ]);
  window.trazoFlush();
  await __E('chain');
  const r = await registro(__E('S.doc.id'));
  eq(r.layers.length, 2);
});

/* ---------- .trazo y versión tablet ---------- */
T('los datos que esta versión no usa se conservan al guardar y al exportar', async () => {
  const c = document.createElement('canvas');
  c.width = c.height = 30;
  c.getContext('2d').fillRect(5, 5, 9, 9);
  const png = c.toDataURL();
  const m = {
    app: 'trazo',
    v: 2,
    name: 'De la tablet',
    w: 30,
    h: 30,
    dpi: 150,
    paper: '#ffffff',
    paperOn: true,
    cur: 1,
    algo: { a: [[1, 2], [3]] },
    layers: [
      { name: 'Fondo', op: 1, vis: true, blend: 'source-over', locked: true, raro: 'sí', png, mask: null },
      { name: 'Otra', op: 0.5, vis: true, blend: 'multiply', png, mask: null },
    ],
  };
  await __E('openProject')(new File([JSON.stringify(m)], 'a.trazo'));
  eq(__E('S.doc.name'), 'De la tablet');
  const id = __E('S.doc.id');
  await __E('flush()');
  await __E('newSized(50,50)');
  await __E('openDrawing')(id);
  const o = JSON.parse(await (await __E('projectBlob(S.doc)')).text());
  eq(o.layers[0].locked, true);
  eq(o.layers[0].raro, 'sí');
  eq(o.algo, m.algo);
  eq('locked' in o.layers[1], false);
  eq('_x' in o, false);
  eq(o.layers[1].op, 0.5);
});
T(
  'un proyecto con una capa dañada se abre y dice cuál falta',
  async () => {
    const c = document.createElement('canvas');
    c.width = c.height = 30;
    c.getContext('2d').fillRect(5, 5, 9, 9);
    const png = c.toDataURL();
    await __E('openProject')(
      new File(
        [
          JSON.stringify({
            app: 'trazo',
            w: 30,
            h: 30,
            layers: [
              { name: 'Buena', png },
              { name: 'Rota', png: png.slice(0, 90) + '%%%' },
            ],
          }),
        ],
        'a.trazo',
      ),
    );
    eq(__E('S.doc.layers.length'), 2);
    ok(/Rota/.test(aviso()), aviso());
  },
  { avisos: true },
);
T('un proyecto de más de 4096 px se achica entero', async () => {
  const c = document.createElement('canvas');
  c.width = 5000;
  c.height = 100;
  const x = c.getContext('2d');
  x.fillStyle = '#f00';
  x.fillRect(4900, 0, 100, 100);
  await __E('openProject')(new File([JSON.stringify({ app: 'trazo', w: 5000, h: 100, layers: [{ name: 'A', png: c.toDataURL() }] })], 'a.trazo'));
  eq([__E('S.doc.w'), __E('S.doc.h')], [4096, 82]);
  eq(px(0, 4080, 40), [255, 0, 0, 255]);
  eq(px(0, 3900, 40)[3], 0);
});
T(
  'un archivo que no es un proyecto no cierra el dibujo abierto',
  async () => {
    __base();
    const id = __E('S.doc.id');
    for (const t of ['hola', '{"app":"otra","layers":[]}', '{"app":"trazo","layers":[{"name":"a"', '']) {
      await __E('openProject')(new File([t], 'a.trazo'));
      eq(__E('S.doc.id'), id);
      ok(/no es un proyecto/.test(aviso()), aviso());
    }
  },
  { avisos: true },
);
