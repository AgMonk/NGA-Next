import os, math
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ICON = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(ICON, "out")
os.makedirs(OUT, exist_ok=True)

BG = (23, 56, 46)
AMBER = (224, 162, 75)

m = Image.open(os.path.join(ICON, "master.png")).convert("RGB")
W, H = m.size
S = min(W, H)
m = m.crop(((W - S) // 2, (H - S) // 2, (W + S) // 2, (H + S) // 2))

lum = m.convert("L")
alpha = lum.point(lambda v: 0 if v <= 96 else 255 if v >= 122 else int((v - 96) * 255 / 26))
alpha = alpha.filter(ImageFilter.GaussianBlur(0.6))
mark = m.convert("RGBA")
mark.putalpha(alpha)
mark = mark.crop(alpha.getbbox())

RADIUS = 0.288


def make_layer(px, debug=False, dx_norm=-0.012):
    canvas = Image.new("RGBA", (px, px), (0, 0, 0, 0))
    half = math.hypot(mark.size[0], mark.size[1]) / 2
    k = RADIUS * px / half
    w = max(1, int(round(mark.size[0] * k)))
    h = max(1, int(round(mark.size[1] * k)))
    im = mark.resize((w, h), Image.LANCZOS)
    x = (px - w) // 2 + int(dx_norm * px)
    y = (px - h) // 2
    canvas.paste(im, (x, y), im)
    if debug:
        d = ImageDraw.Draw(canvas)
        r = 0.042 * px
        cx, cy = 0.5 * px + int(dx_norm * px), (0.5 + 0.225) * px
        d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=AMBER + (255,))
    return canvas


DENS = {"mdpi": 1.0, "hdpi": 1.5, "xhdpi": 2.0, "xxhdpi": 3.0, "xxxhdpi": 4.0}
for name, scale in DENS.items():
    px = int(108 * scale)
    for sub, debug in ((os.path.join(OUT, "main"), False), (os.path.join(OUT, "debug"), True)):
        d = os.path.join(sub, "mipmap-" + name)
        os.makedirs(d, exist_ok=True)
        layer = make_layer(px, debug)
        layer.save(os.path.join(d, "ic_launcher_foreground.png"))
        mono = Image.new("RGBA", layer.size, (255, 255, 255, 0))
        mono.putalpha(layer.getchannel("A"))
        mono.save(os.path.join(d, "ic_launcher_monochrome.png"))


def masked(px_view, kind, debug=False):
    px = int(px_view * 108 / 72)
    layer = make_layer(px, debug)
    base = Image.new("RGB", (px, px), BG)
    base.paste(layer, (0, 0), layer)
    off = (px - px_view) // 2
    view = base.crop((off, off, off + px_view, off + px_view))
    mask = Image.new("L", (px_view, px_view), 0)
    d = ImageDraw.Draw(mask)
    if kind == "circle":
        d.ellipse([0, 0, px_view - 1, px_view - 1], fill=255)
    elif kind == "squircle":
        d.rounded_rectangle([0, 0, px_view - 1, px_view - 1], radius=int(px_view * 0.28), fill=255)
    else:
        d.rounded_rectangle([0, 0, px_view - 1, px_view - 1], radius=int(px_view * 0.16), fill=255)
    return view, mask


FONT = ImageFont.truetype("C:/Windows/Fonts/msyh.ttc", 20)
FONT_S = ImageFont.truetype("C:/Windows/Fonts/msyh.ttc", 16)

sheet = Image.new("RGB", (1340, 980), (16, 17, 19))
sd = ImageDraw.Draw(sheet)
tile = 330
for i, (kind, label) in enumerate([("circle", "圆形遮罩（Pixel 默认）"), ("squircle", "圆角方"), ("plain", "圆角矩形")]):
    x = 40 + i * 430
    view, mask = masked(tile, kind)
    sheet.paste(view, (x, 100), mask)
    sd.text((x, 62), label, fill=(215, 215, 215), font=FONT_S)

sd.text((40, 500), "实际显示尺寸", fill=(215, 215, 215), font=FONT)
x = 40
for px in (192, 144, 96, 72, 48):
    view, mask = masked(px, "squircle")
    sheet.paste(view, (x, 540), mask)
    sd.text((x, 540 + px + 8), f"{px}px", fill=(150, 150, 150), font=FONT_S)
    x += px + 36

# mono + debug previews
mono = make_layer(150).getchannel("A")
monoimg = Image.new("RGB", (150, 150), (236, 238, 234))
monoimg.paste(Image.new("RGB", (150, 150), BG), (0, 0), mono)
sheet.paste(monoimg, (1000, 540))
sd.text((1000, 700), "单色层（Android 13 主题图标）", fill=(150, 150, 150), font=FONT_S)

view, mask = masked(150, "squircle", debug=True)
sheet.paste(view, (400, 760), mask)
sd.text((400, 918), "debug 角标版（同设计 + 底部琥珀点）", fill=(150, 150, 150), font=FONT_S)
sheet.save(os.path.join(ICON, "preview.png"))
print("ok")