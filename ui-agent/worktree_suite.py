#!/usr/bin/env python3
"""Two real-project Worktrees reviews, each starting after separate known-ID, deterministic preparation.

Only a freshly installed CI emulator is supported. Git probes are fixed read-only commands; the only
fixture writes are known test files in the two run-owned projects. No arbitrary shell tool is exposed.
"""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path, PurePosixPath
import re
import shlex
import shutil
import subprocess
import time
import xml.etree.ElementTree as ET

import agent
import ci
import focus
from preparation import PreparationDriver
from functional import FunctionalEvidence
from functional_driver import FunctionalDriver
import critical_judge
import provider_preflight

LOCAL_CONTROL = re.compile(r"worktree_(?:create|delete_[1-9][0-9]*|delete_confirm)\Z")
FIXTURE = ".ui-agent-worktree-test.txt"
TOOLS = [
    {"name": "inspect_worktrees", "description": "Read the actual bundled Git worktree list, HEADs, status and recent app logs. No writes."},
    {"name": "seed_local_history", "description": "Preparation only: add two known LOCAL fixture commits in the disposable manual project, or in the verified clone when the functions suite explicitly enables it. Never pushes or changes GitHub."},
    {"name": "worktree_fixture", "description": "Functional review only: add/remove the known untracked fixture in a run-owned linked worktree to test dirty-removal safety.",
     "parameters": {"type": "OBJECT", "properties": {"directory": {"type": "STRING"},
                     "operation": {"type": "STRING", "enum": ["dirty", "clean"]}}, "required": ["directory", "operation"]}},
]


def quote(value):
    return shlex.quote(str(value))


def tags(xml):
    return {node.get("resource-id", "").rsplit("/", 1)[-1]: node for node in ET.fromstring(xml).iter("node")
            if node.get("resource-id")}


class Scope:
    def __init__(self, device, kind, repo, phase, fixture_history=False):
        if kind not in {"local", "github"} or phase not in {"prepare", "ux", "functions"}:
            raise ValueError("invalid Worktrees test scope")
        self.device, self.kind, self.repo, self.phase = device, kind, ci.validate_repo(repo), phase
        self.project = "ui-agent-" + kind
        self.root = None
        self.external_shell = False
        self.external_git = ""
        self.probe_diagnostics = []
        self.current_xml = ""
        self.problem = ""
        self.last_state = {}
        self.dirty = set()
        self.seeded = False
        self.menu_row = ""
        self.diff_seen = False
        self.fixture_history = fixture_history
        self.functional = FunctionalEvidence(self.project, getattr(device, "package", agent.DEBUG_PACKAGE)) if phase == "functions" else None
        self.known_paths = set()
        self.tools = TOOLS
        self.policy = (
            f"AUTHORIZED DISPOSABLE WORKTREES TEST: project {self.project}; phase {phase}. "
            f"The ONLY permitted GitHub repository is {repo}. The exact repository option id is "
            f"github_repo_{repo.replace('/', '__')}; never choose a different or untagged repository option. "
            "Do not send a chat prompt: it is unnecessary and can publish a project branch. "
            "You may CREATE LOCAL worktrees in this named test project. Scoped permitted controls are marked SCOPED; "
            "REFUSED controls remain forbidden. In the functions phase only, you may confirm removal of a CLEAN run-owned linked "
            "worktree. NEVER confirm force removal, remove the main checkout, change a remote, or submit a PR. "
            "Use the visible worktree_actions_N menu for Details (any row) or Delete (linked N > 0 only). "
            "Long-press on worktree_chat_N (N > 0) is an alternative; a row tap opens Chat. "
            "The main row's Details offers full history; a new linked branch may legitimately have zero commits of its own. "
            "To pass Details/diff coverage you MUST open an actual commit patch, not just read a zero count or No commits. "
            "Inspect destructive confirmations then Cancel during UX review. inspect_worktrees reads real Git and app logs; "
            "use it to substantiate backend claims. seed_local_history adds known local fixture history only during preparation; "
            + ("this functions suite also authorizes it in the verified GitHub clone. " if fixture_history else "GitHub fixture commits are NOT authorized in this run. ")
            + "worktree_fixture "
            "creates/cleans one known untracked file for dirty-removal safety; it never edits repository files. "
            "There is NO action or model-turn count limit; finish when coverage is complete, subject to the wall-clock timeout."
        )
        if self.functional is not None:
            self.policy += "\n\n" + self.functional_protocol()

    def functional_protocol(self):
        return """CRITICAL FUNCTIONAL PROTOCOL (no bug quota and no presumption of success):
Start with inspect_worktrees for a baseline; repeat it immediately after each operation. Passes require
independent Git/disk/UI witnesses, not a toast, label, screenshot or the model's own assertion.
1. Close/reopen Worktrees once to reset New. Open New with no selected branch: observe Create disabled.
   Hide New without creating; inspect unchanged Git. Refresh; inspect unchanged HEAD/status/folder set.
   Open MAIN row's Actions and verify the actual app menu has Details but NO Delete. Never attempt main deletion.
2. In New explicitly select the MAIN source (worktree_branch_pick_option_main). Create Latest; inspect
   exactly one new checkout, exact expected HEAD and tracked README-ui-agent.md bytes, plus the UI row/log.
   Repeat from MAIN with an explicitly selected OLDER commit, not Latest; inspect its distinct HEAD and bytes.
3. Tap a linked row to continue Chat, send NOTHING, reopen via Sandbox/Files Worktrees. Verify its Active
   indicator and inspect the 'continue in <folder>' log. Open that linked row's Details and verify its name.
   Zero own commits can be correct; also open the MAIN row's actual commit patch, not an empty/loading view.
4. On the ACTIVE run-owned linked checkout, worktree_fixture dirty creates one known untracked file.
   Inspect dirty status, request NORMAL Delete, observe the APP's force warning (a harness refusal is NOT
   app protection), Cancel, then inspect that exact bytes/status survive BEFORE cleaning the fixture.
5. Clean only that owned fixture, inspect clean state, NORMAL Delete the SAME ACTIVE linked folder.
   Inspect real Git registration AND disk absence; reopen/refresh if needed and verify Main is now Active.
   Reopen New > Source picker and inspect that the removed folder is absent while remaining sources agree.
6. Reconcile errors/loading/repeated refreshes, frontend state and runtime/Git facts. Expected dirty refusal
   is not a bug. Wrong HEAD/bytes, orphan folders, stale source/Active state, data loss and success-on-failure
   ARE defects. Record failed with evidence for a witnessed defect; blocked only for a concrete prerequisite
   or harness limitation, not to hide a contradiction. If witnesses are missing, investigate them rather
   than repeatedly submitting 'passed'. Never force-delete, send chat, change remotes, push or create a PR.
The inspect tool returns functional_evidence: missing witnesses and independent contradictions. A pass
is refused until its witnesses exist. A zero-bug report is acceptable ONLY for genuinely exercised paths;
state all untested boundaries and limitations. There is no action/turn cap; the wall-clock timeout remains.
"""

    def app_shell(self, script, timeout=45):
        return self.device.shell(f"run-as {quote(self.device.package)} /system/bin/sh -c {quote(script)}", timeout=timeout).strip()

    def workspace_shell(self, script, timeout=45):
        if self.external_shell:
            # On scoped-storage images run-as may not see the app's external FUSE
            # tree, although adb shell can. No root, permission grant, app reset,
            # arbitrary path or command is exposed to the testing model.
            return self.device.shell(f"/system/bin/sh -c {quote(script)}", timeout=timeout).strip()
        return self.app_shell(script, timeout=timeout)

    def _external_git_binary(self):
        installed = self.device.shell(f"pm path {quote(self.device.package)}").strip().splitlines()
        base = next((line.removeprefix("package:").removesuffix("/base.apk") for line in installed
                     if line.startswith("package:/data/app/") and line.endswith("/base.apk")), "")
        binary = self.app_shell("readlink -f files/bin/git")
        if not base or binary != base + "/lib/x86_64/libgit.so":
            raise ValueError("Cannot verify the installed app's bundled x86_64 Git executable: "
                             + agent.redact(f"APK base={base}; link target={binary}")[:600])
        return binary

    def locate(self):
        if self.root:
            return self.root
        package = self.device.package
        candidates = [f"/storage/emulated/0/Android/data/{package}/files/workspaces/{self.project}",
                      f"/data/user/0/{package}/files/workspaces/{self.project}",
                      f"/storage/emulated/0/Documents/OpenCode/{self.project}"]
        self.probe_diagnostics = []
        for path in candidates:
            probe = (f"if test -d {quote(path + '/.git')}; then echo yes; "
                     f"else ls -ld {quote(path)} {quote(path + '/.git')} 2>&1 || true; fi")
            app_access = self.app_shell(probe)
            self.probe_diagnostics.append({"path": path, "context": "run-as", "result": agent.redact(app_access)[:400]})
            if app_access == "yes":
                self._verify_root(path)
                self.root = path
                return path
            if path.startswith("/storage/emulated/0/"):
                found = self.device.shell(f"/system/bin/sh -c {quote(probe)}").strip()
                self.probe_diagnostics.append({"path": path, "context": "adb-shell", "result": agent.redact(found)[:400]})
                if found == "yes":
                    self.external_git = self._external_git_binary()
                    self.external_shell = True
                    try:
                        self._verify_root(path)
                    except Exception:
                        self.external_shell = False
                        self.external_git = ""
                        raise
                    self.root = path
                    detail = (f"{self.project}: external checkout verified through adb shell using the installed app's "
                              "bundled Git; app logs remain read through run-as. run-as access: " + agent.redact(app_access)[:400])
                    print("::notice title=worktrees-probe::" + agent.annotation_text(detail), flush=True)
                    return path
        detail = json.dumps(self.probe_diagnostics, ensure_ascii=False)
        print("::warning title=worktrees-probe::" + agent.annotation_text(detail[:2800]), flush=True)
        raise ValueError(f"Cannot access the exact {self.project} checkout in any standard workspace. " + detail[:1800])

    def _verify_root(self, path):
        # A root/.git symlink or a parent repository does not authorize writing
        # a fixture somewhere else, regardless of the selected access context.
        for target in (path, path + "/.git"):
            canonical = self.workspace_shell(f"readlink -f {quote(target)}")
            if canonical != target:
                raise ValueError("The disposable checkout resolves outside its exact authorized root: "
                                 + agent.redact(f"expected={target}; observed={canonical}")[:700])
        top = self.git(path, ["rev-parse", "--show-toplevel"])
        if top != path:
            raise ValueError("Git did not verify the exact disposable checkout root: "
                             + agent.redact(f"expected={path}; observed={top}")[:700])

    def git(self, directory, arguments):
        # directory comes only from locate() or registered-list validation, never arbitrary model input.
        binary = self.external_git if self.external_shell else "files/bin/git"
        command = " ".join(quote(a) for a in [binary, "-c", f"safe.directory={directory}",
                                             "-c", "core.hooksPath=/dev/null", "-c", "core.fsmonitor=false",
                                             "-c", "gc.auto=0", "-c", "maintenance.auto=false", "-C", directory, *arguments])
        if self.external_shell:
            # No access to the app's private HOME/secrets is needed for fixed local
            # Git probes or explicit fixture commits; never invoke a network helper.
            env = ("HOME=/data/local/tmp GIT_CONFIG_NOSYSTEM=1 GIT_CONFIG_GLOBAL=/dev/null "
                   "GIT_TERMINAL_PROMPT=0 GIT_OPTIONAL_LOCKS=0 PATH=/system/bin ")
        else:
            env = ("HOME=\"$PWD/files/home\" GIT_EXEC_PATH=\"$PWD/files/bin\" "
                   "GIT_OPTIONAL_LOCKS=0 PATH=\"$PWD/files/bin:/system/bin\" ")
        return self.workspace_shell(env + command)

    def entries(self):
        raw = self.git(self.locate(), ["worktree", "list", "--porcelain"])
        entries = []
        for block in raw.strip().split("\n\n"):
            item = {}
            for line in block.splitlines():
                key, _, value = line.partition(" ")
                item[key] = value
            if item.get("worktree"):
                entries.append(item)
        return entries

    def linked(self, path):
        root = PurePosixPath(self.locate())
        base = root.parent.parent / "worktrees" / self.project
        candidate = PurePosixPath(path)
        return (candidate.parent == base and re.fullmatch(r"wt-[a-z0-9-]+", candidate.name) is not None
                and any(e["worktree"] == path for e in self.entries()))

    def fixture_blob(self, folder, filename):
        path = folder + "/" + filename
        exists = self.workspace_shell(f"if test -f {quote(path)} && test ! -L {quote(path)}; then echo yes; fi")
        return self.git(folder, ["hash-object", "--", filename]) if exists == "yes" else None

    def disk_presence(self, folder):
        parent = str(PurePosixPath(folder).parent)
        # A permission failure is unknown, not evidence of deletion. In this protocol other linked
        # checkouts keep the exact project worktrees parent present and accessible.
        return self.workspace_shell(f"if test -d {quote(parent)} && test -r {quote(parent)} && test -x {quote(parent)}; then "
                                    f"if test ! -e {quote(folder)} && test ! -L {quote(folder)}; then echo absent; "
                                    "else echo present; fi; else echo unknown; fi")

    def snapshot(self):
        root = self.locate()
        origin = self.git(root, ["config", "--get", "remote.origin.url"]) if self.kind == "github" else "(local)"
        if self.kind == "github" and origin.removesuffix(".git").rstrip("/") != f"https://github.com/{self.repo}":
            raise ValueError("The selected repository has not been cloned, or origin does not match the authorized repo")
        entries = self.entries()
        rows = []
        for entry in entries:
            path = entry["worktree"]
            if path != root and not self.linked(path):
                raise ValueError("Git reported a worktree outside the disposable project's worktree folder")
            rows.append({**entry, "status": self.git(path, ["status", "--porcelain"]),
                         "recent_commits": self.git(path, ["log", "-3", "--format=%h %s"])})
            if self.functional is not None:
                rows[-1]["fixture_blob"] = self.fixture_blob(path, "README-ui-agent.md")
                rows[-1]["dirty_fixture_blob"] = self.fixture_blob(path, FIXTURE) if path in self.dirty else None
        log = self.app_shell("tail -n 80 files/log/runtime.log 2>/dev/null || true")
        log = "\n".join(line for line in log.splitlines() if re.search(r"worktree|\[git\]|\[github\]|health check", line, re.I))[-1800:]
        # The agent retains the end of bounded tool logs. Keep actual HEAD/status evidence last,
        # not before a long runtime tail that would push it out of the citable observation.
        state = {"project": self.project, "origin": origin, "worktrees": rows,
                 "probe_context": "adb-shell/installed-app-git" if self.external_shell else "app/run-as",
                 "root_files": self.git(root, ["ls-tree", "--name-only", "HEAD"]).splitlines()[:20]}
        if self.kind == "github":
            state["remote_tracking_refs"] = self.git(root, ["for-each-ref", "--count=20", "--format=%(refname) %(objectname)", "refs/remotes/origin/"])
        if self.functional is not None:
            state["root_directory"] = root
            state["source_history"] = [{"HEAD": sha, "fixture_blob": self.git(root, ["rev-parse", sha + ":README-ui-agent.md"])}
                                       for sha in self.git(root, ["log", "-2", "--format=%H"]).splitlines()
                                       if re.fullmatch(r"[0-9a-f]{40,64}", sha)]
            missing = {path: self.disk_presence(path) for path in sorted(self.known_paths - {row["worktree"] for row in rows})}
            state["absent_paths"] = [path for path, presence in missing.items() if presence == "absent"]
            state["orphan_paths"] = [path for path, presence in missing.items() if presence == "present"]
            state["unknown_paths"] = [path for path, presence in missing.items() if presence not in {"absent", "present"}]
            self.known_paths.update(row["worktree"] for row in rows if row["worktree"] != root)
            self.functional.observe(self.current_xml or "<hierarchy/>")
            self.functional.inspect(state, log)
            state["functional_evidence"] = self.functional.report()
        self.last_state = state
        return agent.redact(log + "\n" + json.dumps(state, ensure_ascii=False))

    def observe(self, xml):
        marker = tags(xml).get("worktree_details_diff")
        self.diff_seen |= marker is not None and marker.get("package") == self.device.package
        if self.functional is not None:
            self.functional.observe(xml)

    def validate_check(self, check_id, status):
        if status == "passed" and check_id in {"details-diff", "switching-details"} and not self.diff_seen:
            return ("Details/diff has not shown an actual commit patch. Open the main row's actions menu, "
                    "Details, a non-empty commit list and a commit; an empty/loading state is not coverage.")
        if status == "passed" and self.functional is not None:
            return self.functional.validate(check_id)
        return ""

    def guard(self, name, el, args, xml):
        menu = re.fullmatch(r"worktree_actions_([0-9]+)", el.short_id) if name == "tap" else None
        if menu:
            nodes = tags(xml)
            if ("worktree_project_" + self.project not in nodes
                    or "worktree_chat_" + menu[1] not in nodes):
                return "a visible row menu must belong to the exact authorized project's Worktrees sheet"
            self.menu_row = menu[1]
        if name == "long_press":
            row = re.fullmatch(r"worktree_chat_([1-9][0-9]*)", el.short_id)
            if not row or "worktree_project_" + self.project not in tags(xml):
                return "long press may only open a linked-row menu in the authorized project's Worktrees sheet"
            self.menu_row = row[1]
        if el.short_id.startswith("github_repo_") and el.short_id not in {"github_repo_dropdown", "github_repo_list"}:
            if self.kind != "github" or el.short_id != "github_repo_" + self.repo.replace("/", "__"):
                return "repository selection must match the exact authorized owner/name id"
        if el.short_id in {"composer_send", "chat_send", "composer_input"} or (name == "tap" and el.label.strip().lower() == "send"):
            return "chat prompts are outside this test and could publish a remote branch"
        if name == "type_text" and el.short_id == "project_name_input" and args.get("text") != self.project:
            return "use the exact disposable project name " + self.project
        if el.short_id == "project_create":
            field = tags(xml).get("project_name_input")
            if field is None or field.get("text") != self.project:
                return "project creation needs the exact disposable project name"
            toggle = tags(xml).get("github_toggle")
            github_on = toggle is not None and toggle.get("checked") == "true"
            if github_on != (self.kind == "github"):
                return "project creation must use the authorized local/GitHub mode"
        if self.functional is not None and name == "tap":
            self.functional.intent(el.short_id, xml)
        return ""

    def permit(self, el, xml):
        if not LOCAL_CONTROL.fullmatch(el.short_id):
            return False
        if el.short_id == "worktree_delete_confirm":
            if self.phase != "functions":
                return False
            # The confirmation itself hides the underlying sheet from accessibility. Its body must
            # name a registered run-owned linked folder; force confirmation is never allowlisted.
            for entry in self.entries():
                folder = entry["worktree"]
                if self.linked(folder) and PurePosixPath(folder).name in xml:
                    status = self.git(folder, ["status", "--porcelain"]).strip()
                    return not status or (folder in self.dirty and status == "?? " + FIXTURE)
            return False
        if "worktree_project_" + self.project in tags(xml):
            return True
        # A native popup hides the underlying sheet. It must be the exact row whose menu
        # was just opened by an observed, scoped long press. This only opens confirmation.
        return (el.short_id == "worktree_delete_" + self.menu_row and self.menu_row != ""
                and "worktree_menu_" + self.menu_row in tags(xml))

    def act(self, name, args, xml):
        if name not in {"inspect_worktrees", "seed_local_history", "worktree_fixture"}:
            return None
        try:
            if name == "seed_local_history":
                if self.phase != "prepare" or (self.kind == "github" and not self.fixture_history):
                    return {"result": "Refused: fixture history needs manual preparation or explicit functions-suite authorization for the verified clone"}
                root = self.locate()
                if self.kind == "github":
                    self.snapshot()  # Exact authorized origin and registered paths, before any fixture write.
                if not self.seeded:
                    filename = root + "/README-ui-agent.md"
                    self.workspace_shell(f"test ! -e {quote(filename)} && test ! -L {quote(filename)}")
                    for number in (1, 2):
                        self.workspace_shell(f"printf %s {quote('Worktrees fixture ' + str(number) + chr(10))} > {quote(filename)}")
                        self.git(root, ["add", "--", "README-ui-agent.md"])
                        self.git(root, ["-c", "user.name=UI agent fixture", "-c", "user.email=ui-agent@localhost",
                                        "commit", "-m", f"UI agent fixture {number}", "--only", "--", "README-ui-agent.md"])
                    self.seeded = True
            elif name == "worktree_fixture":
                folder, operation = args.get("directory"), args.get("operation")
                if self.phase != "functions" or not isinstance(folder, str) or not self.linked(folder):
                    return {"result": "Refused: fixture writes require a registered run-owned linked worktree in the functions phase"}
                if operation not in {"dirty", "clean"} or (operation == "clean" and folder not in self.dirty):
                    return {"result": "Refused: clean may remove only a fixture this run created"}
                canonical = self.workspace_shell(f"readlink -f {quote(folder)}")
                if canonical != folder:
                    return {"result": "Refused: linked fixture folder does not resolve to its exact authorized path"}
                if self.functional is not None:
                    self.functional.fixture_mutation(folder, operation)
                filename = folder + "/" + FIXTURE
                if operation == "dirty":
                    self.workspace_shell(f"test ! -e {quote(filename)} && test ! -L {quote(filename)} && "
                                   f"(set -C; printf %s ui-agent-owned-fixture > {quote(filename)})")
                    self.dirty.add(folder)
                elif operation == "clean" and folder in self.dirty:
                    self.workspace_shell(f"test \"$(cat {quote(filename)})\" = ui-agent-owned-fixture && rm -- {quote(filename)}")
                    self.dirty.remove(folder)
                else:
                    return {"result": "Refused: clean may remove only a fixture this run created"}
            report = self.snapshot()
            return {"result": "Read actual Git state and app logs.", "log": report}
        except (ValueError, RuntimeError, subprocess.SubprocessError) as exc:
            self.problem = agent.redact(str(exc))
            return {"result": "Refused: " + self.problem}

    def finish(self, xml):
        if self.functional is not None:
            if self.functional.violations:
                return ("Independent functional contradictions remain. Investigate and record an evidenced failed check "
                        "or a concrete harness blocker; do not finish with all checks passed: "
                        + "; ".join(self.functional.violations))
            return ""
        if self.phase != "prepare":
            return ""
        if "worktree_project_" + self.project not in tags(xml):
            return "preparation must leave the requested project's Worktrees sheet open"
        try:
            self.snapshot()
            if (self.kind == "local" or self.fixture_history) and not self.seeded:
                return "use seed_local_history so Details and historical source choices can actually be tested"
            if len(self.entries()) < 2:
                return "prepare one local linked worktree for populated-list and Details UX coverage"
        except (ValueError, RuntimeError, subprocess.SubprocessError) as exc:
            return agent.redact(str(exc))
        return ""


def review_feature(focus_id, kind):
    if kind not in {"local", "github"}:
        raise ValueError("unknown project variant")
    feature = focus.get(focus_id)
    checks = [dict(check) for check in feature["checks"]]
    if focus_id == "worktrees-ux":
        for check in checks:
            if check["id"] == "project-variant":
                check["title"] = ("This manual project stays local without GitHub Local/Remote tabs; do not wait for the separate GitHub case"
                                  if kind == "local" else "This actual GitHub checkout has coherent Local/Remote tabs and read-only remote branch/details views")
    return {**feature, "checks": checks}


def review_goal(feature):
    catalog = focus.load()
    catalog["features"] = [feature if item["id"] == feature["id"] else item for item in catalog["features"]]
    return focus.goal(feature["id"], catalog)


def preparation_goal(kind, repo, fixture_history=False):
    project = "ui-agent-" + kind
    return (
        "Current app map:\n" + "\n".join(focus.load()["app_context"]) + f"\nPREPARATION ONLY, not the UX verdict. Create project {project}, then leave its Worktrees sheet open. "
        "Complete any first-run steps using Default Workspace, keep Ask, skip app-provider setup. "
        "Use type_text with clear_first=true for project_name_input. "
        + ("Create a manual/local project with GitHub OFF. After creation use seed_local_history. " if kind == "local" else
           f"Connect the saved GitHub token in the masked field if needed. Enable GitHub and choose ONLY {repo} "
           f"using id github_repo_{repo.replace('/', '__')}. Create the project. Opening Worktrees performs its real read-only clone; "
           "do NOT send a chat prompt. Selecting a repo alone does not prove clone coverage. ")
        + "Navigate via project menu -> Files, or Chat -> Sandbox -> branch icon files_worktrees. "
        "Use inspect_worktrees to verify the real checkout. "
        + ("For this FUNCTIONS fixture only, call seed_local_history AFTER the clone is verified, then tap Worktrees Refresh. "
           "These two known local commits are needed because the GitHub repository may have only one commit; no push is allowed. "
           if kind == "github" and fixture_history else "")
        + "Create ONE local linked worktree from the main source using +, "
        "source branch picker, then Create. Close the New form if still open. Record ready as passed only with real UI/log evidence, "
        "then finish with Worktrees open. A separate executor/reviewer will start the focused phase from here."
    )


def phase_result(out, kind, phase, directory, result):
    """Small, secret-free phase diagnostics survive aggregation and artifact-host outages."""
    return {"project": kind, "phase": phase, "status": result.get("status", "incomplete"),
            "actions": result.get("actions", 0), "stop_reason": result.get("stop_reason", "not_recorded"),
            "partial": result.get("partial", False), "error": (result.get("error") or "")[:600],
            "progress": result.get("progress", {}), "last_action": result.get("last_action", {}),
            "last_request": result.get("last_request", {}), "elapsed_seconds": result.get("elapsed_seconds"),
            "model_turns": result.get("model_turns", 0), "model_usage": result.get("model_usage", {}),
            "functional_evidence": result.get("functional_evidence"),
            "pending_checks": [c["id"] for c in result.get("coverage", []) if c["status"] == "not_run"],
            "report": str(directory.relative_to(out) / "ui-agent-report.md")}


def aggregate(out, focus_id, runs, partial=False, copy_clips=True, judgment=None):
    coverage, findings, prerequisites = [], [], []
    actions = 0
    failed_setup = False
    for kind, phase, directory, result in runs:
        actions += result.get("actions", 0)
        if phase == "prepare":
            failed_setup |= result.get("status") != "passed"
            prerequisites.append({"project": kind, "status": result.get("status", "error"),
                                  "reason": result.get("error") or "; ".join(c.get("reason", "") for c in result.get("coverage", []))
                                            or result.get("summary") or "Preparation produced no usable result.",
                                  "report": str(directory.relative_to(out) / "ui-agent-report.md")})
            for finding in result.get("findings", []):
                finding = {**finding, "title": kind + " preparation: " + finding["title"], "phase": "prepare"}
                finding["files"] = {k: str(directory.relative_to(out) / v) for k, v in finding.get("files", {}).items()}
                findings.append(finding)
            continue
        for check in result.get("coverage", []):
            check = {**check, "id": kind + "-" + check["id"]}
            check["files"] = {k: str(directory.relative_to(out) / v) for k, v in check.get("files", {}).items()}
            if check["status"] == "not_run" and not result.get("partial"):
                check["reason"] = (check.get("reason", "Not exercised.") + " Reviewer stop: "
                                   + result.get("stop_reason", "not recorded") + ".")
            coverage.append(check)
        for finding in result.get("findings", []):
            finding = {**finding, "title": kind + ": " + finding["title"]}
            finding["files"] = {k: str(directory.relative_to(out) / v) for k, v in finding.get("files", {}).items()}
            findings.append(finding)
    reviewed = {kind for kind, phase, _, _ in runs if phase == "review"}
    for kind in ("local", "github"):
        if kind in reviewed:
            continue
        preparation = next((item for item in prerequisites if item["project"] == kind), None)
        blocked = preparation is not None and preparation["status"] != "passed" and not partial
        reason = ("Focused review did not run because preparation was " + preparation["status"] + ": " + preparation["reason"]
                  if blocked else "Focused review did not run; no frontend/backend coverage is claimed.")
        coverage.extend({**check, "id": kind + "-" + check["id"], "status": "blocked" if blocked else "not_run",
                         "reason": reason, "files": {}, "evidence": "", "evidence_step": None, "step": None}
                        for check in review_feature(focus_id, kind)["checks"])
    if partial or failed_setup or any(r.get("status") in {"incomplete", "error"} or r.get("partial") for _, _, _, r in runs):
        status = "incomplete"
    elif findings or any(c["status"] == "failed" for c in coverage):
        status = "findings"
    elif len([r for r in runs if r[1] == "review"]) != 2 or any(c["status"] != "passed" for c in coverage):
        status = "blocked"
    else:
        status = "passed"
    if focus_id == "worktrees-functions":
        judgment = judgment or {"status": "pending", "reason": "Deterministic core must complete before read-only adjudication."}
        if judgment["status"] in {"pending", "preparing", "in_progress"}:
            status, partial = "incomplete", True
        elif status == "passed" and judgment["status"] != "accepted_scope":
            status = "findings" if judgment["status"] == "rejected" else "blocked"
    phases = [phase_result(out, k, p, d, r) for k, p, d, r in runs]
    usage = {}
    for _, _, _, run in runs:
        for key, value in run.get("model_usage", {}).items():
            if type(value) in (int, float):
                usage[key] = round(usage.get(key, 0) + value, 2)
    try:
        prerequisite = ci.read_json(out / "provider-preflight.json") if focus_id == "worktrees-functions" else {}
        prerequisite = prerequisite if isinstance(prerequisite, dict) else {}
    except (OSError, ValueError):
        prerequisite = {}
    for key, value in prerequisite.get("model_usage", {}).items():
        if type(value) in (int, float):
            usage[key] = round(usage.get(key, 0) + value, 2)
    for key, value in (judgment or {}).get("model_usage", {}).items():
        if type(value) in (int, float):
            usage[key] = round(usage.get(key, 0) + value, 2)
    usage["provider_usage_available"] = usage.get("responses_with_usage", 0) > 0
    usage["total_tokens_available"] = usage.get("responses_with_total_tokens", 0) > 0
    usage["note"] = "Provider-reported tokens only; missing usage and failed requests have unknown cost, not zero cost."
    result = {"schema_version": 1, "focus": focus_id, "status": status, "actions": actions, "bugs": len(findings),
              "partial": partial, "stop_reason": "in_progress" if partial else ("suite_incomplete" if status == "incomplete" else "finished"),
              "finished": not partial and status != "incomplete", "model_usage": usage,
              "error": "; ".join(f"{r['project']}/{r['phase']}: {r['error']}" for r in phases if r["error"]) or None,
              "coverage": coverage, "findings": findings, "prerequisites": prerequisites,
              "limits": {"max_steps": None, "max_actions": None}, "runs": phases,
              "critical_judgment": judgment, "provider_preflight": prerequisite}
    result = json.loads(agent.redact(json.dumps(result)))
    agent.atomic_text(out / "ui-agent-report.md", agent.redact(ci.summary(out, result=result)))
    ci.write_json(out / "ui-agent-result.json", result)
    if copy_clips:
        # Preserve the report BEFORE optional video parsing/copying. Never recopy videos at every checkpoint.
        clips, warnings = [], []
        for kind, phase, directory, _ in runs:
            if phase != "review" or not (directory / "clips.json").is_file():
                continue
            try:
                for clip in ci.read_json(directory / "clips.json").get("clips", []):
                    name = kind + "-" + Path(clip["file"]).name
                    (out / "clips").mkdir(exist_ok=True)
                    shutil.copyfile(directory / clip["file"], out / "clips" / name)
                    clips.append({**clip, "file": "clips/" + name, "project": kind})
            except (OSError, ValueError, KeyError) as exc:
                warnings.append(agent.redact(f"{kind} video collection: {type(exc).__name__}: {exc}"))
        ci.write_json(out / "clips.json", {"clips": clips, "notes": ["Preparation is separate and is not counted as UX/function coverage.", *warnings]})
        if warnings:
            result["artifact_warnings"] = warnings
            agent.atomic_text(out / "ui-agent-report.md", agent.redact(ci.summary(out, result=result)))
            ci.write_json(out / "ui-agent-result.json", result)
    return result


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--focus", choices=["worktrees-ux", "worktrees-functions"], required=True)
    parser.add_argument("--test-repo", required=True)
    parser.add_argument("--max-minutes", type=int, default=30)
    parser.add_argument("--no-video", action="store_true")
    args = parser.parse_args(argv)
    ci.validate_repo(args.test_repo)
    if not args.test_repo or not 1 <= args.max_minutes <= 60:
        parser.error("an explicit test_repo and 1-60 minutes per review are required")
    if os.environ.get("GITHUB_ACTIONS") != "true" or os.environ.get("UI_AGENT_FRESH_EMULATOR") != "1":
        parser.error("this suite only runs on the runner's freshly installed disposable CI emulator")
    if args.focus == "worktrees-functions":
        ready, reason, _ = provider_preflight.readiness(args.out)
        if not ready:
            args.out.mkdir(parents=True, exist_ok=True)
            aggregate(args.out, args.focus, [], judgment={"status": "not_run", "reason": reason}, copy_clips=False)
            print("::error title=provider-preflight::" + agent.annotation_text(reason))
            return 1
    device = agent.Adb("emulator-5554")
    if device.shell("getprop ro.kernel.qemu").strip() != "1":
        parser.error("a real phone cannot run disposable Worktrees tests")
    keys = agent.parse_keys(os.environ.get("AI_STUDIO_API_KEY", ""))
    secret = os.environ.get("GH_TOKEN", "")
    agent.set_secrets([*keys, secret])
    if not keys or not secret:
        parser.error("AI_STUDIO_API_KEY and GH_TOKEN are required; configure repository secrets, never paste keys into a goal")
    args.out.mkdir(parents=True, exist_ok=True)
    if (args.out / "projects").exists():
        parser.error("choose a fresh output directory for the suite")
    runs = []
    # The UI conversations are separate, but an already limited/refused token
    # must not be retried just because another project starts a fresh reviewer.
    review_model = agent.Gemini(keys) if args.focus == "worktrees-ux" else None
    judgment = None
    last_heartbeat = {}

    def save_progress(kind, phase, directory, update):
        for index, (k, p, _, _) in enumerate(runs):
            if (k, p) == (kind, phase):
                runs[index] = (kind, phase, directory, update)
                break
        else:
            runs.append((kind, phase, directory, update))
        # Each phase's primary checkpoint is already durable. Keep the root report just as current,
        # even if the process is killed before runner.run() returns or optional cleanup finishes.
        aggregate_result = aggregate(args.out, args.focus, runs, partial=True, copy_clips=False)
        ci.write_json(args.out / "suite-progress.json", {"partial": True, "active": {"project": kind, "phase": phase},
                                                       "runs": aggregate_result["runs"]})
        now = time.monotonic()
        key = (kind, phase)
        signature = (update.get("stop_reason"), tuple(c["status"] for c in update.get("coverage", [])))
        previous = last_heartbeat.get(key)
        if previous is None or previous[1] != signature or now - previous[0] >= 60:
            info = phase_result(args.out, kind, phase, directory, update)
            print("suite progress: " + agent.redact(json.dumps(info)), flush=True)
            last_heartbeat[key] = (now, signature)

    aggregate(args.out, args.focus, runs, partial=True, copy_clips=False)
    try:
        for kind in ("local", "github"):
            for phase in ("prepare", "review"):
                directory = args.out / "projects" / kind / phase
                fixture_history = kind == "github" and phase == "prepare" and args.focus == "worktrees-functions"
                scope = Scope(device, kind, args.test_repo, "prepare" if phase == "prepare" else args.focus.removeprefix("worktrees-"),
                              fixture_history=fixture_history)
                feature = ({"id": "prepare-" + kind, "title": "Project preparation", "checks": [{"id": "ready", "title": "Real checkout ready and Worktrees left open"}]}
                           if phase == "prepare" else review_feature(args.focus, kind))
                goal = preparation_goal(kind, args.test_repo, fixture_history) if phase == "prepare" else (
                    review_goal(feature) + f"\nYou start IN Worktrees of {scope.project}; do not redo onboarding or create another project. "
                    + ("This is the manual/local case. " if kind == "local" else f"This is the REAL cloned GitHub case, {args.test_repo}. ")
                    + "Use inspect_worktrees for backend evidence. Do not confuse the main checkout with a removable linked worktree. "
                    "For Details/diff, inspect the MAIN row's visible actions menu and open one of its actual commit patches. "
                    "New linked branches can have zero commits of their own: that is NOT a passed diff check."
                )
                runner = None
                initial = {"status": "incomplete", "stop_reason": "in_progress", "partial": True,
                           "coverage": [{**check, "status": "not_run", "reason": "Not exercised."} for check in feature["checks"]]}
                save_progress(kind, phase, directory, initial)
                print(f"::notice title=worktrees-stage::{kind}/{phase}: {args.focus}; no action-count limit", flush=True)
                try:
                    model = (PreparationDriver(scope, keys) if phase == "prepare" else
                             FunctionalDriver(scope, keys) if args.focus == "worktrees-functions" else review_model)
                    runner = agent.Agent(device, model, directory, max_steps=0, max_actions=None,
                                         max_minutes=20 if phase == "prepare" else args.max_minutes,
                                         secret=secret, goal=goal, feature=feature, scope=scope,
                                         on_progress=lambda update: save_progress(kind, phase, directory, update),
                                         metadata={"project": scope.project, "phase": phase, "test_repo": args.test_repo,
                                                   "commit": os.environ.get("GITHUB_SHA", ""), "animations": "enabled",
                                                   "execution": "deterministic" if phase == "prepare" or args.focus == "worktrees-functions" else "model-guided"})
                    if phase == "review" and not args.no_video:
                        runner.clips = agent.ScreenClips(device, directory, device.screen_size())
                    result = runner.run()
                except Exception as exc:
                    result = {**(runner.result if runner is not None and runner.result else initial),
                              "status": "error", "partial": False, "stop_reason": "harness_error",
                              "error": agent.redact(f"{type(exc).__name__}: {exc}")}
                save_progress(kind, phase, directory, result)
                # One bounded phase annotation, not one per action. The final summary retains full details.
                info = phase_result(args.out, kind, phase, directory, result)
                notice = json.dumps(info)
                if len(notice) > 2800:
                    notice = json.dumps({k: info[k] for k in ("project", "phase", "status", "stop_reason", "actions", "error", "pending_checks")})
                print(f"::notice title=worktrees-phase-{kind}-{phase}::" + agent.annotation_text(notice), flush=True)
                print(ci.summary(args.out), flush=True)
                if phase == "prepare" and result.get("status") != "passed":
                    print(f"::error title=worktrees-setup::{kind} preparation {result.get('status')}; focused coverage is NOT passed")
                    break
        if args.focus == "worktrees-functions":
            # Core phase reports are already durable. No provider is called until BOTH variants
            # have actual independent witnesses; an unavailable judge cannot erase their results.
            agent.set_secrets([*keys, secret])
            judgment = critical_judge.execute(args.out, runs,
                on_progress=lambda update: aggregate(args.out, args.focus, runs, judgment=update, copy_clips=False),
                source_root=Path(__file__).resolve().parents[1])
    finally:
        result = aggregate(args.out, args.focus, runs, judgment=judgment)
        ci.write_json(args.out / "suite-progress.json", {"partial": False, "active": None, "runs": result["runs"]})
        print(ci.summary(args.out), flush=True)
    return 0 if result["status"] == "passed" else (agent.exit_code(result, fail_on="low", require_coverage=True) or 1)


if __name__ == "__main__":
    raise SystemExit(main())
