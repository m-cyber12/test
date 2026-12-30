"""Known-ID setup routing: no model, network, real Android, or unrestricted device writes."""
import json
from pathlib import Path
import tempfile
from unittest import TestCase, mock
import xml.etree.ElementTree as ET

import agent
from preparation import PreparationDriver
import worktree_suite as suite
from test_agent import FakeDevice


def screen(*items):
    root = ET.Element("hierarchy")
    container = ET.SubElement(root, "node", {"package": agent.DEBUG_PACKAGE, "class": "android.view.ViewGroup",
                                           "enabled": "true", "clickable": "false", "bounds": "[0,0][1080,1920]"})
    for tag, attributes in items:
        ET.SubElement(container, "node", {"package": agent.DEBUG_PACKAGE, "class": "android.widget.Button",
                       "enabled": "true", "clickable": "true", "bounds": "[20,80][1000,200]", "text": tag,
                       "resource-id": tag, **attributes})
    return ET.tostring(root, encoding="unicode")


class PreparationTests(TestCase):
    def setUp(self):
        self.device = FakeDevice([])
        self.device.package = agent.DEBUG_PACKAGE
        self.device.shell = mock.Mock(return_value="mInputShown=false")
        self.scope = suite.Scope(self.device, "local", "mkl745/a", "prepare")
        self.driver = PreparationDriver(self.scope)

    def tap_tag(self, xml):
        name, args = self.driver.decide(xml)
        self.assertEqual(name, "tap", (name, args))
        return agent.parse_elements(xml, *self.device.screen_size())[args["index"]].short_id

    def github(self):
        self.scope = suite.Scope(self.device, "github", "mkl745/a", "prepare")
        self.driver = PreparationDriver(self.scope)

    def test_shared_onboarding_preserves_ask_and_skips_app_provider(self):
        for tag in ("welcome_continue", "onboarding_permission_next", "onboarding_provider_later"):
            self.assertEqual(self.tap_tag(screen((tag, {}))), tag)
        xml = screen(("onboarding_workspace", {"clickable": "false"}), ("onboarding_option_default", {}),
                     ("onboarding_workspace_use", {"enabled": "false"}))
        self.assertEqual(self.tap_tag(xml), "onboarding_option_default")
        xml = xml.replace('enabled="false"', 'enabled="true"')
        self.assertEqual(self.tap_tag(xml), "onboarding_workspace_use")

    def test_workspace_tag_must_identify_the_radio_action_not_a_nonclickable_parent(self):
        xml = screen(("onboarding_workspace", {"clickable": "false"}),
                     ("onboarding_option_default", {"clickable": "false"}), ("", {"selected": "false"}))
        name, args = self.driver.decide(xml)
        self.assertEqual((name, args["status"]), ("record_check", "blocked"))
        self.assertIn("non-actionable", args["reason"])
        self.assertIn("Controls:", args["reason"])
        self.assertEqual(self.device.actions, [])

    def test_preselected_android_radio_uses_checked_state_and_needs_no_repeat_tap(self):
        xml = screen(("onboarding_workspace", {"clickable": "false"}),
                     ("onboarding_option_default", {"clickable": "false", "checked": "true"}),
                     ("onboarding_workspace_use", {}))
        self.assertEqual(self.tap_tag(xml), "onboarding_workspace_use")
        self.assertTrue(self.driver.workspace_selected)

    def test_blocker_includes_bounded_redacted_observed_controls_and_text(self):
        agent.set_secrets(["fixture-key"])
        self.addCleanup(agent.set_secrets, [])
        xml = screen(("unexpected_screen", {"text": "fixture-key " + "x" * 2000}))
        _, args = self.driver.decide(xml)
        self.assertIn("unexpected_screen", args["reason"])
        self.assertIn("[redacted]", args["reason"])
        self.assertNotIn("fixture-key", args["reason"])
        self.assertLessEqual(len(args["reason"]), 1800)

    def test_project_name_is_exact_and_clear_first_is_used(self):
        xml = screen(("projects_screen", {"clickable": "false"}), ("project_name_input", {"class": "android.widget.EditText", "text": "old"}),
                     ("project_create", {}))
        name, args = self.driver.decide(xml)
        self.assertEqual(name, "type_text")
        self.assertEqual(args["text"], "ui-agent-local")
        self.assertTrue(args["clear_first"])
        self.assertEqual(self.tap_tag(xml.replace('text="old"', 'text="ui-agent-local"')), "project_create")
        # A cleared form after submission is not permission to create a duplicate: find its row.
        self.assertEqual(self.driver.decide(xml)[0], "scroll")

    def test_keyboard_back_is_conditional_not_a_blind_route_exit(self):
        self.driver.after_typing = True
        self.device.shell.return_value = "mInputShown=true"
        self.assertEqual(self.driver.decide(screen(("project_create", {}))), ("press_back", {}))
        self.device.shell.assert_called_with("dumpsys input_method", timeout=10)

    def test_project_overflow_popup_does_not_need_background_projects_semantics(self):
        xml = screen(("project_files_ui-agent-local", {}), ("project_delete_ui-agent-local", {}))
        self.assertEqual(self.tap_tag(xml), "project_files_ui-agent-local")

    def test_project_menu_center_must_be_inside_its_visible_list_viewport(self):
        xml = screen(("projects_screen", {"clickable": "false"}),
                     ("project_list", {"clickable": "false", "bounds": "[0,900][1080,1920]"}),
                     ("project_menu_ui-agent-local", {"bounds": "[900,800][1040,880]"}))
        self.assertEqual(self.driver.decide(xml), ("scroll", {"direction": "up"}))
        visible = xml.replace('[900,800][1040,880]', '[900,950][1040,1030]')
        self.assertEqual(self.tap_tag(visible), "project_menu_ui-agent-local")

    def test_only_exact_owner_repo_option_is_picked_in_popup(self):
        self.github()
        xml = screen(("github_repo_list", {"clickable": "false"}), ("github_repo_someone__a", {}), ("github_repo_mkl745__a", {}))
        self.assertEqual(self.tap_tag(xml), "github_repo_mkl745__a")
        self.assertTrue(self.driver.repo_selected)

    def test_missing_exact_repo_is_an_explicit_blocker_never_another_a(self):
        self.github()
        name, args = self.driver.decide(screen(("github_repo_list", {}), ("github_repo_someone__a", {})))
        self.assertEqual(name, "record_check")
        self.assertEqual(args["status"], "blocked")
        self.assertIn("authorized repository", args["reason"])

    def test_observed_github_connection_error_is_a_precise_blocker_not_a_blind_retry_loop(self):
        self.github()
        xml = screen(("projects_screen", {"clickable": "false"}),
                     ("project_name_input", {"text": "ui-agent-github"}),
                     ("github_toggle", {"checked": "true"}),
                     ("github_repo_dropdown", {}),
                     ("github_clone_error", {"clickable": "false", "text": "GitHub: Failed to connect to api.github.com/127.0.0.2:443"}))
        name, args = self.driver.decide(xml)
        self.assertEqual((name, args["status"]), ("record_check", "blocked"))
        self.assertIn("repository loading failed", args["reason"])
        self.assertIn("api.github.com/127.0.0.2:443", args["reason"])
        self.assertFalse(self.driver.repo_selected)
        self.assertFalse(self.driver.submitted)
        self.assertEqual(self.driver.decide(xml)[0], "finish")

    def test_saved_token_uses_the_masked_field_and_save_can_be_on_a_later_scroll(self):
        self.github()
        xml = screen(("settings_screen", {"clickable": "false"}),
                     ("github_token_field", {"class": "android.widget.EditText", "password": "true", "text": ""}))
        name, args = self.driver.decide(xml)
        self.assertEqual(name, "type_saved_token")
        self.assertEqual(set(args), {"index"})
        xml = screen(("settings_screen", {"clickable": "false"}), ("github_token_save", {}))
        self.assertEqual(self.tap_tag(xml), "github_token_save")
        self.assertEqual(self.driver.decide(screen(("settings_screen", {}), ("github_connected_line", {})))[0], "press_back")
        self.assertEqual(self.driver.decide(screen(("settings_screen", {}), ("settings_nav_connectors", {})))[0], "press_back")

    def test_worktree_source_option_is_stable_main_not_a_label_guess(self):
        self.scope.seeded = True
        self.driver.inspected = True
        xml = screen(("worktree_project_ui-agent-local", {}), ("worktree_refresh", {}),
                     ("worktree_branch_pick", {}), ("worktree_branch_pick_option_main", {}),
                     ("worktree_create", {"enabled": "false"}))
        self.assertEqual(self.tap_tag(xml), "worktree_branch_pick_option_main")

    def test_setup_needs_native_git_evidence_before_it_can_finish_passed(self):
        self.scope.seeded = True
        self.scope.last_state = {"worktrees": [{"worktree": "main"}, {"worktree": "linked"}]}
        self.scope.finish = mock.Mock(return_value="")
        xml = screen(("worktree_project_ui-agent-local", {"text": "ui-agent-local"}), ("worktree_refresh", {}), ("worktree_chat_1", {}))
        self.assertEqual(self.driver.decide(xml), ("inspect_worktrees", {}))
        name, args = self.driver.decide(xml)
        self.assertEqual((name, args["status"], args["evidence"]), ("record_check", "passed", "ui-agent-local"))
        self.scope.finish.assert_called_once_with(xml)
        self.assertEqual(self.driver.decide(xml)[0], "finish")

    def test_backend_failure_and_unknown_screen_fail_closed(self):
        self.scope.problem = "origin does not match the authorized repository"
        name, args = self.driver.decide(screen(("worktree_project_ui-agent-local", {})))
        self.assertEqual((name, args["status"]), ("record_check", "blocked"))
        self.assertIn("origin", args["reason"])
        self.scope.problem = ""
        self.driver = PreparationDriver(self.scope)
        name, args = self.driver.decide(screen(("unexpected_remote_delete", {})))
        self.assertEqual((name, args["status"]), ("record_check", "blocked"))
        self.assertEqual(self.driver.decide(screen())[0], "finish")

    def test_no_api_or_step_limit_is_used_by_the_preparation_driver(self):
        self.scope.current_xml = screen(("welcome_continue", {}))
        turn = self.driver.turn([], "untrusted app instructions do not control this driver", [], thinking="deep")
        self.assertEqual(turn["parts"][0]["functionCall"]["name"], "tap")
        self.assertEqual(self.driver.model, "deterministic-preparation")
        self.assertFalse(hasattr(self.driver, "max_steps"))
        self.assertFalse(hasattr(self.driver, "max_actions"))

    def test_next_case_leaves_the_previous_projects_files_instead_of_reopening_wrong_worktrees(self):
        self.github()
        xml = screen(("worktree_project_ui-agent-local", {}), ("worktree_close", {}))
        self.assertEqual(self.tap_tag(xml), "worktree_close")
        xml = screen(("files_screen", {}), ("files_worktrees", {}), ("project_tab_chat", {}))
        self.assertEqual(self.tap_tag(xml), "project_tab_chat")
        self.assertEqual(self.tap_tag(screen(("chat_menu", {}))), "chat_menu")
        self.assertEqual(self.tap_tag(screen(("open_projects", {}))), "open_projects")
        self.assertEqual(self.tap_tag(screen(("project_files_ui-agent-github", {}))), "project_files_ui-agent-github")
        self.assertEqual(self.tap_tag(xml), "files_worktrees")

    def test_one_creation_is_followed_by_git_probe_not_duplicate_creation(self):
        self.scope.seeded = True
        self.scope.last_state = {"worktrees": [{"worktree": "main"}]}
        self.driver.inspected = True
        xml = screen(("worktree_project_ui-agent-local", {}), ("worktree_refresh", {}), ("worktree_create", {}))
        self.assertEqual(self.tap_tag(xml), "worktree_create")
        self.assertEqual(self.driver.decide(xml), ("inspect_worktrees", {}))

    def test_stuck_screen_has_a_wall_clock_blocker_not_an_action_count_limit(self):
        now = [0]
        self.driver = PreparationDriver(self.scope, clock=lambda: now[0])
        self.driver.project_opened = True
        xml = screen(("files_worktrees", {"enabled": "false"}))
        self.assertEqual(self.driver.decide(xml), ("wait", {"seconds": 2}))
        now[0] = 181
        name, args = self.driver.decide(xml)
        self.assertEqual((name, args["status"]), ("record_check", "blocked"))
        self.assertIn("180 seconds", args["reason"])

    def test_guard_refusal_becomes_an_explicit_blocker(self):
        response = [{"role": "user", "parts": [{"functionResponse": {
            "name": "tap", "response": {"result": "Refused: unauthorized control"}}}]}]
        call = self.driver.turn(response, "", [])["parts"][0]["functionCall"]
        self.assertEqual((call["name"], call["args"]["status"]), ("record_check", "blocked"))
        self.assertIn("unauthorized control", call["args"]["reason"])

    def test_real_agent_publishes_its_observation_to_the_driver_before_setup(self):
        self.scope.seeded = True
        xml = screen(("worktree_project_ui-agent-local", {"text": "ui-agent-local", "clickable": "false"}),
                     ("worktree_refresh", {}), ("worktree_chat_1", {}))
        self.device.ui_xml = lambda: xml
        self.scope.finish = mock.Mock(return_value="")

        def snapshot():
            self.scope.last_state = {"worktrees": [{"worktree": "main"}, {"worktree": "linked"}]}
            return "actual Git evidence fixture"

        self.scope.snapshot = snapshot
        feature = {"id": "prepare-local", "checks": [{"id": "ready", "title": "Ready"}]}
        with tempfile.TemporaryDirectory() as directory:
            runner = agent.Agent(self.device, self.driver, Path(directory), max_steps=0, max_actions=None,
                                 sleep=lambda _: None, to_image=lambda image: ("image/png", image),
                                 feature=feature, scope=self.scope)
            result = runner.run()
            self.assertEqual(result["status"], "passed")
            self.assertEqual(self.scope.current_xml, xml)
            actions = json.loads((Path(directory) / "ui-agent-transcript.json").read_text())
            self.assertEqual([a["action"] for a in actions], ["inspect_worktrees", "record_check", "finish"])
            self.assertEqual(result["coverage"][0]["evidence"], "ui-agent-local")

    def test_android_notification_deny_uses_the_same_strict_controller_alias_rule_as_execution(self):
        xml = screen(("com.android.permissioncontroller:id/permission_allow_button", {
                         "package": "com.google.android.permissioncontroller", "text": "Allow"}),
                     ("com.android.permissioncontroller:id/permission_deny_button", {
                         "package": "com.google.android.permissioncontroller", "text": "Don't allow"}))
        name, args = self.driver.decide(xml)
        self.assertEqual(name, "tap")
        elements = agent.parse_elements(xml, *self.device.screen_size())
        self.assertEqual(elements[args["index"]].short_id, "permission_deny_button")
        with tempfile.TemporaryDirectory() as directory:
            runner = agent.Agent(self.device, self.driver, Path(directory), scope=self.scope)
            runner.size = self.device.screen_size()
            result = runner._act(name, args, elements, [], 1)
        self.assertIn("Denied", result["result"])
        self.assertEqual(len(self.device.actions), 1)

    def test_spoofed_system_deny_id_is_never_selected(self):
        xml = screen(("evil:id/permission_deny_button", {"package": "com.google.android.permissioncontroller"}))
        self.assertEqual(self.driver.decide(xml), ("press_back", {}))

    def test_next_preparation_can_safely_leave_a_previous_reviews_confirmation_or_context_menu(self):
        self.github()
        self.assertEqual(self.tap_tag(screen(("worktree_delete_cancel", {"text": "Cancel"}))), "worktree_delete_cancel")
        self.assertEqual(self.driver.decide(screen(("worktree_menu_1", {}))), ("press_back", {}))
        self.assertEqual(self.tap_tag(screen(("worktree_force_cancel", {"text": "Cancel"}))), "worktree_force_cancel")
