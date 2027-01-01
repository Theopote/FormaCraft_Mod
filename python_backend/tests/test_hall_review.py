import json
import unittest
from unittest.mock import MagicMock, patch
from pydantic import ValidationError
from app.models.request_adapter import FormaRequestAdapter
from app.services import ai_planner
from app.services.hall_review import HallDiagnostic, choose_hall_repair


class HallReviewTests(unittest.TestCase):
    def setUp(self):
        self.req = FormaRequestAdapter(requestText="AI诊断当前厅堂", apiKey="private-key",
                                       model="test", chatHistory=["private-history"]).to_build_request()
        self.base = dict(issues=[dict(code="HALL_GATE", count=14, guidance="检查门洞", offsets=[[1, 3, 4]])],
                         clear=287, reachable=0, choices=[dict(code="HALL_GATE", action="恢复门洞",
                                                               changed=14, remaining=0, reachable=287)])

    def test_full_hall_diagnostic_includes_stairs_but_requires_local_evidence(self):
        codes = ["HALL_ROOF", "HALL_STEPS", "HALL_WINDOW", "HALL_GATE", "HALL_SUPPORT", "HALL_FLOOR",
                 "HALL_OBSTRUCTION", "HALL_FRAME", "HALL_ACCESS", "HALL_FOOTPRINT", "HALL_HEIGHT", "HALL_DISCONNECTED", "HALL_BEARING", "HALL_MATERIAL"]
        self.base["issues"] = [dict(self.base["issues"][0], code=code) for code in codes]
        self.base["choices"] = [dict(self.base["choices"][0], code=code) for code in codes[:8]]
        self.assertEqual(8, len(HallDiagnostic(**self.base).choices))
        self.base["issues"].pop(1)
        with self.assertRaises(ValidationError):
            HallDiagnostic(**self.base)

    def test_material_warning_is_evidence_only(self):
        self.base["issues"].append(dict(self.base["issues"][0], code="HALL_MATERIAL"))
        self.assertEqual(2, len(HallDiagnostic(**self.base).issues))
        self.base["choices"][0]["code"] = "HALL_MATERIAL"
        with self.assertRaises(ValidationError):
            HallDiagnostic(**self.base)

    def test_bearing_is_evidence_only_even_when_present_in_issues(self):
        self.base["issues"].append(dict(self.base["issues"][0], code="HALL_BEARING"))
        self.base["choices"][0]["code"] = "HALL_BEARING"
        with self.assertRaises(ValidationError):
            HallDiagnostic(**self.base)

    def ask(self, reply):
        client = MagicMock()
        call = client.with_options.return_value.chat.completions.create
        call.return_value.choices = [MagicMock()]
        call.return_value.choices[0].message.content = json.dumps(reply)
        with patch.object(ai_planner, "get_client", return_value=client), patch.object(
                ai_planner, "_call_with_timeout", side_effect=lambda f, t: f()):
            result = choose_hall_repair(self.req, HallDiagnostic.model_validate(self.base))
        self.assertNotIn("private-", str(call.call_args.kwargs["messages"]))
        return result

    def test_choose_or_decline(self):
        for code in ["HALL_GATE", "NONE"]:
            self.assertEqual({"code":code}, self.ask({"code":code}))

    def test_courtyard_repairs_are_independent_choices(self):
        codes = ["HALL_FLOOR", "HALL_FRAME", "HALL_ROOF"]
        self.base.update(clear=0, reachable=-1,
                         issues=[dict(code=c, count=1, guidance="院落缺口", offsets=[[12, 5, 8]]) for c in codes],
                         choices=[dict(code=c, action="补回原构件", changed=1, remaining=0, reachable=-1)
                                  for c in codes])
        for code in codes + ["NONE"]:
            self.assertEqual({"code": code}, self.ask({"code": code}))
        with self.assertRaises(ValueError):
            self.ask({"code": "HALL_WINDOW"})

    def test_gallery_surface_trial_can_be_declined_or_selected(self):
        self.base.update(clear=0, reachable=-1,
                         issues=[dict(code="HALL_ROOF", count=3, guidance="回廊屋瓦或屋脊缺失", offsets=[[-47, 6, 38]])],
                         choices=[dict(code="HALL_ROOF", action="补回回廊屋瓦和屋脊", changed=2,
                                       remaining=1, reachable=-1)])
        for code in ["HALL_ROOF", "NONE"]:
            self.assertEqual({"code": code}, self.ask({"code": code}))

    def test_roof_choice_requires_a_local_trial(self):
        reply = {"code": "HALL_ROOF"}
        self.base["issues"].append(dict(code="HALL_ROOF", count=1, guidance="屋面缺失", offsets=[[12, 13, 3]]))
        with self.assertRaises(ValueError):
            self.ask(reply)
        self.base["choices"].append(dict(code="HALL_ROOF", action="补回原瓦", changed=1, remaining=0, reachable=0))
        self.assertEqual(reply, self.ask(reply))
        with self.assertRaises(ValueError):
            self.ask(dict(reply, block="minecraft:stone"))

    def test_bad_model_output(self):
        for bad in [{"code":"HALL_WINDOW"}, {"code":"HALL_GATE","block":"stone"}, None, [], {"code":123}]:
            with self.assertRaises(ValueError):
                self.ask(bad)

    def test_invalid_trial(self):
        for change in [dict(remaining=14), dict(changed=33), dict(reachable=-1), dict(code="HALL_ACCESS")]:
            data = dict(self.base, choices=[dict(self.base["choices"][0], **change)])
            with self.assertRaises(ValidationError):
                HallDiagnostic.model_validate(data)

    def test_offsets_and_unknown_fields(self):
        for change in [dict(offsets=[[1, 2]]), dict(offsets=[[1, 2, 3]]*9),
                       dict(offsets=[[0, 100, 0]]), dict(prompt="do anything")]:
            data = dict(self.base, issues=[dict(self.base["issues"][0], **change)])
            with self.assertRaises(ValidationError):
                HallDiagnostic.model_validate(data)
