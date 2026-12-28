"""Which feature a UI-agent run checks. The list is features.json; the workflow's focus choices must match it
(test_agent.py checks that). A commit message can name a feature with [focus:<id>] for push runs."""
from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

FILE = Path(__file__).with_name("features.json")
MARKER = re.compile(r"\[focus:([a-z0-9-]+)\]")


def load(path: Path = FILE) -> dict:
    return json.loads(Path(path).read_text(encoding="utf-8"))


def ids(data: dict) -> list:
    return [feature["id"] for feature in data["features"]]


def resolve(explicit: str, message: str, data: dict | None = None) -> str:
    """The focus of a run: the explicit choice (manual run), else a [focus:<id>] marker, else the default."""
    data = data or load()
    chosen = (explicit or "").strip()
    if not chosen:
        found = MARKER.search(message or "")
        chosen = found.group(1) if found else data["default"]
    if chosen not in ids(data):
        raise ValueError(f"unknown focus '{chosen}' (choose one of: {', '.join(ids(data))})")
    return chosen


def goal(focus_id: str, data: dict | None = None) -> str:
    data = data or load()
    for feature in data["features"]:
        if feature["id"] == focus_id:
            return feature["goal"]
    raise ValueError(f"unknown focus '{focus_id}'")


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="cmd", required=True)
    res = sub.add_parser("resolve", help="print the focus id of a run")
    res.add_argument("--explicit", default="")
    res.add_argument("--message", default="")
    gl = sub.add_parser("goal", help="print the goal text of a focus id")
    gl.add_argument("focus")
    args = parser.parse_args(argv)
    try:
        print(resolve(args.explicit, args.message) if args.cmd == "resolve" else goal(args.focus))
    except ValueError as exc:
        print(str(exc), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
