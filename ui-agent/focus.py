"""Production-backed, single-feature UI test plans. No device or network required."""
from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

FILE = Path(__file__).with_name("features.json")
SOURCE_ROOT = Path(__file__).resolve().parents[1] / "app/src/main/java/ai/opencode/android"
MARKER = re.compile(r"\[focus:([^\]\s]+)\]")
IDENTIFIER = re.compile(r"[a-z0-9]+(?:-[a-z0-9]+)*\Z")


def load(path: Path = FILE) -> dict:
    data = json.loads(Path(path).read_text(encoding="utf-8"))
    validate(data)
    return data


def validate(data: dict) -> None:
    features = data.get("features", [])
    names = [f.get("id", "") for f in features]
    if not names or len(names) != len(set(names)) or any(not IDENTIFIER.fullmatch(n) for n in names):
        raise ValueError("feature ids must be nonempty, unique, lowercase identifiers")
    if data.get("default") not in names:
        raise ValueError("default focus must exist")
    for feature in features:
        for field in ("title", "goal", "entry"):
            if not isinstance(feature.get(field), str) or not feature[field].strip():
                raise ValueError(f"{feature['id']} needs {field}")
        if not feature.get("sources") or not feature.get("checks"):
            raise ValueError(f"{feature['id']} needs production sources and a checklist")
        checks = [c.get("id", "") for c in feature["checks"]]
        if len(checks) != len(set(checks)) or any(not IDENTIFIER.fullmatch(c) for c in checks):
            raise ValueError(f"{feature['id']} check ids must be unique lowercase identifiers")
        for check in feature["checks"]:
            if not check.get("title", "").strip():
                raise ValueError(f"{feature['id']}/{check['id']} needs a title")
            if not isinstance(check.get("requires", []), list):
                raise ValueError("check requires must be a list")
        for source in feature["sources"]:
            path = (SOURCE_ROOT / source).resolve()
            if not path.is_relative_to(SOURCE_ROOT) or not path.is_file():
                raise ValueError(f"{feature['id']} references a missing production source: {source}")


def ids(data: dict) -> list:
    return [feature["id"] for feature in data["features"]]


def resolve(explicit: str, message: str, data: dict | None = None) -> str:
    """Manual choice > push commit marker > default. Reject malformed markers too."""
    data = data or load()
    chosen = (explicit or "").strip()
    if not chosen:
        markers = MARKER.findall(message or "")
        if len(set(markers)) > 1:
            raise ValueError("use only one [focus:<id>] per push")
        if "[focus:" in (message or "") and not markers:
            raise ValueError("malformed focus marker; use [focus:<id>]")
        chosen = markers[0] if markers else data["default"]
    if chosen not in ids(data):
        raise ValueError(f"unknown focus '{chosen}' (choose one of: {', '.join(ids(data))})")
    return chosen


def get(focus_id: str, data: dict | None = None) -> dict:
    data = data or load()
    for feature in data["features"]:
        if feature["id"] == focus_id:
            return feature
    raise ValueError(f"unknown focus '{focus_id}'")


def goal(focus_id: str, data: dict | None = None) -> str:
    data = data or load()
    feature = get(focus_id, data)
    lines = [f"Focus: {feature['title']}", feature["goal"], f"Entry: {feature['entry']}", "", "Current app map:"]
    lines.extend(f"- {line}" for line in data.get("app_context", []))
    lines += ["", "Required checks (use record_check for each id; blocked needs a concrete reason):"]
    for check in feature["checks"]:
        needs = "; requires: " + ", ".join(check["requires"]) if check.get("requires") else ""
        lines.append(f"- {check['id']}: {check['title']}{needs}")
    return "\n".join(lines)


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="cmd", required=True)
    res = sub.add_parser("resolve", help="print the focus id of a run")
    res.add_argument("--explicit", default="")
    res.add_argument("--message", default="")
    gl = sub.add_parser("goal", help="print navigation, context and checklist")
    gl.add_argument("focus")
    sub.add_parser("validate", help="validate the catalog and its production source paths")
    args = parser.parse_args(argv)
    try:
        if args.cmd == "validate":
            print(f"{len(ids(load()))} production-backed feature plans validated")
        else:
            print(resolve(args.explicit, args.message) if args.cmd == "resolve" else goal(args.focus))
    except (ValueError, OSError) as exc:
        print(str(exc), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
