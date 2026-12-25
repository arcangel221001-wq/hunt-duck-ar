"""Genera app/.../ui/icons/WheelIcons.kt (la biblioteca de iconos de la rueda) desde
iconos.txt, y comprueba que cada icono exista en los cuatro estilos (relleno,
contorno, redondeado y dos tonos).

Uso, desde dopler/android (después de compilar la app una vez, para que Gradle
haya bajado los iconos de Material):

    python3 tools/iconos/generar_iconos.py

Cada renglón de iconos.txt es `id|icono|nombre|categoría|palabras para buscar`:
- `id` se guarda en los ajustes: no lo cambies en iconos que ya existen.
- `icono` es el nombre de un icono de Material (por ejemplo `Brush`), `AM:Nombre`
  para la versión que se voltea en idiomas de derecha a izquierda,
  `custom:funcion` para uno dibujado en CustomIcons.kt, o `badge:Nombre:+` / `:-`
  para un icono con un «+» o un «−» en la esquina.
"""
import glob, io, os, re, sys, zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
ANDROID = os.path.dirname(os.path.dirname(HERE))
table = os.path.join(HERE, "iconos.txt")
out = os.path.join(ANDROID, "app/src/main/java/com/dopler/tableta/ui/icons/WheelIcons.kt")
GRADLE = os.environ.get("GRADLE_USER_HOME", os.path.expanduser("~/.gradle"))


def aar(name):
    """El .aar de los iconos (el de la versión más nueva en la caché de Gradle)."""
    found = glob.glob(os.path.join(GRADLE, "caches/modules-2/files-2.1/androidx.compose.material",
                                   name, "*", "*", "*.aar"))
    if not found:
        sys.exit("No encontré %s en %s: compila la app una vez (./gradlew assembleDebug)." % (name, GRADLE))
    key = lambda p: [int(x) if x.isdigit() else x for x in re.split(r"[.-]", p.split(os.sep)[-3])]
    return sorted(found, key=key)[-1]


def classes(path):
    """Los nombres de las clases dentro del classes.jar de un .aar."""
    with zipfile.ZipFile(path) as z:
        return zipfile.ZipFile(io.BytesIO(z.read("classes.jar"))).namelist()

STYLES = [("FILLED", "filled", "Filled"), ("OUTLINED", "outlined", "Outlined"),
          ("ROUNDED", "rounded", "Rounded"), ("TWO_TONE", "twotone", "TwoTone")]
names = {}  # (pkg) -> set(names)
for lib in ("material-icons-extended-android", "material-icons-core-android"):
    for n in classes(aar(lib)):
        m = re.match(r"androidx/compose/material/icons/((?:automirrored/)?[a-z]+)/([A-Za-z0-9_]+)Kt\.class$", n)
        if m:
            names.setdefault(m.group(1), set()).add(m.group(2))

def has(pkg_style, name, am):
    pkg = ("automirrored/" if am else "") + pkg_style
    return name in names.get(pkg, set())

CATS = [("DRAW", "Dibujo"), ("SELECT", "Selección"), ("LAYERS", "Capas"), ("VIEW", "Vista"),
        ("EDIT", "Edición"), ("COLOR", "Color"), ("KEYS", "Teclado"), ("SHAPES", "Formas"),
        ("FUN", "Símbolos"), ("DOPLER", "Dopler")]
cat_ids = {c for c, _ in CATS}

entries, errors, ids = [], [], set()
for line in open(table, encoding="utf-8"):
    line = line.rstrip("\n")
    if not line or line.startswith("#"):
        continue
    iid, mat, name, cat, kw = line.split("|")
    if iid in ids:
        errors.append("id repetido: " + iid)
    ids.add(iid)
    if cat not in cat_ids:
        errors.append("categoría: " + line)
    entries.append((iid, mat, name, cat, kw))

def material_expr(mat):
    """Expresión `when (s) {...}` para un icono de Material, o None si falta en algún estilo."""
    am = False
    if mat.startswith("AM:"):
        mat, am = mat[3:], True
    elif all(has(pkg, mat, True) for _, pkg, _ in STYLES):
        am = True  # la versión sin espejo está en desuso
    missing = [pkg for _, pkg, _ in STYLES if not has(pkg, mat, am)]
    if missing:
        return None, missing
    recv = "Icons.AutoMirrored." if am else "Icons."
    arms = "; ".join("IconStyle.%s -> %s%s.%s" % (e, recv, cls, mat) for e, _, cls in STYLES)
    return "when (s) { %s }" % arms, None

arms = []
for iid, mat, name, cat, kw in entries:
    if mat.startswith("custom:"):
        arms.append('    "%s" -> CustomIcons.%s(s)' % (iid, mat[7:]))
        continue
    if mat.startswith("badge:"):
        _, base, sign = mat.split(":")
        expr, missing = material_expr(base)
        if expr is None:
            errors.append("%s: falta %s en %s" % (iid, base, missing))
            continue
        arms.append('    "%s" -> CustomIcons.badge("%s", s, %s, plus = %s)' % (iid, iid, expr, "true" if sign == "+" else "false"))
        continue
    expr, missing = material_expr(mat)
    if expr is None:
        errors.append("%s: falta %s en %s" % (iid, mat, missing))
        continue
    arms.append('    "%s" -> %s' % (iid, expr))

if errors:
    print("\n".join(errors))
    sys.exit(1)

def kq(s):
    return '"' + s.replace("\\", "\\\\").replace('"', '\\"') + '"'

src = []
src.append("// Generado por tools/iconos/generar_iconos.py desde tools/iconos/iconos.txt: no lo")
src.append("// edites a mano. Iconos de Material (Apache 2.0), cada uno en los cuatro estilos de")
src.append("// IconStyle; R8 deja en la app solo estos.")
src.append("package com.dopler.tableta.ui.icons")
src.append("")
src.append("import androidx.compose.material.icons.Icons")
for _, pkg, _ in STYLES:
    src.append("import androidx.compose.material.icons.%s.*" % pkg)
for _, pkg, _ in STYLES:
    src.append("import androidx.compose.material.icons.automirrored.%s.*" % pkg)
src.append("import androidx.compose.ui.graphics.vector.ImageVector")
src.append("import com.dopler.tableta.settings.IconStyle")
src.append("")
src.append("/** Categorías de la biblioteca de iconos de la rueda. */")
src.append("enum class IconCat(val label: String) {")
for c, l in CATS:
    src.append("    %s(%s)," % (c, kq(l)))
src.append("}")
src.append("")
src.append("/** Un icono de la biblioteca: id estable (se guarda), nombre y palabras para buscarlo. */")
src.append("class IconInfo(val id: String, val name: String, val cat: IconCat, val keywords: String)")
src.append("")
src.append("internal val iconList: List<IconInfo> = listOf(")
for iid, mat, name, cat, kw in entries:
    src.append("    IconInfo(%s, %s, IconCat.%s, %s)," % (kq(iid), kq(name), cat, kq(kw)))
src.append(")")
src.append("")
src.append("internal fun materialIcon(id: String, s: IconStyle): ImageVector? = when (id) {")
src.extend(arms)
src.append("    else -> null")
src.append("}")
src.append("")
open(out, "w", encoding="utf-8").write("\n".join(src))
print("iconos:", len(entries), "→", os.path.relpath(out, ANDROID))
