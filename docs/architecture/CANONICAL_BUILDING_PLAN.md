# Canonical building plan

External protocol: **`LlmPlan` JSON** (evolving). `BuildingSpec` is a **legacy adapter** input for explicit whole-structure generation, not a parallel design authority.

## Sub-modes (one canonical document)

| Sub-mode | Fields | Authority |
|----------|--------|-----------|
| Component | `components[]` | Primary |
| Program | `plan_program`, `plan_skeleton` | Same plan; geometry program from LLM |
| Patch | `mode=patch`, `patch` | Incremental edits |
| Capability failure | `plan_status`, `capability_gap` | No compile; replan |

## Design authority vs geometry executor

Two layers keep routing contracts precise without rewriting deterministic solvers:

| Layer | Meaning | Examples |
|-------|---------|----------|
| **Design authority** | Who owns the component plan (LLM / typology / assembly payload) | `generation_authority=TYPOLOGY` on a stair keeps typology as the design owner |
| **Geometry executor** | Which deterministic algorithm materializes patches | `STAIR_COMPONENT` runs `StraightStairComponentGenerator`; `COMPONENT_PIPELINE` runs registry → typology → structure stages |

Typology may **reuse** COMPONENTS-family geometry executors (e.g. stairs) when the plan already specifies endpoints, width, and materials. Provenance on [`RoutedGenerationResult`](../../src/main/java/com/formacraft/server/generation/component/adaptor/RoutedGenerationResult.java) records both: `authority=TYPOLOGY`, `executor=STAIR_COMPONENT`.

Invalid `generation_authority` strings are rejected at **Java parse** ([`LlmPlanParser`](../../src/main/java/com/formacraft/common/llm/parser/LlmPlanParser.java)); omitted values default to `COMPONENTS` at resolve time only.

## New metadata (optional, backward compatible)

### `plan_meta`

| Key | Type | Meaning |
|-----|------|---------|
| `generation_mode` | string | e.g. `component`, `program`, `patch`, `structure_adapter` |
| `generation_authority` | string | `COMPONENTS` \| `TYPOLOGY` \| `ASSEMBLY` \| `CAPTURED_LIBRARY` \| `SKELETON` — routing contract (see [GenerationRouteContract](../../src/main/java/com/formacraft/server/generation/component/adaptor/GenerationRouteContract.java)); default `COMPONENTS`. Also on `components[].params`. `STAIR` / `STAIR_SYSTEM` / `STAIRS` use the stair executor only under `COMPONENTS` or `TYPOLOGY`; forbidden under `ASSEMBLY`, `SKELETON`, `CAPTURED_LIBRARY`. |
| `allow_typology_empty_fallback` | boolean | Under `COMPONENTS`, allows typology executor when the component base is empty (component params override plan_meta). |
| `allow_structure_empty_fallback` | boolean | Under `COMPONENTS`, allows structure adaptor when the component base is empty (component params override plan_meta). |
| `allow_compiler_satellites` | boolean | **Opt-in:** absent/false → AI owns satellites (`E_DESIGN_INCOMPLETE` if MASS shell incomplete). `true` → Java may infer FACADE/ENTRANCE/ROOF/CROWN (tagged COMPILER_INFERRED / TECHNICAL_DEFAULT). Python normalizer stamps this explicitly. |
| `design_requirements` | object | Keys `facade` / `entrance` / `roof` / `crown` / `circulation` → `REQUIRED` \| `OPTIONAL` \| `OMITTED` \| `UNSPECIFIED`. `circulation=REQUIRED` enables [BuildingCirculationValidator](../../src/main/java/com/formacraft/server/compiler/BuildingCirculationValidator.java). |
| `circulation_scope` | string | With circulation REQUIRED: omit → `BUILDING_LOCAL`; present must be `BUILDING_LOCAL` or `CONNECTED_COMPLEX` else `E_CIRCULATION_SCOPE_INVALID`. See [CirculationScope](../../src/main/java/com/formacraft/common/generation/design/CirculationScope.java). |
| `circulation_host_links` | string | With circulation REQUIRED: omit/`ROOT` → attached masses prove walk from independent root entry to each standable region (R26/R29). `DIRECT` → also each direct `host_id` edge must walk from the **parent's own** standable cells to each child region (`E_CIRCULATION_HOST_LINK_BLOCKED` on failure). Illegal token → `E_CIRCULATION_HOST_LINKS_INVALID`. See [CirculationHostLinks](../../src/main/java/com/formacraft/common/generation/design/CirculationHostLinks.java). |
| `capability_report` | object | See below |

**Fallback policy** ([GenerationFallbackPolicy.java](../../src/main/java/com/formacraft/common/generation/routing/GenerationFallbackPolicy.java), matrix in [GenerationFallbackMatrix.java](../../src/main/java/com/formacraft/common/generation/routing/GenerationFallbackMatrix.java)): authority controls empty-base typology/structure fallback separately from typology *replace*. Default `COMPONENTS`: registry priming only — no typology or structure empty fill unless `allow_typology_empty_fallback` / `allow_structure_empty_fallback`. **Those explicit flags apply only under `COMPONENTS`**; `TYPOLOGY` / `CAPTURED_LIBRARY` / `ASSEMBLY` / `SKELETON` ignore them and follow policy only. Non-empty typology replace under `COMPONENTS` still requires `allow_typology_override` on the component. Dedicated authorities must not silently fall back to another executor; mismatch → `E_GENERATION_AUTHORITY_CONFLICT`.

| Authority | Typology empty (base) | Structure empty (base) | `allow_typology_empty_fallback` | `allow_structure_empty_fallback` |
|-----------|----------------------|------------------------|-----------------------------------|----------------------------------|
| COMPONENTS | policy (false) | policy (false) | enables typology empty | enables structure empty |
| TYPOLOGY | policy (true) | policy (false) | ignored | ignored |
| CAPTURED_LIBRARY / ASSEMBLY / SKELETON | false | false | ignored | ignored |

### `capability_report`

| Field | Values |
|-------|--------|
| `status` | `SUPPORTED`, `COMPOSABLE`, `NEEDS_REPLAN`, `UNSUPPORTED` |
| `reason` | machine code |
| `message_zh` | optional player text |

Shared enum: [GenerationCapability.java](../../src/main/java/com/formacraft/common/generation/routing/GenerationCapability.java).

### `design_sources`

Map of param name → source enum (plan-level and/or `components[].params.design_sources`):

- `USER_EXPLICIT` — must not be silently changed
- `AI_PLANNED` — must not be silently changed
- `DERIVED_GEOMETRY` — Java may refine within constraints
- `TECHNICAL_DEFAULT` — deterministic defaults OK

Implemented in [DesignParamSource.java](../../src/main/java/com/formacraft/common/generation/design/DesignParamSource.java), [DesignProvenance.java](../../src/main/java/com/formacraft/common/generation/design/DesignProvenance.java), and alias groups in [DesignParameterRegistry.java](../../src/main/java/com/formacraft/common/generation/design/DesignParameterRegistry.java). **LLM output should use snake_case canonical keys** (e.g. `window_ratio`, not `windowRatio`).

**Roof geometry:**

- Explicit `roof_thickness` (alias `thickness`, retaining design source) on single-layer ordinary GABLE/HIP roofs means the number
  of vertical occupied layers below each sampled surface cell, including the surface.
  Valid range is integral 1..64, subject to the existing 200,000 voxel construction
  budget. Surface height/pitch/material remain authored. Gable end closure is separate
  from this shell and may fill below it. Missing thickness keeps historical support
  fill; the inherited numeric 1 is TECHNICAL_DEFAULT and does not opt into a thin shell.
  Flat plates support authored thickness 1; larger values and multilayer thickness
  return `E_ROOF_THICKNESS_UNSUPPORTED` pending independent layer/interior-clearance contracts.
  Unsupported specialty thickness contracts return `E_ROOF_THICKNESS_UNSUPPORTED`;
  invalid values return `E_ROOF_GEOMETRY_INVALID`. Connectivity/attachment checks still
  apply: a requested thin shell must not silently gain filler to bridge an unsupported gap.

- `components[].dimensions.height` = component bounding box height (not ridge rise).
- `params.roof_height` / `params.roof_pitch_degrees` = explicit roof rise design params ([RoofPitchGeometry](../../src/main/java/com/formacraft/common/generation/component/util/RoofPitchGeometry.java)). Invalid explicit values (height ≤ 0, pitch ∉ (0, 89), non-numeric) → `E_ROOF_GEOMETRY_INVALID`. When both are set they must agree within ±1 block or compile fails with `E_ROOF_GEOMETRY_CONFLICT`. Generators must not fall back to technical defaults for invalid explicit params.
- Technical `span/3` capped at 8 applies only when neither rise param is set.
- `roof_type=none` is an explicit opt-out ([ExplicitDesignPolicy](../../src/main/java/com/formacraft/common/style/ExplicitDesignPolicy.java)): no roof geometry; hosted ROOF contradicting the host opt-out → `E_EXPLICIT_DESIGN_CONFLICT`.

**Supported `roof_type` tokens** (explicit values only; unknown explicit values → `E_ROOF_TYPE_UNSUPPORTED`, not silent flat):

`flat`, `gable`, `hip`, `double_gable`, `xieshan`, `xuanshan`, `pyramid`, `cone`, `dome`, `mansard`, `none` (omit roof). Omitted `roof_type` may derive from style/genome defaults via [RoofTypeCatalog](../../src/main/java/com/formacraft/common/generation/component/util/RoofTypeCatalog.java).

**Facade / openings:**

- Explicit `window_aspect` must not be overridden by features (`large` → punch) or style inference (`arrow_slit`). Incompatible explicit `window_aspect` + `window_style` → `E_WINDOW_ASPECT_CONFLICT` ([FacadeDesignValidator](../../src/main/java/com/formacraft/server/compiler/FacadeDesignValidator.java)).
- Feature-based aspect inference applies only when `window_aspect` is omitted.

**Floor layout:**

- Authority for storey spacing is [ResolvedFloorLayout](../../src/main/java/com/formacraft/common/generation/component/util/ResolvedFloorLayout.java) (and [ResolvedComponentGeometry](../../src/main/java/com/formacraft/common/generation/component/util/ResolvedComponentGeometry.java)): explicit `floor_height` → else `envelope/floor_count` (≥1) → technical default 3.
- Generators must not silently raise band height with `Math.max(3, floorHeight)`. Explicit `floor_count` × `floor_height` exceeding envelope height → `E_FLOOR_LAYOUT_OVERFLOW`.

**Mass / roof / plate alignment (Round-8/9/10/11/12/13/14/15/16/17/18/19/20/21/22/23/24/25/26/27):**

- Plan occupancy authority is [ResolvedFootprint](../../src/main/java/com/formacraft/common/generation/component/util/ResolvedFootprint.java). MassMain and [ComponentFootprintMask](../../src/main/java/com/formacraft/common/generation/component/util/ComponentFootprintMask.java) (roofs/seams) share one courtyard hole: `hole = min(round(span*ratio), span - 2*wall_thickness)`, centered.
- Shared read-only aggregation: [ResolvedBuildingGeometry](../../src/main/java/com/formacraft/common/generation/component/util/ResolvedBuildingGeometry.java) = footprint + [ResolvedFloorLayout](../../src/main/java/com/formacraft/common/generation/component/util/ResolvedFloorLayout.java) + immutable facade layers (MassMain / FacadeWindows / hosted plates).
- Compile-scoped cache: [BuildingGeometryContext](../../src/main/java/com/formacraft/common/generation/component/util/BuildingGeometryContext.java) (`begin` / `putMass` / `end` in [ComponentPlanCompiler](../../src/main/java/com/formacraft/server/compiler/ComponentPlanCompiler.java)) so mass, facade, and plates share one host geometry instance.
- Hosted interior plates (`extrude_mode=plate` without terrace/bridge role): occupancy clip via [HostedPlateOccupancy](../../src/main/java/com/formacraft/common/generation/component/util/HostedPlateOccupancy.java) against host footprint (+ stepped layers). Prepare AABB-insets by `wall_thickness` **only for INTERIOR** (Round-13); irregular voids clipped at emit time.
- Plate Y (Round-12/14/15): storey snap only for **INTERIOR** + inferred. TERRACE/BRIDGE never use interior `floor_count` snap. Bridge `connection_level` sets Y only for inferred plates; explicit Y must match `hostOrigin + level * floor_height` or → `E_BRIDGE_LEVEL_CONFLICT` (never silently overwrite). Role envelopes: INTERIOR `[0..height]`, TERRACE `[0..height+1]`, BRIDGE no single-host height gate.
- Bridge dual-host (Round-14–39): always-on bridge gate via [BridgeWalkability](../../src/main/java/com/formacraft/common/generation/component/util/BridgeWalkability.java) proves **deck↔host/target storey region reps at plate Y** (prefer standable `interiorFloorCell` when present; fixed sample void OK — e.g. courtyard ring). Reach taxonomy: `CONNECTED` / `PATH_BLOCKED` (`E_BRIDGE_PATH_BLOCKED`) / `SEARCH_LIMIT` (`E_WALKABILITY_SEARCH_LIMIT`) / `REGION_SCAN_LIMIT` (`E_CIRCULATION_REGION_SCAN_LIMIT` — scan budget, not a blocked portal; compile fixture `bridge_region_scan_limit`). Single-compile reuse via [CirculationAnalysisContext](../../src/main/java/com/formacraft/common/generation/component/util/CirculationAnalysisContext.java): shared `PlannedOccupancy` (active path ignores caller occupancy) + storey-scan cache keyed by **Component identity** + storeyY + slot offset (not `component_id` strings; missing/duplicate ids cannot cross-hit). **R37**: `begin` builds Occupancy before activating; compiler wraps `begin` in `try`/`finally`; cached vs uncached `BuildingCirculationValidator` must agree (test guard). **Opt-in** when `design_requirements.circulation=REQUIRED`: [BuildingCirculationValidator](../../src/main/java/com/formacraft/server/compiler/BuildingCirculationValidator.java) + `circulation_scope` / `circulation_host_links` — bridge loop requires deck join to ≥1 target region + host entry→≥1 target region; `bridgeStartEntries` uses host-link entries / `complexRoot` only (**no** `interiorFloorCell` fallback). Host masses via [MassComponentKinds](../../src/main/java/com/formacraft/common/generation/component/util/MassComponentKinds.java). **Attached**: acyclic; root host-link never uses ownGround; goals are [StoreyWalkRegions](../../src/main/java/com/formacraft/common/generation/component/util/StoreyWalkRegions.java) reps. `circulation_host_links=DIRECT` adds parent-own→child region edges (`E_CIRCULATION_HOST_LINK_BLOCKED`). Illegal host_links → `E_CIRCULATION_HOST_LINKS_INVALID`. **R38–R40**: Python interior stair envelope fit may translate/rotate/shorten landing but must keep upper-floor contact; Java compile proves standable landing + floor opening (`stair_upper_landing_walkable`). Exterior `connectorAccess` permits only approach paving / eaves / doorway footing / **to**-neighborhood platforms. **R39**: `findCollision` rejects solid prior patches **inside** BuildingVolume (partition/column), not only surface cells — fixtures `exterior_stair_midsection_foreign_{wall,partition,column}`. **R40**: host-scoped wall decorate via `SurfaceOwnershipLedger` (`host_id`/`building_id` must match surface owner); exterior stair width vs column gap and terrace `clearHeight` blocked by rail/eave (`exterior_stair_width_exceeds_column_gap`, `exterior_stair_terrace_clearheight_blocked`). Exterior doorway / outdoor stand / full `BridgeEndpoint` / sparse `MAX_CELLS` / BFS result cache deferred. Room-ID / VoxelShape still out of scope. Fixtures include `bridge_region_scan_limit`, `circulation_courtyard_bridge_upper_ring`, `circulation_courtyard_bridge_portal_blocked`, aerial / cycle / scope invalids.
- Host binding (Round-12/13): unknown `host_id` → `E_HOST_ID_UNRESOLVED`; missing `target_host_id` on bridge → `E_TARGET_HOST_ID_REQUIRED`; interior missing host geometry → `E_HOST_GEOMETRY_MISSING`; duplicate mass `component_id` → `E_DUPLICATE_COMPONENT_ID`.
- Explicit `plate_role` catalog: [PlateRoleCatalog](../../src/main/java/com/formacraft/common/generation/component/util/PlateRoleCatalog.java). Unknown explicit token → `E_PLATE_ROLE_UNSUPPORTED`. Omit role → INTERIOR. Terrace/bridge skip footprint clip **and** wall inset (Round-13).
- Explicit `plan_type` catalog: [PlanPatternCatalog](../../src/main/java/com/formacraft/common/generation/component/util/PlanPatternCatalog.java). Unknown explicit token → `E_PLAN_PATTERN_UNSUPPORTED` (never silently becomes rectangle).
- Explicit `shape` / `footprint_shape` catalog: [FootprintShapeCatalog](../../src/main/java/com/formacraft/common/generation/component/util/FootprintShapeCatalog.java). Unknown explicit token → `E_FOOTPRINT_SHAPE_UNSUPPORTED`.
- Explicit `shape=circle` + explicit non-courtyard `plan_type` (cross / l_shape / cut_corners) → `E_FOOTPRINT_COMBINATION_UNSUPPORTED`.
- Style / features / genome must **not** invent mass topology (`plan_type`). [StyleIntentResolver](../../src/main/java/com/formacraft/common/style/StyleIntentResolver.java) only disambiguates explicit rectangle shape → `plan_type=none`; Gothic/Chinese labels alone do not force cross/courtyard/cut_corners.
- `alignRoofToMass` copies host `wall_thickness` / plan pattern params onto roofs so mask matches the mass shell.
- Explicit `courtyard_ratio` is not clamped to 0.2–0.6. Key present but non-numeric / `<=0` / `>=1` → `E_COURTYARD_RATIO_INVALID`; legal but unbuildable → `E_COURTYARD_GEOMETRY_CONFLICT` ([MassDesignValidator](../../src/main/java/com/formacraft/server/compiler/MassDesignValidator.java)).
- Explicit `wall_thickness` has no fixed cap of 4. Key present but non-numeric / `<=0` → `E_WALL_THICKNESS_INVALID`; hollow masses require `2 * thickness < min(width,depth)` else `E_WALL_THICKNESS_UNFIT`.
- `alignRoofToMass` must not raise a locked/explicit `overhang` from roof bbox; mismatch → `E_ROOF_OVERHANG_CONFLICT`.
- Explicit `arm_width` / `l_cut` / `corner_cut` exceeding footprint−2 → `E_PLAN_PATTERN_UNFIT` (no silent truncate of explicit sizes in resolve).

**MassMain fidelity notes (Round-7/8/9/10/11/12/13 audit):**

| Param / behavior | Preserved? | Notes |
|------------------|------------|-------|
| `dimensions` | yes | envelope respected; plate mode separate |
| `roof_type=none` | yes | clears mass-embedded roof |
| `window_style=none` / `suppress_windows` | yes | blocks default window fill |
| `entrance_type=none` | yes | blocks default door fill |
| explicit `void_ratio` | yes (R7) | size heuristic must not re-hollow/solid override when ratio is set |
| `courtyard_ratio` | yes (R8/R9) | no aesthetic clamp; INVALID vs CONFLICT gates |
| `wall_thickness` | yes (R8/R9) | no cap at 4; INVALID vs UNFIT; shared via ResolvedFootprint |
| footprint / courtyard hole | yes (R9) | `ResolvedFootprint` sole occupancy authority |
| explicit `plan_type` / `shape` | yes (R10) | catalog gate; UNSUPPORTED not silent rectangle |
| circle + cross (etc.) | yes (R10) | `E_FOOTPRINT_COMBINATION_UNSUPPORTED` |
| style → plan topology | no (R10) | style must not invent `plan_type` |
| hosted interior plate clip | yes (R11) | host footprint+layers; not AABB-only |
| `plate_role` terrace/bridge | yes (R11–R15) | skip clip+inset; role Y envelopes |
| explicit plate Y | yes (R12/R14/R15) | snap only INTERIOR+inferred; bridge level conflict |
| plate `host_id` | yes (R12) | unresolved / missing geometry → `E_*` |
| bridge `target_host_id` | yes (R14–R38) | required; bridge gate = deck↔plateY region reps; `REGION_SCAN_LIMIT` ≠ `PATH_BLOCKED` (compile fixture `bridge_region_scan_limit`); circulation starts from `hostLinkEntries` / `complexRoot` |
| `design_requirements.circulation` | yes (R22–R38) | `REQUIRED` enables validator; else skip |
| `circulation_scope` | yes (R23–R38) | omit → LOCAL; illegal → `E_CIRCULATION_SCOPE_INVALID` |
| `circulation_host_links` | yes (R27–R38) | omit/`ROOT` vs `DIRECT`; illegal → `E_CIRCULATION_HOST_LINKS_INVALID` |
| attached `host_id` entry | yes (R24–R38) | root host-link + region reps; DIRECT parent-own edges |
| storey walk regions | yes (R27–R38) | `StoreyWalkRegions` multi-rep in **occupancy/world frame**; **CirculationAnalysisContext** (R35–R37) shares occupancy + storey scans for one compile — cache keyed by **Component identity** + Y + offset; active path always uses held occupancy; **R37** `begin` Occupancy-then-ACTIVE + try/`end`; cached≡uncached validate codes. **Internal ground start** (R32) is a ground-storey region rep — not exterior doorway proof. **Bridge ends** (R33–R34) region reps at plate Y; `SCAN_LIMIT` → `E_CIRCULATION_REGION_SCAN_LIMIT`. **Independent** masses: `BUILDING_LOCAL` → ownGround; `CONNECTED_COMPLEX` → complexRoot. Footprint AABB area > `MAX_CELLS` (4096) → `E_CIRCULATION_REGION_SCAN_LIMIT` (sparse scan + BridgeEndpoint / exterior-doorway / BFS cache are future work) |
| interior stair envelope fit | yes (R38) | Python `_fit_straight_stairs` may translate/rotate/shorten; must keep upper-floor landing contact (no silent disconnect) |
| exterior stair connectorAccess | yes (R38–R39) | endpoint neighborhood only; midsection through foreign mass → `E_CIRCULATION_EXTERIOR_CONFLICT` (`exterior_stair_midsection_foreign_wall`) |
| exterior stair interior solids | yes (R39) | Exterior flights: `findCollision(..., rejectInteriorSolids=true)` checks solid shell anywhere in BuildingVolume (partition/column); interior flights keep surface-oriented carve. Doorway air + `connectorAccess` still exempt |
| exterior stair width / clearHeight | yes (R40) | Patch-level: stair `width` exceeding column gap → `E_CIRCULATION_EXTERIOR_CONFLICT`/`E_PATCH_CONFLICT` (`exterior_stair_width_exceeds_column_gap`); terrace landing with rail/eave blocking `clearHeight` → same (`exterior_stair_terrace_clearheight_blocked`) |
| interior stair landing walk | yes (R39) | compile must yield standable upper landing + floor clearance (`stair_upper_landing_walkable`) |
| surface ownership decorate | yes (R40) | `DECOR_DETAIL` wall material replace (`remove`+`place` → `DECORATE`) only when `host_id`/`building_id` matches surface `owner`; erase of registered surfaces still denied; door/window/roof surfaces not replaceable by decor |
| `host_id` cycle | yes (R25–R29) | digraph cycle → `E_CIRCULATION_HOST_CYCLE` |
| host mass kinds | yes (R23–R29) | `MassComponentKinds` + attachment / acyclic / resolveIndependentHost |
| unique `component_id` | yes (R13) | `E_DUPLICATE_COMPONENT_ID` |
| `overhang` vs roof bbox | yes (R8) | conflict, not silent max |
| `arm_width` / `l_cut` / `corner_cut` | yes (R8) | unfit when explicit > footprint−2 |
| `floor_count` / `floor_height` | yes (R8) | `ResolvedFloorLayout` shared by Mass+Facade |
| `setback_ratio` | yes | clamped only to [0,1]; not rewritten |
| default doors/windows without features | technical | only when not explicitly disabled |

**Parse boundary:** both [`LlmPlanParser.parse`](../../src/main/java/com/formacraft/common/llm/parser/LlmPlanParser.java) and `parseAndValidate` reject invalid `generation_authority`; [`ComponentPlanCompiler`](../../src/main/java/com/formacraft/server/compiler/ComponentPlanCompiler.java) also rejects via `E_INVALID_GENERATION_AUTHORITY` if a plan bypasses parse.

## BuildingSpec mapping (legacy adapter)

| BuildingSpec use | Canonical direction |
|------------------|---------------------|
| `outputFormat=buildingspec` | Adapter until converted to LlmPlan or explicit module |
| `extra.landmark` / `template` / `assembly` | Explicit TemplateExecutor — OK |
| Unmatched `BuildingType` | **NEEDS_REPLAN**, not silent `house` |
| Null type / null spec | **UNSUPPORTED** (no tower/house substitute) |
| Catalog-mapped types (e.g. `CUSTOM` → `house`) | Explicit `building_type_catalog` hit, not silent fallback |

## Python schema

Optional fields added in [llm_plan_json_schema.py](../../python_backend/app/models/llm_plan_json_schema.py) (`strict=False` path).

## Gradual merge milestones

1. All ChatPanel BUILD traffic → LlmPlan with complete satellites (no compiler infer).
2. BuildingSpec only for city/composite/explicit structure modules.
3. Structure generators registered as geometry/template plugins keyed by explicit plan references.

See updated [MIGRATION_LLMPLAN_VS_BUILDINGSPEC.md](../MIGRATION_LLMPLAN_VS_BUILDINGSPEC.md).

## Roof execution contract — Phase 02.4.3-A.1

`components[].params` remains the roof design authority; `RoofGeometryContract.parameters`
normalizes a copy for execution. No second plan or aesthetic preset is introduced.
The supported operations and conditional parameter combinations are recorded in
[the A.1 delivery report](PHASE_02_4_3_A_1_DELIVERY_REPORT.md).

- `roof_height` on pitched sampled surfaces is an occupied elevation count N;
  the eave-to-peak elevation difference is N−1. It is not the number of filled voxels
  in every column. FLAT retains its historical one-course plate with height as an
  envelope budget; physical plate thickness is separately constrained to 1.
- Scalar `roof_pitch_degrees` specifies the secant of the principal sampled face,
  including declared overhang, with rounded elevation difference. It is not a local
  curved-profile tangent or Minecraft stair collision angle. GABLE uses the run
  perpendicular to the resolved ridge, SHED uses its whole directional run, HIP
  uses the nearest principal ridge run, XIESHAN exposes principal and end runs.
  Unequal rectangular PYRAMID face runs cannot all share one scalar pitch; report
  a capability gap. Specialty profiles, derived double layers and nonrectangular
  domains also require a richer per-face contract before accepting scalar pitch.
- Integer half-run, full-run and XIESHAN end-run helpers are shared by the pitch
  solver and emitting height fields. Explicit height + pitch must agree within
  one occupied elevation level. Authored values outrank technical defaults.
- Ridge aliases (`ridge_axis`, `ridgeAxis`, `ridge_direction`, `ridge_dir`,
  `gable_axis`) resolve once. Equal-priority contradictory aliases fail; user
  values outrank AI values, which outrank compiler/technical defaults. Explicit
  null, unknown enums, fractional integers, nonfinite values and overflow fail.
- `double_eave` / `eave_tiers` and their aliases are validated together. Supported
  legacy two-tier execution inherits the resolved gable axis at both layers;
  no new independent roof-layer design model is implied.
- Explicit unimplemented `roof_curve` / `corner_lift`, specialty nonlinear generic
  profiles and inapplicable ridge axes return structured diagnostics. Keeping a
  JSON field is not evidence of execution. `linear` is an identity *additional*
  profile; on JUANPENG it leaves the intrinsic sine profile intact.
- `RoofSurfaceQuery.ApexGeometry` is a read-only fact derived from the existing
  PYRAMID frame, not a design override or PLACE grant. Its continuous center and
  nearest lattice binding candidates remain distinct from a rounded highest
  voxel platform. Coordinate translation preserves the fact without adding height.

Missing-field legacy style inference is still an audited limitation. It cannot
replace locked explicit type/height/profile/overhang/axis in the paths hardened
here; global tower prose cannot redesign foreign-host roofs.

### Phase 02.4.3-B.0 execution entry clarification

Scalar-pitch capability follows the actual bound ComponentFootprintMask /
ResolvedFootprint sampling domain, not shape-field presence. A complete rectangle
with an explicit mask or NONE pattern remains eligible; an irregular roof without
scalar pitch retains its existing native/masked capability. Native L-shaped HIP
can consume the existing explicit profile sampler, verified at final voxel level.

Effective layers resolve before validation, pitch, thickness and emission. Exact
legacy double-eave markers may supply COMPILER_INFERRED tiers only when both
structured layer fields are absent. Explicit false/1 beats those hints. Cross-field
technical companions yield to authored height/pitch or bool/tier decisions; two
contradictory authored fields still require a diagnostic/replan. Higher provenance
survives host inheritance; equal-rank local parameters may specialize the host.
The internal compiler_suppressed_roof switch is not inherited design authority.

Roof parameter gaps preserve component/host identity, original parameters,
provenance and capability context. Existing flat-coverage automatic repair is not
a general roof-parameter repair service. B.0 verifies this boundary without
claiming an online LLM repair or adding a parallel planning/repair architecture.
