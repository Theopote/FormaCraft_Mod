"""Draw the ChineseHallVisualTest export (-Dformacraft.supportSections=build/support16.txt)."""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

paper, ink = "#faf8f2", "#1b3442"
palette = {"dark_oak_log":"#884631", "dark_oak_planks":"#ba8046", "deepslate_tiles":"#304c5d",
           "deepslate_brick_stairs":"#304c5d", "green_terracotta":"#508976",
           "spruce_stairs":"#986034", "stone_bricks":"#a4a69e"}
beam = "#267775"
image=Image.new("RGB",(1440,1650),paper)
draw=ImageDraw.Draw(image)


def label(x,y,text,size=25,color=ink):
    font=ImageFont.truetype("msyhbd.ttc" if size>=30 else "msyh.ttc",size)
    draw.text((x,y),text,fill=color,font=font)


label(70,35,"FORMACRAFT    /    16      木构支承检查",23)
label(68,80,"庑殿顶厅堂  ·  穿过内柱的进深剖面",44)
label(70,155,"面阔 25 格，进深 15 格。剖切位置为局部 X = 7，左侧为前檐。每格代表一个方块。")
for col,title in enumerate(["关闭梁架  ·  柱头直接承托","开启梁架  ·  柱头接梁"]):
    label(195+col*650,232,title,31)
for row in range(2):
    base=865+row*625
    label(66,base-540,["单","重"][row],32)
    label(66,base-497,"檐",32)
    for left in [159,809]:
        for i in range(21):
            draw.line((left,base-i*27,left+19*27,base-i*27),fill="#e5e1d6")
        for i in range(20):
            draw.line((left+27*i,base-540,left+27*i,base),fill="#e5e1d6")
        draw.line((left,base,left+19*27,base),fill=ink,width=2)

for line in Path("build/support16.txt").read_text(encoding="utf8").splitlines():
    tier,frame,y,z,block,state=line.split(maxsplit=5)
    x=159+650*int(frame)+(16-int(z))*27
    top=865+625*(int(tier)-1)-(int(y)+1)*27
    color=palette[block]
    if block=="dark_oak_log" and "axis=y" not in state:
        color=beam
    if block.endswith("_stairs"):
        draw.rectangle((x,top+13,x+25,top+25),fill=color)
        dx=13 if "facing=north" in state else 0
        draw.rectangle((x+dx,top,x+dx+12,top+13),fill=color)
    else:
        draw.rectangle((x,top,x+25,top+25),fill=color)

for i,(name,color) in enumerate([("瓦面",palette["deepslate_tiles"]),("竖向木构",palette["dark_oak_log"]),
                               ("梁檩",beam),("木枋与柱头",palette["dark_oak_planks"]),("台基",palette["stone_bricks"])]):
    x=110+252*i
    draw.rectangle((x,1540,x+22,1562),fill=color)
    label(x+35,1533,name)
label(110,1592,"按最终方块状态绘制，颜色用于区分构件。剖面仅显示切到的部分，未绘制后方投影。",22)
image.save("reports/formacraft-support-sections-16.png")
