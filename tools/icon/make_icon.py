#!/usr/bin/env python3
"""Generatore dell'icona di Moneysplit.

Uso:  python3 tools/icon/make_icon.py [AB|A|B|C]   (AB = icona ufficiale)   (dalla radice del repo)

Scrive in app/src/main/res:
  - drawable/ic_launcher_{background,foreground,monochrome}.xml  (icona adattiva, Android 8+)
  - mipmap-anydpi-v26/ic_launcher{,_round}.xml
e in tools/icon/out/ gli SVG (icona completa, primo piano, anteprima) da cui
tools/icon/render_png.js ricava le PNG mipmap per Android 7.x e l'icona 512 px.

Griglia adattiva: 108x108 dp, zona sicura cerchio di raggio 33 centrato in (54, 54).
"""
import math
import os
import sys

C = 54.0
PRIMARY = "#0F766E"
WHITE = "#FFFFFF"
GOLD = "#FCD34D"
MINT = "#99F6E4"


def f(x: float) -> str:
    return f"{x:.2f}".rstrip("0").rstrip(".")


def pt(r, a, cx=C, cy=C):
    t = math.radians(a)
    return cx + r * math.cos(t), cy + r * math.sin(t)


def wedge(r, a0, a1, off):
    """Spicchio di torta tra gli angoli a0..a1 (gradi, orario da destra), spostato di off lungo la bisettrice."""
    dx, dy = pt(off, (a0 + a1) / 2, 0, 0)
    cx, cy = C + dx, C + dy
    p1, p2 = pt(r, a0, cx, cy), pt(r, a1, cx, cy)
    large = 1 if (a1 - a0) > 180 else 0
    return f"M{f(cx)},{f(cy)} L{f(p1[0])},{f(p1[1])} A{f(r)},{f(r)} 0 {large},1 {f(p2[0])},{f(p2[1])} Z"


def design_a():
    """Porzioni: piatto diviso in tre, una quota (oro) che si stacca."""
    return [
        (WHITE, wedge(23, -87, 27, 1.5)),
        (WHITE, wedge(23, 33, 147, 1.5)),
        (GOLD, wedge(23, 153, 267, 6.5)),
    ]


def design_b():
    """Conto diviso: scontrino strappato in due metà."""
    def half(x0, x1, top, bot, dx, dy):
        n, w = 4, (x1 - x0) / 4
        d = f"M{f(x0 + dx)},{f(top + dy)} L{f(x1 + dx)},{f(top + dy)} L{f(x1 + dx)},{f(bot + dy)} "
        for i in range(n):
            xa, xb = x1 - w * (i + 0.5), x1 - w * (i + 1)
            d += f"L{f(xa + dx)},{f(bot + 3 + dy)} L{f(xb + dx)},{f(bot + dy)} "
        return d + "Z"
    lines = []
    for x0, x1, dx, dy in [(36, 51, -2.2, 1.5), (57, 72, 2.2, -1.5)]:
        for k, y in enumerate([37, 45, 53]):
            xe = x1 if k < 2 else x0 + (x1 - x0) * 0.6
            lines.append(f"M{f(x0 + dx)},{f(y + dy)} L{f(xe + dx)},{f(y + dy)} L{f(xe + dx)},{f(y + 2.6 + dy)} L{f(x0 + dx)},{f(y + 2.6 + dy)} Z")
    return [(WHITE, half(32, 54, 28, 74, -2.2, 1.5)), (WHITE, half(54, 76, 28, 74, 2.2, -1.5)), (MINT, " ".join(lines))]


def design_c():
    """Scambio: due monete e frecce circolari."""
    def ring(cx, cy, r):
        return f"M{f(cx - r)},{f(cy)} A{f(r)},{f(r)} 0 1,0 {f(cx + r)},{f(cy)} A{f(r)},{f(r)} 0 1,0 {f(cx - r)},{f(cy)} Z"

    def arrow(r, a0, a1, w):
        p0o, p1o = pt(r + w / 2, a0), pt(r + w / 2, a1)
        p1i, p0i = pt(r - w / 2, a1), pt(r - w / 2, a0)
        tip, h1, h2 = pt(r, a1 + 16), pt(r + w * 1.6, a1), pt(r - w * 1.6, a1)
        return (f"M{f(p0o[0])},{f(p0o[1])} A{f(r + w / 2)},{f(r + w / 2)} 0 0,1 {f(p1o[0])},{f(p1o[1])} "
                f"L{f(h1[0])},{f(h1[1])} L{f(tip[0])},{f(tip[1])} L{f(h2[0])},{f(h2[1])} L{f(p1i[0])},{f(p1i[1])} "
                f"A{f(r - w / 2)},{f(r - w / 2)} 0 0,0 {f(p0i[0])},{f(p0i[1])} Z")
    return [(WHITE, arrow(25, 200, 300, 3.2)), (WHITE, arrow(25, 20, 120, 3.2)), (GOLD, ring(44, 60, 11)), (WHITE, ring(64, 48, 11))]


def design_ab():
    """Porzioni sul conto (A+B): scontrino con il piatto diviso, la quota oro esce dallo scontrino."""
    x0, x1, top, bot = 37.0, 71.0, 27.0, 77.0
    n, w = 5, (x1 - x0) / 5

    def receipt_outline():
        d = f"M{f(x0)},{f(top)} L{f(x1)},{f(top)} L{f(x1)},{f(bot)} "
        for i in range(n):
            d += f"L{f(x1 - w * (i + 0.5))},{f(bot + 3)} L{f(x1 - w * (i + 1))},{f(bot)} "
        return d + "Z"

    def bar(y, xe):
        return f"M{f(x0 + 6)},{f(y)} L{f(xe)},{f(y)} L{f(xe)},{f(y + 2.6)} L{f(x0 + 6)},{f(y + 2.6)} Z"

    global C
    saved, C = C, 47.0  # il piatto sta nella parte alta dello scontrino
    cx = 54.0
    def wedge_at(r, a0, a1, off):
        dx, dy = pt(off, (a0 + a1) / 2, 0, 0)
        ox, oy = cx + dx, C + dy
        p1, p2 = pt(r, a0, ox, oy), pt(r, a1, ox, oy)
        return f"M{f(ox)},{f(oy)} L{f(p1[0])},{f(p1[1])} A{f(r)},{f(r)} 0 0,1 {f(p2[0])},{f(p2[1])} Z"
    pie = [wedge_at(13, -87, 27, 0.9), wedge_at(13, 33, 147, 0.9)]
    gold = wedge_at(13, 153, 267, 6.5)
    C = saved
    bars = bar(66, x1 - 6) + " " + bar(71, x0 + 20)
    paths = [(WHITE, receipt_outline()), (PRIMARY, " ".join(pie)), (MINT_DARK, bars), (GOLD, gold)]
    mono = [("stroke", receipt_outline()), ("fill", " ".join(pie)), ("fill", bars), ("fill", gold)]
    return {"paths": paths, "mono": mono}


MINT_DARK = "#5EAAA3"
DESIGNS = {"A": design_a, "B": design_b, "C": design_c, "AB": design_ab}


def vector_xml(paths, mono=False, mono_items=None):
    if mono and mono_items:
        items = []
        for kind, d in mono_items:
            if kind == "stroke":
                items.append(f'    <path\n        android:strokeColor="#FF000000"\n        android:strokeWidth="3"\n'
                             f'        android:strokeLineJoin="round"\n        android:pathData="{d}" />')
            else:
                items.append(f'    <path\n        android:fillColor="#FF000000"\n        android:pathData="{d}" />')
        body = "\n".join(items)
    else:
        body = "\n".join(
        f'    <path\n        android:fillColor="{"#FF000000" if mono else col}"\n        android:pathData="{d}" />'
        for col, d in paths
        if not (mono and col == MINT)  # dettagli decorativi esclusi dalla versione monocromatica
        )
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            '<!-- Generato da tools/icon/make_icon.py: non modificare a mano. -->\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    android:width="108dp"\n    android:height="108dp"\n'
            '    android:viewportWidth="108"\n    android:viewportHeight="108">\n'
            f"{body}\n</vector>\n")


def svg_mono(mono_items, size=512):
    inner = '<rect width="108" height="108" fill="#E8EEF0"/>' + "".join(
        f'<path fill="none" stroke="#2A2A2A" stroke-width="3" stroke-linejoin="round" d="{d}"/>' if k == "stroke"
        else f'<path fill="#2A2A2A" d="{d}"/>' for k, d in mono_items)
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{size}" height="{size}" viewBox="9 9 90 90">'
            f'<defs><clipPath id="m"><circle cx="54" cy="54" r="45"/></clipPath></defs><g clip-path="url(#m)">{inner}</g></svg>')


def svg(paths, bg=PRIMARY, mask=None, size=512, crop=True):
    clip = ""
    if mask == "circle":
        clip = '<clipPath id="m"><circle cx="54" cy="54" r="45"/></clipPath>'
    elif mask == "squircle":
        clip = '<clipPath id="m"><rect x="9" y="9" width="90" height="90" rx="20"/></clipPath>'
    vb = "9 9 90 90" if crop else "0 0 108 108"
    inner = (f'<rect width="108" height="108" fill="{bg}"/>' if bg else "") + "".join(
        f'<path fill="{c}" d="{d}"/>' for c, d in paths)
    g = f'<g clip-path="url(#m)">{inner}</g>' if mask else inner
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{size}" height="{size}" viewBox="{vb}">'
            f"<defs>{clip}</defs>{g}</svg>")


def main():
    key = (sys.argv[1] if len(sys.argv) > 1 else "AB").upper()
    design = DESIGNS[key]()
    paths, mono_items = (design["paths"], design["mono"]) if isinstance(design, dict) else (design, None)
    root = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
    res = os.path.join(root, "app", "src", "main", "res")
    out = os.path.join(root, "tools", "icon", "out")
    for d in ("drawable", "mipmap-anydpi-v26"):
        os.makedirs(os.path.join(res, d), exist_ok=True)
    os.makedirs(out, exist_ok=True)

    w = lambda p, s: open(p, "w", encoding="utf-8").write(s)
    w(os.path.join(res, "drawable", "ic_launcher_foreground.xml"), vector_xml(paths))
    w(os.path.join(res, "drawable", "ic_launcher_monochrome.xml"), vector_xml(paths, mono=True, mono_items=mono_items))
    w(os.path.join(res, "drawable", "ic_launcher_background.xml"),
      '<?xml version="1.0" encoding="utf-8"?>\n<!-- Generato da tools/icon/make_icon.py -->\n'
      '<shape xmlns:android="http://schemas.android.com/apk/res/android">\n'
      f'    <solid android:color="{PRIMARY}" />\n</shape>\n')
    adaptive = ('<?xml version="1.0" encoding="utf-8"?>\n'
                '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
                '    <background android:drawable="@drawable/ic_launcher_background" />\n'
                '    <foreground android:drawable="@drawable/ic_launcher_foreground" />\n'
                '    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />\n'
                '</adaptive-icon>\n')
    w(os.path.join(res, "mipmap-anydpi-v26", "ic_launcher.xml"), adaptive)
    w(os.path.join(res, "mipmap-anydpi-v26", "ic_launcher_round.xml"), adaptive)

    w(os.path.join(out, "icon_square.svg"), svg(paths, mask="squircle"))
    w(os.path.join(out, "icon_round.svg"), svg(paths, mask="circle"))
    w(os.path.join(out, "icon_full.svg"), svg(paths, crop=False))
    if mono_items:
        w(os.path.join(out, "icon_mono.svg"), svg_mono(mono_items))
    # Icona della pagina web (favicon e intestazione)
    w(os.path.join(root, "web", "icon.svg"), svg(paths, mask="circle", size=96))
    print(f"Icona {key} generata.")


if __name__ == "__main__":
    main()
