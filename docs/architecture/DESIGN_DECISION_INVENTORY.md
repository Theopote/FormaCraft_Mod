# Design decision inventory

Phase 02.4.3-A (foundation audit / entry repair): final OPEN_TO_SKY checks now
use actual occupied XYZ and final writer/host/semantic role through Space.evaluate,
for every component and postprocessor (HARD_CONSTRAINT). Explicit per-space grants
remain local; foreign-host role-only RESERVE grants still require matching binding.
Finite volume stays finite; upward channels never extend downward. Roof protection
uses GENERIC, the actual role used for ROOF in PatchSemanticIndex (there is no ROOF
role enum), and now honors explicit exceptions consistently. Coordinate transforms
use wide arithmetic and validate all XYZ, including sky start Y, before packing.

Thickness spelling repair preserves value/provenance (FORMAT_REPAIR): authored
`thickness` beats a TECHNICAL_DEFAULT canonical value, and authored `roof_thickness`
wins ties. Input maps stay unchanged. Flat plates accept explicit thickness 1;
>1 returns E_ROOF_THICKNESS_UNSUPPORTED pending an interior-clearance contract.
Authored specialty or multilayer thickness is diagnosed before any highest-column
rebuild; it must never discard a lower independent roof tier. No thin-shell default.

Traditional geometry repairs (GEOMETRY, exact planned operators): explicit zero and
positive overhang bound the result; style/flying-eave defaults only apply when the
field is absent. Exact yingshan literals preserve hard-gable end flushness while
xuanshan retains authored end overhang. Explicit masks retain the authored footprint
shape metadata, keeping exact occupancy authoritative and restoring the existing
hexagonal pyramid path. Rectangular PYRAMID uses four center-converging planes,
not HIP's elongated ridge. Existing masked four-plane roof compositions on other
domains remain executable; they are not advertised as native eight-facet solvers. Undersized XIESHAN fails instead of becoming FLAT.
XIESHAN consumes the authored ridge axis and the long-axis alias now follows the
actual longer span. Authored slope profiles use exact supported operator names; unknown profiles and
hall-only curve/lift fields diagnose instead of being silently ignored. Explicit
single-tier/false double_eave wins feature hints; unsupported tier counts or roof
forms diagnose. These are geometry contracts, not building-name request routing.

Remaining traditional risks are recorded in PHASE_02_4_3_A_DELIVERY_REPORT.md:
style-based missing-field inference / feature substring hints remain legacy scope;
true wing curvature, independent multilayer surfaces, arbitrary polygon facets and
surface/fill/gable/ornament subroles are not newly claimed. Existing final semantics
are exported; missing subroles are marked unclassified, never guessed from material.
No preset, building class, schema enum or keyword-to-architecture route was added.


Phase 02.4.2.5-B: roof protection preserves finite XYZ volume and per-column
OPEN_TO_SKY start Y (HARD_CONSTRAINT); it never projects protection infinitely
downward. Region masks contain only sky channels active at the roof seating plane;
actual pitched candidates additionally receive exact XYZ clipping. Coverage and
final shape/continuity consume the same roof-specific opening evidence even when
no unique top region exists. Final roof occupancy also checks upward sky channels.

Actual eave candidates use foreign CSG domains at their actual XYZ, including
diagonal positions (HARD_CONSTRAINT). Missing domains and exhausted work budgets
report capability gaps; no additional occupancy or junction grants were added.
Scoped capability evaluation retains foreign host evidence instead of Set.of().

An explicitly authored canonical `roof_thickness` now bounds vertical GABLE/HIP
shell layers before independent gable closure (GEOMETRY). Omitted thickness keeps
legacy fill and the existing numeric default 1 is stamped TECHNICAL_DEFAULT only
when absent; TECHNICAL_DEFAULT thickness never opts into an authored shell.
Explicit thickness is never silently clamped or substituted; invalid values or
unsupported specialty shell contracts return a capability gap. No global thin-shell
default, keyword, building type, preset or routing heuristic was added.

Optional final roof evidence is published only after successful full compile,
using the postprocess-aware PatchOccupancyIndex ownership map (diagnostics only).
Historical accepted writes cannot override that final owner, including equal-state
overwrites. Capture is off by default, cleared at each compile entry, and failure
publishes no terminal evidence. Test exports include exact roles, openings, bindings,
wall-execution records, full states and reproducible source/input/geometry hashes.

Phase 02.4.2.5-A: rectangular courtyard wings normalize their two-sided run by
`floor((wing-1)/2)`; roof surface roles and stair directions use the sampled final
height field (GEOMETRY). Authored roof type, rise, materials and provenance remain
unchanged. No building/style keyword, enum, preset or technical design default was added.

Roof generation, protection clipping and coverage exemptions now consume the same
`RoofFoundationEmitSupport.BindResult` region and omit mask (HARD_CONSTRAINT).
`RoofHostBinding` no longer imports plan-space host-global audit sets into host-local
geometry; explicit OPEN_TO_SKY protection cannot be cancelled by eave allowances.
Unknown explicit flat-roof regions return `E_ROOF_REGION_AMBIGUOUS`; an unbound
roof no longer receives inferred openings from every host region. Band probes
require matching region/elevation evidence or a unique local match within two blocks.

Courtyard opening exemptions use a roof-specific key and exact attachment coordinates;
ordinary host-scoped door/window authority remains separate (HARD_CONSTRAINT).
Capability checks use the bound band and the individual roof's overhang, never another
band's host-global denial. Explicit roof overhang aliases replace the inherited MASS
alias group before merge (FORMAT_REPAIR preserving USER_EXPLICIT / AI_PLANNED).
Production roof source records fill missing component writer IDs for evidence only;
these IDs confer no additional occupancy or junction permissions.

Stair-surface slope promotion now preserves design-locked roof height and pitch
(HARD_CONSTRAINT; removed DESIGN_OVERRIDE for USER_EXPLICIT / AI_PLANNED).
The existing promotion remains available for unlocked technical/compatibility values;
it no longer raises a planned four-block roof to suit stair material.

Compiler reentry without original request text no longer reruns keyword class merging on the plan echo (removed DESIGN_OVERRIDE). Explicit roof reconciliation and server seal verification remain active.

The precise phrase 藏式白塔 provides a weak tower hint (NONBINDING_HINT). It cannot qualify a request for scaffolding or override a confident model declaration. Bare 塔 remains open-ended.

Weak building-class suppressors apply within the same punctuation-delimited clause (NONBINDING_HINT). A pavilion mentioned in a separate clause no longer suppresses a courtyard hint.

The shared garden vocabulary no longer uses 现代 / modern to suppress a weak courtyard hint (NONBINDING_HINT). Style and building composition can coexist in the original request.

Java building-class keyword hints continue scanning after a negated occurrence of a marker (NONBINDING_HINT), matching Python's handling of later positive occurrences.

The Java keyword extractor stops extended negation at the Chinese modifier boundary 的 (NONBINDING_HINT). The shared Python intent baseline is replayed in Java for keyword-only cases.

Request intent vocabulary loading requires the shared versioned asset (HARD_CONSTRAINT on deployment). Java loads it from the mod resources. A standalone Python deployment can set `FORMACRAFT_REQUEST_INTENT_VOCAB_PATH` to the deployed copy of that same asset. Missing or incompatible assets raise an explicit loading error.

Building research `_expand_search_queries` no longer appends hardcoded `stadium` / `deconstructivism` for every architect hint (DESIGN_OVERRIDE removed). Architect queries use `architect_hint["style"]` dynamically (NONBINDING_HINT). Vision-identified `building_name` re-expands search queries before `multi_source_search` (FORMAT_REPAIR). `_DESIGN_BY_RE` requires an explicit 设计/作品/风格/操刀 verb so ordinary 「X的Y」 modifiers remain building names (FORMAT_REPAIR).

The shared request vocabulary parses explicit exclusions for doors and windows separately from porch, doorway and window ornament exclusions (FORMAT_REPAIR). Compound 门窗 exclusions preserve both user constraints.

Building-class keyword hints skip short Chinese 带…的 feature modifiers and no longer treat 塔刹 as a whole-building marker (NONBINDING_HINT). Both extractors retain the complete original request for planning and extract other constraints from the original text.

English keyword hints recognize a single optional article between a negation and its marker (NONBINDING_HINT). Negation remains local to the marker in both Python extraction and Java compatibility extraction.

Removed radius from the legacy Roman-temple disambiguation cue list in Python and Java. Radius alone carries geometry information and does not change the declared building class.

Building research, classification, vision and search HTTP calls inherit the enclosing planning stage deadline (HARD_CONSTRAINT). SDK retries are disabled for the bounded classification, synthesis and vision attempts.

When vision identifies `building_name`, research refreshes and truncates queries to `_building_research_max_queries()` and may set `should_search=True` if `research_mode() != "off"` (NONBINDING_HINT). This does not invent a typology or style; it only enables open-world lookup for the vision-reported name (including `named_only` / image+minimal text paths that previously skipped search).

`PatchOccupancyIndex` keeps authored PATH/ROAD ground cells against later COURTYARD/COURTYARD_SPACE/PLAZA/PAVING writers even when gravity remap makes materials identical (GEOMETRY). Same-material ownership steal must not let a garden plate last-write-wins over an approach path.

LlmPlan multi-building / site trunk (2026-11-24): prompt site composition (distinct `building_id` hosts + PATH/ROAD `params.from`/`params.to` / waypoints) is NONBINDING_HINT only — never auto-routes “城市/街区/campus” into CitySpec/`CityBuilder` (those remain EXPLICIT_TEMPLATE / `outputFormat=buildingspec` compat). `PathStripUtil` + `PathComponentGenerator`/`RoadGenerator` emit a world-free polyline strip when endpoints are authored, else keep AABB pads (GEOMETRY). `LlmPlanPathSmartEmit` prefers `RoadPlanner` A* when world+anchor+endpoints are present; empty A* soft-warns `PATH_ASTAR_EMPTY` and falls back to the polyline registry path — no silent city redesign (GEOMETRY).

Facade aesthetic post-pass knobs (`facade_relief`, `window_trim`, `weathering`, `lighting_style`, `lighting_density`) are optional StyleAttributes / params (TECHNICAL_DEFAULT when absent from `style_profile`; USER_EXPLICIT `none`/`flat`/`no_complex_decor` wins). Composition lines in `llm_plan_system_prompt` (silhouette, base–shaft–cornice, 60-30-10) are NONBINDING_HINT only. Java owns deterministic sub-voxel trim, +1 relief pad, and PLACE_ONLY lighting — never substitutes building typology. WindowOrder / DetailEnhancement / Lighting clip PLACE cells to `PostProcessWriteScope` before merge (GEOMETRY); seed-only scope expands Chebyshev pad=1 so missing volume AABBs do not hard-fail as `out_of_scope_place`. Opening-only incremental patch plans (FACADE_WINDOWS / ENTRANCE / bounded glass PRIMITIVE after IncrementalWindowQuery) skip DetailEnhancement / WindowOrder / DetailRule / Lighting / MaterialVariation (GEOMETRY) so a 2×2 insert stays ~4 cells. DetailEnhancement skips mid-air relief into courtyard/skywell columns that already have ground pad and clear air above (GEOMETRY).

Build requests pass a bounded planning budget to the Python executor (HARD_CONSTRAINT). Inference waits and LlmPlan provider attempts respect the remaining budget, and disconnected or cancelled callers stop new inference attempts. Design choices are unaffected.

Secondary component generators (tower / balcony / terrace / wall / courtyard / crown / chimney / gate / path / road) resolve materials via explicit params → `DynamicPaletteResolver` / style palette → technical default (`ComponentMaterialResolver`) (FORMAT_REPAIR). This does not invent style; it applies already-authored materials or `style_attributes` so accessories match the main mass.

Tower circular footprints use `radius = (min(width,depth)-1)/2` so even declared boxes do not overpaint by one cell (GEOMETRY). Hollow towers place roof/battlement cells before the interior skip so the top disk seals (GEOMETRY). Spiral stairs place one facing-tagged tread per Y with a floor hole (GEOMETRY). JSON null material params skip `getOrDefault`→`"null"` traps via `ComponentParamParsers.stringParam` (FORMAT_REPAIR).

Entrance facing tokens are normalized (trim/case/N-S-E-W aliases) with slot/SOUTH fallback instead of raw `Facing.valueOf` (FORMAT_REPAIR). Balcony railings omit the host-wall edge so the door bay stays walkable (GEOMETRY). `attach_side` names the wall-attached edge directly; `facing` is the outward cantilever and opens the opposite edge when `attach_side` is absent (FORMAT_REPAIR). Tower spiral treads face the next step around the ring and floor decks leave headroom above the current and two lower treads (GEOMETRY).

Local chat reference images use bounded, player-owned chunks and a single-use build reference token (HARD_CONSTRAINT). Only the visual analysis call receives inline image bytes. Planner context uses visual observations and an opaque source label (NONBINDING_HINT).

Chat image URL attachments use existing build references. An unreadable image produces `E_REFERENCE_IMAGE_UNAVAILABLE` before text-only planning (HARD_CONSTRAINT). Successful visual observations remain advisory (NONBINDING_HINT).

Raw sweep and tension cable ops report out-of-range authored values for fields clamped by the executor (HARD_CONSTRAINT). Omitted values retain executor defaults, and matching alias precedence preserves valid parameters.

Ordinary LlmPlan exposes existing spline sweep and tension cable geometry (NONBINDING_HINT). Python diagnoses malformed raw path points, cable anchors and sag without rewriting valid parameters (HARD_CONSTRAINT). These operations share bounded in-place Assembly repair.

Approximate total heights such as `约高 20 格` and `高 20 格左右` do not mint Java height seals (NONBINDING_HINT). A successful floor-layout critique that changes body height carries a preview notice. Explicit exact heights retain the existing server constraint.

An explicitly qualified `尽量` storey count is a soft preference (NONBINDING_HINT). Bounded floor-layout critique can revise it and provide a preview notice. Unqualified counts retain their existing validation (HARD_CONSTRAINT), and Java does not reapply the soft count as an explicit total.

Floor envelope diagnosis compares required storey space against the authored body height rather than the effective geometry helper dimensions (HARD_CONSTRAINT). A short single storey therefore remains visible to critique.

The one-round floor layout critique also accepts `E_FLOOR_ENVELOPE` diagnostics (HARD_CONSTRAINT). Feedback identifies the body and required/available height. The same acceptance guard preserves roofs and other unrelated geometry.

Removed the one-block floor-band datum resize and hosted roof relocation (DESIGN_OVERRIDE). The building contract reports `E_FLOOR_ENVELOPE` for the authored overflow without changing the body or roof.

Roof intent enrichment uses the canonical roof material resolver before the legacy palette-role fallback (FORMAT_REPAIR). Scalar roof material takes precedence over the standard palette roof role consistently with emission.

Roof palette and scalar roof material resolution preserve valid authored block-state properties (FORMAT_REPAIR). Explicit state values are parsed before descriptive material resolution. The roof executor retains authority over shape-specific geometry.

The ordinary roof material resolver reads the existing `roof` role in `palette`, `materials`, or `block_palette` when scalar roof material is omitted (GEOMETRY). The same lookup feeds early ID validation (HARD_CONSTRAINT); per-component roof materials still take precedence during emission.

Explicit roof block IDs and states are validated before compiler material fallback (HARD_CONSTRAINT). Missing IDs and invalid states produce a field-specific `E_MATERIAL_INVALID`. Descriptive roof material vocabulary retains compatibility resolution.

Roof intent repair keeps base materials in the plan and leaves same-family stair/slab shaping to the roof generator (GEOMETRY). The existing stair-shaped roof preference still reaches the executor.

Ordinary LlmPlan normalization tags model-authored direct and Assembly stair treads with node-local `AI_PLANNED` before component defaults (FORMAT_REPAIR). Omitted treads are left for registered family resolution. FBD programs retain their separate material contract.

Stair tread preprocessing preserves node-local `AI_PLANNED` and server-sealed tread choices before attempting any shape or family substitution (HARD_CONSTRAINT). Unsupported authored values reach executor diagnostics. Untagged compatibility inputs retain existing revision behavior.

Assembly stair flights with an authored floor and omitted tread resolve a registered variant of that floor (GEOMETRY). If no variant exists, the flight reports the existing invalid stair material diagnostic (HARD_CONSTRAINT). Level landings can use the floor without requiring a matching tread.

Direct straight stairs resolve an omitted tread through the selected floor's registered family (GEOMETRY). A floor without a stair variant reports `E_STAIR_COMPONENT_INVALID` (HARD_CONSTRAINT). Explicit tread choices and the existing all-missing stone-brick default still work.

Geometry evidence trims and deduplicates exact source URLs before applying the citation limit (FORMAT_REPAIR). Every distinct citation must still appear among the sources shown during research (HARD_CONSTRAINT).

Malformed optional material, color or spatial relationship descriptions are omitted without dropping valid geometry and proportions (FORMAT_REPAIR). Geometry evidence still passes through the existing source URL admission check.

Building research can attach source-backed relative proportion ranges and material or color observations to geometry evidence (NONBINDING_HINT). The existing URL admission check applies to each observation. Unknown measurements stay absent, and the LLM chooses the executable geometry and materials.

Malformed optional proportion ranges are omitted without dropping the source-backed geometry observation (FORMAT_REPAIR). Both planning paths explicitly prioritize user omissions over research evidence (HARD_CONSTRAINT).

Explicit interior clearance is checked against authored storey bands and envelope height (HARD_CONSTRAINT). The contract no longer changes them to fit (removed DESIGN_OVERRIDE). The LlmPlan critique loop gets one attempt for this conflict and retains the original layout with structured diagnostics on failure.

Net-height repair must satisfy the original clearance requirement on the same targets and preserve any previously satisfied building requirements, including those on the repaired mass (HARD_CONSTRAINT).

Net-height correction candidates may revise the diagnosed mass height and storey layout. The original footprints, materials, placement and other component fields are compared before accepting the candidate (HARD_CONSTRAINT).

Net-height correction also preserves plan-wide execution inputs, including programs, skeletons, patch data and plan metadata (HARD_CONSTRAINT).

The default prompt centralizes slot-relative coordinates and component anchor conventions (GEOMETRY). Stair guidance describes flight-local endpoints without imposing a common anchor mode on shells, roofs or floor plates.

The default planning prompt replaces its expanded Assembly catalog with an index of executable types (NONBINDING_HINT). Raw geometry contracts and graph endpoint syntax remain visible. Shared request context no longer proposes residential wall thickness, storey height or rectangular styling for every request.

When Assembly diagnostics identify only raw Bézier, revolve or loft op parameters, repair candidates may edit those ops in place (HARD_CONSTRAINT). Other operations and component geometry must match the prior plan. An out-of-scope candidate retains the original diagnostics.

Ordinary LlmPlan exposes the existing BEZIER_SURFACE input contract and shared-edge guidance (NONBINDING_HINT). Raw Assembly ops validate the control grid and sampling parameters without rewriting them (HARD_CONSTRAINT). Patch placement, curvature and material remain model-authored.

Ordinary LlmPlan exposes the existing REVOLVE_SURFACE Assembly geometry contract (NONBINDING_HINT). Python validates authored radial profiles and sampling parameters in raw Assembly ops (HARD_CONSTRAINT). Profiles, materials, placement and tier composition stay model-authored.

LlmPlan normalization records authored mass height and storey height as `AI_PLANNED` before component defaults (FORMAT_REPAIR). It no longer grows mass height from a floor-count text hint (removed DESIGN_OVERRIDE). The compiler can diagnose conflicting locked geometry.

Floor layout overflow respects plan and component design-source locks on envelope height and storey height (HARD_CONSTRAINT). If the geometry cannot fit without changing locked values, the compiler reports `E_FLOOR_LAYOUT_CONFLICT` at the component path and preserves the authored layout.

Office storey repair no longer rewrites authored circular footprints, storey bands, or building height from office keywords (removed DESIGN_OVERRIDE). Explicit footprint handling uses the shared host-scoped path, and floor overflow remains subject to the compiler's existing geometry checks.

The ordinary LlmPlan normalization entrypoint checks fixed landmark modules and registered native STRUCTURE typologies against the current human message before migration and again after all normalization and repair stages (HARD_CONSTRAINT). Unauthorized routes become a capability gap. Explicit landmark presets retain compatibility conversion.

The authorization check covers the Java router's legacy `typology`, `referenceLandmarkId` and `referenceLandmark` parameter aliases (HARD_CONSTRAINT). Explicit typology selection grants access to that typology alone. An additional fixed landmark reference requires the matching explicit preset.

Legacy context routing accepts only an exact preset ID from the current user message (HARD_CONSTRAINT). Research routing is expressed by the planning contract without duplicating a profile-derived authoritative block.

Culture retrieval no longer derives fixed executor instructions or preset example parameters from name matches, culture cards, or building knowledge. Its compatibility routing description accepts only a registered preset from the current user message (EXPLICIT_TEMPLATE).

Legacy MODULE insertion from request text reads only `userMessage` (HARD_CONSTRAINT). A missing current message no longer falls back to the assembled `requestText`.

The legacy MODULE compatibility sanitizer no longer accepts a research profile. It requires an explicitly selected preset before conversion or insertion and leaves unauthorized plans to the normalization diagnostics (HARD_CONSTRAINT).

Stage P routing summaries and capability exposure require current user opt-in before advertising fixed executors (HARD_CONSTRAINT). Unbound research types remain available as composition evidence.

The research system override checks native typology and landmark preset IDs against the current user request before issuing fixed-executor instructions (HARD_CONSTRAINT). A stale profile alone cannot authorize the route.

Shared research typology notes describe the explicit opt-in boundary (NONBINDING_HINT). They no longer prescribe a whole-building component layout or bridge ratios. Explicit routes use the active planner's execution contract.

The legacy long-form research prompt applies the same explicit opt-in rule as the compact prompt (NONBINDING_HINT). A profile typology alone does not instruct the planner to select a whole-building executor.

Single-stage research prompts treat scale hints, distinctive traits and reference blueprints as optional evidence within the user's requested scope (NONBINDING_HINT).

Pane-style windows use a registered pane variant from the chosen glazing palette when the component omits a block (TECHNICAL_DEFAULT). Component materials take precedence, and the existing clear-pane default covers absent or unsupported palette shapes.

Stained window styles use registered stained glazing from the plan palette when available (TECHNICAL_DEFAULT). A combined stained-pane style keeps the pane shape. Blue is the existing color default when compatible palette glazing is unavailable.

Wood lattice window execution resolves a selected plank material to its registered fence family (GEOMETRY). Explicit fence IDs keep precedence and existing descriptive wood/default handling remains available.

Wood-lattice / fence / iron-bars façades stay coplanar (`thickness=1`, recess off) so seal and frame votes see host-wall neighbors (GEOMETRY). Forced depth-2 recessed glazing applies only to solid pane styles clearing an inner floor or second shell.

`WindowSealCompiler` / `WindowEditScopeResolver` seal against planar face groups, not only AABB hull faces (GEOMETRY). Recessed niches therefore still find a sealable inward lattice face.

`SurfaceOwnershipLedger` treats every captured ROOF cell as window-protected (GEOMETRY). Flat and pitched roofs both refuse façade punches that would open coverage holes. `FlatRoofCoverageValidator` perimeter exemptions require opening provenance (`authorizedOpenings`); bare `isOpeningLike` is not enough (HARD_CONSTRAINT, Phase 01.4). Interior punches remain hard failures. `no_complex_decor` forces `lighting_style=NONE` and skips Lighting placements on opted-out volumes (HARD_CONSTRAINT).

Wrap/host-aligned `FACADE_WINDOWS` REMOVE niches clear stale mass WINDOW expectations at those cells so `OpeningMaterialAudit` follows the recessed façade capture (GEOMETRY). Portal headroom carves also `reserveClearance` the wall-face walkable sill at plate Y so wrap-façade recess cannot open a deck-to-interior bridge hole (GEOMETRY).

`MaterialVariationPostProcessor` skips `protectedClearance` cells (GEOMETRY). Authored light fixtures (`PRIMITIVE` / `DECOR` / `LIGHTING` glow blocks) may occupy a façade opening cell without `allow_patch_overwrite` (GEOMETRY). Authored `CHIMNEY` shafts may overwrite colliding opening writers on the same cell the way they already pierce mass/roof/foundation (GEOMETRY).

User-locked glazing takes precedence over the lattice material at the window surface (HARD_CONSTRAINT). Generation and the opening material audit share the same lattice resolution rule.

Explicit wood-lattice fence states are preserved at emission (FORMAT_REPAIR). The opening material audit compares block identity independently of connection and waterlogged state.

Shape-preserving material adaptation shares the registered block family lookup across stairs, slabs, walls, fences and panes (GEOMETRY). A missing compatible variant retains the captured block and connection state.

Explicit stair floor and support block states pass through plan preprocessing and are resolved by the shared strict parser (HARD_CONSTRAINT). A malformed block state receives the existing stair material diagnostic. Omitted values and FBD material roles still flow through the executor's palette path.

Nested Assembly stair ops and graph components preserve explicit tread values during material preprocessing. Java resolves stair strings with the shared block-state parser and returns an Assembly diagnostic for incompatible stair material (HARD_CONSTRAINT). Omitted treads and FBD roles retain their existing resolution.

Straight-stair normalization preserves explicit iron-block tread input. Java reports incompatible stair geometry through the existing capability gap (HARD_CONSTRAINT). The backend no longer substitutes stone bricks.

The direct stair executor diagnoses unregistered explicit stair, floor or support blocks (HARD_CONSTRAINT). The removed cracked-stair alias table no longer replaces authored materials; absent treads still use the shared family default.

Plan material preprocessing preserves explicit tread values for direct stair components and stair-tagged STRUCTURE components (FORMAT_REPAIR boundary). The executor validates block identity and shape. Legacy material fallback remains scoped to other consumers.

The existing missing-stair compatibility path supplies its host floor material and leaves the tread field absent (TECHNICAL_DEFAULT). Java resolves the registered stair family. The rule applies to generated flights and does not change authored tread values.

Ordinary stair guidance exposes floor-family tread inference and an explicit tread override (NONBINDING_HINT). The circulation example leaves the floor material to the model and preserves requested enclosure and roof choices.

Assembly STAIR_SYSTEM uses a declared floor block's matching stair family as a fallback only when the stair field is absent (TECHNICAL_DEFAULT). Explicit stairs and configured palette selection keep precedence.

Straight stairs, interior stair inference and structure accessory repair infer a stair block from the authored floor's registered block family only when the stair material is absent (TECHNICAL_DEFAULT). The existing stone-brick default covers families without stairs. Explicit stair block and state values reach the existing geometry executor.

`MaterialFallbackPolicy` and `StraightStairComponentGenerator` share `StairComponentIdentity` so tread/floor/support fidelity does not depend on a `stair:` feature tag (FORMAT_REPAIR identity). After normalize preserves authored tread ids, `StairTreadMaterialRevision` maps unexecutable LLM treads via the material family (TECHNICAL_DEFAULT). Node-local `AI_PLANNED` and server-sealed `USER_EXPLICIT` treads (`UserConstraintContract`) block remapping; an unsealed `USER_EXPLICIT` or `stairs_explicit` marker does not (HARD_CONSTRAINT). Provenance maps (`design_sources`, `_param_sources`, `_server_verified_sources`, seal) are opaque and are never revised as block ids (FORMAT_REPAIR). Nested `STAIR_SYSTEM` ops use the op node's own sealed sources and do not inherit a parent Assembly `stairs` seal. Sealed invalid treads stay intact and the executor reports `E_STAIR_COMPONENT_INVALID`. Cross-family stone-brick substitution is never applied to sealed user-explicit treads.

`RequestIntentInjector` extracts explicit stair-tread materials from FormaRequest text (stair/tread cue + known material literal) and seals the uniquely bound direct stair component or nested `STAIR_SYSTEM` op (HARD_CONSTRAINT). Ambiguous or missing targets emit `E_STAIR_TREAD_HOST_SCOPE` without guessing a host. LLM `design_sources` never mint the seal.

`HostAttachmentTree` tracks descendants by component index so `host_id` attachments without `component_id` still follow floating mass/tower Y snaps once (GEOMETRY).

Floating tower/mass snap only accepts support surfaces whose top is at or below the target base (GEOMETRY). Roofs and other volumes above the target never count as support. Explicit stilts/floating/raised markers preserve authored elevation (HARD_CONSTRAINT). Independent multi-`MASS_MAIN` plans snap per building; a mass sitting on another mass keeps its authored stack height. Components that declare `host_id` to the mass are satellites/plinths, not landing pads (GEOMETRY). A mass that already owns a hosted `FOUNDATION`/`BASE` keeps its authored elevation — raised towers with plinths must not flatten onto terrain (HARD_CONSTRAINT). Without external support and without a hosted plinth, only unambiguous mid-air elevations (`y >= 6`) snap to terrain — modest podiums keep authored Y (HARD_CONSTRAINT). Vertical support XZ checks require real area intersection of half-open footprints — face-adjacent contact alone is not a bearing surface (GEOMETRY). `ComponentPlanCompiler` snaps masses before towers so unhosted towers re-evaluate support after hosts move (GEOMETRY).

`FoundationGenerator` emits the aligned/authored foundation height. Heights above the resource bound (64) return `E_FOUNDATION_HEIGHT_LIMIT` instead of silent truncation (HARD_CONSTRAINT). Visible plinths keep authored width/depth/height and true-center under the host via `ComponentSatelliteAligner` (GEOMETRY); `ComponentFoundationEnforcer` does not expand them to cover the mass (HARD_CONSTRAINT — aesthetic podium ≠ buried support). Structural foundations that stretch to the mass floor must actually fill that span. Component `foundation_block` / `material` precede style palette resolution and preserve legal BlockState properties via `BlockStateStringUtil.fromState`; air/fluids/replaceable plants/empty-collision blocks (e.g. torch) and gravity/`FallingBlock` materials (sand, gravel, anvil, …) yield `E_FOUNDATION_MATERIAL_INVALID` instead of silent `GravityBlockPolicy` remaps (HARD_CONSTRAINT). `ExplicitMaterialPolicy` protects `foundation_block` with the same `canonical()` identity the emit pass uses, so default material variation cannot rewrite locked foundation voxels. `MaterialFallbackPolicy` does not rewrite unresolvable `foundation_block` into stone bricks. Full-pipeline contracts live in `FoundationFinalPatchContractTest`.

`FloatingMassSnapRepair` processes primary masses bottom-up by Y so overlapping stacked bodies without `host_id` converge regardless of component list order (GEOMETRY). `ComponentFoundationEnforcer` expands hostless non-plinth foundations only onto sole/uniquely XZ-overlapping same-slot `MASS_MAIN` bodies — never `MASS_SECONDARY` decks/bridges, distant non-overlapping primaries, or the slot-wide mass union (GEOMETRY).

`ComponentSatelliteAligner` binds hostless foundations/bases only when the slot has exactly one `MASS_MAIN` (GEOMETRY). Multiple primary masses without `host_id` leave the authored foundation in place instead of preferring the first mass in the slot. Facades/roofs may still use a uniquely nearest same-slot mass.

Closed-top `MASS_MAIN` clear-height checks require body height covering floor + clear cells + ceiling band (`count * max(floor_height, clear+1) + 1`) (HARD_CONSTRAINT). Under-height terrain-log samples keep `E_NET_HEIGHT_CONFLICT` instead of silent growth.

`FinalGeometryAcceptanceTest` measures interior clear cells from compiled `BlockPatch` voxels (GEOMETRY), not only the JSON height formula. It also checks floating multi-mass landing, roof-as-non-support through the compiler path, `roof_type=none` envelope bounds, and hostless multi-mass foundation placement preservation.

`StackedTowerGeometryFixtureReportTest` exercises live_acceptance fixtures for observable morphology (GEOMETRY): multi-host pavilion gardens keep separated footprints and roof solids at/above open-pavilion tops; huizhou/arched/modern houses keep openings, ground-band doors, thin flat roofs, and mid-band solids; no-window wood houses emit zero glass/pane; xieshan shrines keep roof solids at/above the hall; temple compounds keep courtyard and hall footprints. Dense-eaves `STRUCTURE` pagodas that need `ServerWorld` report UNCOVERED instead of pretending BlockPatch success. Preview confirm identity covers `ConfirmedPlanIdentity` patchHash/planId stability and `PreviewStorage` digest order-independence on collapsed cells — not live `BuildPreviewPipeline.prepare()` / world apply.

**Anti-rebound (2026-11-22):** `RequestIntentInjector` (~2999 LOC) and `building_contract.py` (~1690 LOC) must not absorb further regex/hard geometry patches for each defect. Prefer diagnose (`capability_gap` + details) → bounded repair guard → re-preview compile, as with `FlatRoofCoverageValidator` / `FlatRoofRepairGuard` (HARD_CONSTRAINT process rule; see `AI_DESIGN_AUTHORITY_GUARDRAILS.md`).

BuildingProfile carries optional, bounded geometry evidence for Stage P (NONBINDING_HINT). Research synthesis records the actual snippet sources and applies the evidence limit after validation and deduplication (HARD_CONSTRAINT). The planning model chooses form, dimensions and executable operators from the request and evidence.

When both research and massing stages are enabled, source-backed geometry observations are also available to the preliminary massing call (NONBINDING_HINT). The final planner can revise the draft to satisfy the user and the geometry contract.

Stage P treats research scale, skeleton, visual observations and distinguishing features as evidence (NONBINDING_HINT). Its system guidance no longer requires copying the researched skeleton or features.

The Assembly repair boundary rejects candidates that drop every authored Assembly component, change unrelated components or alter the plan-wide mode, anchor, layout, constraints or palette (HARD_CONSTRAINT). Malformed masses with nested Assembly remain in repair scope. Rejected candidates retain the original diagnostic. The model owns revisions inside Assembly and can report an explicit capability gap.

Ordinary planning exposes the existing LOFT_SURFACE section contract (NONBINDING_HINT). Matching ordered profiles are validated before execution (HARD_CONSTRAINT). Point-count diagnostics identify the authored profile field and report expected and actual counts. Profile shape, placement, caps and materials remain model-authored.

Hard-coded or inferred **architectural** choices (not pure geometry). Used as Phase 4–5 backlog. Line numbers are approximate — re-verify on edit.

Assembly repair guidance preserves the authored composition and reports unsupported geometry (NONBINDING_HINT). Request-aware validation rejects a fixed Assembly preset unless the user explicitly requested that exact ID (HARD_CONSTRAINT). Offline fixture validation can still validate preset schema and IDs without request context.

Ordinary Assembly validates explicit SHELL_BOX dimensions, floor spacing and rotation against the executor's supported ranges before repair (HARD_CONSTRAINT). Valid values pass through unchanged. Omitted fields retain the existing executor contract.

Ordinary Assembly checks raw operation names against the Java engine catalog (HARD_CONSTRAINT). Python uses the exported catalog when available and reports the offending operation before repair. Java independently rejects unknown operations during plan validation.

Assembly graph validation requires an exact registered geometry type or alias (HARD_CONSTRAINT). Python reads the exported Java catalog to report unsupported types before repair and to check known ports. Java validates independently before emitting geometry. The existing surface-offset executor and alias are included in the registry.

Assembly graph connection lists must be arrays of objects when supplied (HARD_CONSTRAINT). Python and Java report malformed lists and entries at their authored paths so malformed links cannot silently become independent components.

Assembly graph connection endpoints must reference a component (HARD_CONSTRAINT). A raw coordinate is supported as a route waypoint, while an endpoint may use coordinates as offsets on an explicit component reference. Python and Java report unusable endpoints before execution.

Graph endpoint checks use the executor's existing port spelling rules and accept declared custom ports (FORMAT_REPAIR). Validation preserves the authored names and coordinates.

Python checks shell endpoint availability when the graph omits both footprint dimensions (GEOMETRY). In that case the Java port resolver exposes axial and explicitly declared custom ports. The validator does not insert dimensions or move endpoints.

Built-in graph shell ports use the same positive base edges as closed SHELL_BOX geometry (GEOMETRY). This aligns even-sized shells without changing component dimensions or overriding custom port coordinates.

Built-in graph shell ports follow the shell's authored base rotation (GEOMETRY). Java uses the same rotation and voxel rounding as wall emission. Custom ports retain their supplied coordinates.

Graph shell emission recognizes the same long-form dimension aliases as its port resolver (FORMAT_REPAIR). Canonical short fields take precedence and existing omission defaults are retained.

Graph shell top ports and shell emission share the existing 18-block wall-height default (TECHNICAL_DEFAULT, only for omitted height in valid plans). Authored heights take precedence and the top port keeps its last-wall-row convention.

An explicitly supplied Assembly graph must be an object and its component list must be an array of objects (HARD_CONSTRAINT). Executable raw ops do not suppress malformed graph diagnostics.

Ordinary Assembly reports ambiguity when both raw ops and a nonempty component list are supplied (HARD_CONSTRAINT). The existing repair loop asks for one complete representation so execution never silently drops the other geometry.

Authored Assembly graphs keep their components and connections at one location (HARD_CONSTRAINT). A nested graph cannot mask supplied top-level graph data. Java checks the input before legacy macro and preset expansion.

Assembly geometry validation identifies raw ops by their executable `op` and graph components by the executor's `type`/ `op` precedence (FORMAT_REPAIR). The existing graph alias `BOX_SHELL` is checked against the same constraints as `SHELL_BOX`. The payload is preserved.

Adaptive terrain padding for model-authored Assembly ops, graphs or FBD derives its footprint from final load-bearing blocks at the adapted ground elevation (GEOMETRY). Elevated overhangs and floating platforms participate in support diagnostics but do not create ground pads. Explicit flatten, stilt and preset-only paths keep their prior contracts.

The ordinary planning catalog exposes model-authored Assembly ops and graphs for free-form geometry (NONBINDING_HINT). The closed SHELL_BOX example shows how to combine explicit rotation and taper without a building-name route. Dedicated FBD intent remains separate. No executor or geometric parameter is selected by the catalog.

Optional `SHELL_BOX.topScale` is owned by the user or planner. Java applies the same interpolated section to wall, floor, clearing and roof (GEOMETRY). Missing input retains scale 1 as a technical default. Explicit 1 also retains constant dimensions. The backend reports invalid scales and taper on open walls through the existing Assembly repair loop (HARD_CONSTRAINT). Java independently enforces the same geometry boundary before placement.

Closed SHELL_BOX treats width and depth as cell counts even when they are even (GEOMETRY). Walls, decks and clearing share the same local boundaries before rotation. Open colonnade positioning retains its existing contract.

Closed twisted SHELL_BOX interiors use the same destination-cell sampling as decks (GEOMETRY). FBD preflight includes a conservative rotated-sample budget (HARD_CONSTRAINT). No new design default is introduced.

Closed twisted SHELL_BOX floors and roof decks sample destination cells against the rotated footprint (GEOMETRY). This avoids holes from independently rounding source cells. Candidate samples remain metered, and no design defaults are added.

Twisted closed SHELL_BOX wall edges fill face-adjacency gaps introduced by rounding (GEOMETRY). The join stays near the original edge and uses the adjacent wall material. No new design defaults or presets.

`PRIMITIVE trapezoid` adds a geometry operator, not a building category (GEOMETRY). The model supplies the envelope and required `end_width`. Java interpolates the centered horizontal profile and emits `E_PRIMITIVE_GEOMETRY_INVALID` for missing or out-of-range input. No preset or design default is added.

Mid-level ASSEMBLY architectural ops `ARCADE_SERIES` / `BUTTRESS_ARRAY` / `DRUM_DOME` / `LOUVER_SKIN` / `CANTILEVER_TIER` are composable GEOMETRY operators (not typology/presets). The model supplies high-level architectural parameters; Java performs deterministic voxelization under shared write budgets. Prompt lines are NONBINDING_HINT selection guidance only — no keyword→building-class router. Illegal parameter combinations throw; unsupported shapes remain `capability_gap`, not template substitution.

CSG child detail aliases for wall thickness, polygon sides, triangle mode, Voronoi and Möbius parameters take precedence over inherited values (FORMAT_REPAIR). This adds no geometry defaults.

CSG child aliases for top radius, axis radii and sector angles override inherited values of the same fields (FORMAT_REPAIR). The parser and inheritance share the existing aliases and add no defaults.

CSG child rotation (all three axes) and radius aliases override inherited values for the same parameter (FORMAT_REPAIR). No design defaults or supported tokens were added.

CSG child shape and extrusion aliases take precedence over inherited values for the same field (FORMAT_REPAIR). The child's authored geometry is preserved across equivalent parameter spellings, with no new defaults.

Malformed PRIMITIVE CSG containers or list entries return `E_PRIMITIVE_CSG_INVALID` (HARD_CONSTRAINT). Validation stops before any voxel emission, preserving the authored operation sequence without partially applying it.

Unknown explicit PRIMITIVE extrusion modes return `E_PRIMITIVE_EXTRUDE_MODE_UNSUPPORTED` (HARD_CONSTRAINT). Missing modes keep the existing solid default, and existing plate aliases retain their behavior.

Explicit unknown PRIMITIVE CSG operations raise `E_PRIMITIVE_CSG_OP_UNSUPPORTED` (HARD_CONSTRAINT). The existing omitted-operation union default and accepted operation aliases remain available.

Explicit unknown PRIMITIVE shape tokens now return `E_PRIMITIVE_SHAPE_UNSUPPORTED`, including CSG child shapes (HARD_CONSTRAINT). This removes the unrequested box substitution. The existing omitted-kind default and documented aliases remain accepted.

The core prompt provides a PRIMITIVE box as an optional example for linear details (NONBINDING_HINT). It no longer demands variation on every repeated request. Geometry, placement, material and omission remain model or user decisions. No route or default is added.

Component emission failures expose component identity, host and executor diagnostics when available. Empty native STRUCTURE output suggests a supported geometry representation (NONBINDING_HINT). The compiler retains the capability gap and does not replace the model's component.

Flat-roof retry scheduling preserves the original coverage gap when the compile queue is full or the worker throws. Stale tickets suppress delivery (HARD_CONSTRAINT). No design fields or defaults are added.

If a flat-roof repair candidate fails background compilation, its diagnostic is recorded under the original coverage gap. The original remains the reported failure (HARD_CONSTRAINT), and the candidate cannot request another repair.

Flat-roof repair preflight reuses target and provenance validation before requesting a proposal (HARD_CONSTRAINT). Missing or ambiguous IDs and fully locked targets preserve the original diagnostic without a model call.

Java decodes flat-roof repair proposals without scalar coercion and rejects duplicate keys or trailing JSON (HARD_CONSTRAINT). Valid proposals retain the model's exact integer rather than letting transport change its value.

Flat-roof repair proposals are model-owned. The backend accepts one horizontal integer edit for one diagnosed flat roof. The Java off-thread preview path independently checks the owner, part, user provenance and edit bounds (HARD_CONSTRAINT), then compiles a candidate once with repair disabled. Width and depth proposals are capped at 256 blocks and position deltas at 256 blocks for this retry. No design defaults are added.

Flat roof coverage diagnostics include the sources assigned to the failing host part (GEOMETRY). This adds evidence for repair without changing plan fields or adding defaults.

Legacy MODULE-to-typology conversion merges registry and reference defaults before authored parameters, matching Java's precedence. Previously reference defaults could replace authored geometry, such as an explicit bridge span of 120 with 180. This change narrows an existing explicit-template compatibility rule without adding defaults or authorizing a new route.

The FBD prompt gate treats an existing user opt-out as authoritative even when the environment enables FBD capability guidance. This is a request constraint on prompt content and introduces no new keyword or geometry default.

FBD primitive expansion (GEOMETRY): `primitives_v0.json` exposes OPENINGS / CLEAR_BOX / CYLINDER / ARCH_RIB / BUTTRESS / TRUSS_2D / FRAME_GRID_3D / STAIR_SYSTEM with scalar signatures (endpoint ops use `fromX..toZ`, expanded in `FbdAssemblyAdapter`). Roles add `post/pillar/trim/railing/light/stairs` as palette slots only. `with_frame.rotY` is 90° GEOMETRY facing; no building template. `ROOF_COVER` GABLE vs HIP keep pitched silhouettes; non-`StairsBlock` roof materials no longer silently flatten (DESIGN_OVERRIDE removed). Freeform point-array surfaces and auto FBD routing remain deferred — unsupported → `capability_gap`, not preset substitution.

Flat roof host coverage remains a Java geometry constraint. `E_FLAT_ROOF_HOST_COVERAGE` now provides the host and part IDs, missing cell count, and first missing position in plan coordinates. The diagnostic does not resize the roof or change the plan.

Roof omission uses the same first nonblank parameter and alias resolution as the roof generator (FORMAT_REPAIR). A blank canonical field can defer to an authored alias, while a nonblank canonical value retains precedence. The omission check adds no default or preset.

## P0 — MASS satellite inference (Java)

| Location | Trigger | Design params | Tag | Migration |
|----------|---------|---------------|-----|-----------|
| `ComponentPlanCompiler.java` ~968–974 | MASS without FACADE_WINDOWS | facade rhythm, window_style | DESIGN_INFER | Gated: `plan_meta.allow_compiler_satellites` or `E_DESIGN_INCOMPLETE`; **Extended (2026-11-17):** inferred `window_ratio`/`rhythm` stamp `TECHNICAL_DEFAULT`; classical profile fills stamp `COMPILER_INFERRED` |
| `ComponentPlanCompiler.java` ~976–984 | MASS without ENTRANCE | entrance_type, door width | DESIGN_INFER | Same; **Extended (2026-11-17):** inferred `door_width`/`door_height`/`canopy_depth` stamp `TECHNICAL_DEFAULT` (request-honoured sizes → `COMPILER_INFERRED`) |
| `ComponentPlanCompiler.java` ~1001–1008 | MASS without ROOF | roof_type, roof height (dims) | DESIGN_INFER | Same; height cap `span/3` max 8 at ~1800–1801 |
| `ComponentPlanCompiler.java` ~1014–1027 | MASS without CROWN | crown_type | DESIGN_INFER | Same + `ComponentCrownDecorator` |
| `ComponentPlanCompiler.java` `makeRoofComponent` | missing roof_type / height | roof_type default; height via `RoofPitchGeometry` | DESIGN_INFER | **Wired:** explicit `roof_height` / `roof_pitch_degrees` preferred; no silent cap 8 when pitch set; default gable/flat via `putWithSource` (`COMPILER_INFERRED` / `DERIVED_GEOMETRY` / last-resort `TECHNICAL_DEFAULT`) |
| `ComponentPlanCompiler.java` `resolveDefaultRoofType` | style/heuristic | roof_type | DESIGN_ENRICH | Source-aware `putWithSource` |
| `ComponentCrownDecorator.shouldApply` | typology/heuristic crown | CROWN satellite | DESIGN_INFER | **Extended (2026-11-17):** `design_requirements.crown=OMITTED` / OPTIONAL without explicit template blocks inference |
| `RoofGenerator.java` | rise resolution | height from pitch/height params | GEOMETRY | **Wired:** `RoofPitchGeometry.resolveRise` (pitch 58° on span 30 → rise 24, not 8) |
| `HouseGenerator` / `HouseRoofGenerator` | whole-building roof | hardcoded rise caps | AUTHORITY_SUBSTITUTE | Template path only; do not use for AI-planned pitch — prefer LlmPlan ROOF |

## Style / grammar enrichers (Java)

| Class | Params touched | Tag | Migration |
|-------|----------------|-----|-----------|
| `StyleIntentResolver` | plan_type, roof_type, window_ratio, window_style, horse_head | DESIGN_ENRICH | **Wired:** all enrich writes via `putIfAllowed` |
| `RoofGrammarResolver` | roof_type, specialty, dormers | DESIGN_ENRICH | **Wired:** `putIfAllowed` / locked sources |
| `OpeningGrammarResolver` | window_aspect, window_ratio, void_ratio, rhythm | DESIGN_ENRICH | **Wired:** `putIfAllowed` / locked sources |
| `CrownGrammarResolver` | crown_template, profile | DESIGN_ENRICH | **Wired:** `putIfAllowed` / locked sources |
| Typology interpreters | builder-local geometry params | GEOMETRY / TEMPLATE | Explicit typology hint only; not a parallel design planner |
| `DistinguishingFeaturesBridge` | features, distinctive_features, decorative_elements | DESIGN_ENRICH | **Wired:** skips append when sources locked |
| `NonClassicalEnrichmentGuard` | strips classical roof/facade/crown | DESIGN_ENRICH | **Wired:** `putIfAllowed` / `removeIfAllowed`; keeps locked CROWN |

## Structure routing substitutes (Java)

| Location | Trigger | Effect | Tag | Migration |
|----------|---------|--------|-----|-----------|
| `GeneratorRouter.routeDecision` | unmatched type | was silent `house` | AUTHORITY_SUBSTITUTE | **NEEDS_REPLAN** (no flag override) |
| `GeneratorRouter.routeDecision` | null spec/type | was silent `tower` | AUTHORITY_SUBSTITUTE | **UNSUPPORTED** (no flag override) |
| `UnifiedGeneratorRouter` | empty registry + hints | structure adaptor | AUTHORITY_SUBSTITUTE | Explicit landmark/module only |

## Prompt routing (Java / Python)

| Location | Effect | Migration |
|----------|--------|-----------|
| `PromptAssembler` Assembly block | Forces ASSEMBLY component type | Soft hint by default |
| `planning_request_hints._derive_structured_intent` (`ai_planner` retains import alias) | Structured intent block | Hint only (documented) |
| `plan_architectural_enrichment.infer_heuristic_proportion_card` | Proportion card injection | AI_PLANNED or optional skip |

## Python planner inference

| Symbol | Params | Migration |
|--------|--------|-----------|
| `_infer_scale` / `_infer_terrain` | scale, terrain in context | **Fixed (2026-11-17 P1):** NONBINDING hints; no bare「山」; negation-aware scale |
| `_derive_structured_intent` | purpose/style/scale soft block | **Fixed (2026-11-17 P1):** NONBINDING label; negation; no forced house completeness mandate |
| `llm_plan_system_prompt` category bullets | composition exemplars | **Fixed (2026-11-17 P1):** framed as NON-BINDING EXAMPLES, not routes |
| `_infer_mass_height` | mass height | Protocol repair only |
| `llm_plan_normalization` Chinese roof/courtyard | was DESIGN_OVERRIDE (`xieshan`→`xuanshan`, strip COURTYARD without user keywords) | **Fixed (2026-11-17):** preserve AI-planned values; empty roof only → `xuanshan` TECHNICAL_DEFAULT + `design_sources` |
| `llm_plan_normalization` design_sources stamp | roof_type / plan_type provenance | **Extended (2026-11-17):** TECHNICAL_DEFAULT / AI_PLANNED; user-stated roof → USER_EXPLICIT. **Fixed (scope):** plan-level USER_EXPLICIT only when constraint covers all masses *and* application succeeded; local roofs/windows/entrances stamp component `design_sources` only |
| `llm_plan_normalization._stamp_roof_on_targets` | ROOF rewrite without host_id | **Fixed:** requires `host_id` ∈ target mass ids; unbound ROOFs left intact + `plan_meta.scope_diagnostics` |
| `llm_plan_normalization` allow_overwrite | `all_main_masses` / `plan` | **Fixed (2026-11-17):** only `scope_source=EXPLICIT_QUANTIFIER` (or EXPLICIT) authorizes whole-compound overwrite; INFERRED unresolved names do not |
| `building_contract._refine_roof_scope` | default `all_main_masses` | **Fixed (2026-11-17):** missing building name → `scope=unresolved` + `scope_source=INFERRED`; explicit quantifiers only → `all_main_masses` |
| `llm_plan_normalization` / Stage-B | `double_eave_xieshan` | **Fixed:** maps to executable `xieshan` + `double_eave`/`eave_tiers` (not a fake RoofTypeCatalog token) |
| `apply_stage_b_capability_repair` locale roof | unsupported → xieshan | **Removed (2026-11-17):** no 日式/庭院 keyword → xieshan DESIGN_OVERRIDE; unknown roofs stay for capability_gap |
| `_pick_host_remap` | unknown host_id | **Fixed:** exact / case-insensitive id only; fuzzy substring and courtyard-type guesses removed |
| `_stamp_roof_on_targets` applied_all | MASS-only check | **Fixed:** also requires hosted ROOF/ROOF_STRUCTURE consistency; unbound roofs block plan-level USER_EXPLICIT lock |
| `DesignRequirementAccess` priority | plan REQUIRED vs local omit | **Fixed:** only USER_EXPLICIT `none`/`OMITTED` beats plan REQUIRED; AI_PLANNED none does not |
| Strict-mode prepare/compile | AI none vs REQUIRED; multi-mass roofs | **Added (2026-11-17):** `StrictModeDesignScopeIntegrityTest` (+ registry bootstrap) — AI none → `E_DESIGN_INCOMPLETE`; sealed USER_EXPLICIT none allowed; flat+xieshan multi-mass survives prepare→BlockPatch; enclosed `garden_pavilion` keeps openings |
| `_apply_user_explicit_design_sources` intent forbids / fallback none | was `scope=plan` without quantifier | **Fixed (2026-11-18):** multi-mass unresolved omits → `E_OMIT_SCOPE_AMBIGUOUS` (blocking); never escalate keyword forbids to every MASS |
| `_user_reqs` / named roof bind | unresolved scopes dropped | **Fixed (2026-11-18):** keep unresolved scopes; unique pavilion/hall name bind may overwrite that host only; else `E_ROOF_HOST_UNRESOLVED` |
| `_strip_forged_user_explicit` | LLM `design_sources=USER_EXPLICIT` | **Added (2026-11-18):** demote forged USER_EXPLICIT + strip Java seal markers before server re-stamp |
| `DesignRequirementAccess.resolveOmitAware` | mass REQUIRED/OPTIONAL before plan | **Fixed (2026-11-18):** only `UserConstraintContract` sealed keys beat plan_meta; forged JSON USER_EXPLICIT ignored |
| `PavilionOpenFrameRepair.applyOpenFrame` | id/role pavilion → force open | **Fixed (2026-11-18):** open-frame only when already open / open-pavilion features; `looksAuthoredEnclosed` preserves walls/windows/doors |
| `RequestIntentInjector.applyServerConstraintsToComponents` | height seals only | **Extended (2026-11-18):** FormaRequest text mints roof/window/entrance OMITTED seals; prior seals restamped after strip. **Fixed (2026-11-18 host consistency):** `ensure(null)` must not rewrite height from untrusted echo; omit host scoring excludes `componentType`/`MASS_MAIN`/`main`; unique max score only; Python `target_components` must agree or `E_DESIGN_OMIT_HOST_SCOPE` |
| `RequestIntentInjector.heightRoleScore` / `resolveDesignOmitBindings` | MASS_MAIN→hall false positive; first-in-list on ties; domain-aggregated Py match; Python rescue of ties | **Fixed (2026-11-18):** identity fields only; ties/unscoped → blocking `capability_gap`; per-declaration Py match (span/source/scope); **no** plan `target_components` rescue of Java ambiguity |
| `RequestIntentInjector.resolveHeightBindings` | single height cue → primary even with pavilion role | **Fixed (2026-11-18):** multi-mass heights require unique role/ordinal host; ties/unscoped → `E_DESIGN_HEIGHT_HOST_SCOPE`; removed largest-secondary area fallback |
| `UserConstraintContract.inferHeightRoleHint` | hall-before-pavilion in same clause | **Fixed (2026-11-18):** shared nearest-role rule with omit (`主殿旁边的亭子高度6格` → pavilion) |
| `UserConstraintContract.DesignOmitBinding` / `inferOmitScope` | single roleHint only | **Extended (2026-11-18):** `all_main_masses` + `multi_named`(+namedKeys); Java seals verified target **sets** |
| `building_contract.extract_requirements` ordinal fragments | fragment-relative `match_span` | **Fixed (2026-11-18):** `_shift_match_span` restores absolute player-text coordinates |
| `BuildingHostResolver.isHostMass` vs design seals | STRUCTURE/GATE_STRUCTURE counted as omit/height hosts | **Fixed (2026-11-18):** `isDesignConstraintHost` aligns with MassComponentKinds + GATE; STRUCTURE stairs excluded from all_main_masses seals |
| `BuildingHostResolver.isDesignConstraintHost` plate / bare STRUCTURE | `MASS_SECONDARY` plates and bare columns counted as building hosts | **Fixed (2026-11-18):** exclude `extrude_mode=plate` and `host_id` attachments; STRUCTURE requires verifiable `typology:` / typology_id (HARD_CONSTRAINT host inventory, not geometry reclass) |
| `llm_plan_normalization._mass_like_components` | all MASS* including plates | **Fixed (2026-11-18):** `_is_design_constraint_host` parity with Java (plate/host_id/bare STRUCTURE excluded) |
| `building_contract.apply_building_contract` masses | `all_main_masses` used only `MASS_MAIN` → Py/Java omit mismatch on TOWER/GATE/HALL/typology STRUCTURE | **Fixed (2026-11-19):** shared `is_design_constraint_host` / `design_constraint_hosts`; contract targets use design-host inventory (HARD_CONSTRAINT identity, not geometry reclass) |
| `building_contract` `_DESIGN_HOST_PROPERTIES` / empty targets | expanding all_main_masses to every design host broke dim/material MASS_MAIN semantics; typology STRUCTURE positive roofs double-bound | **Fixed (2026-11-19):** design-host pool only for `roof_type`/`roof_block`/`window_style`/`entrance_type`; dims/materials stay MASS_MAIN; only `tailiang_timber_hall` defers positive roof to chinese_roof_contract; other typologies stay in targets (gap if unsupported); empty design-host pool → `E_DESIGN_HOST_MISSING` |
| `building_contract` `requirement_masses` + scope_bindings | TOWER/GATE/HALL/typology STRUCTURE added for named design scopes; scope+identity double-appended same host | **Fixed (2026-11-19):** append only TOWER/GATE/HALL/typology STRUCTURE (not every MASS_SECONDARY); dedupe binding membership by object identity; goldens updated for deduped named_* + typology `building_id` + tower `requirement_scope` surfacing |
| `building_contract` named design bindings | independent MASS_SECONDARY (e.g. garden_pavilion) in design_hosts but absent from named_* bindings → Py/Java omit target mismatch | **Fixed (2026-11-19):** `binding_hosts = requirement_masses ∪ design_hosts`; design-named scopes sourced from design hosts (HARD_CONSTRAINT), dims stay historical mass pool |
| `building_contract` / Java named identity | Python matched `component_id` only; missing `pagoda`; no `building_role` | **Fixed (2026-11-19):** `NAMED_BUILDINGS.tower` += `pagoda`; `_host_identity_blob` = `component_id`+`building_role`/`buildingRole`/`part`/`label` (HARD_CONSTRAINT bind corpus). Excludes bare `role`/`slot_id`/`building_id`/`features` — those caused false `named_*` joins; Java still scans wider but fails closed on multi-hit |
| `_all_mass_design_targets` positive roof | excluded all typology STRUCTURE → dense_eaves_pagoda silently skipped | **Fixed (2026-11-19):** defer only `tailiang_timber_hall` (chinese_roof_contract); other typologies stay in targets; `E_TYPOLOGY_ROOF_UNSUPPORTED` when unsupported |
| `BuildingLandingPlanner.sites` | only MASS_MAIN/MAIN_MASS (+few typologies); independent TOWER omitted → rigid Y risk | **Fixed (2026-11-19):** `isIndependentLandingHost` includes independent MASS*/TOWER/GATE/HALL/typology STRUCTURE; plates/`host_id` excluded |
| `DenseEavesPagodaBuilder` / contract | `roof_type=none`/`xieshan` stamped on params while builder always emits eaves+finial | **Fixed (2026-11-19):** `TypologyRoofCapability` + Java `TypologyRoofCapabilityValidator` + Python `typology_supports_roof_type` — capability_gap; no silent eave deletion |
| `TailiangTimberHallBuilder` roof omit | always emitted ChineseHallRoofGenerator surfaces | **Fixed (2026-11-19):** `roof_type`/`roofType=none` skips roof tiles/inner roof; timber frame retained (GEOMETRY omit, capability-supported) |
| `BuildingLandingPlanner.sites` special typology | courtyard/tailiang/gothic bypassed `host_id`/plate gate | **Fixed (2026-11-19):** plate/`host_id` exclusion before all special envelope branches |
| `MASS_ANCILLARY` design host | type alone → design host; named bindings skipped → dual standard | **Fixed (2026-11-19):** Py/Java require building-identity evidence (`building_role`/named scope/aliases) |
| stacked `pagoda_tier_*` named_tower | multi-hit treated as ambiguous multi-building | **Fixed (2026-11-19):** stacked family key collapses storeys to one building entity for named bind/omit |
| `_unique_named_hosts` / `namedKeyHostIds` plural wing | fail-closed on any multi-hit broke `named_wing` west+east compounds | **Fixed (2026-11-19):** singular aliases still fail closed; `wing` + stacked storeys remain coherent multi-targets |
| stacked height stamp | `resolveHeightBindings` copied whole-building height onto every `pagoda_tier_*` | **Fixed (2026-11-19):** envelope binding + proportional Y/height rescale; `E_STACKED_HEIGHT_UNSUPPORTED` when impossible; stacked storeys count as one building for unscoped height |
| stacked height equal-envelope | `envelope==target` wrote whole height onto base storey dims | **Fixed (2026-11-19):** equal envelope is a no-op on all storey H/Y; feasibility uses floor_count×minBand before scale; sealed height blocks `FloorLayoutOverflowRepair` re-grow |
| height wing side null clause | `resolveHeightBindings` passed `null` clause → all wings got west height | **Fixed (2026-11-19):** `HeightBinding.sourceText`/`namedKeys`; height shares wing side resolution with omit |
| wing side first-only / omit comma | `_wing_side_from_text` / `wingSideHint` kept first side; omit clause missed `，` | **Fixed (2026-11-19):** `wingSidesFromText` / `_wing_sides_from_text`; comma/顿号 clause bounds; joint 西+东都 binds both |
| roof alias equal plan rank | `promote` let LLM `roof_type` overwrite USER_EXPLICIT `roofType` | **Fixed (2026-11-19):** `sourceAuthorityRank`; dual USER_EXPLICIT conflict keeps canonical + marks alias conflict |
| wing→pavilion role collapse | `roleHintForNamedKey(wing)=pavilion` bound 西厢房 onto 凉亭 when both present | **Fixed (2026-11-19):** wing stays wing; `resolveNamedOrRoleHostIds` prefers namedKeys; pavilion role no longer scores wing hosts |
| stacked shrink last-remainder reject | proportional round then last=target−sum rejected feasible 20+4+4→12 | **Fixed (2026-11-19):** min bands first + largest-remainder weight distribute; equal envelope seals + authored floor conflict gap; `E_ROOF_ALIAS_CONFLICT` + `StackedEnvelopeIntegrityValidator` |
| global height_blocks integrity | `StackedEnvelopeIntegrityValidator` used one plan height for every sealed shaft | **Fixed (2026-11-19):** per-family `_fc_shaft_envelope_target` / plan_meta `stacked_envelope_targets`; shaft vs building envelope modes |
| namedKeys miss → role fallback | empty west-wing bind fell back to sole east wing | **Fixed (2026-11-19):** side-qualified named miss (西厢房) fail-closed; class aliases (主殿→hall) may role-score when plan ids lack the alias string; unscoped requests still role-match |
| stacked restack deletes gaps | `yCursor += h` erased oct18 inter-storey eaves voids; crown absorbed remainder | **Fixed (2026-11-19):** scale solids+gaps together; hard `floor_height` conflicts gap instead of silent clamp |
| building mode dual equality | integrity required shaftEnv==target AND buildingEnv==target | **Fixed (2026-11-19):** mutually exclusive modes; building reserves crown rise when scaling; meta mass_ids cross-check |
| satellite bottom-offset float | windows kept old bottom offset after host shrink | **Fixed (2026-11-19):** proportional+clamp into host; unfit satellites → capability gap |
| stacked height last-write-wins | duplicate pagoda height cues silently overwrote | **Fixed (2026-11-19):** `registerStackedEnvelope` dedupes equals / `E_HEIGHT_HOST_CONFLICT` on mismatch |
| near-top window top-stick | `abs(offsetFromTop)<=1` treated openings as crowns | **Fixed (2026-11-19):** openings/stairs never top-stick |
| whole-request building mode | `wantsBuildingEnvelope(fullText)` flipped every tower | **Fixed (2026-11-19):** per-binding `HeightBinding.envelopeMode` from local clause |
| forged envelope meta | `trusted=true` / unsigned plan_meta accepted | **Fixed (2026-11-19):** `stacked_envelope_targets_seal` + sealed envelope param keys |
| envelope seal stripped in final pass | `stripUntrustedMarkers` + height-only restamp dropped envelope verified keys | **Fixed (2026-11-19):** capture priorVerified always; `restampPreserved` after height/omit |
| speculative inferred roof rise | budgeted roof even when `allowCompilerSatellites=false`; mid-tier roof zeroed top budget; rise≠net after −1 overlap | **Fixed (2026-11-19):** `estimatedInferredRoofNetRise` via `makeRoofComponent`; top-host only; no satellites → 0 |
| DECOR_DETAIL crown split | injector treated all DECOR as crown; integrity ignored unnamed DECOR | **Fixed (2026-11-19):** shared `classifyCrownAttachment` — facade decor NONE; banner/flagpole TOP_PROTRUSION |
| same-height shaft vs building | auto-upgraded shaft→building | **Fixed (2026-11-19):** both-explicit mode conflict → `E_HEIGHT_HOST_CONFLICT`; default may yield to explicit |
| full-compile building test early-return | empty patches + diagnostic counted as pass | **Fixed (2026-11-19):** legal building-mode must non-empty BlockPatch; exact footprint height; separate infeasible gap test |
| meta seal break rescued by component height | diagnose skipped when component targets non-empty | **Fixed (2026-11-19):** damaged meta seal always gaps (mass_ids only in meta); empty comps + trusted meta gaps |
| meta vs component mode drift | mergePreferMeta silently preferred meta mode | **Fixed (2026-11-19):** sealed shaft/building mismatch → `E_HEIGHT_HOST_CONFLICT` |
| matched shaft skips enclosed roof seat | envelope==shaftTarget sealed without relocate → flush roof left buildingEnv=shaft+H | **Fixed (2026-11-19):** matched path still registers H/Y so rewrite seats enclosed roofs at hostTop-1; budget uses net rise H−1 |
| building-mode shaft expect pre-align H | tests asserted shaft=target−roofH (47) | **Fixed (2026-11-19):** expect shaft=target−(H−1)=48 for enclosed H=3; buildingEnv exact 50 |
| mid-tier eave at shaftTop+net | `measureCrownRiseAboveShaft` added any family roof net onto shaftTop | **Fixed (2026-11-20):** seat each ROOF on its host storey; `max(measured,inferred)` so mid eaves cannot skip top roof budget |
| orphan ROOF.open vs host MASS | `relocateSatelliteY` used satellite open; aligner used mass | **Fixed (2026-11-20):** `roofSeatYOnHost(hostParams)` shared with budget/relocate |
| empty comps + damaged meta seal | early empty return skipped seal diagnose | **Fixed (2026-11-20):** `diagnoseDamagedMetaSeal` before empty short-circuit |
| building-mode authored vs pending roof | integrity required buildingEnv==target before satellite inference | **Fixed (2026-11-20):** authored may accept shaft+estimatedInferredRise; prepared pass still exact |
| inferred xieshan voxel vs Dimensions | `normalizeStairRoofRise` bumped gen height above ROOF `Dimensions` (+2 solids) | **Fixed (2026-11-20):** `makeRoofComponent` mirrors the same bump into Dimensions (core footprint, before overhang); sealed budget ↔ BlockPatch; `StackedTowerFullCompileEnvelopeTest` asserts solid==50 |
| `SiheyuanCourtyardMisrouteRepair` whole-plan STRUCTURE | keyword misroute → `List.of(courtyard_compound)` DESIGN_OVERRIDE | **Fixed (2026-11-20):** open compositions → `E_SIHEYUAN_COMPOSITION_UNSUPPORTED` capability_gap; keep AI masses; **only STRUCTURE executor** skips (request-text typology:/preset: alone does not) |
| `LandmarkMisrouteRepair` fixed eiffel dims | ASSEMBLY/FBD → STRUCTURE 60×27 DESIGN_OVERRIDE | **Fixed (2026-11-20):** `E_LANDMARK_ROUTE_UNSUPPORTED` gap; preserve authored dims; **STRUCTURE+module_id** = routed; feature tags / AI params ≠ executor; misrouted ASSEMBLY still gaps even with module: text |
| `FloorLayoutOverflowRepair` floor_count clamp | sealed height silently reduced storey count | **Fixed (2026-11-20):** never write reduced `floor_count`; soft `floor_height` may clamp; else conflict. **02.3.2:** authored bands → `E_FLOOR_LAYOUT_OVERFLOW` (never silent envelope grow) |
| `TempleSideHallMisrouteRepair` crown/window invent | dropped all CROWN; invented wrap windows ignoring omit | **Fixed (2026-11-20):** drop classical cupola/dome only; keep non-classical AI crowns; honor facade/entrance/roof OMITTED + ExplicitDesignPolicy |
| `TempleSideHallMisrouteRepair` cross-host rewrite | ENTRANCE/FACADE rebinding + omit dropped peidian windows; all MASS_MAIN → same id | **Fixed (2026-11-20):** host-scoped sanitize/omit/invent; enrich only selected primary; other MASS_MAIN identity preserved |
| `TempleSideHallMisrouteRepair` roof_type overwrite | enrich forced hip/xieshan over `roof_type=none` | **Fixed (2026-11-20):** `DesignProvenance.putIfAllowed` + roofOmitted skip |
| `TempleSideHallMisrouteRepair` crown drop provenance | ad-hoc design_sources scan | **Fixed (2026-11-20):** `DesignProvenance.canMutateParam` (plan + component locks) |
| `ExplicitDesignConflictRepair` drop any CROWN vs ROOF | silent delete of 宝顶 with pitched roof | **Fixed (2026-11-20):** keep Chinese finial/宝顶; drop classical/ambiguous only; locked classical → `E_CROWN_ROOF_CONFLICT` |
| `TempleSideHallMisrouteRepair` unbound host=main | `host==null` treated as main | **Fixed (2026-11-20):** spatial `resolveUnboundHost` MATCH only |
| `TempleSideHallMisrouteRepair` clearClassicalHints | deleted locked crown_* hints | **Fixed (2026-11-20):** `DesignProvenance.canMutateParam` gate |
| `TempleSideHallMisrouteRepair` sanitize wrap/door | forced wrap + door clamp without provenance | **Fixed (2026-11-20):** putIfAllowed / missing-only; keep non-classical rhythm |
| `TempleSideHallMisrouteRepair` isClassicalDecor cornice | bare cornice dropped CJK eaves | **Fixed (2026-11-20):** eave/bracket exclude; cornice needs western cues |
| Live2252 `230659` E_PATCH_CONFLICT | temple host-scope now compiles 道观 | **Updated (2026-11-20):** accept success + `daoGuan230659CompilesWithFourHallsAndOpenings` integrity |
| `estimateInferredRoofRise` top crown zero | any `countsTowardBuildingEnvelope` on top suppressed inferred roof | **Fixed (2026-11-20):** only top-hosted ROOF suppresses; TOP_PROTRUSION/finial/banner do not |
| `GothicBellTowerFidelityRepair.repairEntrance` | snapped every ENTRANCE onto primary shaft | **Fixed (2026-11-20):** host-scoped; foreign `host_id` preserved |
| `StiltShelterMisrouteRepair` whole-plan rewrite | keyword+suspension_bridge → invented stilts template DESIGN_OVERRIDE | **Fixed (2026-11-20):** `E_STILT_SHELTER_ROUTE_UNSUPPORTED` capability_gap; STRUCTURE+typology only; feature tags ≠ executor; residual bridge beside stilts still gaps |
| `StadiumMisrouteRepair` mansard inject / all-ROOF rewrite | residential demotion may overwrite every ROOF + invent mansard | **Fixed (2026-11-20):** host-scoped mansard on demoted hosts only; foreign annex roofs preserved; STRUCTURE demote only when stadium-hit or primary+style-poisoned |
| `StadiumMisrouteRepair` material_hints → demotedHosts | plain material_hints stripped → annex entered demotedHosts → gable→mansard | **Fixed (2026-11-20):** only stadium-tainted hints strip; `stadiumRouteDemoted` separate from format cleanup |
| `StadiumMisrouteRepair` looksPrimaryMass all STRUCTURE | style-poison demoted every STRUCTURE | **Fixed (2026-11-20):** stable `demotePrimaryId` (stadium host or first primary); foreign bell STRUCTURE kept |
| `StadiumMisrouteRepair` mansard provenance / unbound roof | USER_EXPLICIT roof_type overwritten; unbound assumed primary | **Fixed (2026-11-20):** `putIfAllowed`; unbound via spatial `resolveUnboundHost` MATCH only |
| `StadiumMisrouteRepair` void_ratio as stadium evidence | Python mass default void_ratio/tier_count/elliptical demoted annexes | **Fixed (2026-11-20):** exclusive bowl/mesh keys only as evidence; compat keys cleaned only after true hit + provenance |
| `StadiumMisrouteRepair` mansard specialty on locked hip | roof_type kept but roof_specialty/dormers still injected | **Fixed (2026-11-20):** locked non-mansard skips entire roof bundle |
| `StadiumMisrouteRepair` meshStructure/tierStep exclusive | 土楼 MODULE / 天坛 radial_terrace_hall demoted as stadium | **Fixed (2026-11-20):** only bowl/field keys exclusive; mesh/tierStep are compat-after-hit |
| `StadiumMisrouteRepair` style-only demotePrimary | first STRUCTURE by list order demoted | **Fixed (2026-11-20):** demote only stadium-marker hosts; style rewrite alone |
| `StadiumMisrouteRepair` stadium cue early-return | 「不要体育场」/混合体育场跳过整修 | **Fixed (2026-11-20):** affirmative cue via `isNegatedAt`; mixed preserves non-residential stadium executors |
| `StadiumMisrouteRepair` baroque⇒mansard | style alone invented mansard+dormers | **Fixed (2026-11-20):** explicit mansard/dormer cues only; flat-roof ask blocks |
| `BaroqueMansionStyleRepair` undoes stadium roof lock | looksBaroqueMansion forced every ROOF→mansard; dormers on all roofs | **Fixed (2026-11-20):** provenance putIfAllowed; mansard only if planned/asked; dormers mansard-host only + negation |
| `BaroqueMansionStyleRepair` global chimney cap | keptChimneys>1 dropped symmetric/annex chimneys | **Fixed (2026-11-20):** keep authored chimneys |
| `BaroqueMansionStyleRepair` storey lift | floor_height/height raised without provenance | **Fixed (2026-11-20):** putIfAllowed / canMutateParam gates |
| `StadiumMisrouteRepair` rewriteProportionHints | baroque alone injected mansard specialty | **Fixed (2026-11-20):** sync wantsMansardRoof/dormer affirmative cues |
| `StadiumMisrouteRepair` looksResidentialHost names | mixed arena preserved only via mansion id tags | **Fixed (2026-11-20):** multi stadium-host; preserve only arena role/slot/bowl-scale (`looksDedicatedArenaHost`); MASS_MAIN always demotes |
| `BaroqueMansionStyleRepair` planHasMansard broadcast | any mansard forced every unlocked roof | **Fixed (2026-11-20):** `hostHasMansard` / primary corpus ask only |
| `BaroqueMansionStyleRepair` dormer broadcast | any roof_dormers=true → all mansards | **Fixed (2026-11-20):** `hostWantsDormers` per host_id |
| `StadiumMisrouteRepair` stadiumHosts&lt;2 demote | sole real arena beside MASS_MAIN demoted | **Fixed (2026-11-20):** preserve when `hasSeparateNonStadiumHost`; MODULE counted |
| `BaroqueMansionStyleRepair` skinny balcony drop | BALCONY/TERRACE deleted by aspect ratio | **Fixed (2026-11-20):** keep authored outdoor volumes; only attic DECOR spikes |
| `BaroqueMansionStyleRepair` gate/gothic abort | companion gate/gothic aborted whole repair | **Fixed (2026-11-20):** host-scoped foreign skip; baroque primary still repaired |
| `StadiumMisrouteRepair` strips arena satellites | preserved STRUCTURE kept but ribbon/arch_ribs stripped | **Fixed (2026-11-20):** `preservedStadiumHosts` + `belongsToPreservedStadiumHost` |
| `BaroqueMansionStyleRepair` plate roof_type | floor_plate inherited mansard via host_id | **Fixed (2026-11-20):** plate skip; roof params only on non-plate masses / ROOF |
| `proportionHints` mansard_dormer broadcast | RoofGrammarResolver copied dormers to all mansards | **Fixed (2026-11-20):** no global dormer auth; specialty hint silhouette-only |
| `BaroqueMansionStyleRepair` primaryHostId order | first MASS_MAIN got corpus mansard | **Fixed (2026-11-20):** unique `baroqueTargetHostId` markers; ambiguous → no force |
| `BaroqueMansionStyleRepair` paving/entrance global | plaza/entrance rewritten for every host | **Fixed (2026-11-20):** baroque-target-owned only |
| `hostMassFootprint` primary fallback | decor host→roof fell back to first mass | **Fixed (2026-11-20):** decor→roof→mass chain; null if unresolved |
| `BaroqueMansionStyleRepair` enrich non-target | stadium/wing got plinth/storey enrich | **Fixed (2026-11-20):** enrich/decor drop only `belongsToBaroqueTarget` |
| `RoofGrammarResolver` global mansard type | blank annex roof forced mansard from hints | **Fixed (2026-11-20):** plan hints refine local mansard only; typology non-binding |
| `StadiumMisrouteRepair` preserve via any MASS_MAIN | misrouted STRUCTURE kept when clean MASS_MAIN exists | **Fixed (2026-11-20):** sole stadium+residential OR dedicated arena when multi |
| `belongsToPreservedStadiumHost` 2-hop only | deep satellites stripped | **Fixed (2026-11-20):** recursive host_id walk with cycle guard |
| `massFootprintById` host_id plate match | floor plate dims used as host footprint | **Fixed (2026-11-20):** exact component_id; skip plates |
| `Baroque` overwrites stadium typology hint | proportionHints typology→baroque_mansion | **Fixed (2026-11-20):** skip when stadium executor remains |
| `BaroqueMansionStyleRepair` enrich non-target | stadium/wing got plinth/storey enrich | **Fixed (2026-11-20):** enrich/decor drop only `belongsToBaroqueTarget` |
| `RoofGrammarResolver` global mansard type | blank annex roof forced mansard from hints | **Fixed (2026-11-20):** plan hints refine local mansard only; typology non-binding |
| `StadiumMisrouteRepair` preserve via any MASS_MAIN | misrouted STRUCTURE kept when clean MASS_MAIN exists | **Fixed (2026-11-20):** sole stadium+residential OR dedicated arena when multi |
| `belongsToPreservedStadiumHost` 2-hop only | deep satellites stripped | **Fixed (2026-11-20):** recursive host_id walk with cycle guard |
| `massFootprintById` host_id plate match | floor plate dims used as host footprint | **Fixed (2026-11-20):** exact component_id; skip plates |
| `Baroque` overwrites stadium typology hint | proportionHints typology→baroque_mansion | **Fixed (2026-11-20):** skip when stadium executor remains |
| `StadiumMisrouteRepair` global style rewrite | preserved arena still got residential styleProfile | **Fixed (2026-11-20):** stamp host `style_profile`; emit prefers local |
| `baroqueTargetHostId` via mansard | French mansard annex stole baroque target | **Fixed (2026-11-20):** style markers only; mansard ≠ baroque identity |
| `shouldPreserveStadium` sole+MASS_MAIN | missing arena kept misrouted STRUCTURE | **Fixed (2026-11-20):** dedicated arena identity only; affirmative ask without arena → `E_STADIUM_EXECUTOR_MISSING` |
| `isMisplacedWallOrRoofDecor` pilaster | skinny facade pilaster dropped | **Fixed (2026-11-20):** column/pilaster no longer attic-delete cues |
| `applyTypologyExclusiveFilter` / Python `strip_typology_exclusive_compositionals` plan-wide | stadium STRUCTURE deleted neighbouring mansion MASS/ROOF/FACADE | **Fixed (2026-11-20):** multi-building by `building_id` or spatially separated footprints; `component_id` alone is NOT independent |
| exclusive footprint used center-only AABB | `min_corner` + slot.anchor ignored → false overlap / false sole shell | **Fixed (2026-11-20):** `ComponentFootprintUtil.planSpaceFootprintXz` + shared `GenerationCompileContext.hasIndependentBuildingBesideTypology`; Python mirrors; missing geom → null not 1×1 |
| `looksDedicatedArenaHost` via separate MASS | west_wing made misrouted main look like dedicated arena | **Fixed (2026-11-20):** clearer arena competitor only; residential MASS alone does not preserve |
| `blocksArchetypeFallbackFor` direct host only | nested satellite under wing→arena missed exclusive block | **Fixed (2026-11-20):** walk `host_id` parent map |
| exclusive filter global `multiBuilding` keep | distant hall rescued co-located `pagoda_shell` | **Fixed (2026-11-20):** `ComponentOwnership` per-component; overlap→EXCLUSIVE; AMBIGUOUS strips |
| distinct slots + missing geom → independent | unknown location treated as separated | **Fixed (2026-11-20):** missing geom never proves separation |
| bare sole `stadium_bowl` STRUCTURE preserved | anonymous misroute counted as arena executor | **Fixed (2026-11-20):** companion MASS or clear cues only; else demote + `E_STADIUM_EXECUTOR_MISSING` |
| Python `_authored_slot_id` top-level only | `params.slot_id` missed slot.anchor | **Fixed (2026-11-20):** read params alias; Java `authoredSlotId` parity |
| ownership overlap before `building_id` | cantilever view tower deleted despite distinct bid | **Fixed (2026-11-20):** identity before XZ; overlap only for same-building redundant |
| AMBIGUOUS silent strip | incomplete annex vanished in mixed compounds | **Fixed (2026-11-20):** keep + `E_COMPONENT_OWNERSHIP_AMBIGUOUS` |
| `exclusiveRoots.size()>1` ⇒ multi | same `building_id` dual STRUCTURE flipped soleTypology | **Fixed (2026-11-20):** `exclusiveRootsSpanDistinctBuildings` |
| ownership footprint via MASS min-3 | Java/Python disagree on width-1 adjacency | **Fixed (2026-11-20):** authored dims in `planSpaceFootprintXz` |
| `!multiBuilding` strip-all shortcut | sole pagoda+incomplete annex silent delete | **Fixed (2026-11-20):** always per-component ownership; AMBIGUOUS gap in sole too |
| `normalizeBody` before exclusive filter | prepareComponents widened width-1 before ownership | **Fixed (2026-11-20):** filter then normalizeBody |
| unresolved `host_id` ⇒ independent | `missing_host` bypassed overlap strip | **Fixed (2026-11-20):** host must resolve in known component ids |
| `host_id` exists ⇒ INDEPENDENT | orphan `shell_roof` kept after exclusive shell strip | **Fixed (2026-11-20):** host-tree inheritance; satellites follow host effective ownership |
| spatial sep vs partial exclusive geom | distant mass proven independent while another exclusive root lacks dims | **Fixed (2026-11-20):** all exclusive roots must be comparable |
| `prepareComponents` only lifts `params.slot_id` | `params.slotId` ownership≠emit origin | **Fixed (2026-11-20):** lift `slot_id`/`slotId` onto `Component.slotId` before emit |
| host inherit overrides distinct `building_id` | `platform_B` hosted on exclusive shell silently stripped | **Fixed (2026-11-20):** `OWNERSHIP_CONFLICT` + `E_COMPONENT_OWNERSHIP_CONFLICT` keep |
| unhosted-only STRUCTURE/PATH keep | hosted nested typology STRUCTURE / PAVING orphans | **Fixed (2026-11-20):** hosted peripherals run host-tree ownership |
| `componentById` last-writer | duplicate satellite ids order-dependent ownership | **Fixed (2026-11-20):** unique index + `E_DUPLICATE_COMPONENT_ID` |
| blank `Component.slotId` skip lift | `slotId=""` ownership uses params, emit uses default | **Fixed (2026-11-20):** treat blank as missing; lift params slot |
| reconcile only when child bid outside exclusive set | `temple_A` roof hosted on `mansion_B` inherited independent | **Fixed (2026-11-20):** compare child vs resolved host building_id both ways |
| `HostedPlateDesignValidator` mass-only dup ids | residential duplicate roofs escaped | **Fixed (2026-11-20):** all non-plate `component_id`s unique |
| `EffectiveBuildingStyleResolver` last-writer byId | chimney style order-dependent on shared roof id | **Fixed (2026-11-20):** unique index; ambiguous host → no inherit |
| `HostIdRemapRepair.pick` shortest/Map-order | `courtyard` → east vs west courtyard | **Fixed (2026-11-20):** unique candidate only; else `E_HOST_ID_AMBIGUOUS` |
| `resolveHostBuildingId` 1–2 hops only | deep shell/trim chain missed exclusive root bid | **Fixed (2026-11-20):** full host-chain walk with cycle guard |
| `makeCrownComponent`/`alignCrownToMass` copied host `component_id` | CROWN leaked `body` → `E_DUPLICATE_COMPONENT_ID` | **Fixed (2026-11-20):** crown id = host`#crown` |
| unique fuzzy remap ignored `building_id` | house_A lantern → house_B east_courtyard | **Fixed (2026-11-20):** building_id must match or be absent |
| host-ref index included plates | plate display ids flagged as dup under typology | **Fixed (2026-11-20):** plates excluded from host-ref index |
| host-ref index excluded all plates | pavilion roof on `pavilion_deck` lost host → exclusive strip | **Fixed (2026-11-21):** unreferenced plates stay out; uniquely referenced plates enter host-ref index; ambiguous referenced plates → duplicate |
| `makeCrownComponent`/`alignCrownToMass` `putIfAbsent(host_id)` | annexed tower crown kept upstream `host_id=main` | **Fixed (2026-11-21):** force `host_id` = carrying mass; strip inherited host fields |
| auto crown id always `mass#crown` | two id-less CROWNs on same host → `E_DUPLICATE_COMPONENT_ID` | **Fixed (2026-11-21):** `mass#crown`, then `mass#crown#2`… |
| exact cross-building `host_id` only checked under typology exclusive | house_A lantern → house_B skipped without typology | **Fixed (2026-11-21):** global `E_HOST_BUILDING_IDENTITY_CONFLICT` in DesignValidatorSuite |
| global bid≠hostBid on all components | stupa/pagoda tiers, stilts, courtyards, corridors rejected | **Fixed (2026-11-21):** attachment-satellite only; skip `compiler_inferred_host_id`; nested unit bids allowed |
| `realignSatellitesToMass` host stamp on any aligned≠null | COURTYARD/site channel got slot MASS `host_id` → false conflict | **Fixed (2026-11-21):** satellite-candidate gate; inject host only for geometry satellites |
| multi-CROWN align used `template.relativePosition()` | distinct authored crowns collapsed to mass center | **Fixed (2026-11-21):** preserve LLM XY when >1 crown on same host |
| unhosted TERRACE/PAVING/FOUNDATION/BASE still slot-bound | `mill_channel` got `host_id=mill_mass` | **Fixed (2026-11-21):** authored-host-only for deck types |
| `countCrownsForMass` required existing host_id | two host-less slot crowns still centered | **Fixed (2026-11-21):** count same-slot unresolved crowns with mass |
| aligner read only `params.host_id` | camelCase `hostId` ignored → dual host fields | **Fixed (2026-11-21):** `HostAliasNormalizer` before remap; conflict → `E_HOST_ID_ALIAS_CONFLICT` |
| `isAuthoredHostOnlyDeck` included FOUNDATION/BASE | unhosted FOUNDATION skipped → foundation realign CI fail | **Fixed (2026-11-21):** authored-host-only = TERRACE/PAVING; FOUNDATION/BASE still geometry-align |
| `HostAliasNormalizer` after NarrowTower | camelCase facade host missed → suppress_windows | **Fixed (2026-11-21):** alias normalize right after duplicate-id scrub |
| floating snap `sameSlotSatellite` | distant same-slot terrace dragged with mass Y | **Fixed (2026-11-21):** only `hostedBy` attachments shift |
| floating snap direct-host only | annex moved but roof/chimney left at old Y | **Fixed (2026-11-21):** `HostAttachmentTree.descendantIds` shifts full host subtree |
| host tree required `component_id` | `host_id` roof without id skipped on Y snap | **Fixed (2026-11-22):** `descendantIndices` shifts by component index |
| stair normalize vs accepts mismatch | from/to+`_stairs` without `stair:` got tread substituted | **Fixed (2026-11-22):** shared `StairComponentIdentity` |
| invalid LLM tread vs USER_EXPLICIT | ComplexBuildRetest vs MaterialTest contract clash | **Fixed (2026-11-22):** `StairTreadMaterialRevision` after normalize; USER_EXPLICIT still gaps |
| `_fetch_remote_models` unbounded `resp.read()` | huge `/models` JSON can OOM worker | **Fixed (2026-11-21):** 1 MiB body + 500 entry caps |
| pool-saturated error skipped ticket gate | cancelled request could still flash queue-full UI | **Fixed (2026-11-21):** `mayDeliverPreview` before saturated error send |
| `BaroqueMansionStyleRepair` ROOF `mayForceMansard` | sibling mansard unified authored hip/gable on same host | **Fixed (2026-11-20):** ROOF mansard fill requires blank `roof_type` |
| `StyleIntentResolver.detectFlavor` plan-only | local Huizhou under plan Modern got flat/glass | **Fixed (2026-11-20):** `EffectiveBuildingStyleResolver`; local/host chain first; entrance `bindDerived` inherits |
| `EffectiveBuildingStyleResolver` local-only | authored FACADE with host_id lacked style inheritance | **Fixed (2026-11-20):** resolve via host_id chain before plan style |
| `detectFlavor` merged plan decorative tokens | local Japanese beaten by plan gothic decor → stained | **Fixed (2026-11-20):** classify local/host identity before plan keywords |
| `typologyExclusivePlan` softens all circulation | stadium companion weakened residential stair hard-fail | **Fixed (2026-11-20):** soften only `soleTypologyShell`; router uses `blocksArchetypeFallbackFor(component)` |
| `looksDedicatedArenaHost` size≥30 | small real stadium demoted; large mansion misroute preserved | **Fixed (2026-11-20):** role/typology identity; residential cues demote; size not decisive |
| `DenseEavesPagodaMisrouteRepair` strip floor_count=3 | putIfAllowed rewrote authored 5-storey louge to 3 | **Fixed (2026-11-20):** preserve existing floors; missing-only default; locked features block STRUCTURE demote |
| `AssemblyCompileDiagnostics` test leakage | gap-emitting misroute tests polluted prepareComponents | **Fixed (2026-11-20):** BeforeEach/AfterEach clear on ExplicitOmission + misroute/conflict tests |
| `DenseEavesPagodaMisrouteRepair` typology inject | house primary → dense_eaves_pagoda STRUCTURE + drop satellites | **Fixed (2026-11-20):** open/multi-mass pagoda misroute → `E_DENSE_EAVES_PAGODA_ROUTE_UNSUPPORTED`; square force host-scoped to dense_eaves/tower only |
| `DenseEavesPagodaMisrouteRepair` storey alias / lanterns / false gap | floor_height bypassed storey_height lock; auto corner_lanterns; hall+pagoda false gap | **Fixed (2026-11-20):** alias registry + putIfAllowed; lanterns only on request/AI; authored pagoda composition skips gap; locked strip → gap |
| `ExplicitDesignConflictRepair`/`Validator` body index | only MASS_MAIN(/ANCILLARY/GATE) → MASS_SECONDARY opt-outs invisible | **Fixed (2026-11-20):** `MassComponentKinds.isHostMass` + GATE/STRUCTURE/TOWER |
| `ExplicitDesignConflictRepair` locked windows drop | host windows=none silently deleted USER_EXPLICIT FACADE_WINDOWS | **Fixed (2026-11-20):** locked openings → `E_EXPLICIT_DESIGN_CONFLICT` (crown parity) |
| `BuildPreviewPipeline` last-write collapse | identity-preserving overlap merge, not semantic ownership | **Deferred:** keep PatchOccupancyIndex / conflict validators; follow-up for ownership-aware overlap |
| `_named_scope_mass_hits` omitted `named_key` | plural wing collapsed to None → `E_OMIT_SCOPE_AMBIGUOUS` after contract bound both wings | **Fixed (2026-11-19):** pass `named_key=wing`; clause-window side filter for 西/东厢房 |
| `double_eave_xieshan` capability vs generator | capability allowed token; `ChineseHallRoofGenerator.normalize` rejected it | **Fixed (2026-11-19):** `TypologyParamResolver.syncRoofAliases` decomposes to `xie_shan`+`doubleEave`; plan `roof_type` beats typology soft `roofType` |
| `llm_plan_normalization` omit/roof stamp path | matched typology STRUCTURE but `_is_mass_like` skipped writes | **Fixed (2026-11-19):** write roof/window/entrance onto `_is_design_constraint_host` targets only (not all STRUCTURE) |
| `RequestIntentInjector` empty hosts / id collision | empty host set silently skipped; colliding accessory id inherited seals | **Fixed (2026-11-19):** `E_DESIGN_HOST_MISSING` gap; seal only when `isDesignConstraintHost` |
| `building_contract._roof_clause_window` | no newline bounds → cross-line multi_named | **Fixed (2026-11-18):** `\n`/`\r` are clause boundaries; joint `都不要` stays line-local |
| `UserConstraintContract.inferOmitScope` / `inferHeightRoleHint` multi namedKey | fell back to hall/pavilion/tower-only nearestRoleHint | **Fixed (2026-11-18):** nearest full namedKey (office/boiler/workshop); equidistant distinct keys → unresolved gap |
| `BuildingHostResolver.primaryMassId` missing ID | returned unmatched `primary_building_id` phantom | **Fixed (2026-11-18):** fall through to role/volume among real hosts; design seals rank primary only among `isDesignConstraintHost`; `E_PRIMARY_HOST_MISSING` diagnostic; targets must be in host set |
| `resolveHeightBindings` / `resolveDesignOmitBindings` sole-host shortcut | named pavilion cue applied to lone hall | **Fixed (2026-11-18):** unscoped-only sole-host bind; named/ordinal/multi always verify identity (missing pavilion → gap) |
| `_normalize_request_text` | deleted newlines between CJK → span/clause drift vs Java | **Fixed (2026-11-18):** preserve newlines; remap match_span onto original text via span map |
| `UserConstraintContract.namedKeysInWindow` / `uniqueNamedKeyHostId` | only hall/pavilion/tower; office→hall | **Fixed (2026-11-18):** shared NAMED_BUILDINGS identity table; named-key unique bind without hall fallback |
| `UserConstraintContract.inferDesignOmitRoleHint` / `omitCueAuthorized` | reused hall-first height hint; bare 无窗 | **Fixed (2026-11-18):** nearest clause role for omit (主殿旁的亭子→pavilion); reject 不是无窗 / 并非无屋顶 double negation |
| `UserConstraintContract.DesignOmitBinding` | domain+role only | **Extended (2026-11-18):** `sourceText` + `matchStart`/`matchEnd` for per-declaration Py↔Java identity |
| `building_contract._extract_global_requirements` specialty roofs | collapsed to `hits[0]` | **Fixed (2026-11-18):** one requirement per declaration span; `multi_named` + `EXPLICIT_MULTI` for 都/均 joint subjects |
| `_targets_for_req` / `apply_building_contract` multi_named | first hit / partial named_keys | **Fixed (2026-11-18):** every listed subject must uniquely bind; incomplete → empty targets / `unresolved_binding` + `E_REQUIREMENT_SCOPE`; no soft single-host fallback for `EXPLICIT_MULTI` |
| `oct20_access_2` exhibition_hall envelope | height 8 under coplanar glass pyramid | **Restored (2026-11-18):** immutable raw capture stays height 8 + original sha; raised envelope lives in `oct20_access_2_repaired(.normalized).json`; historical compile expects `E_FLAT_ROOF_COVERAGE` |
| `UserConstraintContract.parseDesignOmitBindings` | — | **Added (2026-11-18):** HARD_CONSTRAINT clause/ordinal omit parsing; Java re-verifies before `stampVerified` |
| `_infer_unique_named_roof_host` / `_roof_req_host_cue` | whole `user_text` as cue | **Fixed (2026-11-18):** clause-local source_text evidence only; dual hall+pavilion cues in one clause → no bind; `named_*` via NAMED_BUILDINGS (主殿/亭子) |
| `_roof_clause_subject` / roof conflict collapse | sentence-wide subject; unresolved multi-value wipe | **Fixed (2026-11-18):** comma-bounded nearest named host; do not null distinct unresolved roofs |
| `NAMED_BUILDINGS` | missing 主殿/pavilion | **Extended (2026-11-18):** `main_hall`+=主殿/正殿/大殿; add `pavilion` aliases for named scope resolution |
| `building_contract` specialty roofs | classical 歇山/悬山/硬山/庑殿 | **Extended:** participate in ordinal `building_N` scopes (not only western specialty roofs) |
| `TransitionalSatellitePlans` / migrate whitelist | historical satellite opt-in | **Fixed:** load-time inject only (test sources); migrate script denied for `complex_build_retest` / `llmplan_examples` / eval plans |
| `llm_plan_normalization` explicit omissions | roof/windows/entrance none | **Extended (2026-11-17):** USER_EXPLICIT + design_requirements OMITTED; drop conflicting satellites |
| `ComponentSatelliteInference.prepareComponents` | satellite autofill | **Verified (2026-11-17):** roof_type/window/entrance `none` blocks inference even when allow_compiler_satellites=true |
| `llm_plan_normalization` courtyard literals | plan_type courtyard | **Fixed (2026-11-17):** single-mass or uniquely named courtyard target only; adjacent multi-mass 庭院 no longer forces every MASS |
| `llm_plan_normalization._ensure_compiler_satellite_policy` | `allow_compiler_satellites` explicit stamp | **Fixed (2026-11-17):** never auto-authorizes (`True`); absent → explicit `False`/`ai_owned`; existing scaffold/fixture keys preserved |
| `llm_plan_normalization._apply_user_explicit_design_sources` | roof/courtyard/omissions | **Fixed (2026-11-17):** component-scoped; unscoped multi-mass keywords do not overwrite AI roofs or force courtyard on every MASS |
| `PlanMetaAccess.allowCompilerSatellites` | absent key default | **Fixed (2026-11-17):** opt-in only — absent/null → false (was transitional absent→true) |
| `ComponentSatelliteInference` empty-components recovery | recovered MASS shell | **Extended (2026-11-17):** `recoveredFromEmpty` enables transitional satellite infer for that prepare pass only; recovered `wall_thickness` stamps `TECHNICAL_DEFAULT` |
| `LlmPlanTestFixtures.build` unspecified planMeta | was auto-inject `true` | **Fixed (2026-11-17):** production-aligned absent→false; transitional tests call `allowCompilerSatellites(true)` explicitly (`scripts/add_explicit_compiler_satellites.py`) |
| `ComponentSatelliteInference` wall_thickness=1 fill | hollow MASS geometry fill | **Extended (2026-11-17):** `putWithSource(..., TECHNICAL_DEFAULT)` when absent |
| `scripts/check_design_authority_invariants.py` | CI static gate | **Added (2026-11-17):** ban keyword→preset returns; require Guard files |
| `infer_heuristic_proportion_card` / `proportion_prompt_block` / `ProportionCardRegistry.promptBlockForCard` | proportion typology + aiInstruction | **Fixed (2026-11-17):** NON-BINDING research hint; softened MUST → prefer; negation-aware marker hits |
| `merge_request_intent` / `RequestIntentInjector.applyKeywordAuthority` | keyword `building_class` | **Extended (2026-11-17):** stamp `building_class_source` (`keyword_fill` / `keyword_user_marker` / `llm_retained`); scaffold still requires keyword agreement; strong markers remain USER_EXPLICIT class cues |
| `assembly_plan_validator.resolve_preset_for_intent` / `auto_apply_assembly_presets` | was keyword→preset DESIGN_OVERRIDE | **Fixed (2026-11-17):** explicit `preset:<id>` only; incomplete ASSEMBLY → repair/`capability_gap` |
| `assembly_plan_repair` | assembly graph | Protocol only, not design substitute |
| `typology_plan_repair` | typology fields | Protocol only |

## Generator registry (appendix)

| Registry | Role | Class |
|----------|------|-------|
| Component | GeometryExecutor when plan complete | `ComponentGeneratorRegistry` |
| Structure | TemplateExecutor when explicit | `StructureGeneratorRegistry` |
| Catalog keys `house`, `tower`, … | Structure | Only via `StructureRouteCatalog` / explicit route — silent fallback removed |

## Test / CI coverage

| Item | Test |
|------|------|
| MASS-only no satellites | `DesignFidelityTest.massOnlyWithoutSatellitesFails` |
| OMITTED design requirements | `CompilerSatellitePolicyTest` |
| Pipeline sub-decision | `ComponentPipelineRouteResolverTest` |
| Steep roof pitch fidelity | `RoofPitchGeometryTest`, `RoofGeneratorPitchFidelityTest`, fixture `plans/fidelity/gothic_steep_roof.json` |
| Grammar provenance | `DesignProvenanceGrammarTest` |
| Unmatched BuildingType | `GeneratorRouterCapabilityTest` |
| Assembly prompt soft rule | `AssemblyIntentSectionsTest` |
| Proportion prompt non-binding | `ProportionCardRegistryTest`, `test_plan_architectural_enrichment.py` |
| Keyword class provenance | `PlanIntentFidelityRepairTest.matchingEchoUserMarkersRepairWrongLlmClassWithProvenance`, `test_intent_baseline_and_negation.py` |
| Crown OMITTED + gable provenance | `ExplicitOmissionSatelliteTest` |
| Compiler satellite policy stamp | `test_ai_design_preservation.test_incomplete_mass_shell_does_not_auto_authorize_satellites` |
| Scoped user roof/courtyard | `test_ai_design_preservation.test_multi_mass_roof_and_adjacent_courtyard_stay_scoped` |
| Transitional fixture migration | `scripts/migrate_transitional_satellite_fixtures.py` |
| wall_thickness TECHNICAL_DEFAULT | `ExplicitOmissionSatelliteTest.missingWallThicknessFillIsTaggedTechnicalDefault`, `recoveredEmptyComponentsWallThicknessIsTaggedTechnicalDefault` |
| Opt-in allow_compiler_satellites | `PlanMetaAccessTest`, `HostedStructuralJoinTest.defaultCompletionIsOptInOnly` |
| Design decision priority ladder | `DesignDecisionPriority` (`HARD_CONSTRAINT` > `USER_EXPLICIT` > `AI_PLANNED` > `GEOMETRY_EXECUTION` > `STYLE_DEFAULT`); `AestheticPassHints` fill gated by `styleDefaultMayFill`; user/AI vs hard constraint → `requiresCapabilityGap` (Phase 01.1) — `DesignDecisionPriorityTest`, `ExplicitDesignPriorityRegressionTest` |
| Per-mass `lighting_style=none` | `LightingPostProcessor` previously resolved only `AestheticPassHints.resolve(plan, null)` so component opt-outs were ignored when plan style still defaulted lanterns | **Fixed (Phase 01.1):** `lightingOptOutCells` suppresses PLACE lights in masses with local `lighting_style=none` (USER_EXPLICIT scope; mirrors `no_complex_decor` volume skip) |
| Phase 01.1 deferred residues | (none — P1-03…P1-05 and path smart-emit closed through 01.6) |
| Phase 01.5 lighting soft recovery / hang atomicity (P1-05) | Unresolved `chain`/`end_rod` soft-recovered to `minecraft:stone`; hang-link and lantern filtered independently so lanterns could lose support | **Fixed:** `PlanPatchConverter.softSubstitute` maps hang-links→`iron_bars`, end_rod→`sea_lantern`, optional décor→skip; `LightingPostProcessor` uses atomic `HangPair`. Tests: `PlanPatchConverterTest`, `LightingPostProcessorTest` |
| Phase 01.6 path smart-emit hub routing | `ComponentEmitPass` called `LlmPlanPathSmartEmit` before `GenerationHub`, could override `CAPTURED_LIBRARY`, stripped BlockState properties to bare ids | **Fixed:** hub-owned `PATH_SMART_EMIT` under `COMPONENTS` only; explicit library / non-COMPONENTS authorities skip; `serializeState` keeps properties. Tests: `PathSmartEmitAuthorityTest` |
| Phase 01.7 write attribution diagnostics | Rejected surface/occupancy conflicts lacked structured per-cell writer lineage (original / opening / post-process) for developer quality reports | **Fixed:** `WriteAttribution` formats Phase 01.7 contract; wired into `ComponentEmitPass` + `PatchConflictValidator` gap details (`PROTECTED_OPENING_OVERWRITE` / `UNAUTHORIZED_PLACE_OVERWRITE`). Tests: `WriteAttributionTest` |
| Phase 01.8 full regression | — | **Pass:** Phase 01.1–01.7 focused suites + `DesignFidelityTest` (80) + `FinalGeometryAcceptanceTest` (6) + quality gate + architecture/authority/entrypoint scripts. In-game soak not run in agent session. See `PHASE_01_8_DELIVERY_REPORT.md` |
| Phase 01.9 P0 roof opening authority | `openingCarvable` on ROOF eaves treated as flat-roof coverage exemption; dead `authority.contains` path | **Fixed:** coverage exemption = ledger WINDOW/DOOR/FACADE_OPENING + circulation only (`authorizedOpeningCells` / host-scoped); `openingCarvable` = CARVABLE_SURFACE never seals holes. Tests: `FlatRoofCoverageValidatorTest` |
| Phase 01.9 P0 Oct20 repaired success | Repaired plan2 flipped to expected `E_FLAT_ROOF_COVERAGE` | **Fixed:** attach-plane keep + compound-roof reseal / TOWER same-slot join; unrepaired height=8 fixture remains immutable gap. Tests: `Oct20AccessReplayTest` |
| Phase 01.9 P1 aesthetic disable | `styleDefaultMayFill` could refill after explicit `false`/`none`/`off` | **Fixed:** ABSENT/VALID/DISABLED/INVALID classify; STYLE_DEFAULT only ABSENT. Tests: `DesignDecisionPriorityTest`, `AestheticPassHintsTest` |
| Phase 01.9 P1 lighting opt-out / soft-recover | Opt-out expanded raw AABB `HashSet`; `hanging` substring treated `hanging=false` as hanging; soft-sub ignored USER_EXPLICIT lanterns | **Fixed:** volume AABB contains; hanging=true only; authority-locked décor skip. Tests: `LightingPostProcessorTest`, `PlanPatchConverterTest` |
| Phase 01.9 P1 incremental edit scope | Aesthetic suppress only WINDOW/FACADE keywords; recolor/remove not Ω-isolated | **Fixed:** edit classes + `authorizedWriteCells` Ω; Δ⊆Ω under `mode=patch`. Tests: `IncrementalEditScopeTest` |
| Phase 01.9 P1 path BlockState fidelity | `LlmPlanPathSmartEmit.parseState` stripped `[props]` → `getDefaultState()` | **Fixed:** shared `BlockPatchTargetResolver.parse` keeps slab/stairs/axis props. Tests: `PathSmartEmitAuthorityTest` |
| Phase 01.9 P2 postprocess attribution | `E_POSTPROCESS_PATCH_CONFLICT` lacked `WriteAttribution.toDetails()` / distinct codes | **Fixed:** `fromPostProcessConflict` + OUT_OF_SCOPE / CLEARANCE / surface codes; current occupancy writer documented. Tests: `WriteAttributionTest` |
| Phase 01.9 delivery | — | See `PHASE_01_9_DELIVERY_REPORT.md` |
| Phase 01 closeout P1-01 roof host authority | `checkHost` used global opening union; unhosted roofs inherited all buildings; `#` truncation for owner keys | **Fixed:** `check`/`checkHost` share `authorityForHost`; no cross-building merge; emit indexes host_id/building_id/component_id. Tests: `FlatRoofCoverageValidatorTest`, `FlatRoofHostAuthorityCompileTest` |
| Phase 01 closeout P1-02 lighting identity | Opt-out matched local Component AABB vs slot-shifted `BuildingVolume` | **Fixed:** `BuildingVolume` carries `componentId`/`buildingId`/`lightingAllowed` at emit; postprocess reads flag — no AABB guess. Tests: `LightingPostProcessorTest` |
| Phase 01 closeout P1-03 edit Ω enforcement | `authorizedWriteCells` cleared by MASS; aesthetic suppress was classify-only | **Fixed:** patch.blocks keep Ω with MASS context; pipeline freezes `PostProcessWriteScope.exactCells(Ω)`; Δ⊆Ω helper. Tests: `IncrementalEditScopeTest` |
| Phase 01.4 flat-roof opening provenance (P1-01) | Perimeter `isOpeningLike` (REMOVE/glass keywords) exempted coverage holes without SurfaceOwnership / circulation authority — L/U inner edges especially risky | **Fixed:** exemption requires `authorizedOpenings` from ledger opening roles + circulation + openingExpectations (`SurfaceOwnershipLedger.authorizedOpeningCells`). Occupied glass still seals. Oct20 unrepaired → deterministic `E_FLAT_ROOF_COVERAGE`; repaired plan2 still gaps one unauthorized cell (fixture follow-up). `FlatRoofCoverageValidatorTest` |
| Phase 01.3 postprocess scope freeze (P1-04) | `PostProcessPipeline` rebuilt write scope from each processor's prior PLACE seeds, so décor became the next expansion basis | **Fixed:** freeze `authorizedWriteScope` from pipeline-entry foldPlaces; deltas + Lighting/Detail/WindowOrder use `forStep` (HARD_CONSTRAINT). `PostProcessWriteScopeFreezeTest` |
| Phase 01.2 local edit isolation (P1-03) | `PostProcessPipeline.isOpeningOnlyPatchPlan` used type keywords without `mode=patch`, so build-mode standalone façade/décor was treated like an incremental edit | **Fixed:** `IncrementalEditScope.suppressesAestheticExpansion` requires `mode=patch` + opening/façade satellites or bounded glass `patch.blocks[]` (HARD_CONSTRAINT write isolation). Outside-edit cells must stay unchanged — `IncrementalEditScopeTest` |
| Phase 02.1 mass AABB3 classifier | `MassFootprintSeparationRepair` treated XZ-only overlap as conflict (false-positive on Y-disjoint stacks) | **Fixed:** `MassSpatialRelation` requires AABB3 intersect; XZ_OVERLAP_Y_DISJOINT / VERTICAL_STACK / CONTACTING forbid nudge. Tests: `MassSpatialRelationTest`, `MassCompositionSamplesTest` |
| Phase 02.1 mass separation fidelity | Peer primary masses silently nudged on overlap | **Fixed:** default leave authored positions; soft-annex may nudge; else `allow_mass_separation` / `auto_layout` or `E_MASS_FOOTPRINT_CONFLICT`. Tests: `MassCompositionSamplesTest` S05/S06, `TempleGardenAlignmentRepairTest` |
| Phase 02.1 connection seam / fortress link | Shallow shared-wall overlaps and tower↔hall `door:internal_connection` emitted `E_MASS_FOOTPRINT_CONFLICT` / `E_PATCH_CONFLICT` (Live0023 / staggered compounds) | **Fixed (2026-11-26):** `CONNECTION_SEAM` when min(XZ overlap)≤2 collapses to contacting (no courtyard GAP); `linkedByPassage` accepts internal_connection and only one fortress-named peer. GEOMETRY / HARD_CONSTRAINT. Tests: `MassSpatialRelationTest`, S10b, `TempleGardenAlignmentRepairTest`, Live0023 |
| Phase 02.1 clock-tower / sculpture interlock | Authored 穿入 / `penetrates_hall_roof` / Atomium-style sphere-leg stacks hit `E_MASS_FOOTPRINT_CONFLICT` | **Fixed (2026-11-26):** free-text/feature 穿入·penetrat·东方明珠·sphere pod cues; tower↔primary shell interlock pair; stamp `allow_patch_overwrite` on `INTENTIONAL_INTERLOCK`. No hand-edit of Python normalize goldens. Tests: S04/S04b, ComplexBuildRetest |
| Phase 02.1 stepped cue from plan features | Nested-mass ziggurat/egg goldens hand-stamped `stepped`/`stack_mode`, breaking Python normalize snapshots | **Fixed (2026-11-26):** `SteppedMassCueRepair` promotes distinguishing_features/genome stepped·tiered·ziggurat cues onto bodies (FORMAT_REPAIR). Tests: Oct19ReplayTest, python `test_oct19_crash_replay` |
| Phase 02.1 CONNECTION_SEAM vs soft annex | Shallow wing↔hall overlap used seam-collapse instead of courtyard GAP → `WingSeparationDiagTest` lost `footprint_separated` | **Fixed (2026-11-26):** CONNECTION_SEAM seam-resolve skips soft-annex (wing/side/pavilion); those still nudge with GAP. Tests: `WingSeparationDiagTest`, S03/S10b |
| Phase 02.1 normalizeBody min-3 | `ResolvedComponentGeometry.normalizeBody` / Python `body_dimensions` inflated authored 1×2×2 → 3×3×H | **Fixed:** preserve positive authored W/D/H (min 1); floor_height may still raise H. Fixture `small_envelope` updated. Python `resolved_geometry.body_dimensions` matched (2026-11-26 CI parity). Tests: `ResolvedComponentGeometryTest`, S07, `test_shared_java_python_geometry_cases` |
| Phase 02.1 ResolvedMassPart auto-center | Contiguous nested masses silently recentered / parent dropped | **Fixed:** require explicit `stepped` / `stack_mode=centered` / `replace_envelope` / tier footprint cues. Tests: S08/S09/S09b; Oct20 retry 6 |
| Phase 02.1 BuildingMassComposition | Parallel experimental mass CSG | **Inventory only in 02.1** — INTERSECT finished in 02.2 for opt-in BMC only |
| CommunityGameProtocol flake | Occasional `WAITING→READY` under load | **Registered unstable** (Phase 01.9 / 02.1 / 02.2); re-run; unrelated to mass geometry |
| Phase 02.2 nested mass boolean ops | `MassMainGenerator` ignored ShapeLibrary CSG; overlapping additive shells | **Fixed:** `MassBooleanComposition` + CSG emit when `operation`/`op` is subtract/intersect (or peer fold). Absent op unchanged. Tests: `MassBooleanCompositionTest`, `MassBooleanSamplesTest` |
| Phase 02.2 peer mass_operation fold | Intentional interlock / subtract satellites collided or empty-failed | **Fixed:** `MassCsgPeerFoldRepair` folds into host `masses[]`, stamps `mass_csg_folded`; empty emit allowed in `ComponentGenerationPipeline`. Missing host → `E_MASS_CSG_HOST_MISSING`. Separation skips boolean peers |
| Phase 02.2 BMC INTERSECT | `BuildingMassComposition.allowsBlockAt` stub ignored INTERSECT | **Fixed:** all INTERSECT masses must contain the cell (gates ADD when present). Opt-in path only. Tests: `BuildingMassCompositionIntersectTest` |
| Phase 02.2 CSG voxel budget | Pathological composites could unbounded-allocate | **Fixed:** `MAX_CSG_VOXELS=250000` → `E_MASS_CSG_BUDGET` capability_gap |
| Phase 02.2.1 INTERSECT empty reseed | `(A∩B)=∅` then ∩C reseeded from C (`!seeded \|\| acc.isEmpty()`) | **Fixed:** INTERSECT seeds only when `!seeded`; empty after seed stays empty. GEOMETRY. Tests: `MassHarden0221Test` a01–a05 |
| Phase 02.2.1 CSG fold slot coords | Fold Δ used local minCorner without slot anchors | **Fixed:** `originInPlan` + slot. GEOMETRY. Tests: b01 |
| Phase 02.2.1 BuildingVolume pre-boolean AABB | Emit registered subtract children as solid volumes | **Fixed:** CSG hosts register post-boolean `CsgResult.bounds()` only; folded satellites skipped. GEOMETRY contract. Tests: c01/c02 |
| Phase 02.2.1 CONNECTION_SEAM auth | Seam collapse bypassed `canNudge`; plan-wide OR of any component | **Fixed:** unlinked seams need opt-in / soft-annex / passage link; soft-annex name NONBINDING_HINT. HARD_CONSTRAINT. Tests: d01–d03, S10b, fortress passage |
| Phase 02.2.1 COMPOUND primary seam | Authored `layout.skeleton_type=COMPOUND` peer MASS_MAIN/TOWER staggered join (oct17_retry_2) hit `E_MASS_FOOTPRINT_CONFLICT` under P1-01 without opt-in | **Fixed:** `authoredCompoundSeamJoin` authorizes GEOMETRY seam-collapse only for COMPOUND + peer primary shells; soft-annex still GAP; non-COMPOUND still gaps (d02). Not a building-name keyword. Tests: d02/d02b, ComplexBuildRetest oct17_retry_2 |
| Phase 02.2.1 interlock overwrite | Component-wide `allow_patch_overwrite` for interlock | **Fixed:** pair `intentional_interlock_peer_id` + occupancy mutual check. HARD_CONSTRAINT. Tests: e01/e02, S04 |
| Phase 02.2.1 stepped cue override | Plan-text cue overwrote local `stepped=false` / eccentric offsets | **Fixed:** local opt-out + eccentric XZ lock. FORMAT_REPAIR fidelity. Tests: f01/f02 |
| Phase 02.3.1 CSG query O(N²) | `CsgResult.contains`/`isBoundary`/`voids` scanned voxels / AABB | **Fixed:** packed occupancy + Y-slices; `carveVoids` at SUBTRACT; shell via 4-neigh erode. GEOMETRY. Tests: `MassBooleanCompositionTest`, `MassShell0231Test` perf |
| Phase 02.3.1 domain triple vision | Emit composed CSG twice; BuildingGeometryContext lacked domain | **Fixed:** `Entry.domain` parse-once; `domainOrCompose`. GEOMETRY_EXECUTION. |
| Phase 02.3.1 CSG solid fill | `emitBooleanComposite` filled every solid voxel ignoring hollow | **Fixed:** hollow → `shellWalls(t)`; solid=true fills D; collapse → `E_MASS_WALL_THICKNESS`. |
| Phase 02.3.1 peer op / host shape | `peerMassOperation` lenient; sphere host silent box | **Fixed:** strict `mass_operation`; host `volume_geometry`/`plan_type` gaps. |
| Phase 02.3.1 separation mover auth | Peer `allow_mass_separation` could move unauthorized mass | **Fixed:** `moverAuthorized` on chosen mover. HARD_CONSTRAINT. Tests: s06, d03, f_moverOnly, temple nested |
| Phase 02.3.2 BuildingVolume AABB-as-domain | Postprocess used AABB `contains` after ThreadLocal closed | **Fixed:** optional immutable CSG domain + origin on `BuildingVolume`; `boundsContains` / `domainContains` / `isProtectedVoid`; non-CSG footprint extrude. GEOMETRY_EXECUTION. Tests: `FloorGeometry0232Test` domainHandoff |
| Phase 02.3.2 CSG no floors | `emitBooleanComposite` returned after shell | **Fixed:** `Floor(y)=footprintAt(y)−carve/protected voids`; solid skips hollow floors; legal empty → no orphans. GEOMETRY. Tests: F01–F15 |
| Phase 02.3.2 storey overflow grow | Authored `floor_count×floor_height` could grow unlocked envelope | **Fixed:** authored bands → `E_FLOOR_LAYOUT_OVERFLOW` (never silent grow); soft inferred may still grow; soft fh may clamp into sealed. HARD_CONSTRAINT. Tests: F05, `FloorLayoutOverflowRepairTest` |
| Phase 02.3.2 ADD-only dual shell | `needsCsg` false for UNION-only nested masses → mid partition | **Fixed:** explicit ADD/UNION on `masses.size()≥2` → unified CSG; bare tier lists without `operation` stay on `ResolvedMassPart` (stepped). GEOMETRY. Tests: F15, W07, Oct20#6 |
| Phase 02.3.2 CONNECTION_SEAM mover | Seam collapse skipped `moverAuthorized` | **Fixed:** require mover auth except passage / authored COMPOUND join. HARD_CONSTRAINT. Tests: d02b, separation_authorizedMover |
| Phase 02.3.2 local corridor wall-fill | Diagnostic as hard fail candidate | **Fixed (02.3.3):** `E_JUNCTION_PASSAGE_BLOCKED` when narrow_passage + span ≤ wall thicknesses (no silent shrink). HARD_CONSTRAINT. Tests: J15 |
| Phase 02.3.3 multi-peer interlock set | Single `intentional_interlock_peer_id` | **Fixed:** `intentional_interlock_peer_ids` list + mutual pairwise check in `PatchOccupancyIndex` (A↔B and B↔C ≠ A↔C). HARD_CONSTRAINT. Tests: J11/J12, e01 |
| Phase 02.3.3 shared-wall / corridor junction | Multi-mass junction cleanup | **Fixed:** `MassJunctionRepair` + `MassDomainRelation` + `junction_omit_cells`; explicit `junction_intent` only (never auto-open on CONTACTING). GEOMETRY + USER/AI intent. Tests: `MassJunction0233Test` J01–J18 |
| Phase 02.3.3 needsCsg lone SUBTRACT | `list.size()<2` blocked host-seeded carve | **Fixed (closeout):** any SUBTRACT/INTERSECT → needsCsg; illegal op → gap. GEOMETRY. Tests: R01/R02 |
| Phase 02.3.3 floor Y after carve | envelopeH clamp remapped floors | **Fixed:** domain `[minY,maxY)`; authored floorYs unchanged. GEOMETRY. Tests: R03/R04 |
| Phase 02.3.3 non-CSG stepped domain | Host envelope UNION → constant section | **Fixed:** register nested `ResolvedMassPart` only (skip synthetic host). GEOMETRY. Tests: R05 |
| Phase 02.3.3 exterior pad atrium | AABB pad authorized carve interiors | **Fixed:** `isProtectedVoid` deny + face-adjacent exterior pad. HARD_CONSTRAINT. Tests: R06 |
| Phase 02.3.3 ground_clear overflow | Soft clamp ignored `ground_clear+(N-1)*H` | **Fixed:** sealed envelope + `ground_clear` → `E_FLOOR_LAYOUT_OVERFLOW` (clamp cannot satisfy lobby formula). Soft authored `floor_height` may still clamp into sealed when no ground_clear (facade rhythm vs host H−1). HARD_CONSTRAINT / FORMAT_REPAIR. Tests: R09, `softFloorHeightMayClampIntoSealedEnvelope`, Live0023 adobe |
| Phase 02.3.3.1 portal double slot offset | `buildPortal` wrote plan-space into `relativePosition`; emit translated by slot again | **Fixed:** portal slot-local = plan − slotAnchor; omit keys host-local = plan − slot. GEOMETRY. Tests: H01–H03 |
| Phase 02.3.3.1 peerless intent diffusion / open-wins | Unilateral `junction_intent` applied to any neighbor; conflict ranked open>passage>shared | **Fixed:** pair edges via `junctions` / `junction_by_peer` / scoped legacy only; conflict → `E_JUNCTION_INTENT_CONFLICT`; compiler writes `compiler_junction_by_peer` / `compiler_junction_edges` without overwriting authored intent. USER/AI intent. Tests: H04–H06 |
| Phase 02.3.3.1 union AABB domain scan | Triple-loop union AABB for narrow phase | **Fixed:** smaller-domain voxel iteration + neighbor probes; exact containment; empty≠null; unknown domain broad-only (no delete authority). GEOMETRY. Tests: H07–H10, H19 |
| Phase 02.3.3.1 AABB-mid thin-skin opening | Opening at AABB mid, one surface layer, omit≠CARVE | **Fixed:** contact-face regions → through-thickness OMIT+CARVE+floor PLACE; insufficient contact → gap. GEOMETRY. Tests: H11–H15, H21, H23 |
| Phase 02.3.3.1 peer-only ACL A→B→C | Interlock ignored cell; PlaceRecord lost original owner | **Fixed:** authorized cell set + `originalOwner` mutual with original and current; auth probe uses plan-space patch coords (no double slot). HARD_CONSTRAINT. Tests: H16–H17, ComplexBuildRetest townhall+tower |
| Phase 02.3.3.1 early junction before freeze | MassJunctionRepair before separation/floor/footprint | **Fixed:** reorder after geometry-affecting repairs; `invalidateDerived` available. GEOMETRY lifecycle. Tests: H20 |
| Phase 02.3.3.1 synthetic envelope subList(1) | First-part skip wrong when centered stack already dropped envelope | **Fixed:** `ResolvedMassPart.syntheticEnvelope` + `solidParts()`. GEOMETRY. Tests: H10 |
| Phase 02.3.4 synthesize opening / min(h,2) | `clipToDoorSize` invented cells outside contact; height gate used `min(height,2)` | **Fixed:** aperture ⊆ contact keys; full width×height or `E_JUNCTION_OPENING_INSUFFICIENT_CONTACT`. GEOMETRY. Tests: H11–H12, H23 |
| Phase 02.3.4 AABB delete authority | Shared-wall / open / interlock fell through to AABB omit/grant | **Fixed:** domain-authoritative early return; no AABB wall-delete / interlock grants. HARD_CONSTRAINT. Tests: H08, H19 |
| Phase 02.3.4 empty-auth allow-all | `auth.isEmpty() \|\| contains` + component-merged stamps | **Fixed:** `JunctionGrantIndex` pair→cells/ops; empty registered pair = deny; emit rehydrates `compiler_junction_grants`. HARD_CONSTRAINT. Tests: V21, H16–H17 |
| Phase 02.3.4 incomplete geometry freeze | Snaps / thickness / overflow after junction; `invalidateDerived` unused on CPC | **Fixed:** mutators before freeze → junction → `ProtectedSpaceRepair`; grants persist via plan_meta. GEOMETRY lifecycle. Tests: H20, V23 |
| Phase 02.3.4 OMIT/CARVE/PLACE stamps unused | Repair wrote carve/floor keys; generators honored omit only | **Fixed:** MassMain consumes omit+carve REMOVE+floor PLACE; soft PROTECT clip in EmitPass. GEOMETRY. Tests: H23, V01–V07 |
| Phase 02.3.4 protected voids stub-only | Per-cell maps / `isProtectedVoid` interface without typed lifecycle | **Fixed:** `protected_spaces` → `ProtectedVoidIndex` / `ProtectedSpaceRepair` / `SpatialDomainQuery`; kinds=spatial uses not presets; postprocess PROTECT. USER/AI spatial use + HARD_CONSTRAINT. Tests: V01–V25 |
| Phase 02.3.4 probe throws before gap | `ProtectedSpaceRepair` / `BuildingGeometryContext.putMass` called `ResolvedFootprint.resolve` and aborted compile with raw `IllegalArgumentException` | **Fixed:** probe/cache catch unsupported plan/shape; emit still maps to `E_PLAN_PATTERN_UNSUPPORTED` / `E_FOOTPRINT_SHAPE_UNSUPPORTED`. HARD_CONSTRAINT. Tests: DesignFidelity unsupported plan/shape |
| Phase 02.3.5 void OR-allow / policy-blind | Overlapping spaces allowed if any space listed the writer; CLEAR lacked REMOVE | **Fixed:** ALL-deny `deniesWriter`; op-aware PROTECT/CLEAR/SKIP_SLABS/RESERVE; `emitProtectedClearRemoves`; Snapshot for postprocess. HARD_CONSTRAINT. Tests: V19, G09, postprocess snapshot |
| Phase 02.3.5 courtyard / CSG / stamp coords | Courtyard AABB; CSG carve skipped when descriptors present; host stamp wrong origin | **Fixed:** courtyard hole-only; always merge CSG carve protect; host-local = plan−slot−minCorner; strip `compiler_*` only. GEOMETRY. Tests: G04, V12 |
| Phase 02.3.5 grant op cross-merge | Pair grants shared one cell set across ops | **Fixed:** `JunctionGrantIndex` `cellsByOp`; empty ops/cells deny; putOp preferred. HARD_CONSTRAINT. Tests: H16–H17, H21 |
| Phase 02.3.5 junction recompile duplicate portal | `invalidateDerived` unused; repair→CPC re-added portals → `E_DUPLICATE_COMPONENT_ID` | **Fixed:** `MassJunctionRepair.apply` calls `invalidateDerived` first. GEOMETRY lifecycle. Tests: H21 |
| Phase 02.3.5 air substring false solid | `oak_stairs` matched `contains("air")` | **Fixed:** exact air ids in `BuildingSpatialAssertions.isAir`. GEOMETRY assertion. Tests: Integrated G*, H21 |
| Phase 02.3.5 integrated CPC validation | Phase lacked end-to-end void×junction×slot fixtures | **Added:** `IntegratedBuildingGeometry0235Test` G01–G18 style samples. No DESIGN_OVERRIDE. |
| Phase 02.3.5 Final Closeout CSG fallback | CSG failure could fall back to footprint extrusion (DESIGN_OVERRIDE risk) | **Fixed:** `DomainStatus` VALID/EMPTY/UNSUPPORTED/INVALID; never footprint-disguise CSG. HARD_CONSTRAINT. Tests: RoofReadiness fail-closed |
| Phase 02.3.5 Final Closeout void query copy | Per-cell Snapshot copy on protect queries | **Fixed:** live `deniesWriter` + cell→spaces reverse index; Snapshot once for postprocess. HARD_CONSTRAINT/perf. Tests: protectQueryDoesNotSnapshotPerCell |
| Phase 02.3.5 Final Closeout patch semantics | Emit/occupancy policy-blind; MASS_MAIN as fake role | **Fixed:** `PatchSemanticIndex` sidecar; WALL/FLOOR/STAIR roles; EmitPass stamps survivors. GEOMETRY. Tests: G09–G11 RESERVE |
| Phase 02.3.5 Final Closeout final validator GENERIC | Final check used GENERIC writer → false `E_PROTECTED_VOID_FILLED` on authorized STAIR in RESERVE | **Fixed:** role-aware occupancy vs policy + semantic snapshot. HARD_CONSTRAINT. Tests: G11 |
| Phase 02.3.5 Final Closeout roof readiness | Risk of starting 02.4 roof algorithms inside 02.3.5 | **Contract:** expose `footprintAt`/host/`DomainStatus`/void Snapshot only (`RoofReadiness0235Test`). No roof pitch/shape. |
| Phase 02.4.1 semantic Slot/Plan mismatch | MassMain staged plan-space semantics / void queries before slot shift; getOrDefault inherited prior roles | **Fixed:** stageLocal + roleForCurrentWrite + Ownership snapshot; EmitPass plan-space clip; MassMain skips live void deny. HARD_CONSTRAINT. Tests: G16, RF16 |
| Phase 02.4.1 FinalSpatialValidator dialect | Writer-free PROTECT forbid diverged from Space.evaluate | **Fixed:** reuse Space.evaluate with final Ownership. HARD_CONSTRAINT. Tests: G11 |
| Phase 02.4.1 CLEAR silent drop | authorized-only clearCells hid CLEAR∩PROTECT conflicts | **Fixed:** requested vs authorized; E_PROTECTED_CLEAR_CONFLICT; CLEAR via occupancy. HARD_CONSTRAINT |
| Phase 02.4.1 roof tops maxY-only | footprintAt(maxY-1) missed terraces | **Added:** RoofExposedSurface TopCells(y)=Dy\D{y+1}; DesignUse separate. GEOMETRY. Tests: RF11–RF14 |
| Phase 02.4.1 roof foundation contract | Risk of parallel RoofSpec / six generators | **Added:** RoofGeometryContract on existing RoofTypeKind; irregular → capability_gap. No DESIGN_OVERRIDE. Tests: RF01–RF18 |

| Phase 02.4.2.2-A/B authoritative surfaces | `RoofRelationAudit` used `fromComponent` with empty heights; attach delta claimed VERTICAL_SEPARATION | **Fixed:** `RoofSurfaceRegistry` + `fromEmittedPatches` from real RoofGenerator patches; missing heights yield UNKNOWN. GEOMETRY. Tests: RS01-RS18, RJ08 |
| Phase 02.4.2.2-A/B intent conflict swallow | `isInactive` treated conflict/INDEPENDENT as inactive so diagnose never fired | **Fixed:** conflict checked first; peer_id scopes intent (MassJunction pattern). Design authority preserved. Tests: RS09-RS10, RJ intent |
| Phase 02.4.2.2-A/B intersection sampling | `abs(d)<=1` missed between-sample crossings (+2/-2) | **Fixed:** `RoofSurfaceIntersection` sign-change + opposite-sign span; no valley carve. GEOMETRY. Tests: RS05-RS06, RS18, RJ12 |
| Phase 02.4.2.2-A/B support seed over-relax | Plane-band seeds ignored `supportXz` | **Fixed:** seeds require support XZ or face-adjacent; post-trim quality re-check. GEOMETRY. Tests: foundation + Live pavilion/stupa retained |
| Phase 02.4.2.2-C evidence gate P0 | Capture used solid minY..maxY; global hMin/hMax⇒intersect; intersect⇒valley; soft cross-slot bind | **Fixed:** fold+ROOF roles+sparse Y; per-component straddle; slope JoinClass; cross-slot hard skip. GEOMETRY. Tests: RV01–RV08, RS05/14/15/17 |
| Phase 02.4.2.2-C ridge/valley execution | No multi-roof trim/voxel path; carve-after-world risk | **Added:** `RoofCompositionPlanner` deferral + curves/trim/voxels for rectangular gable L/T/CROSS under USER/AI junction intent; atomic multi-writer flush / raw fallback. GEOMETRY. Tests: RV09–RV22. No parallel RoofGenerator / DESIGN_OVERRIDE |
| Phase 02.4.2.2-C pair-fact lifecycle | `LAST_PAIRS` ThreadLocal could go stale vs registry scope | **Fixed:** pair facts in `RoofSurfaceRegistry` scope + published snapshot for post-compile audit. GEOMETRY lifecycle. Tests: RV22, RS01 |
| Phase 02.4.2.2-C.1 composition P0 | Ortho gate always true; size/intent topology; all-pairs A–C; column wipe trim; `withPatchOverwrite`; non-atomic multi-writer | **Fixed:** sawOpposite ortho; geometry L/T/CROSS; verified edges only; thickness-preserving role trim; JunctionGrantIndex grants; shared batch occupancy + exclusive first-claimer; Outcome/COMPOSED audit. GEOMETRY + HARD_CONSTRAINT. Tests: RC01–RC22, RV09–RV20. No DESIGN_OVERRIDE |
| Phase 02.4.2.2-C.1 host-bind CROSS collapse | Region mask inject expanded authored roofs to full host AABB → CROSS labeled T | **Fixed:** keep authored dims when pose fits inside region; compose prefers surface footprints. GEOMETRY. Tests: RC05, production CROSS COMPOSED |
| Phase 02.4.2.2-C.1 deferred vs openings | Removing overwrite left ROOF vs ENTRANCE crown conflicts | **Fixed:** same-slot roof join allows OPENING/ENTRANCE/GATE reseal + mutual roof peers. HARD_CONSTRAINT scoped. Tests: RV16–RV20 |
| Phase 02.4.2.2 Final Gate P0 grants | Whole composed batch granted on every edge; abandon did not revoke | **Fixed:** per-edge `EdgeGrantCells` + pair-scoped EmitPass batch cells; `JunctionGrantIndex.restore` on occupancy fail. HARD_CONSTRAINT. Tests: FG01–FG02, RC12 |
| Phase 02.4.2.2 Final Gate peer bypass | Mutual roof peers / structural join bypassed `allowsCell` | **Fixed:** `isScopedRoofJoin` peers require grants; structural join refuses mutual junction peers only. HARD_CONSTRAINT. Tests: FG03 |
| Phase 02.4.2.2 Final Gate trim | Pre-LWW merge, union bands, `winnerMin-2` | **Fixed:** `EdgeBand` role trim; winner thickness; exclusive MemberBatch writer identity. GEOMETRY. Tests: FG04–FG06, RC10–RC11 |
| Phase 02.4.2.2 Final Gate join/COMPOSED | Unreachable RIDGE; merge-only COMPOSED; whole-batch registry | **Fixed:** post-retention classify + adjacency curves; strict COMPOSED gates; accepted patches + per-roof registry; audit clear at compile open. GEOMETRY. Tests: FG07–FG12, RC16–RC22, L/T/CROSS production |
| Phase 02.4.2.2 Capability Freeze pair scope | 3+ roofs could still reach COMPOSED / multi-edge cull | **Fixed:** Level-2 pair-only gate in `detectGroups`/`compose`; 3+ → non-executable / UNSUPPORTED. HARD_CONSTRAINT. Tests: FG negatives, Sample A/B/C |
| Phase 02.4.2.2 Capability Freeze grants | Planner whole-roof grants; EmitPass MemberBatch union; raw peer patch unions | **Fixed:** seam-only `EdgeGrantCells`; deleted union re-grants and `registerRawPeerOverlapGrants`; snapshot/restore. HARD_CONSTRAINT. Tests: FG01–FG02 |
| Phase 02.4.2.2 Capability Freeze trim/join | Global xz cull; classifyAfterRetention tautology; CROSS coercion / crossOverlapOk | **Fixed:** edge-bound cull; INVALID without invent; per-edge join evidence; executedTopology from final patches. GEOMETRY. Tests: FG04, FG07, production CROSS |
| Phase 02.4.2.2 Capability Freeze output | anyComposed soft-omit any roof; flush-local audit clear; weak FG09 | **Fixed:** `isComposedRoof` scoped shape/continuity soft-omit; audit clear at compile entry; FG09 occupancy/result/audit. GEOMETRY diagnostics. Tests: FG09–FG10, rv20 |
| Phase 02.4.2.2 Capability Freeze host arm | `alignRoofToMass` replaced junction-arm dims/XZ with mass template → CROSS collapse | **Fixed:** keep authored dims/XZ when junction peer/intent present; region mask clipped to authored AABB. GEOMETRY. Tests: Sample C, RC CROSS, rv20 |
| Phase 02.4.2.3-A entry A1 join evidence | `priorCurves` alone could prove COMPOSED after failed retention | **Fixed:** post-retention labeled curves + retained-band probe only; no priorCurves bypass. GEOMETRY. Tests: FG/RC/RV |
| Phase 02.4.2.3-A entry A2 executedTopology | UNKNOWN silently replaced by candidate; no post-occupancy check | **Fixed:** UNKNOWN → UNSUPPORTED at compose; EmitPass revalidates from accepted writers. GEOMETRY. Tests: FG09, Sample C |
| Phase 02.4.2.3-A entry A3 empty mask refill | Empty clipped `roof_region_mask` refilled full rectangle | **Fixed:** omit mask key when empty; never invent solid rect. HARD_CONSTRAINT. Tests: courtyard-ready bind path |
| Phase 02.4.2.3-A entry A4 audit clear | Audit clear only mid-compile after early returns | **Fixed:** `RoofCompositionAudit.clear()` at outermost `compile()` entry. GEOMETRY lifecycle. Tests: a4 null-plan, FG10 |
| Phase 02.4.2.3-A entry A5 seam soft-omit | Whole composed-roof quality soft-omit | **Fixed:** soft-omit only when failure column/section near recorded seam band. GEOMETRY diagnostics. Tests: FG + rv20 |
| Phase 02.4.2.3-A entry A6 sample evidence | FG09 loose OR; Samples used all-building `columnMaxY` | **Fixed:** roof-owned PLACE filter; FG09 strict ratio + executed L; Samples A/B/C roof columns. Tests: FG09, Sample A/B/C |
| Phase 02.4.2.3-B/C residual A1 TrimResult evidence | `hasRetainedJoinAcrossBand` still probed DeferredCandidate pre-trim surfaces; UNKNOWN label revive | **Fixed:** rebuild retained surfaces from TrimResult writer patches; ≥2 join probes; no prior-label revive; empty voxels allowed only with retained-band join. GEOMETRY. Tests: FG/RC Samples |
| Phase 02.4.2.3-B/C residual A2 pre-commit topo | postTopo UNKNOWN fell back to composed label after `commitBatch` | **Fixed:** `effectivePlaceAt` + topology gate before commit; unsupported → abandon/FALLBACK_RAW; COMPOSED publishes postTopo only. GEOMETRY. Tests: FG09 |
| Phase 02.4.2.3-B/C residual A3 VALID_EMPTY | Deleting empty mask → ABSENT → rectangular footprint fallback | **Fixed:** `roof_region_mask_status` ABSENT/VALID_NONEMPTY/VALID_EMPTY; empty → skip emit; expected coverage from clipped mask. HARD_CONSTRAINT. Tests: HB09 courtyard void |
| Phase 02.4.2.3-B/C residual A4 PairFact | Published PairFacts survived early compile fails | **Fixed:** `RoofSurfaceRegistry.clearPairFacts()` with audit clear at outermost compile. GEOMETRY lifecycle. Tests: a4/FG10 |
| Phase 02.4.2.3-B/C residual A5 seam section | One seam cell waived whole gable section errors | **Fixed:** shape soft-omit requires ≥50% of failing section on seam (dilate=0). GEOMETRY diagnostics |
| Phase 02.4.2.3-B/C residual A6 ownership | Material blacklist guessed roof ownership; 25% FG09 slack | **Fixed:** `recordAcceptedOwnership` pack3→BlockState; FG09 exact match. Tests: FG09 |
| Phase 02.4.2.3-B high/low relation | EDGE_TOUCH+VERTICAL_SEPARATION treated as wall abutment | **Fixed:** `RoofHighLowRelation` kinds from real wall contact / surface facts; no construction grant. GEOMETRY. Tests: HB01–HB18 |
| Phase 02.4.2.3-C wall contact | No actual exterior wall extraction | **Added:** `RoofWallContact` from domain shell + openings/CSG; projection-only vs actual. GEOMETRY read-only. Tests: HB01–HB16 |
| Phase 02.4.2.3-D read-only audit | Relations not on compile path | **Added:** `RoofHighLowAudit.analyzeReadOnly` after deferred flush; no patch mutation. GEOMETRY diagnostics. Tests: HB17–HB18 |
| Phase 02.4.2.3-D1 dual wall evidence | Shell/AABB alone invented ACTUAL_WALL; attachY→maxY air prism | **Fixed:** sparse `occupiedYsByXz`; ACTUAL requires authoritative `WallPresenceQuery.SOLID_WALL`; floor/ceiling excluded. GEOMETRY/HARD_CONSTRAINT. Tests: HB01–HB16, DW04/09/10 |
| Phase 02.4.2.3-D1 occupancy adapter | common must not depend on server occupancy | **Added:** `WallPresenceQuery` + server `OccupancyWallPresence`; test-only `DomainShellWallPresence` under `src/test`. GEOMETRY. Tests: HB + samples |
| Phase 02.4.2.3-D2 normals/fragments | Outward normal roof→wall; dominant normal replaced locals | **Fixed:** wall→roof outward; per-fragment normals; Slot/plan origin in audit. GEOMETRY. Tests: HB01, DW05/12/13 |
| Phase 02.4.2.3-D3 independent facts | VERTICAL_SEPARATION / first host early-return hid wall contact | **Fixed:** roof–roof + roof–wall independent; multi-host budget → UNSUPPORTED. GEOMETRY. Tests: DW01/03, HB04 |
| Phase 02.4.2.3-D4 intent gate | Kind alone could authorize trim | **Fixed:** explicit `wall_abutment`/`abutment`/`wall_join` intent map; Kind never grants writes. HARD_CONSTRAINT. Tests: FG regression + DW |
| Phase 02.4.2.3-D5/D6 executor | No roof-side wall abutment construction | **Added:** `LowerRoofToWallExecutor` trim/seal + occupancy batch txn; openings/budget → UNSUPPORTED. GEOMETRY/HARD_CONSTRAINT. Tests: DW06–08/15–17 |
| Phase 02.4.2.3-D opening harden | Protect Y from arbitrary height map missed sparse band | **Fixed:** abutment occupied-Y protect in tests; `finish()` rescans contact vs `ProtectedVoidIndex`. HARD_CONSTRAINT. Tests: HB07–08, DW08/16 |
| Phase 02.4.2.3-D9 samples | Missing actual-building voxel evidence | **Added:** three compile samples + exported contact MD under `docs/architecture/samples/phase_02_4_2_3_d/`. Tests: `RoofLowerToWall02423DSampleTest` |
| Phase 02.4.2.3-D.1 Task1 contact vs invasion | `ROOF_INVADES_*` mutually excluded `ACTUAL_WALL` → trim never ran | **Fixed:** confirmed wall → ACTUAL_WALL; penetration kept in `penetratingRoofCells`; seal must not re-place trimmed cells. GEOMETRY/HARD_CONSTRAINT. Tests: DW06 |
| Phase 02.4.2.3-D.1 Task2 pre-commit | Wall abutment roofs committed before trim | **Fixed:** defer `wall_abutment`/`stepped_attachment`; trim against occupancy then commit. HARD_CONSTRAINT. |
| Phase 02.4.2.3-D.1 Task3 ownership/presence | Surface occupiedYs stole foreign patches; GENERIC→SOLID_WALL | **Fixed:** ownership-strict owned list; OccupancyWallPresence requires PLACE+role/owner; host check on confirm. HARD_CONSTRAINT. |
| Phase 02.4.2.3-D.1 Task4 aggregate gate | First executable host still trimmed under multi-host UNSUPPORTED | **Fixed:** aggregate by `lowRoofId`; any UNSUPPORTED/opening/multi-host blocks all. HARD_CONSTRAINT. Tests: DG06 |
| Phase 02.4.2.3-D.1 Task5 missing seam | Seal reused existing `roofAdjacent` (no-op fill) + first PLACE material | **Fixed:** missing seam = wallContact+outwardNormal absent from kept; local column/neighbor BlockState. GEOMETRY. Tests: DG02, DW07 |
| Phase 02.4.2.3-D.1 Task6/7 production outcomes | Helper EXECUTED confused with production txn | **Added:** `LowerRoofToWallExecutor` production outcome ThreadLocal; samples export production trim/seal. Tests: DG01, samples |
| Phase 02.4.2.3-D.1 Task7 DG gates | Acceptance P0s lacked dedicated DG coverage | **Added:** DG01–DG07, DG10–DG14 in `RoofLowerToWall02423D1GateTest` (DG08/09 deferred). HARD_CONSTRAINT/GEOMETRY. |
| Phase 02.4.2.3-D.1 Final sole path | Dual `commitWallAbutmentDeferred` + `applyLowerRoofToWallExecutions` | **Fixed:** deleted post-hoc apply; audit read-only; one txn/roof. HARD_CONSTRAINT. |
| Phase 02.4.2.3-D.1 Final accepted txn | EXECUTED before occupancy accept; raw shiftedPatches in result | **Fixed:** propose→validate→commit→filterAccepted→then EXECUTED; registry from accepted. HARD_CONSTRAINT. |
| Phase 02.4.2.3-D.1 Final wall presence | Semantic WALL without PLACE proved wall | **Fixed:** PLACE-first ABSENT; outward-normal shell. HARD_CONSTRAINT. |
| Phase 02.4.2.3-D.1 Final seam | wallContact+normal + global material fallback | **Fixed:** design exteriorAdjacent only; 3D material; no global fallback. GEOMETRY. |
| Phase 02.4.2.3-E0 semantic REMOVE | Uncommitted roof trim REMOVEd foreign wall ownership | **Fixed:** no REMOVE for never-committed candidates; PLACE accepted only. HARD_CONSTRAINT. Tests: DG08 |
| Phase 02.4.2.3-E0 batch accept | validate→commit→filter after formal commit | **Fixed:** beginBatch/validateInBatch/accept/geometry→commitBatch; exact BlockState. HARD_CONSTRAINT. Tests: DG09 |
| Phase 02.4.2.3-E0 unsafe fallback | Invade/opening still committed raw deferred roof | **Fixed:** strip forbidden cells or skip; independent legal still OK. HARD_CONSTRAINT. |
| Phase 02.4.2.3-E2 multi high roof | Only max attachmentY high roof analyzed | **Fixed:** all spatially relevant high roofs; attachY alone ≠ intersection. GEOMETRY. Tests: ER01/04 |
| Phase 02.4.2.3-E3 geometry gate | `acceptedGeometryOk` 50% + trim bypass | **Fixed:** exact PLACE+BlockState match; soft-omit fails gate. HARD_CONSTRAINT. |
| Phase 02.4.2.3-E3 peer vs safety | Peer filter shrunk invade/opening evidence | **Fixed:** `allSafetyHits` vs `authorizedPeerHits`; peer scopes writes only. HARD_CONSTRAINT. |
| Phase 02.4.2.3-E3 kind lumping | TOUCH/COINCIDENT → DIFFERENT_EAVE_INTERSECTION | **Fixed:** strict kinds; trim only SURFACE_INTERSECTION. GEOMETRY. Tests: ER06/ER09 |
| Phase 02.4.2.3-E3 audit split | Roof↔roof shared mass topY filter | **Fixed:** separate roof-to-roof / roof-to-wall; AABB then budget. GEOMETRY. |
| Phase 02.4.2.3-E3–E5 local join | Drop equalEave → reuse global envelope | **Added:** `DifferentEaveLocalJoin` local band only; equalEave path kept. GEOMETRY. Samples A/B/C |
| Phase 02.4.2.3-E/F/G 3D trim | XZ upper-envelope deleted vertically separated cells | **Fixed:** thickness-interval + occupiedYs only; gap columns kept. GEOMETRY. ER08/ER08b |
| Phase 02.4.2.3-E/F/G eave gate | Algorithm choice used attachmentY±1 | **Fixed:** exact `actualEaveHeight`; DIFFERENT_EAVE only eaveΔ≥1. GEOMETRY. ER09b/ER10 |
| Phase 02.4.2.3-E/F/G compose grant | Whole XZ domain PLACE granted | **Fixed:** different-eave grants = seam/trim 3D cells; per-cell writer. HARD_CONSTRAINT |
| Phase 02.4.2.3-E/F/G compose accept | Topology L/T/CROSS alone allowed commit | **Fixed:** exact proposed↔accepted PLACE. HARD_CONSTRAINT |
| Phase 02.4.2.3-E/F/G production | Honest OR (compose or fail) | **Fixed:** production_differentEaveL_mustCompose requires COMPOSED. GEOMETRY |
| Phase 02.4.2.4-A/B Task0 sparse trim | Continuous Y-interval overlap deleted non-duplicate voxels | **Fixed:** trim only co-occupied Y; adjacent=seam; equal-height never roofId. GEOMETRY. ER08c/d/e |
| Phase 02.4.2.4-A/B Task0 seam owner | Equal-height seam used roofId lexicographic | **Fixed:** `geometricPreferWriter` (rise/thickness/footprint/ridge/host); refuse if unresolved. GEOMETRY |
| Phase 02.4.2.4-A/B Task0 empty roles | Empty roles authorized all PLACE as trim | **Fixed:** require roof roles or surface occupancy. HARD_CONSTRAINT |
| Phase 02.4.2.4-A/B Task0 audit | FlushRecord lacked strategy/trim stats | **Added:** `StrategyRecord` + production asserts DifferentEaveLocalJoin+trim>0+lastAcceptedByWriter. GEOMETRY |
| Phase 02.4.2.4-A/B courtyard domain | AABB hole heuristics risk U→courtyard | **Added:** `CourtyardRoofDomain` via enclosedInteriorHoles + exterior flood recess; no AABB courtyard. GEOMETRY. CY01–16 |
| Phase 02.4.2.4-A/B boundary/eave | Perimeter treated as one outer eave | **Added:** INNER/OUTER/CONCAVE/CONVEX/PROTECTED + outward normals; capability denies auto-cap/OPEN_TO_SKY invade. GEOMETRY — analysis only, no write grant |
| Phase 02.4.2.4-C exposed domain | All-storey XZ union erased upper courtyards | **Fixed:** per-band `RoofExposedSurface` holes/recess; union cover kept for envelope only. GEOMETRY. CE01 |
| Phase 02.4.2.4-C plan-space | Host-local cover vs plan voids | **Fixed:** `originPlan`+slotMap; host-filtered ProtectedVoid. GEOMETRY. CE03/CE04 |
| Phase 02.4.2.4-C void policy | COVERED_ATRIUM stayed in openToSky | **Fixed:** explicit skyPolicy priority; COVERED removes OPEN_TO_SKY. GEOMETRY. CE05/CY08 |
| Phase 02.4.2.4-C boundary topology | Cell DFS + neighbor “concave” | **Fixed:** directed unit edges, ordered rings, turn-based CONVEX/CONCAVE. GEOMETRY. CE06–CE08 |
| Phase 02.4.2.4-C eave capability/emit | Empty foreign; 1-cell; incomplete→ALLOW | **Fixed:** foreign hosts, overhang, DENY_OUT_OF_PACK, incomplete evidence; `CourtyardEaveEmit`+simulate. HARD_CONSTRAINT. CE09–CE17 |
| Phase 02.4.2.4-C.1 per-region CoverBand | Cross-Y yard/recess merged then `removeAll` | **Fixed:** band-local yard/recess/sky/covered; global XZ stats only. GEOMETRY. CG04 |
| Phase 02.4.2.4-C.1 void policy order | OPEN→COVERED vs COVERED→OPEN order-dependent | **Fixed:** OPEN never cancelled by COVERED; conflict cells → `DENY_POLICY_CONFLICT`; Y-range filter. HARD_CONSTRAINT. CG05 |
| Phase 02.4.2.4-C.1 auto-cap | Candidate adjacent to cover ⇒ wouldCap | **Fixed:** `O_remaining = O \ E`; overhang≥0; continuous probes. HARD_CONSTRAINT. CG01–CG03 |
| Phase 02.4.2.4-C.1 corner vs space | Corner overwrote INNER/PROTECTED type | **Fixed:** `CornerKind` independent; eave rules use `adjacentSpace`. GEOMETRY. CG06/CG07 |
| Phase 02.4.2.4-C.1 production eave | oak_slab/hostId/band0 second authority | **Fixed:** constrain/extend real roof PLACE; O(n) host cache; audit≠construction. GEOMETRY. CG12/CG13 |
| Phase 02.4.2.4-C.1 ungated extend | `extendFromExistingRoof` PLACE without occupancy → ROOF/MASS conflict + skywell seal | **Fixed:** production gate constrain-only; clip holes∖cover only. HARD_CONSTRAINT. ComplexBuildRetest / ConstraintParity |
| Phase 02.4.2.4-D.1 Task D0 band clip | `constrainExistingRoof` unionCover across elevations; capability diagnostics unused | **Fixed:** per-band sky∖cover clip; hardConstructionDeny; rim vs OPEN_TO_SKY core; 3D foreign; matchBand keeps sky ownership across Y drift. HARD_CONSTRAINT. CY/CG/CD04 |
| Phase 02.4.2.4-D.1 annular height | AABB hip/gable rise ignored inner courtyard edge (ridge over void) | **Added:** `CourtyardRectangularRoofGeometry` min(distOuter,distInner) in RoofGenerator hip/gable; eaves via overhang+constrain, not ungated extend. GEOMETRY. CD01–CD03/CD09/D8 sample |
| Phase 02.4.2.4-D.2 annular Chebyshev | Inner dist used min(dx,dz) → diagonal false valleys | **Fixed:** dInner=max(dx,dz); localRunCap + SurfaceRole ridge/hip solid BlockState. GEOMETRY. CD11 + unit |
| Phase 02.4.2.4-D.2 omit eave belt | Full innerHoles omit stripped legal inner eaves (CD03) | **Fixed:** `RoofHostBinding.skyCoreOnly` omits core only; tiny yards keep full omit. HARD_CONSTRAINT. CD03 |
| Phase 02.4.2.4-D.2 opening authority | All bands projected to one attachY; null regionId NPE | **Fixed:** null-safe regionId; authorize clipped sky on matching region/elev bands. HARD_CONSTRAINT |
| Phase 02.4.2.4-D.2 setback≠sky | Lower terrace holes occupied by higher cover marked OPEN_TO_SKY → constrain floated ziggurat roofs | **Fixed:** `scrubSetbackHoles` drops yard cells coverable on higher bands before geometric OPEN. GEOMETRY. oct19 / CD16 |


## Phase 02.4.3-A.1 — roof parameter contract and fidelity

| Decision | Previous risk | Ownership / remedy / evidence |
|---|---|---|
| Roof aliases and provenance | Independent parsers disagreed; null/fractions/defaults could be coerced | FORMAT_REPAIR: `RoofGeometryContract.parameters` on copy; USER_EXPLICIT > AI_PLANNED/unlabelled > compiler > technical. Equal-rank conflict fails. A1 production alias/invalid/source tests. |
| Pitch run and occupied height | Short side ignored selected axis; N versus N−1 ambiguous | GEOMETRY: shared sampled half/full/end runs, overhang included; secant delta N−1; unsupported per-face cases diagnose. A1 20×10/10×20, SHED four directions, HIP/XIESHAN tests. |
| Double-eave axis / layers | Layer dimensions reselected ridge; false bypassed tiers validation | GEOMETRY / FORMAT_REPAIR: parse bool+tiers together; carry gable direction into both tiers and hard-end clipping. A1 upper-tier occupancy and conflict tests. |
| Roof parameter capability | Specialty surface silently ignored generic curves | HARD_CONSTRAINT: all 26 kinds × 10 parameters expose support status; nonlinear specialty warps, curve/lift and unsupported pitch return gaps. No additional roof kind, cultural keyword or preset. |
| Pyramid apex semantics | Highest rounded band mistaken for design vertex | GEOMETRY: derived continuous center + lattice candidates in existing surface query; plateau voxels unchanged, no spike. A1 aspect/height/curvature/parity/translation tests. |
| Infeasible pitched dimensions | GABLE/HIP/hex PYRAMID and tiny CONE/DOME silently emitted FLAT | HARD_CONSTRAINT: invalid dimensions fail before successful generation, including selected-axis profile and zero-run SHED bounds; no aesthetic substitute. Missing-height validation shares binding order to retain frozen legacy geometry. A1 + traditional tests. |
| Legacy style / tower cues | Global spire prose rewrote other hosts; locked roof fields and explicit tier controls could be replaced | NONBINDING_HINT boundary: preserve locked roof type and authored tier controls; host-scope tower roof repair; negation-aware feature matching. A1 / historical clocktower production replay. Missing-field cultural inference remains WARN; not fully retired. |
| Evidence batch | New examples could hide missing frozen examples | HARD_CONSTRAINT: A.1 export requires exact 31 cases (27 retained + 4 contract cases), source/input hashes checked; original snapshots remain untouched. Export guard tests and fingerprint comparison in delivery report. |

See [A.1 delivery report](PHASE_02_4_3_A_1_DELIVERY_REPORT.md) for final results,
before/after examples, residual style branches and the acceptance audit. No prior
inventory entry is deleted; the missing-field style risks remain open.

## Phase 02.4.3-B.0 — surface capability entry gate

| Decision | Previous risk | Ownership / remedy / evidence |
|---|---|---|
| Actual roof domain | Presence of plan_pattern/mask rejected rectangles; shape aliases bypassed pitch bounds | GEOMETRY: keep syntax validation early, classify the bound ComponentFootprintMask / ResolvedFootprint before scalar-pitch emission. No extension of per-face pitch; MASKED execution without pitch remains available. B0 actual domain production cases. |
| L-shaped HIP profile | Existing sampleRoofProfile execution was blocked by a plan_type string | GEOMETRY: remove the artificial restriction; test actual coverage, six-neighbor continuity, height, BlockStates and translations across profiles/spans/eaves. |
| Effective layers | Late feature inference differed from pitch/thickness/audit | NONBINDING_HINT compatibility: exact historical markers resolve before execution into COMPILER_INFERRED tiers only when structured fields are absent; explicit false/1 wins. No new prose regex. |
| Cross-field defaults | Technical tier/pitch companion could defeat an authored decision | FORMAT_REPAIR: discard lower-rank non-authored companion on execution copy; contradictory authored fields still gap. Host merge preserves higher provenance; equal-rank local specialization remains. |
| Roof type synonyms | Equivalent catalog spellings conflicted; naive kind canonicalization would erase hard-end variants | FORMAT_REPAIR: catalog identity for comparisons only; retain original selected token and hard/low-pitch distinctions. |
| Repair context | Generic route exception lost exact parameter path and sources | HARD_CONSTRAINT / observability: diagnose bound capability before exception adapter; include component/host/original params/provenance. Existing automatic repair remains flat-coverage-only; do not claim roof parameter auto-repair or online Provider acceptance. |

No existing inventory entry is deleted. Missing-field style inference and general
roof-parameter AI replan integration remain disclosed limitations. See the
[B.0 report](PHASE_02_4_3_B_0_DELIVERY_REPORT.md) and [B.1 design](ROOF_PROFILE_B_1_DESIGN.md).

## Phase 02.4.3-B.1 — generic profiles and segmented juzhe

| Decision | Previous risk | Ownership / remedy / evidence |
|---|---|---|
| Explicit profile mathematics | Only fixed style-labelled powers were expressible | GEOMETRY: immutable RoofProfile executes existing canonical params; explicit exponent or ordered knots belong to user/LLM. No new style/template, inferred knot, smoothing or height repair. Limits 64 knots / exponent 32 are HARD_CONSTRAINT resource budgets. |
| Profile parsing and provenance | Per-voxel JSON parsing and alias divergence | FORMAT_REPAIR: source-ranked aliases, Java/Python validation, registry locking, execution-scoped immutable cache with finally restoration; original plans remain unchanged. Explicit values beat cultural hints. |
| CROSS_GABLE curves | Existing sampler was rejected before execution | GEOMETRY: verify equal/unequal ridges, axes, parity, plateaus, mirror heights and exact translated BlockStates in production. Keep native intersection and protection pipeline. |
| Inferred roof height order | Missing type was solved as GABLE before SHED/full-run resolution | GEOMETRY: effective type/layers/eaves precede shared pitch solve; keep existing type inference rules. Production factory regression and final compilation. |
| Structured late faults | ParameterFault wrapped as plain exception or swallowed as missing contract | HARD_CONSTRAINT: carry original CapabilityGap through GenerationDiagnostic and GenerationHub to compiler; preserve field, IDs, sources and raw values. No string-based reconstruction for new profile faults. |
| Quantization and apex | A curve could be altered to avoid a rounded platform | GEOMETRY: preserve Math.round, height and endpoints; apex remains read-only, no spike. PR01 continuous/sample/final evidence and PR06/PR07 production outputs. |

No prior entry is deleted. Legacy missing-field culture inference remains WARN;
general roof parameter AI repair remains pending under
[the bounded repair follow-up](ROOF_PARAMETER_AI_REPAIR_FOLLOWUP.md).

## Phase 02.4.3-B.2 — B.1 acceptance closure & corner lift / 3D eave geometry

| Decision | Previous risk | Ownership / remedy / evidence |
|---|---|---|
| LLM response_format schema gating (0.1) | Default `auto` + `strict=true` sent closed empty `components[].params` (`additionalProperties: false`), silently stripping open roof/design params on OpenAI-compatible providers without triggering fallback | FORMAT_REPAIR / HARD_CONSTRAINT: `resolve_llmplan_json_schema_strict()` defaults to `false`; `schema_supports_open_component_params()` prevents `auto` mode from selecting a closed-params schema. Simulated provider tests verify open params preservation and 400 fallback to `json_object`. |
| Coupled profile inheritance (0.2) | Field-by-field `mergeParameters` left stale lower-rank `roof_profile_exponent`/`roof_profile_knots` when local roof switched `roof_slope_profile` mode | FORMAT_REPAIR: retire incompatible lower-rank / inherited non-`USER_EXPLICIT` companion controls on mode switch; `USER_EXPLICIT` and same-component authored conflicts still emit `E_ROOF_GEOMETRY_CONFLICT`. |
| Java/Python roof constraint parity (0.3) | Python compared raw strings before normalization and allowed `True == 1` in same-rank aliases | FORMAT_REPAIR / HARD_CONSTRAINT: `roof_profile.py` normalizes every highest-rank candidate before equality comparison; shared `src/test/resources/fixtures/roof_profile_parity_fixtures.json` verified by both `ConstraintParityTest` (`constraintParityTest`) and `pytest`. |
| Profile & corner-lift capability matrix (0.4) | `parameterSupport(type, "roof_slope_profile")` returned `CONDITIONAL` for all 26 kinds | HARD_CONSTRAINT: native generic profile types (`GABLE`/`DOUBLE_GABLE`/`XUANSHAN`/`HIP`/`XIESHAN`/`PYRAMID`/`CROSS_GABLE`) report `SUPPORTED`; specialty types remain `CONDITIONAL` (identity `linear` only). `corner_lift*` reports `CONDITIONAL` on `HIP`/`PYRAMID`, `UNSUPPORTED` elsewhere. |
| 2D corner-lift field `RoofCornerLift` (Task 1/3/6) | Corner upturn could only be faked via Hall structure generator or 1D slope curve | GEOMETRY / HARD_CONSTRAINT: immutable execution-scoped `RoofCornerLift.BoundField` (no new `ThreadLocal`); $Y(x,z) = Y_{\text{base}}(x,z) + L(x,z)$ with $L_c = A(1-u)^q(1-v)^q$, multi-corner `max` overlap, `extent <= 0.95` preserving ridge/apex, zero-lift identity, budgets `lift in [0,16]`, `exponent in (0,16]`. Never inferred from culture keywords. |
| Real domain corner classification `RoofSurfaceCorners` (Task 2/4/5) | Naively lifting AABB corners would lift concave valleys on L-shaped/courtyard roofs | GEOMETRY / HARD_CONSTRAINT: classifies outer convex corners, inner concave corners, and pinch corners from bound `ComponentFootprintMask`. B.2 restricts active `corner_lift > 0` to verified single-layer simple rectangular `HIP` and `PYRAMID`; L-shape/courtyard/hexagon/double-eave/gable return structured `E_ROOF_PARAMETER_UNSUPPORTED`. Lifted heights participate in work budget, `sealSlopeRisers`, `roof_thickness`, `RoofSurfaceQuery`, `RoofCompositionAudit`, and `FinalSpatialValidator`. |

No prior entry is deleted. Legacy missing-field culture inference remains WARN;
XIESHAN/XUANSHAN corner lift, concave-domain corner lift, ridge networks, independent multi-tier roofs,
and large-scale stair/slab voxelization remain outside B.2. See [B.2 delivery report](PHASE_02_4_3_B_2_DELIVERY_REPORT.md).

## Phase 02.4.3-B.3 — roof surface voxelization & BlockState quality

| Decision | Previous risk | Ownership / remedy / evidence |
|---|---|---|
| Even-span corner-lift run (0.1) | `RoofCornerLift.bind()` used continuous `(span-1)/2.0`, lifting discrete even-span ridge rows and 2×2 pyramid plateaus when `extent` approached `0.95` | GEOMETRY: bind `rx = extent * RoofPitchGeometry.halfRun(width)` and `rz = extent * RoofPitchGeometry.halfRun(depth)`. Exact counterexample `32×16` HIP (`extent=0.95`, `exponent=0.25`) and `16×16` PYRAMID keep zero lift on all ridge/plateau cells (`VX01`, `VX02`). |
| Deformed height envelope metrics (0.2) | `designRise` could be conflated with lifted peak when `corner_lift` exceeded ridge height | GEOMETRY: `RoofSurfaceQuery.EnvelopeMetrics` separates `baseRoofHeight`, `designedRidgeY`, `designedApexY`, `continuousMaxY`, `voxelizedMaxY`, `finalOccupiedMinY`, `finalOccupiedMaxY` (`VX04`). |
| Construction fill continuity (0.4) | Switching off downward fill on `lift > 0.0` caused an abrupt interior fill jump at `lift = 0.0001` despite identical integer heights | GEOMETRY: `RoofSurfaceField.isEffectivelyLifted()` suppresses downward fill only when quantized height rises above quantized base height; `lift=0.0001` is bit-for-bit identical to `lift=0.0` (`VX03`). |
| Explicit `on` + `strict=true` config gate (0.5) | Explicit `LLMPLAN_JSON_SCHEMA=on` + `strict=true` logged a warning and still sent closed empty `params`; `prefer_json_object` bypassed `on` | HARD_CONSTRAINT / FORMAT_REPAIR: raises `ValueError` on closed-params strict `on`; `prefer_json_object` applies only in `auto` mode; logs actual `strict` boolean. |
| Surface field & material-aware voxelizer (Tasks 1–4, 7) | Per-column stair emission ignored deformed neighborhood gradients, corner shapes, and half-block slab precision | GEOMETRY: immutable `RoofSurfaceField` + `RoofSurfaceVoxelizer` (no new `ThreadLocal`), neighborhood gradient orientation (`outer_*`/`inner_*` corner stairs, local peaks, reverse slopes, symmetric tie-breaking), opt-in `roof_voxel_resolution=half_block` with `MaterialBlockFamily` fallback (`VX06`–`VX09`, `VX11`). |
| Shell thickness & vertical seam contract (Task 5) | `sealSlopeRisers` ran before `roof_thickness`, which then cleared and deleted vertical risers on steep steps | HARD_CONSTRAINT / GEOMETRY: skip pre-thickness `sealSlopeRisers`; reject `maxStep > roof_thickness` with `E_ROOF_THICKNESS_UNSUPPORTED` unless explicit `roof_seam_fill=true` authorizes minimal vertical riser cells only (`VX10`). |
| Continuity & Minecraft VoxelShape audit (Task 6, 9) | `RoofSurfaceContinuityAudit` skipped `PYRAMID` and overhang columns, and checked only integer coordinates | HARD_CONSTRAINT: audited `PYRAMID` + emitted overhang columns; added `inspectVoxelShapes` verifying registered Minecraft `BlockState`, `VoxelShape` bounds (0.5 bottom slab, 1.0 full/stair), and 6-neighbor components (`VX12`). |
| Eave continuity ownership (B.3 hotfix) | Task 6 eave graph included foreign `ENTRANCE`/`DECOR`/`POSTPROCESS` and sibling `ROOF` junction cells → false `disconnected_eave_rows` (huizhou; cross `rA`/`rB`) | HARD_CONSTRAINT: eave audit = this roof id only; composed-seam soft-omit covers eave + slope rows. Huizhou + cross rv19/rv20/sampleC. |

No prior entry is deleted. Legacy missing-field culture inference remains WARN;
traditional ridge networks, baoding finials, and independent multi-tier roofs remain outside B.3.
See [B.3 delivery report](PHASE_02_4_3_B_3_DELIVERY_REPORT.md).

## Phase 02.4.3-B.3.1 — roof voxel fidelity & final continuity closure

| Decision | Previous risk | Ownership / remedy / evidence |
|---|---|---|
| Half-block physical top-surface coordinate (Task 1) | `decideHalfBlock` placed bottom slabs at `floor(H)` (top `k+0.5`) and full blocks at `k` (top `k+1.0`), causing sawtooth drops `5.0→4.5→6.0→5.5→7.0` | GEOMETRY: unified top-surface datum `S = baseY + 1.0 + R`; odd half-step `2k+1` places `slab[type=bottom]` at `baseY + k + 1` (top `baseY + k + 1.5`), even `2k` places full/stairs at `baseY + k` (top `baseY + k + 1.0`). Verified strictly monotonic + real Minecraft `actualVoxelShapeSurfaceMAE` strictly lower than integer. |
| Bound `half_block` domain gate (Task 2) | L-shaped HIP, courtyard HIP, and hexagonal PYRAMID returned early to legacy integer generators without consuming `half_block` | HARD_CONSTRAINT: `RoofGeometryContract.validateSurfaceParameters` and `RoofGenerator` fail closed with `E_ROOF_PARAMETER_UNSUPPORTED` on non-rectangular/courtyard/hexagonal `half_block` requests (including non-authored effective values). |
| Explicit material & block-form authority (Task 3) | `MaterialFamily.explicitFormLocked` was always passed `false` and degraded to `fullBlock` | GEOMETRY / HARD_CONSTRAINT: `FormAuthority` (`FAMILY_FLEXIBLE`, `EXPLICIT_FULL`, `EXPLICIT_STAIRS`, `EXPLICIT_SLAB`, `LOCKED_BLOCKSTATE`) derived from params + `DesignProvenance`; preserves explicit slabs, stairs, `USER_EXPLICIT` full blocks, and locked `[...]` BlockState properties. |
| Real `VoxelShape` face-contact & collision audit (Task 4) | `inspectVoxelShapes` checked only `OutlineShape` non-emptiness and integer 6-neighbor adjacency | HARD_CONSTRAINT: `VoxelShapeReport` separates `emptyOutlineShapes`, `emptyCollisionShapes`, `adjacentPairs`, `positiveAreaFaceContacts` (2D overlap > 1e-4), and `edgeOnlyContacts` (catching top-slab next to bottom-slab zero-area contact). |
| `roof_seam_fill` design authority & typed fault (Task 5) | `roof_seam_fill` was outside `DESIGN_PARAMETERS` and thin-shell failure threw plain `IllegalArgumentException` | HARD_CONSTRAINT: added `roof_seam_fill` to `DESIGN_PARAMETERS` (26×16 matrix) for `mergeParameters` provenance arbitration; thin-shell step conflict throws structured `ParameterFault` (`E_ROOF_THICKNESS_UNSUPPORTED`). |
| Composed eave audit closure (Task 6) | First soft-ignored composed-seam warning short-circuited remaining roof breaks; seam proximity did not verify final composed connection; PYRAMID omitted from `requiresFullColumnCoverage` | HARD_CONSTRAINT: `inspectAll` collects all findings; soft-omit requires verified physical bridge in final composed occupancy (`composedColumnConnected`) and never hides distant real breaks; `PYRAMID` added to `requiresFullColumnCoverage`. |
| PYRAMID coverage vs composite mask | `requiresFullColumnCoverage(PYRAMID)` + continuity using plan AABB (no injected irregular mask) hard-failed `missing_column` on L-host COMPOSITE_MASKED emit (a2) | HARD_CONSTRAINT: soft-omit `missing_column` when `ROOF_COMPOSITE_MASKED` already recorded for that roof; rectangular core holes still hard-fail (`RoofVoxelFidelityB31Test` Task6). |
| Production execution envelope facts (Task 7) | Tests hand-passed `continuousMaxY` instead of reading production `RoofSurfaceField` facts | GEOMETRY: `RoofGenerator` publishes `RoofCompositionAudit.ExecutionEnvelope(baseRoofHeight, continuousMaxY, preClipVoxelMaxY)` directly from `RoofSurfaceField`. |

No prior entry is deleted. See [B.3.1 delivery report](PHASE_02_4_3_B_3_1_DELIVERY_REPORT.md).

## Phase 02.4.3-C.0 / C.1 — roof execution closure & ridge topology foundation

| Decision | Previous risk | Ownership / remedy / evidence |
|---|---|---|
| Explicit form authority & `half_block` conflict (C.0 Task 0.1) | `EXPLICIT_STAIRS` returned `surfaceFullBlock` on peaks/plateaus; unlifted HIP/PYRAMID/GABLE zones bypassed `FormAuthority`; `EXPLICIT_FULL`/`EXPLICIT_STAIRS`/`LOCKED_BLOCKSTATE` + `half_block` silently dropped one constraint | GEOMETRY / HARD_CONSTRAINT: `RoofSurfaceVoxelizer` preserves stairs on 100% of surface cells (`symmetricFallbackFacing`), rejects form vs `half_block` conflicts with `E_ROOF_PARAMETER_UNSUPPORTED`, and applies uniform `FormAuthority` across all GABLE/HIP/PYRAMID zones (`RoofExecutionClosureC0Test`). |
| Half-block thin-shell physical seam & VoxelShape contact tiers (C.0 Task 0.2) | `roof_thickness=1` + `half_block` passed integer `maxStep <= 1` despite zero-area edge-only contact between full block at `Y=4` and bottom slab at `Y=5`; `VoxelShapeReport` conflated edge-only and separated pairs | HARD_CONSTRAINT: `RoofGenerator` rejects zero-area `half_block` thin-shell seams with `E_ROOF_THICKNESS_UNSUPPORTED` unless `roof_seam_fill=true`; `VoxelShapeReport` separates `positiveAreaFaceContacts`, `edgeOnlyContacts`, `separatedAdjacentPairs`, `sixNeighborComponents`, and `physicalFaceComponents`. |
| Composed seam ownership & shape verification (C.0 Task 0.3) | `composedColumnConnected` scanned unowned patches and checked only integer `slopeRowsTouch`, allowing decor/entrance or zero-area slab pairs to bridge | HARD_CONSTRAINT: requires verified `PatchOccupancyIndex` ownership (rejects null/decor/entrance/postprocess) and positive `sharedFaceArea` on equal-Y pairs. |
| Exact expected coverage domain for masked roofs (C.0 Task 0.4) | Component-level `ROOF_COMPOSITE_MASKED` soft-omitted every `missing_column`, masking true interior holes on L-shaped/irregular roofs | HARD_CONSTRAINT: `ComponentEmitPass` passes compile-scoped `expectedRoofColumnsByOwner` (`D_expected = mask ∩ expectedPlan`); broad `compositeMaskedMissing` bypass removed (`ComponentPlanCompiler` / `RoofSurfaceContinuityAudit`). |
| Execution envelope half-block fidelity (C.0 Task 0.5) | `ExecutionEnvelope` recorded integer `field.quantizedMaxY()` instead of actual decided `BlockPos` and physical top surface | GEOMETRY: `ExecutionEnvelope` separates `baseY`, `designedRidgeY`, `designedApexY`, `continuousMaxY`, `preClipBlockMaxY`, `preClipPhysicalTopMaxY`, `finalOccupiedMinY`, `finalOccupiedMaxY`; diagnostic `ThreadLocal` is never topology authority. |
| Read-only continuous ridge topology & surface binding (C.1 Tasks 1–7) | No derived geometric topology graph separating continuous design ridges/apexes/3D eaves from highest-block heuristics or clipped surfaces | GEOMETRY: immutable `RoofTopology` + `RoofTopologyExtractor` (rectangular GABLE/HIP/PYRAMID, degenerate square HIP, continuous `RoofProfile` + `RoofCornerLift` curves, Minecraft `VoxelShape` binding with `BOUND_SOLID`/`BOUND_HALF_BLOCK`/`OCCLUDED_BY_HOST`/`CLIPPED_OUT`); read-only, zero cultural templates, RG01–RG10 evidence (`RoofTopologyFoundationC1Test`). |
| C.1 production topology audit wire-up | `RoofTopologyExtractor` was test-only → architecture `check_dead_code` failure; temptation to allowlist without a production consumer | GEOMETRY diagnostic: `RoofGenerator.recordDerivedTopology` extracts+binds rectangular GABLE/HIP/PYRAMID after final occupancy and stores via `RoofCompositionAudit.recordTopology`; skips non-rectangle footprints / unsupported kinds; never mutates patches or design. |

No prior entry is deleted. C.2 decorative ridge/terminal/baoding execution and C.3 composite ridge intersection solvers remain outside C.1. See [C.0 delivery report](PHASE_02_4_3_C_0_DELIVERY_REPORT.md) and [C.1 delivery report](PHASE_02_4_3_C_1_DELIVERY_REPORT.md).

## Phase 02.4.3-C.2 — final topology binding & generic ridge component execution

| Decision | Previous risk | Ownership / remedy / evidence |
|---|---|---|
| Two-stage production topology binding (Task 0.1) | `RoofGenerator` bound topology against raw single-generator `out` before host clip, slot translation, and composed flush | GEOMETRY: Stage 1 (`RoofGenerator`) emits unbound design topology only; Stage 2 (`ComponentPlanCompiler`) translates by `slot.anchor()` and binds against final retained `roofSurfacePatches` + `occludedColumns` into compile-scoped `boundRoofTopologiesByOwner` (`RoofTopologyClosureC2Task0Test`). |
| Unified `RoofPitchGeometry.halfRun` height contract (Task 0.2) | `RoofTopologyExtractor` used `(span-1)/2.0` while `RoofGenerator` used `RoofPitchGeometry.halfRun(span)` | GEOMETRY: shared `RoofTopologyExtractor.normalizedRunProgress(localCoord, span)` uses `RoofPitchGeometry.halfRun`, aligning continuous design center and discrete ridge plateau from one formula. |
| Multi-cell & local VoxelShape support binding (Task 0.3) | `SurfaceBinding` kept only 1 cell and whole-block bounding box `maxY` | GEOMETRY: `SurfaceBinding` records all valid `supportCells` (e.g. 4 cells on even 2×2 apex), `supportArea`, `BOUND_STAIRS` local `localVoxelShapeTopY` (0.5 lower step vs 1.0 upper step), and `MAX_VERTICAL_BIND_DELTA = 1.5`. |
| Double-eave & irregular topology gating (Task 0.4) | Double-eave roofs entered single-layer rectangular topology extraction | HARD_CONSTRAINT: explicit `TopologyStatus` (`UNSUPPORTED_DOUBLE_EAVE`, `UNSUPPORTED_NON_RECTANGULAR`, `UNSUPPORTED_ROOF_TYPE`, `EXTRACTION_FAILED`) prevents fake single-layer topology. |
| Equal-Y slab thin-shell & composed sibling ownership (Task 0.5) | Equal-Y bottom/top slab pair escaped `maxStep`; `composedColumnConnected` unconditionally passed `abs(yA-yB)==1` and any `ROOF` writer | HARD_CONSTRAINT: `RoofGenerator` checks `sharedFaceArea <= 1e-4` on equal-Y half-block thin-shell pairs; `composedColumnConnected` verifies vertical VoxelShape contact and `RoofCompositionAudit.areComposedSiblings`. |
| Generic opt-in ridge component execution (Tasks 1–7) | No topology-driven execution for main ridge crests, 3D curved hip ridges, tangent-oriented terminals, or apex finials | GEOMETRY / HARD_CONSTRAINT: explicit `roof_ridge_components` (`RoofRidgeComponentContract` + `RoofRidgeCurveSampler` + `RoofRidgeComponentExecutor`); zero cultural keyword auto-insertion; executes after roof audits with `ROOF_RIDGE_COMPONENT` ownership, `PatchOccupancyIndex` and `ProtectedVoidIndex` protection (`RoofRidgeComponentsC2Test` RC01–RC12). |

No prior entry is deleted. C.3 composite ridge intersection solvers (`CROSS_GABLE`/`XIESHAN`/L-HIP/courtyard) and independent multi-tier roofs remain outside C.2. See [C.2 delivery report](PHASE_02_4_3_C_2_DELIVERY_REPORT.md).

## Phase 02.4.3-C.2.1 — ridge component physical fidelity, atomicity, AI capability & C.1 closure

| Decision | Previous risk | Ownership / remedy / evidence |
|---|---|---|
| Local VoxelShape physical attachment fidelity (Task 1) | `RoofRidgeComponentExecutor` blindly placed components at `blockPos.y + 1`, creating 0.5-block floating gaps above bottom slabs (`y+0.5`) and lower stair steps | HARD_CONSTRAINT / GEOMETRY: `RoofRidgeComponentExecutor` queries `RoofTopologyExtractor.localVoxelShapeTopY(state, y, lx, lz)` at exact sub-block coordinates (`clamp01(pt - col + 0.5)`); rejects/omits `half_block_unsupported_top` without floating or overwriting roof slabs (`RoofRidgeFidelityC21Test` RF01–RF02). |
| Atomic candidate→validate→commit & unified `strict_attachment` (Task 2) | `apex_finial` and `ridge_terminal` placed layers incrementally and only failed when `placedCount == 0`, allowing floating upper layers when middle layer was blocked or clipped 3/4 2×2 finials | HARD_CONSTRAINT: all 4 roles validate every candidate voxel in an atomic unit against `PatchOccupancyIndex`, `ProtectedVoidIndex`, `SurfaceBinding.isFullSupport()`, and higher-priority roles before committing; unified `strict_attachment` semantics across all 4 roles (RF03–RF04). |
| Strict contract, width parity, profiles, end styles & locked BlockStates (Tasks 3–4) | `width` ignored odd/even centerline parity; `stepped`, `wall_crest`, and `end_style=stepped` were partial/no-op; unknown keys, duplicate roles, non-boolean `strict_attachment`, and overflow ints were accepted; locked `[...]` BlockStates could be mutated | HARD_CONSTRAINT / GEOMETRY: `RoofRidgeComponentContract` rejects unknown keys, conflicting aliases, duplicate roles, non-boolean `strict_attachment`, overflow ints, `array` on point roles, `spacing` with `continuous`, `width > 1` on `hip_ridge`, `stepped` with `height < 2`, `wall_crest` on non-wall materials; `RoofRidgeComponentExecutor` enforces odd/even `width` parity, real `stepped` narrowing, real `*_wall` emission, distinct `flat`/`upturned`/`stepped` terminals, and verbatim locked `[...]` BlockStates (RF05–RF08). |
| Continuous 3D ridge connectivity & $O(N)$ sampler (Task 5) | Steep curved/corner-lifted continuous hip ridges could jump > 1 block vertically; `RoofRidgeCurveSampler` re-scanned arc lengths in $O(N^2)$ | GEOMETRY: monotone $O(N)$ cursor in `RoofRidgeCurveSampler` with clean `ARRAY` endpoint threshold (`>= 0.5 * step`); `RoofRidgeComponentExecutor` inserts atomically validated vertical step bridges for `|curY - prevY| > 1` without overwriting roof blocks (RF09). |
| C.1 seam, support area & eave continuity closure (Task 6) | `localVoxelShapeTopY` fell back to whole-box `maxY`; `supportArea` hardcoded `1.0` per cell; equal-Y bottom/top slab `roof_seam_fill=true` left zero-area gap; `composedColumnConnected` passed diff-Y diagonal edge-only contact; outer eave audit only checked existing columns | HARD_CONSTRAINT / GEOMETRY: `localVoxelShapeTopY` returns `Double.NaN` outside actual outline boxes; `localSupportTopArea` computes true horizontal top area; `RoofGenerator` upgrades seam top slabs to `type=double` when `roof_seam_fill=true`; `composedColumnConnected` requires equal-Y positive `sharedFaceArea`; `RoofSurfaceContinuityAudit` checks expected rectangular outer eave coverage (`missing_eave_column`) (RF11–RF12). |
| Python LLM capability integration & shared Java/Python parity (Task 7) | `roof_ridge_components` was absent from Python schema, validation, normalization provenance, and system prompt | HARD_CONSTRAINT / NONBINDING_HINT: added `validate_roof_ridge_components` + nested `profile_json_properties()` schema in `roof_profile.py`, `AI_PLANNED` preservation in `llm_plan_normalization.py`, neutral capability docs in `llm_plan_system_prompt.py` (zero cultural triggers), and shared fixtures in `roof_profile_parity_fixtures.json` verified by both Python and Java (RF10). |

No prior entry is deleted. C.3 composite ridge intersection solvers (`CROSS_GABLE`/`XIESHAN`/L-HIP/courtyard) and Phase D independent multi-tier roofs remain outside C.2.1. See [C.2.1 delivery report](PHASE_02_4_3_C_2_1_DELIVERY_REPORT.md).

## Phase 02.4.3-C.3 — Task 0 execution closure & composite roof intersection topology

| Decision | Previous risk | Ownership / remedy / evidence |
|---|---|---|
| Candidate physical shape & support contact validation (Task 0.1 / 0.3) | `validateUnit` checked roof support top Y only, allowing top slabs at `dy=0` to float 0.5 blocks, multi-layer bottom slabs to leave inter-layer air gaps, and `MaterialFallbackPolicy` to silently replace invalid block IDs | HARD_CONSTRAINT / GEOMETRY: `RoofRidgeComponentExecutor.validateUnit` enforces `RoofRidgeComponentContract.isRegisteredBlockState` (real `Registries.BLOCK.containsId` + property parsing) and computes `verticalContactArea` against roof support / lower layers; `MaterialFallbackPolicy` skips `roof_ridge_components` (`CompositeRoofTopologyC3Test` task01). |
| Continuous 3D ridge connectivity & bridge closure (Task 0.2) | `addVerticalBridgeCandidates` stopped at `curBaseY - 1` (edge-only), skipped `|dy| == 1`, and stale lane state broke hip-to-main-ridge junctions | GEOMETRY: bridges orthogonal & diagonal vertical steps up to `curBaseY` (including higher-priority junction handoffs), resets lane tracking per slice, and exposes `inspectConnectivity` over component voxels only (`CompositeRoofTopologyC3Test` task02). |
| 1-to-1 Java/Python contract simplification & profile fidelity (Task 0.4 / 0.5) | Java & Python diverged on `spacing=0.5`, Map input, enum aliases (`crest`/`box`/`sweep`), `material=null`, and `wall_crest`/`slab_cap` silent fallback; `roof_ridge_components` was absent from `DESIGN_PARAMETERS` | HARD_CONSTRAINT: unified canonical array-only schema & enums across Java `RoofRidgeComponentContract` and Python `roof_profile.py` (`spacing ∈ [1, 32]`, no drifting aliases, real Minecraft registry check for `wall_crest`/`slab_cap`, locked `[...]` BlockState conflict rejection, 1×2 mixed odd/even apex support); added `roof_ridge_components` to `RoofGeometryContract.DESIGN_PARAMETERS` protecting explicit `"none"` opt-out across overlays (`ConstraintParityTest` + `test_roof_profile_b1.py` + task05). |
| Multi-roof compiler ordering & decor isolation (Task 0.6) | Per-roof loop committed Roof A's `ROOF_RIDGE_COMPONENT` before auditing Roof B, and `writer.startsWith("ROOF")` admitted ridge decor in composed seam audits | HARD_CONSTRAINT: `ComponentPlanCompiler` completes ALL primary roof audits & topology bindings first, then runs deferred ridge jobs sorted deterministically by `roofIdentity`; `RoofSurfaceContinuityAudit.isAuthorizedComposedParticipant` explicitly excludes `ROOF_RIDGE_COMPONENT` (CT10–CT11). |
| Unified `ResolvedRoofSurface` & composite intersection topology (Tasks 1–6) | Only single-layer rectangular `GABLE`/`HIP`/`PYRAMID` had topology; composite roofs (`XIESHAN`, `CROSS_GABLE`, `L-HIP`, `COURTYARD`) and multi-roof intersections lacked ridge/valley/truncation graphs | GEOMETRY: `ResolvedRoofSurface` reuses `RoofGenerator`'s exact height formulas; `CompositeRoofIntersectionSolver` solves `f1(x,z) = f2(x,z)` with bisected ridge truncation and gradient-classified `VALLEY`/`HIP_RIDGE` curves; `CompositeRoofTopologyExtractor` extracts `XIESHAN`, equal/unequal `CROSS_GABLE`, `L-HIP` (concave valley), and annular `COURTYARD` (inner/outer eaves) topologies consumed by `RoofRidgeComponentExecutor` via role defaults or `target_edges`/`target_edge_kinds` (CT01–CT12). |

No prior entry is deleted. Phase D independent multi-tier roofs (`double_eave` remains gated as `UNSUPPORTED_DOUBLE_EAVE`) and cultural decorative templates remain outside C.3. See [C.3 delivery report](PHASE_02_4_3_C_3_DELIVERY_REPORT.md).

## Phase 02.4.3-C.3.1 — composite roof production closure & topology integrity

| Decision | Previous risk | Ownership / remedy / evidence |
|---|---|---|
| Single authoritative `ResolvedRoofSurface` recorded by `RoofGenerator` (Task 1) | `ComponentPlanCompiler` reconstructed fake `ResolvedRoofSurface` instances (`overhang=0, alongDepth=true/false, LINEAR, ZERO, footprint=null`) missing `slot.anchor()` translation; `L-HIP` and `COURTYARD` used drifted independent formulas | GEOMETRY: `RoofGenerator.recordDerivedTopology` records the exact authoritative `ResolvedRoofSurface` (preserving resolved type, `RoofProfile`, `secondaryHeight`, `alongDepth`, `cornerLift`, `overhang`, `ComponentFootprintMask`, `hostId`) in `RoofCompositionAudit`; `ResolvedRoofSurface` shares `lHipRun`/`lHipMaxRun` and continuous `courtyardAnnularRunContinuous` directly with `RoofGenerator` and `CompositeRoofTopologyExtractor` (`CompositeRoofClosureC31Test` CI01–CI02, CI09–CI10). |
| Production multi-roof intersection wiring & cumulative 3+-roof solving (Task 2) | `ComponentPlanCompiler` only logged `solvePair(...)` output; `boundRoofTopologiesByOwner` and `RoofRidgeComponentExecutor` still consumed un-truncated single-roof topologies | GEOMETRY / HARD_CONSTRAINT: `ComponentPlanCompiler` translates recorded `ResolvedRoofSurface`s by `slot.anchor()`, runs `CompositeRoofIntersectionSolver.solveGroup(entries)` across overlapping roofs without overwriting prior truncations, re-binds updated per-roof topologies against final `roofSurfacePatches` + `occludedColumns`, and passes them to `RoofRidgeComponentExecutor` (CI01, CI05–CI06). |
| Mandatory `RoofTopologyValidator` integrity gate (Task 3) | Broken topology graphs (e.g. CT06 `a_eave_west_seg0` 14-block endpoint mismatch, XIESHAN nonexistent `face_slope_a`/`face_slope_b`, solver putting `roof_id` in `adjacentFaceIds`) reached downstream consumers silently | HARD_CONSTRAINT: `RoofTopologyValidator` enforces unique IDs, endpoint existence, curve-to-vertex coordinate agreement (`<= 0.05`), valid `adjacentFaceIds`, finite coordinates, positive arc length, tangent alignment, and optional surface domain bounds; `ComponentPlanCompiler` hard-fails with `E_ROOF_TOPOLOGY_INVALID` before ridge execution if invalid (CI01–CI12). |
| Intersection solver robustness & sampling budget (Tasks 4 & 7) | Coincident 2D surfaces emitted spurious `t=0.5` valleys; closed loops were deleted by `dist3(first, last) < 0.5`; 4-crossing saddles lacked center disambiguation; ambiguous curves defaulted to `VALLEY`; `chainSegments` was $O(S^2)$ with fixed `0.5` step | GEOMETRY: `CompositeRoofIntersectionSolver` skips 2D coincident cells (`coincidentCells` telemetry, zero spurious valleys), preserves closed loops by true polyline arc length, disambiguates saddles with cell-center `g(midX, midZ)`, refines crossings via 1D bisection, classifies via multi-probe local gradients (`VALLEY`/`HIP_RIDGE`/`OCCLUDED_INTERSECTION`), uses $O(S)$ quantized spatial-hash chaining, and caps sampling via `MAX_INTERSECTION_GRID_CELLS = 16,384` (CI03–CI04, Task 7 benchmarks). |
| Complex roof topology fidelity & ridge component final binding (Tasks 5 & 6) | `XIESHAN` referenced nonexistent slope faces; `CROSS_GABLE` used `(span-1)/2.0` and straight valleys on nonlinear profiles; `RoofRidgeComponentExecutor` mixed physical/diagonal connectivity, silently ignored unknown `target_edges`, and could fall back to closed-ring `JUNCTION` vertices for `ridge_terminal` | GEOMETRY / HARD_CONSTRAINT: fixed `XIESHAN` face refs, unified `CROSS_GABLE` `RoofPitchGeometry.halfRun` + exact nonlinear `fPrimary == fSecondary` valley sampling, unified `L-HIP` and off-center `COURTYARD`; `RoofRidgeComponentExecutor` separates `physicalConnectedComponents` vs `visualConnectedComponents`, enforces AND semantics when both `target_edges` and `target_edge_kinds` are set, fails transparently on unknown explicit `target_edges`, and restricts `ridge_terminal` to true open terminals (`RIDGE_END`/`TRUNCATED_END`/degree-1) (CI07–CI12). |

No prior entry is deleted. Phase C.4 (gable infill / complex ornaments), Phase D (independent multi-tier roofs; `double_eave` remains gated as `UNSUPPORTED_DOUBLE_EAVE`), and cultural decorative templates remain outside C.3.1. See [C.3.1 delivery report](PHASE_02_4_3_C_3_1_DELIVERY_REPORT.md).

## Phase 02.4.3-C.4 — Task 0 composite geometry closure & generic topology-based architectural components

| Decision | Previous risk | Ownership / remedy / evidence |
|---|---|---|
| Unconditional composite result write-back & explicit `RoofRelation` (Task 0.1 / 0.2) | `ComponentPlanCompiler` gated topology write-back on `!solvedValleys.isEmpty() \|\| !truncatedRidges.isEmpty()` (skipping full occlusion / eave-only trims), and `solveGroup` treated all XZ-overlapping roofs as upper-envelope boolean subtraction (conflicting with Phase D stacked multi-tier roofs) | GEOMETRY / HARD_CONSTRAINT: `CompositeRoofIntersectionSolver.classifyRelation` separates `INDEPENDENT`, `COMPOSITE_INTERSECTING`, `STACKED_MULTI_TIER` (vertically disjoint tiers preserved intact), and `COINCIDENT`; `ComponentPlanCompiler` consumes all valid composite group results unconditionally whenever `evaluatedCompositePairs > 0` (`RoofTopologyComponentsC4Test` MULTI01–MULTI02). |
| Marching Squares Asymptotic Decider, accurate boundary height & hard sampling budget (Task 0.3 / 0.5 / 0.7) | 4-crossing saddle branch was inverted on `v00=+2,v10=-1,v11=+2,v01=-1,center=+0.5`; domain-boundary cutoffs lifted lower endpoints via `Math.max(ySelf, yOther)`; extreme aspect ratios (`1000×10`) exceeded `MAX_INTERSECTION_GRID_CELLS` after `Math.ceil`; `RoofRidgeComponentExecutor` did not enforce per-edge continuous connectivity | GEOMETRY / HARD_CONSTRAINT: `pairSaddleCrossings` uses bilinear Asymptotic Decider with zero-decider center fallback; `bisectCrossingAgainstOthers` preserves `ySelf` at vertical domain cutoffs and averages only equal-height crossings (`<= 0.15`), iterating up to 24 bisection steps with residual telemetry; post-ceiling hard cap + compile-wide `MAX_COMPILE_INTERSECTION_SAMPLES = 131,072`; per-edge continuous connectivity check in `RoofRidgeComponentExecutor` (`TASK0_03`, `TASK0_07`). |
| Geometric `RoofTopologyValidator` & real face provenance / single-owner shared edges (Task 0.4 / 0.6) | Production compiler called structural-only `validate(topo)`; `inAnySurfaceBounds` checked AABB only; intersection edges defaulted `adjacentFaceIds` to roof's first face and attached to both roofs (risking duplicate construction) | GEOMETRY / HARD_CONSTRAINT: `RoofTopologyValidator.validate(net, surfaces)` validates real `surface.contains(x,z)` (catching courtyard holes & L-cutouts) and continuous height residual (`<= 0.45`), wired into `ComponentPlanCompiler`; `ResolvedRoofSurface.query(x,z)` supplies real slope `faceId`; shared intersection edges assign deterministic single-owner execution in `sharedEdgeOwners` (`TASK0_04`, `AC10`). |
| Generic opt-in topology-bound architectural components & `AssetLibrary` integration (Tasks 1–6) | No unified topology-driven execution for gable infill, eave/edge profile sweeps, arc-length component arrays, or `AssetLibrary` prefab placement | GEOMETRY / HARD_CONSTRAINT / NONBINDING_HINT: added `RoofTopologyComponentContract` + `RoofTopologyComponentExecutor` (`roof_topology_components`, writer `ROOF_TOPOLOGY_COMPONENT`, exempted from `MaterialFallbackPolicy` and `RoofSurfaceContinuityAudit` primary-roof bridging) supporting `gable_infill` (delegating default `RoofGenerator` gable-wall fill only when explicitly authored, preserving `ProtectedVoidIndex` openings), `eave_trim` / `edge_sweep` (deduplicated closed-ring & 3D upturned eaves), `component_array` (atomic arc-length instances), and `library_instance` (reusing existing `AssetLibrary` prefabs with rotation, `mirror_x`, anchor alignment, and BlockState preservation). Synced to Python `roof_profile.py`, `llm_plan_normalization.py`, and `llm_plan_system_prompt.py` with zero cultural keyword auto-insertion (`AC01`–`AC12`). |

No prior entry is deleted. Phase D independent multi-tier roofs (`double_eave` remains gated as `UNSUPPORTED_DOUBLE_EAVE`) and cultural decorative templates remain outside C.4. See [C.4 delivery report](PHASE_02_4_3_C_4_DELIVERY_REPORT.md).

## Phase 02.4.3-C.4.1 — unified architectural component execution & library closure

| Decision | Previous risk | Ownership / remedy / evidence |
|---|---|---|
| Shared physical attachment & multi-layer continuity validation (`RoofComponentSupportUtil`, Task 1) | `RoofTopologyComponentExecutor` ignored `roofSurfacePatches`, `occludedColumns`, and `SurfaceBinding`, allowing floating units (zero occupancy conflict), half-block bottom-slab air gaps, top-slabs at `dy=0`, and stacked bottom-slab gaps to pass | HARD_CONSTRAINT / GEOMETRY: `RoofComponentSupportUtil.validatePhysicalUnit` validates real 6-neighbor `VoxelShape`/`OutlineShape` face contact (`> 1e-4`) against roof/structure/committed blocks (top support, side attachment, under-eave hanging) plus BFS multi-voxel internal continuity; never mutates the roof surface (`AF01`, `AF02`). |
| Local-tangent + domain-probe outward normal & continuous bridged sweep (Tasks 2–3) | `outwardUnitStep()` ignored tangent and used AABB center (failing on non-square rectangles, L-HIP concave corners, and courtyard inner eaves); `executeEdgeSweep()` skipped half-integer `footprintColumns()` and lacked vertical step bridging, fragmenting curved/lifted eaves | GEOMETRY / HARD_CONSTRAINT: `resolveOutwardUnitStep(pt, tan, surface)` probes perpendicular normals via `ResolvedRoofSurface.contains` (with 1-block along-edge corner disambiguation); `executeEdgeSweep` iterates all `sample.footprintColumns()`, inserts vertical step bridges (`|dy| >= 1`), and verifies per-edge connectivity (`AF03`–`AF06`). |
| Per-side `gable_infill` authority & real topology/occlusion closure (Task 4) | `RoofGenerator.hasExplicitGableInfill` globally disabled `sealRoofWalls()` and `horse_head_walls` even when only one gable end was targeted; invalid `target_ids` and `gable_walls=false` conflicts went unchecked | HARD_CONSTRAINT / GEOMETRY: `RoofGenerator.explicitGableInfillTargets` suppresses `sealRoofWalls` ONLY on explicitly targeted gable planes while preserving untargeted gable ends and `horse_head_walls`; `RoofTopologyComponentContract` rejects `gable_walls=false` + `gable_infill` with `E_ROOF_GEOMETRY_CONFLICT`; `executeGableInfill` respects `occludedColumns` and fails/warns on nonexistent `target_ids` (`AF07`, `AF08`). |
| Strict per-kind capability matrix & Java/Python parity (Task 5) | Unconsumed parameters (`spacing` on `gable_infill`, `width` on `library_instance`, `attachment_domain="edge"` ignored on `library_instance`), explicit `null` values, invalid `slab_cap` materials, and malformed list/dict fields were silently ignored or diverged between Java and Python | HARD_CONSTRAINT: `RoofTopologyComponentContract` and Python `roof_profile.py` enforce identical per-kind allowed domains & keys, reject explicit `null`s, non-slab `slab_cap` materials, unknown `EdgeKind`s, and non-list/non-dict types; `library_instance` executes `attachment_domain="edge"` and `component_array` executes `profile="stepped"`; verified via shared `roof_profile_parity_fixtures.json` (`AF11`, `test_roof_profile_b1.py`). |
| Unified right-handed asset transform & native Minecraft `BlockRotation`/`BlockMirror` (Task 6) | `AssetLibrary.rotatePosition()` contained a reflection (`det = -1`), diverging from `RoofTopologyComponentExecutor`, and manual string rewriting missed stairs `shape`, door `hinge`, and wall/fence connections | GEOMETRY: extracted `AssetBlockTransform` shared by `AssetLibrary` and `RoofTopologyComponentExecutor` using proper `BlockRotation` + `BlockMirror.FRONT_BACK` (plus vanilla `StairsBlock` Axis.Z `StairShape` mirror fix), preserving explicitly locked `[...]` BlockStates verbatim (`4×90° == id`, `2×mirror == id`, `AF09`). |
| Shared-edge design-authority arbitration & remaining composite geometry closure (Tasks 7–8) | `CompositeRoofIntersectionSolver` hid shared edges from the lex-larger roof (dropping designs authored only by `roof_b`); `ComponentPlanCompiler` validated each roof against ALL building surfaces and silently ignored `compileBudgetReached` | HARD_CONSTRAINT / GEOMETRY: shared intersection edges remain visible on both participating roofs; `ComponentPlanCompiler.arbitrateSharedEdgeAuthority` executes single-roof claims regardless of ID order, deduplicates identical claims, preserves `USER_EXPLICIT > AI_PLANNED`, and emits `E_ROOF_COMPONENT_CONFLICT` at equal priority; `RoofTopologyValidator` validates non-shared elements against owning surface only and tightens `CLIPPED_OUT` exemption; `SolverTelemetry` separates `gridCells`/`gridNodes`/`validDomainSamples` and `compileBudgetReached` emits an explicit soft warning (`AF10`, `AF12`). |
| Read-only `ComponentLibrarySnapshot` & honest player-storage boundary (Task 9) | No deterministic read-only catalog view over `AssetLibrary` for AI/preview/execution parity, and unclear boundary for live player-captured storage | GEOMETRY / NONBINDING_HINT: added immutable `ComponentLibrarySnapshot` exposing compact metadata (`assetId`, `category`, `size`, `anchor`, `materialVariables`, `supportsRotation`, `supportsMirror`, `geometryFingerprint`) + explicit `withPlayerSnapshotEntries(...)` contract while honestly reporting `playerDiskStorageBound=false` during stateless pure compile (`AF12`). |

No prior entry is deleted. Phase D independent multi-tier roofs (`double_eave` remains gated as `UNSUPPORTED_DOUBLE_EAVE`) and cultural decorative templates remain outside C.4.1. See [C.4.1 delivery report](PHASE_02_4_3_C_4_1_DELIVERY_REPORT.md).

## Phase 02.4.3-D.0 — multi-tier roof architecture & component execution closure

| Decision | Previous risk | Ownership / remedy / evidence |
|---|---|---|
| Per-segment continuous sweep integrity & multi-column diagonal bridging (Task 0.1) | `if (edgeOmitted == 0)` skipped connectivity checks whenever any slice was omitted (leaving 38 isolated 1-block dots in `AF03`); single-column `prevBaseByLane` missed diagonal 45° valley bridges in `AC10` (`visual=3, physical=9`) | GEOMETRY / HARD_CONSTRAINT: `RoofTopologyComponentExecutor.executeEdgeSweep` tracks all columns from the previous sample for adjacent diagonal bridging, splits retained voxels into contiguous segments delimited by omitted/clipped gaps, validates every retained segment independently, and rolls back isolated 1-block debris or illegally broken segments in non-strict mode (`AF03` `visual=1`, `AC10`). |
| Explicit physical support ownership & instance integrity (Task 0.2) | `RoofComponentSupportUtil.lookupExternalState` accepted any block in global `PatchOccupancyIndex`, allowing lower/unrelated roofs to attach to foreign buildings or another roof's decorative components; duplicate candidate coordinates were silently deduplicated | HARD_CONSTRAINT / GEOMETRY: `RoofComponentSupportUtil.SupportOwnershipScope` restricts occupancy support to the current roof, current host, and authorized composite-intersecting/upper-host peers while rejecting foreign decorative writers (`ROOF_RIDGE_COMPONENT`/`ROOF_TOPOLOGY_COMPONENT` from other roofs); `validatePhysicalUnit` separates `externalAttachment`, `ownershipVerified`, `intrinsicComponentCount`, and duplicate-position BlockState conflict checks (`MT07`). |
| Unified shared-edge design authority & canonical local frame (Task 0.3) | `arbitrateSharedEdgeAuthority` only inspected `roof_topology_components`, dropped explicit `"none"` opt-out intent, and let execution owner choice affect shared-edge normal orientation | HARD_CONSTRAINT / GEOMETRY: `ComponentPlanCompiler.arbitrateSharedEdgeAuthority` unifies `roof_ridge_components` + `roof_topology_components` + explicit `"none"` provenance (`USER_EXPLICIT > AI_PLANNED`, `E_ROOF_COMPONENT_CONFLICT` at equal priority); `RoofTopologyComponentExecutor.resolveEdgeOutwardUnitStep` derives a canonical world-sorted start→end frame on shared `intersection_` edges (`MT09`, `MT11`). |
| Asset-local BlockState transform & locked `slab_cap` capability gate (Task 0.4) | `AssetBlockTransform` skipped all `[...]` states indiscriminately; `RoofTopologyComponentContract` and Python `roof_profile.py` skipped `slab_cap` validation for bracketed states (allowing `minecraft:oak_log[axis=y]` + `profile=slab_cap`) | GEOMETRY / HARD_CONSTRAINT: `AssetBlockTransform.applyAndTransformStateString` separates asset-local states (`lockWorldState=false`, rotated/mirrored natively) from explicitly world-locked states; Java & Python reject non-slab bracketed BlockStates under `profile=slab_cap` (`MT08`, `ConstraintParityTest`, `test_roof_profile_b1.py`). |
| Partial intersection completion status & unverified attachment block (Task 0.5) | Budget-exhausted partial intersections only emitted a soft warning while still allowing downstream components to attach to incomplete topology | HARD_CONSTRAINT: `CompositeRoofIntersectionSolver.GroupIntersectionResult` records `CompletionStatus` (`COMPLETE`/`PARTIAL_BUDGET_REACHED`/`FAILED`) and `incompleteRoofIds`; `ComponentPlanCompiler` blocks unverified `roof_topology_components` execution on incomplete roofs with `E_ROOF_INTERSECTION_INCOMPLETE` (`MT10`). |
| Immutable executable `ComponentLibrarySnapshot` (Task 1) | `ComponentLibrarySnapshot` only froze metadata while `RoofTopologyComponentExecutor` still called mutable `AssetLibrary.getAsset(...)` and recomputed fingerprints per spec | GEOMETRY / NONBINDING_HINT: `ComponentLibrarySnapshot` caches frozen `ExecutableAsset` records (immutable `FrozenBlock` geometry + metadata + fingerprint), derives the compact AI catalog from the same snapshot, and executes bundled + injected pre-captured player `ExecutableAsset`s directly via `ComponentPlanCompiler.withLibrarySnapshot(...)` without touching `AssetLibrary.getAsset` or live disk I/O (`MT08`). |
| Independent multi-tier roof contract & per-tier vertical envelopes (Tasks 2–7) | Legacy `double_eave` was a single-generator visual overlay; multi-tier roofs lacked explicit tier metadata, vertical envelope telemetry, and host-penetration tracking | GEOMETRY / HARD_CONSTRAINT: added opt-in `MultiTierRoofContract` (`roof_tier_id`, `roof_tier_order`, `roof_tier_relation`, `upper_host_id`) + `RoofCompositionAudit.TierEnvelope` and `RoofRelation.INTER_TIER_PENETRATED`; keeps legacy `double_eave` frozen (`UNSUPPORTED_DOUBLE_EAVE`), prevents boolean subtraction across `STACKED`/`INDEPENDENT`/`PENETRATED_BY_UPPER_HOST` tiers, preserves inter-tier protected openings, and syncs strict validation to Python `roof_profile.py` without exposing unfinished D.1 features to the LLM prompt (`MT01`–`MT12`). |

No prior entry is deleted. Phase D.1 (arbitrary multi-tier / double-eave generation) and cultural decorative templates remain outside D.0. See [D.0 delivery report](PHASE_02_4_3_D_0_DELIVERY_REPORT.md).

## Phase 02.4.3-D.1 — independent multi-tier roof & double-eave production

| Decision | Previous risk | Ownership / remedy / evidence |
|---|---|---|
| Three-dimensional Y-range occlusion (Task 0.1) | `ComponentPlanCompiler` marked any occupied block above `roofBaseY` as an XZ column occluder regardless of vertical separation, causing vertically stacked upper roofs (`MT03`) to project `169/169` occluded columns onto lower roofs | GEOMETRY / HARD_CONSTRAINT: `ComponentPlanCompiler` precomputes per-roof 3D `[minY, maxY]` and per-column `[colMinY, colMaxY]` bounds so explicitly stacked/independent vertically disjoint tiers and non-sibling vertically separated roofs (`otherMinY > roofActualMaxY + 2` over intact lower columns) never project onto lower tiers (`MT03` `169 -> 0`, `DT01`), while preserving clipped wing abutment occlusion (`FB01`, `oct18_evening_4`). |
| Unified `SupportOwnershipScope` across both executors (Task 0.2) | `SupportOwnershipScope.allows` admitted any same-host component including sibling stacked `ROOF` writers on the same `host_id`, and `RoofRidgeComponentExecutor` did not accept `SupportOwnershipScope` | HARD_CONSTRAINT / GEOMETRY: `SupportOwnershipScope.allows` rejects same-host sibling `ROOF` writers unless explicitly authorized in `allowedOwnerIds`, and `RoofRidgeComponentExecutor` enforces the same `SupportOwnershipScope` on occupancy support cells as `RoofTopologyComponentExecutor` (`DT02`). |
| Full ridge spec shared-edge arbitration & per-source authority (Task 0.3) | `arbitrateSharedEdgeAuthority` compared only `role` and `material` for `roof_ridge_components`, took `Math.max` across both parameter sources regardless of which matched, and did not pass `suppressedEdges` to `RoofRidgeComponentExecutor` | HARD_CONSTRAINT: `arbitrateSharedEdgeAuthority` normalizes all consumed `RoofRidgeComponentContract.Spec` fields (`role`, `material`, `capMaterial`, `width`, `widthAuthored`, `height`, `profile`, `placementMode`, `spacing`, `endStyle`, `strictAttachment`), computes authority rank strictly from the matched source(s), and forwards `suppressedEdges` to both `RoofRidgeComponentExecutor` and `RoofTopologyComponentExecutor` (`DT12`). |
| Unified incomplete-intersection gate & injectable compile budget (Task 0.4) | `E_ROOF_INTERSECTION_INCOMPLETE` ran after `RoofRidgeComponentExecutor` (blocking only `roof_topology_components`), and D.0 tested `PARTIAL_BUDGET_REACHED` via a hand-constructed result | HARD_CONSTRAINT: moved the `roofIncomplete` gate before both `RoofRidgeComponentExecutor` and `RoofTopologyComponentExecutor`, added `CompositeRoofIntersectionSolver.solveGroup(..., int maxCompileSamples)` and `ComponentPlanCompiler.withIntersectionSampleBudget(...)`, and verified both executors block under real end-to-end budget exhaustion (`DT13`). |
| Transactional sweep rollback (`createdKeys` only + atomic multi-width, Task 0.5) | `RoofTopologyComponentExecutor.executeEdgeSweep` rolled back all slice keys from the shared `placed` map, risking deletion of shared corners owned by prior edges/specs and partial multi-lane rollbacks | GEOMETRY / HARD_CONSTRAINT: `executeEdgeSweep` records newly created keys (`createdKeys`) per segment separately from per-lane connectivity keys (`laneKeys`), rolling back only `createdKeys` atomically across all lanes and keeping per-spec `voxelEvidence` synchronized (`DT11`). |
| Executable asset snapshot fidelity & transform capability enforcement (Task 0.6) | `ComponentLibrarySnapshot` conflated geometry and execution fingerprints, allowed player assets to overwrite built-in IDs, and `RoofTopologyComponentExecutor` did not enforce `supportsRotation` / `supportsMirror` | HARD_CONSTRAINT / GEOMETRY: `ComponentLibrarySnapshot.AssetCatalogEntry` separates `geometryFingerprint` (blocks + size) from `executionFingerprint` (metadata + transform flags + material variables + source + executable + geometry), rejects player-vs-builtin ID collisions, forces metadata-only entries to `executable=false`, and `RoofTopologyComponentExecutor` rejects unsupported rotation/mirror with `E_ROOF_COMPONENT_UNSUPPORTED` (`DT15`). |
| Building-level `ResolvedMultiTierLayout` & real inter-tier penetration + annular eaves (Tasks 1–6) | Multi-tier plans lacked building-level validation of tier order, host existence, cycles, and stacked vertical overlap; lower-tier penetration previously required manual `plan_type="courtyard"` and left lower main/hip ridges unclipped | GEOMETRY / HARD_CONSTRAINT: added `MultiTierRoofContract.resolveLayout` (enforcing tier order vs elevation, host existence, no self-reference/cycles, `PENETRATED_BY_UPPER_HOST`/`INDEPENDENT` consistency, and `STACKED` vertical non-overlap with `E_ROOF_TIER_INVALID` / `E_ROOF_GEOMETRY_CONFLICT`), emission + post-emission carving of `upper_host_id` footprints (centered and off-center, without `plan_type="courtyard"`), exact Liang-Barsky `clipTopologyByExclusionBox` truncating lower ridges to `TRUNCATED_END`, and truthful `penetratedByHostIds` recording (`DT03`–`DT10`, `DT14`, `DT16`). |
| D.1 AI capability sync & 5-fingerprint evidence exporter (Tasks 7–9) | LLM prompt did not expose verified independent multi-tier composition; `export_composite_roof_evidence.py` reused `evidenceInputFingerprint` as `sourceFingerprint` | NONBINDING_HINT / HARD_CONSTRAINT: synced verified D.1 multi-tier composition contract (zero cultural keyword triggers; bare single roofs omit tier keys) to `llm_plan_system_prompt.py`, `llm_plan_normalization.py` (`AI_PLANNED` provenance), `roof_profile.py`, and `roof_profile_parity_fixtures.json`; upgraded `export_composite_roof_evidence.py --phase d1` with 5 distinct fingerprints (`sourceFingerprint`, `evidenceInputFingerprint`, `rendererFingerprint`, `manifestFingerprint`, `canonicalFinalGeometryFingerprint`), `workingTreeUncommitted`, and 2-tier/3-tier axonometric building PNGs. |

No prior entry is deleted. Phase D.2 (automatic inter-tier detail orchestration) and cultural decorative templates remain outside D.1; legacy `double_eave` remains frozen (`UNSUPPORTED_DOUBLE_EAVE`). See [D.1 delivery report](PHASE_02_4_3_D_1_DELIVERY_REPORT.md).

## Phase 02.4.3-D.2 — inter-tier architectural organization & general component attachment

| Decision | Previous risk | Ownership / remedy / evidence |
|---|---|---|
| Unified 3D `ResolvedPenetrationDomain` (Task 0.1) | `ComponentEmitPass` and `ComponentPlanCompiler` diverged on host penetration: post-emit carving used 2D rectangular AABB without finite `maxY` or CSG `subtract` voids, deleting concave L-shape/courtyard lower roofs and roofs above finite-height upper hosts | GEOMETRY / HARD_CONSTRAINT: `MultiTierRoofContract.ResolvedPenetrationDomain` captures real `Footprint2D` / post-CSG `csg.voxels()` + finite `[minY..maxY]`, consumed identically by `ComponentEmitPass.trimCollidingRoofOverhang` (excluding penetrating hosts from legacy AABB `foreignBodies`), `ComponentPlanCompiler` post-emit carving, 3D occlusion, and topology clipping (`IT01`, `IT02`, `IT03`). |
| Topology lineage (`sourceEdgeId`) & buried-junction terminal guard (Task 0.2) | Splitting `main_ridge` into `main_ridge_p0` / `main_ridge_p1` broke exact `target_edges` / `target_ids` lookup, and `pen_trunc_*` vertices buried against the penetrating wall risked stray `ridge_terminal` placement | GEOMETRY / HARD_CONSTRAINT: `RoofEdge.sourceEdgeId` preserves original design edge identity across `clipTopologyByPenetrationDomain` (12-step boundary bisection + unique `pen_trunc_<hostId>_<idx>` vertices); both `RoofRidgeComponentExecutor` and `RoofTopologyComponentExecutor` match `e.id()` and `e.effectiveSourceEdgeId()`, while `executeRidgeTerminals` skips buried `pen_trunc_*` vertices (`IT04`). |
| Building-level connected tier groups & 1:N host branching (Task 0.3) | `resolveLayout` checked `roof_tier_order` globally across unrelated buildings (causing false conflicts between independent towers) and stored `upperHostByHost` as a 1:1 map (dropping multiple upper hosts on one lower host) | GEOMETRY / HARD_CONSTRAINT: `resolveLayoutDomains` partitions hosts/roofs into connected building groups via Union-Find, enforces tier ordering strictly within each group, and tracks `upperHostsByHost` as a 1:N multi-value adjacency list with 3-color DFS cycle detection (`IT05`, `IT06`). |
| Validated structural host penetration & `upper_host_ids` (Task 0.4) | Non-structural decorative components (`DECOR_DETAIL`) could be referenced as `upper_host_id`, and hosts strictly below the roof or non-intersecting in 3D were accepted | HARD_CONSTRAINT: `ComponentPlanCompiler` builds `hostDomainsById` strictly from `MassComponentKinds.isCirculationMass(c)`, rejects decorative/non-mass/below-roof/non-intersecting `upper_host_id` / `upper_host_ids` with `E_ROOF_TIER_INVALID`, and supports multi-host `upper_host_ids` lists (`IT06`, `IT07`). |
| Per-claim-layer shared-edge arbitration (Task 0.5) | `arbitrateSharedEdgeAuthority` mixed `roof_ridge_components` and `roof_topology_components` into one conflict bucket and checked `target_edges` with OR semantics, falsely rejecting compatible cross-layer designs | HARD_CONSTRAINT: `arbitrateSharedEdgeAuthority` arbitrates `roof_ridge_components` and `roof_topology_components` independently with exact AND target matching so compatible ridge + sweep/trim layers coexist cleanly while same-layer conflicts still emit `E_ROOF_COMPONENT_CONFLICT` (`IT13`). |
| Final-facing `supportsRotation=false` check & fixed-point sweep rollback (Tasks 0.6–0.7) | `supportsRotation=false` only checked `rotation_steps != 0` (missing auto-oriented edges with `facing != NORTH`), and rolling back a sweep segment could leave a later segment depending on a deleted voxel | HARD_CONSTRAINT / GEOMETRY: `RoofTopologyComponentExecutor` enforces `!supportsRotation()` against the final computed `facing != Direction.NORTH` (`E_ROOF_COMPONENT_UNSUPPORTED`, `IT14`), and `executeEdgeSweep` runs iterative post-rollback support re-verification so no surviving segment depends on rolled-back voxels while preserving shared corners (`DT11`). |
| General `InterTierArchitecturalDomain` & `GeneralArchitecturalAttachmentExecutor` (Tasks 1–5) | Inter-tier architectural assemblies (`colonnade`, `beam_ring`, `junction_molding`, `terrace_railing`, `wall_cornice`, `under_eave_array`) lacked a unified geometric domain and physical-support executor | GEOMETRY / HARD_CONSTRAINT: added `InterTierArchitecturalDomain` (`ROOF_HOST_JUNCTION`, `TERRACE_EDGE`, `HOST_WALL_BAND`, `UNDER_EAVE_RING`, `INTER_TIER_SPAN`) and `GeneralArchitecturalAttachmentExecutor` executing only explicitly authored `inter_tier_attachments` with real `RoofComponentSupportUtil` physical contact, zero silent injection when omitted, and zero cultural keyword triggers (`IT08`–`IT12`, `IT16`). |
| `ComponentLibrarySnapshot.captureFromStorage` bridge (Task 6) | Live `ComponentStorage` (`ComponentDefinition` player-captured disk assets) had no deterministic read-only snapshot bridge into `ComponentLibrarySnapshot` | GEOMETRY / HARD_CONSTRAINT: `ComponentLibrarySnapshot.captureFromStorage(Path, UUID)` freezes player `ComponentDefinition` assets into immutable `ExecutableAsset` entries with `executionFingerprint`, preserving `supportsRotation`/`supportsMirror` from `allowed_facing` and rejecting built-in ID collisions while keeping pure compilation free of live disk I/O (`IT15`). |

No prior entry is deleted. Phase E (end-to-end live-LLM generation evaluation & in-game visual verification) and cultural decorative templates remain outside D.2; legacy `double_eave` remains frozen (`UNSUPPORTED_DOUBLE_EAVE`). See [D.2 delivery report](PHASE_02_4_3_D_2_DELIVERY_REPORT.md).

## Phase 02.4.3-E.0 — architectural capability closure & AI design readiness

| Decision | Previous risk | Ownership / remedy / evidence |
|---|---|---|
| Real multi-elevation & non-rectangular architectural domains (Task 0.1) | `InterTierArchitecturalDomain` extracted only 4 AABB sides at `dom.maxY()`, missing L-shape concave corners, inner courtyard loops, and stepped multi-elevation decks; extracted eagerly even when no `inter_tier_attachments` existed | GEOMETRY / HARD_CONSTRAINT: replaced 4-side AABB extraction with real top-surface flood-fill & ordered polyline tracing across all distinct top elevations (`OUTER`/`INNER` loops, concave L-steps, stepped CSG decks) and lazy extraction gated on `inter_tier_attachments` presence (`EA01`, `EA02`, `EA03`, `EA16`). |
| Distinct semantic attachment domains (Task 0.2) | `UNDER_EAVE_ARRAY`, `WALL_CORNICE`, and `TERRACE_RAILING` all routed to `TERRACE_EDGE`, ignoring real roof overhang eaves and host wall bands | GEOMETRY / HARD_CONSTRAINT: `UNDER_EAVE_ARRAY` now consumes real `UNDER_EAVE` edges extracted directly from compiled `RoofTopology` (`EdgeKind.EAVE`), `WALL_CORNICE` consumes `HOST_WALL_BAND`, `TERRACE_RAILING` consumes `TERRACE_EDGE`, and `JUNCTION_MOLDING` consumes ordered 3D `ROOF_HOST_JUNCTION` polylines (`EA04`, `EA07`). |
| Scoped physical support ownership in `GeneralArchitecturalAttachmentExecutor` (Task 0.3) | All 6 inter-tier attachment kinds used `SupportOwnershipScope.UNRESTRICTED`, allowing unrelated neighbor buildings to serve as false physical support | HARD_CONSTRAINT: removed all `UNRESTRICTED` calls; every attachment executor derives a scoped `SupportOwnershipScope` restricted to the owning host, its own hosted roof / authorized junction peer, and self-attachments, rejecting unrelated foreign structures with `E_ROOF_COMPONENT_UNATTACHABLE` (`EA06`). |
| Order-independent column/beam dependency & continuous sweep rollback (Tasks 0.4–0.5) | `COLONNADE` and `BEAM_RING` depended on JSON list order and did not verify surviving column-top contact; `JUNCTION_MOLDING`/`TERRACE_RAILING` committed per-cell without segment continuity or rollback | GEOMETRY / HARD_CONSTRAINT: canonical dependency ordering always executes `COLONNADE` before `BEAM_RING` (byte-identical regardless of JSON order), `BEAM_RING` spans only surviving column tops along real non-rectangular contours, and `executeContinuousDomainSweep` bridges vertical steps, rolls back isolated 1-cell debris via `createdKeys`, and re-verifies support iteratively (`EA05`, `EA07`). |
| Captured player component coordinate & facing contract (Task 0.6) | `freezeComponentDefinition` set `anchor="BOTTOM_CENTER"` on already anchor-relative `ComponentDefinition.blocks`, causing double size/2 offset on multi-block assets, and collapsed `allowed_facing` to a boolean | GEOMETRY / HARD_CONSTRAINT: `freezeComponentDefinition` subtracts only `anchor.dx/dy/dz`, stores `anchor="ORIGIN"` (zero second offset), preserves negative local coordinates, `anchorFacing`, exact `allowedFacings` set, `supportsMirror` from `placement_rules.allow_mirror`, and `socketIds`; both `RoofTopologyComponentExecutor` and `GeneralArchitecturalAttachmentExecutor` enforce `isFacingAllowed(facing)` and rotate via `relativeFacingFor(facing)` (`EA08`, `EA09`). |
| Strict per-kind `inter_tier_attachments` capability matrix & Java/Python/Schema parity (Task 0.7) | `inter_tier_attachments` lacked per-kind allowed keys, accepted non-string `material` / invalid `open_sides` / `spacing=1` on `colonnade`, returned `SKIPPED` under `strict_attachment=true` with 0 target edges, and had no Python validator, JSON Schema property, or `ConstraintParityTest` coverage | HARD_CONSTRAINT: enforced identical per-kind `ALLOWED_KEYS_BY_KIND` in Java `InterTierArchitecturalDomain.parse`, Python `roof_profile.validate_inter_tier_attachments`, JSON Schema `profile_json_properties()`, `llm_plan_system_prompt.py`, shared `roof_profile_parity_fixtures.json`, and `ConstraintParityTest.java`; `strict_attachment=true` fails with `E_ROOF_COMPONENT_UNATTACHABLE` on missing targets (`EA11`, `EA12`). |
| Live player session snapshot binding & Preview/Apply authority (Tasks 3 & 6) | `LlmPlanPreviewBuilder` did not capture or bind per-player `ComponentLibrarySnapshot` for off-thread/on-thread compilation | GEOMETRY / HARD_CONSTRAINT: `LlmPlanPreviewBuilder.capturePlayerSessionSnapshot` captures an immutable per-player snapshot from `ComponentStorage` before compilation and binds it via `ComponentPlanCompiler.withLibrarySnapshot(...)` across worker threads and main-thread preview paths, carrying `snapshotFingerprint` + `ConfirmedPlanIdentity.patchHash` without touching mutable disk during pure compile (`EA10`, `EA14`, `EA15`). |

No prior entry is deleted. Phase E.1 (live online LLM evaluation), Phase E.2 (live Minecraft visual verification), and Phase E.3 (full multi-turn partial-building editing) remain outside E.0; legacy `double_eave` remains frozen (`UNSUPPORTED_DOUBLE_EAVE`). See [E.0 delivery report](PHASE_02_4_3_E_0_DELIVERY_REPORT.md) and [Architectural Capability Inventory](ARCHITECTURAL_CAPABILITY_INVENTORY.md).

## Phase 02.4.3-E.1 — E.0 production closure, bounded geometry feedback & LLM evaluation harness

| Decision | Previous risk | Ownership / remedy / evidence |
|---|---|---|
| Captured player component coordinate identity (`freezeComponentDefinition`, Task 0.1) | `ComponentLibrarySnapshot.freezeComponentDefinition` subtracted `anchor.dx/dy/dz` from `ComponentDefinition.blocks` whose coordinates are already anchor-relative, shifting non-zero-anchor player assets relative to `ComponentDefinitionCompiler` | GEOMETRY / HARD_CONSTRAINT: `freezeComponentDefinition` preserves `(be.dx, be.dy, be.dz)` verbatim with `anchor="ORIGIN"` and zero double subtraction, matching `ComponentDefinitionCompiler` voxel-for-voxel and BlockState-for-BlockState across all 4 facings (`EI01`, updated `EA08`). |
| Request-level frozen player asset snapshot across AI prompt → compile → repair (Task 0.2) | `BuildPromptContextEnricher` read mutable disk before LLM planning and `LlmPlanPreviewBuilder` re-captured a second snapshot after LLM return, allowing mid-planning disk edits to desync AI catalog from execution | HARD_CONSTRAINT: `BuildRequestProcessor` captures `ComponentLibrarySnapshot` ONCE before prompt enrichment via `LlmPlanPreviewBuilder.captureSessionSnapshotForPlayer(player)`, derives the compact AI catalog (`size`, `anchor`, `allowed_facing`, `mirror`, `sockets`, `executionFingerprint`) directly from that snapshot (`BuildPromptContextEnricher.catalogSummaryFromSnapshot`), and passes the same snapshot into `scheduleBuildPreview(..., gateTicket, requestSnapshot)` → async worker compile → bounded repair (`EI02`, `EI03`). |
| Machine-readable `architectural_capabilities` in `generation_capability_catalog.json` (Task 0.3) | Architectural capability status (`SUPPORTED` / `PARTIAL` / `UNSUPPORTED`) existed only in prose docs rather than the runtime-exported capability catalog | HARD_CONSTRAINT / NONBINDING_HINT: added `"architectural_capabilities"` to `GenerationCapabilityCatalog` and re-exported `src/main/resources/assets/formacraft/generation_capability_catalog.json` via `./gradlew exportGenerationCapabilityCatalog`, honestly marking `multi_turn_partial_edit=PARTIAL` and `legacy_double_eave=UNSUPPORTED` (`EI04`, `GenerationCapabilityCatalogTest`). |
| Real local-tangent `UNDER_EAVE` normals, `INNER` courtyard eaves & `target_roof_id`/`target_sides` (Task 0.4) | `UNDER_EAVE` normals used roof-centroid vectors (inverting concave L-shape/courtyard corners), clipped eaves could fabricate virtual support, and `under_eave_array` could not target specific roofs or sides | GEOMETRY / HARD_CONSTRAINT: `InterTierArchitecturalDomain.extractUnderEaveDomains` computes outward normals from local edge tangent + `ResolvedRoofSurface`/voxel probing, detects `INNER` courtyard loops, strictly requires actual compiled roof voxels (`actualMinY != null`, never fabricating clipped eaves), and exposes `target_roof_id` / `target_sides` synced across Java, Python `roof_profile.py`, and JSON Schema (`EI05`, `EI06`). |
| 6-neighbor voxel BFS connectivity in `executeContinuousDomainSweep` (Task 0.5) | `executeContinuousDomainSweep` only checked segment-step order and isolated 1-cell drops without proving 6-neighbor voxel connectivity across rolled-back segments | GEOMETRY / HARD_CONSTRAINT: `GeneralArchitecturalAttachmentExecutor.executeContinuousDomainSweep` enforces 6-neighbor voxel connectivity (`isSegmentSixNeighborConnected`) alongside transactional `createdKeys` rollback (`EI07`). |
| `PreviewMeta`/`PreviewSnapshot` `snapshotFingerprint` binding & non-null render fingerprints (Task 0.6) | Confirm-time `PreviewStorage.matchesMeta` did not enforce `snapshotFingerprint`, and `export_composite_roof_evidence.py` emitted `null` `canonicalFinalGeometryFingerprint` for E.0 building renders | HARD_CONSTRAINT: `PreviewMeta` and `PreviewSnapshot` carry `snapshotFingerprint` enforced in `PreviewStorage.matchesMeta` (`EI08`, `EI15`), and `export_composite_roof_evidence.py` records non-null `canonicalFinalGeometryFingerprint` hashes for all 4 rendered buildings in `verification.json`. |
| Bounded LLM geometry feedback guard (`GeometryFeedbackGuard`, Task 1) | Compilation failures lacked a structured, bounded, provenance-protecting repair contract for LLM re-planning | HARD_CONSTRAINT: added `GeometryFeedbackGuard` (`MAX_REPAIR_ATTEMPTS = 1`, `FeedbackContext.toPromptPayload()`, `validateRepairCandidate` rejecting `USER_EXPLICIT` mutations and unrelated-component modifications), wired into `LlmPlanPreviewBuilder.scheduleBuildPreview` (`EI09`–`EI12`). |
| E.1 48-case architectural evaluation harness & honest offline/online disclosure (Tasks 2–7) | No natural-language evaluation dataset or hard-gated scoring harness existed for open-ended multi-tier/component LLM designs | NONBINDING_HINT / HARD_CONSTRAINT: added `python_backend/eval/e1_architectural_eval_dataset.json` (48 natural-language cases, L1–L4 × 12, zero raw JSON, zero cultural keyword routing) and `python_backend/eval/e1_live_llm_eval.py` (100-point rubric gated on hard pass, A–I failure taxonomy, `--max-requests`/`--max-cost-usd`, explicit `OFFLINE_REPLAY` / `live_online_executed: false` tagging; `test_e1_eval_harness.py`). |

No prior entry is deleted. Live online LLM API execution (requires configured API key/budget) and Phase E.2 (live Minecraft visual verification) remain explicitly unexecuted in this offline agent environment; legacy `double_eave` remains frozen (`UNSUPPORTED_DOUBLE_EAVE`). See [E.1 delivery report](PHASE_02_4_3_E_1_DELIVERY_REPORT.md).

## Phase 02.4.3-E.1.1 — real LLM execution, geometry feedback & evaluation integrity

| Decision | Previous risk | Ownership / remedy / evidence |
|---|---|---|
| Honest evaluation execution modes & real LLM runner (`e1_live_llm_eval.py`, Tasks 0–1) | `smoke`/`full` fell through to `run_offline_replay` even when credentials existed, `full` selected only smoke cases, and `--max-cost-usd` was parsed without enforcement | HARD_CONSTRAINT: separated `SYNTHETIC_HARNESS_TEST`, `OFFLINE_REPLAY` (reading saved raw responses through real `_normalize_llm_plan_output` + headless Java `HeadlessPlanCompileCli`), `LIVE_ONLINE` (real provider calls, `smoke`=12 / `full`=48, request & USD cost budget, unknown model pricing marked `UNKNOWN_MODEL_PRICE` with `cost_usd=null`), `NOT_EXECUTED`, and `NOT_EVALUATED` (`EF01`, `EF02`, `EF06`, `EF16`). |
| Complete 48-key hard constraint registry & real quality provenance (Tasks 2–3) | Only 4 hard constraints were checked and passing cases received a hardcoded 80-point score (`w * 0.8`) labeled `AUTOMATIC_GEOMETRY` | HARD_CONSTRAINT: implemented `HARD_CONSTRAINT_CHECKERS` covering 100% of all 48 dataset constraint keys (any unimplemented key returns `NOT_EVALUATED` + `hard_passed=false`), separated Plan-Level vs Final-Geometry assertions, deleted the hardcoded 80-point formula, and required real compiled Java geometry / human / vision evidence for scoring (`NOT_EVALUATED` otherwise) (`EF03`, `EF04`, `EF05`). |
| Production general geometry feedback LLM repair loop (`OrchestratorClient` + `LlmPlanPreviewBuilder`, Task 4) | `GeometryFeedbackGuard` only logged diagnostics in `LlmPlanPreviewBuilder`; only `FlatRoofRepairGuard` actually requested LLM repair | HARD_CONSTRAINT / GEOMETRY: added `OrchestratorClient.requestGeometryFeedbackRepair`, `LlmPlanPreviewBuilder.GeometryRepairTransport`, and `compileWithBoundedGeometryRepair` wired into `scheduleBuildPreview` with a single shared `repairAttemptsUsed` counter (`MAX_REPAIR_ATTEMPTS=1`) across flat-roof and general geometry repair, reusing the exact frozen `ComponentLibrarySnapshot` (`EF07`, `EF08`). |
| Parameter-level `RepairAuthorization` & exact diagnostic targeting (`GeometryFeedbackGuard`, Task 5) | Repair guard allowed deleting failed components, mutating plan-level fields or unauthorized params, stripping `design_sources`, and guessed failed components by message substring or last-component fallback | HARD_CONSTRAINT: added field-level `RepairAuthorization` (`allowComponentRemoval=false`, `allowComponentTypeChange=false`, `preserveUnrelatedFields=true`), plan-level & duplicate-ID & `design_sources` integrity checks, exact `failedComponentId`/`failedParam` emitted in `MultiTierRoofContract.ResolvedMultiTierLayout` → `CapabilityGap.details` (zero substring or last-component guessing), and truthful empty `succeededComponentIds` unless explicitly verified (`EF09`, `EF10`, `EF11`). |
| Request snapshot closure & atomic `PreviewStorage` confirm identity (Tasks 6–7) | Sync `tryBuildPreview` branches re-captured mutable disk snapshots, pre-populated client `componentCatalogSummary` could bypass server snapshots, and `PreviewStorage.matchesMeta` skipped check when either fingerprint was blank | HARD_CONSTRAINT: resolved `sessionSnapshot` once before sync/async branching in `scheduleBuildPreview`, forced `BuildPromptContextEnricher` to use `requestSnapshot` as sole catalog authority, replaced uncoupled setter with atomic `PreviewStorage.storeStructure(..., snapshotFingerprint, requireSnapshotIdentity)` + `confirmAndConsumeAtomic` rejecting missing/mismatched/cancelled AI preview identities (`EF12`, `EF13`). |
| Limited geometry & runtime capability closure (Task 8) | Wide courtyards (>10 blocks) failed fixed-distance `INNER` probe, mid-clipped eaves bridged gaps, strict continuous sweeps could silently accept partial segment rollback, and `architectural_capabilities` was unused by Python prompt assembly | GEOMETRY / NONBINDING_HINT: replaced fixed-distance probe with topological exterior BFS flood-fill (`computeExteriorAirXz`), split mid-clipped eaves into independent segments, enforced `strict_partial_sweep_failure` + real block-model contact (`RoofComponentSupportUtil.faceContactArea`, preserving horizontal auto-connecting fences/walls/panes), verified full BlockState + mirror fidelity (`EF14`, `EF15`), and wired `architectural_capabilities()` into `generation_capability.py` + `llm_plan_system_prompt.py`. |

No prior entry is deleted. Live online LLM API execution (no live API key in this offline workspace) and Phase E.2 (live Minecraft visual verification) remain explicitly unexecuted; legacy `double_eave` remains frozen (`UNSUPPORTED_DOUBLE_EAVE`). See [E.1.1 delivery report](PHASE_02_4_3_E_1_1_DELIVERY_REPORT.md).

## 2026-12-16 — Explicit preset authorization and incomplete ASSEMBLY payloads

- EXPLICIT_TEMPLATE (user only). preset_authorization.requested_preset_id shares literal extraction across ASSEMBLY and landmark MODULE. Multiple directives or a detected denial in the same clause withhold authorization. Registry checks remain separate. No style or building inference.
- HARD_CONSTRAINT. auto_apply_assembly_presets preserves malformed envelopes and partial graph/ops input for validation. Empty assembly objects still accept an authorized preset. Existing repair and capability_gap rules apply.
- Coverage in test_preset_authorization.py. No new preset, design default, schema enum or Java executor.

## 2026-12-16 — Landmark misroute diagnostics

- LandmarkMisrouteRepair only diagnoses the existing ASSEMBLY office_ring signature under the existing Eiffel detection scope. Names and IDs are NONBINDING_HINT evidence for diagnostics, never executor selection. The earlier capability gap has priority.
- Removed redundant opt-in substring checks and broad representation/ID checks. No new preset, style, schema enum, design default or geometry substitution. LandmarkMisrouteRepairTest covers unchanged authored plans, misleading request text and gap precedence.

## 2026-12-16 — Contact aperture coordinates

- GEOMETRY. MassJunctionGeometry.throughThicknessOpening centers the requested width by splitting spare cells, with the extra cell on the higher coordinate side. The widest fully supported centered aperture wins among disconnected regions. Equal spans retain input order.
- HARD_CONSTRAINT. Enforce full height, real contact, packed coordinates on both wall ends and the floor. No synthetic contact, lateral search within a damaged region or silent shrinking. Existing insufficient-contact reporting stays in MassJunctionRepair.
- JunctionApertureGeometryTest covers translations, even widths, floor order, disconnected contacts, missing cells and overflow. No new style rules, plan fields, presets or defaults.

## 2026-12-16 — ASSEMBLY facade apertures

- GEOMETRY. AssemblyComponentEmitter preserves doorW/doorH and uses inclusive closed-box bounds. AssemblyFacadeOps selects the requested wall plane. Door sizes describe air. Jambs and lintel surround it. Rectangular windows use exactly winW columns before any trim extending into the gap. Inset trim reserves glass, with excess thickness limited to adjacent spacing.
- TECHNICAL_DEFAULT. Missing box DOOR sillY starts at local y=1 above the slab. An explicit zero survives. Direct OPENINGS keeps its y0 fallback. No change to user-selected materials, architectural routing, presets or style keywords.
- HARD_CONSTRAINT. InvalidOpening reaches AssemblyPatchGenerator as E_ASSEMBLY_OPENING_CONFLICT when individual door/window dimensions cannot fit, or bars obstruct the door or cover all glass in a rectangular grid. FacadeOpeningGeometryTest covers opt-out, omission, extent, transparency, direction and conflicting inputs.

## 2026-12-16 — Authored facade grids and pitch feasibility

- AssemblyComponentEmitter keeps omitted grid fields absent. AssemblyFacadeOps.GridAxis preserves explicit counts, gaps, margins and sill elevations. Only omitted values may fit the wall. Existing preferred defaults are two rows, three columns and two-cell spacing. Explicit zero spacing remains valid. An impossible grid returns E_ASSEMBLY_OPENING_CONFLICT.
- RoofPitchGeometry rejects pitch calculations for explicit unknown or omitted roof types in the parameter-based entry point. Pitch-derived heights pass the shared dimensions and budget checks. The missing-type calculation retains the previous convention. No new design presets or style routing.
- Geometry tests cover exact fit, one-cell deficits, translated coordinates, rotated Xieshan roofs and overhang. Misroute fixtures clear thread-local diagnostics after each test.

## 2026-12-16 — Closed box facade projection and arch sampling

- GEOMETRY. ShellOpeningFrame carries the owning box dimensions, taper and twist only inside compiled facade operations. AssemblyShellOps supplies shared slices, rotation and diagonal raster steps. Preserve local opening columns and inset. Pattern rows follow the wall span.
- HARD_CONSTRAINT. An opening exceeding its host slice uses the existing InvalidOpening diagnostic. Do not shrink or relocate it. No public schema fields, architectural defaults, styles or presets added.
- GEOMETRY. ArchProfile samples exactly the declared number of columns about a half-cell axis. The crown uses the central pair for even widths. Border tests inspect axial neighbors. ShellOpeningFrameTest covers isolation, coordinate alignment, fitted rows, reversed twist, missing space and odd/even arches.

## 2026-12-16 — Roof junction sample coordinates and contact

- GEOMETRY. RoofIntersectionCurves interpolates between column centers in XZ, consistent with discrete points and floor-based voxelization. It indexes crossings by their start cell and chooses a stable endpoint for discrete traversal.
- GEOMETRY. RoofSurfaceIntersection checks actual adjacent occupied elevations on sparse columns. A shared voxel takes priority. Opposite deltas on disconnected islands alone do not indicate contact.
- HARD_CONSTRAINT. RoofHighLowRelation, RoofIntersectionCurves and RoofSurfaceIntersection avoid packing invalid neighbors at the edge of the supported coordinate domain. No changes to architectural intent, roof types, materials, presets or generation defaults.
- RoofJoinSamplingTest covers mirrored seams, block output, branch ordering, isolated crossings, sparse layers and extreme coordinates.
