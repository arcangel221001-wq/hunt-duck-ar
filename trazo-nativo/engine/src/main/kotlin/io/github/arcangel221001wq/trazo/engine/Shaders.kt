package io.github.arcangel221001wq.trazo.engine

/** Shaders GLSL ES 3.00. Las texturas guardan color premultiplicado; la fila 0 es el borde superior del documento. */
object Shaders {
    const val QUAD_VS = """#version 300 es
layout(location=0) in vec2 a_p;
uniform mat3 u_m;
uniform mat3 u_t;
out vec2 v_t;
void main(){
  vec3 c = u_m * vec3(a_p, 1.0);
  gl_Position = vec4(c.xy, 0.0, 1.0);
  v_t = (u_t * vec3(a_p, 1.0)).xy;
}"""

    const val COPY_FS = """#version 300 es
precision highp float;
uniform sampler2D u_tex;
uniform float u_op;
in vec2 v_t;
out vec4 o;
void main(){ o = texture(u_tex, v_t) * u_op; }"""

    const val FILL_FS = """#version 300 es
precision highp float;
uniform vec4 u_col;
out vec4 o;
void main(){ o = u_col; }"""

    /** Cuadros de transparencia en pantalla. */
    const val CHECK_FS = """#version 300 es
precision highp float;
uniform float u_cs;
uniform vec4 u_a;
uniform vec4 u_b;
out vec4 o;
void main(){
  vec2 c = floor(gl_FragCoord.xy / u_cs);
  o = mod(c.x + c.y, 2.0) < 1.0 ? u_a : u_b;
}"""

    /**
     * Estampas del pincel, muchas por llamada: (x, y, radio, alfa) y la matriz 2 × 2 de la punta (su giro, y el reflejo en
     * las copias de la simetría). [u_ext]: cuánto más grande es el cuadro que el radio (1,42 con una imagen girada).
     */
    const val DAB_VS = """#version 300 es
layout(location=0) in vec2 a_p;
layout(location=1) in vec4 a_d;
layout(location=2) in vec4 a_m;
uniform mat3 u_m;
uniform float u_ext;
out vec2 v_q;
out float v_a;
out float v_r;
out vec4 v_m;
void main(){
  float R = a_d.z * u_ext + 1.0;
  vec2 q = (a_p * 2.0 - 1.0) * R;
  vec3 c = u_m * vec3(a_d.xy + q, 1.0);
  gl_Position = vec4(c.xy, 0.0, 1.0);
  v_q = q; v_a = a_d.w; v_r = a_d.z; v_m = a_m;
}"""

    /** Punta redonda: dura con borde suavizado de 1 px, o degradado como la versión web (paradas 1 · 0,72 · 0,3 · 0). */
    const val TIP_FN = """
uniform float u_hard;
float tip(float d, float r){
  if (u_hard >= 0.98) return clamp(r - d + 0.5, 0.0, 1.0);
  float u = d / max(r, 0.0001);
  float h = min(u_hard, 0.97);
  float s1 = h + (1.0 - h) * 0.3;
  float s2 = h + (1.0 - h) * 0.6;
  if (u <= h) return 1.0;
  if (u <= s1) return mix(1.0, 0.72, (u - h) / (s1 - h));
  if (u <= s2) return mix(0.72, 0.3, (u - s1) / (s2 - s1));
  if (u <= 1.0) return mix(0.3, 0.0, (u - s2) / (1.0 - s2));
  return 0.0;
}"""

    const val DAB_FS = """#version 300 es
precision highp float;
$TIP_FN
in vec2 v_q;
in float v_a;
in float v_r;
in vec4 v_m;
out vec4 o;
uniform float u_round;
uniform int u_img;
uniform sampler2D u_tip;
void main(){
  // la punta se gira (y se refleja en las copias de la simetría) y se aplasta antes de medir
  vec2 q = vec2(v_m.x * v_q.x + v_m.y * v_q.y, v_m.z * v_q.x + v_m.w * v_q.y);
  q.y /= u_round;
  float a;
  if (u_img == 1) {
    // una imagen: el cuadrado de la estampa es la imagen entera; fuera de ella no hay tinta
    vec2 uv = q / (2.0 * v_r) + 0.5;
    float t = texture(u_tip, clamp(uv, 0.0, 1.0)).r;
    a = t * step(0.0, uv.x) * step(0.0, uv.y) * step(uv.x, 1.0) * step(uv.y, 1.0);
  } else a = tip(length(q), v_r);
  a *= v_a;
  o = vec4(a, a, a, a);
}"""

    /** El color del trazo a través de su máscara (y de la predicción del lápiz). */
    const val PAINT_FS = """#version 300 es
precision highp float;
uniform sampler2D u_mask;
uniform sampler2D u_pred;
uniform float u_hasPred;
uniform vec4 u_col;
uniform float u_op;
uniform sampler2D u_sel;
uniform int u_hasSel;
uniform sampler2D u_grain;
uniform float u_grainAmt;
uniform vec2 u_grainK;
in vec2 v_t;
out vec4 o;
void main(){
  float m = texture(u_mask, v_t).r;
  // lo provisional (predicción y la cola del afilado) se suma como otra estampa: c = m + p·(1 − m)
  if (u_hasPred > 0.5) { float pr = texture(u_pred, v_t).r; m = m + pr - m * pr; }
  float a = clamp(m, 0.0, 1.0) * u_op;
  if (u_grainAmt > 0.0) {
    float gr = texture(u_grain, v_t * u_grainK).r;
    a *= clamp(1.0 - u_grainAmt * (1.0 - gr) * 1.6, 0.0, 1.0);
  }
  if (u_hasSel == 1) a *= texture(u_sel, v_t).r;
  o = vec4(u_col.rgb * a, a);
}"""

    /**
     * Una capa sobre lo de abajo: su máscara (si tiene), la capa base si es máscara de recorte (con la máscara de esa base)
     * y su modo de mezcla (W3C, color premultiplicado). Con u_mode = 0 sale el color listo para mezclar con la GPU.
     */
    const val LAYER_FS = """#version 300 es
precision highp float;
uniform sampler2D u_src;
uniform sampler2D u_mask;
uniform sampler2D u_base;
uniform sampler2D u_bmask;
uniform sampler2D u_dst;
uniform int u_hasMask;
uniform int u_hasBase;
uniform int u_hasBMask;
uniform int u_mode;
uniform float u_op;
in vec2 v_t;
out vec4 o;
float lum(vec3 c){ return dot(c, vec3(0.3, 0.59, 0.11)); }
vec3 clipColor(vec3 c){
  float l = lum(c);
  float n = min(min(c.r, c.g), c.b);
  float x = max(max(c.r, c.g), c.b);
  if (n < 0.0) c = l + (c - l) * l / max(l - n, 1e-5);
  if (x > 1.0) c = l + (c - l) * (1.0 - l) / max(x - l, 1e-5);
  return c;
}
vec3 setLum(vec3 c, float l){ return clipColor(c + (l - lum(c))); }
float sat(vec3 c){ return max(max(c.r, c.g), c.b) - min(min(c.r, c.g), c.b); }
vec3 setSat(vec3 c, float s){
  float mx = max(max(c.r, c.g), c.b);
  float mn = min(min(c.r, c.g), c.b);
  return mx > mn ? (c - mn) * s / (mx - mn) : vec3(0.0);
}
float dodge(float b, float s){ if (b <= 0.0) return 0.0; if (s >= 1.0) return 1.0; return min(1.0, b / (1.0 - s)); }
float burn(float b, float s){ if (b >= 1.0) return 1.0; if (s <= 0.0) return 0.0; return 1.0 - min(1.0, (1.0 - b) / s); }
float hardL(float b, float s){ return s <= 0.5 ? b * 2.0 * s : b + (2.0 * s - 1.0) - b * (2.0 * s - 1.0); }
float softL(float b, float s){
  if (s <= 0.5) return b - (1.0 - 2.0 * s) * b * (1.0 - b);
  float d = b <= 0.25 ? ((16.0 * b - 12.0) * b + 4.0) * b : sqrt(b);
  return b + (2.0 * s - 1.0) * (d - b);
}
vec3 mixFn(vec3 b, vec3 s){
  if (u_mode == 1) return b * s;
  if (u_mode == 2) return b + s - b * s;
  if (u_mode == 3) return vec3(hardL(s.r, b.r), hardL(s.g, b.g), hardL(s.b, b.b));
  if (u_mode == 4) return min(b, s);
  if (u_mode == 5) return max(b, s);
  if (u_mode == 6) return vec3(dodge(b.r, s.r), dodge(b.g, s.g), dodge(b.b, s.b));
  if (u_mode == 7) return vec3(burn(b.r, s.r), burn(b.g, s.g), burn(b.b, s.b));
  if (u_mode == 8) return vec3(softL(b.r, s.r), softL(b.g, s.g), softL(b.b, s.b));
  if (u_mode == 9) return vec3(hardL(b.r, s.r), hardL(b.g, s.g), hardL(b.b, s.b));
  if (u_mode == 10) return abs(b - s);
  if (u_mode == 11) return b + s - 2.0 * b * s;
  if (u_mode == 12) return setLum(setSat(s, sat(b)), lum(b));
  if (u_mode == 13) return setLum(setSat(b, sat(s)), lum(b));
  if (u_mode == 14) return setLum(s, lum(b));
  if (u_mode == 15) return setLum(b, lum(s));
  return s;
}
void main(){
  vec4 s = texture(u_src, v_t) * u_op;
  if (u_hasMask == 1) s *= texture(u_mask, v_t).a;
  if (u_hasBase == 1) {
    float k = texture(u_base, v_t).a;
    if (u_hasBMask == 1) k *= texture(u_bmask, v_t).a;
    s *= k;
  }
  if (u_mode == 0) { o = s; return; }
  vec4 d = texture(u_dst, v_t);
  vec3 cb = d.a > 0.0 ? clamp(d.rgb / d.a, 0.0, 1.0) : vec3(0.0);
  vec3 cs = s.a > 0.0 ? clamp(s.rgb / s.a, 0.0, 1.0) : vec3(0.0);
  vec3 m = mixFn(cb, cs);
  o = vec4((1.0 - s.a) * d.rgb + (1.0 - d.a) * s.rgb + s.a * d.a * m, s.a + d.a * (1.0 - s.a));
}"""

    /** Un nivel de mipmap a partir del anterior (promedio de 2×2 con una sola muestra lineal). */
    const val MIP_FS = """#version 300 es
precision highp float;
uniform sampler2D u_tex;
uniform float u_lod;
in vec2 v_t;
out vec4 o;
void main(){ o = textureLod(u_tex, v_t, u_lod); }"""

    /** Dedo: mezcla lo que arrastra el dedo con lo que hay debajo, con la forma de la punta. */
    const val SMUDGE_VS = """#version 300 es
layout(location=0) in vec2 a_p;
uniform mat3 u_m;
uniform mat3 u_t;
uniform mat3 u_c;
uniform mat3 u_q;
uniform mat3 u_s;
out vec2 v_t;
out vec2 v_c;
out vec2 v_q;
out vec2 v_s;
void main(){
  vec3 c = u_m * vec3(a_p, 1.0);
  gl_Position = vec4(c.xy, 0.0, 1.0);
  v_t = (u_t * vec3(a_p, 1.0)).xy;
  v_c = (u_c * vec3(a_p, 1.0)).xy;
  v_q = (u_q * vec3(a_p, 1.0)).xy;
  v_s = (u_s * vec3(a_p, 1.0)).xy;
}"""

    const val SMUDGE_FS = """#version 300 es
precision highp float;
$TIP_FN
uniform sampler2D u_base;
uniform sampler2D u_carry;
uniform float u_alpha;
uniform float u_r;
uniform sampler2D u_sel;
uniform int u_hasSel;
uniform int u_lock;
in vec2 v_t;
in vec2 v_c;
in vec2 v_q;
in vec2 v_s;
out vec4 o;
void main(){
  float m = clamp(u_alpha * tip(length(v_q), u_r), 0.0, 1.0);
  if (u_hasSel == 1) m *= texture(u_sel, v_s).r;
  vec4 b = texture(u_base, v_t), c = texture(u_carry, v_c);
  o = u_lock == 1 ? vec4(c.rgb * m * b.a + b.rgb * (1.0 - c.a * m), b.a) : mix(b, c, m);
}"""

    /** Círculos y aros suavizados en pantalla (cursor del lápiz, puntos de edición). Por instancia: x, y, radio, grosor (0 = relleno) y color. */
    const val DOT_VS = """#version 300 es
layout(location=0) in vec2 a_p;
layout(location=1) in vec4 a_d;
layout(location=2) in vec4 a_c;
uniform mat3 u_m;
out vec2 v_q;
out vec4 v_d;
out vec4 v_c;
void main(){
  float R = a_d.z + a_d.w + 2.0;
  vec2 q = (a_p * 2.0 - 1.0) * R;
  vec3 c = u_m * vec3(a_d.xy + q, 1.0);
  gl_Position = vec4(c.xy, 0.0, 1.0);
  v_q = q; v_d = a_d; v_c = a_c;
}"""

    const val DOT_FS = """#version 300 es
precision highp float;
in vec2 v_q;
in vec4 v_d;
in vec4 v_c;
out vec4 o;
void main(){
  float d = length(v_q);
  float a = v_d.w <= 0.0 ? clamp(v_d.z - d + 0.5, 0.0, 1.0) : clamp(v_d.w * 0.5 - abs(d - v_d.z) + 0.5, 0.0, 1.0);
  o = v_c * a;
}"""

    /** Segmentos suavizados en pantalla: por instancia x0, y0, x1, y1, grosor, guion y color. */
    const val LINE_VS = """#version 300 es
layout(location=0) in vec2 a_p;
layout(location=1) in vec4 a_s;
layout(location=2) in vec4 a_w;
layout(location=3) in vec4 a_c;
uniform mat3 u_m;
out vec2 v_q;
out float v_len;
out vec4 v_w;
out vec4 v_c;
void main(){
  vec2 p0 = a_s.xy, p1 = a_s.zw;
  vec2 d = p1 - p0;
  float L = max(length(d), 0.0001);
  vec2 t = d / L, n = vec2(-t.y, t.x);
  float hw = a_w.x * 0.5 + 1.5;
  float u = mix(-hw, L + hw, a_p.x);
  float v = mix(-hw, hw, a_p.y);
  vec2 p = p0 + t * u + n * v;
  vec3 c = u_m * vec3(p, 1.0);
  gl_Position = vec4(c.xy, 0.0, 1.0);
  v_q = vec2(u, v); v_len = L; v_w = a_w; v_c = a_c;
}"""

    const val LINE_FS = """#version 300 es
precision highp float;
in vec2 v_q;
in float v_len;
in vec4 v_w;
in vec4 v_c;
out vec4 o;
void main(){
  float a;
  if (v_w.w > 0.5) {
    // sin puntas redondas: un rectángulo (los nodos en punta son cuadrados girados)
    float ex = min(v_q.x, v_len - v_q.x);
    a = clamp(v_w.x * 0.5 - abs(v_q.y) + 0.5, 0.0, 1.0) * clamp(ex + 0.5, 0.0, 1.0);
  } else {
    float u = clamp(v_q.x, 0.0, v_len);
    float d = length(vec2(v_q.x - u, v_q.y));
    a = clamp(v_w.x * 0.5 - d + 0.5, 0.0, 1.0);
  }
  if (v_w.y > 0.0 && mod(v_q.x + v_w.z, v_w.y * 2.0) > v_w.y) a = 0.0;
  o = v_c * a;
}"""
}
