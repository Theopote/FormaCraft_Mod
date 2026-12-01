# Sample A — Different eave orthogonal gables

| Field | Value |
|-------|-------|
| geometry | high main gable (ridge∥X / attachY=6) + low wing (ridge∥Z / attachY=3) |
| footprints | high `rect(0,0,10,8)` · low `rect(8,0,8,10)` (L-overlap band) |
| vertical fact | `SURFACE_INTERSECTION` required (≥2 crossings/discrete/segments) |
| execution | `DifferentEaveLocalJoin` local-band cull only (equal-eave global envelope **not** reused) |
| planner outcome | **COMPOSED** (`RoofCompositionPlanner.compose` + verified `VALLEY_JOIN`) |
| retained | all PLACE outside `localBand` unchanged (asserted) |
| unit evidence | `RoofDifferentHeight02423EExecTest.sampleA_differentEaveOrthoGables_localCompose` **PASS** |
| production compile | `production_differentEaveL_compileEmitsComposedOrUnsupportedHonest` — honest gate (COMPOSED **or** no fake success / gap OK) |

**Not claimed:** exported world coords / BlockState dump from a non-helper production surface without planner injection.
