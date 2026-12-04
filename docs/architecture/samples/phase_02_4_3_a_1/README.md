# Phase 02.4.3-A.1 production voxel evidence

This directory is generated from the actual ComponentPlanCompiler integration tests.
It contains 27 retained cases plus PC01 (pitch/overhang), PC02 (directional shed),
PC03 (double-gable direction) and PC04 (continuous apex versus quantized plateau).

Run the complete Java tests first, then:

```text
python scripts/export_composite_roof_evidence.py --phase a1
python scripts/test_export_composite_roof_evidence.py
```

The renderer requires matplotlib/numpy. It rejects missing/extra cases, stale
source/test/fixture/resource/build fingerprints, and any final-voxel drift against
the 18 frozen cases in phase_02_4_2_5_b. It does not provide a Golden-refresh bypass.
Historical Phase A and the frozen baseline remain unchanged.

- Each `.json.gz` retains every final voxel, exact BlockState, writer/role/host,
  roof surfaces, protection/ownership evidence and the executed prepared input.
- `manifest.json` is written only after the complete batch passes freshness checks.
- `capability-matrix.json` comes from the production parameter capability API.
- `regression-comparison.json` compares final geometry with both historical batches.
- `verification.json` records the final batch/source/input/renderer hashes and checks.
- PNGs show real final voxel occupancy and sections; a red cross marks a derived
  continuous apex, independently from the highest sampled platform.

The cube renders are **not Minecraft screenshots**. They do not reproduce stair,
slab or other game-model meshes. Live preview/confirm/apply/undo and online LLM
provider acceptance are outside this evidence batch.
