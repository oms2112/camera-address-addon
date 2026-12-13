"""Render clearly labeled PC previews from DeliveryProgressFixtures' banner data."""
import argparse
import json
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont


def draw_preview(data, expanded, regular, bold):
    scale = 2
    image = Image.new("RGB", (420 * scale, 852 * scale), "#F3F6F8")
    draw = ImageDraw.Draw(image)

    def coords(box):
        return tuple(round(v * scale) for v in box)

    def text(x, y, label, size, color="#152634", strong=False, anchor="lt"):
        font = ImageFont.truetype(str(bold if strong else regular), size * scale)
        draw.text(coords((x, y)), label, font=font, fill=color, anchor=anchor)

    def rect(box, fill, outline=None, radius=0):
        draw.rounded_rectangle(coords(box), radius=radius * scale, fill=fill,
                               outline=outline, width=scale)

    def line(points, fill, size=1):
        draw.line([coords(point) for point in points], fill=fill, width=size * scale, joint="curve")

    text(210, 19, "PC 화면 시뮬레이션 · 가상 데이터", 13, "#425563", True, "mt")
    rect((10, 45, 410, 841), "#FFFFFF", "#E2E8EE", 22)
    text(28, 62, "12:55", 12, strong=True)
    text(28, 96, "〈", 20, strong=True)
    text(62, 96, "배달완료", 20, strong=True)
    draw.ellipse(coords((365, 98, 377, 110)), outline="#64748B", width=2 * scale)
    line(((375, 108), (382, 115)), "#64748B", 2)
    line(((20, 126), (400, 126)), "#E2E8EE")
    for i, (schedule, remaining) in enumerate((("12~14시", 1), ("13~15시", 24), ("14~16시", 26))):
        x = 24 + i * 125
        rect((x, 141, x + 117, 220), "#EBF3FD" if not i else "#F7F9FB",
             "#8EB2D9" if not i else "#DDE3EA", 10)
        text(x + 9, 151, f"가상 2단지({i + 1})", 12, strong=True)
        text(x + 9, 174, schedule, 12, "#425563")
        text(x + 9, 193, f"{remaining}", 15, strong=True)
    for left, right, label in ((24, 70, "구분"), (75, 145, "전체"), (277, 328, "인수자"), (332, 390, "문 앞 +")):
        rect((left, 228, right, 258), "#F1F4F7", "#E2E8EE", 4)
        text((left + right) / 2, 237, label, 12, anchor="mt")
    for left, right, label in ((24, 70, "구역"), (75, 120, "수동"), (132, 258, "2026.11.19"), (292, 390, "일반정렬")):
        rect((left, 268, right, 299), "#F1F4F7", "#E2E8EE", 4)
        text((left + right) / 2, 277, label, 12, anchor="mt")
    for i in range(8):
        y = 332 + 50 * i
        line(((25, y + 43), (395, y + 43)), "#E8EEF2")
        rect((27, y + 6, 42, y + 21), "#FFFFFF", "#BDCAD4", 3)
        text(53, y + 4, f"가상 배송지 {i + 1:02d}", 13, "#4B6374", True)
        text(53, y + 25, "배송 목록", 11, "#758592")
    rect((17, 750, 403, 826), "#FFFFFF")
    line(((20, 751), (400, 751)), "#DDE3EA")
    for i, label in enumerate(("사진/서명", "스캔", "전송")):
        x = 24 + i * 125
        rect((x, 766, x + 117, 815), "#F1F4F7", "#DDE3EA", 8)
        text(x + 58, 783, label, 14, strong=True, anchor="mt")
    width = 326 if expanded else 146
    zone_line = data.get("zoneLine", "")
    progress = data.get("zoneProgress")
    schedule = data.get("schedule", "")
    extra = (23 if zone_line else 0) + (30 if progress is not None else 0) + (20 if schedule else 0)
    height = 48 + (22 * len(data["details"]) + 12 + extra if expanded else 0)
    right, top = 393, 305
    left = right - width
    shadow = Image.new("RGBA", image.size)
    shadow_draw = ImageDraw.Draw(shadow)
    shadow_draw.rounded_rectangle(coords((left + 1, top + 3, right + 2, top + height + 4)), 16 * scale, fill=(21, 38, 52, 27))
    shadow_draw.rounded_rectangle(coords((left, top, right, top + height)), 16 * scale,
                                  fill=(255, 255, 255, 238), outline=(221, 227, 234, 255), width=scale)
    image.paste(shadow, (0, 0), shadow)
    if not expanded:
        gauge = coords((left + 13, top + 15, left + 31, top + 33))
        draw.ellipse(gauge, outline="#D6E0E6", width=2 * scale)
        if data.get("gauge") is not None:
            draw.arc(gauge, -90, -90 + 360 * data["gauge"], fill="#C8202C", width=2 * scale)
    text(left + (12 if expanded else 39), top + 16, "배송 진행" if expanded else data["compact"], 14, strong=True)
    d = -1 if expanded else 1
    line(((right - 23, top + 23), (right - 18, top + 23 + d * 4), (right - 13, top + 23)), "#152634", 2)
    if expanded:
        y = top + 48
        if zone_line:
            text(left + 14, y, zone_line, 15, strong=True)
            y += 23
        if progress is not None:
            x0, x1 = left + 14, right - 14
            rect((x0, y, x1, y + 24), "#E1E6EB", radius=6)
            rect((x0, y, x0 + (x1 - x0) * progress, y + 24), "#C8202C", radius=6)
            text(x0 + 7, y + 5, data["progressLabel"], 12, "#FFFFFF" if progress >= .65 else "#152634", True)
            y += 30
        if schedule:
            text(left + 14, y, "배달예정 " + schedule, 12, "#425563")
            y += 20
        for i, label in enumerate(data["details"]):
            text(left + 14, y + i * 22, label, 13, "#425563")
    return image


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("data", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--regular", type=Path, default=Path("C:/Windows/Fonts/malgun.ttf"))
    parser.add_argument("--bold", type=Path, default=Path("C:/Windows/Fonts/malgunbd.ttf"))
    args = parser.parse_args()
    data = json.loads(args.data.read_text(encoding="utf-8"))
    args.output.mkdir(parents=True, exist_ok=True)
    for name, expanded in (("collapsed", False), ("expanded", True)):
        draw_preview(data, expanded, args.regular, args.bold).save(args.output / f"delivery-progress-{name}-pc.png")


if __name__ == "__main__":
    main()
