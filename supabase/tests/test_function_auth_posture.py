"""Every Edge Function must declare its gateway authentication posture.

`supabase functions deploy` uses the `verify_jwt` value from
`supabase/config.toml`. When a function has no declaration it silently inherits
the CLI default, so the repository stops recording which endpoints are
reachable without a user JWT. That is how a function intended to be
authenticated ends up public after a config change.

These are source checks, not a deployment test. They prove the repository
declares its intent; they do not prove the deployed functions match it.
"""
from __future__ import annotations

import tomllib
import unittest
from pathlib import Path

SUPABASE = Path(__file__).resolve().parents[1]
FUNCTIONS_DIR = SUPABASE / "functions"

# The only endpoint reachable without a user JWT. It is server-to-server and
# authenticates with the service role or a webhook secret instead.
PUBLIC_FUNCTIONS = {"send-fcm-push"}


def _config() -> dict:
    with (SUPABASE / "config.toml").open("rb") as handle:
        return tomllib.load(handle)


def _function_names() -> set[str]:
    return {
        path.name
        for path in FUNCTIONS_DIR.iterdir()
        if path.is_dir() and (path / "index.ts").is_file()
    }


class FunctionAuthPostureTests(unittest.TestCase):
    def test_every_function_declares_verify_jwt(self):
        declared = set(_config().get("functions", {}))
        missing = _function_names() - declared
        self.assertEqual(
            missing,
            set(),
            "Edge Functions without an explicit verify_jwt in supabase/config.toml: "
            f"{sorted(missing)}",
        )

    def test_config_does_not_declare_removed_functions(self):
        declared = set(_config().get("functions", {}))
        self.assertEqual(
            declared - _function_names(),
            set(),
            "supabase/config.toml declares functions that no longer exist",
        )

    def test_only_the_webhook_endpoint_is_public(self):
        functions = _config().get("functions", {})
        public = {name for name, cfg in functions.items() if not cfg.get("verify_jwt", True)}
        self.assertEqual(
            public,
            PUBLIC_FUNCTIONS,
            "Unexpected public Edge Function(s); a function reachable without a "
            "user JWT must authenticate the caller itself and be listed here",
        )

    def test_public_endpoint_authenticates_itself(self):
        source = (FUNCTIONS_DIR / "send-fcm-push" / "index.ts").read_text(encoding="utf-8")
        self.assertIn("x-webhook-secret", source)
        self.assertIn("Authorization", source)


if __name__ == "__main__":
    unittest.main()
