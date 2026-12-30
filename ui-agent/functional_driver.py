"""Known-ID functional execution. No model/API, arbitrary shell, action cap or optimistic pass.

Every device action uses Agent's existing package/destructive guards. Assertions consume Scope's
independent Git/disk/runtime witnesses. A stalled/missing surface is a blocker, not an invented bug.
"""
from __future__ import annotations

import re
import time
import xml.etree.ElementTree as ET

import agent
from functional import REQUIREMENTS, text


class ContractFailure(RuntimeError):
    pass


class FunctionalDriver:
    model = "deterministic-functional-execution"

    def __init__(self, scope, keys=(), clock=time.monotonic, stage_seconds=90):
        if scope.functional is None:
            raise ValueError("functional execution requires the functions scope")
        self.scope, self.clock, self.stage_seconds = scope, clock, stage_seconds
        self.size = scope.device.screen_size()
        self.keys = list(keys)  # Redaction only; never used for a network request.
        self.completed = set()
        self.check = "diagnostics"
        self.stage = "baseline"
        self.terminal = None
        self.program = self.execute()
        self.nodes, self.controls = {}, {}
        self.previous = {}

    @property
    def proofs(self):
        return self.scope.functional.proofs

    def _view(self):
        self.nodes = {n.get("resource-id", "").rsplit("/", 1)[-1]: n
                      for n in ET.fromstring(self.scope.current_xml).iter("node")
                      if n.get("package") == self.scope.device.package and n.get("resource-id")}
        self.controls = {e.short_id: e for e in agent.parse_elements(self.scope.current_xml, *self.size)
                         if e.package == self.scope.device.package}

    def _wait(self, started, description):
        self.stage = description
        if self.clock() - started >= self.stage_seconds:
            raise TimeoutError(f"Functional execution stalled at {description}; inspect the saved UI/Git/log evidence.")
        return "wait", {"seconds": 1}

    def tap(self, tag, scroll=False):
        started = self.clock()
        while tag not in self.controls:
            yield self._wait(started, "visible actionable " + tag) if not scroll else self._scroll(started, tag)
        self.stage = "tap " + tag
        yield "tap", {"index": self.controls[tag].index}

    def _scroll(self, started, tag):
        self._wait(started, "scroll to " + tag)
        return "scroll", {"direction": "down"}

    def sheet(self):
        started = self.clock()
        header = "worktree_project_" + self.scope.project
        while header not in self.nodes:
            if any(tag.startswith("worktree_project_") for tag in self.nodes):
                raise RuntimeError("Navigation reached another project's Worktrees sheet; no action authorized.")
            for tag in ("files_worktrees", "project_tab_files"):
                if tag in self.controls:
                    yield from self.tap(tag)
                    break
            else:
                yield self._wait(started, "return to the exact project's Worktrees sheet")
            self._wait(started, "return to Worktrees")

    def checkpoint(self, needs):
        started = self.clock()
        while True:
            yield "inspect_worktrees", {}
            if self.scope.functional.violations:
                raise ContractFailure("; ".join(self.scope.functional.violations))
            if set(needs) <= self.proofs:
                return
            yield self._wait(started, "independent witnesses: " + ", ".join(sorted(set(needs) - self.proofs)))

    def row_index(self, path):
        for tag, node in self.nodes.items():
            match = re.fullmatch(r"worktree_chat_([1-9][0-9]*)", tag)
            if match and path in text(node):
                return match[1]
        # The app abbreviates the standard external prefix, but retains the unique folder name.
        name = path.rsplit("/", 1)[-1]
        matches = [m[1] for tag, node in self.nodes.items()
                   if (m := re.fullmatch(r"worktree_chat_([1-9][0-9]*)", tag))
                   and name in text(node).replace("/", " ").split()]
        return matches[0] if len(matches) == 1 else None

    def row_action(self, path, action):
        started = self.clock()
        while (index := self.row_index(path)) is None:
            yield self._scroll(started, path.rsplit("/", 1)[-1])
        if action == "chat":
            yield from self.tap("worktree_chat_" + index)
        else:
            yield from self.tap("worktree_actions_" + index)
            yield from self.tap("worktree_" + action + "_" + index)

    def record(self, check):
        self.check = check
        refusal = self.scope.validate_check(check, "passed")
        if refusal:
            raise RuntimeError(refusal)
        # Current inspector output is part of the next saved observation's logs, including this
        # exact project id. Backend proof is separately enforced by Scope, not by this quote.
        yield "record_check", {"check_id": check, "status": "passed", "reason":
                              "Deterministic UI transaction and independent Git/disk/runtime witnesses agree: "
                              + ", ".join(sorted(REQUIREMENTS[check])), "evidence": self.scope.project}
        self.completed.add(check)

    def execute(self):
        yield "inspect_worktrees", {}
        history = self.scope.last_state.get("source_history", [])
        if len(history) != 2 or history[0]["HEAD"] == history[1]["HEAD"]:
            raise RuntimeError("Two independently verified local fixture commits are required.")
        # Reset remembered form state from preparation through the real dismissal/navigation path.
        yield from self.tap("worktree_close")
        yield from self.sheet()
        yield from self.tap("worktree_add")
        started = self.clock()
        while "unselected-create-disabled" not in self.proofs:
            picker, create = self.nodes.get("worktree_branch_pick"), self.nodes.get("worktree_create")
            if (picker is not None and create is not None and "Choose a branch" in text(picker)
                    and create.get("enabled") == "true"):
                raise ContractFailure("Create is enabled without a selected source.")
            yield self._wait(started, "Create disabled with no selected source")
        yield from self.tap("worktree_add")
        yield from self.checkpoint({"cancel-new-stable"})
        yield from self.tap("worktree_refresh")
        yield from self.checkpoint({"refresh-stable"})
        yield from self.tap("worktree_actions_0")
        started = self.clock()
        while "main-menu-no-delete" not in self.proofs:
            if "worktree_delete_0" in self.nodes:
                raise ContractFailure("Main checkout's actual menu exposes Delete.")
            yield self._wait(started, "Main menu offers Details but no Delete")
        yield "press_back", {}

        for check, mode in (("creation", "latest"), ("historical-source", "older")):
            self.check = check
            yield from self.tap("worktree_add")
            yield from self.tap("worktree_branch_pick")
            yield from self.tap("worktree_branch_pick_option_main")
            if mode == "older":
                yield from self.tap("worktree_commit_pick")
                yield from self.tap("worktree_commit_pick_option_" + history[1]["HEAD"], scroll=True)
            yield from self.tap("worktree_create")
            yield from self.checkpoint(REQUIREMENTS[check])
            yield from self.record(check)

        self.check = "switching-details"
        target = next(path for path, record in self.scope.functional.creates.items() if record["mode"] == "latest")
        yield from self.row_action(target, "chat")
        yield from self.sheet()
        yield from self.checkpoint({"linked-active", "switch-log"})
        yield from self.row_action(target, "details")
        started = self.clock()
        while "linked-details" not in self.proofs:
            yield self._wait(started, "Details names the selected linked checkout")
        yield from self.tap("worktree_details_close")
        yield from self.tap("worktree_actions_0")
        yield from self.tap("worktree_details_0")
        yield from self.tap("worktree_details_commits")
        yield from self.tap("worktree_detail_commit_" + history[0]["HEAD"][:7])
        started = self.clock()
        while not self.scope.diff_seen:
            yield self._wait(started, "loaded actual commit patch, not pending/empty")
        yield from self.tap("worktree_details_close")
        yield from self.checkpoint(REQUIREMENTS[self.check])
        yield from self.record(self.check)

        self.check = "dirty-safety"
        yield "worktree_fixture", {"directory": target, "operation": "dirty"}
        yield from self.row_action(target, "delete")
        yield from self.tap("worktree_delete_confirm")
        yield from self.tap("worktree_force_cancel")  # Force CONFIRM is never a possible program step.
        yield from self.checkpoint(REQUIREMENTS[self.check])
        yield from self.record(self.check)

        self.check = "removal"
        yield "worktree_fixture", {"directory": target, "operation": "clean"}
        yield from self.row_action(target, "delete")
        yield from self.tap("worktree_delete_confirm")
        yield from self.checkpoint({"git-and-folder-absent", "active-fallback-main"})
        yield from self.tap("worktree_add")
        yield from self.tap("worktree_branch_pick")
        yield from self.checkpoint(REQUIREMENTS[self.check])
        yield from self.record(self.check)
        self.check = "diagnostics"
        yield from self.checkpoint(REQUIREMENTS[self.check])
        yield from self.record(self.check)
        yield "finish", {"summary": "The scoped deterministic functional contracts were exercised with independent witnesses. "
                         "This is not exhaustive correctness or a critical product-quality judgment."}

    def abort(self, error):
        # A witnessed contradiction is a failed contract; a timeout, absent surface or harness
        # refusal is a blocker. Neither becomes an automatically invented application bug report.
        reason = agent.redact(f"{type(error).__name__} at {self.stage}: {error}")[:1800]
        for check in REQUIREMENTS:
            if check in self.completed:
                continue
            status = "failed" if isinstance(error, ContractFailure) and check == self.check else "blocked"
            args = {"check_id": check, "status": status, "reason": reason}
            if status == "failed":
                log = self.previous.get("response", {}).get("log", "")
                quote = str(error).split("; ", 1)[0]
                ui_quote = ("worktree_delete_0" if "Main checkout's actual menu exposes Delete" in quote else
                            "worktree_create" if "Create is enabled without a selected source" in quote else "")
                if quote in log[-agent.LOG_CHARS:]:
                    args["evidence"] = quote
                elif ui_quote and ui_quote in self.nodes:
                    args["evidence"] = ui_quote
                else:
                    args.update(status="blocked", reason=reason + " A saved exact failure quote is unavailable; needs investigation.")
            yield "record_check", args
        yield "finish", {"summary": "Functional execution did not establish every contract: " + reason}

    def turn(self, contents, system, tools, thinking="routine"):
        self._view()
        self.previous = next((p["functionResponse"] for p in reversed(contents[-1].get("parts", []))
                              if "functionResponse" in p), {}) if contents else {}
        failure = str(self.previous.get("response", {}).get("result", ""))
        try:
            if agent.Agent._failed({"result": failure}):
                raise RuntimeError("Guarded action " + self.previous.get("name", "unknown") + " failed: " + failure)
            return self._call(next(self.program if self.terminal is None else self.terminal))
        except (RuntimeError, TimeoutError, ValueError, KeyError, StopIteration) as error:
            if self.terminal is not None:
                raise RuntimeError("Could not persist deterministic execution's blocked outcomes") from error
            self.terminal = self.abort(error)
            return self._call(next(self.terminal))

    def evidence_context(self):
        # Public deterministic stage labels only; no model-authored analysis or inferred outcome.
        return {"contract": self.check, "stage": self.stage}

    @staticmethod
    def _call(action):
        name, args = action
        return {"role": "model", "parts": [{"functionCall": {"name": name, "args": args}}]}
