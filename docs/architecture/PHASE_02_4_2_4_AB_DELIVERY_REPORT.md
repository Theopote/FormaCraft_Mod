# Phase 02.4.2.4-A/B Delivery Report

**Courtyard Roof Domains & Inner/Outer Edge Extraction**

Baseline: `d1241182c2fd7a30c2c7b5d45394ee262ffe520e`  
Scope: Task0 high/low entry gate + Tasks A–F analysis (no courtyard eave execution).

## Capability freeze

| Area | Status |
|---|---|
| High/low different-eave local join (02.4.2.3) | **Frozen** — Task0 entry gate only |
| Level-3 multi-roof construction | **Frozen / not started** |
| Curved surface intersection | **Frozen / not started** |
| Courtyard domain / void classification | **Analysis implemented** |
| Inner/outer boundary + normals | **Analysis implemented** |
| Eave capability contract | **Evidence / deny gates only** |
| Courtyard roof write / JunctionGrant expand | **Not authorized this batch** |
| Inner/outer eave execution (02.4.2.4-C) | **Not started** |

## Task0 — High/low entry gate

| Item | Result |
|---|---|
| Sparse occupancy counter-example A={6,10} B={7,8} | **Fixed** — no continuous-interval trim |
| RoofId rename material flip | **Fixed** — equal-height seam uses geometric prefer / refuse; trim never picks by roofId |
| Empty roof roles authorize all PLACE | **Fixed** — surface occupancy required |
| `RoofCompositionAudit.StrategyRecord` | **Added** — strategy, actual eaves, trim/seam counts |
| `production_differentEaveL_mustCompose` | **Strengthened** — DifferentEaveLocalJoin + trim>0 + `lastAcceptedByWriter` (no `isRoofish`) |

## Tasks A–D — Courtyard analysis

| Component | Role |
|---|---|
| `CourtyardRoofDomain` | Coverable domain, COURTYARD vs EXTERIOR_RECESS vs CSG_VOID / ATRIUM overlay |
| `CourtyardRoofBoundary` | OUTER/INNER/CONCAVE/CONVEX/PROTECTED edges + outward normals + segments |
| `CourtyardEaveCapability` | Read-only probes; DENY_AUTO_CAP / DENY_OPEN_TO_SKY / DENY_FOREIGN_HOST |
| `CourtyardRoofAudit` | Compile-scoped read-only records |
| `ComponentPlanCompiler` | Records analysis when audit enabled; no write path change |

Reuses: `RoofExposedSurface.enclosedInteriorHoles`, `SpatialDomainQuery`, `BuildingGeometryContext`, `ProtectedVoidIndex`, `MassBooleanComposition`.

## Task E — CY regression

`CourtyardRoof02424ABTest` covers CY01–CY16 (coordinates, normals, connectivity, empty-mask, budget incompleteness, analysis toggle parity, existing roof smoke).

## Task F — Production samples

See `docs/architecture/samples/phase_02_4_2_4_ab/`:

- **A** rectangular enclosed courtyard  
- **B** U-shaped open recess  
- **C** two independent courtyards  

Exports are analysis-domain evidence (cover, voids, edges), not courtyard roof construction.

## Design authority

- Classification: **GEOMETRY** / **HARD_CONSTRAINT** diagnostics.  
- No keyword building routers, no style presets, no mass mutation to fit roofs.  
- Kind enums are void/edge types, not write grants.

## Verification run (this batch)

```
gradlew test --tests RoofDifferentHeight02423ERelationTest
             --tests RoofDifferentHeight02423EExecTest
             --tests CourtyardRoof02424ABTest
```

Result: **PASS** (36 tests).

Broader Java/Python/quality/architecture gates: run after this report in the same change set when available.

## Explicit non-goals (stop here)

- No courtyard slope construction  
- No JunctionGrantIndex expansion for courtyards  
- No change to accepted equal-eave / different-eave write semantics beyond Task0 gates  

**Ready to request:** Phase 02.4.2.4-C — Inner/Outer Eave Execution.
