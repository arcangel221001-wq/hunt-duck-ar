"""Deja las imágenes de la ficha como las pide Google Play:
- capturas/**/*.png → .jpg (JPEG de calidad 92, sin submuestreo de color): pesan
  la cuarta parte y se ven igual.
- grafico-destacado.png: PNG de 24 bits, sin canal alfa.
El icono se queda como está (ahí sí se acepta alfa).

Uso: python3 aplanar.py <carpeta doppel/play>
"""
import sys
from pathlib import Path

from PIL import Image

root = Path(sys.argv[1])
g = root / "grafico-destacado.png"
im = Image.open(g)
if im.mode != "RGB":
    im.convert("RGB").save(g, optimize=True)
print(g.relative_to(root), Image.open(g).size, f"{g.stat().st_size // 1024} KB")
for f in sorted((root / "capturas").rglob("*.png")):
    jpg = f.with_suffix(".jpg")
    Image.open(f).convert("RGB").save(jpg, "JPEG", quality=92, subsampling=0, optimize=True, progressive=True)
    f.unlink()
    print(jpg.relative_to(root), Image.open(jpg).size, f"{jpg.stat().st_size // 1024} KB")
