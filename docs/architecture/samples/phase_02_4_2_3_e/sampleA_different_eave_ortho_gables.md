# Sample A — Different eave orthogonal gables

- geometry: high main gable (ridge∥Z, attachY=6) + low wing gable (ridge∥X, attachY=3)
- footprints: high `rect(0,0,10,8)` · low `rect(8,0,8,10)` (L-overlap band)
- relation requirement: `SURFACE_INTERSECTION` with ≥2 discrete/crossing/segment samples
- execution: `DifferentEaveLocalJoin` → local band cull only (not global equal-eave envelope)
- expected: `COMPOSED` via `RoofCompositionPlanner.compose` with verified `VALLEY_JOIN` edge
- retained: all PLACE cells outside `localBand` unchanged
- evidence source: unit `RoofDifferentHeight02423EExecTest.sampleA_differentEaveOrthoGables_localCompose`
- note: helper surfaces used for local-join unit evidence; production compile tracked in `production_differentEaveL_compileEmitsComposedOrUnsupportedHonest`
