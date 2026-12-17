"""Render the optional -Dformacraft.hallAtlas=build/hall-voxels.txt test export.
Run from repository root with Pillow and Microsoft YaHei installed.
"""
from collections import defaultdict
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont, ImageColor

MODELS = defaultdict(list)
for line in Path("build/hall-voxels.txt").read_text(encoding="utf8").splitlines():
    form, tiers, x, y, z, block, state = line.split(maxsplit=6)
    MODELS[form, int(tiers)].append((int(x), int(y), int(z), block, state))

COLORS = {
    "dark_oak_log": "#673b2c", "dark_oak_planks": "#94603d", "dark_oak_slab": "#bd8353",
    "deepslate_tiles": "#344c5b", "deepslate_brick_stairs": "#466472",
    "green_terracotta": "#478976", "iron_bars": "#83acae", "red_terracotta": "#bd573f",
    "spruce_stairs": "#925a32", "stone_brick_stairs": "#969790", "stone_bricks": "#a4a69e"
}
PAPER, INK, MUTED = "#f9f7f1", "#1b3442", "#546875"
sheet = Image.new("RGB", (1850, 2520), PAPER)
draw = ImageDraw.Draw(sheet)


def label(x, y, value, size=24, color=INK, bold=False):
    font = ImageFont.truetype("msyhbd.ttc" if bold else "msyh.ttc", size)
    draw.text((x, y), value, font=font, fill=color)


def pixels(cells, view):
    # Orthographic depth buffer on a 1/2-block grid. Full footprints for bars.
    visible = {}
    for x,y,z,block,state in cells:
        if view == "cut" and x != 12:
            continue
        for dx in range(2):
            for dz in range(2):
                for dy in range(2):
                    if block.endswith("_slab") and dy != int("type=top" in state):
                        continue
                    if block.endswith("_stairs") and dy != int("half=top" in state):
                        high = {"east":dx,"west":1-dx,"south":dz,"north":1-dz}
                        if not any("facing="+d in state and value for d,value in high.items()):
                            continue
                    u,depth = (2*x+dx+6,2*z+dz) if view=="front" else (35-2*z-dz,2*x+dx)
                    key = u,2*y+dy
                    if key not in visible or depth>visible[key][0]:
                        visible[key] = depth, block
    return visible


def panel(cells, view, left, base, width):
    for i in range(width+1):
        draw.line((left+18*i,base-342,left+18*i,base), fill="#eceae3")
    for j in range(20):
        draw.line((left,base-18*j,left+width*18,base-18*j),fill="#eceae3")
    for (u,v),(depth,block) in pixels(cells,view).items():
        x,y=left+u*9,base-v*9
        color=ImageColor.getrgb(COLORS[block])
        if view!="cut":
            # Recessed walls should be distinguishable from the door plane.
            setback=max(0,(34 if view=="front" else 54)-depth)
            factor=max(0.34,1-setback*0.021)
            color=tuple(round(c*factor) for c in color)
        draw.rectangle((x,y-9,x+8,y-1),fill=color)
    draw.line((left,base,left+width*18,base),fill=INK,width=2)


label(58,28,"FORMACRAFT    /    15                                         01    —    06",21,MUTED,True)
label(56,67,"抬梁厅堂   ·   六组屋顶的立面与剖面",46,INK,True)
label(58,139,"主体 25 × 15 格     柱距 3 / 5 / 8 / 5 / 3     台基 2 格     堂高 7 格     屋顶升高 9 格     出檐 3 格     无副阶",25)
for x,title in [(58,"屋顶形式"),(285,"正立面   ·   南向"),(935,"侧立面   ·   东向"),(1405,"明间中轴剖面")]:
    label(x,207,title,24,MUTED,True)
forms = [("xuan_shan","悬山"),("xie_shan","歇山"),("wu_dian","庑殿")]
for i,(form,name) in enumerate(forms):
    for tier in (1,2):
        n=2*i+tier-1
        cells=MODELS[form,tier]
        base=607+360*n
        label(58,base-252,"0"+str(n+1),23,"#aa5039",True)
        label(58,base-210,("单檐" if tier==1 else "重檐")+name,34,INK,True)
        label(58,base-145,f"{len(cells):,} 个非空格",22,MUTED)
        panel(cells,"front",285,base,31)
        panel(cells,"side",935,base,21)
        panel(cells,"cut",1405,base,21)
for i,(color,title) in enumerate([("deepslate_tiles","瓦面"),("dark_oak_log","柱梁"),("dark_oak_slab","木作"),
                                  ("green_terracotta","彩画"),("red_terracotta","墙体"),("iron_bars","窗格"),("stone_bricks","台基")]):
    x=58+i*245
    draw.rectangle((x,2441,x+25,2466),fill=COLORS[color])
    label(x+40,2435,title,23)
label(58,2480,"每网格 1 格，立面远处构件压暗。半砖与直梯按半格绘制，窗格按整格示意。剖面左侧为入口，右侧为后檐。",21,MUTED)
sheet.save("reports/formacraft-hall-atlas-15.png")
