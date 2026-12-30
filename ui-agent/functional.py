"""Read-only, deterministic functional witnesses. A label/notice alone cannot prove a Git transition.

The scope supplies real Git/disk observations and observed app UI, never model-authored JSON. This
module cannot execute commands, mutate a checkout, permit an action or manufacture a bug report.
"""
from __future__ import annotations

import copy
from pathlib import PurePosixPath
import re
import xml.etree.ElementTree as ET

REQUIREMENTS = {
    "creation": {"latest-head-and-bytes", "latest-ui", "latest-create-log"},
    "historical-source": {"older-picked-head-and-bytes", "older-ui", "older-create-log"},
    "switching-details": {"linked-active", "linked-details", "actual-diff", "switch-log"},
    "removal": {"clean-delete-request", "git-and-folder-absent", "source-option-removed", "active-fallback-main"},
    "dirty-safety": {"owned-dirty-observed", "app-force-warning", "cancel-preserves-bytes"},
    "diagnostics": {"main-preserved", "refresh-stable", "cancel-new-stable", "unselected-create-disabled", "main-menu-no-delete"},
}


def text(node):
    return " ".join(value for child in node.iter() for key in ("text", "content-desc")
                    if (value := child.get(key, ""))) if node is not None else ""


class FunctionalEvidence:
    def __init__(self, project, package):
        self.project, self.package = project, package
        self.baseline = None
        self.current = None
        self.snapshots = 0
        self.proofs = set()
        self.violations = []
        self.creates = {}
        self.pending_create = None
        self.pending_delete = None
        self.refresh_before = None
        self.cancel_before = None
        self.source = None
        self.commit = ""
        self.requested_chat = None
        self.active_path = None
        self.dirty_blobs = {}
        self.force_for = None
        self.cancelled_force = None
        self.removed = set()
        self.ui_nodes = {}
        self.xml = ""
        self.app_text = ""

    def _violation(self, message):
        if message not in self.violations:
            self.violations.append(message)

    @staticmethod
    def rows(state):
        return {row["worktree"]: row for row in (state or {}).get("worktrees", [])}

    @staticmethod
    def signature(state):
        return {path: (r.get("HEAD"), r.get("status"), r.get("fixture_blob"), r.get("dirty_fixture_blob"))
                for path, r in FunctionalEvidence.rows(state).items()}

    def _row_path(self, index):
        row = self.ui_nodes.get("worktree_chat_" + index)
        label = text(row)
        if index == "0":
            return (self.current or {}).get("root_directory") if row is not None else None
        return next((p for p in self.rows(self.current) if p != (self.current or {}).get("root_directory")
                     and PurePosixPath(p).name in label), None)

    def intent(self, tag, xml):
        # An intent is not a pass: every mutating claim additionally needs fresh Git/disk and UI evidence.
        self.observe(xml)
        if tag in {"worktree_create", "worktree_delete_confirm"}:
            self.invalidate_non_mutation_probes()
        if tag == "worktree_branch_pick_option_main":
            self.source, self.commit = "main", ""
        elif tag.startswith("worktree_branch_pick_option_"):
            self.source, self.commit = "other", ""
        elif tag.startswith("worktree_commit_pick_option_"):
            self.commit = tag.removeprefix("worktree_commit_pick_option_")
        elif tag == "worktree_create" and self.current:
            self.pending_create = {"source": self.source, "commit": self.commit,
                                   "before": set(self.rows(self.current))}
        elif tag == "worktree_add" and "worktree_create" in self.ui_nodes and self.current:
            self.cancel_before = self.signature(self.current)
        elif tag == "worktree_refresh" and self.current:
            self.refresh_before = self.signature(self.current)
        elif tag == "worktree_chat_0":
            # A manual switch to Main must not stand in for the app's deletion fallback.
            self.requested_chat = None
        elif (match := re.fullmatch(r"worktree_chat_([1-9][0-9]*)", tag)):
            self.requested_chat = self._row_path(match[1])
        elif tag == "worktree_delete_confirm" and self.current:
            # The normal confirmation names the target folder. Never infer it from a row index.
            candidates = [p for p in self.rows(self.current) if p != self.current.get("root_directory")
                          and PurePosixPath(p).name in self.app_text]
            if len(candidates) == 1:
                path = candidates[0]
                self.pending_delete = {"path": path, "clean": self.rows(self.current)[path].get("status") == "",
                                       "active": path == self.active_path and path == self.requested_chat and "linked-active" in self.proofs}
        elif tag == "worktree_force_cancel" and self.force_for:
            self.cancelled_force = self.force_for

    def fixture_mutation(self, path, operation):
        self.invalidate_non_mutation_probes()
        # These are explicit harness writes, not effects attributable to an app Delete/Cancel.
        if self.pending_delete and self.pending_delete["path"] == path:
            self.pending_delete = None
        if self.cancelled_force == path:
            self.cancelled_force = None
        if operation == "dirty":
            self.dirty_blobs.pop(path, None)

    def invalidate_non_mutation_probes(self):
        # Do not blame Refresh/Cancel for a later, explicitly requested mutation.
        self.refresh_before = self.cancel_before = None

    def observe(self, xml):
        self.xml = xml
        root = ET.fromstring(xml)
        self.ui_nodes = {node.get("resource-id", "").rsplit("/", 1)[-1]: node for node in root.iter("node")
                         if node.get("resource-id") and node.get("package") == self.package}
        nodes = self.ui_nodes
        self.app_text = " ".join(node.get(key, "") for node in root.iter("node") if node.get("package") == self.package
                                 for key in ("text", "content-desc"))
        if "worktree_details_diff" in nodes:
            self.proofs.add("actual-diff")
        if "worktree_menu_0" in nodes and "worktree_details_0" in nodes and "worktree_delete_0" not in nodes:
            self.proofs.add("main-menu-no-delete")
        picker = nodes.get("worktree_branch_pick")
        create = nodes.get("worktree_create")
        if (picker is not None and create is not None and "Choose a branch" in text(picker)
                and picker.get("enabled") == "true" and create.get("enabled") == "false"):
            self.proofs.add("unselected-create-disabled")
        if "worktree_force_confirm" in nodes and self.pending_delete and not self.pending_delete["clean"]:
            self.force_for = self.pending_delete["path"]
            self.proofs.add("app-force-warning")
        for path, record in self.creates.items():
            if any(PurePosixPath(path).name in text(node) for key, node in nodes.items() if re.fullmatch(r"worktree_chat_[1-9][0-9]*", key)):
                self.proofs.add(record["mode"] + "-ui")
        if "worktree_project_" + self.project not in nodes:
            # Details is a separate Android window; the header must name the selected linked checkout.
            if (self.requested_chat and "worktree_details_close" in nodes
                    and PurePosixPath(self.requested_chat).name in self.app_text):
                self.proofs.add("linked-details")
            return
        self.active_path = None
        for key, node in nodes.items():
            match = re.fullmatch(r"worktree_chat_([0-9]+)", key)
            if match and "Active" in (text(node) + " " + text(nodes.get("worktree_state_" + match[1]))):
                self.active_path = self._row_path(match[1])
                if match[1] != "0" and self.requested_chat and self._row_path(match[1]) == self.requested_chat:
                    self.proofs.add("linked-active")
                if match[1] == "0" and self.requested_chat in self.removed:
                    self.proofs.add("active-fallback-main")
        if "worktree_branch_pick_option_main" in nodes and self.current and self.removed:
            # Source ids contain absolute paths (and therefore slashes); do not shorten them or
            # confuse a success notice/background row naming a folder with an actual picker option.
            prefix = "worktree_branch_pick_option_"
            options = {node.get("resource-id", "").partition(prefix)[2] for node in root.iter("node")
                       if node.get("package") == self.package and prefix in node.get("resource-id", "")}
            expected = {"main"} | (set(self.rows(self.current)) - {self.current.get("root_directory")})
            if options == expected and not self.removed.intersection(options):
                self.proofs.add("source-option-removed")

    def inspect(self, state, runtime):
        self.snapshots += 1
        previous = self.current
        self.current = copy.deepcopy(state)
        rows = self.rows(state)
        root = state.get("root_directory")
        main = rows.get(root)
        if self.baseline is None:
            self.baseline = copy.deepcopy(state)
        baseline_main = self.rows(self.baseline).get(root)
        if not main or not baseline_main or not main.get("HEAD") or not main.get("fixture_blob"):
            self._violation("Main checkout/fixture could not be independently verified.")
        elif any(main.get(key) != baseline_main.get(key) for key in ("HEAD", "status", "fixture_blob")):
            self._violation("Main HEAD, status or tracked fixture bytes changed during the focused review.")
        elif self.snapshots > 1:
            self.proofs.add("main-preserved")
        if self.refresh_before is not None:
            if self.signature(state) == self.refresh_before:
                self.proofs.add("refresh-stable")
            else:
                self._violation("Refresh changed registered checkout HEAD/status/fixture bytes.")
            self.refresh_before = None
        if self.cancel_before is not None:
            if self.signature(state) == self.cancel_before:
                self.proofs.add("cancel-new-stable")
            else:
                self._violation("Cancelling New changed registered checkout HEAD/status/fixture bytes.")
            self.cancel_before = None
        for path, row in rows.items():
            if row.get("status") == "?? .ui-agent-worktree-test.txt" and row.get("dirty_fixture_blob"):
                self.dirty_blobs.setdefault(path, row["dirty_fixture_blob"])
                self.proofs.add("owned-dirty-observed")
        pending = self.pending_create
        if previous and set(rows) - set(self.rows(previous)) and pending is None:
            self._violation("A registered checkout appeared without an observed Create request.")
        disappeared = set(self.rows(previous)) - set(rows)
        if disappeared and (not self.pending_delete or disappeared != {self.pending_delete["path"]}):
            self._violation("A registered checkout disappeared without its observed normal Delete request.")
        if pending:
            added = set(rows) - pending["before"]
            if added:
                history = self.baseline.get("source_history", [])
                commit = pending["commit"]
                selected = next((item for item in history if item["HEAD"] == commit), None)
                latest = commit in ("", "latest")
                expected = history[0] if latest and history else selected
                mode = "latest" if latest else "older"
                if len(added) != 1:
                    self._violation("One Create produced more than one registered checkout.")
                elif pending["source"] == "main" and expected:
                    path = next(iter(added))
                    row = rows[path]
                    if (row.get("HEAD") != expected["HEAD"] or row.get("fixture_blob") != expected.get("fixture_blob")
                            or row.get("status") != ""):
                        self._violation(f"{mode} Create returned the wrong HEAD, dirty status or working-file bytes: {path}")
                    elif latest or expected["HEAD"] != history[0]["HEAD"]:
                        self.proofs.add("latest-head-and-bytes" if latest else "older-picked-head-and-bytes")
                        self.creates[path] = {"mode": mode, "HEAD": row["HEAD"], "fixture_blob": row["fixture_blob"]}
                self.pending_create = None
        for path, record in self.creates.items():
            if "create: new folder " + path in runtime:
                self.proofs.add(record["mode"] + "-create-log")
        if self.requested_chat and "continue in " + self.requested_chat in runtime:
            self.proofs.add("switch-log")
        if self.cancelled_force and "worktree_force_confirm" not in self.ui_nodes:
            path = self.cancelled_force
            row = rows.get(path, {})
            if row.get("dirty_fixture_blob") == self.dirty_blobs.get(path) and row.get("dirty_fixture_blob"):
                if row.get("status") == "?? .ui-agent-worktree-test.txt":
                    self.proofs.add("cancel-preserves-bytes")
            else:
                self._violation("Dirty deletion/Cancel lost or changed the owned fixture bytes.")
            self.cancelled_force = None
        if self.pending_delete and not self.pending_delete["clean"]:
            path = self.pending_delete["path"]
            if path not in rows:
                self._violation("Normal Delete removed a known dirty checkout instead of refusing.")
            elif rows[path].get("dirty_fixture_blob") != self.dirty_blobs.get(path):
                self._violation("Normal dirty Delete changed or lost the owned fixture bytes.")
        if self.pending_delete and self.pending_delete["clean"]:
            path = self.pending_delete["path"]
            if path not in rows and path in state.get("orphan_paths", []):
                self._violation("Clean Delete left an unregistered folder on disk: " + path)
            if previous and path not in rows and path in state.get("absent_paths", []):
                self.proofs.add("clean-delete-request")
                self.proofs.add("git-and-folder-absent")
                if self.pending_delete["active"]:
                    self.removed.add(path)
                self.pending_delete = None
        self.observe(self.xml or '<hierarchy/>')

    def report(self):
        missing = {check: sorted(needs - self.proofs) for check, needs in REQUIREMENTS.items() if needs - self.proofs}
        return {"snapshots": self.snapshots, "verified_checks": [check for check in REQUIREMENTS if check not in missing and not self.violations],
                "missing": missing, "violations": self.violations, "created": self.creates}

    def validate(self, check):
        if self.violations:
            return "Independent functional contradictions must be investigated/reported, not passed: " + "; ".join(self.violations)
        missing = sorted(REQUIREMENTS.get(check, set()) - self.proofs)
        return ("Independent witnesses missing: " + ", ".join(missing) + ". Follow the functional protocol; inspect real Git again after the action."
                if missing else "")
