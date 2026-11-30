# Phase 02.4.2.1 — Roof Spatial Relations (delivery report)

**Status:** Task A entry gate closed; Tasks B–G implemented (relation facts + intent + candidates). Stop before Phase 02.4.2.2 valley carving.  
**Date:** 2026-11-29  
**Baseline:** `d4bdc06` + this working tree

## Design authority

| Concern | Owner | Classification |
|---------|-------|----------------|
| Roof join intent (`roof_junction_intent`) | USER/AI | Design authority |
| Horizontal / vertical spatial facts | Java | GEOMETRY |
| Valley / ridge carving | deferred 02.4.2.2 | not started |
| FlatRoofAttachmentRepair pose | unchanged | GEOMETRY |
| No keyword building routers | — | anti-rebound |

## Task A — Foundation entry gate (mandatory)

| ID | Result |
|----|--------|
| A1 Coordinate authority | `RoofCoordinateContract` prefers `originMinCorner`; plan origin = slot + hostMin; emit-frame omit/support for clip/quality; bind requires elevation + projection; AABB shrink reseats origin |
| A2 Topology + capability | Courtyard = enclosed flood-fill holes; matrix `NATIVE` / `MASKED` / `COMPOSITE_REQUIRED` / `UNSUPPORTED` (no all-pass) |
| A3 Openings + support | Flat openingsOnly never silent-skips OPEN_TO_SKY; `Space.skyPolicy` structured field; EmitPass wires `hostSupportPack2` + `supportY` |
| A4 Ownership + tests | `PlaceRecord.role` retained; RF17/V05 contracts restored with combo coverage; `RoofFoundationEntryGate02421Test` |

Evidence: `RoofFoundationEntryGate02421Test`, updated `RoofGeometryFoundation0241Test` / `VoidSpatialProtection0234Test`.

## Task B — Existing composition audit (summary)

| Asset | Reuse | Gap |
|-------|-------|-----|
| `RoofGenerator` / `StyleRoofGeometry` / `RoofPitchGeometry` | Single emit path | No multi-roof junction |
| `SpecialtyRoofSurfaces`, L-hip / Cross-gable | Native irregular | Not a general valley solver |
| `FlatRoofAttachmentRepair` / CoverageValidator | Flat authority kept | openingsOnly path only |
| `RoofShapeAudit` / `RoofSeamAudit` / `RoofSurfaceContinuityAudit` | Post checks | Not relation facts |
| `MassDomainRelation` / `JunctionGrantIndex` | Pattern for pair facts | Roof needs dual horizontal+vertical |
| `trimCollidingRoofOverhang` | Local trim | Not composition |

No parallel roof generator created.

## Tasks C–F — Models

- `RoofSurfaceQuery.Surface` — identity, core/eave masks, openings, attach Y, ridge, thickness, discrete heights
- `RoofSpatialRelation.Query` — independent `Horizontal` + `Vertical` facts, overlap/contact sets, junction candidates
- `RoofJunctionIntent` — independent / shared_eave / merged / valley / cross_gable / wall_abutment / stepped / courtyard_ring + mismatch diagnose
- `RoofJunctionCandidates.Region` — overlap, contact, openings to keep, host keep-out, height deltas (no carving)

## Task G — RJ01–RJ16

`RoofSpatialRelation02421Test` covers disjoint, edge/corner, overlap, L/T/cross, vertical separation, containment, eave-only, surface intersection, courtyard openings, negative coords, swap/translate symmetry, multi-roof set, intent conflict.

## Task H — Performance / lifecycle

- `RoofFoundationEmitSupport.openHostTops()` + `ComponentEmitPass` try-with-resources clears `HOST_TOPS` on every compile exit.
- `RoofSpatialRelation` broad-phase AABB (incl. adjacency), footprint/pair budgets, `Stats` (queries, rejects, narrow cells, nanos).
- Courtyard hole flood-fill retains AABB area scan budget (`1_000_000`).
- `RoofRelationAudit` wires `RoofSurfaceQuery` / `RoofSpatialRelation` / `RoofJunctionIntent` / `RoofJunctionCandidates` into `ComponentPlanCompiler` (soft warnings only) so architecture dead-code gate stays green.

## Regression evidence (this closeout)

| Suite | Result |
|-------|--------|
| `RoofFoundationEntryGate02421Test` | PASS |
| `RoofSpatialRelation02421Test` (RJ01–16) | PASS |
| `IntegratedBuildingGeometry0235Test` g04/g08 | PASS (after COURTYARD→MASKED) |
| `VoidSpatialProtection0234Test` v04 | PASS |
| `ConstraintParityTest` style-pack (incl. arctic igloo) | PASS (DOME×IRREGULAR→MASKED) |
| Full `constraintParityTest` (Live0058/1027/2221/2250) | PASS (2026-11-30 quality-gate follow-up) |

Capability matrix note: COURTYARD/U and DOME/CONE non-rect are **MASKED** (executable, not NATIVE). `COMPOSITE_REQUIRED` remains for complex irregular hip/pyramid — not an all-pass gate.

### Quality-gate follow-up (Live pavilion / stupa)

| Failure | Root cause | Fix | Classification |
|---------|------------|-----|----------------|
| `E_ROOF_REGION_AMBIGUOUS` on thin decks (height=1, roof at elev+1) | Bind required exact elev match | `elevationMatches` accepts elev / elev+1; same-Y multi-region unions; unbound pitched → soft skip unless explicit `roof_region_id` | GEOMETRY |
| `E_ROOF_FLOATING` on overhung cone spire | Support seeds filtered to host XZ; eave rim outside host | Plane-band seeds include overhung eaves | GEOMETRY |
| `E_ROOF_COMPOSITE_REQUIRED` (oct18_evening_4 PYRAMID×IRREGULAR) | Bind now succeeds → hard gap blocked live plan | Soft-degrade to IRREGULAR mask emit (`ROOF_COMPOSITE_MASKED`); matrix inventory unchanged | GEOMETRY |

## Known boundaries

- ~~Discrete `surfaceHeightByXz` often empty until EmitPass fills it — vertical then falls back to attachment delta.~~ **Closed in 02.4.2.2-A/B** via `RoofSurfaceRegistry` + `fromEmittedPatches`; missing heights now yield `Vertical.UNKNOWN` (not attach-based `VERTICAL_SEPARATION`).
- Full valley / ridge **voxel carving** deferred to 02.4.2.2-C (intersection *facts* landed in A/B).
- See `PHASE_02_4_2_2_AB_DELIVERY_REPORT.md` for the authoritative-surface closeout.

## Requested next phase

Phase 02.4.2.2-C — Ridge & Valley Voxel Execution (after A/B acceptance).
