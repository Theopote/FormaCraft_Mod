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
OUTPUT = ROOT / "docs/architecture/samples/phase_02_4_3_a"

EXPECTED_CASES = frozenset({
    "FB01_courtyard_lower_wing", "FB02_same_host_levels", "FB03_setback_skywell",
    "FB04_thickness_1", "FB04_thickness_2", "FB04_thickness_3", "FB05_gable_shell_and_closure",
    "FR01_rect_gable", "FR01_rect_hip", "FR02_CROSS", "FR02_L", "FR02_T", "FR03_different_eave",
    "FR04_wall_gable", "FR04_wall_shed", "FR05_courtyard_gable", "FR05_courtyard_hip", "FR06_stepped",
    "TR01_yingshan", "TR01_xuanshan", "TR02_wudian", "TR03_xieshan", "TR04_pyramid",
    "TR05_hexagon", "TR06_juanpeng", "TR07_double_eave", "TR04_rectangular_pyramid",
})


def evidence_input_fingerprint() -> str:
    paths = set()
    for root in ("src/main/java", "src/main/resources", "src/test/java", "src/test/resources", "config", "python_backend/eval/fixtures", "python_backend/tests/fixtures"):
        paths.update(p.relative_to(ROOT).as_posix() for p in (ROOT/root).rglob("*") if p.is_file())
    for name in ("build.gradle", "settings.gradle", "gradle.properties", "gradle/wrapper/gradle-wrapper.properties"):
        if (ROOT/name).exists(): paths.add(name)
    digest = hashlib.sha256()
    for name in sorted(paths):
        digest.update(name.encode()); digest.update(b"\0")
        digest.update((ROOT/name).read_bytes()); digest.update(b"\0")
    return digest.hexdigest()


A1_CASES = EXPECTED_CASES | {"PC01_gable_pitch", "PC02_shed_pitch", "PC03_double_gable_axis", "PC04_pyramid_apex_plateau"}
B0_CASES = A1_CASES | {"BG01_lhip_curved", "BG02_explicit_single_layer", "BG03_roof_type_synonyms", "BG04_inherited_authority"}
B1_CASES = B0_CASES | {"PR01_linear", "PR01_power", "PR01_piecewise_linear", "PR02_segmented_juzhe",
                      "PR03_asymmetric_lhip", "PR04_cross_unequal", "PR05_xieshan_faces", "PR06_pyramid_platform",
                      "PR07_low_wide", "PR08_courtyard_local"}
B2_CASES = B1_CASES | {"CL01_zero_lift_identity", "CL02_hip_four_corners", "CL03_pyramid_apex_preserved",
                      "CL04_extent_wide", "CL05_exponent_sharp", "CL06_power_plus_lift",
                      "CL06_piecewise_plus_lift", "CL07_even_elongated", "CL08_envelope_thickness"}
B3_CASES = B2_CASES | {"VX01_even_hip_ridge", "VX02_even_pyramid_plateau", "VX03_micro_lift_continuity",
                      "VX04_high_corner_envelope", "VX05_foreign_host_protection", "VX06_half_block_shallow",
                      "VX07_juzhe_plateau_half_block", "VX08_corner_reverse_gradient", "VX09_corner_stairs_shapes",
                      "VX10_thickness_seam_contract", "VX11_no_stair_slab_family", "VX12_full_continuity_pyramid"}


def require_cases(source: Path, output: Path, expected=EXPECTED_CASES) -> list[Path]:
    prefixes = ("FR", "FB0", "TR", "PC", "BG", "PR", "CL", "VX") if expected == B3_CASES else ("FR", "FB0", "TR", "PC", "BG", "PR", "CL") if expected == B2_CASES else ("FR", "FB0", "TR", "PC", "BG", "PR") if expected == B1_CASES else ("FR", "FB0", "TR", "PC", "BG") if expected == B0_CASES else ("FR", "FB0", "TR", "PC")
    paths = {p.stem:p for p in source.glob("*.json") if p.stem.startswith(prefixes)}
    if set(paths) != expected:
        raise ValueError(f"production cases mismatch: missing={sorted(expected-set(paths))}, extra={sorted(set(paths)-expected)}")
    stale = {p.name.removesuffix(".json.gz") for p in output.glob("*.json.gz")}-expected
    if stale: raise ValueError(f"unexpected old output samples: {sorted(stale)}")
    return [paths[name] for name in sorted(paths)]


def require_frozen_geometry(paths: list[Path], baseline: Path) -> None:
    """Do not publish A.1 over drift in the immutable composite-roof baseline."""
    current = {p.stem: p for p in paths}
    frozen = list(baseline.glob("*.json.gz"))
    if not frozen:
        raise ValueError("missing frozen production baseline")
    for path in frozen:
        old = json.loads(gzip.decompress(path.read_bytes()))
        case = old["case"]
        if case not in current:
            raise ValueError(f"missing frozen case: {case}")
        now = json.loads(current[case].read_text(encoding="utf-8"))
        if old["finalVoxels"] != now["finalVoxels"]:
            raise ValueError(f"frozen geometry drift: {case}; review the design contract and voxel diff, do not refresh Golden")


def export(path: Path, batch_input_fingerprint: str | None = None) -> dict:
    data = json.loads(path.read_text(encoding="utf-8"))
    if data.get("case") != path.stem or data.get("evidenceSchemaVersion") != 2:
        raise ValueError(f"invalid production sample identity/schema: {path}")
    if data.get("evidenceInputFingerprint") != (batch_input_fingerprint or evidence_input_fingerprint()):
        raise ValueError(f"stale fixture/resource/build evidence: {path}")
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
    for surface in data.get("roofSurfaces", []):
        apex = surface.get("apex")
        if apex:
            axes[0].scatter([apex["planX"]], [apex["planZ"]], marker="x", color="red", s=85, label="continuous apex (not plateau)")
            axes[0].legend(fontsize=7)
    for ax, axis, label in [(axes[1], 0, "X"), (axes[2], 2, "Z")]:
        other = 2 if axis == 0 else 0
        cut = int(np.median(coords[:, other]))
        section = coords[coords[:, other] == cut]
        ax.scatter(section[:, axis], section[:, 1], marker="s", s=45, edgecolor="black", linewidth=.25)
        ax.set(xlabel=f"plan {label}", ylabel="plan Y", title=f"Full voxel section at {'Z' if axis==0 else 'X'}={cut}")
        profile_evidence = data.get("profileEvidence", {})
        samples = profile_evidence.get("sampledFieldAndFinalOccupancy", [])
        if axis == 0 and samples and all(p["z"] == cut for p in samples):
            continuous = profile_evidence["continuousProfile"]
            run, base, rise = profile_evidence["halfRun"], profile_evidence["baseY"], profile_evidence["heightSpan"]-1
            line_x = [p["progress"]*run for p in continuous]
            line_y = [base + p["normalizedHeight"]*rise for p in continuous]
            ax.plot(line_x, line_y, color="orange", linewidth=1.4, label="continuous design")
            ax.plot([max(p["x"] for p in samples)-x for x in line_x], line_y, color="orange", linewidth=1.4)
            ax.scatter([p["x"] for p in samples], [p["quantizedY"] for p in samples],
                       marker="x", color="red", s=18, label="quantized samples")
            ax.legend(fontsize=7)
        ax.set_aspect("equal", adjustable="datalim")
        ax.grid(alpha=.2)
    fig.suptitle(f"{path.stem}: {len(rows)} final roof voxels, {len(writers)} production writers")
    fig.savefig(OUTPUT / f"{path.stem}.png", dpi=150)
    plt.close(fig)

    if path.stem.startswith(("TR", "PC", "BG", "PR", "CL", "VX")):
        fig, axes = plt.subplots(1,3,figsize=(15,4.5),constrained_layout=True)
        selections = [(xs-minx == zs-minz, xs-minx, "Min-X / min-Z corner diagonal"),
                      (xs == minx+1, zs, f"Corner section X={minx+1}"),
                      (zs == minz+1, xs, f"Corner section Z={minz+1}")]
        for ax, (mask, horizontal, title) in zip(axes,selections):
            ax.scatter(horizontal[mask],ys[mask],marker="s",s=35,edgecolor="black",linewidth=.2)
            ax.set(xlabel="plan coordinate / diagonal X offset",ylabel="plan Y",title=title)
            ax.set_aspect("equal",adjustable="datalim");ax.grid(alpha=.2)
        fig.suptitle(f"{path.stem}: complete occupied corner sections")
        fig.savefig(OUTPUT/f"{path.stem}_corners.png",dpi=150);plt.close(fig)

    if path.stem.startswith(("TR", "PC", "BG", "PR", "CL", "VX")) or path.stem in {"FR05_courtyard_hip", "FR03_different_eave", "FB01_courtyard_lower_wing", "FB02_same_host_levels", "FB03_setback_skywell"}:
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
    import argparse
    parser = argparse.ArgumentParser()
    parser.add_argument("--phase", choices=("a", "a1", "b0", "b1", "b2", "b3", "b31", "c0", "c1", "c2", "c21", "c3", "c31", "c4", "c41", "d0", "d1", "d2", "e0", "e1"), default="a")
    args = parser.parse_args()
    expected = B3_CASES if args.phase in ("b3", "b31", "c0", "c1", "c2", "c21", "c3", "c31", "c4", "c41", "d0", "d1", "d2", "e0", "e1") else B2_CASES if args.phase == "b2" else B1_CASES if args.phase == "b1" else B0_CASES if args.phase == "b0" else A1_CASES if args.phase == "a1" else EXPECTED_CASES
    if args.phase == "a1": OUTPUT = ROOT / "docs/architecture/samples/phase_02_4_3_a_1"
    if args.phase == "b0": OUTPUT = ROOT / "docs/architecture/samples/phase_02_4_3_b_0"
    if args.phase == "b1": OUTPUT = ROOT / "docs/architecture/samples/phase_02_4_3_b_1"
    if args.phase == "b2": OUTPUT = ROOT / "docs/architecture/samples/phase_02_4_3_b_2"
    if args.phase == "b3": OUTPUT = ROOT / "docs/architecture/samples/phase_02_4_3_b_3"
    if args.phase == "b31": OUTPUT = ROOT / "docs/architecture/samples/phase_02_4_3_b_3_1"
    if args.phase == "c0": OUTPUT = ROOT / "docs/architecture/samples/phase_02_4_3_c_0"
    if args.phase == "c1": OUTPUT = ROOT / "docs/architecture/samples/phase_02_4_3_c_1"
    if args.phase == "c2": OUTPUT = ROOT / "docs/architecture/samples/phase_02_4_3_c_2"
    if args.phase == "c21": OUTPUT = ROOT / "docs/architecture/samples/phase_02_4_3_c_2_1"
    if args.phase == "c3": OUTPUT = ROOT / "docs/architecture/samples/phase_02_4_3_c_3"
    if args.phase == "c31": OUTPUT = ROOT / "docs/architecture/samples/phase_02_4_3_c_3_1"
    if args.phase == "c4": OUTPUT = ROOT / "docs/architecture/samples/phase_02_4_3_c_4"
    if args.phase == "c41": OUTPUT = ROOT / "docs/architecture/samples/phase_02_4_3_c_4_1"
    if args.phase == "d0": OUTPUT = ROOT / "docs/architecture/samples/phase_02_4_3_d_0"
    if args.phase == "d1": OUTPUT = ROOT / "docs/architecture/samples/phase_02_4_3_d_1"
    if args.phase == "d2": OUTPUT = ROOT / "docs/architecture/samples/phase_02_4_3_d_2"
    if args.phase == "e0": OUTPUT = ROOT / "docs/architecture/samples/phase_02_4_3_e_0"
    if args.phase == "e1": OUTPUT = ROOT / "docs/architecture/samples/phase_02_4_3_e_1"
    OUTPUT.mkdir(parents=True, exist_ok=True)
    paths = require_cases(SOURCE, OUTPUT, expected)
    if args.phase in ("a1", "b0", "b1", "b2", "b3", "b31", "c0", "c1", "c2", "c21", "c3", "c31", "c4", "c41", "d0", "d1", "d2", "e0", "e1"):
        baseline = ROOT / "docs/architecture/samples/phase_02_4_2_5_b"
        if len(list(baseline.glob("*.json.gz"))) != 18:
            raise ValueError("frozen baseline must contain all 18 original samples")
        require_frozen_geometry(paths, baseline)
    if args.phase in ("b1", "b2", "b3", "b31", "c0", "c1", "c2", "c21", "c3", "c31", "c4", "c41", "d0", "d1", "d2", "e0", "e1"):
        baseline = ROOT / "docs/architecture/samples/phase_02_4_3_b_0"
        if len(list(baseline.glob("*.json.gz"))) != 35:
            raise ValueError("B.1/B.2/B.3 requires all 35 frozen B.0 samples")
        require_frozen_geometry(paths, baseline)
    if args.phase in ("b2", "b3", "b31", "c0", "c1", "c2", "c21", "c3", "c31", "c4", "c41", "d0", "d1", "d2", "e0", "e1"):
        baseline = ROOT / "docs/architecture/samples/phase_02_4_3_b_1"
        if len(list(baseline.glob("*.json.gz"))) != 45:
            raise ValueError("B.2/B.3 requires all 45 frozen B.1 samples")
        require_frozen_geometry(paths, baseline)
    # Hash the full fixture/resource tree at both batch boundaries, rather than
    # rescanning it for every image. Never publish a manifest across input changes.
    batch_input_fingerprint = evidence_input_fingerprint()
    summary = [export(p, batch_input_fingerprint) for p in paths]
    if evidence_input_fingerprint() != batch_input_fingerprint:
        raise ValueError("production evidence inputs changed during rendering")
    (OUTPUT / "manifest.json").write_text(json.dumps(summary, indent=2)+"\n", encoding="utf-8")
    # Task 9 (D.0 / D.1 / D.2 / E.0 / E.1): Fixed versioned verification.json with 5 distinct fingerprints + workingTreeUncommitted.
    if args.phase in ("d0", "d1", "d2", "e0", "e1"):
        def _canonical_geo_sha(gz_path: Path) -> str:
            d = json.loads(gzip.decompress(gz_path.read_bytes()))
            rows = sorted(json.dumps(r, sort_keys=True) for r in d["finalVoxels"])
            return hashlib.sha256("\n".join(rows).encode("utf-8")).hexdigest()

        def _compute_source_tree_sha() -> str:
            h = hashlib.sha256()
            src_files = []
            for rel_root in ("src/main/java", "src/main/resources", "python_backend/app"):
                base = ROOT / rel_root
                if base.exists():
                    for p in base.rglob("*"):
                        if p.is_file() and "__pycache__" not in p.parts:
                            src_files.append(p)
            for p in sorted(src_files, key=lambda x: x.relative_to(ROOT).as_posix()):
                h.update(p.relative_to(ROOT).as_posix().encode("utf-8"))
                h.update(b"\n")
                h.update(p.read_bytes().replace(b"\r\n", b"\n"))
                h.update(b"\n")
            return h.hexdigest()

        is_d1 = (args.phase == "d1")
        is_d2 = (args.phase == "d2")
        is_e0 = (args.phase == "e0")
        is_e1 = (args.phase == "e1")
        prior_name = "phase_02_4_3_e_0" if is_e1 else ("phase_02_4_3_d_2" if is_e0 else ("phase_02_4_3_d_1" if is_d2 else ("phase_02_4_3_d_0" if is_d1 else "phase_02_4_3_c_4_1")))
        cur_name = "phase_02_4_3_e_1" if is_e1 else ("phase_02_4_3_e_0" if is_e0 else ("phase_02_4_3_d_2" if is_d2 else ("phase_02_4_3_d_1" if is_d1 else "phase_02_4_3_d_0")))
        prior = ROOT / "docs/architecture/samples" / prior_name
        comp = []
        identical = 0
        agg_geo = hashlib.sha256()
        for gz in sorted(OUTPUT.glob("*.json.gz")):
            pf = prior / gz.name
            h_cur = _canonical_geo_sha(gz)
            h_pri = _canonical_geo_sha(pf) if pf.exists() else None
            same = (h_cur == h_pri)
            if same:
                identical += 1
            comp.append({"case": gz.name[:-8], "prior_sha256": h_pri, "current_sha256": h_cur, "identical": same})
            agg_geo.update(f"{gz.name[:-8]}:{h_cur}\n".encode("utf-8"))

        (OUTPUT / "regression-comparison.json").write_text(json.dumps({
            "schemaVersion": "1.1" if (is_d1 or is_d2 or is_e0 or is_e1) else "1.0",
            "geometryFingerprintAlgorithm": "sha256(sorted(json.dumps(finalVoxel, sort_keys=True)))",
            "priorPhase": prior_name,
            "currentPhase": cur_name,
            "total": len(comp),
            "identical": identical,
            "diffs": len(comp) - identical,
            "cases": comp,
        }, indent=2) + "\n", encoding="utf-8")

        # Phase D.1 / D.2 / E.0 / E.1: Render real axonometric PNGs for exported multi-tier/closure buildings.
        multi_tier_renders = []
        if is_d1 or is_d2 or is_e0 or is_e1:
            render_targets = (
                "ea01_lshape_terrace_railing.json",
                "ea02_courtyard_dual_railing.json",
                "ea04_under_eave_real_topology.json",
                "ea05_lshape_colonnade_beam.json",
            ) if (is_e0 or is_e1) else ((
                "it01_lshape_upper_host.json",
                "it04_off_center_split_ridge.json",
                "it08_double_tier_pavilion.json",
                "it12_three_tier_under_eave.json",
            ) if is_d2 else (
                "dt03_double_eave_hip.json",
                "dt05_two_tier_double_hip.json",
                "dt06_lower_hip_upper_xieshan.json",
                "dt07_three_tier_tower.json",
            ))
            for bjson_name in render_targets:
                bpath = SOURCE / bjson_name
                if not bpath.exists():
                    continue
                bdata = json.loads(bpath.read_text(encoding="utf-8"))
                voxels = bdata.get("finalVoxels", [])
                if not voxels:
                    continue
                xs = np.array([v["x"] for v in voxels])
                ys = np.array([v["y"] for v in voxels])
                zs = np.array([v["z"] for v in voxels])
                nx, ny, nz = int(xs.max()-xs.min()+1), int(ys.max()-ys.min()+1), int(zs.max()-zs.min()+1)
                grid = np.zeros((nx, nz, ny), dtype=bool)
                colors = np.zeros((nx, nz, ny, 4), dtype=float)
                for v in voxels:
                    ix, iy, iz = int(v["x"]-xs.min()), int(v["y"]-ys.min()), int(v["z"]-zs.min())
                    grid[ix, iz, iy] = True
                    blk = v.get("block", "")
                    if "gold" in blk:
                        colors[ix, iz, iy] = (0.95, 0.78, 0.20, 1.0)
                    elif "terracotta" in blk or "brick" in blk:
                        colors[ix, iz, iy] = (0.76, 0.36, 0.26, 1.0)
                    elif "dark_oak" in blk:
                        colors[ix, iz, iy] = (0.36, 0.24, 0.14, 1.0)
                    elif "deepslate" in blk:
                        colors[ix, iz, iy] = (0.26, 0.31, 0.38, 1.0)
                    elif "oak" in blk:
                        colors[ix, iz, iy] = (0.72, 0.56, 0.34, 1.0)
                    elif "white_concrete" in blk or "andesite" in blk:
                        colors[ix, iz, iy] = (0.86, 0.86, 0.88, 1.0)
                    else:
                        colors[ix, iz, iy] = (0.64, 0.66, 0.68, 1.0)
                fig = plt.figure(figsize=(10, 5), dpi=140)
                for idx_v, (elev, azim, subtitle) in enumerate(((26, -42, "SW Axon"), (26, 138, "NE Axon")), start=1):
                    ax = fig.add_subplot(1, 2, idx_v, projection="3d")
                    ax.voxels(grid, facecolors=colors, edgecolor=(0.15, 0.15, 0.15, 0.18), linewidth=0.25)
                    ax.view_init(elev=elev, azim=azim)
                    ax.set_box_aspect((nx, nz, ny))
                    ax.set_title(f"{bdata.get('title', bjson_name)} ({subtitle})", fontsize=9)
                    ax.set_axis_off()
                fig.tight_layout()
                out_png = OUTPUT / f"{bpath.stem}.png"
                fig.savefig(out_png, bbox_inches="tight")
                plt.close(fig)
                b_geo_fp = bdata.get("canonicalFinalGeometryFingerprint")
                if not b_geo_fp:
                    b_rows = sorted(json.dumps(r, sort_keys=True) for r in voxels)
                    b_geo_fp = hashlib.sha256("\n".join(b_rows).encode("utf-8")).hexdigest()
                multi_tier_renders.append({
                    "id": bpath.stem,
                    "title": bdata.get("title", bpath.stem),
                    "voxelCount": len(voxels),
                    "png": out_png.name,
                    "canonicalFinalGeometryFingerprint": b_geo_fp,
                })

        head_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
        dirty = bool(subprocess.check_output(["git", "status", "--porcelain"], cwd=ROOT, text=True).strip())
        source_fp = _compute_source_tree_sha()
        renderer_fp = hashlib.sha256(Path(__file__).read_bytes()).hexdigest()
        manifest_fp = hashlib.sha256((OUTPUT / "manifest.json").read_bytes()).hexdigest()
        canonical_geo_fp = agg_geo.hexdigest()
        ver_payload = {
            "schemaVersion": "1.1" if (is_d1 or is_d2 or is_e0 or is_e1) else "1.0",
            "phase": cur_name,
            "title": "Live LLM Architectural Design Evaluation & Geometry Feedback" if is_e1 else ("Architectural Capability Closure & AI Design Readiness" if is_e0 else ("Inter-Tier Architectural Organization & General Component Attachment" if is_d2 else ("Independent Multi-Tier Roof & Double-Eave Production" if is_d1 else "Multi-Tier Roof Architecture & Component Execution Closure"))),
            "baselineCommit": "6e34c241f5f50af1878a9221d5e5fe88954d999f" if is_e1 else ("74811f48317146c6a1ca0ebd11a20cd21cf55b6c" if is_e0 else ("cf3138aac860889712f27407dd7514878b4d80b0" if is_d2 else ("3ab1b69bb87f0c94bb7b98831260d81f20214a77" if is_d1 else "e0bc3a40017cafb13409a65d6b276a09941358ce"))),
            "exportCommit": head_sha,
            "workingTreeUncommitted": dirty,
            "sourceFingerprint": source_fp,
            "evidenceInputFingerprint": batch_input_fingerprint,
            "rendererFingerprint": renderer_fp,
            "manifestFingerprint": manifest_fp,
            "canonicalFinalGeometryFingerprint": canonical_geo_fp,
            "geometryFingerprintAlgorithm": "sha256(sorted(json.dumps(finalVoxel, sort_keys=True)))",
            "historicalSamples": {
                "total": len(comp),
                "phase_02_4_2_5_b_identical": "18/18",
                "phase_02_4_3_b_0_identical": "35/35",
                "phase_02_4_3_b_1_identical": "45/45",
                f"{prior_name}_identical": f"{identical}/{len(comp)}",
            },
            "notExecuted": [
                "Live in-game Minecraft client/server visual screenshot session",
                "Live online LLM API generation evaluation (no online API credentials in CI/local env; offline harness verified)",
            ],
        }
        if is_d1 or is_d2 or is_e0 or is_e1:
            ver_payload["multiTierBuildingRenders"] = multi_tier_renders
        (OUTPUT / "verification.json").write_text(json.dumps(ver_payload, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(summary, indent=2))
