"""Render complete production JSON exported by CompositeRoofEvidence (no material guessing).

Run after Java integration tests:
  python scripts/export_composite_roof_evidence.py
Requires matplotlib/numpy only for this optional evidence renderer, not runtime generation.
"""
from __future__ import annotations

import gzip
import hashlib
import subprocess
import json
import os
from pathlib import Path

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "build/reports/composite-roof-final"
OUTPUT = ROOT / "docs/architecture/samples/phase_02_4_2_5_b"


def export(path: Path) -> dict:
    data = json.loads(path.read_text(encoding="utf-8"))
    rows = data["roofVoxels"]
    data["sourceRevision"] = subprocess.run(["git","rev-parse","HEAD"],cwd=ROOT,check=True,capture_output=True,text=True).stdout.strip()
    source_hash = hashlib.sha256()
    # Match java.nio.file.Path.compareTo used by the producing test JVM.
    # Windows compares upper-cased path strings (not pathlib's lower-case keys).
    source_key = lambda p: str(p).upper() if os.name == "nt" else str(p)
    for source in sorted((ROOT/"src/main/java").rglob("*.java"), key=source_key):
        source_hash.update(source.relative_to(ROOT).as_posix().encode())
        source_hash.update(source.read_bytes().replace(b"\r\n",b"\n"))
    if data.get("sourceFingerprint") != source_hash.hexdigest():
        raise ValueError(f"stale production source evidence: {path}")
    data["rendererFingerprint"] = hashlib.sha256(Path(__file__).read_bytes()).hexdigest()
    data["sampleInputVersion"] = 2
    data["sampleInputFingerprint"] = hashlib.sha256(json.dumps(json.loads(data["executedInput"]),sort_keys=True,separators=(",",":")).encode()).hexdigest()
    data["geometryFingerprint"] = hashlib.sha256(json.dumps(data["finalVoxels"],sort_keys=True,separators=(",",":")).encode()).hexdigest()
    layers = {}
    for row in rows: layers.setdefault((row["writer"],row["x"],row["z"]),set()).add(row["y"])
    data["actualThicknessColumns"] = [{"writer":w,"x":x,"z":z,"ys":sorted(ys),"occupiedLayers":len(ys)} for (w,x,z),ys in sorted(layers.items())]
    if not rows or any(not r["writer"] for r in rows):
        raise ValueError(f"missing production writer: {path}")
    coords = np.array([[r["x"], r["y"], r["z"]] for r in rows])
    xs, ys, zs = coords.T
    minx, minz = int(xs.min()), int(zs.min())
    height = np.full((int(zs.max())-minz+1, int(xs.max())-minx+1), np.nan)
    writers: dict[str, set] = {}
    for row in rows:
        x, y, z = row["x"], row["y"], row["z"]
        old = height[z-minz, x-minx]
        height[z-minz, x-minx] = y if np.isnan(old) else max(old, y)
        writers.setdefault(row["writer"], set()).add((x, z))
    data["actualCoverageByWriter"] = {w: sorted(cells) for w, cells in sorted(writers.items())}
    # JSON retains every final voxel and full state. Gzip avoids multi-MB text diffs.
    raw = json.dumps(data, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    (OUTPUT / f"{path.stem}.json.gz").write_bytes(gzip.compress(raw, mtime=0))

    fig, axes = plt.subplots(1, 3, figsize=(15, 4.5), constrained_layout=True)
    im = axes[0].imshow(height, origin="lower", interpolation="none",
                        extent=[xs.min()-.5,xs.max()+.5,zs.min()-.5,zs.max()+.5])
    fig.colorbar(im, ax=axes[0], label="highest actual roof Y")
    axes[0].set(xlabel="plan X", ylabel="plan Z", title="Actual roof height (blank = no roof)")
    for ax, axis, label in [(axes[1], 0, "X"), (axes[2], 2, "Z")]:
        other = 2 if axis == 0 else 0
        cut = int(np.median(coords[:, other]))
        section = coords[coords[:, other] == cut]
        ax.scatter(section[:, axis], section[:, 1], marker="s", s=45, edgecolor="black", linewidth=.25)
        ax.set(xlabel=f"plan {label}", ylabel="plan Y", title=f"Full voxel section at {'Z' if axis==0 else 'X'}={cut}")
        ax.set_aspect("equal", adjustable="datalim")
        ax.grid(alpha=.2)
    fig.suptitle(f"{path.stem}: {len(rows)} final roof voxels, {len(writers)} production writers")
    fig.savefig(OUTPUT / f"{path.stem}.png", dpi=150)
    plt.close(fig)

    if path.stem in {"FR05_courtyard_hip", "FR03_different_eave", "FB01_courtyard_lower_wing", "FB02_same_host_levels", "FB03_setback_skywell"}:
        fig = plt.figure(figsize=(9, 7), layout="constrained")
        ax = fig.add_subplot(projection="3d")
        colors = plt.get_cmap("viridis")((ys-ys.min())/max(1,ys.max()-ys.min()))
        ax.bar3d(xs-.5, zs-.5, ys-.5, np.ones(len(xs)), np.ones(len(xs)), np.ones(len(xs)),
                 color=colors, shade=True, edgecolor=(0,0,0,.12), linewidth=.1)
        ax.view_init(elev=30, azim=-55)
        ax.set(xlabel="plan X", ylabel="plan Z", zlabel="plan Y",
               title=f"{path.stem}: every final roof voxel (not a game screenshot)")
        ax.set_box_aspect((np.ptp(xs)+1,np.ptp(zs)+1,np.ptp(ys)+1))
        fig.savefig(OUTPUT / f"{path.stem}_axon.png", dpi=150)
        plt.close(fig)
        body = np.array([[r["x"],r["y"],r["z"]] for r in data["finalVoxels"]])
        fig=plt.figure(figsize=(10,8),layout="constrained"); ax=fig.add_subplot(projection="3d")
        colors=["#b77b43" if r["roof"] else "#b9c6cc" for r in data["finalVoxels"]]
        ax.bar3d(body[:,0]-.5,body[:,2]-.5,body[:,1]-.5,1,1,1,color=colors,shade=True,linewidth=0)
        ax.view_init(elev=30,azim=-55)
        ax.set(xlabel="plan X",ylabel="plan Z",zlabel="plan Y",title=f"{path.stem}: full building occupancy (cubes, not game shapes)")
        ax.set_box_aspect((np.ptp(body[:,0])+1,np.ptp(body[:,2])+1,np.ptp(body[:,1])+1))
        fig.savefig(OUTPUT/f"{path.stem}_building.png",dpi=150);plt.close(fig)
    return {"case":path.stem,"finalVoxels":data["finalVoxelCount"],
            "roofVoxels":len(rows),"writerCount":len(writers),
            "minY":int(ys.min()),"maxY":int(ys.max())}


if __name__ == "__main__":
    OUTPUT.mkdir(parents=True, exist_ok=True)
    paths = sorted(p for p in SOURCE.glob("*.json") if p.stem.startswith(("FR", "FB01", "FB02", "FB03", "FB04", "FB05")))
    if not paths:
        raise SystemExit("Run the production Java roof tests first")
    summary = [export(p) for p in paths]
    (OUTPUT / "manifest.json").write_text(json.dumps(summary, indent=2)+"\n", encoding="utf-8")
    print(json.dumps(summary, indent=2))
