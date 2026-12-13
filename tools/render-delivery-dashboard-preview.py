"""Render labeled PC layout previews using the dashboard fixture output, not device screenshots."""
import argparse
import calendar
import json
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont


W = 380
BG, WHITE, INK, MUTED, TONE, BLUE = "#F2F5F7", "#FFFFFF", "#152634", "#64748B", "#EAF0F5", "#2563EB"
OUTLINE, WARNING = "#DEE6EC", "#985921"


class Preview:
    def __init__(self, fonts, font_scale=1.0):
        self.fonts = fonts
        self.scale = font_scale
        self.image = Image.new("RGB", (W * 2, 6200), BG)
        self.draw = ImageDraw.Draw(self.image)

    def font(self, size, bold=False):
        return ImageFont.truetype(str(self.fonts[bool(bold)]), round(size * self.scale * 2))

    def rect(self, x, y, width, height, fill=WHITE, outline=None, radius=12):
        self.draw.rounded_rectangle(tuple(round(v * 2) for v in (x, y, x + width, y + height)),
                                    radius=radius * 2, fill=fill, outline=outline, width=2)

    def rule(self, x, y, width):
        self.draw.line((x * 2, y * 2, (x + width) * 2, y * 2), fill=OUTLINE, width=2)

    def stroke(self, points, color=BLUE):
        self.draw.line([(round(x*2),round(y*2)) for x,y in points], fill=color, width=3, joint="curve")

    def glyph(self, key, x, y, size):
        def path(*points):
            self.stroke([(x+size*px,y+size*py) for px,py in points])
        def rounded(left,top,right,bottom):
            self.draw.ellipse(tuple(round(v*2) for v in (x+left*size,y+top*size,x+right*size,y+bottom*size)),
                              outline=BLUE,width=3)
        if key == "pin":
            path((.16,.48),(.14,.30),(.23,.12),(.49,.04),(.74,.13),(.86,.31),(.83,.50),(.50,.96),(.16,.48))
            rounded(.36,.21,.63,.48)
        elif key == "note":
            path((.12,.07),(.74,.07),(.88,.22),(.88,.89),(.12,.89),(.12,.07))
            path((.28,.39),(.71,.39))
            path((.28,.63),(.62,.63))
        elif key == "warning":
            path((.50,.07),(.95,.85),(.05,.85),(.50,.07))
            path((.50,.34),(.50,.56))
            path((.50,.69),(.50,.73))
        elif key == "box":
            path((.1,.26),(.5,.07),(.9,.26),(.9,.71),(.5,.9),(.1,.71),(.1,.26),(.5,.45),(.9,.26))
            path((.5,.45),(.5,.89))
        elif key in ("camera","photo"):
            path((.06,.28),(.29,.28),(.37,.14),(.66,.14),(.76,.28),(.93,.28),(.93,.82),(.06,.82),(.06,.28))
            rounded(.35,.34,.66,.67)
        elif key == "scan":
            path((.33,.12),(.12,.12),(.12,.40))
            path((.69,.12),(.89,.12),(.89,.40))
            path((.89,.63),(.89,.89),(.65,.89))
            path((.33,.89),(.12,.89),(.12,.64))
            path((.13,.51),(.87,.51))
        else:
            self.draw.arc((round(x*2),round(y*2),round((x+size)*2),round((y+size)*2)),145,395,fill=BLUE,width=3)
            path((.50,.52),(.77,.23))

    def wrap(self, content, width, font):
        if width <= 0:
            raise ValueError("Text area must have positive width")
        out = []
        for para in content.split("\n"):
            line = ""
            for word in para.split():
                joined = f"{line} {word}" if line else word
                if font.getlength(joined) <= 2 * width:
                    line = joined
                    continue
                if line:
                    out.append(line)
                    line = ""
                for char in word:
                    if line and font.getlength(line + char) > 2 * width:
                        out.append(line)
                        line = ""
                    line += char
            out.append(line)
        return out

    def text(self, x, y, width, content, size, bold=False, color=INK, align="left", draw=True):
        font = self.font(size, bold)
        line_height = font.getmetrics()[0] + font.getmetrics()[1] + 3
        lines = self.wrap(content, width, font)
        for i, line in enumerate(lines):
            length = font.getlength(line)
            assert length <= 2 * width + 1
            at = 0 if align == "left" else (width*2 - length) / (2 if align == "center" else 1)
            if draw:
                self.draw.text((round(x*2+at), round(y*2 + i*line_height)), line, font=font, fill=color, anchor="lt")
        return (line_height * len(lines) + 1) // 2

    def banner(self, title, active=None):
        self.text(16, 12, W-32, "가상 데이터 · PC 미리보기", 12, True, MUTED)
        head = 40 if self.scale == 1 else 54
        if active is not None:
            self.draw.line((52, (head+5)*2, 36, (head+13)*2, 52, (head+21)*2), fill=INK, width=4)
        h = self.text(47 if active is not None else 16, head, W-60, title, 22, True)
        y = head + max(h, 42)
        if active is None:
            return y
        labels = ("오늘 배송", "배송 기록")
        cell = (W - 38) // 2
        height = max(48, max(self.text(0, 0, cell-14, label, 15, True, draw=False) for label in labels) + 12)
        for i, label in enumerate(labels):
            x = 16 + (cell+6)*i
            self.rect(x, y, cell, height, INK if i == active else TONE)
            self.text(x+7, y+6, cell-14, label, 15, True, WHITE if i == active else INK, "center")
        return y + height + 12

    def metrics(self, y, values):
        cell = (W - 68) // 3
        names = ("완료 건수", "실제 배송 시간", "시간당 평균")
        label_h = max(self.text(0,0,cell-12,name,12,draw=False) for name in names)
        height = label_h + max(self.text(0,0,cell-12,v,16,True,draw=False) for v in values) + 14
        for i,(name,value) in enumerate(zip(names,values)):
            x = 28 + (cell+5)*i
            self.rect(x, y, cell, height, TONE, radius=8)
            self.text(x+6, y+6, cell-12, name, 12, color=MUTED)
            self.text(x+6, y+label_h+7, cell-12, value, 16, True)
        return y + height + 7

    def detail(self, y, values, today=False, partial=False, comparison=None):
        top = y
        y += 11
        if not today:
            y += self.text(28,y,W-56,values["date"]+(" · 부분 기록" if partial else ""),16,True)+4
        metric_y = y
        y = self.metrics(y, values["values"])
        pairs = ("첫 배송 시각","마지막 배송 시각","휴식 시간")
        placements = []
        for label,value in zip(pairs,values["times"]):
            placements.append((y,label,value))
            y += max(self.text(0,0,172,label,14,draw=False), self.text(0,0,143,value,14,draw=False))+6
        bottom = y
        arrow_y = y
        if today:
            bottom += self.text(0,0,W-56,values["status"],14,True,draw=False)+12
            if values["action"]:
                bottom += max(48,self.text(0,0,W-72,values["action"],15,True,draw=False)+14)+4
        elif comparison:
            bottom += self.text(0,0,W-56,"출발·완료 비교",14,True,draw=False)+12
            for label in comparison:
                bottom += self.text(0,0,W-56,label,13,draw=False)+5
        self.rect(16,top,W-32,bottom-top+4,WHITE,OUTLINE)
        if not today:
            self.text(28,top+11,W-56,values["date"]+(" · 부분 기록" if partial else ""),16,True)
        self.metrics(metric_y, values["values"])
        for yy,label,value in placements:
            self.text(28,yy,172,label,14)
            self.text(W-171,yy,143,value,14,align="right")
        if today:
            self.rule(28,arrow_y,W-56)
            y = arrow_y+8+self.text(28,arrow_y+8,W-56,values["status"],14,True)
            label = values["action"]
            if label:
                h = max(48,self.text(0,0,W-72,label,15,True,draw=False)+14)
                self.rect(28,y+1,W-56,h,INK if label=="재개" else TONE)
                self.text(35,y+9,W-70,label,15,True,WHITE if label=="재개" else INK,"center")
        elif comparison:
            self.rule(28,arrow_y,W-56)
            y = arrow_y+7+self.text(28,arrow_y+7,W-56,"출발·완료 비교",14,True)+5
            for label in comparison:
                y += self.text(28,y,W-56,label,13,color=MUTED)+5
        return bottom + 14

    def full_page(self, y):
        if y * 2 >= self.image.height:
            raise ValueError("Preview contents spill out of the canvas")
        return self.image.crop((0,0,W*2,round((y+13)*2)))

    def main(self):
        y = self.banner("롯데택배 플러스")
        self.rect(16,y,W-32,91,INK)
        self.text(30,y+15,W-60,"서비스 상태",15,True,WHITE)
        self.text(30,y+47,W-60,"롯데택배 플러스 켜짐",18,True,WHITE)
        y += 104
        self.rect(16,y,W-32,186,WHITE,OUTLINE)
        self.text(28,y+12,W-56,"배송 관리",18,True)
        cell = (W-68)//3
        for i,label in enumerate(("주소 등록","배송 메모","오류 내역","택배 접수","오늘 배송")):
            x = 28 + i%3*(cell+6)
            yy = y+46 + i//3*63
            mid = x+cell/2
            self.rect(mid-17,yy,34,34,"#EAF2FF",radius=9)
            self.glyph(("pin","note","warning","box","gauge")[i],mid-9,yy+7,18)
            self.text(x,yy+38,cell,label,14,align="center")
        y += 198
        self.rect(16,y,W-32,242,WHITE,OUTLINE)
        self.text(28,y+12,W-56,"기능 설정",18,True)
        for i,(label,state) in enumerate((("배송 진행 배너","켜짐"),("카메라와 주소 안내","일부 켜짐"),
                                         ("집배달예정 스캔","꺼짐"),("주소 사진 저장","꺼짐"))):
            row = y+44+45*i
            if i: self.rule(28,row-2,W-56)
            self.rect(31,row+12,19,19,"#EAF2FF",radius=6)
            self.glyph(("gauge","camera","scan","photo")[i],34,row+15,13)
            self.text(61,row+14,172,label,15,True)
            self.rect(249,row+10,83,28,"#E4F2E9" if i < 2 else TONE,radius=10)
            self.text(255,row+16,71,state,12,True,INK,"center")
            self.draw.line((679,(row+21)*2,687,(row+26)*2,695,(row+21)*2),fill=MUTED,width=3)
        return self.full_page(y + 245)

    def history(self, data):
        y = self.banner("배송 현황",1)
        c = (W-62)//2
        self.rect(16,y,W-32,95,WHITE,OUTLINE)
        for i,name in enumerate(("이번 주","이번 달")):
            p = data["periods"][i]
            x = 28 + i*(c+6)
            self.rect(x,y+10,c,65,TONE,radius=10)
            self.text(x+6,y+14,c-12,name,14,True)
            self.text(x+6,y+33,c-12,p["completed"],17,True)
            self.text(x+6,y+56,c-12,"평균 "+p["rate"],12,color=MUTED)
        self.text(28,y+79,W-56,"확인된 기록 기준",12,color=MUTED)
        y += 105
        weeks = calendar.Calendar(firstweekday=6).monthdayscalendar(2026,12)
        self.rect(16,y,W-32,74+39*len(weeks),WHITE,OUTLINE)
        self.text(28,y+11,48,"〈",17,True,align="center")
        self.text(76,y+11,W-152,"2026년 12월",17,True,align="center")
        self.text(W-76,y+11,48,"〉",17,True,MUTED,"center")
        c = (W-56)/7
        for i,day in enumerate("일월화수목금토"):
            self.text(28+c*i,y+40,c,day,12,color=MUTED,align="center")
        for row,week in enumerate(weeks):
            for col,day in enumerate(week):
                if day:
                    x = 28+c*col
                    yy = y+56+39*row
                    if day == 12:
                        self.rect(x+2,yy,c-4,36,INK,radius=9)
                    self.text(x,yy+4,c,str(day),14,day==12,WHITE if day==12 else INK,"center")
                    if day in (1,8,12,13):
                        dot = (round((x+c/2-2)*2),round((yy+25)*2),
                               round((x+c/2+2)*2),round((yy+29)*2))
                        self.draw.ellipse(dot, fill=WHITE if day==12 else BLUE if day!=13 else None,
                                          outline=WARNING if day==13 else None,width=2)
        self.text(28,y+56+39*len(weeks),W-56,"● 배송 기록   ○ 부분 기록",12,color=MUTED)
        y += 84+39*len(weeks)
        y = self.detail(y,data["finished"],comparison=data["comparison"])
        self.rect(16,y,W-32,50,WHITE,OUTLINE)
        self.text(28,y+14,W-78,"요일별 통계",16,True)
        self.stroke(((W-44,y+21),(W-37,y+26),(W-30,y+21)),MUTED)
        return self.full_page(y+53)

    def weekday_view(self,data):
        y = self.banner("배송 현황",1)
        self.text(16,y,W-32,"요일별 통계 · 최근 4주",17,True)
        y += 29
        for item in data["weekdays"]:
            lines = [(item["title"],14,True,INK),(item["volume"]+" · "+item["speed"],13,False,INK),
                     (item["basis"],12,False,MUTED)]
            if item["partial"]:
                lines.append((item["partial"],12,False,MUTED))
            heights=[self.text(0,0,W-56,s,n,b,draw=False)+4 for s,n,b,_ in lines]
            self.rect(16,y,W-32,14+sum(heights),WHITE,OUTLINE)
            y += 7
            for (s,n,b,c),height in zip(lines,heights):
                self.text(28,y,W-56,s,n,b,c)
                y += height
            y += 13
        return self.full_page(y)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("data", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--regular", type=Path, default=Path("C:/Windows/Fonts/malgun.ttf"))
    parser.add_argument("--bold", type=Path, default=Path("C:/Windows/Fonts/malgunbd.ttf"))
    args = parser.parse_args()
    data = json.loads(args.data.read_text(encoding="utf-8"))
    fonts = (args.regular,args.bold)
    args.output.mkdir(parents=True,exist_ok=True)
    Preview(fonts).main().save(args.output/"delivery-main-pc.png")
    today = Preview(fonts)
    y = today.banner("배송 현황",0)
    today.full_page(today.detail(y,data["today"],today=True)).save(args.output/"delivery-today-pc.png")
    Preview(fonts).history(data).save(args.output/"delivery-history-pc.png")
    Preview(fonts).weekday_view(data).save(args.output/"delivery-weekdays-pc.png")
    panels = []
    for title,key in (("배송 감지 대기","waiting"),("배송 중","today"),("휴식 중","resting"),
                      ("기록 없음","empty"),("부분 기록","partial"),("출발·완료 비교","finished")):
        panel = Preview(fonts,2.0)
        y = 52 + panel.text(16,48,W-32,title,15,True)
        if key == "empty":
            h = panel.text(28,y+10,W-56,data["empty"],15,color=MUTED,draw=False)
            panel.rect(16,y,W-32,h+20,WHITE,OUTLINE)
            panel.text(28,y+10,W-56,data["empty"],15,color=MUTED)
            y += h+20
        else:
            y = panel.detail(y,data[key],today=key in ("waiting","today","resting"),
                             partial=key=="partial",comparison=data["comparison"] if key=="finished" else None)
        panels.append(panel.full_page(y))
    rows = [max(panel.height for panel in panels[i:i+3]) for i in (0,3)]
    sheet = Image.new("RGB",(W*2*3,70+sum(rows)),BG)
    ImageDraw.Draw(sheet).text((31,19),"가상 데이터 · 글자 크기 200% PC 미리보기",
                              font=ImageFont.truetype(str(fonts[1]),32),fill=MUTED)
    for i,panel in enumerate(panels):
        sheet.paste(panel,(i%3*W*2,70 if i<3 else 70+rows[0]))
    sheet.save(args.output/"delivery-large-text-states-pc.png")


if __name__ == "__main__":
    main()
