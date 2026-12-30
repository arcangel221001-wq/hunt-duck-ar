package io.github.arcangel221001wq.trazo.engine

/** Shaders de selección, transformar y ajustes. Igual que el resto: color premultiplicado, fila 0 = arriba. */
object FxShaders {
    /** Copia por la selección (u_inv = 1: por fuera de ella). */
    const val COPY_SEL_FS = """#version 300 es
precision highp float;
uniform sampler2D u_tex;
uniform sampler2D u_sel;
uniform int u_hasSel;
uniform int u_inv;
in vec2 v_t;
out vec4 o;
void main(){
  float s = u_hasSel == 1 ? texture(u_sel, v_t).r : 1.0;
  if (u_inv == 1) s = 1.0 - s;
  o = texture(u_tex, v_t) * s;
}"""

    /** Un color por la selección. */
    const val FILL_SEL_FS = """#version 300 es
precision highp float;
uniform vec4 u_col;
uniform sampler2D u_sel;
uniform int u_hasSel;
in vec2 v_t;
out vec4 o;
void main(){
  float s = u_hasSel == 1 ? texture(u_sel, v_t).r : 1.0;
  o = u_col * s;
}"""

    /**
     * Resume una imagen: cada píxel dice si en su bloque de 8 × 8 hay alguno con algo en el canal u_ch (para buscar dónde hay
     * dibujo sin leer la imagen entera, ver Bounds.kt).
     */
    const val ANY_FS = """#version 300 es
precision highp float;
uniform sampler2D u_tex;
uniform vec4 u_ch;
in vec2 v_t;
out vec4 o;
void main(){
  ivec2 size = textureSize(u_tex, 0);
  ivec2 p0 = ivec2(gl_FragCoord.xy) * 8;
  float m = 0.0;
  for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) {
    ivec2 q = p0 + ivec2(x, y);
    if (q.x < size.x && q.y < size.y) m = max(m, dot(texelFetch(u_tex, q, 0), u_ch));
  }
  o = vec4(m > 0.0 ? 1.0 : 0.0);
}"""

    /**
     * Selección nueva a partir de la anterior (sin ella, u_none en todo el lienzo) y una cobertura: 0 reemplazar, 1 añadir,
     * 2 quitar, 3 invertir, 4 cruzar.
     */
    const val SEL_FS = """#version 300 es
precision highp float;
uniform sampler2D u_old;
uniform sampler2D u_cov;
uniform int u_hasOld;
uniform float u_none;
uniform int u_mode;
in vec2 v_t;
out vec4 o;
void main(){
  float m = u_hasOld == 1 ? texture(u_old, v_t).r : u_none;
  float c = texture(u_cov, v_t).r;
  float r;
  if (u_mode == 0) r = c;
  else if (u_mode == 1) r = max(m, c);
  else if (u_mode == 2) r = m * (1.0 - c);
  else if (u_mode == 3) r = 1.0 - m;
  else r = min(m, c);
  o = vec4(r, r, r, 1.0);
}"""

    /**
     * La selección en pantalla: fuera de ella, un velo con rayas diagonales que se mueven; en el borde, una línea de
     * trazos blancos y negros que avanza. Se usa la derivada de la máscara para hallar el borde (cruce de 0,5).
     */
    const val SEL_VIEW_FS = """#version 300 es
precision highp float;
uniform sampler2D u_sel;
uniform float u_time;
uniform vec4 u_tint;
in vec2 v_t;
out vec4 o;
void main(){
  float m = texture(u_sel, v_t).r;
  float g = abs(dFdx(m)) + abs(dFdy(m));
  float e = g > 0.0001 ? clamp(1.0 - abs(m - 0.5) / g, 0.0, 1.0) : 0.0;
  float d = gl_FragCoord.x + gl_FragCoord.y;
  float ants = mod(d + u_time * 24.0, 12.0) < 6.0 ? 1.0 : 0.0;
  float hatch = mod(gl_FragCoord.x - gl_FragCoord.y + u_time * 10.0, 22.0) < 11.0 ? 1.0 : 0.62;
  float outA = (1.0 - smoothstep(0.35, 0.65, m)) * u_tint.a * hatch;
  vec4 veil = vec4(u_tint.rgb * outA, outA);
  vec4 edge = vec4(vec3(ants), 1.0) * e;
  o = edge + veil * (1.0 - e);
}"""

    /** El alfa de una capa como máscara (para «seleccionar» una capa). */
    const val ALPHA_FS = """#version 300 es
precision highp float;
uniform sampler2D u_tex;
in vec2 v_t;
out vec4 o;
void main(){ float a = texture(u_tex, v_t).a; o = vec4(a, a, a, 1.0); }"""

    /** Desenfoque gaussiano en una dirección (se pasa dos veces: horizontal y vertical). */
    const val BLUR_FS = """#version 300 es
precision highp float;
uniform sampler2D u_tex;
uniform vec2 u_dir;
uniform float u_sigma;
uniform int u_n;
in vec2 v_t;
out vec4 o;
void main(){
  vec4 acc = texture(u_tex, v_t);
  float ws = 1.0;
  float k = -0.5 / max(u_sigma * u_sigma, 0.0001);
  for (int i = 1; i <= 40; i++) {
    if (i > u_n) break;
    float fi = float(i);
    float w = exp(k * fi * fi);
    acc += w * (texture(u_tex, v_t + u_dir * fi) + texture(u_tex, v_t - u_dir * fi));
    ws += 2.0 * w;
  }
  o = acc / ws;
}"""

    /** Desenfoque de movimiento: promedio a lo largo de u_dir (el largo completo, en coordenadas de textura). */
    const val MOTION_FS = """#version 300 es
precision highp float;
uniform sampler2D u_tex;
uniform vec2 u_dir;
in vec2 v_t;
out vec4 o;
void main(){
  vec4 acc = vec4(0.0);
  for (int i = 0; i < 24; i++) {
    float t = (float(i) + 0.5) / 24.0 - 0.5;
    acc += texture(u_tex, v_t + u_dir * t);
  }
  o = acc / 24.0;
}"""

    /**
     * Ajustes punto a punto (sobre el color sin premultiplicar):
     * 1 tono/saturación/brillo · 2 balance de color · 3 curvas (LUT) · 4 mapa de degradado (LUT) · 5 invertir ·
     * 6 ruido · 7 opacidad · 8 aberración cromática · 9 zonas claras (para el resplandor) · 10 semitono · 11 pixelar.
     */
    const val ADJ_FS = """#version 300 es
precision highp float;
uniform sampler2D u_tex;
uniform sampler2D u_lut;
uniform int u_mode;
uniform vec4 u_a;
uniform vec4 u_b;
uniform vec4 u_c;
uniform vec2 u_px;
in vec2 v_t;
out vec4 o;
vec3 rgb2hsv(vec3 c){
  vec4 K = vec4(0.0, -1.0 / 3.0, 2.0 / 3.0, -1.0);
  vec4 p = mix(vec4(c.bg, K.wz), vec4(c.gb, K.xy), step(c.b, c.g));
  vec4 q = mix(vec4(p.xyw, c.r), vec4(c.r, p.yzx), step(p.x, c.r));
  float d = q.x - min(q.w, q.y);
  float e = 1.0e-10;
  return vec3(abs(q.z + (q.w - q.y) / (6.0 * d + e)), d / (q.x + e), q.x);
}
vec3 hsv2rgb(vec3 c){
  vec3 p = abs(fract(c.xxx + vec3(1.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0);
  return c.z * mix(vec3(1.0), clamp(p - 1.0, 0.0, 1.0), c.y);
}
float lum(vec3 c){ return dot(c, vec3(0.299, 0.587, 0.114)); }
float lut(float v, int ch){
  vec4 t = texture(u_lut, vec2((clamp(v, 0.0, 1.0) * 255.0 + 0.5) / 256.0, 0.5));
  return ch == 0 ? t.r : ch == 1 ? t.g : ch == 2 ? t.b : t.a;
}
float hash(vec2 p){ p = fract(p * vec2(443.897, 441.423)); p += dot(p, p.yx + 19.19); return fract((p.x + p.y) * p.x); }
void main(){
  if (u_mode == 8) {
    vec2 d = (v_t - vec2(0.5)) * u_a.x;
    vec4 r = texture(u_tex, v_t - d);
    vec4 g = texture(u_tex, v_t);
    vec4 b = texture(u_tex, v_t + d);
    float a = max(max(r.a, g.a), b.a);
    o = vec4(r.r, g.g, b.b, a);
    return;
  }
  // el píxel exacto, y no v_t: justo en el borde de una celda, el redondeo de v_t la haría dentada
  vec2 px = gl_FragCoord.xy;
  if (u_mode == 11) {
    float cell = max(u_a.x, 1.0);
    o = texture(u_tex, (floor(px / cell) + 0.5) * cell * u_px);
    return;
  }
  vec4 p = texture(u_tex, v_t);
  if (u_mode == 7) { o = p * u_a.x; return; }
  if (p.a <= 0.0) { o = vec4(0.0); return; }
  vec3 c = p.rgb / p.a;
  if (u_mode == 1) {
    vec3 h = rgb2hsv(c);
    h.x = fract(h.x + u_a.x + 1.0);
    h.y = u_a.y < 0.0 ? h.y * (1.0 + u_a.y) : h.y + (1.0 - h.y) * u_a.y * h.y;
    c = hsv2rgb(clamp(h, 0.0, 1.0));
    c = u_a.z < 0.0 ? c * (1.0 + u_a.z) : c + (1.0 - c) * u_a.z;
  } else if (u_mode == 2) {
    float l = lum(c);
    float ws = clamp(1.0 - l * 2.0, 0.0, 1.0);
    float wh = clamp(l * 2.0 - 1.0, 0.0, 1.0);
    float wm = 1.0 - ws - wh;
    c += ws * u_a.rgb * 0.5 + wm * u_b.rgb * 0.5 + wh * u_c.rgb * 0.5;
  } else if (u_mode == 3) {
    c = vec3(lut(c.r, 3), lut(c.g, 3), lut(c.b, 3));
    c = vec3(lut(c.r, 0), lut(c.g, 1), lut(c.b, 2));
  } else if (u_mode == 4) {
    vec3 g = texture(u_lut, vec2((clamp(lum(c), 0.0, 1.0) * 255.0 + 0.5) / 256.0, 0.5)).rgb;
    c = mix(c, g, u_a.x);
  } else if (u_mode == 5) {
    c = 1.0 - c;
  } else if (u_mode == 6) {
    vec2 q = floor(px / max(u_a.y, 1.0));
    float n = hash(q + u_a.z) - 0.5;
    c += n * u_a.x * 1.4;
  } else if (u_mode == 9) {
    float l = lum(c);
    c *= smoothstep(u_a.x, min(u_a.x + 0.25, 1.0), l);
  } else if (u_mode == 10) {
    vec2 g = fract(px / max(u_a.x, 2.0)) - 0.5;
    vec3 inkC = 1.0 - c;
    vec3 rr = sqrt(clamp(inkC, 0.0, 1.0)) * 0.72;
    float d = length(g);
    vec3 dotv = vec3(1.0) - smoothstep(rr - 0.06, rr + 0.06, vec3(d));
    c = mix(c, 1.0 - dotv, u_a.y);
  }
  o = vec4(clamp(c, 0.0, 1.0) * p.a, p.a);
}"""

    /**
     * Resultado de un ajuste: mezcla el original y el filtrado con la selección. u_mode 1 = nitidez (fx es el desenfocado),
     * 2 = resplandor (fx es la luz desenfocada). Con u_lock se conserva la transparencia original.
     */
    const val MIX_FS = """#version 300 es
precision highp float;
uniform sampler2D u_orig;
uniform sampler2D u_fx;
uniform sampler2D u_sel;
uniform int u_hasSel;
uniform int u_lock;
uniform int u_mode;
uniform float u_amt;
in vec2 v_t;
out vec4 o;
void main(){
  vec4 a = texture(u_orig, v_t);
  vec4 b = texture(u_fx, v_t);
  if (u_mode == 1) {
    vec4 r = a + u_amt * (a - b);
    r.a = a.a;
    r.rgb = clamp(r.rgb, 0.0, r.a);
    b = r;
  } else if (u_mode == 2) {
    vec4 l = b * u_amt;
    b = clamp(a + l - a * l, 0.0, 1.0);
  }
  if (u_lock == 1) b = b.a > 0.0 ? vec4(b.rgb / b.a * a.a, a.a) : vec4(0.0);
  float s = u_hasSel == 1 ? texture(u_sel, v_t).r : 1.0;
  o = mix(a, b, s);
}"""

    /**
     * Transformar: v_t son px del documento; u_h lleva del documento a la imagen flotante (0..1), con perspectiva.
     * La imagen flotante tiene un borde transparente de 1 px (así el contorno queda suavizado con el filtro bilineal) y
     * mipmaps: al achicar se promedia en vez de saltar píxeles. El −0,5 los usa un poco más tarde (se ve más nítido) y hace
     * que a tamaño real salga la imagen tal cual.
     */
    const val WARP_FS = """#version 300 es
precision highp float;
uniform sampler2D u_tex;
uniform mat3 u_h;
uniform vec2 u_size;
in vec2 v_t;
out vec4 o;
void main(){
  vec3 q = u_h * vec3(v_t, 1.0);
  vec2 uv = q.xy / max(q.z, 1e-6);
  vec2 tc = (uv * u_size + 1.0) / (u_size + 2.0);
  vec4 c = texture(u_tex, tc, -0.5);
  if (q.z <= 0.0 || tc.x < 0.0 || tc.y < 0.0 || tc.x > 1.0 || tc.y > 1.0) discard;
  o = c;
}"""

    /**
     * Licuar, un paso del pincel sobre el mapa. El mapa dice, para cada punto, cuánto hay que correrse (px del documento) para
     * encontrar su color en la capa original. Primero se ve de dónde viene ahora ese punto, y se le suma lo que ahí ya estaba
     * corrido. Fuera del pincel no se toca nada. (gl_FragCoord y no v_t: así el resultado no depende del rectángulo que se dibuja.)
     *
     * Cada número va en dos partes que se suman: un múltiplo de 4 (xy) y lo que falta (zw, de −2 a 2). Así, con media precisión se
     * guardan milésimas de píxel aunque el desplazamiento sea de miles.
     * u_mode: 0 empujar (u_v: cuánto), 1 inflar, 2 encoger, 3 remolino, 4 restaurar (u_a: cuánto). u_map: solo la zona u_lo..u_hi.
     */
    const val LIQUIFY_FS = """#version 300 es
precision highp float;
uniform highp sampler2D u_map;
uniform vec2 u_lo;
uniform vec2 u_hi;
uniform float u_scale;
uniform int u_mode;
uniform vec2 u_c;
uniform float u_r;
uniform vec2 u_v;
uniform float u_a;
out vec4 o;
vec2 at(vec2 i){
  vec4 d = texelFetch(u_map, ivec2(clamp(i, u_lo, u_hi) - u_lo), 0);
  return d.xy + d.zw;
}
vec2 moved(vec2 q){
  vec2 t = q / u_scale - 0.5;
  vec2 i = floor(t);
  vec2 f = t - i;
  return mix(mix(at(i), at(i + vec2(1.0, 0.0)), f.x), mix(at(i + vec2(0.0, 1.0)), at(i + vec2(1.0, 1.0)), f.x), f.y);
}
void main(){
  vec2 q = gl_FragCoord.xy * u_scale;
  vec2 p = q - u_c;
  float t = length(p) / u_r;
  if (t >= 1.0) discard;
  float w = (1.0 - t * t) * (1.0 - t * t);
  vec2 d = vec2(0.0);
  if (u_mode == 0) d = -u_v * w;
  else if (u_mode == 1) d = -p * u_a * w;
  else if (u_mode == 2) d = p * u_a * w;
  else if (u_mode == 3) { float s = sin(u_a * w); float c = cos(u_a * w); d = vec2(c * p.x + s * p.y, c * p.y - s * p.x) - p; }
  d += moved(q + d);
  if (u_mode == 4) {
    d *= 1.0 - min(1.0, u_a * w);
    if (max(abs(d.x), abs(d.y)) < 0.01) d = vec2(0.0);
  }
  d = clamp(d, -8000.0, 8000.0);
  vec2 k = floor(d / 4.0 + 0.5) * 4.0;
  o = vec4(k, d - k);
}"""

    /**
     * Licuar: la capa original vista por el mapa. Donde el mapa es 0 sale el píxel tal cual. Más allá del borde del lienzo se repiten
     * los últimos píxeles. Con u_lock, el color se mueve pero la transparencia no cambia.
     * Donde el dibujo quedó apretado, cada píxel abarca varios de la original. Si es sobre todo a lo largo, se promedian varias
     * muestras en esa dirección en lugar de tomar una más borrosa: así las líneas que cruzan siguen nítidas.
     */
    const val LIQUIFIED_FS = """#version 300 es
precision highp float;
uniform sampler2D u_src;
uniform highp sampler2D u_map;
uniform sampler2D u_sel;
uniform int u_hasSel;
uniform int u_lock;
uniform vec2 u_size;
uniform vec2 u_last;
uniform float u_scale;
out vec4 o;
vec2 at(vec2 i){
  vec4 d = texelFetch(u_map, ivec2(clamp(i, vec2(0.0), u_last)), 0);
  return d.xy + d.zw;
}
void main(){
  vec2 p = gl_FragCoord.xy;
  vec2 d;
  if (u_scale == 1.0) d = at(floor(p));
  else {
    vec2 t = p / u_scale - 0.5;
    vec2 i = floor(t);
    vec2 f = t - i;
    d = mix(mix(at(i), at(i + vec2(1.0, 0.0)), f.x), mix(at(i + vec2(0.0, 1.0)), at(i + vec2(1.0, 1.0)), f.x), f.y);
  }
  vec4 a = texelFetch(u_src, ivec2(p), 0);
  vec2 s = p + d;
  vec2 x = dFdx(s);
  vec2 y = dFdy(s);
  float k = dot(x, x) + dot(y, y);
  float c = 2.0 * abs(x.x * y.y - x.y * y.x);
  float u = sqrt(k + c);
  float v = sqrt(max(k - c, 0.0));
  float len = (u + v) * 0.5;
  float wid = (u - v) * 0.5;
  float n = clamp(ceil(len / max(wid, 1.0) - 0.5), 1.0, 8.0);
  float lod = max(0.0, log2(max(wid, len / n)) - 0.5);
  vec2 go = vec2(0.0);
  if (n > 1.0) {
    float g = 0.5 * atan(2.0 * (x.x * x.y + y.x * y.y), x.x * x.x + y.x * y.x - x.y * x.y - y.y * y.y);
    go = vec2(cos(g), sin(g)) * len / n;
  }
  vec4 b = vec4(0.0);
  for (float i = 0.0; i < n; i += 1.0) b += textureLod(u_src, (s + go * (i - (n - 1.0) * 0.5)) / u_size, lod);
  b /= n;
  if (d == vec2(0.0)) b = a;
  if (u_lock == 1) b = vec4(b.rgb * a.a + a.rgb * (1.0 - b.a), a.a);
  o = mix(a, b, u_hasSel == 1 ? texelFetch(u_sel, ivec2(p), 0).r : 1.0);
}"""

    /** Guías en pantalla: cuadrícula o isométrica (líneas de 1 px) en coordenadas del documento. */
    const val GRID_FS = """#version 300 es
precision highp float;
uniform vec2 u_doc;
uniform float u_step;
uniform int u_kind;
uniform vec4 u_col;
in vec2 v_t;
out vec4 o;
float line(float v, float w){ float d = abs(fract(v + 0.5) - 0.5); return 1.0 - smoothstep(0.0, w, d); }
void main(){
  vec2 p = v_t * u_doc;
  float px = length(vec2(dFdx(p.x), dFdy(p.x)));
  float w = px / u_step;
  float a;
  if (u_kind == 0) {
    a = max(line(p.x / u_step, w), line(p.y / u_step, w));
  } else {
    float s = u_step;
    float k = 0.57735;
    float l1 = line(p.x / (s * 0.866), w / 0.866);
    float l2 = line((p.y + p.x * k) / s, w * 1.15);
    float l3 = line((p.y - p.x * k) / s, w * 1.15);
    a = max(l1, max(l2, l3));
  }
  o = u_col * (a * u_col.a);
}"""

    /**
     * Una parte de una imagen (u_part, en sus píxeles, que llegan en v_t) estirada en el lienzo. Los lados se funden con lo transparente
     * que tienen al lado, menos los que están en el borde del lienzo (u_firm: izquierda, arriba, derecha, abajo).
     */
    const val PLACE_FS = """#version 300 es
precision highp float;
uniform sampler2D u_tex;
uniform vec4 u_part;
uniform vec4 u_firm;
in vec2 v_t;
out vec4 o;
void main(){
  vec2 a = max(clamp(v_t - u_part.xy + 0.5, 0.0, 1.0), u_firm.xy);
  vec2 b = max(clamp(u_part.zw - v_t + 0.5, 0.0, 1.0), u_firm.zw);
  vec2 p = min(max(v_t, u_part.xy + 0.5), u_part.zw - 0.5);
  o = texture(u_tex, p / vec2(textureSize(u_tex, 0))) * (a.x * a.y * b.x * b.y);
}"""

    /** Una imagen teñida: u_tint es el color y cuánto. */
    const val TINTED_FS = """#version 300 es
precision highp float;
uniform sampler2D u_tex;
uniform vec4 u_tint;
uniform float u_op;
in vec2 v_t;
out vec4 o;
void main(){
  vec4 c = texture(u_tex, v_t);
  o = vec4(mix(c.rgb, u_tint.rgb * c.a, u_tint.a), c.a) * u_op;
}"""

    /** Para una textura de 16 bits: los tonos que no tiene se imitan alternando los dos más cercanos, en una trama de 4 × 4. */
    const val DITHER_FS = """#version 300 es
precision highp float;
uniform sampler2D u_tex;
in vec2 v_t;
out vec4 o;
const float M[16] = float[16](0.0, 8.0, 2.0, 10.0, 12.0, 4.0, 14.0, 6.0, 3.0, 11.0, 1.0, 9.0, 15.0, 7.0, 13.0, 5.0);
void main(){
  ivec2 p = ivec2(gl_FragCoord.xy) & 3;
  float d = (M[p.y * 4 + p.x] + 0.5) / 16.0 - 0.5;
  // el tono justo de los 32 o 64 que hay (apenas pasado: algunas GPU, en vez de redondear, cortan)
  const vec3 n = vec3(31.0, 63.0, 31.0);
  o = vec4((floor(texture(u_tex, v_t).rgb * n + 0.5 + d) + 0.04) / n, 1.0);
}"""
}
