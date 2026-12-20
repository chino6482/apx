# -*- coding: utf-8 -*-
"""Icono de la app Android JecAgent.

Marca: la J del icono oficial de JEC Global (misma geometria del sitio, trazo redondo)
+ chispa cian de 4 puntas = "agente IA". Regla de casa: letras en blanco, el acento solo en el punto.
Fondo noche con halo.

Genera en esta carpeta:
  jecagent-icon-1024.png                    icono completo (fondo + marca)
  jecagent-adaptive-foreground-1024.png     capa foreground del icono adaptativo (marca, transparente)
  jecagent-icon-1024.svg                    fuente vectorial del icono completo
  jecagent-adaptive-foreground-1024.svg     fuente vectorial del foreground
  preview.png                               vista enmascarada circulo + squircle a 192 px

La marca se encaja en la circunferencia segura de 66dp/108dp del icono adaptativo
(radio 312,9 px sobre 1024) usando la circunferencia minima que la contiene: radio final 300 px.
"""
import math, os, subprocess
from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
INK = r"C:\Program Files\Inkscape\bin\inkscape.com"

# ---- tokens (identidad JEC Global: streamlike\clips-finales\brand\jec-global\README.md)
NOCHE = "#07090E"
CIAN = "#00F0FF"
CIAN_PROF = "#00A5C8"
BLANCO = "#FFFFFF"
FONDO_ADAPTATIVO = "#0A1622"
HALO = "#14405E"

# ---- geometria oficial de la J (icono del sitio) y medidas del trazado con pluma redonda 64
J_PATH = "M281.6 113 V 317 A 84.5 84.5 0 0 1 196.6 317"
J_SW = 64
J_ALTO = 320.5   # 518 - 197.5
J_ANCHO = 181.0  # 344.5 - 163.5
J_X0 = 163.5
J_Y0 = 197.5

# ---- composicion base (antes de encajar): J de 480 de alto, chispa R=92, luz de 30
HJ, R_CHISPA, GAP = 480.0, 92.0, 30.0
SAFE_R = 66.0 / 108.0 * 1024 / 2      # 312.89 px
RADIO_FINAL = 300.0                    # radio de la circunferencia minima de tinta


def spark_d(cx, cy, R):
    k = 0.34
    return (f"M {cx:.2f} {cy-R:.2f} "
            f"C {cx+0.09*R:.2f} {cy-k*R:.2f} {cx+k*R:.2f} {cy-0.09*R:.2f} {cx+R:.2f} {cy:.2f} "
            f"C {cx+k*R:.2f} {cy+0.09*R:.2f} {cx+0.09*R:.2f} {cy+k*R:.2f} {cx:.2f} {cy+R:.2f} "
            f"C {cx-0.09*R:.2f} {cy+k*R:.2f} {cx-k*R:.2f} {cy+0.09*R:.2f} {cx-R:.2f} {cy:.2f} "
            f"C {cx-k*R:.2f} {cy-0.09*R:.2f} {cx-0.09*R:.2f} {cy-k*R:.2f} {cx:.2f} {cy-R:.2f} Z")


def mark(color_j, color_chispa):
    k = HJ / J_ALTO
    wj = J_ANCHO * k
    w = wj + GAP + 2 * R_CHISPA
    x0 = 512 - w / 2
    y0 = 512 - HJ / 2
    tx = x0 - J_X0 * k
    ty = y0 - J_Y0 * k
    g = (f'<g transform="translate({tx:.2f} {ty:.2f}) scale({k:.4f})">'
         f'<path d="{J_PATH}" fill="none" stroke="{color_j}" stroke-width="{J_SW}" '
         f'stroke-linecap="round" stroke-linejoin="round"/></g>')
    g += f'<path d="{spark_d(x0 + wj + GAP + R_CHISPA, y0 + R_CHISPA, R_CHISPA)}" fill="{color_chispa}"/>'
    return g


def defs():
    return ('<defs>'
            '<radialGradient id="halo" cx="512" cy="512" r="620" gradientUnits="userSpaceOnUse">'
            f'<stop offset="0" stop-color="{HALO}"/><stop offset="0.55" stop-color="#0C1E2E"/>'
            f'<stop offset="1" stop-color="{FONDO_ADAPTATIVO}"/></radialGradient>'
            '<linearGradient id="cian" x1="0" y1="0" x2="0" y2="1">'
            f'<stop offset="0" stop-color="{CIAN}"/><stop offset="1" stop-color="{CIAN_PROF}"/></linearGradient>'
            '</defs>')


def svg(body, fondo=True):
    b = '<rect width="1024" height="1024" fill="url(#halo)"/>' if fondo else ""
    return ('<?xml version="1.0" encoding="UTF-8"?>\n'
            '<svg xmlns="http://www.w3.org/2000/svg" width="1024" height="1024" viewBox="0 0 1024 1024">'
            '<title>JecAgent</title>'
            f'{defs()}{b}{body}</svg>')


def inkscape(src, dst_png, w=1024, dst_svg=None):
    tmp = os.path.join(HERE, "_tmp.svg")
    open(tmp, "w", encoding="utf-8").write(src)
    subprocess.run([INK, "--export-type=png", f"--export-filename={dst_png}", "--export-background-opacity=0",
                    "-w", str(w), "-h", str(w), tmp], check=True, capture_output=True)
    os.remove(tmp)
    if dst_svg:
        open(dst_svg, "w", encoding="utf-8").write(src)


def ink_points(png):
    im = Image.open(png).convert("RGBA")
    px = im.split()[3].load()
    return [(x + 0.5, y + 0.5) for y in range(1024) for x in range(1024) if px[x, y] > 100]


def mec(pts, iters=600):
    """Badoiu-Clarkson: aproxima la circunferencia minima que contiene los puntos."""
    cx, cy = 512.0, 512.0
    for i in range(1, iters + 1):
        far = max(pts, key=lambda p: (p[0] - cx) ** 2 + (p[1] - cy) ** 2)
        cx += (far[0] - cx) / (i + 1)
        cy += (far[1] - cy) / (i + 1)
    return cx, cy, max(math.hypot(p[0] - cx, p[1] - cy) for p in pts)


def fit_transform():
    """Mide la marca y devuelve (transformacion, datos)."""
    probe = os.path.join(HERE, "_probe.png")
    inkscape(svg(mark("#000000", "#000000"), fondo=False), probe)
    cx, cy, r = mec(ink_points(probe))
    os.remove(probe)
    f = RADIO_FINAL / r
    t = (f'<g transform="translate(512 512) scale({f:.5f}) translate({-cx:.2f} {-cy:.2f})">'
         f'{{inner}}</g>')
    return t, dict(mec_cx=cx, mec_cy=cy, mec_r=r, factor=f)


def superellipse_mask(size, n=4.0, ss=4):
    S = size * ss
    im = Image.new("L", (S, S), 0)
    c = (S - 1) / 2.0
    a = S / 2.0
    pts = []
    for i in range(720):
        t = 2 * math.pi * i / 720
        ct, st = math.cos(t), math.sin(t)
        pts.append((c + a * math.copysign(abs(ct) ** (2.0 / n), ct),
                    c + a * math.copysign(abs(st) ** (2.0 / n), st)))
    ImageDraw.Draw(im).polygon(pts, fill=255)
    return im.resize((size, size), Image.LANCZOS)


def circle_mask(size, ss=4):
    S = size * ss
    im = Image.new("L", (S, S), 0)
    ImageDraw.Draw(im).ellipse((0, 0, S - 1, S - 1), fill=255)
    return im.resize((size, size), Image.LANCZOS)


def main():
    t, info = fit_transform()
    inner = mark(BLANCO, "url(#cian)")

    # 1) foreground del icono adaptativo: marca sobre transparente
    inkscape(svg(t.format(inner=inner), fondo=False),
             os.path.join(HERE, "jecagent-adaptive-foreground-1024.png"),
             dst_svg=os.path.join(HERE, "jecagent-adaptive-foreground-1024.svg"))

    # 2) icono completo: fondo con halo + marca
    inkscape(svg(t.format(inner=inner), fondo=True),
             os.path.join(HERE, "jecagent-icon-1024.png"),
             dst_svg=os.path.join(HERE, "jecagent-icon-1024.svg"))

    # 3) preview enmascarada: el sistema muestra 72/108 del lienzo (66,7 %)
    full = Image.open(os.path.join(HERE, "jecagent-icon-1024.png")).convert("RGBA")
    vis = int(round(1024 * 72 / 108))
    off = (1024 - vis) // 2
    crop = full.crop((off, off, off + vis, off + vis))

    base = crop.resize((192, 192), Image.LANCZOS).convert("RGB")
    M, G = 56, 56
    sheet = Image.new("RGB", (M * 2 + G + 192 * 2, M * 2 + 192), "#20242B")
    sheet.paste(base, (M, M), circle_mask(192, 4))
    sheet.paste(base, (M + 192 + G, M), superellipse_mask(192, 4.0, 4))
    sheet.save(os.path.join(HERE, "preview.png"))

    print("encaje:", {k: round(v, 2) for k, v in info.items()},
          "| J final alto =", round(HJ * info["factor"]), "px | chispa R =", round(R_CHISPA * info["factor"]),
          "px | radio seguro =", round(SAFE_R, 1), "px")


if __name__ == "__main__":
    main()
