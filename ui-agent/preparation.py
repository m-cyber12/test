"""Known-ID preparation only. The focused review remains model-driven; no setup API calls or count cap.

All actions still pass through Agent's observed-control, package, token and disposable-project guards.
Unexpected screens fail closed with a saved blocker instead of spending the review budget navigating.
"""
from __future__ import annotations

import json
import time
import xml.etree.ElementTree as ET

import agent


class PreparationDriver:
    model = "deterministic-preparation"

    def __init__(self, scope, keys=(), clock=time.monotonic):
        self.scope = scope
        self.size = scope.device.screen_size()
        self.keys = list(keys)  # Redaction registration only; this driver never makes a model/API request.
        self.clock = clock
        self.terminal = ""
        self.repo_selected = False
        self.workspace_selected = False
        self.returning_from_settings = False
        self.token_entered = False
        self.connected = False
        self.submitted = False
        self.project_opened = False
        self.creation_requested = False
        self.after_typing = False
        self.inspected = False
        self.refresh_after_seed = False
        self.last_signature = ""
        self.last_context = ""
        self.unchanged_since = clock()

    def blocked(self, reason):
        self.terminal = "blocked"
        return "record_check", {"check_id": "ready", "status": "blocked",
                                "reason": agent.redact(reason + " " + self.last_context)[:1800]}

    def decide(self, xml):
        nodes = {node.get("resource-id", "").rsplit("/", 1)[-1]: node for node in ET.fromstring(xml).iter("node")
                 if node.get("resource-id")}
        elements = agent.parse_elements(xml, *self.size)
        controls = {element.short_id: element for element in elements if element.package == self.scope.device.package}
        self.last_context = ("Controls: " + ", ".join(element.short_id or "(untagged)" for element in elements)[:500]
                             + ". Text: " + " | ".join(agent.visible_text(xml, *self.size, limit=8))[:500])
        project = self.scope.project

        def tap(tag):
            # Android can report a partly clipped lazy row's full bounds. Never tap a
            # menu center hidden above/below its observed list viewport; scroll it in.
            viewport = nodes.get("project_list")
            if viewport is not None and tag == f"project_menu_{project}":
                bounds = agent._bounds(viewport.get("bounds"))
                if bounds:
                    _, top, _, bottom = bounds
                    if controls[tag].center[1] < top:
                        return "scroll", {"direction": "up"}
                    if controls[tag].center[1] >= bottom:
                        return "scroll", {"direction": "down"}
            return "tap", {"index": controls[tag].index}

        def wait():
            return "wait", {"seconds": 2}

        if self.terminal:
            return "finish", {"summary": f"Deterministic preparation {self.terminal} for {project}; focused review has not run."}
        signature = json.dumps([(e.short_id, e.label) for e in elements])
        if signature != self.last_signature:
            self.last_signature, self.unchanged_since = signature, self.clock()
        elif self.clock() - self.unchanged_since > 180:
            return self.blocked("Preparation UI did not advance for 180 seconds. Inspect the saved final screen, last actions and runtime logs.")
        if self.scope.problem:
            return self.blocked("Preparation backend probe: " + self.scope.problem)

        # Close IME only when Android says it is shown; an unconditional Back could leave the page.
        if self.after_typing:
            self.after_typing = False
            if "mInputShown=true" in self.scope.device.shell("dumpsys input_method", timeout=10):
                return "press_back", {}
        for element in elements:
            if element.android_permission_denial:
                return "tap", {"index": element.index}
        if elements and all(e.package != self.scope.device.package for e in elements):
            return "press_back", {}

        project_files = f"project_files_{project}"
        if project_files in controls:
            self.project_opened = True
            return tap(project_files)
        repo_tag = "github_repo_" + self.scope.repo.replace("/", "__")
        if self.scope.kind == "github" and repo_tag in controls:
            self.repo_selected = True
            return tap(repo_tag)
        if "github_repo_list" in nodes:
            return self.blocked("The exact authorized repository option is absent from the loaded repository picker.")

        if "welcome_continue" in controls:
            return tap("welcome_continue")
        if "onboarding_workspace" in nodes:
            default = nodes.get("onboarding_option_default")
            if (not self.workspace_selected and default is not None
                    and (default.get("checked") == "true" or default.get("selected") == "true")):
                self.workspace_selected = True
            if not self.workspace_selected:
                if "onboarding_option_default" in controls:
                    self.workspace_selected = True
                    return tap("onboarding_option_default")
                if default is not None and default.get("clickable") != "true":
                    return self.blocked("The Default Workspace id is on a non-actionable node, not its selectable radio row.")
                return "scroll", {"direction": "down"}
            if "onboarding_workspace_use" in controls:
                return tap("onboarding_workspace_use")
            return "scroll", {"direction": "up"}
        for tag in ("onboarding_permission_next", "onboarding_provider_later"):
            if tag in controls:
                return tap(tag)

        if "settings_screen" in nodes:
            self.returning_from_settings = True
            if "github_connected_line" in nodes:
                self.connected = True
            if self.connected:
                return "press_back", {}
            if self.token_entered and "github_token_save" in controls:
                return tap("github_token_save")
            if "github_token_field" in controls:
                if self.token_entered:
                    return "scroll", {"direction": "down"}
                self.token_entered, self.after_typing = True, True
                return "type_saved_token", {"index": controls["github_token_field"].index}
            for tag in ("settings_nav_connectors", "settings_nav_advanced"):
                if tag in controls:
                    return tap(tag)
            return "scroll", {"direction": "down"}

        header = "worktree_project_" + project
        if header in nodes:
            if "worktree_refresh" not in controls:
                return wait()
            if self.scope.kind == "local" or self.scope.fixture_history:
                if not self.scope.seeded:
                    self.refresh_after_seed = True
                    return "seed_local_history", {}
                if self.refresh_after_seed:
                    self.refresh_after_seed = False
                    return tap("worktree_refresh")
            if not self.inspected:
                self.inspected = True
                return "inspect_worktrees", {}
            rows = self.scope.last_state.get("worktrees", [])
            if len(rows) >= 2:
                refusal = self.scope.finish(xml)
                if refusal:
                    return self.blocked(refusal)
                self.terminal = "passed"
                return "record_check", {"check_id": "ready", "status": "passed", "reason": "Verified actual Git checkout and linked folder; requested Worktrees sheet is open.", "evidence": project}
            if self.creation_requested or "worktree_chat_1" in controls:
                return "inspect_worktrees", {}
            option = "worktree_branch_pick_option_main"
            if option in controls:
                return tap(option)
            if "worktree_create" in controls:
                self.creation_requested = True
                return tap("worktree_create")
            if "worktree_branch_pick" in controls:
                return tap("worktree_branch_pick")
            if "worktree_branch_pick" in nodes:
                return wait()
            if "worktree_add" in controls:
                return tap("worktree_add")
            return self.blocked("Requested Worktrees sheet is visible but its expected local creation controls are missing.")
        if any(tag.startswith("worktree_project_") for tag in nodes):
            self.project_opened = False
            if "worktree_close" in controls:
                return tap("worktree_close")
            return "press_back", {}
        for tag in ("worktree_delete_cancel", "worktree_force_cancel", "remote_details_close", "pulls_close",
                    "worktree_details_close", "worktree_detail_close", "worktree_close"):
            if tag in controls:
                return tap(tag)
        if any(tag.startswith("worktree_menu_") for tag in nodes):
            return "press_back", {}
        if self.project_opened and "files_worktrees" in controls:
            return tap("files_worktrees")
        if self.project_opened and "files_worktrees" in nodes:
            return wait()  # A new project's server restart must settle first.

        if "projects_screen" in nodes:
            self.returning_from_settings = False
            if f"project_files_{project}" in controls:
                return tap(f"project_files_{project}")
            if f"project_menu_{project}" in controls:
                return tap(f"project_menu_{project}")
            # The expected project's row can be below the fixed creation card.
            if self.submitted or f"project_row_{project}" in nodes:
                return "scroll", {"direction": "down"}
            field = nodes.get("project_name_input")
            if field is None:
                return "scroll", {"direction": "up"}
            if field.get("text") != project:
                if "project_name_input" not in controls:
                    return "scroll", {"direction": "up"}
                self.after_typing = True
                return "type_text", {"index": controls["project_name_input"].index, "text": project, "clear_first": True}
            if self.scope.kind == "github":
                repository_error = nodes.get("github_clone_error")
                if repository_error is not None and repository_error.get("text", "").strip():
                    return self.blocked("GitHub repository loading failed: " + repository_error.get("text", ""))
                if "github_connect" in controls:
                    return tap("github_connect")
                toggle = nodes.get("github_toggle")
                if toggle is not None and toggle.get("checked") != "true":
                    if "github_toggle" in controls:
                        return tap("github_toggle")
                    return "scroll", {"direction": "down"}
                if not self.repo_selected:
                    if "github_repo_dropdown" in controls:
                        return tap("github_repo_dropdown")
                    if "github_repo_dropdown" in nodes:
                        return wait()
                    if "github_repo_list" in nodes:
                        return self.blocked("The exact authorized repository option is absent from the loaded repository picker.")
                    return "scroll", {"direction": "down"}
            if "project_create" in controls:
                self.submitted = True
                return tap("project_create")
            return "scroll", {"direction": "up"}

        # UI-only return route from the previous project or Settings, never a chat prompt.
        for tag in ("open_projects", "chat_menu", "project_tab_chat"):
            if tag in controls:
                return tap(tag)
        if "settings_screen" in nodes or self.returning_from_settings:
            return "press_back", {}
        visible = agent.redact("; ".join(agent.visible_text(xml, *self.size)))[:400]
        return self.blocked("Unexpected preparation screen; no blind action taken. Visible text: " + visible)

    def turn(self, contents, system, tools, thinking="routine"):
        # A rejected action must not let optimistic routing flags imply it succeeded.
        previous = next((p["functionResponse"] for p in reversed(contents[-1].get("parts", []))
                         if "functionResponse" in p), None) if contents else None
        failure = str((previous or {}).get("response", {}).get("result", ""))
        if failure.startswith(("Refused", "There is no control", "Control ", "No saved token", "Unknown tool")):
            name, args = self.blocked("Preparation action " + previous["name"] + " failed: " + failure)
        else:
            name, args = self.decide(self.scope.current_xml)
        return {"role": "model", "parts": [{"functionCall": {"name": name, "args": args}}]}
