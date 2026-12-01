# Sample A — Different eave orthogonal gables

| Field | Value |
|-------|-------|
| geometry | L: high main (ridge∥X) + low wing (ridge∥Z), overlapping height bands |
| planner | **COMPOSED** via `DifferentEaveLocalJoin` + verified `VALLEY_JOIN` |
| production | **COMPOSED** — `RoofDifferentHeight02423EExecTest.production_differentEaveL_mustCompose` |
| trim | authorized 3D loser cells only; outside `localBand` exact retain |
| evidence | ExecTest sampleA + production_differentEaveL_mustCompose |

Not claimed: world-export heightmap/PNG (voxel assertions in tests).
