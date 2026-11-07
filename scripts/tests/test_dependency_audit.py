import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import audit_dependencies as audit


def bom():
    return {"bomFormat": "CycloneDX", "metadata": {"private": "never transmitted"},
            "components": [{"group": "org.example", "name": "fixture", "version": "1.0+1",
                            "purl": "pkg:maven/org.example/fixture@1.0%2B1?type=aar"}]}


class DependencyAuditTest(unittest.TestCase):
    def test_query_contains_only_coordinates_not_bom_metadata(self):
        self.assertEqual(audit.packages_from_bom(bom()), [{"package": {"ecosystem": "Maven", "name": "org.example:fixture"}, "version": "1.0+1"}])

    def test_incomplete_and_unsupported_inventory_cannot_pass(self):
        for invalid in ({}, [], {"bomFormat": "CycloneDX", "components": []},
                        {"bomFormat": "CycloneDX", "components": [{}]},
                        {"bomFormat": "CycloneDX", "components": [None]}):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                audit.packages_from_bom(invalid)
        value = bom()
        value['components'][0]['purl'] = 'pkg:npm/fixture@1.0'
        with self.assertRaises(ValueError):
            audit.packages_from_bom(value)

    def test_pagination_keeps_package_identity_and_deduplicates_ids(self):
        packages = audit.packages_from_bom(bom()) * 2
        replies = iter([{"results": [{}, {"vulns": [{"id": "GHSA-one"}], "next_page_token": "page2"}]},
                        {"results": [{"vulns": [{"id": "GHSA-one"}, {"id": "GHSA-two"}]}]}])
        requests = []
        def request(path, payload):
            requests.append(payload)
            return next(replies)
        result = audit.query_packages(packages, request)
        self.assertEqual(result[0]['advisory_ids'], [])
        self.assertEqual(result[1]['advisory_ids'], ['GHSA-one', 'GHSA-two'])
        self.assertEqual(len(requests[1]['queries']), 1)
        self.assertEqual(requests[1]['queries'][0]['page_token'], 'page2')

    def test_truncated_and_malformed_responses_are_not_clean_scans(self):
        for response in ({}, {"results": []}, {"results": [None]}, {"results": [{"vulns": None}]},
                         {"results": [{"vulns": [{"id": "../bad"}]}]}):
            with self.subTest(response=response), self.assertRaises(ValueError):
                audit.query_packages(audit.packages_from_bom(bom()), lambda *_: response)

    def test_repeated_page_token_cannot_hide_remaining_findings(self):
        with self.assertRaises(ValueError):
            audit.query_packages(audit.packages_from_bom(bom()), lambda *_: {"results": [{"next_page_token": "same"}]})

    def run_audit(self, response):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            inventory = root/'bom.json'
            inventory.write_text(json.dumps(bom()))
            with patch.object(audit, 'OsvClient') as client:
                client.return_value.side_effect = response
                code = audit.main(['--sbom', str(inventory), '--out', str(root/'output')])
            return code, json.loads((root/'output/result.json').read_text())

    def test_network_failure_is_retained_as_incomplete_and_nonzero(self):
        code, report = self.run_audit(OSError('synthetic unavailable API'))
        self.assertEqual(code, 2)
        self.assertEqual(report['status'], 'INCOMPLETE')
        self.assertIn('sbom_sha256', report)

    def test_no_match_and_active_advisory_have_different_exit_codes(self):
        code, report = self.run_audit([{'results': [{}]}])
        self.assertEqual((code, report['status']), (0, 'NO_KNOWN_OSV_MATCHES'))
        code, report = self.run_audit([{'results': [{'vulns': [{'id': 'GHSA-one'}]}]},
                                     {'id': 'GHSA-one', 'modified': '2026-01-01T00:00:00Z', 'affected': []}])
        self.assertEqual((code, report['status']), (1, 'REVIEW_REQUIRED'))

    def test_advisory_detail_failure_does_not_clear_the_batch_finding(self):
        code, report = self.run_audit([{'results': [{'vulns': [{'id': 'GHSA-one'}]}]}, {}])
        self.assertEqual((code, report['status']), (2, 'INCOMPLETE'))
        self.assertEqual(report['packages'][0]['advisory_ids'], ['GHSA-one'])
