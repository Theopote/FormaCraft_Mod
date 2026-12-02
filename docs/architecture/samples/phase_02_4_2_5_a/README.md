# Production roof evidence

Generated from full ComponentPlanCompiler outputs by the Java regression tests,
then rendered with `scripts/export_composite_roof_evidence.py`.

`manifest.json` contains counts for the six production families and their variants.
Each `FR*.json.gz` is a complete JSON export compressed with gzip, not a selected
coordinate sample. It includes every final folded voxel, full BlockState, available
source metadata, actual roof writer evidence, actual per-writer XZ coverage,
courtyard protection/band data and composition execution records.

Roof attribution comes from final GeometrySource or the production composition
accepted-writer registry with matching final coordinates and state. It never comes
from a block's material name. Some non-roof voxels lack source metadata and remain
unattributed. Three FR03 seam voxels use the accepted-writer registry because their
patches have no GeometrySource; those records retain null source rather than inventing one.

The PNGs show actual highest roof voxels and full cross-sections. Missing height-map
pixels mean no final roof voxel, not a synthetic zero height. Axonometric views draw
every final roof voxel as a cube; they do not reproduce Minecraft stair/slab collision
shapes, textures, lighting or a live-world screenshot.

Priority samples:

- [Rectangular courtyard HIP: height and sections](FR05_courtyard_hip.png)
- [Rectangular courtyard HIP: voxel axonometric](FR05_courtyard_hip_axon.png)
- [Different-eave composition: height and sections](FR03_different_eave.png)
- [Different-eave composition: voxel axonometric](FR03_different_eave_axon.png)

See [delivery report](../../PHASE_02_4_2_5_A_DELIVERY_REPORT.md) for commands,
validation outcomes and support limits. These records expose existing fill/support
thickness as well as the visible skin; they do not certify a uniform thin shell.
