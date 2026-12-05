# Phase 02.4.3-B.1 profile geometry entry design

Status: B.1 implementation, 2026-12-05; see PHASE_02_4_3_B_1_DELIVERY_REPORT.md.
B.0 added no new surface implementation.
User/LLM decisions remain in the existing CanonicalBuildingPlan / LlmPlan fields
and their design_sources. This document defines execution interfaces, not a second
roof plan, culture preset, keyword router or authorization to place blocks.

## Responsibility and minimal interface

The native roof form supplies a face-local sample: face identity, surface role,
normalized progress t, real eave/ridge coordinates, run and available envelope.
An explicit profile maps t to normalized height. Voxelization consumes the result
once, with the existing patch ownership/protection/preview pipeline.

The minimal mathematical interface is `evaluate(t) -> normalizedHeight`, plus
validation of domain, endpoints and finite values. A piecewise profile is an
ordered sequence of `(progress, normalizedHeight)` knots in the same interface.
`RoofProfile` now implements that immutable mathematical interface. Canonical
params select linear, power (explicit exponent in (0,32]), or piecewise_linear
(2..64 explicit [progress, normalizedHeight] pairs). Existing fixed power aliases
retain their historic results. No new production class or schema was added by B.0.

## Continuous profile and segmented juzhe

- Linear and existing power curves are continuous profiles on [0,1].
- Piecewise linear juzhe uses strictly increasing progress knots, with endpoints
  exactly (0,0) and (1,1); initially require monotonic heights in [0,1]. Different
  segment slopes are authored design, never inferred from cultural keywords.
- A later smoothing option must preserve knots/endpoints and state its continuity
  order. Do not silently smooth an authored angular fold.
- Reject null, nonfinite numbers, duplicate/reversed progress, missing endpoints,
  out-of-range heights and unsupported combinations with a field-specific gap.
- Missing profile may use a documented TECHNICAL_DEFAULT only. Explicit linear,
  omission or a different authored profile must survive style changes.

Existing native JUANPENG, SALTBOX, BELLCAST and other specialty profiles retain
their intrinsic form. An extra generic profile requires verified composition
semantics; preserving a field without consuming it is never support evidence.

## Endpoint, pitch and sampling contract

For a supported basic pitched face, sample `Y = eaveY + (roof_height-1) * f(t)`.
Pitch remains the eave-to-peak secant. It does not specify local curve tangents or
the collision mesh of Minecraft stairs. Use shared sampled runs, including eaves,
and the existing one-layer height/pitch quantization tolerance.

Evaluate the continuous field before quantization. Use one shared rounding rule
for neighboring faces and retain continuous ridges/apex independently of rounded
platforms. Do not insert a spike, change authored height or stretch a profile to
repair a low-resolution result. Reject infeasible geometry or request replan.

Discrete verification must include odd/even spans, low heights, extreme aspect
ratios, translations, mirrored axes and distinct curvature values that actually
produce distinct final blocks. Check full legal projection, connected occupied
rows, valley continuity, ridge joins and exact BlockStates after final clipping.
Shared valley/ridge samples use the same plan-space position and provenance;
independently rounded incompatible faces cannot be declared a successful join.

## Surface roles and future corner fields

Keep EAVE, SLOPE, RIDGE, VALLEY, HIP and APEX facts separate from block selection
and write permission. A face role does not grant placement in protected sky,
foreign hosts, openings or beyond the selection.

Future B.2 may add an explicitly authored two-dimensional eave/corner field
L(x,z), with its support region, boundary conditions and height budget stated.
It must compose with the base profile without changing the ridge endpoints
unless the design explicitly requests that change. A one-dimensional profile,
extra overhang or decorative block belt is not a wing-corner surface.

## Capability boundary and acceptance

Scalar pitch is currently supported only for the verified full rectangular
sampling domain. An irregular roof without scalar pitch remains eligible for its
existing NATIVE/MASKED execution. L-shaped HIP consumes the existing profile
sampler; B.0 production tests verify that capability without adding a new curve.
Independent layers, per-face pitch, corner lift and three-dimensional eave curves
still need their own executable contracts and tests.

B.1 must retain all 35 B.0 entry samples and the 18 frozen composites, add actual
production voxel evidence for each new profile capability, and run the same gates.
Do not refresh Golden or alter captured plans to hide a change. Physical stair/slab
model quality still needs Minecraft acceptance. B.1 stops before B.2 corner fields.
