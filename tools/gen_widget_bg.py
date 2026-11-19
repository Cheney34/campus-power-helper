#!/usr/bin/env python3
# 生成小部件背景 drawable：wg_{d|l}{0,5,...,100}.xml
# 透明度按 f = alpha/100 线性缩放到填充色与描边上，alpha=0 时连描边一起消失（真·全透明）
import os

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "src/res/drawable")

THEMES = {
    "d": dict(name="深色", colors=["2A2A2E", "1B1B1E", "211812"], stroke="FFFFFF", stroke_a=0x1A),
    "l": dict(name="浅色", colors=["FFFFFF", "FDFBF9", "FFF8F2"], stroke="000000", stroke_a=0x14),
}


def mix(hex_rgb, f):
    a = round(255 * f)
    return "#%02X%s" % (a, hex_rgb.upper())


def main():
    steps = list(range(100, -1, -5))
    for key, t in THEMES.items():
        for s in steps:
            f = s / 100.0
            cols = [mix(c, f) for c in t["colors"]]
            stroke_a = round(t["stroke_a"] * f)
            path = os.path.join(OUT, "wg_%s%d.xml" % (key, s))
            body = """<?xml version="1.0" encoding="utf-8"?>
<!-- 小部件背景：{n} · 不透明度 {p}%{zero} -->
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <corners android:radius="22dp" />
    <gradient
        android:angle="315"
        android:startColor="{c0}"
        android:centerColor="{c1}"
        android:endColor="{c2}"
        android:type="linear" />
    <stroke android:width="1dp" android:color="#{sa:02X}{sc}" />
</shape>
""".format(n=t["name"], p=s, zero="（全透明，无底无边框）" if s == 0 else "",
           c0=cols[0], c1=cols[1], c2=cols[2], sa=stroke_a, sc=t["stroke"])
            with open(path, "w", encoding="utf-8") as fp:
                fp.write(body)
    # 清掉旧档位（只保留新生成的）
    keep = {"wg_%s%d.xml" % (k, s) for k in THEMES for s in steps}
    for fn in os.listdir(OUT):
        if fn.startswith("wg_") and fn not in keep:
            os.remove(os.path.join(OUT, fn))
    print("generated", len(keep), "bg drawables")


if __name__ == "__main__":
    main()
