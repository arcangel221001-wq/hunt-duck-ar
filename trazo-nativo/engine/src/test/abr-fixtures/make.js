'use strict';
/*
 * Archivos .abr de prueba para AbrTest (motor de Trazo) y lo que lee de ellos un lector independiente (ag-psd, licencia
 * MIT), para que la prueba compare con algo que no escribimos nosotros. Cubre las versiones 1, 2, 6.1, 6.2 y 10.2; puntas
 * crudas y RLE de 8 y 16 bits; puntas calculadas, de cerdas y que se gastan; dinámicas de forma, dispersión, textura,
 * transferencia y opciones de herramienta; patrones gris (8 y 16 bits), RGB e indexado; carpetas (phry); una sección que
 * no se conoce; un archivo sin ajustes y uno cortado.
 *
 * Uso (desde cualquier carpeta):
 *   npm install --no-save ag-psd@34.2.8
 *   node make.js <ruta a node_modules/ag-psd> <carpeta de salida: src/test/resources/abr>
 */
const fs = require('fs');
const path = require('path');
const { readAbr } = require(path.resolve(process.argv[2]));
const out = path.resolve(process.argv[3]);
fs.mkdirSync(out, { recursive: true });

// ---------- escritura big-endian ----------

class W {
	constructor() { this.buf = Buffer.alloc(1 << 16); this.n = 0; }
	grow(k) { if (this.n + k > this.buf.length) { const b = Buffer.alloc(Math.max(this.buf.length * 2, this.n + k)); this.buf.copy(b, 0, 0, this.n); this.buf = b; } }
	u8(v) { this.grow(1); this.buf.writeUInt8(v & 255, this.n); this.n += 1; }
	u16(v) { this.grow(2); this.buf.writeUInt16BE(v & 0xffff, this.n); this.n += 2; }
	i16(v) { this.grow(2); this.buf.writeInt16BE(v, this.n); this.n += 2; }
	u32(v) { this.grow(4); this.buf.writeUInt32BE(v >>> 0, this.n); this.n += 4; }
	i32(v) { this.grow(4); this.buf.writeInt32BE(v, this.n); this.n += 4; }
	f64(v) { this.grow(8); this.buf.writeDoubleBE(v, this.n); this.n += 8; }
	bytes(a) { this.grow(a.length); Buffer.from(a).copy(this.buf, this.n); this.n += a.length; }
	zeros(k) { this.grow(k); this.buf.fill(0, this.n, this.n + k); this.n += k; }
	sig(s) { if (s.length !== 4) throw new Error(s); this.ascii(s); }
	ascii(s) { for (const c of s) this.u8(c.charCodeAt(0)); }
	pascal(s) { this.u8(s.length); this.ascii(s); }
	utf16(s) { this.u32(s.length + 1); for (let i = 0; i < s.length; i++) this.u16(s.charCodeAt(i)); this.u16(0); }
	key(s) { if (s.length === 4) { this.u32(0); this.sig(s); } else { this.u32(s.length); this.ascii(s); } }
	pad4() { while (this.n % 4) this.u8(0); }
	/** Un bloque con su largo adelante (el largo no cuenta el relleno que va después). */
	block(fn, pad = true) { const at = this.n; this.u32(0); const start = this.n; fn(); this.buf.writeUInt32BE(this.n - start, at); if (pad) this.pad4(); }
	done() { return Buffer.from(this.buf.subarray(0, this.n)); }
}

/** PackBits: corridas de 3 o más iguales, y literales. */
function packbits(row) {
	const o = [];
	let i = 0;
	while (i < row.length) {
		let j = i + 1;
		while (j < row.length && j - i < 128 && row[j] === row[i]) j++;
		if (j - i >= 3) { o.push(257 - (j - i)); o.push(row[i]); i = j; continue; }
		let k = i;
		while (k < row.length && k - i < 128) {
			if (k + 2 < row.length && row[k] === row[k + 1] && row[k] === row[k + 2]) break;
			k++;
		}
		o.push(k - i - 1);
		for (let t = i; t < k; t++) o.push(row[t]);
		i = k;
	}
	return o;
}

function rowsOf(w, h, depth, data) {
	const rows = [];
	for (let y = 0; y < h; y++) {
		const r = [];
		for (let x = 0; x < w; x++) {
			const v = data[y * w + x];
			if (depth === 8) r.push(v); else { r.push((v >> 8) & 255); r.push(v & 255); }
		}
		rows.push(r);
	}
	return rows;
}

function pixels(w, rows, rle) {
	if (!rle) { for (const r of rows) w.bytes(r); return; }
	const packed = rows.map(packbits);
	for (const p of packed) w.u16(p.length);
	for (const p of packed) w.bytes(p);
}

/** Límites, bits, compresión y datos de una punta. */
function bitmap(w, s) {
	const top = s.top || 0, left = s.left || 0;
	w.i32(top); w.i32(left); w.i32(top + s.h); w.i32(left + s.w);
	w.i16(s.depth); w.u8(s.rle ? 1 : 0);
	pixels(w, rowsOf(s.w, s.h, s.depth, s.data), s.rle);
}

function img(w, h, depth, rle, f, extra = {}) {
	const data = depth === 8 ? new Uint8Array(w * h) : new Uint16Array(w * h);
	for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) data[y * w + x] = f(x, y);
	return Object.assign({ w, h, depth, rle, data }, extra);
}

// ---------- descriptores ----------

const U = (u, v) => ({ t: 'UntF', u, v }), P = v => U('#Prc', v), A = v => U('#Ang', v), PX = v => U('#Pxl', v);
const B = v => ({ t: 'bool', v }), L = v => ({ t: 'long', v }), D = v => ({ t: 'doub', v }), T = v => ({ t: 'TEXT', v });
const E = (type, v) => ({ t: 'enum', type, v }), O = (cls, items) => ({ t: 'Objc', cls, items }), LS = v => ({ t: 'VlLs', v });

function value(w, x) {
	w.sig(x.t);
	switch (x.t) {
		case 'UntF': w.sig(x.u); w.f64(x.v); break;
		case 'bool': w.u8(x.v ? 1 : 0); break;
		case 'long': w.i32(x.v); break;
		case 'doub': w.f64(x.v); break;
		case 'TEXT': w.utf16(x.v); break;
		case 'enum': w.key(x.type); w.key(x.v); break;
		case 'Objc': descriptor(w, x.cls, x.items); break;
		case 'VlLs': w.u32(x.v.length); for (const i of x.v) value(w, i); break;
		case 'tdta': w.u32(x.v.length); w.bytes(x.v); break;
		case 'type': w.utf16(''); w.key(x.cls); break;
		case 'obj ':
			w.u32(x.v.length);
			for (const r of x.v) {
				w.sig(r.t);
				if (r.t === 'prop') { w.utf16(''); w.key(r.cls); w.key(r.key); }
				else if (r.t === 'Enmr') { w.utf16(''); w.key(r.cls); w.key(r.type); w.key(r.v); }
				else w.i32(r.v);
			}
			break;
		default: throw new Error(x.t);
	}
}

function descriptor(w, cls, items) {
	w.utf16('');
	w.key(cls);
	w.u32(items.length);
	for (const [k, v] of items) { w.key(k); value(w, v); }
}

const dyn = (control, jitter, min = 0, steps = 25) => O('brVr', [['bVTy', L(control)], ['fStp', L(steps)], ['jitter', P(jitter)], ['Mnm ', P(min)]]);

/** Un pincel con todas las claves que escribe Photoshop (las de [o] cambian las de siempre). */
function preset(o) {
	const s = o.shape, sc = o.scatter, tx = o.texture, tr = o.transfer;
	return O('brushPreset', [
		['Nm  ', T(o.name)],
		['Brsh', o.tip],
		['useTipDynamics', B(!!s)],
		['flipX', B(s ? !!s.flipX : false)], ['flipY', B(s ? !!s.flipY : false)],
		['brushProjection', B(false)],
		['minimumDiameter', P(s && s.min || 0)], ['minimumRoundness', P(25)], ['tiltScale', P(200)],
		['szVr', s && s.size || dyn(0, 0)], ['angleDynamics', s && s.angle || dyn(0, 0)], ['roundnessDynamics', s && s.roundness || dyn(0, 0)],
		['useScatter', B(!!sc)], ['Spcn', P(sc ? sc.amount : 0)], ['Cnt ', D(sc ? sc.count : 1)], ['bothAxes', B(sc ? !!sc.both : false)],
		['countDynamics', dyn(0, sc ? sc.countJitter || 0 : 0)], ['scatterDynamics', dyn(sc ? sc.control || 0 : 0, sc ? sc.amount : 0)],
		['dualBrush', o.dual || O('dualBrush', [['useDualBrush', B(false)]])],
		['brushGroup', O('brushGroup', [['useBrushGroup', B(false)]])],
		['useTexture', B(!!tx)], ['TxtC', B(tx ? !!tx.eachTip : false)], ['interpretation', B(false)],
		['textureBlendMode', E('BlnM', tx ? tx.mode : 'Mltp')], ['textureDepth', P(tx ? tx.depth : 100)], ['minimumDepth', P(0)],
		['textureDepthDynamics', dyn(0, 0)],
		...(tx ? [['Txtr', O('Ptrn', [['Nm  ', T(tx.name)], ['Idnt', T(tx.id)]])]] : []),
		['textureScale', P(tx ? tx.scale : 100)], ['InvT', B(tx ? !!tx.invert : false)], ['protectTexture', B(false)],
		['textureBrightness', L(tx ? tx.brightness || 0 : 0)], ['textureContrast', L(tx ? tx.contrast || 0 : 0)],
		['usePaintDynamics', B(!!tr)],
		['prVr', tr && tr.flow || dyn(0, 0)], ['opVr', tr && tr.opacity || dyn(0, 0)], ['wtVr', dyn(0, 0)], ['mxVr', dyn(0, 0)],
		['useColorDynamics', B(!!o.color)], ['clVr', dyn(0, 0)], ['H   ', P(o.color ? 12 : 0)], ['Strt', P(0)], ['Brgh', P(0)],
		['purity', P(0)], ['colorDynamicsPerTip', B(true)],
		['Wtdg', B(!!o.wet)], ['Nose', B(!!o.noise)], ['Rpt ', B(!!o.buildUp)], ['useBrushSize', B(true)], ['useBrushPose', B(false)],
		...(o.tool ? [['toolOptions', o.tool]] : []),
	]);
}

const sampled = (id, o) => O('sampledBrush', [
	['Dmtr', PX(o.size)], ['Angl', A(o.angle || 0)], ['Rndn', P(o.round === undefined ? 100 : o.round)], ['Nm  ', T(o.name || '')],
	['Spcn', P(o.spacing)], ['Intr', B(o.spacingOn !== false)], ['flipX', B(!!o.flipX)], ['flipY', B(!!o.flipY)], ['sampledData', T(id)],
]);
const computed = o => O('computedBrush', [
	['Dmtr', PX(o.size)], ['Hrdn', P(o.hardness)], ['Angl', A(o.angle || 0)], ['Rndn', P(o.round === undefined ? 100 : o.round)],
	['Spcn', P(o.spacing)], ['Intr', B(true)], ['flipX', B(false)], ['flipY', B(false)],
]);

// ---------- secciones ----------

function section(w, key, fn) { w.sig('8BIM'); w.sig(key); w.block(fn, true); }

function samp(w, minor, list) {
	section(w, 'samp', () => {
		for (const s of list) {
			w.block(() => {
				w.pascal(s.id);
				w.zeros(minor === 1 ? 10 : 264);
				bitmap(w, s);
			}, true);
		}
	});
}

function desc(w, presets) {
	section(w, 'desc', () => { w.u32(16); descriptor(w, 'null', [['Brsh', LS(presets)]]); });
}

function patt(w, list) {
	section(w, 'patt', () => {
		for (const p of list) {
			w.block(() => {
				w.u32(1); w.u32(p.mode); w.i16(p.h); w.i16(p.w);
				w.utf16(p.name); w.pascal(p.id);
				if (p.mode === 2) { w.bytes(p.palette); if (p.extra4) w.u32(0); }
				w.u32(3);
				w.block(() => {
					w.u32(0); w.u32(0); w.u32(p.h); w.u32(p.w);
					w.u32(p.channels.length);
					for (const c of p.channels) {
						w.u32(1);
						w.block(() => {
							w.u32(c.depth); w.u32(0); w.u32(0); w.u32(p.h); w.u32(p.w); w.u16(c.depth); w.u8(c.rle ? 1 : 0);
							pixels(w, rowsOf(p.w, p.h, c.depth, c.data), c.rle);
						}, false);
					}
					w.u32(0); w.u32(0); // máscaras: sin datos
				}, false);
			}, true);
		}
	});
}

function phry(w, items) {
	section(w, 'phry', () => { w.u32(16); descriptor(w, 'null', [['hierarchy', LS(items)]]); });
}

// ---------- imágenes ----------

// «L»: se nota si se voltea
const sA = img(40, 24, 8, true, (x, y) => (x < 8 || y >= 18) ? 255 : ((x + y) % 7 === 0 ? 128 : 0), { id: '$a1b2c3d4-0000-4000-8000-00000000000a' });
// triángulo hacia arriba, 16 bits (Photoshop usa 0..32768)
const sB = img(30, 50, 16, false, (x, y) => Math.abs(x - 15) <= y * 15 / 50 ? 32768 : (y > 45 ? 16384 : 0), { id: '$a1b2c3d4-0000-4000-8000-00000000000b', top: 5, left: 7 });
// mancha grande (más de 300 px: punta de 512)
const sC = img(320, 180, 8, true, (x, y) => { const dx = (x - 120) / 110, dy = (y - 90) / 80; return (dx * dx + dy * dy < 1 && ((x * 7 + y * 13) % 11) > 2) ? 230 : 0; },
	{ id: '$a1b2c3d4-0000-4000-8000-00000000000c' });
// 16 bits con valores por encima de 32768 (rango entero) y RLE
const sD = img(20, 12, 16, true, (x, y) => (x * 1700 + y * 900 + (x === y ? 30000 : 0)) % 60000, { id: '$a1b2c3d4-0000-4000-8000-00000000000d' });
const sE = img(5, 3, 8, false, (x, y) => (x + y) * 40, { top: 2, left: 3 });
const sF = img(12, 9, 8, true, (x, y) => (x > 2 && x < 9 && y > 1 && y < 7) ? 255 : 10);

const pat1 = { id: '$p1000000-0000-4000-8000-000000000001', name: 'Papel rugoso', mode: 1, w: 64, h: 48,
	channels: [{ depth: 8, rle: true, data: img(64, 48, 8, true, (x, y) => (x % 8 < 4 ? 200 : 60) + (y % 6)).data }] };
const pat2 = { id: '$p1000000-0000-4000-8000-000000000002', name: 'Cuadros', mode: 3, w: 32, h: 32,
	channels: [0, 1, 2].map(c => ({ depth: 8, rle: false, data: img(32, 32, 8, false, (x, y) => ((x >> 3) + (y >> 3)) % 2 ? 40 * (c + 1) : 250 - c * 30).data })) };
const pal = []; for (let i = 0; i < 256; i++) pal.push(i, 255 - i, (i * 7) & 255);
const pat3 = { id: '$p1000000-0000-4000-8000-000000000003', name: 'Paleta', mode: 2, w: 16, h: 16, palette: pal, extra4: true,
	channels: [{ depth: 8, rle: true, data: img(16, 16, 8, true, (x, y) => (x * 16 + y) & 255).data }] };
const pat4 = { id: '$p1000000-0000-4000-8000-000000000004', name: 'Gris 16', mode: 1, w: 8, h: 8,
	channels: [{ depth: 16, rle: false, data: img(8, 8, 16, false, (x, y) => x * 8000 + y * 300).data }] };

// ---------- archivos ----------

const files = {};

{ // versión 1: calculado, muestreado y uno de tipo desconocido
	const w = new W();
	w.u16(1); w.u16(3);
	w.u16(1); w.block(() => { w.zeros(4); w.u16(25); w.u16(19); w.u16(60); w.i16(30); w.u16(80); }, false);
	w.u16(2); w.block(() => { w.zeros(4); w.u16(30); w.u8(1); w.zeros(8); bitmap(w, sE); }, false);
	w.u16(9); w.block(() => { w.zeros(12); }, false);
	files['v1.abr'] = w.done();
}
{ // versión 2: con nombres (UTF-16), RLE de 8 bits y 16 bits sin espaciado
	const w = new W();
	w.u16(2); w.u16(2);
	w.u16(2); w.block(() => { w.zeros(4); w.u16(40); w.utf16('Ñandú ✓ 1'); w.u8(1); w.zeros(8); bitmap(w, sF); }, false);
	w.u16(2); w.block(() => { w.zeros(4); w.u16(0); w.utf16('Gris 16'); w.u8(1); w.zeros(8); bitmap(w, sD); }, false);
	files['v2.abr'] = w.done();
}
{ // 6.1: puntas, ajustes completos y patrones
	const w = new W();
	w.u16(6); w.u16(1);
	samp(w, 1, [sA, sB]);
	desc(w, [
		preset({
			name: 'Tinta seca ñ', tip: sampled(sA.id, { size: 45, angle: 30, round: 80, spacing: 15, flipX: true, name: 'Punta 1' }),
			shape: { size: dyn(2, 10), min: 20, angle: dyn(6, 25) },
			scatter: { amount: 120, count: 3, countJitter: 50 },
			transfer: { flow: dyn(2, 0), opacity: dyn(0, 30) },
			texture: { id: pat1.id, name: pat1.name, depth: 70, mode: 'Sbtr', scale: 50, invert: true, brightness: 10, contrast: 20 },
		}),
		preset({
			name: 'Redonda dura', tip: computed({ size: 30, hardness: 100, angle: -45, round: 50, spacing: 25 }),
			tool: O('_', [['brushPreset', B(true)], ['flow', L(40)], ['Smoo', L(0)], ['Md  ', E('BlnM', 'Nrml')], ['Opct', L(80)],
				['smoothing', B(true)], ['smoothingValue', L(35)], ['usePressureOverridesSize', B(false)], ['usePressureOverridesOpacity', B(true)], ['useLegacy', B(false)]]),
		}),
		preset({
			name: 'Triángulo', tip: sampled(sB.id, { size: 600, spacing: 80, spacingOn: false, flipY: true }),
			shape: { size: dyn(1, 0, 0, 40) }, wet: true, noise: true,
			texture: { id: pat2.id, name: pat2.name, depth: 40, mode: 'Mltp', scale: 200 },
		}),
	]);
	patt(w, [pat1, pat2]);
	files['v6-1.abr'] = w.done();
}
{ // 6.2: puntas grandes, cerdas, una que se gasta, pincel doble, color dinámico, carpetas y una punta que falta
	const w = new W();
	w.u16(6); w.u16(2);
	const sA2 = Object.assign({}, sA, { id: '$a1b2c3d4-0000-4000-8000-0000000000a2' });
	samp(w, 2, [sC, sA2]);
	desc(w, [
		preset({
			name: 'Mancha', tip: sampled(sC.id, { size: 320, spacing: 25 }),
			shape: { size: dyn(3, 0), min: 30, roundness: dyn(0, 40) }, color: true,
			dual: O('dualBrush', [['useDualBrush', B(true)], ['Flip', B(false)], ['Brsh', computed({ size: 10, hardness: 50, spacing: 30 })],
				['BlnM', E('BlnM', 'Mltp')], ['useScatter', B(false)], ['Spcn', P(30)], ['Cnt ', D(1)], ['bothAxes', B(false)],
				['countDynamics', dyn(0, 0)], ['scatterDynamics', dyn(0, 0)]]),
		}),
		preset({
			name: 'Cerdas', tip: O('dBrush', [['Shp ', L(2)], ['Angl', A(0)], ['Dmtr', PX(25)], ['Dnst', P(50)], ['Lngt', P(60)],
				['clumping', P(10)], ['thickness', P(5)], ['stiffness', P(70)], ['physics', B(false)], ['Spcn', P(2)], ['Intr', B(true)],
				['flipX', B(false)], ['flipY', B(false)]]),
		}),
		preset({
			name: 'Gastada', tip: O('dTips', [['Angl', A(10)], ['Dmtr', PX(18)], ['dtipsType', L(3)], ['Shp ', L(0)], ['dtipsLengthRatio', P(100)],
				['dtipsHardness', P(60)], ['dtipsGridSize', L(0)], ['physics', B(false)], ['dtipsAirbrushCutoffAngle', L(0)],
				['dtipsAirbrushGranularity', P(0)], ['dtipsAirbrushStreakiness', P(0)], ['dtipsAirbrushSplatSize', P(0)],
				['dtipsAirbrushSplatCount', L(0)], ['Spcn', P(10)], ['Intr', B(true)], ['flipX', B(false)], ['flipY', B(false)]]),
		}),
		preset({ name: 'Sin punta', tip: sampled('$no-existe', { size: 20, spacing: 25 }) }),
		preset({ name: 'L de nuevo', tip: sampled(sA2.id, { size: 24, spacing: 20 }), shape: { size: dyn(2, 0), min: 0 } }),
	]);
	phry(w, [
		O('Grup', [['Nm  ', T('Tintas')], ['zuid', T('g1')]]), O('preset', []), O('preset', []), O('groupEnd', []),
		O('Grup', [['Nm  ', T('Texturas')], ['zuid', T('g2')]]),
		O('Grup', [['Nm  ', T('Viejas')], ['zuid', T('g3')]]), O('preset', []), O('groupEnd', []),
		O('preset', []), O('groupEnd', []), O('preset', []),
	]);
	patt(w, [pat3, pat4]);
	files['v6-2.abr'] = w.done();
}
{ // 10.2: dedo y mezclador, una referencia y datos crudos en las opciones, un pincel con pocas claves y una sección desconocida
	const w = new W();
	w.u16(10); w.u16(2);
	samp(w, 2, [sD]);
	desc(w, [
		preset({
			name: 'Difumino', tip: sampled(sD.id, { size: 33, spacing: 12 }),
			tool: O('SmTl', [['brushPreset', B(true)], ['Md  ', E('BlnM', 'Nrml')], ['Prs ', L(50)], ['SmdF', B(false)], ['SmdS', B(false)], ['useLegacy', B(false)]]),
		}),
		preset({
			name: 'Mezclador', tip: computed({ size: 60, hardness: 0, spacing: 10 }),
			tool: O('MixB', [['brushPreset', B(true)], ['flow', L(100)], ['wetness', L(50)], ['Md  ', E('BlnM', 'Nrml')], ['Opct', L(100)],
				['ref', { t: 'obj ', v: [{ t: 'prop', cls: 'Lyr ', key: 'Bckg' }, { t: 'Enmr', cls: 'Lyr ', type: 'Ordn', v: 'Trgt' }, { t: 'Idnt', v: 7 }] }],
				['blob', { t: 'tdta', v: [1, 2, 3, 4, 5] }], ['cls', { t: 'type', cls: 'Brsh' }], ['useLegacy', B(false)]]),
		}),
		O('brushPreset', [['Nm  ', T('Pocas claves')], ['Brsh', O('computedBrush', [['Dmtr', PX(12)]])]]),
	]);
	section(w, 'lPdc', () => { w.bytes([9, 9, 9, 9, 9, 9, 9]); });
	files['v10.abr'] = w.done();
}
{ // 6.2 sin ajustes: cada punta es un pincel
	const w = new W();
	w.u16(6); w.u16(2);
	samp(w, 2, [sA, sF.id ? sF : Object.assign({}, sF, { id: '$f' })]);
	files['sin-ajustes.abr'] = w.done();
}
// cortado: la mitad del 6.1
files['cortado.abr'] = Buffer.from(files['v6-1.abr'].subarray(0, Math.floor(files['v6-1.abr'].length * .55)));

// ---------- lo que lee ag-psd ----------

const lumOf = d => { const o = Buffer.alloc(d.length / 4); for (let i = 0; i < o.length; i++) o[i] = Math.round(.299 * d[i * 4] + .587 * d[i * 4 + 1] + .114 * d[i * 4 + 2]); return o; };
for (const [name, buf] of Object.entries(files)) {
	fs.writeFileSync(path.join(out, name), buf);
	let res;
	try {
		const abr = readAbr(buf, { logMissingFeatures: false });
		res = {
			brushes: abr.brushes,
			samples: abr.samples.map(s => ({ id: s.id, w: s.bounds.w, h: s.bounds.h, alpha: Buffer.from(s.alpha).toString('base64') })),
			patterns: abr.patterns.map(p => ({ id: p.id, name: p.name, w: p.bounds.w, h: p.bounds.h, lum: lumOf(p.data).toString('base64') })),
		};
	} catch (e) {
		res = { error: String(e.message || e) };
	}
	fs.writeFileSync(path.join(out, name.replace(/\.abr$/, '.json')), JSON.stringify(res, null, 1));
	console.log(name, buf.length, 'bytes', res.error ? 'error: ' + res.error : `${res.brushes.length} pinceles, ${res.samples.length} puntas, ${res.patterns.length} patrones`);
}
