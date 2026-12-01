# Sample high_main_low_gable_wing

- contact_class: `ACTUAL_WALL`
- relation: `LOWER_ROOF_TO_HIGH_WALL`
- outward_normal: `(1, 0)`
- contact_cells: 10
- protected_openings: 0
- penetrating_roof_cells: 20
- helper_executor: `EXECUTED` trimmed=20 sealed=0 detail=`roof_side_trim`
- production_outcomes: `wingR:EXECUTED trim=0 seal=0 (already_flush)`
- sole_execution_path: `commitWallAbutmentDeferred` (no post-hoc apply)
- roof patches before→after helper executor: 80→60
- full compile patch count: 2231
- contact sample (≤12): [11,6,3, 11,6,4, 11,6,5, 11,6,6, 11,6,7, 11,7,3, 11,7,4, 11,7,5, 11,7,6, 11,7,7]
