/* acciones al azar (con semilla) y lo que siempre tiene que cumplirse después */
(() => {
  const E = s => __E(s),
    q = s => document.querySelector(s),
    qa = s => [...document.querySelectorAll(s)];
  const TOOLS = [
    'mover',
    'transf',
    'mrect',
    'mell',
    'lazo',
    'lazopol',
    'varita',
    'recorte',
    'gotero',
    'corrector',
    'clon',
    'pincel',
    'pluma',
    'lapiz',
    'rotulador',
    'aero',
    'reemplazo',
    'borrador',
    'borrmag',
    'degradado',
    'cubeta',
    'desenf',
    'enfocar',
    'dedo',
    'sobreexp',
    'subexp',
    'esponja',
    'texto',
    'frect',
    'fell',
    'flinea',
    'fpoli',
    'fvert',
    'mano',
    'rotvista',
    'zoom',
  ];
  const PINTA = ['pincel', 'pluma', 'lapiz', 'borrador', 'rotulador', 'aero'];
  /* estos no: abren el selector de archivos, salen del dibujo o no dependen de él */
  const NOMENU =
    /^(Archivo › (?!Guardar ahora)|Ayuda ›|Vista › Pantalla completa|Vista › Menú radial|Capa › Exportar modelo|Capa › (Nueva capa 3D|Editar en 3D))/;
  window.__azar = async (seed, pasos, o = {}) => {
    let z = (seed * 2654435761) >>> 0 || 1;
    const R = () => {
      z ^= z << 13;
      z >>>= 0;
      z ^= z >>> 17;
      z ^= z << 5;
      z >>>= 0;
      return z / 4294967296;
    };
    const ri = (a, b) => a + Math.floor(R() * (b - a + 1)),
      pk = a => a[Math.floor(R() * a.length)],
      log = [],
      L = s => {
        log.push(s);
        window.__log = log;
      };
    const W = ri(70, 260),
      H = ri(60, 200);
    __base(R() < 0.7 ? 'multi' : 'simple', W, H);
    E('U.s=[];U.r=[];U.b=0;after()');
    __seed(seed);
    E("deliver=async()=>{};sysCopy=()=>{};S.finger='" + pk(['auto', 'draw', 'nav']) + "';OPT.palm='" + pk(['off', 'normal']) + "';OPT.gp='" + pk(E('GPEN')) + "'");
    await __raf(1);
    const pt = () => [ri(-15, W + 15), ri(-15, H + 15), 0.2 + R() * 0.8];
    const E0 = __estado();
    const A = {
      async herramienta() {
        const t = R() < 0.5 ? pk(PINTA) : pk(TOOLS);
        L('tool ' + t);
        E("setTool('" + t + "')");
      },
      async trazo() {
        const n = ri(1, 7),
          p = [];
        for (let i = 0; i < n; i++) p.push(pt());
        const r = R(),
          op = r < 0.6 ? {} : r < 0.75 ? { pointerType: 'mouse', pressure: 0.5 } : { pointerType: 'touch', pointerId: ri(20, 22), width: 18, height: 18 };
        if (R() < 0.08) op.fin = 'pointercancel';
        if (R() < 0.1 && !op.pointerType) {
          op.buttons = 3;
          op.button = 2;
        }
        L('trazo ' + n + ' ' + (op.pointerType || 'pen') + (op.fin ? ' cancelado' : '') + (op.buttons ? ' botón' : ''));
        __stroke(p, op);
      },
      async perdido() {
        const a = __scr(...pt()),
          b = __scr(...pt());
        L('trazo sin final');
        __ev('pointerdown', ...a);
        __ev('pointermove', ...b);
        if (R() < 0.5) await __sleep(ri(10, 330));
      },
      async toque() {
        const p = pt();
        L('toque');
        __tap(p[0], p[1], R() < 0.3 ? { pointerType: 'touch', pointerId: 31, width: 18, height: 18 } : {});
      },
      async gesto() {
        const n = R() < 0.75 ? 2 : 3,
          P = [];
        for (let i = 0; i < n; i++) P.push([ri(200, 900), ri(150, 650)]);
        const mv = R() < 0.7,
          F = (t, i, x, y) =>
            __ev(t, x, y, {
              pointerId: 41 + i,
              pointerType: 'touch',
              isPrimary: i === 0,
              pressure: t === 'pointerup' ? 0 : 0.5,
              buttons: t === 'pointerup' ? 0 : 1,
              width: 18,
              height: 18,
            });
        L('gesto ' + n + (mv ? ' mueve' : ' toque'));
        P.forEach((p, i) => F('pointerdown', i, ...p));
        if (mv)
          for (let k = 0; k < 3; k++)
            P.forEach((p, i) => {
              p[0] += ri(-60, 60);
              p[1] += ri(-60, 60);
              F('pointermove', i, ...p);
            });
        P.forEach((p, i) => F(R() < 0.06 ? 'pointercancel' : 'pointerup', i, ...p));
      },
      async tecla() {
        const k = pk([
          ['Enter'],
          ['Escape'],
          ['Delete'],
          ['Backspace'],
          ['ArrowLeft'],
          ['ArrowUp', { shiftKey: true }],
          ['b'],
          ['e'],
          ['v'],
          ['q'],
          ['x'],
          ['d'],
          ['['],
          [']'],
          ['5'],
          [' '],
          ['z', { ctrlKey: true }],
          ['z', { ctrlKey: true, shiftKey: true }],
          ['j', { ctrlKey: true }],
          ['e', { ctrlKey: true }],
          ['a', { ctrlKey: true }],
          ['d', { ctrlKey: true }],
          ['i', { ctrlKey: true }],
          ['x', { ctrlKey: true }],
          ['c', { ctrlKey: true }],
          ['t', { ctrlKey: true }],
          ['g', { ctrlKey: true, altKey: true }],
          [']', { ctrlKey: true }],
          ['[', { ctrlKey: true, shiftKey: true }],
        ]);
        L('tecla ' + JSON.stringify(k));
        __key(...k);
      },
      async menu() {
        const D = E('menuDefs()'),
          l = [];
        for (const [m, it] of D) for (const x of it) if (Array.isArray(x) && x[2] && !NOMENU.test(m + ' › ' + x[0])) l.push([m + ' › ' + x[0], x]);
        const [n, it] = pk(l);
        if (it[3] && !it[3]()) return;
        L('menú ' + n);
        E('runItem')(it);
        await __raf(1);
        if (R() < 0.75) await A.dialogo();
      },
      async dialogo() {
        if (q('#dlg').hidden) return;
        for (const e of __dlg.ins())
          if (R() < 0.6) {
            if (e.type === 'checkbox') e.checked = R() < 0.5;
            else if (e.type === 'range') e.value = +e.min + R() * (e.max - e.min);
            else if (e.type === 'number') e.value = ri(20, 300);
            else if (e.type === 'select-one' || e.tagName === 'SELECT') e.selectedIndex = ri(0, e.options.length - 1);
            else if (e.type === 'color') e.value = '#' + ri(0, 0xffffff).toString(16).padStart(6, '0');
            else if (e.type === 'text') e.value = 'N' + ri(1, 99);
            else continue;
            e.dispatchEvent(new Event('input', { bubbles: true }));
            e.dispatchEvent(new Event('change', { bubbles: true }));
            if (R() < 0.3) await __raf(1);
          }
        const B = qa('#dlg .acts button').filter(b => !b.disabled),
          b = R() < 0.65 ? q('#dlg .acts .pri') || pk(B) : pk(B);
        L('diálogo «' + (q('#dlg h2,#dlg .ttl') || {}).textContent + '» ' + (b ? b.textContent : ''));
        if (b) b.click();
        await __raf(1);
        if (R() < 0.8) await libre();
      },
      async ajuste() {
        const f = pk(['adjBC()', 'adjLevels()', 'adjHS()', 'fBlur()', 'fMosaic()', 'fTwirl()', 'fNoise()', 'fxDlg()']);
        L('ajuste ' + f);
        E(f);
        await __raf(1);
        if (R() < 0.6) await A.dialogo();
      },
      async capa() {
        const n = E('S.doc.layers.length'),
          i = ri(0, n - 1),
          f = pk([
            'selectLayer(' + i + ')',
            'selectLayer(' + i + ',true)',
            'newLayer()',
            'dupLayer()',
            'delLayer()',
            'mergeDown()',
            'layerUp()',
            'layerDown()',
            'layerTop()',
            'layerBottom()',
            'toggleClip()',
            'toggleLock()',
            "addMask('" + pk(['all', 'hide', 'sel']) + "')",
            'maskToggle()',
            'maskInvert()',
            'maskApply()',
            'maskDelete()',
            'layerVia(true)',
            'layerVia(false)',
            'rasterize(curL())',
          ]);
        if (n > 9 && /newLayer|dupLayer|layerVia/.test(f)) return;
        L('capa ' + f);
        E(f);
      },
      async panel() {
        const c = R();
        if (c < 0.5) {
          const s = q('#lop');
          s.value = ri(5, 100);
          L('opacidad ' + s.value);
          s.dispatchEvent(new Event('input', { bubbles: true }));
          if (R() < 0.8) s.dispatchEvent(new Event('change', { bubbles: true }));
        } else {
          const s = q('#lblend');
          s.selectedIndex = ri(0, s.options.length - 1);
          L('modo ' + s.value);
          s.dispatchEvent(new Event('change', { bubbles: true }));
        }
      },
      async color() {
        L('color');
        const c = '#' + ri(0, 0xffffff).toString(16).padStart(6, '0');
        E(pk(['setColor', 'setBg']))(c);
        if (R() < 0.3) E('swapColors()');
      },
      async opciones() {
        const t = pk(Object.keys(E('BR'))),
          v = { size: ri(1, 70), hard: R(), op: 0.1 + R() * 0.9, flow: 0.05 + R() * 0.95, sp: 0.03 + R() * 0.6 };
        L('pincel ' + t);
        Object.assign(E('BR')[t], v);
        Object.assign(E('OPT'), {
          shFill: R() < 0.6,
          shStroke: R() < 0.6,
          shW: ri(1, 30),
          aa: R() < 0.7,
          cont: R() < 0.6,
          tol: ri(0, 90),
          all: R() < 0.4,
          vxB: pk(['forma', 'pincel']),
        });
        E('S').sym = R() < 0.15;
        E('renderOpts()');
      },
      async seleccion() {
        const x = ri(-5, W - 5),
          y = ri(-5, H - 5),
          w = ri(4, W),
          h = ri(4, H),
          m = pk(['new', 'new', 'add', 'sub', 'int']);
        L('selección ' + m);
        E(
          `ready()&&(()=>{const c=shapeTmp(),X=cx(c);X.fillStyle='#fff';X.fillRect(${x},${y},${w},${h});combineSel(c,'${m}',${R() < 0.2 ? 3 : 0},'Selección')})()`,
        );
      },
      async editar() {
        const f = pk([
          'copySel(false)',
          'copySel(true)',
          'cutSel()',
          'pasteAny()',
          'clearSel()',
          "fillWith('#30a0e0','source-over',.8,'Rellenar')",
          'contentFill()',
          'undo()',
          'undo()',
          'redo()',
          'undo()',
          'cropToSel()',
          'settle()',
        ]);
        if (/paste/.test(f) && E('S.doc.layers.length') > 9) return;
        L(f);
        E(f);
        if (/content/.test(f) && R() < 0.8) await libre();
      },
      async texto() {
        if (E('S.doc.layers.length') > 9) return;
        L('texto');
        E("setTool('texto')");
        const p = pt();
        __tap(p[0], p[1]);
        if (!q('#txEd').hidden) {
          const T = q('#txEd');
          T.value = pk(['Hola', 'Dos\nlíneas', '', 'Ñandú 7']);
          T.dispatchEvent(new Event('input', { bubbles: true }));
          if (R() < 0.4) E('textCommit()');
        }
      },
      async forma() {
        if (E('S.doc.layers.length') > 9) return;
        const t = pk(['frect', 'fell', 'flinea', 'fpoli']);
        L('forma ' + t);
        E("setTool('" + t + "')");
        __stroke([pt(), pt(), pt()]);
        if (R() < 0.5) {
          const v = E('S.vs');
          if (v) {
            const p = pt(),
              g = pt();
            __stroke([g, p]);
          }
        }
        if (R() < 0.5) __key('Enter');
      },
      async vertices() {
        if (E('S.doc.layers.length') > 9) return;
        L('vértices');
        E("setTool('fvert')");
        for (let i = ri(1, 5); i-- > 0;) {
          const p = pt();
          __tap(p[0], p[1]);
        }
        if (R() < 0.7) __key(pk(['Enter', 'Escape', 'Backspace']));
      },
      async vista() {
        const f = pk([
          'setZoom(S.v.s*1.3)',
          'setZoom(S.v.s/1.3)',
          'fit()',
          'resetRot()',
          'flipView()',
          'setZoom(1)',
          '(S.v.r+=.4,S.dirty=true)',
          '(S.v.x+=33,S.v.y-=21,S.fitted=false,S.dirty=true)',
        ]);
        L('vista ' + f);
        E(f);
      },
      async transformar() {
        L('transformar');
        E("setTool('transf')");
        if (!E('!!S.tf')) return;
        const t = E('S.tf');
        __stroke([[t.cx, t.cy], pt()]);
        if (R() < 0.5) {
          const d = E('S.tf');
          if (d) {
            d.r += R() - 0.5;
            d.sx *= 0.6 + R();
            d.sy *= 0.6 + R();
            E('S.dirty=true');
          }
        }
        const r = R();
        if (r < 0.4) __key('Enter');
        else if (r < 0.55) __key('Escape');
      },
      async guardar() {
        L('guardar');
        const p = E('flush()');
        if (R() < 0.4) await p;
      },
      async pasarAlFondo() {
        L('al fondo');
        window.trazoFlush();
      },
      async tresD() {
        if (E('S.doc.layers.length') > 9) return;
        L('3D');
        E('d3New()');
        if (!E('!!S.d3')) return;
        const c = q('#v3').getBoundingClientRect(),
          P = (t, x, y) => __ev(t, c.left + x, c.top + y, { pressure: t === 'pointerup' ? 0 : 0.6, buttons: t === 'pointerup' ? 0 : 1 }, '#v3');
        for (let k = ri(0, 2); k-- > 0;) {
          const x = ri(200, 600),
            y = ri(150, 450);
          P('pointerdown', x, y);
          for (let i = 1; i < 7; i++) {
            P('pointermove', x + i * 20, y + i * ri(-9, 9));
            await __sleep(12);
          }
          P('pointerup', x + 120, y);
        }
        if (R() < 0.3) E('d3Undo()');
        E('d3Close(' + (R() < 0.8) + ')');
      },
      async espera() {
        const n = ri(0, 60);
        L('espera ' + n);
        if (n < 20) await __raf(1);
        else await __sleep(n);
      },
    };
    const peso = {
      herramienta: 5,
      trazo: 12,
      perdido: 1,
      toque: 4,
      gesto: 3,
      tecla: 6,
      menu: 9,
      dialogo: 4,
      ajuste: 3,
      capa: 9,
      panel: 3,
      color: 2,
      opciones: 3,
      seleccion: 5,
      editar: 9,
      texto: 2,
      forma: 3,
      vertices: 2,
      vista: 2,
      transformar: 3,
      guardar: 1,
      pasarAlFondo: 0.5,
      tresD: o.d3 ? 1 : 0,
      espera: 4,
    };
    const bolsa = Object.entries(peso).flatMap(([k, n]) => Array(Math.round(n * 2)).fill(k));
    const libre = async (ms = 9000) => {
      const t = performance.now();
      while (q('#dlg').hidden && E('!!(S.pw||S.modal)')) {
        if (performance.now() - t > ms) throw new Error('quedó ocupado: ' + JSON.stringify(__libre()));
        await __sleep(8);
      }
    };
    const cierra = async () => {
      for (let i = 0; i < 8; i++) {
        await libre();
        if (q('#dlg').hidden) break;
        const b = q('#dlg .acts button:not(.pri)') || q('#dlg .acts button');
        if (b) b.click();
        await __raf(1);
      }
      await libre();
      E('inputReset()');
      E('settle()');
      await __raf(1);
      await libre();
    };
    const sin = (s, ...k) => {
      const c = JSON.parse(JSON.stringify(s));
      for (const x of k) delete c[x];
      return c;
    };
    /* lo que no es un paso de deshacer: la capa elegida, ver u ocultar, el nombre, la máscara activa y el fondo */
    const nuc = s => {
      const c = sin(s, 'cur', 'qm', 'u', 'r', 'comp', 'comp0', 'on', 'paper', 'name');
      for (const l of c.L) {
        delete l.v;
        delete l.em;
        delete l.n;
        if (l.m) l.m = l.m.replace(/^(true|false):/, '');
      }
      return c;
    };
    const difiere = (a, b, m) => {
      const x = JSON.stringify(a),
        y = JSON.stringify(b);
      if (x === y) return;
      const d = [];
      for (const k of Object.keys(a))
        if (k !== 'L' && JSON.stringify(a[k]) !== JSON.stringify(b[k])) d.push(k + ': ' + JSON.stringify(a[k]) + ' → ' + JSON.stringify(b[k]));
      if (a.L && b.L) {
        if (a.L.length !== b.L.length) d.push('capas ' + a.L.length + ' → ' + b.L.length + ' (' + a.L.map(l => l.n) + ' → ' + b.L.map(l => l.n) + ')');
        else
          a.L.forEach((l, i) => {
            for (const k of Object.keys({ ...l, ...b.L[i] })) if (l[k] !== b.L[i][k]) d.push('capa ' + i + '.' + k + ': ' + l[k] + ' → ' + b.L[i][k]);
          });
      }
      throw new Error(m + ': ' + d.slice(0, 6).join('; '));
    };
    try {
      for (let i = 0; i < pasos; i++) {
        const a = pk(bolsa);
        await A[a]();
        if (R() < 0.35) await __raf(1);
        if (q('#dlg').hidden === false && /perdería|guardar este dibujo|Falta una parte/.test(q('#dlg').textContent))
          throw new Error('diálogo inesperado: ' + q('#dlg').textContent.slice(0, 120));
      }
      L('— fin');
      await cierra();
      const li = __libre();
      for (const k of Object.keys(li)) if (li[k]) throw new Error('quedó a medias: ' + k);
      const F = __estado(),
        n = F.u;
      if (E('S.doc.layers').some(l => l.c.width !== F.w || l.c.height !== F.h || (l.mask && (l.mask.c.width !== F.w || l.mask.c.height !== F.h))))
        throw new Error('capas de otro tamaño');
      /* la pantalla con lo guardado de cuadros anteriores = la pantalla dibujada de nuevo */
      if (!F.sel) {
        const V = q('#view');
        /* sin el aro del cursor ni el del tamaño, que se va solo a los 0,9 s */
        E('S.hover=null;S.pv=0;S.dirty=true');
        await __raf(2);
        const a = __hash(V);
        E("VK.k=VA.k=VH.k='';VK.c=VA.c=VH.c=null;S.dirty=true");
        await __raf(2);
        if (__hash(V) !== a) throw new Error('la pantalla mostraba algo viejo');
      }
      if (n < 78) {
        for (let i = 0; i < n; i++) {
          if (!E('U.s.length')) throw new Error('faltan pasos');
          E('undo()');
        }
        await libre();
        difiere(nuc(E0), nuc(__estado()), 'al deshacer todo');
        for (let i = 0; i < n; i++) E('redo()');
        await libre();
        difiere(nuc(F), nuc(__estado()), 'al rehacer todo');
        if (E('U.r.length') !== F.r || E('U.s.length') !== n) throw new Error('la historia quedó en otro punto');
      }
      const G = __estado(),
        id = E('S.doc.id'),
        lim = s => {
          const c = sin(s, 'sel', 'qm', 'u', 'r');
          for (const l of c.L) delete l.em;
          return c;
        };
      E('meta()');
      await E('flush()');
      if (E('dirtyDoc(S.doc)')) throw new Error('quedó sin guardar');
      const blob = await E('projectBlob(S.doc)');
      await E('newSized(30,30)');
      await E('openDrawing')(id);
      if (E('S.doc.id') !== id) throw new Error('no se reabrió');
      difiere(lim(G), lim(__estado()), 'al guardar y reabrir');
      await E('openProject')(new File([blob], 'a.trazo'));
      if (E('S.doc.id') === id) throw new Error('no se abrió el .trazo');
      difiere(lim(G), lim(__estado()), 'al pasar por .trazo');
      return { ok: true, n, log };
    } catch (e) {
      return { ok: false, err: String(e.stack || e).slice(0, 700), log };
    }
  };
})();
