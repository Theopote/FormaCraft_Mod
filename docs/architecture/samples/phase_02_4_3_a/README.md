# Phase 02.4.3-A production evidence

Expected set: 27 samples = 18 frozen composite regression variants + 9 traditional
variants. Every positive fixture uses ComponentPlanCompiler. `manifest.json` counts
occupied cells; `.json.gz` retains every final occupied XYZ, target BlockState,
writer, host, writer type and actual semanticRole, plus binding / protection / actual
composition and wall-execution records. Air and REMOVE fold to empty occupancy.

TR01 compares hard-gable and overhanging gable ends. TR02 and TR03 use unequal
spans for HIP / XIESHAN. TR04 includes square and rectangular center-converging
pyramids; TR05 uses the actual hexagonal production path; TR06 is the existing
JUANPENG curve; TR07 records the existing double-eave path without claiming
independently planned roof layers. Specialty / multilayer explicit thickness and
multi-cell flat plates currently diagnose instead of approximating the design.

The exporter requires every expected case and rejects unexpected output samples.
Java production-source, executed-input, geometry, renderer and evidence-input hashes
are recorded. The latter covers Java fixtures and resources, config, Python eval
fixtures and Gradle configuration. Missing cases, old output and changed fixture /
resource / build files have independent negative tests in the exporter guard suite.

Semantic subroles not supplied by the producer (surface / fill / gable / ridge /
ornament) remain explicitly unclassified. Material names never infer ownership or
roles. The target state string and actual final owner remain authoritative.

Plots include actual top heights, complete X/Z and key corner sections, roof axonometrics and full
building occupancy. Stair and slab cells are drawn as whole cubes; these are not
Minecraft screenshots, collision meshes, or a live visual-quality pass.

Reproduce: run Java production tests, then `python scripts/export_composite_roof_evidence.py`
with matplotlib/numpy. Run `python scripts/test_export_composite_roof_evidence.py`
for the independent completeness and fingerprint guards. Earlier Phase B samples
remain historical and unchanged.

See [delivery and capability limits](../../PHASE_02_4_3_A_DELIVERY_REPORT.md).
