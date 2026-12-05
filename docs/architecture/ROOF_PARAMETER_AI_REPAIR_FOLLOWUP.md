# Roof parameter AI repair — integration follow-up

Status: not implemented by B.1, 2026-12-05. Existing automatic repair remains
limited to E_FLAT_ROOF_HOST_COVERAGE. This is a task specification for the existing
preview repair path, not a second planner or a claim of online Provider acceptance.

## Diagnostic input

Consume E_ROOF_GEOMETRY_INVALID, E_ROOF_GEOMETRY_CONFLICT and
E_ROOF_PARAMETER_UNSUPPORTED from CapabilityGap directly. Preserve component_id,
host_id, path, original_parameters, design_sources, parameter_support, dimensions,
repair_policy and suggestions. New B.1 profile errors reach this boundary through
GenerationDiagnostic.capabilityGap, not a parsed exception string.

## Required bounded proposal protocol

1. Snapshot original LlmPlan, original user intent and all USER_EXPLICIT locks,
   including profile knots/exponent aliases and explicit omissions. A proposal
   cannot change those locks, switch to a cultural preset or silently remove a
   requested capability. Unsupported user requirements must remain a visible gap.
2. Ask the existing LLM repair mechanism for a local candidate changing only
   unlocked AI_PLANNED/default fields involved in the diagnostic. Preserve IDs,
   host bindings, geometry outside the declared change set and plan provenance.
3. Validate candidate syntax and lock equality, then compile the entire candidate
   through the production compiler, final spatial validators and quality gates.
   A partial roof patch or a valid JSON object is insufficient for acceptance.
4. Use an explicit maximum of two proposals per preview request, deduplicate
   candidate fingerprints and stop repeated identical diagnostics. Bound Provider
   timeout and honor request cancellation before/after Provider and compilation.
5. Publish only a successfully compiled candidate to the existing preview. Apply
   still requires its normal confirmation and uses the same patch with undo.
   Exhaustion/cancellation returns the original actionable gap and produces no
   world writes. Never retry indefinitely or automatically widen capability.

Acceptance needs simulated end-to-end Provider responses covering successful
local correction, locked-field rejection, unsupported capability, invalid whole
candidate, duplicate proposals, timeout, cancellation and retry exhaustion.
Report simulated and online Provider results separately. B.1 does not enable this
protocol or claim those integration tests have been completed.
