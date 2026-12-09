"""Tests for the wallet flag parity guard."""

from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

import check_wallet_flag_parity as guard

MIRROR = """
object WalletFeatureFlags {
    const val VIRTUAL_CARD: Boolean = false
    const val VIRTUAL_CARD_FUNDING: Boolean = false
    const val COIN_TOP_UP: Boolean = false
}
"""

MODEL = """
@Serializable
data class WalletClientFlags(
    @SerialName("virtual_card") val virtualCard: Boolean = false,
    @SerialName("virtual_card_funding") val virtualCardFunding: Boolean = false,
    @SerialName("coin_top_up") val coinTopUp: Boolean = false,
    @SerialName("real_money_p2p") val realMoneyP2p: Boolean = false,
) {
    companion object {
        val DISABLED = WalletClientFlags()
    }
}
"""

MIGRATION = """
insert into public.wallet_feature_flags (flag, enabled)
values ('coin_top_up', false)
on conflict (flag) do nothing;
"""

MULTI_MIGRATION = """
insert into public.wallet_feature_flags (flag, enabled)
values
  ('virtual_card', false),
  ('virtual_card_funding', false)
on conflict (flag) do nothing;
"""


class WalletFlagParityTest(unittest.TestCase):
    def make_root(
        self,
        mirror: str = MIRROR,
        model: str = MODEL,
        migrations: dict[str, str] | None = None,
    ) -> Path:
        root = Path(tempfile.mkdtemp())
        (root / guard.MIRROR_REL).parent.mkdir(parents=True)
        (root / guard.MIRROR_REL).write_text(mirror)
        (root / guard.MODEL_REL).parent.mkdir(parents=True)
        (root / guard.MODEL_REL).write_text(model)
        directory = root / guard.MIGRATIONS_REL
        directory.mkdir(parents=True)
        for name, sql in (migrations or {"20260101000000_flags.sql": MIGRATION}).items():
            (directory / name).write_text(sql)
        return root

    # ---- Happy path ---------------------------------------------------------

    def test_repository_tree_is_in_parity(self) -> None:
        root = Path(__file__).resolve().parents[2]
        self.assertEqual([], guard.check(root))

    def test_clean_fixture_passes(self) -> None:
        self.assertEqual([], guard.check(self.make_root()))

    def test_multi_row_insert_is_parsed(self) -> None:
        root = self.make_root(migrations={"20260101000000_flags.sql": MULTI_MIGRATION})
        self.assertEqual([], guard.check(root))
        self.assertEqual(
            {"virtual_card": False, "virtual_card_funding": False},
            guard.seeded_flags(root),
        )

    # ---- Failures -----------------------------------------------------------

    def test_server_flag_enabled_is_rejected(self) -> None:
        sql = MIGRATION.replace("('coin_top_up', false)", "('coin_top_up', true)")
        problems = guard.check(self.make_root(migrations={"20260101000000_flags.sql": sql}))
        self.assertTrue(any("coin_top_up" in p and "seeded true" in p for p in problems), problems)

    def test_mirror_constant_enabled_is_rejected(self) -> None:
        mirror = MIRROR.replace("COIN_TOP_UP: Boolean = false", "COIN_TOP_UP: Boolean = true")
        problems = guard.check(self.make_root(mirror=mirror))
        self.assertTrue(any("COIN_TOP_UP" in p and "must ship false" in p for p in problems), problems)

    def test_model_default_enabled_is_rejected(self) -> None:
        model = MODEL.replace(
            '@SerialName("real_money_p2p") val realMoneyP2p: Boolean = false',
            '@SerialName("real_money_p2p") val realMoneyP2p: Boolean = true',
        )
        problems = guard.check(self.make_root(model=model))
        self.assertTrue(any("real_money_p2p" in p and "must be false" in p for p in problems), problems)

    def test_missing_model_field_is_rejected(self) -> None:
        model = MODEL.replace(
            '    @SerialName("real_money_p2p") val realMoneyP2p: Boolean = false,\n', ""
        )
        problems = guard.check(self.make_root(model=model))
        self.assertTrue(any("real_money_p2p" in p and "missing" in p for p in problems), problems)

    def test_disagreeing_sides_are_rejected(self) -> None:
        # Server says off, mirror says on: the exact drift this guard exists for.
        mirror = MIRROR.replace("COIN_TOP_UP: Boolean = false", "COIN_TOP_UP: Boolean = true")
        problems = guard.check(self.make_root(mirror=mirror))
        self.assertTrue(any("on the server" in p for p in problems), problems)

    def test_missing_mirror_file_is_rejected(self) -> None:
        root = self.make_root()
        (root / guard.MIRROR_REL).unlink()
        problems = guard.check(root)
        self.assertTrue(any("no WalletFeatureFlags constants" in p for p in problems), problems)

    def test_missing_seed_rows_are_rejected(self) -> None:
        root = self.make_root(migrations={"20260101000000_other.sql": "select 1;"})
        problems = guard.check(root)
        self.assertTrue(any("no wallet_feature_flags seed rows" in p for p in problems), problems)

    def test_main_reports_failure_with_nonzero_exit(self) -> None:
        mirror = MIRROR.replace("COIN_TOP_UP: Boolean = false", "COIN_TOP_UP: Boolean = true")
        root = self.make_root(mirror=mirror)
        self.assertEqual(1, guard.main([str(root)]))
        self.assertEqual(0, guard.main([str(self.make_root())]))


if __name__ == "__main__":
    unittest.main()
