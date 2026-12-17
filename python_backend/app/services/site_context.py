"""Site evidence for the canonical planner. Measurements are not design instructions."""
from collections import Counter
from itertools import groupby
import logging
from math import atan2, ceil, degrees, hypot
from statistics import median

from ..models.site_context import SiteContext, SiteGrid
from .site_relief import analyze_relief, relief_text

LOG = logging.getLogger(__name__)
HEADER = "SITE SURVEY (observations)"
RULES = (
    "Use server site evidence for placement, elevation, entrance access and terrain_strategy. "
    "Respect player constraints first. Avoid structures and lava. Unknown cells are not clear land. "
    "Prefer following contours over cutting steep slopes. Check water bed levels for supports. "
    "A fixed base overrides terrain elevation. Never infer permission to demolish."
)
# UTF-8 byte ceiling also bounds token count for byte-level BPE tokenizers.
LIMIT = 3000 - len(RULES.encode()) - 16


def _pad(g: SiteGrid, blocked):
    """Largest axis-aligned rectangle of equal-height natural samples, O(rows*cols)."""
    heights = [0] * len(g.surfaceClass[0])
    best = None
    area = 0
    for r, row in enumerate(g.groundRelY):
        stack = []
        for c in range(len(row)+1):
            y = row[c] if c < len(row) else None
            if c < len(row):
                ok = g.surfaceClass[r][c] == "." and (r,c) not in blocked
                heights[c] = (heights[c]+1 if r and g.groundRelY[r-1][c] == y else 1) if ok else 0
            h = heights[c] if c < len(row) else 0
            left = c
            same = c > 0 and row[c-1] == y
            while stack and (not same or stack[-1][1] > h):
                start, high = stack.pop()
                if high*(c-start) > area:
                    area = high*(c-start)
                    best = (g.minX+start*g.step, g.minZ+(r-high+1)*g.step,
                            g.minX+(c-1)*g.step, g.minZ+r*g.step, row[c-1])
                if same:
                    left = start
            if h and (not stack or stack[-1][1] < h):
                stack.append((left,h))
    return best


def _clusters(g):
    seen = set()
    groups = []
    for r, line in enumerate(g.surfaceClass):
        for c, code in enumerate(line):
            if code != "#" or (r,c) in seen:
                continue
            todo = [(r,c)]
            seen.add((r,c))
            points = []
            while todo:
                i,j = todo.pop()
                # Match Java surface checks. A canopy elsewhere must not raise this cluster.
                index = i * len(line) + j
                top = g.obstacleTopRelY.get(index, g.groundRelY[i][j])
                points.append((g.minX+j*g.step, g.minZ+i*g.step, top))
                for a,b in ((i-1,j),(i+1,j),(i,j-1),(i,j+1)):
                    if (0 <= a < len(g.surfaceClass) and 0 <= b < len(line)
                            and g.surfaceClass[a][b] == "#" and (a,b) not in seen):
                        seen.add((a,b))
                        todo.append((a,b))
            xs,zs,ys = zip(*points)
            groups.append((len(points),min(xs),min(zs),max(xs),max(zs),max(ys)))
    return sorted(groups, reverse=True)


def _pad_rays(pad):
    x0,z0,x1,z1,_ = pad
    cx,cz = (x0+x1)//2,(z0+z1)//2
    return (("N",cx,z0,0,-1),("E",x1,cz,1,0),("S",cx,z1,0,1),("W",x0,cz,-1,0))


def _dry_sides(g, pad, blocked):
    """Check the first three cells outside a pad. At the grid boundary stop
    at the last known dry cell; the hint never certifies an off-site route."""
    if not pad or g.step != 1:
        return set()
    sides = set()
    for side, x, z, dx, dz in _pad_rays(pad):
        previous = pad[-1]
        for k in range(1, 4):
            r, c = z+dz*k-g.minZ, x+dx*k-g.minX
            if not (0 <= r < len(g.surfaceClass) and 0 <= c < len(g.surfaceClass[r])):
                sides.add(side)
                break
            if (r,c) in blocked or g.surfaceClass[r][c] not in ".R":
                break
            y = g.groundRelY[r][c]
            if abs(y-previous) > 1:
                break
            previous = y
        else:
            sides.add(side)
    return sides


def _visible_water(g, blocked, x, z, dx, dz, eye):
    """First visible water sample within 12 cells, from a hypothetical window.
    Track the highest intervening slope, including the far edge of a low bank.
    A farther water sample may clear a bank that hides the near shore.
    """
    horizon = float("-inf")
    width = len(g.surfaceClass[0])
    for distance in range(1, 13):
        r, c = z+dz*distance-g.minZ, x+dx*distance-g.minX
        if not (0 <= r < len(g.surfaceClass) and 0 <= c < width) or (r,c) in blocked:
            break
        code = g.surfaceClass[r][c]
        if code not in ".R~" or r*width+c in g.obstacleTopRelY:
            break
        dy = g.groundRelY[r][c] - eye
        if code == "~" and dy <= 0 and dy/distance > horizon:
            return distance
        if dy >= 0:
            break
        horizon = max(horizon, dy/(distance+0.5))
    return None


def _water_view(g, pad, blocked):
    """Require three adjacent sightlines. Prefer wider spans, then nearer water."""
    if not pad or g.step != 1:
        return None
    x0,z0,x1,z1,y = pad
    best = None
    for side,x,z,dx,dz in _pad_rays(pad):
        run = []
        for v in (range(x0,x1+1) if dz else range(z0,z1+1)):
            distance = _visible_water(g, blocked, v if dz else x, z if dz else v, dx, dz, y+2)
            if distance is None:
                run.clear()
                continue
            run.append(distance)
            if len(run) >= 3:
                score = (len(run), -max(run))
                if best is None or score > best[0]:
                    best = score, dict(side=side, span=len(run), distance=min(run))
    return best[1] if best else None


def _orientation_text(a):
    entry = a["approach"]
    kind = "paving" if a["frontage"].get(entry, "").startswith("paving@") else "terrain"
    text = f"Entry hint={entry}" + (f" ({kind}; verify access)" if entry else "")
    view = a["water_view"]
    if view:
        text += (f"; water view candidate={view['side']} (span {view['span']}, nearest {view['distance']}, pad Y+2). "
                 "Consider main windows/terrace there, not an access claim.")
    if a["service_side"]:
        text += f" Consider service rooms uphill {a['service_side']}."
    return text


def _frontages(g, pad, blocked):
    """Trace outward from the four edge midpoints of the provisional level pad."""
    if not pad or g.step != 1:
        return {}
    result = {}
    for side,x,z,dx,dz in _pad_rays(pad):
        previous = pad[-1]
        for distance in range(1,13):
            i,j = z+dz*distance-g.minZ,x+dx*distance-g.minX
            if not (0 <= i < len(g.surfaceClass) and 0 <= j < len(g.surfaceClass[i])) or (i,j) in blocked:
                break
            code = g.surfaceClass[i][j]
            if code == "~":
                result[side] = f"water@{distance}"
                break
            if code not in ".R" or abs(g.groundRelY[i][j]-previous)>1:
                break
            previous = g.groundRelY[i][j]
            if code == "R":
                if all(0<=r<len(g.surfaceClass) and 0<=c<len(g.surfaceClass[r]) and
                       (r,c) not in blocked and g.surfaceClass[r][c]=="R" and
                       abs(g.groundRelY[r][c]-previous)<=1
                       for r,c in ((i+dx*k,j+dz*k) for k in range(-2,3))):
                    for k in range(1,8):
                        r,c = i+dz*k,j+dx*k
                        if not (0<=r<len(g.surfaceClass) and 0<=c<len(g.surfaceClass[r])):
                            break
                        far = g.surfaceClass[r][c]
                        if far != "R":
                            if far not in "?-":
                                result[side] = f"paving@{distance}"
                            break
                break
    return result


_NEIGHBORS = ((-1,0),(0,-1),(0,1),(1,0))


def _zone_summary(g, cells, max_step=None):
    """Use a real cell of the largest patch, never the centre of an empty bounding box."""
    remaining = set(cells)
    largest = []
    patches = 0
    for seed in cells:
        if seed not in remaining:
            continue
        patches += 1
        remaining.remove(seed)
        patch = [seed]
        for r, c in patch:
            for dr, dc in _NEIGHBORS:
                neighbor = r+dr, c+dc
                if neighbor not in remaining:
                    continue
                if max_step is not None and abs(g.groundRelY[r][c] - g.groundRelY[r+dr][c+dc]) > max_step:
                    continue
                remaining.remove(neighbor)
                patch.append(neighbor)
        if len(patch)>len(largest) or (len(patch)==len(largest) and min(patch)<min(largest)):
            largest = patch
    point = None
    if largest:
        n = len(largest)
        sr = sum(r for r, _ in largest)
        sc = sum(c for _, c in largest)
        r, c = min(largest, key=lambda p: ((n*p[0]-sr)**2+(n*p[1]-sc)**2, p))
        point = (g.minX+c, g.minZ+r)
    return dict(count=len(cells), patches=patches, largest=len(largest), point=point)


def _zones(g, land, blocked, pad, frontage):
    """Advisory overlays. Never infer continuity between subsampled points."""
    if g.step != 1:
        return None
    nr, nc = len(g.surfaceClass), len(g.surfaceClass[0])
    level, uneven, shore, trees, access = set(), set(), set(), set(), set()
    avoid = set(blocked)
    for r, row in enumerate(g.surfaceClass):
        for c, code in enumerate(row):
            if code == "#":
                avoid.add((r,c))
            elif code == "T" and (r,c) not in blocked:
                trees.add((r,c))
            elif (r,c) in land and any(
                    0 <= r+dr < nr and 0 <= c+dc < nc and (r+dr,c+dc) not in blocked
                    and g.surfaceClass[r+dr][c+dc] == "~" for dr,dc in _NEIGHBORS):
                shore.add((r,c))

    # A qualifying cell must belong to a complete natural 3x3 window.
    # A two-block range permits terraces, but not a sheer two-block step.
    for r in range(nr-2):
        for c in range(nc-2):
            window = [(r+i,c+j) for i in range(3) for j in range(3)]
            if not all(p in land for p in window):
                continue
            y = [land[p] for p in window]
            relief = max(y)-min(y)
            if not relief:
                level.update(window)
            elif relief <= 2 and all(abs(y[i]-y[i+d]) <= 1 for d in (1,3)
                                      for i in range(9-d) if d==3 or i%3!=2):
                uneven.update(window)
    uneven.difference_update(level)

    # Reuse verified frontage rays: reserve the dry connector, not the paving.
    if pad:
        for side,x,z,dx,dz in _pad_rays(pad):
            evidence = frontage.get(side,"")
            if evidence.startswith("paving@"):
                for k in range(int(evidence.split("@")[1])):
                    access.add((z+dz*k-g.minZ,x+dx*k-g.minX))
    limits = {"level": 0, "conditional": 1, "access": 1, "shore": 1}
    return {name: _zone_summary(g, cells, limits.get(name)) for name,cells in (
        ("level",level), ("conditional",uneven), ("access",access),
        ("shore",shore), ("canopy",trees), ("avoid",avoid))}


def _zone_text(zones):
    if zones is None:
        return "Zones omitted: noncontiguous samples."
    parts = []
    for name, zone in zones.items():
        point = zone["point"]
        location = f"@{point[0]},{point[1]}" if point else ""
        parts.append(f"{name}={zone['count']}{location}")
    return ("Advisory overlays: cells@largest-patch sample X,Z (not bounds). "
            "Level/conditional: flat/graded 3x3. Access=paving approach; shore=view only. Prefer canopy retention. "
            + " ".join(parts))


def analyze_site(site: SiteContext):
    g = site.inner
    if g.coverage < 0.8:
        return None
    land, water, blocked, sides = {}, [], set(), {k: [] for k in "NESW"}
    nr, nc = len(g.surfaceClass), len(g.surfaceClass[0])
    for r,line in enumerate(g.surfaceClass):
        for c,code in enumerate(line):
            x,z = g.minX+c*g.step, g.minZ+r*g.step
            if any(a <= x <= d and b <= z <= e for a,_,b,d,_,e in site.structures):
                blocked.add((r,c))
            y = g.groundRelY[r][c]
            if code == "~":
                water.append((x,z,y))
            if code != "." or (r,c) in blocked:
                continue
            land[r,c] = y
            for edge, matches in zip("NESW", (r==0,c==nc-1,r==nr-1,c==0)):
                if matches:
                    sides[edge].append(y)
    def grade(dr,dc):
        deltas = [land[r+dr,c+dc]-v for (r,c),v in land.items() if (r+dr,c+dc) in land]
        return sum(deltas)/len(deltas)/g.step if deltas else 0
    dx,dz = grade(0,1),grade(1,0)
    slope = hypot(dx,dz)
    aspect = ("N","NE","E","SE","S","SW","W","NW")[round(degrees(atan2(-dx,dz))/45)%8] if slope else "none"
    bounds = (min(land.values()),max(land.values())) if land else None
    terrain = "unknown" if not land else ("flat" if bounds[0]==bounds[1] else
              "steep" if slope>=0.5 else "gentle" if slope>=0.05 else "uneven")
    pad = _pad(g,blocked)
    base = pad[-1] if pad else None
    edges = {k: median(v)-base if v and pad else None for k,v in sides.items()}
    # Prefer a small approach step, breaking ties by the usable fraction of that edge.
    usable = {k: round(len(v)/(nc if k in "NS" else nr), 2) for k,v in sides.items()}
    dry = _dry_sides(g, pad, blocked)
    approach = min((k for k in edges if edges[k] is not None and k in dry),
                   key=lambda k: (abs(edges[k]), -usable[k]), default=None) if pad else None
    frontage = _frontages(g,pad,blocked)
    roads = {k:int(v.split("@")[1]) for k,v in frontage.items() if v.startswith("paving")}
    if roads:
        approach = min(roads,key=roads.get)
    view = _water_view(g, pad, blocked) if water else None
    service = None
    if view:
        opposite = {"N":"S", "S":"N", "E":"W", "W":"E"}[view["side"]]
        # A high boundary alone is not evidence of a hillside at the building.
        for side, x, z, dx, dz in _pad_rays(pad):
            if side != opposite or side == approach:
                continue
            heights = [land.get((z+dz+dx*k-g.minZ, x+dx+dz*k-g.minX)) for k in (-1,0,1)]
            if all(h is not None and h >= base+2 for h in heights):
                service = side
    axis = "unknown"
    if len(water)>1:
        xs,zs,_ = zip(*water)
        w,d = max(xs)-min(xs),max(zs)-min(zs)
        axis = "X" if w>1.5*d else "Z" if d>1.5*w else "mixed"
    counts = Counter("".join(g.surfaceClass))
    depths = []
    for index, bed in g.waterBedRelY.items():
        r, c = divmod(index, nc)
        depths.append(g.groundRelY[r][c] - bed)
    return dict(terrain=terrain, relief=analyze_relief(g, land), bounds=bounds, downhill=aspect, grade=round(slope,3), pad=pad,
                edges=edges, frontage=frontage, approach=approach, water_view=view, service_side=service,
                usable=usable, water_axis=axis, water_ratio=len(water)/(nr*nc-counts["?"]),
                water_y=median(v[2] for v in water) if water else None,
                water_depth_range=(min(depths), max(depths)) if depths else None,
                water_beds_known=len(depths), zones=_zones(g, land, blocked, pad, frontage),
                clusters=_clusters(g), counts=counts)


def _map(g, stride, numbers=False):
    lines = []
    for i in range(0,len(g.surfaceClass),stride):
        if numbers:
            vals = g.groundRelY[i][::stride]
            line = " ".join(str(v if v is not None else "?") + (f"*{n}" if n>1 else "")
                            for v,group in groupby(vals) for n in [len(list(group))])
        else:
            line = g.surfaceClass[i][::stride]
        lines.append(line)
    return f"x0={g.minX} z0={g.minZ} step={g.step*stride}\n" + "\n".join(lines)


def format_site_context(req):
    s = getattr(req,"site_context",None)
    if s is None:
        return ""
    pos = req.player.pos
    if s.origin != (pos.x,pos.y,pos.z) or s.dimension != req.world.dimension:
        return HEADER + " unavailable: origin/dimension mismatch."
    g = s.inner
    a = analyze_site(s)
    if a is None:
        return f"{HEADER} unavailable: coverage={g.coverage:.1%} below 80%. No terrain inference."
    beds = list(g.waterBedRelY.values())
    names = sorted(s.biomes,key=s.biomes.get,reverse=True)
    total = sum(s.biomes.values()) or 1
    lines = [HEADER, "Offsets from request origin XYZ, Y at surface top (~ water surface, not bed). East +X, south +Z, north up.",
             f"Inner XZ={g.minX},{g.minZ}..{g.maxX},{g.maxZ} step={g.step} coverage={g.coverage:.1%} flags={','.join(s.warnings)}",
             f"Land={a['terrain']} natural Y(min,max)={a['bounds']} downhill={a['downhill']} mean grade={a['grade']}",
             f"Level sample rectangle (x0,z0,x1,z1,Y)={a['pad']}; side median Y minus pad Y={a['edges']}",
             _orientation_text(a), f"Pad sides@distance={a['frontage']}",
             f"Sample counts={dict(a['counts'])}",
             f"Water={a['water_ratio']:.1%} median surface Y={a['water_y']} long axis={a['water_axis']} bed Y range={(min(beds),max(beds)) if beds else None}",
             f"Water depth range={a['water_depth_range']} measured beds={a['water_beds_known']}/{a['counts']['~']}",
             "Biome samples (top 3): "+", ".join(f"{k}={s.biomes[k]/total:.0%}" for k in names[:3]),
             f"Registered AABBs XYZXYZ (first 4/{len(s.structures)})={s.structures[:4]}",
             f"Possible structures (n,x0,z0,x1,z1,topY) first 3/{len(a['clusters'])}={a['clusters'][:3]}",
             "Legend R possible paving . ground ~ water L lava T canopy # unclassified/possible structure ! protected ? unknown - inner omitted"]
    if g.obstacleTopRelY:
        lines.append(f"Highest recorded obstacle top Y={max(g.obstacleTopRelY.values())}")
    if s.outer:
        lines.append(f"Outer point samples step={s.outer.step} coverage={s.outer.coverage:.1%}")
    zone_line = _zone_text(a["zones"])
    if len(("\n".join(lines)+"\n"+zone_line).encode()) <= LIMIT-60:
        lines.append(zone_line)
    local = relief_text(a["relief"])
    if local and len(("\n".join(lines)+"\n"+local).encode()) <= LIMIT-60:
        lines.append(local)
    text = "\n".join(lines)
    for name,grid,size,budget,numbers in (("Inner",g,32,1200,False),("Outer",s.outer,16,360,False),
                                          ("Y (*n repeats)",g,48,LIMIT,True)):
        if grid is None:
            continue
        stride = max(1,ceil(max(len(grid.surfaceClass),len(grid.surfaceClass[0]))/size))
        while stride <= max(len(grid.surfaceClass),len(grid.surfaceClass[0])):
            layer = "\n"+name+" "+_map(grid,stride,numbers)
            if len(layer.encode()) <= min(budget,LIMIT-60-len(text.encode())):
                text += layer
                break
            stride *= 2
        else:
            text += "\n"+name+" omitted"
    if len(text.encode()) > LIMIT:
        return HEADER + " unavailable: summary exceeds budget."
    LOG.info("Site survey prompt bytes=%d coverage=%.3f",len(text.encode()),g.coverage)
    return text
