#!/usr/bin/env python3
"""Apply the config guard to a pinned OpenCode v2 checkout (v2.4.5).

Usage: apply-permission-guard.py <v2-root>

Copies permission-guard.ts next to the v2 permission service and wires it in with
exact-text edits to packages/core/src/permission.ts. Every anchor must occur
exactly once; otherwise the script exits 1 and the bundle build stops (fail loud:
a silent miss would leave config writes unguarded).

v2.4.5 needs two edits, not three: upstream already has `saveDenied`, which turns
off both the saved-approval lookup and the saving of "always" for a request. The
guard adds to that switch. (v2.2.5 needed a separate edit for each.)

See permission-guard.ts for what is guarded and the limits.
"""
import os
import shutil
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
CORE_DIR = os.path.join("packages", "core", "src")
PERMISSION_FILE = os.path.join(CORE_DIR, "permission.ts")
GUARD_FILE = os.path.join(CORE_DIR, "permission-guard.ts")

IMPORT_ANCHOR = 'import { PermissionSaved } from "./permission/saved.js"\n'
IMPORT_LINE = IMPORT_ANCHOR + 'import { isProtectedRequest } from "./permission-guard.js"\n'

# Protected requests count as "save denied": the live evaluation ignores saved
# approvals and an "always" on the request approves that request only.
SAVE_DENIED_ANCHOR = "const saveDenied = ManagedPolicy.saveDenied(statements, input, options)"
SAVE_DENIED_LINE = (
    "const saveDenied = isProtectedRequest(input) || ManagedPolicy.saveDenied(statements, input, options)"
)

EDITS = [
    ("import anchor", IMPORT_ANCHOR, IMPORT_LINE),
    ("save-denied anchor", SAVE_DENIED_ANCHOR, SAVE_DENIED_LINE),
]


def fail(msg: str) -> None:
    print(f"FATAL v2 permission guard patch: {msg}", file=sys.stderr)
    sys.exit(1)


def main() -> None:
    if len(sys.argv) != 2:
        fail("usage: apply-permission-guard.py <v2-root>")
    root = sys.argv[1]
    target = os.path.join(root, PERMISSION_FILE)
    if not os.path.isfile(target):
        fail(f"missing {target}")
    with open(target, encoding="utf-8") as fh:
        text = fh.read()

    if "isProtectedRequest" in text:
        fail("permission.ts already has the config guard; apply it to a fresh checkout")
    for label, anchor, _ in EDITS:
        count = text.count(anchor)
        if count != 1:
            fail(f"{label} found {count} times in permission.ts (need exactly 1); upstream moved")

    for _, anchor, line in EDITS:
        text = text.replace(anchor, line, 1)
    with open(target, "w", encoding="utf-8") as fh:
        fh.write(text)

    shutil.copyfile(os.path.join(HERE, "permission-guard.ts"), os.path.join(root, GUARD_FILE))
    print("v2 permission guard patch applied to", target)


if __name__ == "__main__":
    main()
