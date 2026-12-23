import builtins
import os
import symtable
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

from app.services import search_validate
from app.services.preset_authorization import requested_preset_id
from app.services.llm_plan_component_defaults import _fill_component_params


def referenced_globals(scope):
    for child in scope.get_children():
        yield from referenced_globals(child)
    for symbol in scope.get_symbols():
        if symbol.is_referenced() and symbol.is_global():
            yield symbol.get_name()


class RecheckTest(unittest.TestCase):
    def test_post_contract_revalidation(self):
        import json
        from app.services.ai_planner import _validate_post_contract
        fixture = Path(__file__).resolve().parents[1] / "eval/fixtures/plans/mingqing_courtyard_golden.json"
        plan = json.loads(fixture.read_text("utf8"))
        _validate_post_contract(plan)
        self.assertNotEqual("capability_gap", plan.get("plan_status"))
        invalid = {"components": "invalid"}
        with self.assertLogs(level="WARNING"):
            _validate_post_contract(invalid)
        self.assertEqual("E_PLAN_POST_CONTRACT_INVALID", invalid["capability_gap"]["code"])

    def test_unbound_globals(self):
        for path in (Path(__file__).resolve().parents[1] / "app").rglob("*.py"):
            with self.subTest(path=path):
                table = symtable.symtable(path.read_text("utf-8-sig"), str(path), "exec")
                defined = {s.get_name() for s in table.get_symbols()
                           if s.is_imported() or s.is_assigned() or s.is_namespace()}
                unknown = set(referenced_globals(table)) - defined - set(dir(builtins))
                self.assertFalse(unknown - {"__name__", "__file__", "__package__"})

    def test_preset_suffix(self):
        for suffix in (" 禁用", "，不要用", " 不使用", " is disabled", " do not use"):
            self.assertIsNone(requested_preset_id("preset:hall" + suffix))
        self.assertEqual("hall", requested_preset_id("preset:hall，不要回廊"))

    def test_roof_before_defaults(self):
        for roof in ("xieshan", "wudian", "xuanshan"):
            params = {"roofType": roof, "design_sources": {"roofType": "USER_EXPLICIT"}}
            _fill_component_params(params, {"component_type": "MASS_MAIN", "features": ["gable"]}, {})
            self.assertEqual(roof, params["roof_type"])
            self.assertEqual("USER_EXPLICIT", params["design_sources"]["roof_type"])

    @patch.dict(os.environ, {"SEARCH_PROVIDER": "bing"}, clear=True)
    @patch.object(search_validate, "validate_search_credentials")
    def test_key_isolation(self, probe):
        req = SimpleNamespace(searchApiKey="sample", googleCseCx=None)
        for provider in ("auto", None, "unknown", "duckduckgo", "wikipedia_only"):
            req.searchProvider = provider
            self.assertFalse(search_validate.validate_search_request(req)["ok"])
        probe.assert_not_called()
        for provider in ("bing", "google_cse", "serpapi", "tavily"):
            req.searchProvider = provider
            search_validate.validate_search_request(req)
            cfg = probe.call_args.args[0]
            self.assertEqual([provider.split("_")[0] + "_api_key"],
                             [k for k,v in vars(cfg).items() if v == "sample"])
