import unittest
from copy import deepcopy

from app.services.assembly_plan_validator import (
    auto_apply_assembly_presets, resolve_preset_for_intent, validate_assembly_plan,
)
from app.services.building_research_agent import resolve_landmark_module_for_intent


class PresetAuthorizationTest(unittest.TestCase):
    def test_both_registries_require_opt_in(self):
        for resolve, name in (
            (resolve_preset_for_intent, "spiral_watchtower"),
            (resolve_landmark_module_for_intent, "eiffel_tower"),
        ):
            token = "preset:" + name
            for prefix in ("never use", "don't use", "do not use", "without",
                           "不要使用", "请勿采用", "禁止使用", "别用", "不用"):
                with self.subTest(prefix=prefix, name=name):
                    self.assertIsNone(resolve(prefix + " " + token))
            self.assertEqual(name, resolve("无窗，使用 " + token))
            self.assertEqual(name, resolve("别墅 " + token))
            self.assertIsNone(resolve(token + " preset:other"))
            self.assertIsNone(resolve(token + ".other"))
            self.assertIsNone(resolve("风织浮礁与雾港混合体"))
            self.assertIsNone(resolve("preset:unknown_new_building"))

    def test_incomplete_or_authored_geometry_is_preserved(self):
        for payload in ({"graph": {"connections": [{"from": "a"}]}},
                        {"graph": "bad"}, {"ops": False},
                        {"graph": {"components": [{"id": "authored", "height": 17}]}}):
            plan = {"components": [{"component_type": "ASSEMBLY", "params": {"assembly": payload}}]}
            original = deepcopy(plan)
            issues = validate_assembly_plan(plan)
            auto_apply_assembly_presets(plan, "preset:spiral_watchtower")
            self.assertEqual(original, plan)
            self.assertEqual(issues, validate_assembly_plan(plan))
            if "connections" in str(payload):
                self.assertIn("E_ASSEMBLY_EMPTY", [issue.code for issue in issues])

    def test_malformed_envelopes_are_not_replaced(self):
        for params in ("invalid", {"assembly": "invalid"}):
            plan = {"components": [{"component_type": "ASSEMBLY", "params": params}]}
            original = deepcopy(plan)
            auto_apply_assembly_presets(plan, "preset:spiral_watchtower")
            self.assertEqual(original, plan)
            self.assertTrue(validate_assembly_plan(plan))
