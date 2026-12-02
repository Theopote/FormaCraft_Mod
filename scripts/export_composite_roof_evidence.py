"""Render complete production JSON exported by CompositeRoofEvidence (no material guessing).

Run after Java integration tests:
  python scripts/export_composite_roof_evidence.py
Requires matplotlib/numpy only for this optional evidence renderer, not runtime generation.
"""
from __future__ import annotations

import gzip
import json
from pathlib import Path

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "build/reports/composite-roof-final"
OUTPUT = ROOT / "docs/architecture/samples/phase_02_4_2_5_a"


def export(path: Path) -> dict:
    data = json.loads(path.read_text(encoding="utf-8"))
    rows = data["roofVoxels"]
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

    if path.stem in {"FR05_courtyard_hip", "FR03_different_eave"}:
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
    return {"case":path.stem,"finalVoxels":data["finalVoxelCount"],
            "roofVoxels":len(rows),"writerCount":len(writers),
            "minY":int(ys.min()),"maxY":int(ys.max())}


if __name__ == "__main__":
    OUTPUT.mkdir(parents=True, exist_ok=True)
    paths = sorted(SOURCE.glob("FR*.json"))
    if not paths:
        raise SystemExit("Run the production Java roof tests first")
    summary = [export(p) for p in paths]
    (OUTPUT / "manifest.json").write_text(json.dumps(summary, indent=2)+"\n", encoding="utf-8")
    print(json.dumps(summary, indent=2))
