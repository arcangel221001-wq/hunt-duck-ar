"""Comprueba que los textos de FICHA.md quepan en los límites de Google Play.

Uso: python3 revisar_ficha.py   (desde cualquier carpeta)
"""
import re
import sys
from pathlib import Path

LIMITS = {"nombre": 30, "breve": 80, "completa": 4000, "novedades": 500}

text = (Path(__file__).resolve().parent.parent / "FICHA.md").read_text(encoding="utf-8")
ok = True
for key, limit in LIMITS.items():
    m = re.search(rf"<!-- {key} -->\n(.*?)\n<!-- /{key} -->", text, re.S)
    if not m:
        print(f"falta el bloque «{key}»")
        ok = False
        continue
    body = m.group(1).strip()
    n = len(body)
    mark = "bien" if n <= limit else "DEMASIADO LARGO"
    print(f"{key:10} {n:5} / {limit:<5} {mark}")
    ok = ok and n <= limit
sys.exit(0 if ok else 1)
