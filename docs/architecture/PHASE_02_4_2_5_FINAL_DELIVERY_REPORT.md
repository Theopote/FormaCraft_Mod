# Phase 02.4.2.5-B - Composite Roof Final Acceptance

## Revision and acceptance scope

Starting HEAD: `19770202`. This report describes the delivered workspace changes.
It supersedes the Phase A report for the rules changed here. Existing unrelated
working-tree edits in the Phase A report and its compressed evidence were retained.
No new roof type, building preset, arbitrary-angle intersection, Level-3 composition
system or parallel write transaction was added. Production eave extension remains disabled.

Local acceptance: **PASS** for the bounded production scope below. Release evidence:
**WARN** for Minecraft live-world acceptance. The Phase B baseline remote CI is
now confirmed in the closure update below. No universal roof capability is claimed.

当前本地回归已通过；本轮修复三维保护、实际檐口碰撞、未绑定屋顶开口授权、
最终体素归属和显式屋面厚度，并新增跨功能组合证据。基线远程 CI 已在下方收口更新中确认，真机验收仍单列。

## Design authority audit

User/LLM own roof composition, pitch, height, material, overhang, explicit thickness
and spatial use. Java executes those fields and enforces geometry, coordinate,
occupancy, protection and budget rules. No keyword/style router was added.

| Finding | File:line / rule | Owner | Classification | User impact / remedy | Test |
|---|---|---|---|---|---|
| Downward protection projection | `RoofHostBinding.java:21` / `Protection.denies` | user space + Java safety | HARD_CONSTRAINT | finite XYZ volume and per-column upward channel preserve lower roofs | `finiteVolumeAndUpwardChannelNeverProjectDown` / lower roof case |
| Unbound explicit opening | `ComponentEmitPass.java:2517` / opening gate; `ComponentPlanCompiler.java:596` / continuity | user space + Java validation | HARD_CONSTRAINT | same exact roof-specific opening evidence when region=null; no host-global union | `unboundExplicitOpeningUsesBothRealCoverageValidators` / FB03 |
| Missing foreign eave evidence | `RoofFoundationEmitSupport.java:388` / actual candidates | Java safety | HARD_CONSTRAINT | actual XYZ foreign CSG check including diagonals; unavailable domain or budget -> gap | actual eave collision / budget negative cases |
| Ignored explicit thickness | `RoofGenerator.java:167` / authored thickness; `RoofFoundationEmitSupport.java:608` / absent default | user/LLM | GEOMETRY | bounded vertical GABLE/HIP shell only on authored thickness; default tagged TECHNICAL_DEFAULT, legacy fill retained | FB04 1/2/3 layers, default opt-out, invalid/specialty gaps, FB05 closure |
| Historical writer mistaken for owner | `CompositeRoofEvidence.java:38` / terminal snapshot; `ComponentPlanCompiler.java:806` / publication | actual occupancy | GEOMETRY diagnostics | terminal postprocess-aware ownership wins; equal-state historic writes cannot identify final owner | actual PatchOccupancyIndex equal-state regression / all exports |

Implementation order: preserve 3D protection, constrain actual eaves, share scoped
opening evidence, publish terminal provenance, then verify explicit shell execution
and production samples. The only new roof-kind branch restricts the implemented
shell geometry contract to GABLE/HIP; it does not classify requests or select a roof.
The 1..64 layers / 200,000 shell voxels / 2,000,000 collision checks are bounded
geometry/resource constraints. No keyword, style heuristic, enum or preset was added.

Before/after architectural plan fields do not change. In particular `roof_height=3`
keeps its sampled surface elevation range when requesting 1/2/3 occupied shell layers;
additional layers extend below the sampled surface, not above the designed ridge.
Finite protection at Y=12..20 no longer removes a roof at Y=4. OPEN_TO_SKY additionally
protects Y>=12 at those columns, while COVERED_ATRIUM finite protection does not
extend above its actual voxels. Sparse columns preserve their individual start heights.
Final roof and postprocess roof ownership are rechecked against upward sky channels.

The existing missing-thickness numeric default 1 is now tagged TECHNICAL_DEFAULT
only when absent; a TECHNICAL_DEFAULT value never opts into an authored shell. Explicit invalid thickness is not clamped; unsupported
specialty shell contracts report `E_ROOF_THICKNESS_UNSUPPORTED`. Missing foreign
domains report `E_ROOF_EAVE_EVIDENCE_INCOMPLETE`; candidate work exceeding 2,000,000
checks reports `E_ROOF_EAVE_BUDGET`. Existing occupancy and junction grants are unchanged.

All inventory additions are the Phase B paragraphs at the beginning of
`DESIGN_DECISION_INVENTORY.md`; none of its previous entries were removed.
The canonical plan document now states the explicit vertical shell contract.

## Production geometry and support scope

The original six families are retained: rectangular GABLE/HIP, equal-eave L/T/CROSS,
different-eave orthogonal GABLE, lower GABLE/SHED against a higher wall, regular
rectangular courtyard GABLE/HIP, and the historical stepped roof fixture.
All positive fixtures use the complete ComponentPlanCompiler, not a helper substitute.

New positive production combinations:

- FB01: a courtyard body with an attached lower wing; both real roof writers survive.
- FB02: one stepped host with two actual roof levels and separate overhang values.
- FB03: stepped host with a real through-skywell, explicit protection and both roof levels.
- FB04: authored thickness 1, 2 and 3; each final roof column has exactly the requested
  number of consecutive occupied layers, while the sampled surface height stays fixed.

The 1/2/3-layer thickness cases use a buildable shallow ring slope. A thinner shell
that cannot satisfy the existing connectivity gate must fail transparently; this
change does not add internal fill to disguise such a failure. Default support fill,
gable closure, specialty decoration and authored shell layers remain distinct.
FB05 additionally proves that ordinary GABLE interior shell layers stay bounded
while independent gable-end closure remains present.
Wall-attachment samples now assert a real EXECUTED production outcome and compare
every occupied accepted patch against final state and final owner. Composition
coverage, seams and non-seam preservation continue through the existing strict gates.

## Exact evidence and visualization

Schema v2 exports use the terminal PatchOccupancyIndex ownership snapshot after
postprocessing and final validation. Capture is optional/off by default, reset on
compile entry, and published only on success. It never grants writes. Air placements
are folded as empty occupancy, consistently with production final validation.

The exporter cross-checks accepted composition records against the final owner and
full state, and checks every final composed owner back against its accepted record.
It records actual writer type, semantic role, host, full BlockState, roof openings,
bound surface evidence, protected spaces, composition strategies and formal
LowerRoofToWallExecutor outcomes. Historical equal-state writes cannot override ownership.

Source fingerprints are captured with the Java evidence and checked against current
sources by the renderer; stale evidence fails instead of acquiring a new version label.
Input and full geometry fingerprints are reproducible. The renderer retains all
occupied final voxels and produces height/complete section plots, per-column layer
evidence, roof axonometrics and priority full-building occupancy views.
These cube renderings represent occupancy, not Minecraft stair/slab collision shapes,
textures, lighting or a live-world screenshot.

Evidence destination: `samples/phase_02_4_2_5_b/`. The prior Phase A evidence remains
historical. Reproduce by running the production tests, then
`python scripts/export_composite_roof_evidence.py` with matplotlib/numpy available.

Final [manifest](samples/phase_02_4_2_5_b/manifest.json): **18 production variants**,
35,988 final occupied voxels and 13,476 actual roof-writer voxels. All 18 compressed
exports were independently decompressed and checked for unique XYZ, exact final
state/owner roof subsets, input/geometry/renderer/source fingerprints, thickness
layers and the FB03 clear skywell. A deliberately stale source fingerprint was
rejected by the renderer. The Windows Java/Python source path sort is explicitly
aligned; the source SHA-256 for this verification is
`5ba1fa44d7fb9ae3cdd3eb0f932acc511b86b816b9e35cae8cacd87612d681dd`.

Visual inspection included [FB03 full building](samples/phase_02_4_2_5_b/FB03_setback_skywell_building.png)
and [FB05 full sections](samples/phase_02_4_2_5_b/FB05_gable_shell_and_closure.png).
The former retains both actual roof levels and the open skywell; the latter shows
the bounded interior shell separately from additional gable closure cells.

## Java full regression

`build constraintParityTest --offline --console=plain`: BUILD SUCCESSFUL.
Main test task: 4,172 tests, 0 failures/errors, 6 skipped; separate userStylePackTest:
4 tests, 0 failures. Supplemental `roofClosureAcceptance`: all 12 Phase B tests
passed, including the final test-only GABLE closure addition. Main full-run XML is
preserved separately from the supplemental task XML.

The first full run hit a Windows AccessDeniedException renaming a community-protocol
receipt under the user temporary directory. That class passed on isolated rerun;
the successful final full run uses a workspace java.io.tmpdir, without changing
production protocol behavior or weakening its assertions. The cached Gradle 9.1.0
distribution and JDK 22 were used because the wrapper download was unavailable.
Fabric Loom emitted an existing non-fatal Mercury source-remapping warning; the
build and checks completed successfully.

Logs: `tmp-roof-b-final-full.log`, `tmp-roof-b-closure.log`. Machine-local logs and
temporary Gradle init scripts are not source deliverables.

## Python full regression

1316 passed, 1 skipped, 1 warning. Executed using the backend venv and a workspace
pytest temporary directory; JUnit report: `build/test-results/python/pytest.xml`.

## Constraint parity

200 tests passed in constraintParityTest; the quality gate's parity invocation also
passed. Python `tools/spec_contract_smoke.py`: PASS.

## Quality and Golden

`python -m eval.ci_gate --quick`: all six enabled checks PASS: golden_scenarios,
diversity_ci, diversity_negative, assembly_repair_negative, constraint_parity and
shape_fixtures. The skipped unittest subprocess is covered by the separate full
1,316-pass Python regression above. Log: `tmp-roof-b-final-quality.log`.

## Architecture

All 19 current workflow script commands passed. They include architecture boundaries,
generator freeze, active/dead-symbol documents, dead/unused/unreachable code,
design authority and generation entrypoints. Panel line budget (zero over budget),
active docs, dead-symbol docs, design authority and generation entrypoints were
also rerun after the implementation changes and passed.

## Design authority and generation entrypoints

Static gates passed. Added evidence covers finite vs upward protection, actual diagonal
eave collisions, fail-closed budget, unbound roof-only coverage authorization, illegal
missing coverage, equal-state historical ownership, independent audit and translation
variables, three production combinations, explicit shell layers and invalid thickness.
The existing negation, unknown vocabulary, user override, model preservation, explicit
omission and preset opt-in suites remain part of the full Java/Python regressions.

## Remote CI

Updated on 2026-12-03 for composite closure: baseline commit
`58922b99aa2bfea81c909474a8aec691aa370ae6` has a successful push
[build run 47031312340](https://github.com/Theopote/FormaCraft_Mod/actions/runs/47031312340).
The connected GitHub API independently confirmed all four jobs: architecture,
quality, java and python succeeded. This closes the earlier remote verification
pending status for Phase B. It does not certify later uncommitted Phase 02.4.3-A work.

The 18 samples and bounded supported families above are frozen as regression
baselines. Level-3 composition, arbitrary-angle intersections and independent eave
extension remain frozen. Entry repairs and traditional foundation evidence are in
[Phase 02.4.3-A delivery](PHASE_02_4_3_A_DELIVERY_REPORT.md).

## Frozen and untested capabilities

Arbitrary-angle or arbitrary-polygon intersections, Level-3 construction, noncentral
complex courtyard ridge networks and new traditional curved roofs remain outside
this acceptance. Explicit specialty shell thickness beyond GABLE/HIP is diagnosed,
not approximated by a different roof or silently accepted.
No Minecraft live-world preview/confirm/undo session or provider generation was run.
Phase B remote CI is confirmed; game-world acceptance remains separate release evidence. No claim of
universal roof capability or a live visual quality pass is made here.
