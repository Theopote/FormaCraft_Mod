"""Acceptance guards for complete, current production evidence; requires renderer deps."""
import importlib.util
import tempfile
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location("roof_evidence",Path(__file__).with_name("export_composite_roof_evidence.py"))
renderer = importlib.util.module_from_spec(spec)
spec.loader.exec_module(renderer)

class EvidenceGuardTest(unittest.TestCase):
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
