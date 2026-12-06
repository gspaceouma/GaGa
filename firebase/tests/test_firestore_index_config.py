"""Preserve working collection indexes when enabling message group queries."""
import json
from pathlib import Path
import unittest

CONFIG = Path(__file__).resolve().parents[2] / "firestore.indexes.json"


class FirestoreIndexConfigTests(unittest.TestCase):
    def test_composite_indexes_have_multiple_non_name_fields(self):
        for index in json.loads(CONFIG.read_text())["indexes"]:
            fields = [field for field in index["fields"] if field["fieldPath"] != "__name__"]
            self.assertGreater(len(fields), 1, "Use a single-field override for timestamp-only group queries")

    def test_message_group_timestamp_keeps_existing_collection_modes(self):
        config = json.loads(CONFIG.read_text())
        field = next(f for f in config["fieldOverrides"] if f["collectionGroup"] == "messages" and f["fieldPath"] == "createdAt")
        modes = {(i["queryScope"], i.get("order") or i.get("arrayConfig")) for i in field["indexes"]}
        self.assertTrue({("COLLECTION", "ASCENDING"), ("COLLECTION", "DESCENDING"), ("COLLECTION", "CONTAINS"), ("COLLECTION_GROUP", "DESCENDING")} <= modes)


if __name__ == "__main__":
    unittest.main()
