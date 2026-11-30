import unittest
from pathlib import Path

from split_clash_royale_groups import split_groups
from audit_clash_royale_dataset import match_group


class GroupSplitTests(unittest.TestCase):
    def setUp(self):
        self.entries = {
            f"source_{group}/episode_{group}/frame_{frame:03}.jpg"
            for group, size in (("a", 8), ("b", 5), ("c", 4), ("d", 3),
                                ("e", 2), ("f", 2), ("g", 1), ("h", 1))
            for frame in range(size)
        }

    def test_splits_are_group_disjoint_and_preserve_every_entry(self):
        splits = split_groups(self.entries, (0.8, 0.1, 0.1), depth=2)
        self.assertEqual(set().union(*map(set, splits.values())), self.entries)
        self.assertEqual(sum(map(len, splits.values())), len(self.entries))
        group_sets = {
            name: {match_group(Path(path), 2) for path in paths}
            for name, paths in splits.items()
        }
        self.assertFalse(group_sets["train"] & group_sets["val"])
        self.assertFalse(group_sets["train"] & group_sets["test"])
        self.assertFalse(group_sets["val"] & group_sets["test"])
        self.assertTrue(all(splits[name] for name in ("train", "val", "test")))

    def test_split_is_reproducible_and_seed_sensitive(self):
        first = split_groups(self.entries, (0.8, 0.1, 0.1), seed="fixed")
        again = split_groups(self.entries, (0.8, 0.1, 0.1), seed="fixed")
        changed = split_groups(self.entries, (0.8, 0.1, 0.1), seed="other")
        self.assertEqual(first, again)
        self.assertNotEqual(first, changed)

    def test_requires_three_independent_groups(self):
        with self.assertRaises(ValueError):
            split_groups({"one/episode/a.jpg", "two/episode/b.jpg"},
                         (0.8, 0.1, 0.1), depth=2)

    def test_rejects_non_positive_ratios(self):
        with self.assertRaises(ValueError):
            split_groups(self.entries, (0.8, 0.2, 0), depth=2)


if __name__ == "__main__":
    unittest.main()
