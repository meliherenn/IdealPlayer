"""Offline release-review regressions, prepared for the deferred final test batch."""
import copy
import hashlib
import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from check_native_review import main, review


class NativeReviewTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.evidence = self.root / "review.md"
        self.evidence.write_text("Synthetic exact-build review evidence")
        reference = {"path": "review.md", "sha256": hashlib.sha256(self.evidence.read_bytes()).hexdigest()}
        self.owner = {"coordinate": "test.synthetic:engine:1", "aar_sha256": "a" * 64}
        self.inventory = {"status": "INVENTORIED", "unmatched": [],
                          "libraries": [{"matches": [self.owner]}]}
        self.component = {**self.owner,
                          "security": {"status": "REVIEWED", "evidence": [reference]},
                          "licenses": {"status": "REVIEWED", "evidence": [reference]},
                          "findings": []}
        self.ledger = {"schema_version": 1, "components": [self.component]}

    def test_only_complete_recorded_reviews_clear_gate(self):
        self.assertEqual(review(self.inventory, self.ledger, self.root)["status"],
                         "RECORDED_REVIEWS_COMPLETE")
        self.component["licenses"]["status"] = "REVIEW_REQUIRED"
        self.assertEqual(review(self.inventory, self.ledger, self.root)["status"], "REVIEW_REQUIRED")

    def test_same_version_with_different_aar_cannot_reuse_review(self):
        self.component["aar_sha256"] = "b" * 64
        result = review(self.inventory, self.ledger, self.root)
        self.assertEqual(result["status"], "REVIEW_REQUIRED")
        self.assertEqual(result["pending"][0]["reasons"], ["Exact AAR has no recorded review"])

    def test_reviewed_component_cannot_override_distribution_exclusion(self):
        self.ledger["excluded_components"] = ["test.synthetic:engine"]
        result = review(self.inventory, self.ledger, self.root)
        self.assertEqual(result["status"], "REVIEW_REQUIRED")
        self.assertIn("Component is excluded by the distribution policy", result["pending"][0]["reasons"])

    def test_open_finding_cannot_be_cleared_by_component_status(self):
        self.component["findings"] = [{"id": "SYNTHETIC-1", "status": "REVIEW_REQUIRED", "evidence": []}]
        self.assertEqual(review(self.inventory, self.ledger, self.root)["status"], "REVIEW_REQUIRED")
        self.component["findings"][0]["status"] = "FIXED"
        self.assertEqual(review(self.inventory, self.ledger, self.root)["status"], "REVIEW_REQUIRED")

    def test_changed_or_missing_evidence_reopens_gate(self):
        self.evidence.write_text("Changed review")
        self.assertEqual(review(self.inventory, self.ledger, self.root)["status"], "REVIEW_REQUIRED")
        self.evidence.unlink()
        self.assertEqual(review(self.inventory, self.ledger, self.root)["status"], "REVIEW_REQUIRED")

    def test_evidence_outside_repository_cannot_clear_gate(self):
        self.component["security"]["evidence"][0]["path"] = str(self.evidence)
        self.assertEqual(review(self.inventory, self.ledger, self.root)["status"], "REVIEW_REQUIRED")

    def test_every_possible_owner_requires_review(self):
        self.inventory["libraries"][0]["matches"].append(
            {"coordinate": "test.synthetic:second:1", "aar_sha256": "c" * 64})
        self.assertEqual(review(self.inventory, self.ledger, self.root)["status"], "REVIEW_REQUIRED")

    def test_duplicate_review_and_incomplete_inventory_are_rejected(self):
        self.ledger["components"].append(copy.deepcopy(self.component))
        with self.assertRaises(ValueError):
            review(self.inventory, self.ledger, self.root)
        self.ledger["components"].pop()
        self.inventory["libraries"][0]["matches"] = []
        with self.assertRaises(ValueError):
            review(self.inventory, self.ledger, self.root)

    def test_inventory_from_other_artifact_retains_incomplete_report(self):
        aab, sbom = self.root / "app.aab", self.root / "bom.json"
        aab.write_bytes(b"synthetic bundle")
        sbom.write_text("{}")
        self.inventory.update(aab_sha256="d" * 64, sbom_sha256=hashlib.sha256(sbom.read_bytes()).hexdigest())
        inventory, ledger, out = (self.root / name for name in ("inventory.json", "ledger.json", "result.json"))
        inventory.write_text(json.dumps(self.inventory))
        ledger.write_text(json.dumps(self.ledger))
        self.assertEqual(main(["--inventory", str(inventory), "--ledger", str(ledger),
                               "--aab", str(aab), "--sbom", str(sbom), "--out", str(out)]), 1)
        self.assertEqual(json.loads(out.read_text())["status"], "INCOMPLETE")


if __name__ == "__main__":
    unittest.main()
