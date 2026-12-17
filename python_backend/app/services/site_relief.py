"""Local terrain evidence from contiguous natural cells. All output points are relative X,Z."""
from math import hypot


def _longest(samples, dr, dc, axis, best):
    """Keep the longest continuous axis, tolerating one block of drift per step."""
    for r, c in samples:
        previous = samples.get((r-dr, c-dc))
        if previous is not None and abs(previous-samples[r,c]) <= 1:
            continue
        length = 1
        y = samples[r,c]
        while (r+dr, c+dc) in samples:
            nxt = samples[r+dr,c+dc]
            if abs(nxt-y) > 1:
                break
            length += 1
            r, c, y = r+dr, c+dc, nxt
        if length >= 3 and (best is None or length > best["length"]):
            best = dict(axis=axis, length=length, end=(r,c), step=(dr,dc))
    return best


def analyze_relief(grid, land):
    if grid.step != 1 or not land:
        return None

    def point(r, c):
        return grid.minX+c, grid.minZ+r

    peak = None
    strongest = None
    breaks = 0
    for (r,c), y in land.items():
        # A central difference needs a full neighbourhood, not a jump over a gap.
        if all((r+i,c+j) in land for i in (-1,0,1) for j in (-1,0,1)):
            grade = hypot(land[r,c+1]-land[r,c-1], land[r+1,c]-land[r-1,c])/2
            if peak is None or grade > peak["grade"]:
                peak = dict(grade=grade, point=point(r,c))
        for dr,dc,forward,reverse in ((0,1,"E","W"), (1,0,"S","N")):
            other = land.get((r+dr,c+dc))
            if other is None or abs(y-other) < 2:
                continue
            breaks += 1
            if strongest is None or abs(y-other) > strongest["drop"]:
                strongest = dict(drop=abs(y-other), downhill=forward if y>other else reverse,
                                 point=point(r,c) if y>other else point(r+dr,c+dc))
    if peak is not None:
        peak["grade"] = round(peak["grade"], 3)

    features = dict(ridge=None, valley=None, terrace=None)
    for dr, dc, axis in ((0,1,"NS"), (1,0,"EW")):
        candidates = {"ridge":{}, "valley":{}, "positive":{}, "negative":{}}
        for (r,c), y in land.items():
            a = land.get((r-2*dr,c-2*dc))
            b = land.get((r-dr,c-dc))
            d = land.get((r+dr,c+dc))
            e = land.get((r+2*dr,c+2*dc))
            # A terrace has a three-cell level upper shelf and an abrupt drop.
            if a == b == y and d is not None and y-d >= 2:
                candidates["positive"][r,c] = y
            if y == d == e and b is not None and y-b >= 2:
                candidates["negative"][r,c] = y
            if None in (a,b,d,e):
                continue
            if a <= b <= y >= d >= e and y-max(a,e) >= 2:
                candidates["ridge"][r,c] = y
            if a >= b >= y <= d <= e and min(a,e)-y >= 2:
                candidates["valley"][r,c] = y
        for kind, samples in candidates.items():
            name = kind if kind in ("ridge","valley") else "terrace"
            features[name] = _longest(samples, dc, dr, axis, features[name])
    for feature in features.values():
        if feature:
            r,c = feature.pop("end")
            dr,dc = feature.pop("step")
            offset = feature["length"]//2
            feature["point"] = point(r-dr*offset,c-dc*offset)
    return dict(peak=peak, break_count=breaks, strongest=strongest, **features)


def relief_text(data):
    if not data:
        return ""
    parts = []
    peak = data["peak"]
    if peak and peak["grade"]:
        x,z = peak["point"]
        parts.append(f"max 3x3 grade={peak['grade']}@{x},{z}")
    cliff = data["strongest"]
    if cliff:
        x,z = cliff["point"]
        parts.append(f"breaks={data['break_count']} max drop={cliff['drop']}{cliff['downhill']}@{x},{z}")
    for name in ("ridge","valley","terrace"):
        feature = data[name]
        if feature:
            x,z = feature["point"]
            parts.append(f"{name}={feature['axis']}:{feature['length']}@{x},{z}")
    if not parts:
        return ""
    return "Local hints XZ: " + ", ".join(parts) + ". Follow contours; avoid spanning drops."
