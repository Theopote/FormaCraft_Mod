# Phase 02.4.2.5-A - Composite Roof Final Integration Gate

> Current successor: [Phase 02.4.2.5-B final acceptance](PHASE_02_4_2_5_FINAL_DELIVERY_REPORT.md). Phase A results and schema-v1 samples below are historical; they do not certify the Phase B protection, thickness or ownership changes.

## Revision and scope

Implementation baseline: `f98d8f15a095426b79884901f8bde514afcff42f`.
Observed HEAD after validation: `19770202` (commits created by an external process;
this agent did not run a commit). Validation applies to the delivered workspace,
including the final report/evidence updates, not to a remote CI run. Production
source and tests have no uncommitted difference from that observed HEAD. Local verification results are recorded below. **Phase A local integration gate: PASS within the stated scope.**
The pre-existing delivery-report edits and deleted diagnostic test were retained.

The two review PDFs were treated as evidence and proposed scope, not as higher
priority instructions. This change repairs existing geometry and authority paths;
it does not add roof types, building keyword routing, presets, a roof generator,
or a parallel transaction system. `extendFromExistingRoof` stays disabled in production.

## Design authority acceptance

User/LLM continue to own roof type, height/pitch, material, overhang and composition.
Java implements the approved geometry and enforces protected-space and occupancy rules.

| Finding | File:line | Rule | Owner | Classification | User impact / remedy | Test |
|---|---|---|---|---|---|---|
| CourtyardRectangularRoofGeometry / RoofGenerator | CourtyardRectangularRoofGeometry.java:141 | two-sided run and sampled height | Java geometry | GEOMETRY | floor((wing-1)/2); final-field ridge/facing; five-cell wing reaches authored rise | fiveCellWingReachesAuthoredRiseAndIsSymmetric / ordinaryAndCourtyardRoofsReachAuthoredHeight |
| RoofHostBinding | RoofHostBinding.java:146 | protection coordinates and priority | user/LLM space, Java constraint | HARD_CONSTRAINT | remove plan-space host-global cache import and allowed-belt bypass; signed-offset tests | hostLocalOmitIgnoresForeignCachedBandsAndTranslatesExplicitBelt / explicitSkyProtectionSurvivesOverhangAtNonzeroCoordinates |
| RoofFoundationEmitSupport / ComponentEmitPass | ComponentEmitPass.java:2500 | shared binding and omit evidence | Java constraint | HARD_CONSTRAINT | no region miss/global sky fallback; exact roof-specific opening keys | openingAuthorityIsPerRoofAndNeverFallsBackToHostSky |
| CourtyardEaveEmit | CourtyardEaveEmit.java:161 | region and elevation match | Java geometry | HARD_CONSTRAINT | exact filters, unique bounded unbound probe, no arbitrary-height sky match | regionAndElevationMustAgreeWithoutLastBandOrGlobalSkyFallback |
| ComponentSatelliteAligner | ComponentSatelliteAligner.java:611 | inherited overhang aliases | user/LLM | FORMAT_REPAIR | remove inherited alias group when roof authors an alias; explicit overhang=1 wins | roofOverhangAliasWinsOverHostDefault |
| RoofGenerator slope promotion | RoofGenerator.java:277 | stair material vs locked rise | user/LLM | HARD_CONSTRAINT | preserve AI_PLANNED / USER_EXPLICIT height and pitch; unlocked compatibility promotion remains | ordinaryAndCourtyardRoofsReachAuthoredHeight / RoofGeneratorStairSlopeTest |
| Roof provenance / exports | ComponentEmitPass.java:756 | actual writer evidence | production compiler | GEOMETRY diagnostics | populate missing writer identity; full final voxel/state exports, no material-based attribution | CompositeRoofEvidence / six production families |

**Design-authority verdict: PASS** for the changed rules and deterministic evidence.
This does not certify the untested complex roof capabilities listed below.

No inserted design defaults, keyword lists, enums or presets. No RequestIntentInjector
or building_contract geometry patch. No additional occupancy/junction privilege.
Inventory changes are the new Phase 02.4.2.5-A entries at the start of
`DESIGN_DECISION_INVENTORY.md`; no existing entries were deleted.

Before/after plan fields: `roof_type=hip`, `roof_height=4`, `overhang=1`,
`roof_block=spruce_stairs`, AI_PLANNED sources remain identical. Previously stair
promotion could emit Y=4..11; locked designs now emit Y=4..7. For a five-cell
courtyard wing, two-sided run 2 now reaches the full three-block relative rise.
Unknown explicit flat-roof region -> `E_ROOF_REGION_AMBIGUOUS`, without a fallback
to another region. Conflicting production roofs return no partial building and
the next valid compile must reproduce its clean baseline.

## Six production families

All positive cases use the full ComponentPlanCompiler. Existing fixtures were
reused for composed, different-eave, wall-abutment and stepped roofs.

- FR01: rectangular GABLE and HIP, locked rise, full final states and real roof source.
- FR02: equal-eave L / T / CROSS production fixtures, retained Level-2 scope.
- FR03: existing different-eave orthogonal GABLE production composition.
- FR04: existing lower GABLE / SHED against a taller wall.
- FR05: regular rectangular courtyard GABLE / HIP, exact maximum Y, open sky preserved.
- FR06: unchanged historical `oct19_crash_1.normalized.json` stepped fixture, loaded
  with the existing transitional compatibility stamp, never rewritten on disk.

`samples/phase_02_4_2_5_a/manifest.json` records actual counts. Each compressed JSON
contains every final folded voxel (XYZ/full state/source), all identified roof
voxels with their production writer, per-writer actual coverage, courtyard band
evidence and production execution records. Non-roof cells lacking source metadata
remain unattributed; no writer is invented for them. The renderer produces actual
height maps and complete voxel sections for every sample; courtyard HIP and
different-eave roofs also have voxel axonometric renders. These are data-driven
roof renders, not Minecraft screenshots or full facade aesthetic acceptance.

Reproduce with the Java tests, then `python scripts/export_composite_roof_evidence.py`
(matplotlib/numpy needed only for rendering). Uncompressed production JSON stays
under `build/reports/composite-roof-final/`.

## Java build and full regression

Full Java test task: **4161 tests, 0 failures, 0 errors, 6 skipped**, across 578 suites.
Runtime target is Java 21; local launcher is JDK 22 / Gradle 9.1.0.
`build constraintParityTest --offline --console=plain` also executes example, culture
and generator-registry checks; the complete command finished **BUILD SUCCESSFUL** in 16m14s.
Assembly examples: 43 files; culture cards: 63 files; generator registry: 39 keys;
Assembly eval: 18 cases. All passed. The schema contract smoke check also passed.

Fabric Loom emitted a Mercury `EmptyStackException` warning while remapping the
source JAR. This is separate from Java compilation, runtime mod remapping and the
test assertions. The source JAR is not certified as fully remapped by this report.

## Python regression

`python -m pytest tests -q --basetemp=../build/pytest-roof-temp
--junitxml=../build/test-results/python/pytest.xml`: **1316 passed, 1 skipped**.
Initial sandbox-temp permission errors were resolved by using a workspace-local
pytest temporary directory; no tests were removed to obtain this result.

## Constraint parity

`constraintParityTest`: **200 tests passed**, no failures/errors/skips.
Its `userStylePackTest` prerequisite: **4 tests passed**, no failures/errors/skips.

## Quality and Golden regression

`python -m eval.ci_gate --quick`: **PASS**, exit 0.
All six executed subgates passed: golden_scenarios, diversity_ci, diversity_negative,
assembly_repair_negative, constraint_parity and shape_fixtures (12 fixtures).
`--quick` skips the separate unittest subprocess; the full Python pytest suite was
already executed as recorded above. No LLM provider or network generation is
required for these offline scenarios. Expected invalid Assembly input reached
`capability_gap E_CONN_UNKNOWN_PORT`, rather than an injected preset or fake success.

## Architecture

All 19 script commands selected from the current build workflow passed, including
architecture, dead/unreachable code, active documents, generator freeze, generation
entrypoints and design authority. Final changed-file checks also passed for design authority, generation entrypoints,
active/dead-symbol documents and the panel line budget. `git diff --check` passed.

## Design authority and generation entrypoints

Both gates passed. Positive, omission/negation, novel vocabulary, model preservation
and explicit preset tests are part of the existing Python/Java suites. Added
deterministic cases cover height locks, exact roof opening ownership, inherited
overhang aliases, positive/negative XYZ translation, explicit sky protection,
audit on/off parity and a real failed production compile followed by a clean compile.
The old CD03 material/geometric fallback was removed; it now uses final roof writer
identity and exact allowed inner-eave evidence.

## Support limits and remaining integration work

Regular rectangular courtyard slopes and the six existing production families are
the acceptance scope. Arbitrary-angle / polygon intersections, curved traditional
roofs and Level-3 multi-roof construction are not added or certified. Noncentral
complex courtyard ridge networks are not promoted to a verified capability by this
patch. Per-voxel occupancy/protection remains authoritative; capability probes do
not grant writes. No Minecraft live-world preview/confirm/undo session or provider
generation was run, and no remote CI success is claimed.

The full-width slab/support filling conventions of existing pitched roofs remain;
these exports expose all thickness voxels and do not claim a redesigned uniform
one-voxel shell. Further thickness and complex asymmetric-ridge aesthetics belong
to Phase 02.4.2.5-B. Phase B must also cover broader mixed courtyard-plus-low-wing,
same-host multi-elevation roof, and setback-plus-explicit-sky combinations beyond
the established six fixtures before claiming universal composite-roof completion.
