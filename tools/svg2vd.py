#!/usr/bin/env python3
"""把设计稿 SVG（纯 <path> + translate/scale/flip 变换）转成 Android VectorDrawable。

设计稿来自 Affinity：只有 M/L/C/Z 绝对路径、实色填充、<g> 上 axis-aligned 的
matrix(a,0,0,d,e,f)。这里把嵌套变换直接烘焙进路径坐标，输出单层 <path> 的
VectorDrawable（相邻同色路径合并，减小体积），不依赖任何第三方库。

    python3 tools/svg2vd.py
"""
import os
import re
import sys
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BRAND = os.path.join(ROOT, "brand")
RES = os.path.join(ROOT, "apk", "src", "res", "drawable")
NS = "{http://www.w3.org/2000/svg}"

NUM = re.compile(r"[-+]?(?:\d*\.\d+|\d+\.?)(?:[eE][-+]?\d+)?")


def mat_mul(m1, m2):
    """先 m2 再 m1：m1 ∘ m2。矩阵 (a, b, c, d, e, f) 表示 x'=a*x+c*y+e, y'=b*x+d*y+f。"""
    a1, b1, c1, d1, e1, f1 = m1
    a2, b2, c2, d2, e2, f2 = m2
    return (
        a1 * a2 + c1 * b2,
        b1 * a2 + d1 * b2,
        a1 * c2 + c1 * d2,
        b1 * c2 + d1 * d2,
        a1 * e2 + c1 * f2 + e1,
        b1 * e2 + d1 * f2 + f1,
    )


def parse_transform(text):
    m = (1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
    if not text:
        return m
    for name, args in re.findall(r"(matrix|translate|scale)\(([^)]*)\)", text):
        v = [float(x) for x in re.split(r"[,\s]+", args.strip()) if x]
        if name == "matrix":
            t = tuple(v)
        elif name == "translate":
            t = (1.0, 0.0, 0.0, 1.0, v[0], v[1] if len(v) > 1 else 0.0)
        elif name == "scale":
            t = (v[0], 0.0, 0.0, v[1] if len(v) > 1 else v[0], 0.0, 0.0)
        else:
            raise ValueError("unsupported transform: " + name)
        m = mat_mul(m, t)
    return m


NAMED = {"white": "#FFFFFFFF", "black": "#FF000000"}


def parse_color(style, fill_attr):
    if style:
        sm = re.search(r"fill\s*:\s*([^;]+)", style)
        if sm:
            val = sm.group(1).strip()
            if val.lower() == "none":
                return None
            if val.lower() in NAMED:
                return NAMED[val.lower()]
            rm = re.match(r"rgb\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*\)", val)
            if rm:
                return "#FF%02X%02X%02X" % tuple(int(x) for x in rm.groups())
            hm = re.match(r"#([0-9a-fA-F]{6})$", val)
            if hm:
                return "#FF" + hm.group(1).upper()
            raise ValueError("unsupported fill: " + val)
    if fill_attr:
        if fill_attr.lower() == "none":
            return None
        rm = re.match(r"rgb\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*\)", fill_attr)
        if rm:
            return "#FF%02X%02X%02X" % tuple(int(x) for x in rm.groups())
        hm = re.match(r"#([0-9a-fA-F]{6})$", fill_attr)
        if hm:
            return "#FF" + hm.group(1).upper()
    return "#FF000000"


def fmt(v):
    s = ("%.2f" % v).rstrip("0").rstrip(".")
    return "0" if s in ("-0", "") else s


def transform_path(d, m):
    """把绝对 M/L/C/Z（以及少见但同样逐对取点的 S/Q/T）路径坐标变换到目标空间。"""
    a, b, c, dd, e, f = m
    tokens = re.findall(r"[A-Za-z]|" + NUM.pattern, d)
    out = []
    i = 0
    cmd = None
    while i < len(tokens):
        tok = tokens[i]
        if tok.isalpha():
            cmd = tok
            out.append(cmd)
            i += 1
            if cmd in "Zz":
                cmd = None
            continue
        if cmd is None:
            raise ValueError("path data without command near token %d" % i)
        if cmd not in "MLCSQTmlcsqt":
            raise ValueError("unsupported path command: " + cmd)
        # 每一对 (x, y) 做仿射；相对指令只变换向量部分
        x = float(tokens[i])
        y = float(tokens[i + 1])
        if cmd.islower():
            out.append("%s,%s" % (fmt(a * x + c * y), fmt(b * x + dd * y)))
        else:
            out.append("%s,%s" % (fmt(a * x + c * y + e), fmt(b * x + dd * y + f)))
        i += 2
    return " ".join(out)


def collect(node, matrix, out):
    for child in node:
        tag = child.tag.replace(NS, "")
        if tag == "g":
            m = mat_mul(matrix, parse_transform(child.get("transform")))
            collect(child, m, out)
        elif tag == "path":
            fill = parse_color(child.get("style"), child.get("fill"))
            if fill is None:
                continue
            m = mat_mul(matrix, parse_transform(child.get("transform")))
            out.append((fill, transform_path(child.get("d"), m)))
        elif tag in ("defs", "title", "desc", "metadata"):
            continue
        else:
            raise ValueError("unsupported svg element: " + tag)


def load(svg_path, extra_matrix=(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)):
    root = ET.parse(svg_path).getroot()
    vb = [float(x) for x in root.get("viewBox").split()]
    paths = []
    collect(root, extra_matrix, paths)
    # 相邻同色合并成一条多子路径
    merged = []
    for fill, data in paths:
        if merged and merged[-1][0] == fill:
            merged[-1][1].append(data)
        else:
            merged.append((fill, [data]))
    return (vb[2], vb[3]), (vb[0], vb[1]), merged


def write_vector(path, vw, vh, width_dp, height_dp, merged, comment):
    lines = [
        '<?xml version="1.0" encoding="utf-8"?>',
        "<!-- %s -->" % comment,
        "<!-- 由 tools/svg2vd.py 从 brand/ 下的设计稿 SVG 生成，请勿手改。 -->",
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
        '    android:width="%sdp"' % fmt(width_dp),
        '    android:height="%sdp"' % fmt(height_dp),
        '    android:viewportWidth="%s"' % fmt(vw),
        '    android:viewportHeight="%s">' % fmt(vh),
    ]
    for fill, datas in merged:
        lines.append("    <path")
        lines.append('        android:fillColor="%s"' % fill)
        lines.append('        android:pathData="%s" />' % " ".join(datas))
    lines.append("</vector>")
    with open(path, "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")
    print("wrote %s (%d paths, %.1f KB)" % (os.path.relpath(path, ROOT), len(merged),
                                             os.path.getsize(path) / 1024.0))


def main():
    os.makedirs(RES, exist_ok=True)
    graphic = os.path.join(BRAND, "hypergesture_graphic.svg")
    text = os.path.join(BRAND, "hypergesture_text.svg")

    # 1) 图形标：原生 175 x 196
    (vw, vh), view, merged = load(graphic)
    write_vector(os.path.join(RES, "logo_graphic.xml"), vw, vh, 70, 70 * vh / vw, merged,
                 "HyperGesture 图形标（16:9 透明底，宽 70dp）")

    # 2) 文字标：图形 + HyperGesture，原生 966 x 196
    (vw, vh), view, merged = load(text)
    write_vector(os.path.join(RES, "logo_wordmark.xml"), vw, vh, 300, 300 * vh / vw, merged,
                 "HyperGesture 带文字图标（透明底，宽 300dp，深色背景需放在浅色底板上）")

    # 3) 自适应图标前景：108 x 108 画布，图形标居中，高 54dp（落在 66dp 安全区内）
    target_h = 54.0
    scale = target_h / 196.0
    target_w = 175.0 * scale
    tx = (108.0 - target_w) / 2.0
    ty = (108.0 - target_h) / 2.0
    extra = (scale, 0.0, 0.0, scale, tx, ty)
    _, view, merged = load(graphic, extra)
    write_vector(os.path.join(RES, "ic_launcher_foreground.xml"), 108, 108, 108, 108, merged,
                 "自适应图标前景：图形标居中（高 54dp / 108dp），白色背景由 ic_launcher_background 提供")


if __name__ == "__main__":
    main()
