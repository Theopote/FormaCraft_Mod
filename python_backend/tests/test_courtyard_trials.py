import unittest
from copy import deepcopy

from app.services.building_contract import apply_building_contract
from app.services.courtyard_feasibility import check_courtyard


def request(width, depth, **params):
    return {"components": [{"component_type": "STRUCTURE",
                            "dimensions": {"width": width, "depth": depth, "height": 18},
                            "params": {"typology_id": "courtyard_compound", **params}}]}


class CourtyardTrialsTest(unittest.TestCase):
    def test_explicit_wings_are_only_offered_as_a_concession(self):
        source = request(48, 96, courtyardCount=2)
        before = deepcopy(source)
        text = "五开间三进院落，左右厢房各三开间"
        out = apply_building_contract(source, text, finalize=True)
        self.assertEqual(before, source)
        self.assertEqual(2, out["components"][0]["params"]["courtyardCount"])
        self.assertNotIn("rooms", out["components"][0]["params"])
        report = out["proportion_hints"]["courtyard_feasibility"]
        self.assertEqual("conflict", report["status"])
        option, = report["alternatives"]
        self.assertEqual("bays", option["strategy"])
        self.assertEqual({"rooms.left_wing.facadeBays", "rooms.right_wing.facadeBays"},
                         set(option["explicit_changes"]))
        self.assertIn("需放宽指定条件", option["summary"])
        self.assertIn(option["summary"], out["capability_gap"]["suggestions"])

    def test_both_axes_and_eaves_rank_by_request(self):
        source = request(32, 32, includeGallery=True, roomDefaults={"roofOverhang": 3})
        for text, first in [("保持出檐", "both"), ("占地32×32", "eaves")]:
            out = apply_building_contract(source, text, finalize=True)
            options = out["proportion_hints"]["courtyard_feasibility"]["alternatives"]
            self.assertEqual(first, options[0]["strategy"])
            self.assertFalse(options[0]["explicit_changes"])
            self.assertTrue(options[1]["explicit_changes"])
            self.assertEqual(657, next(x["added_area"] for x in options if x["strategy"] == "both"))

    def test_narrow_gallery_and_expand_only_along_entrance_axis(self):
        for facing, width, depth, axis in [("SOUTH", 48, 85, "depth"), ("WEST", 85, 48, "width")]:
            source = request(width, depth, facing=facing, courtyardCount=3, includeGallery=True,
                             gallery={"clearWidth": 5}, design_sources={"gallery.clearWidth": "USER_EXPLICIT"})
            before = deepcopy(source)
            out = apply_building_contract(source, "", finalize=True)
            options = out["proportion_hints"]["courtyard_feasibility"]["alternatives"]
            by_strategy = {item["strategy"]: item for item in options}
            self.assertEqual(0, by_strategy["gallery+eaves"]["added_area"])
            option = by_strategy["gallery+" + axis]
            self.assertEqual(["gallery.clearWidth"], option["explicit_changes"])
            self.assertEqual(288, option["added_area"])
            self.assertEqual([32, 27, 32], option["section_depths"])
            self.assertEqual(before, source)
            self.assertEqual(5, out["components"][0]["params"]["gallery"]["clearWidth"])

    def test_replay_every_option_and_never_recommend_removing_required_eaves(self):
        source = request(32, 32, includeGallery=True, roomDefaults={
            "roofType": "wu_dian", "roofOverhang": 3, "roofCornerLift": 1})
        comp = source["components"][0]
        hints = {}
        check_courtyard(comp, hints, [])
        options = hints["courtyard_feasibility"]["alternatives"]
        self.assertTrue(options)
        for option in options:
            trial = deepcopy(comp)
            for edit in option["changes"]:
                self.assertFalse(edit["path"].endswith("roofOverhang") and edit["after"] == 0)
                target = trial["params"]
                *parents, leaf = edit["path"].split(".")
                for key in parents:
                    target = target.setdefault(key, {})
                target[leaf] = edit["after"]
            verified = {}
            check_courtyard(trial, verified, [])
            self.assertEqual("estimated_fit", verified["courtyard_feasibility"]["status"])
            self.assertNotIn("alternatives", verified["courtyard_feasibility"])

    def test_stale_options_disappear_and_parameter_errors_are_not_tuned(self):
        source = request(48, 85, courtyardCount=3, includeGallery=True)
        out = apply_building_contract(source, "", finalize=True)
        options = out["proportion_hints"]["courtyard_feasibility"]["alternatives"]
        option = next(item for item in options if item["strategy"] == "depth")
        self.assertEqual(91, option["changes"][0]["after"])
        out["components"][0]["dimensions"]["depth"] = 91
        fixed = apply_building_contract(out, "", finalize=True)
        self.assertNotIn("capability_gap", fixed)
        self.assertNotIn("alternatives", fixed["proportion_hints"]["courtyard_feasibility"])
        bad = request(48, 85, includeGallery=True, gallery={"clearWidth": 4})
        report = apply_building_contract(bad, "", finalize=True)["proportion_hints"]["courtyard_feasibility"]
        self.assertNotIn("alternatives", report)
