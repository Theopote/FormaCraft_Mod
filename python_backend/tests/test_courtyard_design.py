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
    def test_backend_prompt_contains_room_controls_only_for_explicit_native_requests(self):
        for token in ("typology:courtyard_compound", "typology_id=courtyard_compound", "preset:courtyard_compound"):
            system = prompt(token + " 二进院落")
            for field in ("courtyardCount", "roofCornerLift", "facadeBays", "plinthHeight", "includeGallery",
                          "includeScreenWall", "bracket_stair_block", "main_hall", "gate_house"):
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
