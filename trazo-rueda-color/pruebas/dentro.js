/* utilidades que corren dentro de la página de prueba */
(() => {
  const R0 = Math.random;
  let z = 0x2545f491;
  window.__seed = n => {
    z = n >>> 0 || 1;
  };
  Math.random = () => {
    z ^= z << 13;
    z >>>= 0;
    z ^= z >>> 17;
    z ^= z << 5;
    z >>>= 0;
    return z / 4294967296;
  };
  window.__sleep = ms => new Promise(r => setTimeout(r, ms));
  window.__raf = (n = 2) =>
    new Promise(r => {
      const f = () => (--n < 0 ? r() : requestAnimationFrame(f));
      f();
    });
  /* FNV-1a sobre los píxeles de un lienzo */
  window.__hash = c => {
    if (!c) return 'null';
    const w = c.width,
      h = c.height;
    if (!w || !h) return w + 'x' + h;
    const d = c.getContext('2d').getImageData(0, 0, w, h).data,
      u = new Uint32Array(d.buffer);
    let a = 0x811c9dc5,
      n = 0;
    for (let i = 0; i < u.length; i++) {
      const v = u[i];
      if (v) n++;
      a = Math.imul(a ^ (v & 0xffff), 0x01000193);
      a = Math.imul(a ^ (v >>> 16), 0x01000193);
    }
    return w + 'x' + h + ':' + (a >>> 0).toString(16) + ':' + n;
  };
  window.__png = c => c.toDataURL('image/png');
  window.__px = (c, x, y, w = 1, h = 1) => [...c.getContext('2d').getImageData(x, y, w, h).data];
  /* puntero falso sobre el lienzo; pts: [[x, y, presión]...] en píxeles del documento o de pantalla */
  const ev = (t, x, y, o) =>
    new PointerEvent(
      t,
      Object.assign(
        {
          bubbles: true,
          cancelable: true,
          composed: true,
          clientX: x,
          clientY: y,
          pointerId: 7,
          pointerType: 'pen',
          isPrimary: true,
          pressure: 0.5,
          buttons: 1,
          button: t === 'pointermove' ? -1 : 0,
          width: 1,
          height: 1,
        },
        o,
      ),
    );
  window.__ev = (t, x, y, o = {}, sel = '#view') => {
    const el = typeof sel === 'string' ? document.querySelector(sel) : sel;
    return el.dispatchEvent(ev(t, x, y, o));
  };
  window.__scr = (X, Y) => {
    const p = __E(`toScr(${X},${Y})`),
      r = document.querySelector('#view').getBoundingClientRect();
    return [p[0] + r.left, p[1] + r.top];
  };
  window.__stroke = (pts, o = {}) => {
    const q = pts.map(p => [...__scr(p[0], p[1]), p[2] == null ? 0.5 : p[2]]);
    __ev('pointerdown', q[0][0], q[0][1], { pressure: q[0][2], ...o });
    for (let i = 1; i < q.length; i++) __ev('pointermove', q[i][0], q[i][1], { pressure: q[i][2], ...o });
    const u = q[q.length - 1];
    __ev(o.fin || 'pointerup', u[0], u[1], { pressure: 0, buttons: 0, ...o });
  };
  window.__tap = (X, Y, o = {}) => __stroke([[X, Y]], o);
  window.__key = (key, o = {}) => {
    const t = o.target || document.activeElement || document.body,
      c = { key, bubbles: true, cancelable: true, ...o };
    delete c.target;
    const r = t.dispatchEvent(new KeyboardEvent('keydown', c));
    t.dispatchEvent(new KeyboardEvent('keyup', c));
    return r;
  };
  /* comando de menú por su ruta «Menú › Opción» */
  // las escenas nombran las opciones como la 2.7; las que cambiaron de nombre se buscan por el de ahora
  window.__menu = p => __E(`radMenu(typeof RADN!=='undefined'&&RADN[${JSON.stringify(p)}]||${JSON.stringify(p)})`);
  /* estado del dibujo: propiedades y huella de los píxeles de cada capa */
  window.__estado = () =>
    __E(`(()=>{const d=S.doc;return{w:d.w,h:d.h,name:d.name,dpi:docDpi(d),paper:d.paper,on:d.paperOn,cur:d.cur,sel:S.sel?__hash(S.sel.c):null,qm:S.qm,
    L:d.layers.map(L=>({n:L.name,op:L.op,v:L.vis,b:L.blend,k:L.lock,c:L.clip,em:!!L.em,t:L.text?L.text.s:null,fx:L.fx?JSON.stringify(L.fx):null,d3:L.d3?L.d3.st.length+':'+L.d3.vp.join():null,h:__hash(L.c),m:L.mask?(L.mask.on+':'+__hash(L.mask.c)):null})),
    comp:__hash(compositeCanvas(true)),comp0:__hash(compositeCanvas(false)),u:U.s.length,r:U.r.length}})()`);
  window.__libre = () =>
    __E(
      '({lv:!!S.lv,modal:!!S.modal,pw:!!S.pw,D:!!D,tf:!!S.tf,mv:!!S.mv,te:!!S.te,vs:!!S.vs,vx:!!S.vx,poly:!!S.poly,gr:!!S.gr,sh:!!S.sh,mq:!!S.mq,d3:!!S.d3,dlg:!document.querySelector("#dlg").hidden})',
    );
  /* puente «TrazoAndroid» falso: guarda lo que recibe */
  window.__puente = () => {
    const P = (window.__AND = { log: [], files: {}, done: [], tablet: {} });
    let n = 0;
    window.TrazoAndroid = {
      version: () => '2.11',
      setImmersive: v => {
        P.log.push('imm ' + v);
      },
      setEditor: v => {
        P.log.push('ed ' + v);
      },
      soltar: u => {
        P.log.push('soltar ' + u);
      },
      modo: m => {
        P.log.push('modo ' + m);
      },
      color: c => {
        P.log.push('color ' + c);
      },
      boton: a => {
        P.log.push('boton ' + a);
      },
      /* la versión tablet tiene los dibujos de P.tablet: {id: marcas} */
      volver: (id, k) => {
        const si = !!(P.tablet[id] && P.tablet[id].includes(k));
        P.log.push('volver ' + si);
        return si;
      },
      begin: (fn, ty, mode) => {
        const id = String(++n);
        P.files[id] = { fn, ty, mode, b: [] };
        return id;
      },
      chunk: (id, s) => {
        P.files[id].b.push(s);
        return true;
      },
      end: id => {
        P.done.push(P.files[id]);
        return 'Guardado';
      },
      abort: id => {
        P.log.push('abort ' + id);
      },
    };
  };
})();
