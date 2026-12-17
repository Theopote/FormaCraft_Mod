import json
from pathlib import Path
import unittest
from pydantic import ValidationError
from app.models.request_adapter import FormaRequestAdapter
from app.services.prompt_assembly import resolve_llm_plan_prompts, research_user_text
from app.services.site_context import analyze_site, format_site_context, RULES, HEADER


def request(rows, heights=None, structures=()):
    w, h = len(rows[0]), len(rows)
    known = sum(code != "?" for row in rows for code in row)
    grid = dict(minX=0, minZ=0, maxX=w-1, maxZ=h-1, step=1, coverage=known/(w*h),
                surfaceClass=rows, groundRelY=heights or [
                    [None if code == "?" else 0 for code in row] for row in rows])
    site = dict(schemaVersion=1, origin=[-10,64,3], dimension="minecraft:overworld",
                structures=structures, inner=grid, snapshotHash="ab")
    return FormaRequestAdapter.model_validate(dict(requestText="house", fixedBaseY=0,
        playerPos=dict(x=-10,y=64,z=3), siteContext=site)).to_build_request()


class SiteTest(unittest.TestCase):
    def test_hillside_stream_reference_scene(self):
        # 2026-12-16 synthetic example. @ is column 13, row 11; ^, v and @
        # are natural ground. The last four Y rows in the source describe
        # the bed (-3), not the surface (-2). Only a cluster maximum was
        # specified: index 120 (x=11,z=-8) is a synthetic witness for +7.
        path = Path(__file__).parent / "fixtures" / "site_hillside_stream_32x24.json"
        grid = json.loads(path.read_text(encoding="utf-8"))
        req = FormaRequestAdapter.model_validate(dict(
            requestText="house", playerPos=dict(x=-10,y=64,z=3),
            siteContext=dict(schemaVersion=1,origin=[-10,64,3],dimension="minecraft:overworld",
                             inner=grid,snapshotHash="ab"))).to_build_request()
        data = analyze_site(req.site_context)
        self.assertEqual(("gentle","S",0.37), (data["terrain"],data["downhill"],data["grade"]))
        self.assertEqual((-5,-3,6,4,1), data["pad"])
        self.assertEqual("E", data["approach"])
        self.assertEqual(dict(side="S", span=12, distance=6), data["water_view"])
        self.assertEqual("N", data["service_side"])
        self.assertNotIn("S", data["frontage"])  # bank drop blocks walking, not the view
        self.assertEqual((-2,7), data["bounds"])
        self.assertEqual([(36,11,-8,16,-3,7)], data["clusters"])
        self.assertEqual(7, data["counts"]["T"])
        self.assertEqual(128, data["water_beds_known"])
        self.assertAlmostEqual(128/768, data["water_ratio"])
        self.assertEqual(("X",-2,(1,1)), (data["water_axis"],data["water_y"],data["water_depth_range"]))
        relief = data["relief"]
        self.assertEqual(dict(axis="EW", length=12, point=(0,4)), relief["terrace"])
        self.assertEqual(27, relief["break_count"])
        self.assertEqual(2, relief["strongest"]["drop"])
        self.assertEqual(1.5, relief["peak"]["grade"])
        zones = data["zones"]
        self.assertEqual((96, (0,0)), (zones["level"]["largest"], zones["level"]["point"]))
        self.assertEqual(32, zones["shore"]["count"])
        self.assertEqual(0, zones["access"]["count"])  # east entry hint is not a street
        self.assertEqual(7, zones["canopy"]["count"])
        self.assertEqual(36, zones["avoid"]["count"])
        self.assertGreater(zones["conditional"]["count"], 0)
        text = format_site_context(req)
        for token in ("terrace=EW:12@0,4", "Entry hint=E (terrain", "water view candidate=S", "service rooms uphill N",
                      "shore=32@2,8", "access=0", "avoid=36@13,-6", "median surface Y=-2", "bed Y range=(-3, -3)", "measured beds=128/128",
                      "(36, 11, -8, 16, -3, 7)", "Y (*n repeats) x0=-13 z0=-11 step=1"):
            self.assertIn(token, text)
        self.assertLessEqual(len((text+RULES).encode()),3000)

    def test_sparse_height_indices_are_sampled_not_world_coordinates(self):
        req = request(["#T#", "~~~"], [[3,1,4], [7,5,3]])
        raw = req.site_context.inner.model_dump()
        raw.update(step=2,maxX=4,maxZ=2,obstacleTopRelY={0:8,1:20},waterBedRelY={3:5,4:4})
        req.site_context.inner = type(req.site_context.inner).model_validate(raw)
        data = analyze_site(req.site_context)
        self.assertEqual({(1,0,0,0,0,8),(1,4,0,4,0,4)},set(data["clusters"]))
        self.assertEqual((1,2),data["water_depth_range"])
        self.assertIn("measured beds=2/3",format_site_context(req))

    def test_inconsistent_sparse_elevations_are_rejected(self):
        grid = request([".~?"], [[1,-2,None]]).site_context.inner
        for change in (dict(waterBedRelY={0:0}), dict(waterBedRelY={1:-2}),
                       dict(obstacleTopRelY={0:0}), dict(obstacleTopRelY={2:5})):
            with self.subTest(change=change), self.assertRaises(ValidationError):
                type(grid).model_validate({**grid.model_dump(), **change})
        self.assertIsNone(analyze_site(request(["~"]).site_context)["water_depth_range"])

    def test_terraces_do_not_merge_across_height_breaks(self):
        zones = analyze_site(request(["......"]*3, [[0,0,0,3,3,3]]*3).site_context)["zones"]
        self.assertEqual(dict(count=18, patches=2, largest=9, point=(1,1)), zones["level"])
        self.assertEqual(0, zones["conditional"]["count"])
        for row, expected in (([0,1,2],9), ([0,0,2],0), ([0,0,0],0)):
            with self.subTest(row=row):
                result = analyze_site(request(["..."]*3, [row]*3).site_context)
                self.assertEqual(expected, result["zones"]["conditional"]["count"])

    def test_zone_windows_exclude_hazards_and_registered_structures(self):
        for code in "#TL!~?R":
            with self.subTest(code=code):
                zones = analyze_site(request(["...", "."+code+".", "..."]).site_context)["zones"]
                self.assertEqual(0, zones["level"]["count"]+zones["conditional"]["count"])
        zones = analyze_site(request(["..."]*3, structures=[(1,-1,1,1,8,1)]).site_context)["zones"]
        self.assertEqual(0, zones["level"]["count"])
        self.assertEqual((1,1), zones["avoid"]["point"])

    def test_zone_patch_point_is_on_real_ground_not_inside_a_hole(self):
        zones = analyze_site(request(["TTT","T.T","TTT"]).site_context)["zones"]
        self.assertEqual(8, zones["canopy"]["largest"])
        self.assertEqual((1,0), zones["canopy"]["point"])

    def test_shore_and_paved_access_are_separate_overlays(self):
        req = request(["......."]+["~....R."]*7)
        zones = analyze_site(req.site_context)["zones"]
        self.assertEqual(8, zones["shore"]["count"])  # seven east-bank cells and one northern tip
        self.assertEqual((4,3), zones["access"]["point"])
        self.assertEqual(1, zones["access"]["count"])
        self.assertEqual(0, analyze_site(request(["...R."]*4).site_context)["zones"]["access"]["count"])
        _, prompt = resolve_llm_plan_prompts(req, default_system="test")
        self.assertIn("Advisory overlays", prompt)

    def test_zones_skip_noncontiguous_samples(self):
        req = request(["..."]*3)
        raw = req.site_context.inner.model_dump()
        raw.update(step=2,maxX=4,maxZ=4)
        req.site_context.inner = type(req.site_context.inner).model_validate(raw)
        self.assertIsNone(analyze_site(req.site_context)["zones"])
        self.assertIn("Zones omitted",format_site_context(req))

    def test_opposing_slopes_cancel_in_mean_but_not_local_relief(self):
        ridge = analyze_site(request(["....."]*5, [[0,1,2,1,0]]*5).site_context)
        self.assertEqual(0, ridge["grade"])
        self.assertEqual(1, ridge["relief"]["peak"]["grade"])
        self.assertEqual(dict(axis="NS", length=5, point=(2,2)), ridge["relief"]["ridge"])
        self.assertIsNone(ridge["relief"]["valley"])
        valley = request(["....."]*5, [[y]*5 for y in (2,1,0,1,2)])
        data = analyze_site(valley.site_context)["relief"]
        self.assertEqual(dict(axis="EW", length=5, point=(2,2)), data["valley"])
        self.assertIsNone(data["ridge"])
        _, prompt = resolve_llm_plan_prompts(valley, default_system="test")
        self.assertIn("valley=EW:5@2,2", prompt)

    def test_drop_direction_and_upper_terrace_are_not_reversed(self):
        for row, direction in (([1,1,5,5,5],"W"), ([5,5,5,1,1],"E")):
            data = analyze_site(request(["....."]*4, [row]*4).site_context)["relief"]
            self.assertEqual(dict(drop=4, downhill=direction, point=(2,0)), data["strongest"])
            self.assertEqual(dict(axis="NS", length=4, point=(2,1)), data["terrace"])
            self.assertEqual(4, data["break_count"])

    def test_isolated_spike_is_not_a_ridge_or_a_terrace(self):
        heights = [[0]*5 for _ in range(5)]
        heights[2][2] = 5
        data = analyze_site(request(["....."]*5, heights).site_context)["relief"]
        self.assertEqual(4, data["break_count"])
        for name in ("ridge","valley","terrace"):
            self.assertIsNone(data[name])

    def test_landforms_stop_at_missing_or_excluded_samples(self):
        for code in "?~#TL!R.":
            rows = ["....."]*5
            rows[2] = ".."+code+".."
            heights = [[0,1,2,1,0] for _ in rows]
            heights[2][2] = None if code=="?" else 15
            structures = [(2,0,2,2,20,2)] if code=="." else []
            data = analyze_site(request(rows, heights, structures).site_context)["relief"]
            self.assertEqual(0, data["break_count"])
            self.assertIsNone(data["ridge"])
        self.assertIsNone(analyze_site(request(["~~~"]).site_context)["relief"])

    def test_slope(self):
        site = request(["...."]*4, [[3,2,1,0]]*4).site_context
        data = analyze_site(site)
        self.assertEqual(("steep","E",1), (data["terrain"],data["downhill"],data["grade"]))
        self.assertEqual("W",data["approach"])
        self.assertEqual(-3,data["edges"]["E"])

    def test_flat_obstructions(self):
        site = request(["...#T","...#!","...LL"], structures=[(0,-1,0,0,5,2)]).site_context
        data = analyze_site(site)
        self.assertEqual((1,0,2,2,0),data["pad"])
        self.assertEqual(2,data["clusters"][0][0])

    def test_river(self):
        data = analyze_site(request([".~."]*6).site_context)
        self.assertEqual("Z",data["water_axis"])
        self.assertAlmostEqual(1/3,data["water_ratio"])
        self.assertIsNone(analyze_site(request(["~~~"]).site_context)["pad"])

    def test_coverage(self):
        self.assertIn("below 80%",format_site_context(request(["..??"])))
        self.assertIn("flat",format_site_context(request(["....?"])))
        self.assertRaises(ValidationError, request, ["..?"], [[0,0,0]])
        self.assertRaises(ValidationError, request, ["."*129]*129)

    def test_prompt(self):
        req = request([".."])
        system, prompt = resolve_llm_plan_prompts(req,default_system="test")
        self.assertIn(RULES,system)
        self.assertLess(prompt.index(HEADER),prompt.index("Fixed base Y"))
        self.assertIn("absolute world Y) = 0",prompt)
        self.assertEqual("house",research_user_text(req,prompt))
        req.site_context.dimension = "other"
        self.assertIn("mismatch",format_site_context(req))
        req.site_context = None
        self.assertEqual("",format_site_context(req))

    def test_budget(self):
        req = request(["."*128]*128,[list(range(128))]*128)
        text = format_site_context(req)
        self.assertIn("downhill=W",text)
        self.assertLessEqual(len((text+RULES).encode()),3000)

    def test_street_and_shore_are_distinct(self):
        req = request(["......."]+["~....R."]*7)
        data = analyze_site(req.site_context)
        self.assertEqual({"E":"paving@1","W":"water@1"},data["frontage"])
        self.assertEqual("E",data["approach"])
        self.assertIn("paving@1",format_site_context(req))

    def test_paved_entry_and_view_can_face_opposite_sides(self):
        req = request(["......."]+["~....R."]*7)
        data = analyze_site(req.site_context)
        self.assertEqual("E", data["approach"])
        self.assertEqual("W", data["water_view"]["side"])
        self.assertIsNone(data["service_side"])
        _, prompt = resolve_llm_plan_prompts(req, default_system="test")
        self.assertIn("Entry hint=E (paving", prompt)
        self.assertIn("water view candidate=W", prompt)

    def test_view_requires_contiguous_unobstructed_samples(self):
        for row in ("..~..", "~~~~~"):
            rows = ["....."]*4+[row]
            structures = [] if row == "..~.." else [(2,0,4,2,8,4)]
            req = request(rows, structures=structures)
            self.assertIsNone(analyze_site(req.site_context)["water_view"])
        for obstacle in ("#", "T", "!", "?", "L"):
            req = request(["....."]*4+[obstacle*5, "~~~~~"])
            self.assertIsNone(analyze_site(req.site_context)["water_view"])
        req = request(["....."]*4+["~~~~~"])
        req.site_context.inner.obstacleTopRelY = {22:5}
        self.assertIsNone(analyze_site(req.site_context)["water_view"])

    def test_local_ridge_blocks_water_and_distant_high_edge_is_not_a_service_hint(self):
        rows = ["....."]*6+["~~~~~"]
        req = request(rows, [[0]*5]*5+[[3]*5,[0]*5])
        self.assertIsNone(analyze_site(req.site_context)["water_view"])
        req = request(rows, [[5]*5,[1]*5]+[[0]*5]*5)
        data = analyze_site(req.site_context)
        self.assertEqual("S", data["water_view"]["side"])
        self.assertIsNone(data["service_side"])

    def test_water_surrounding_a_pad_is_not_an_entrance(self):
        req = request(["~~~~~"]+["~...~"]*3+["~~~~~"])
        data = analyze_site(req.site_context)
        self.assertIsNone(data["approach"])
        self.assertIsNotNone(data["water_view"])
        self.assertNotIn("water view candidate",format_site_context(request(["....."]*4)))

    def test_subsampled_grid_never_claims_an_entry_or_a_view(self):
        req = request(["...."]*3+["~~~~"])
        grid = req.site_context.inner
        raw = grid.model_dump()
        raw.update(step=2,maxX=6,maxZ=6)
        req.site_context.inner = type(grid).model_validate(raw)
        data = analyze_site(req.site_context)
        self.assertIsNone(data["water_view"])
        self.assertIsNone(data["relief"])
        self.assertIsNone(data["approach"])

    def test_plaza_and_partial_paving_are_not_streets(self):
        for rows in ([".....RRRRRRRR."]*7, ["......."]*2+[".....R."]*3+["......."]*2):
            self.assertNotIn("E",analyze_site(request(rows).site_context)["frontage"])

    def test_split_level_prompt_is_opt_in(self):
        req=request(["...."])
        req.userMessage="【山地错层】两翼住宅"
        system,_=resolve_llm_plan_prompts(req,default_system="test")
        self.assertIn("two independent rectangular",system)
        self.assertIn("three or four if requested",system)
        for prefix in ("【山地错层】【自动选址】", "【自动选址】【山地错层】"):
            req.userMessage=prefix+"两翼住宅"
            system,_=resolve_llm_plan_prompts(req,default_system="test")
            self.assertIn("Split-level terrain request",system)
        self.assertNotIn("entrance platform",system)
        req.userMessage="【山地错层】【转折台阶】两翼住宅"
        system,_=resolve_llm_plan_prompts(req,default_system="test")
        self.assertIn("ground-floor exterior doorway",system)
        req.userMessage="【山地错层】【入口平台】两翼住宅"
        system,_=resolve_llm_plan_prompts(req,default_system="test")
        self.assertIn("ground-floor exterior doorway",system)
        self.assertNotIn("5x5 forecourt",system)
        req.userMessage="【山地错层】【入口前庭】住宅"
        system,_=resolve_llm_plan_prompts(req,default_system="test")
        self.assertIn("5x5 forecourt",system)
        self.assertIn("ground-floor exterior doorway",system)
        req.userMessage="普通住宅"
        system,_=resolve_llm_plan_prompts(req,default_system="test")
        self.assertNotIn("Split-level terrain request",system)
