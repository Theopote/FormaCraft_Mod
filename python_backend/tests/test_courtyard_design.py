import unittest
from copy import deepcopy

from app.models.request import BuildRequest, PlayerInfo, Vec3i, WorldContext
from app.services.prompt_assembly import resolve_llm_plan_prompts
from app.services.building_contract import apply_building_contract


def prompt(text, legacy=""):
    req = BuildRequest(player=PlayerInfo(name="p", pos=Vec3i(x=1, y=64, z=2), facing="NORTH"),
                       world=WorldContext(dimension="minecraft:overworld"),
                       userMessage=text, requestText=legacy)
    return resolve_llm_plan_prompts(req, default_system="SYSTEM")[0]


def plan(**params):
    return {"components": [{"component_type": "STRUCTURE", "dimensions": {"width": 48, "depth": 85, "height": 18},
                            "params": {"typology_id": "courtyard_compound", "courtyardCount": 2, **params}}]}


class CourtyardDesignTest(unittest.TestCase):
    def test_native_courtyard_eval_checks_real_layout_not_component_count(self):
        import json
        from pathlib import Path
        from eval.golden_eval import evaluate_plan, promote_scenario_hard_checks
        example = Path(__file__).resolve().parents[1] / "eval/fixtures/plans/mingqing_courtyard_golden.json"
        source = json.loads(example.read_text(encoding="utf8"))
        component = source["components"][0]
        checks = {c.name: c for c in evaluate_plan(source).checks}
        for name in ("courtyard_layout_fit", "courtyard_room_roles",
                     "courtyard_main_eave_advantage", "courtyard_main_ridge_advantage"):
            self.assertTrue(checks[name].passed)
        self.assertNotIn("has_windows", checks)
        self.assertNotIn("has_entrance_component", checks)

        params = component["params"]
        params.update(width=48, depth=85, courtyardCount=2,
                      rooms={"main_hall":{"roofRise":3}, "left_wing":{"plinthHeight":2,"roofRise":12}})
        original = deepcopy(source)
        checks = {c.name: c for c in evaluate_plan(source).checks}
        for key in ("eave", "ridge"):
            check = checks[f"courtyard_main_{key}_advantage"]
            self.assertFalse(check.passed)
            self.assertIn("第1进左厢房", check.detail)
            self.assertIn("低 ", check.detail)
            self.assertFalse(check.hard)
        self.assertEqual(source, original)

        params.update(width=16,depth=16)
        result = evaluate_plan(source)
        promote_scenario_hard_checks(result, {"tags":["courtyard"]})
        failed = next(c for c in result.checks if c.name == "courtyard_layout_fit")
        self.assertTrue(failed.hard)
        self.assertFalse(failed.passed)
        component.update(features=[],params={"typology_id":"unknown_cloud_pavilion"})
        ordinary = {c.name: c for c in evaluate_plan(source).checks}
        self.assertNotIn("courtyard_layout_fit", ordinary)
        self.assertFalse(ordinary["has_entrance_component"].passed)

    def test_opening_uses_only_facing_eaves_and_counts_shared_gate_once(self):
        from app.services.courtyard_feasibility import check_courtyard
        for facing in ("NORTH","SOUTH","EAST","WEST"):
            w,d = (96,56) if facing in ("EAST","WEST") else (56,96)
            for gallery in (False,True):
                source = plan(width=w,depth=d,facing=facing,includeGallery=gallery,
                              rooms={"main_hall":{"roofOverhang":3},"left_wing":{"roofOverhang":0}})
                original = deepcopy(source)
                hints = {}
                check_courtyard(source["components"][0],hints,[])
                report = hints["courtyard_feasibility"]
                self.assertEqual(original,source)
                self.assertEqual([9,9,12],report["axial_ridge_y"])
                first,last = report["sections"]
                self.assertEqual([(19,20),(19,16)] if gallery else [(29,30),(29,26)],
                                 [(s["open_width"],s["open_depth"]) for s in (first,last)])
                self.assertEqual("gallery" if gallery else "room_eaves",first["opening_boundary"])
                self.assertEqual(3.8 if gallery else 4.83,first["width_to_eave_height"])
                self.assertEqual(3.2 if gallery else 4.0,last["depth_to_eave_height"])

    def test_authored_depths_and_clear_proportions(self):
        for facing in ("NORTH", "SOUTH", "EAST", "WEST"):
            w, d = (88, 48) if facing in ("EAST", "WEST") else (48, 88)
            source = plan(width=w, depth=d, facing=facing, courtDepths=[40, 48], includeGallery=True)
            report = apply_building_contract(source, "", finalize=True)["proportion_hints"]["courtyard_feasibility"]
            self.assertEqual([40, 48], report["section_depths"])
            self.assertEqual([(18, 15, 1.2), (14, 20, 0.7)], [
                (s["open_width"], s["open_depth"], s["width_depth_ratio"]) for s in report["sections"]])

    def test_gable_details_respect_room_overrides_and_boolean_types(self):
        for key in ("includeGableTrim", "includeBargeboards"):
            for value, expected in [(False, "estimated_fit"), ("false", "conflict")]:
                source = plan(roomDefaults={key:True}, rooms={"main_hall":{"roofType":"xie_shan",key:value}})
                out = apply_building_contract(source, "", finalize=True)
                report = out["proportion_hints"]["courtyard_feasibility"]
                self.assertEqual(expected, report["status"])
                if expected == "conflict":
                    self.assertIn(key, report["reason"])

    def test_invalid_authored_depths(self):
        for depths in ([88], [40, 47], [40.5, 47.5], [0, 88], [True, 87], [5, 83], "40,48"):
            source = plan(width=48, depth=88, courtDepths=depths)
            report = apply_building_contract(source, "", finalize=True)["proportion_hints"]["courtyard_feasibility"]
            self.assertEqual("conflict", report["status"], depths)

    def test_backend_prompt_contains_room_controls_only_for_explicit_native_requests(self):
        for token in ("typology:courtyard_compound", "typology_id=courtyard_compound", "preset:courtyard_compound"):
            system = prompt(token + " 二进院落")
            for field in ("courtyardCount", "roofCornerLift", "facadeBays", "plinthHeight", "includeGallery",
                          "includeScreenWall", "bracket_stair_block", "ridge_block", "main_hall", "gate_house"):
                self.assertIn(field, system)
        self.assertIn("侧向绕行", prompt("四合院带影壁"))
        self.assertNotIn("courtyardCount", prompt("四合院"))
        self.assertNotIn("courtyardCount", prompt("不要使用 typology:courtyard_compound"))
        self.assertEqual("SYSTEM", prompt("现代办公楼", "typology:courtyard_compound"))
        self.assertIn("courtyardCount", prompt("", "USER REQUEST: typology:courtyard_compound"))

    def test_two_distinct_forms_survive_finalize_without_replacing_other_details(self):
        original = plan(rooms={"main_hall": {"facadeBays": 5, "plinthHeight": 2, "roofType": "ying_shan"}},
                        includeGallery=True)
        before = deepcopy(original)
        text = "typology:courtyard_compound 二进院落，正房歇山顶五开间，厢房硬山顶，带回廊"
        out = apply_building_contract(original, text)
        out = apply_building_contract(out, text, finalize=True)
        self.assertEqual(before, original)
        self.assertNotIn("capability_gap", out)
        params = out["components"][0]["params"]
        self.assertEqual(2, params["courtyardCount"])
        self.assertTrue(params["includeGallery"])
        self.assertEqual({"facadeBays": 5, "plinthHeight": 2, "roofType": "xie_shan"}, params["rooms"]["main_hall"])
        for wing in ("left_wing", "right_wing"):
            self.assertEqual("ying_shan", params["rooms"][wing]["roofType"])
        self.assertNotIn("roof_type", params)
        self.assertEqual(2, len(out["proportion_hints"]["courtyard_roofs"]["requirements"]))

    def test_four_roles(self):
        out = apply_building_contract(plan(), "正房庑殿顶，左厢房悬山顶，右厢房硬山顶，门楼歇山顶", finalize=True)
        self.assertNotIn("capability_gap", out)
        self.assertEqual({"main_hall": "wu_dian", "left_wing": "xuan_shan", "right_wing": "ying_shan",
                          "gate_house": "xie_shan"}, out["proportion_hints"]["courtyard_roofs"]["rooms"])

    def test_conflicts_never_partially_update_rooms(self):
        for item, text in [(plan(), "正房歇山顶，正房硬山顶"), (plan(), "正房重檐歇山顶"),
                           (plan(roomDefaults={"roofCornerLift": 2}), "正房歇山顶，厢房硬山顶")]:
            out = apply_building_contract(item, text, finalize=True)
            self.assertIn("capability_gap", out)
            self.assertNotIn("rooms", out["components"][0]["params"])

    def test_no_guessing_for_multiple_hosts_negation_or_compass_roles(self):
        multi = plan()
        multi["components"].append(deepcopy(multi["components"][0]))
        for item, text in [(multi, "正房歇山顶"), (plan(), "不要使用正房歇山顶"), (plan(), "东厢房硬山顶")]:
            out = apply_building_contract(item, text, finalize=True)
            self.assertNotIn("courtyard_roofs", out["proportion_hints"])
            self.assertNotIn("rooms", out["components"][0]["params"])

    def test_feature_only_native_and_ordinary_composition_are_distinct(self):
        native = plan(roomDefaults={"roofCornerLift": "0"})
        native["components"][0]["features"] = ["typology:courtyard_compound"]
        del native["components"][0]["params"]["typology_id"]
        out = apply_building_contract(native, "正房硬山顶", finalize=True)
        self.assertEqual("ying_shan", out["components"][0]["params"]["rooms"]["main_hall"]["roofType"])
        composition = {"components": [{"component_type": "MASS_MAIN", "params": {},
                                       "dimensions": {"width": 20, "depth": 14, "height": 8}}]}
        out = apply_building_contract(composition, "四合院，正房歇山顶", finalize=True)
        self.assertNotIn("courtyard_roofs", out["proportion_hints"])
        self.assertEqual("MASS_MAIN", out["components"][0]["component_type"])

    def test_numeric_layout_and_materials_survive_two_passes(self):
        original = plan(rooms={"left_wing": {"wall_block": "minecraft:bricks"}})
        original["components"][0]["dimensions"]["depth"] = 96
        before = deepcopy(original)
        text = "五开间三进院落，正房歇山顶，正房台基两格，左右厢房各一开间，正房高于厢房，青砖灰瓦、素雅少装饰"
        out = apply_building_contract(original, text)
        out = apply_building_contract(out, text, finalize=True)
        self.assertEqual(original, before)
        self.assertNotIn("capability_gap", out)
        params = out["components"][0]["params"]
        self.assertEqual(3, params["courtyardCount"])
        self.assertEqual({"roofType": "xie_shan", "plinthHeight": 2, "facadeBays": 5}, params["rooms"]["main_hall"])
        for role in ("left_wing", "right_wing"):
            self.assertEqual(1, params["rooms"][role]["facadeBays"])
        self.assertEqual("minecraft:bricks", params["rooms"]["left_wing"]["wall_block"])
        self.assertEqual({"wall_block": "minecraft:stone_bricks", "roof_block": "minecraft:deepslate_tiles"},
                         params["roomDefaults"])
        self.assertEqual({"main_hall": 8, "left_wing": 5, "right_wing": 5},
                         out["proportion_hints"]["courtyard_layout"]["beam_heights"])

    def test_switches_and_arabic_numerals(self):
        out = apply_building_contract(plan(), "2 进院落，正房 5 开间，左厢房台基 1 格，带回廊，不要影壁，取消垂花门", finalize=True)
        params = out["components"][0]["params"]
        self.assertTrue(params["includeGallery"])
        self.assertFalse(params["includeScreenWall"])
        self.assertFalse(params["includeHangingGate"])
        self.assertEqual(5, params["rooms"]["main_hall"]["facadeBays"])
        self.assertEqual(1, params["rooms"]["left_wing"]["plinthHeight"])
        self.assertNotIn("right_wing", params["rooms"])

    def test_beam_hierarchy_across_all_plinth_levels(self):
        from itertools import product
        from app.services.courtyard_feasibility import courtyard_beam_heights

        for main, left, right, automatic in product(range(3), range(3), range(3), (False, True)):
            levels = {"main_hall": main, "left_wing": left, "right_wing": right}
            beams = courtyard_beam_heights(levels, automatic_main=automatic)
            self.assertEqual((left + 5, right + 5), (beams["left_wing"], beams["right_wing"]))
            # Java computes a local beam height before adding the main plinth.
            local = max(6, 6 + max(left, right) - main) if automatic else 6
            self.assertEqual(main + local, beams["main_hall"])

    def test_raised_wings_use_the_generated_main_beam_height(self):
        for clause in ("厢房台基两格", "左厢房台基两格", "右厢房台基两格"):
            out = apply_building_contract(plan(), "正房高于厢房，" + clause, finalize=True)
            self.assertNotIn("capability_gap", out)
            hints = out["proportion_hints"]
            beams = hints["courtyard_layout"]["beam_heights"]
            self.assertEqual(8, beams["main_hall"])
            self.assertEqual(7, max(beams["left_wing"], beams["right_wing"]))
            self.assertEqual(1, hints["courtyard_feasibility"]["main_eave_advantage"])
            self.assertNotIn("roofRise", out["components"][0]["params"]["rooms"].get("main_hall", {}))

    def test_fixed_main_rise_keeps_height_conflict_and_original_parameters(self):
        for source in (plan(roomDefaults={"roofRise": 4}), plan(rooms={"main_hall": {"roofRise": 3}})):
            original = deepcopy(source["components"][0]["params"])
            out = apply_building_contract(source, "正房高于厢房，厢房台基两格", finalize=True)
            self.assertIn("capability_gap", out)
            self.assertEqual(6, out["proportion_hints"]["courtyard_layout"]["beam_heights"]["main_hall"])
            for key in ("rooms", "roomDefaults"):
                self.assertEqual(original.get(key), out["components"][0]["params"].get(key))

    def test_invalid_controls_leave_all_scoped_changes_unapplied(self):
        for clause in ("正房四开间", "正房三开间，正房五开间", "门楼台基1格", "四进院落",
                       "一进院落，带垂花门", "带回廊，不设回廊"):
            out = apply_building_contract(plan(), "正房歇山顶，" + clause, finalize=True)
            self.assertIn("capability_gap", out, clause)
            self.assertNotIn("rooms", out["components"][0]["params"])
            self.assertNotIn("courtyard_roofs", out["proportion_hints"])
            self.assertEqual("conflict", out["proportion_hints"]["courtyard_layout"]["status"])

    def test_no_inference_from_ambiguous_or_negated_counts(self):
        for text in ("不要三进院落", "第二进院落", "二进或三进院落", "不要正房五开间", "东厢房三开间"):
            out = apply_building_contract(plan(), text, finalize=True)
            self.assertNotIn("courtyard_layout", out["proportion_hints"], text)
        multi = plan()
        multi["components"].append(deepcopy(multi["components"][0]))
        self.assertNotIn("courtyard_layout", apply_building_contract(multi, "五开间三进院落")["proportion_hints"])

    def test_style_guidance_does_not_select_a_native_preset(self):
        system = prompt("四合院，青砖灰瓦、素雅少装饰")
        self.assertIn("减少彩绘", system)
        self.assertIn("深板岩瓦", system)
        self.assertNotIn("courtyardCount", system)
        self.assertNotIn("减少彩绘", prompt("现代办公楼"))

    def test_screen_clearance_respects_gate_axis_gallery_and_opt_out(self):
        from app.services.courtyard_feasibility import check_courtyard
        for facing in ("NORTH","SOUTH","WEST","EAST"):
            for front,length,gallery,reason in (
                    (33,25,False,"至少需要 5 格"), (33,27,False,None),
                    (33,43,True,"面阔"), (43,33,True,"净空"), (43,43,True,None)):
                width,depth = (front,length) if facing in ("NORTH","SOUTH") else (length,front)
                params = dict(width=width,depth=depth,facing=facing,includeGallery=gallery)
                for screen in (True,False):
                    comp = {"params":dict(params,includeScreenWall=screen)}
                    original = deepcopy(comp)
                    hints = {}
                    check_courtyard(comp,hints,[])
                    report = hints["courtyard_feasibility"]
                    self.assertEqual(original,comp)
                    if screen and reason:
                        self.assertEqual("conflict", report["status"], report)
                        self.assertIn(reason,report["reason"])
                    else:
                        self.assertEqual("estimated_fit",report["status"],report)
                        self.assertEqual(screen,"screen_clearance" in report)
                        if screen:
                            self.assertGreaterEqual(report["screen_clearance"]["max_offset"],2)

    def test_shared_gate_gallery_uses_actual_partition_on_each_axis(self):
        from app.services.courtyard_feasibility import check_courtyard
        for facing in ("SOUTH","NORTH","EAST","WEST"):
            width,depth = (33,65) if facing in ("SOUTH","NORTH") else (65,33)
            sizes = [33,32] if facing in ("SOUTH","EAST") else [32,33]
            params = dict(width=width,depth=depth,facing=facing,includeGallery=True,
                          courtyardCount=2,courtDepths=sizes)
            for order in (sizes, sizes[::-1]):
                hints = {}
                comp = {"params":dict(params,courtDepths=order)}
                before = deepcopy(comp)
                check_courtyard(comp,hints,[])
                report = hints["courtyard_feasibility"]
                self.assertEqual("estimated_fit", report["status"], report)
                self.assertEqual(before,comp)
                self.assertEqual(order,report["section_depths"])
                self.assertEqual([100, 100], [s["scale_percent"] for s in report["sections"]])
                self.assertTrue(all(s["open_depth"]>=3 for s in report["sections"]))

    def test_three_courts_cannot_silently_shrink_three_bay_wings(self):
        original = plan()
        original["components"][0]["dimensions"]["depth"] = 96
        text = "五开间三进院落，左右厢房各三开间，正房歇山顶"
        out = apply_building_contract(original, text, finalize=True)
        report = out["proportion_hints"]["courtyard_feasibility"]
        self.assertEqual("conflict", report["status"])
        self.assertIn("差 1 格", report["reason"])
        self.assertIn("左厢房", report["reason"])
        self.assertEqual("conflict", out["proportion_hints"]["courtyard_layout"]["status"])
        self.assertEqual(2, out["components"][0]["params"]["courtyardCount"])
        self.assertNotIn("rooms", out["components"][0]["params"])
        self.assertIn("capability_gap", out)
        fixed = apply_building_contract(out, "五开间三进院落，带回廊", finalize=True)
        self.assertNotIn("capability_gap", fixed)
        self.assertEqual([33, 30, 33], fixed["proportion_hints"]["courtyard_feasibility"]["section_depths"])

    def test_proportion_notes_are_advisory_and_gate_is_counted_once(self):
        from app.services.courtyard_feasibility import check_courtyard
        for facing in ("NORTH", "WEST"):
            w, d = (48, 96) if facing == "NORTH" else (96, 48)
            comp = plan(width=w, depth=d, facing=facing, rooms={"gate_house": {"roofRise": 8}})["components"][0]
            before = deepcopy(comp)
            hints, diagnostics = {}, []
            check_courtyard(comp, hints, diagnostics)
            report = hints["courtyard_feasibility"]
            self.assertEqual(before, comp)
            self.assertEqual([], diagnostics)
            self.assertEqual("estimated_fit", report["status"])
            first, last = report["sections"]
            self.assertEqual(2, len(first["proportion_notes"]))
            self.assertIn("分院门楼举高8格", " ".join(first["proportion_notes"]))
            self.assertEqual(1, len(last["proportion_notes"]))
            self.assertIn("第2进正房举高8格", last["proportion_notes"][0])

    def test_narrow_gallery_reports_clear_opening_without_rejecting(self):
        from app.services.courtyard_feasibility import check_courtyard
        comp = plan(width=33, depth=48, courtyardCount=1, includeGallery=True)["components"][0]
        hints = {}
        check_courtyard(comp, hints, [])
        report = hints["courtyard_feasibility"]
        self.assertEqual("estimated_fit", report["status"])
        self.assertEqual(["第1进净宽3格，小于对应廊檐平均高度5格"], report["sections"][0]["proportion_notes"])

    def test_compact_middle_courts_match_java_wing_and_crossing_shift(self):
        from app.services.courtyard_feasibility import check_courtyard
        for facing in ("NORTH", "SOUTH", "EAST", "WEST"):
            for front in (32, 41, 48, 63, 80, 96):
                middle = 18 if front == 32 else 16
                width, depth = front, 64 + middle
                if facing in ("EAST", "WEST"):
                    width, depth = depth, width
                params = dict(width=width, depth=depth, facing=facing, courtyardCount=3,
                              courtDepths=[32, middle, 32], roomDefaults={"roofOverhang": 2})
                hints = {}
                check_courtyard({"params": params}, hints, [])
                report = hints["courtyard_feasibility"]
                self.assertEqual("estimated_fit", report["status"], report)
                self.assertEqual([100]*3, [section["scale_percent"] for section in report["sections"]])

    def test_shared_java_courtyard_examples(self):
        import json
        from pathlib import Path
        path = Path(__file__).resolve().parents[2] / "src/test/resources/courtyard-feasibility.json"
        for case in json.loads(path.read_text(encoding="utf8")):
            with self.subTest(params=case["params"]):
                request = plan()
                request["components"][0]["params"] = {"typology_id": "courtyard_compound", **case["params"]}
                out = apply_building_contract(request, "", finalize=True)
                report = out["proportion_hints"]["courtyard_feasibility"]
                self.assertEqual(case["fits"], report["status"] == "estimated_fit", report)
                self.assertEqual(case["fits"], "capability_gap" not in out)

    def test_ridge_hierarchy_accounts_for_plinth_and_preserves_design(self):
        for authored, expected in [(None,14),(3,10)]:
            rooms = {"left_wing":{"plinthHeight":2}}
            if authored:
                rooms["main_hall"] = {"roofRise":authored}
            request = plan(courtyardCount=1, rooms=rooms, width=48, depth=48)
            out = apply_building_contract(request, "", finalize=True)
            report = out["proportion_hints"]["courtyard_feasibility"]
            self.assertEqual("estimated_fit",report["status"])
            self.assertEqual({"main_hall":expected,"left_wing":12,"right_wing":10,"gate_house":9},
                             report["sections"][0]["ridge_y"])
            self.assertEqual(expected-12,report["main_ridge_advantage"])
            self.assertEqual({"main_hall":7 if authored else 9,"left_wing":8,"right_wing":6,"gate_house":6},
                             report["sections"][0]["eave_y"])
            self.assertEqual(-1 if authored else 1, report["main_eave_advantage"])
            self.assertEqual(bool(authored), "eave_note" in report)
            self.assertEqual(bool(authored),"hierarchy_note" in report)
            self.assertNotIn("capability_gap",out)

    def test_eave_hierarchy_with_raised_main_and_right_wing(self):
        for main, wing, expected in [(0, 1, 8), (1, 2, 9), (2, 0, 9)]:
            source = plan(rooms={"main_hall":{"plinthHeight":main}, "right_wing":{"plinthHeight":wing}})
            report = apply_building_contract(source, "", finalize=True)["proportion_hints"]["courtyard_feasibility"]
            front, rear = report["sections"]
            self.assertEqual(6, front["eave_y"]["partition_gate"])
            self.assertEqual(expected, rear["eave_y"]["main_hall"])
            self.assertEqual(expected-6-wing, report["main_eave_advantage"])
            self.assertNotIn("eave_note", report)

    def test_three_court_ridge_cap_and_shared_gate_reporting(self):
        request = plan(courtyardCount=3, width=48, depth=96, rooms={"left_wing":{"roofRise":18}})
        out = apply_building_contract(request, "", finalize=True)
        report = out["proportion_hints"]["courtyard_feasibility"]
        sections = [s["ridge_y"] for s in report["sections"]]
        self.assertEqual([9,9,None],[s.get("partition_gate") for s in sections])
        self.assertEqual([9,None,None],[s.get("gate_house") for s in sections])
        self.assertEqual([None,None,15],[s.get("main_hall") for s in sections])
        self.assertEqual(-9,report["main_ridge_advantage"])
        self.assertIn("hierarchy_note",report)
        self.assertNotIn("capability_gap",out)

    def test_unknown_size_and_stale_reports(self):
        request = plan()
        del request["components"][0]["dimensions"]
        out = apply_building_contract(request, "", finalize=True)
        self.assertEqual("unknown_dimensions", out["proportion_hints"]["courtyard_feasibility"]["status"])
        request["components"].append(deepcopy(request["components"][0]))
        request["proportion_hints"] = out["proportion_hints"]
        out = apply_building_contract(request, "", finalize=True)
        self.assertNotIn("courtyard_feasibility", out["proportion_hints"])

    def test_generated_controls_checked_even_without_text(self):
        for overrides, fragment in [
                ({"courtyardCount": 1, "includeHangingGate": True}, "垂花门"),
                ({"rooms": {"east_wing": {}}}, "未知分房"),
                ({"rooms": {"main_hall": {"roofCornerLift": 2, "roofType": "xuan_shan"}}}, "正房翘角"),
                ({"roomDefaults": {"roofOverhang": 4}}, "出檐"),
                ({"includeGallery": True, "gallery": {"clearWidth": 4}}, "净宽")]:
            request = plan()
            request["components"][0]["params"].update(overrides)
            out = apply_building_contract(request, "", finalize=True)
            self.assertIn(fragment, out["proportion_hints"]["courtyard_feasibility"]["reason"])
            self.assertIn("capability_gap", out)
