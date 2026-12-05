"""Acceptance guards for complete, current production evidence; requires renderer deps."""
import gzip
import json
import importlib.util
import tempfile
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location("roof_evidence",Path(__file__).with_name("export_composite_roof_evidence.py"))
renderer = importlib.util.module_from_spec(spec)
spec.loader.exec_module(renderer)

class EvidenceGuardTest(unittest.TestCase):
    def test_b1_requires_frozen_35_and_all_profile_cases(self):
        with tempfile.TemporaryDirectory() as tmp:
            source=Path(tmp)/"source";output=Path(tmp)/"output";source.mkdir();output.mkdir()
            for name in renderer.B1_CASES:(source/(name+".json")).write_text("{}")
            self.assertEqual(45,len(renderer.require_cases(source,output,renderer.B1_CASES)))
            for missing in ("BG01_lhip_curved","PR08_courtyard_local"):
                p=source/(missing+".json");p.unlink()
                with self.assertRaisesRegex(ValueError,"missing=.*"+missing):renderer.require_cases(source,output,renderer.B1_CASES)
                p.write_text("{}")
    def test_b0_requires_all_prior_cases_and_new_entry_evidence(self):
        with tempfile.TemporaryDirectory() as tmp:
            source=Path(tmp)/"source";output=Path(tmp)/"output";source.mkdir();output.mkdir()
            for name in renderer.B0_CASES:(source/(name+".json")).write_text("{}")
            self.assertEqual(35,len(renderer.require_cases(source,output,renderer.B0_CASES)))
            (source/"BG01_lhip_curved.json").unlink()
            with self.assertRaisesRegex(ValueError,"missing=.*BG01_lhip_curved"):
                renderer.require_cases(source,output,renderer.B0_CASES)
    def test_missing_or_extra_case_cannot_publish_partial_suite(self):
        with tempfile.TemporaryDirectory() as tmp:
            source=Path(tmp)/"source";output=Path(tmp)/"output";source.mkdir();output.mkdir()
            for name in renderer.EXPECTED_CASES:(source/(name+".json")).write_text("{}")
            self.assertEqual(len(renderer.EXPECTED_CASES),len(renderer.require_cases(source,output)))
            missing=source/"TR05_hexagon.json";missing.unlink()
            with self.assertRaisesRegex(ValueError,"missing=.*TR05_hexagon"):renderer.require_cases(source,output)
            missing.write_text("{}")
            (source/"TR99_unexpected.json").write_text("{}")
            with self.assertRaisesRegex(ValueError,"extra=.*TR99_unexpected"):renderer.require_cases(source,output)
    def test_a1_requires_new_cases_as_well_as_all_frozen_cases(self):
        with tempfile.TemporaryDirectory() as tmp:
            source=Path(tmp)/"source";output=Path(tmp)/"output";source.mkdir();output.mkdir()
            for name in renderer.A1_CASES:(source/(name+".json")).write_text("{}")
            self.assertEqual(31,len(renderer.require_cases(source,output,renderer.A1_CASES)))
            (source/"PC04_pyramid_apex_plateau.json").unlink()
            with self.assertRaisesRegex(ValueError,"missing=.*PC04_pyramid_apex_plateau"):
                renderer.require_cases(source,output,renderer.A1_CASES)

    def test_frozen_geometry_drift_cannot_publish_a_new_batch(self):
        with tempfile.TemporaryDirectory() as tmp:
            source=Path(tmp)/"case.json";baseline=Path(tmp)/"frozen";baseline.mkdir()
            value={"case":"case","finalVoxels":[{"x":0,"y":1,"z":0,"blockState":"minecraft:stone"}]}
            (baseline/"case.json.gz").write_bytes(gzip.compress(json.dumps(value).encode()))
            source.write_text(json.dumps(value),encoding="utf-8")
            renderer.require_frozen_geometry([source],baseline)
            value["finalVoxels"][0]["y"]=2;source.write_text(json.dumps(value),encoding="utf-8")
            with self.assertRaisesRegex(ValueError,"frozen geometry drift"):
                renderer.require_frozen_geometry([source],baseline)
            with self.assertRaisesRegex(ValueError,"missing frozen case"):
                renderer.require_frozen_geometry([],baseline)

    def test_old_output_is_not_silently_retained(self):
        with tempfile.TemporaryDirectory() as tmp:
            source=Path(tmp)/"source";output=Path(tmp)/"output";source.mkdir();output.mkdir()
            for name in renderer.EXPECTED_CASES:(source/(name+".json")).write_text("{}")
            (output/"TR99_old.json.gz").write_bytes(b"old")
            with self.assertRaisesRegex(ValueError,"unexpected old output"):renderer.require_cases(source,output)
    def test_fixture_resources_and_build_config_invalidate_fingerprint(self):
        previous=renderer.ROOT
        try:
            with tempfile.TemporaryDirectory() as tmp:
                renderer.ROOT=Path(tmp)
                for name in ("src/test/java/Fixture.java","src/main/resources/palette.json","python_backend/tests/fixtures/case.json","build.gradle"):
                    p=renderer.ROOT/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_bytes(b"original")
                for name in ("src/test/java/Fixture.java","src/main/resources/palette.json","python_backend/tests/fixtures/case.json","build.gradle"):
                    before=renderer.evidence_input_fingerprint();p=renderer.ROOT/name;p.write_bytes(b"changed")
                    self.assertNotEqual(before,renderer.evidence_input_fingerprint(),name)
        finally:renderer.ROOT=previous

if __name__=="__main__":unittest.main()
