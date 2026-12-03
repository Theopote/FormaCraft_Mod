# Final composite-roof evidence (schema v2)

These files are generated from successful full ComponentPlanCompiler fixtures.
`manifest.json` gives the actual counts and height ranges. Each `.json.gz` contains
all final occupied voxels and complete states, not selected example coordinates.
Air PLACE and REMOVE operations fold to empty occupancy.

Writer/host/type/semantic role come from the terminal postprocess-aware occupancy
index. Historical composition accepted records are cross-checked in both directions;
coordinate/state equality alone never identifies the final writer. All roof-specific
openings, binding surfaces, protection spaces, composition strategies and formal
wall-attachment execution outcomes remain in the export.

`roofClipStages` records actual proposed/retained counts and removed plan-space cells
for protection, foreign eaves and courtyard clipping. Packed 3D metadata keys use
`MassBooleanComposition.pack3`; full final voxel rows always contain explicit XYZ.
`actualThicknessColumns` lists every occupied Y per actual roof-writer column.
Gable closures and default support fill can exceed an explicitly bounded surface shell;
the FB04 and FB05 fixtures demonstrate the distinction.

The renderer verifies the Java-captured source fingerprint against current sources
and rejects stale input. Source revision plus workspace source fingerprint, renderer
fingerprint, executed-input fingerprint and geometry fingerprint identify each export.
A revision alone is not a claim that uncommitted workspace changes exist on GitHub.

The images show highest actual roof cells, complete voxel sections and priority
roof/full-building axonometrics. All blocks are rendered as occupied cubes, including
stairs, slabs and glazing; these are not Minecraft screenshots or collision meshes.

FB01 covers a courtyard plus lower wing, FB02 one host with different roof levels
and overhangs, and FB03 a stepped host with a real protected skywell. FB04 covers
authored shell layers; FB05 checks independent gable closure. FR01-FR06 retain the
six existing production families. The negative equal-state owner unit fixture is
excluded from this production sample set.

Reproduce with Java tests, then `python scripts/export_composite_roof_evidence.py`
using matplotlib/numpy. See the [final delivery report](../../PHASE_02_4_2_5_FINAL_DELIVERY_REPORT.md)
for executed checks and capability limits. Phase A files remain historical evidence.
