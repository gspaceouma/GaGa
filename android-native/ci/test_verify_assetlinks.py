"""Regression tests for the Android App Links trust-list gate.

`assetlinks.json` grants App Links authority to every certificate it lists.
Before this gate existed, nothing validated it: the served file had silently
accumulated 12 fingerprints across the 2.3.0 -> 2.8.14 releases, and a wrong or
unattributable certificate could have kept that authority forever.
"""
from __future__ import annotations

import json
import unittest
from pathlib import Path

import verify_assetlinks as gate

ROOT = Path(__file__).resolve().parents[1]


def load(path: Path):
    return json.loads(path.read_text(encoding="utf-8"))


def assetlinks_with(fingerprints: list[str]) -> dict:
    return [
        {
            "relation": [gate.RELATION],
            "target": {
                "namespace": "android_app",
                "package_name": gate.PACKAGE,
                "sha256_cert_fingerprints": fingerprints,
            },
        }
    ]


def trust_with(entries: list[dict]) -> dict:
    return {"package": gate.PACKAGE, "fingerprints": entries}


def fp(char: str) -> str:
    """Build a valid uppercase, colon-separated SHA-256 fingerprint."""
    return ":".join([char.upper() * 2] * 32)


class RepositoryStateTests(unittest.TestCase):
    def setUp(self) -> None:
        self.assetlinks = load(gate.ASSETLINKS)
        self.trust = load(gate.TRUST)

    def test_repository_assetlinks_pass_the_gate(self) -> None:
        lines = gate.validate(self.assetlinks, self.trust)
        self.assertTrue(any("assetlinks OK" in line for line in lines))

    def test_production_certificate_is_served(self) -> None:
        served = {gate._norm(f) for f in gate.served_fingerprints(self.assetlinks)}
        production = {
            gate._norm(e["sha256"])
            for e in self.trust["fingerprints"]
            if e["status"] == "production"
        }
        self.assertEqual(len(production), 1)
        self.assertTrue(production <= served, "production cert must be served")

    def test_every_served_fingerprint_is_documented(self) -> None:
        served = {gate._norm(f) for f in gate.served_fingerprints(self.assetlinks)}
        documented = {gate._norm(e["sha256"]) for e in self.trust["fingerprints"]}
        self.assertEqual(served, documented, "served and documented sets must match")


class RejectionTests(unittest.TestCase):
    def test_undocumented_fingerprint_is_rejected(self) -> None:
        trust = trust_with([{"sha256": fp("a"), "status": "production", "reason": "x"}])
        with self.assertRaises(gate.AssetLinksError):
            gate.validate(assetlinks_with([fp("a"), fp("b")]), trust)

    def test_rejected_status_may_never_be_served(self) -> None:
        trust = trust_with(
            [
                {"sha256": fp("a"), "status": "production", "reason": "x"},
                {"sha256": fp("b"), "status": "rejected", "reason": "throwaway"},
            ]
        )
        with self.assertRaises(gate.AssetLinksError):
            gate.validate(assetlinks_with([fp("a"), fp("b")]), trust)

    def test_missing_production_certificate_is_rejected(self) -> None:
        trust = trust_with(
            [
                {"sha256": fp("a"), "status": "production", "reason": "x"},
                {"sha256": fp("b"), "status": "superseded", "reason": "old"},
            ]
        )
        with self.assertRaises(gate.AssetLinksError):
            gate.validate(assetlinks_with([fp("b")]), trust)

    def test_two_production_identities_are_rejected(self) -> None:
        trust = trust_with(
            [
                {"sha256": fp("a"), "status": "production", "reason": "x"},
                {"sha256": fp("b"), "status": "production", "reason": "y"},
            ]
        )
        with self.assertRaises(gate.AssetLinksError):
            gate.validate(assetlinks_with([fp("a"), fp("b")]), trust)

    def test_extra_statement_is_rejected(self) -> None:
        document = assetlinks_with([fp("a")])
        document.append(document[0])
        trust = trust_with([{"sha256": fp("a"), "status": "production", "reason": "x"}])
        with self.assertRaises(gate.AssetLinksError):
            gate.validate(document, trust)

    def test_wrong_package_is_rejected(self) -> None:
        document = assetlinks_with([fp("a")])
        document[0]["target"]["package_name"] = "com.example.evil"
        trust = trust_with([{"sha256": fp("a"), "status": "production", "reason": "x"}])
        with self.assertRaises(gate.AssetLinksError):
            gate.validate(document, trust)

    def test_wrong_relation_is_rejected(self) -> None:
        document = assetlinks_with([fp("a")])
        document[0]["relation"] = ["delegate_permission/common.get_login_creds"]
        trust = trust_with([{"sha256": fp("a"), "status": "production", "reason": "x"}])
        with self.assertRaises(gate.AssetLinksError):
            gate.validate(document, trust)

    def test_duplicate_fingerprint_is_rejected(self) -> None:
        trust = trust_with([{"sha256": fp("a"), "status": "production", "reason": "x"}])
        with self.assertRaises(gate.AssetLinksError):
            gate.validate(assetlinks_with([fp("a"), fp("a")]), trust)

    def test_malformed_fingerprint_is_rejected(self) -> None:
        trust = trust_with([{"sha256": fp("a"), "status": "production", "reason": "x"}])
        with self.assertRaises(gate.AssetLinksError):
            gate.validate(assetlinks_with(["aa:bb"]), trust)

    def test_entry_without_reason_is_rejected(self) -> None:
        trust = trust_with([{"sha256": fp("a"), "status": "production"}])
        with self.assertRaises(gate.AssetLinksError):
            gate.validate(assetlinks_with([fp("a")]), trust)

    def test_unknown_status_is_rejected(self) -> None:
        trust = trust_with([{"sha256": fp("a"), "status": "maybe", "reason": "x"}])
        with self.assertRaises(gate.AssetLinksError):
            gate.validate(assetlinks_with([fp("a")]), trust)


class StrictModeTests(unittest.TestCase):
    def test_strict_mode_fails_on_unattributed_legacy(self) -> None:
        trust = trust_with(
            [
                {"sha256": fp("a"), "status": "production", "reason": "x"},
                {"sha256": fp("b"), "status": "unattributed-legacy", "reason": "old"},
            ]
        )
        document = assetlinks_with([fp("a"), fp("b")])
        gate.validate(document, trust)  # tolerated by default
        with self.assertRaises(gate.AssetLinksError):
            gate.validate(document, trust, strict=True)

    def test_strict_mode_passes_without_legacy_entries(self) -> None:
        trust = trust_with([{"sha256": fp("a"), "status": "production", "reason": "x"}])
        lines = gate.validate(assetlinks_with([fp("a")]), trust, strict=True)
        self.assertTrue(any("assetlinks OK" in line for line in lines))


if __name__ == "__main__":
    unittest.main()
