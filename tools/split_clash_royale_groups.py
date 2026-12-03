#!/usr/bin/env python3
"""Create deterministic, group-disjoint train/validation/test manifests.

Groups (normally source recording + episode) are assigned as indivisible units.
The input manifest is expected to contain paths accepted by audit_clash_royale_dataset.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import math
from collections import defaultdict
from pathlib import Path

from audit_clash_royale_dataset import match_group, read_manifest

SPLITS = ("train", "val", "test")


def split_groups(entries: set[str], ratios: tuple[float, float, float],
                 depth: int = 2, seed: str = "royaleai-v1") -> dict[str, list[str]]:
    if len(ratios) != 3 or any(not math.isfinite(r) or r <= 0 for r in ratios):
        raise ValueError("three finite, positive split ratios are required")
    total = sum(ratios)
    if not math.isfinite(total):
        raise ValueError("sum of split ratios must be finite")
    normalized = tuple(r / total for r in ratios)
    groups: dict[str, list[str]] = defaultdict(list)
    for entry in entries:
        groups[match_group(Path(entry), depth)].append(entry)
    if len(groups) < 3:
        raise ValueError("at least three independent groups are required for train/val/test")

    targets = [len(entries) * ratio for ratio in normalized]
    assigned: list[list[str]] = [[], [], []]
    counts = [0, 0, 0]
    # Largest groups first; stable hash breaks equal-size ties reproducibly.
    ordered = sorted(
        groups.items(),
        key=lambda item: (-len(item[1]),
                          hashlib.sha256(f"{seed}:{item[0]}".encode()).hexdigest()),
    )
    for _, paths in ordered:
        # Fill the split furthest below its target, measured as a fraction of target.
        candidates = sorted(
            range(3),
            key=lambda i: ((targets[i] - counts[i]) / targets[i], -i),
            reverse=True,
        )
        chosen = candidates[0]
        assigned[chosen].extend(sorted(paths))
        counts[chosen] += len(paths)

    result = {name: sorted(assigned[i]) for i, name in enumerate(SPLITS)}
    group_sets = {
        name: {match_group(Path(path), depth) for path in paths}
        for name, paths in result.items()
    }
    if any(group_sets[a] & group_sets[b] for i, a in enumerate(SPLITS)
           for b in SPLITS[i + 1:]):
        raise RuntimeError("internal error: group leakage across generated splits")
    return result


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("part2", type=Path, help="Dataset images/part2 directory")
    parser.add_argument("manifest", type=Path, help="Existing image manifest to repartition")
    parser.add_argument("--output-dir", type=Path, required=True)
    parser.add_argument("--group-depth", type=int, default=2)
    parser.add_argument("--ratios", type=float, nargs=3, default=(0.8, 0.1, 0.1),
                        metavar=("TRAIN", "VAL", "TEST"))
    parser.add_argument("--seed", default="royaleai-v1")
    args = parser.parse_args()
    if args.group_depth < 1:
        parser.error("--group-depth must be at least 1")
    if any(not math.isfinite(r) or r <= 0 for r in args.ratios):
        parser.error("all split ratios must be finite and positive")

    root = args.part2.expanduser().resolve()
    manifest = args.manifest.expanduser().resolve()
    entries, errors = read_manifest(manifest, root)
    if errors:
        parser.error("manifest contains invalid or missing paths: " + "; ".join(errors[:5]))
    try:
        splits = split_groups(entries, tuple(args.ratios), args.group_depth, args.seed)
    except ValueError as exc:
        parser.error(str(exc))

    output = args.output_dir.expanduser().resolve()
    output.mkdir(parents=True, exist_ok=True)
    for name, paths in splits.items():
        (output / f"{name}.txt").write_text("".join(path + "\n" for path in paths),
                                             encoding="utf-8")
    summary = {
        name: {
            "images": len(paths),
            "groups": len({match_group(Path(path), args.group_depth) for path in paths}),
        }
        for name, paths in splits.items()
    }
    print(json.dumps({
        "seed": args.seed, "group_depth": args.group_depth,
        "ratios_requested": args.ratios, "splits": summary,
        "output_dir": str(output),
        "warning": "Group-disjoint does not guarantee uploader/device independence; verify group semantics.",
    }, indent=2))


if __name__ == "__main__":
    main()
