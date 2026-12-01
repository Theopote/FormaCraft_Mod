# Sample tower_low_connector

- contact_class: `ACTUAL_WALL`
- relation: `ROOF_TO_TOWER_WALL`
- outward_normal: `(1, 0)`
- contact_cells: 8
- protected_openings: 0
- penetrating_roof_cells: 0
- helper_executor: `EXECUTED` trimmed=0 sealed=0 detail=`already_flush`
- production_outcomes: `linkR:INDEPENDENT trim=0 seal=0 (no_executable_wall_host)`
- sole_execution_path: `commitWallAbutmentDeferred` (no post-hoc apply)
- capability: **NOT production-supported** — helper finds tower wall; production has no executable host
- roof patches before→after helper executor: 48→48
- full compile patch count: 323
- contact sample (≤12): [5,4,1, 5,4,2, 5,4,3, 5,4,4, 5,5,1, 5,5,2, 5,5,3, 5,5,4]
