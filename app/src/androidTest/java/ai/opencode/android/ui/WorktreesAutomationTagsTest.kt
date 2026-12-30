package ai.opencode.android.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.view.accessibility.AccessibilityNodeInfo
import ai.opencode.android.client.WorktreeApi
import ai.opencode.android.github.GithubRepos
import ai.opencode.android.projects.Project
import ai.opencode.android.projects.ProjectGit
import ai.opencode.android.projects.WorktreeSources
import ai.opencode.android.ui.onboarding.WorkspaceChoice
import ai.opencode.android.ui.onboarding.WorkspaceOnboardingScreen
import ai.opencode.android.ui.projects.ProjectsScreen
import ai.opencode.android.ui.projects.WorktreeDialog
import ai.opencode.android.ui.theme.OpenCodeTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Verify Android's real accessibility tree, not just Compose's in-process test semantics. */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(AndroidJUnit4::class)
class WorktreesAutomationTagsTest {
    @get:Rule val rule = createComposeRule()

    private fun render(content: @Composable () -> Unit) {
        rule.setContent {
            OpenCodeTheme {
                // Mirror MainActivity: separate popup/dialog owners must opt in independently.
                Box(Modifier.semantics { testTagsAsResourceId = true }) { content() }
            }
        }
    }

    private fun platformId(tag: String, clickable: Boolean? = null, checked: Boolean? = null) {
        fun contains(node: AccessibilityNodeInfo?): Boolean {
            if (node == null) return false
            if (node.viewIdResourceName?.substringAfterLast('/') == tag) {
                return (clickable == null || node.isClickable == clickable) &&
                    (checked == null || node.isChecked == checked)
            }
            return (0 until node.childCount).any { contains(node.getChild(it)) }
        }
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val info = automation.serviceInfo
        val originalFlags = info.flags
        try {
            info.flags = originalFlags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
            automation.serviceInfo = info
            rule.waitForIdle()
            rule.waitUntil(timeoutMillis = 5_000) { contains(automation.rootInActiveWindow) }
        } finally {
            info.flags = originalFlags
            automation.serviceInfo = info
        }
    }

    @Test fun workspaceDefaultIdIsTheActionableRadioRowRatherThanItsContainer() {
        val choice = mutableStateOf("")
        render {
            WorkspaceOnboardingScreen(
                folderPath = "/disposable/workspaces", visibleToFileManagers = false, message = "",
                choice = choice.value, folderChosen = false,
                onChoose = { choice.value = it }, onChooseWorkspace = {}, onNext = {},
            )
        }
        rule.onNodeWithTag("onboarding_option_default").performScrollTo().assertHasClickAction()
        platformId("onboarding_option_default", clickable = true, checked = false)
        rule.onNodeWithTag("onboarding_option_default").performClick().assertIsSelected()
        platformId("onboarding_option_default", checked = true)
        rule.runOnIdle { org.junit.Assert.assertEquals(WorkspaceChoice.DEFAULT, choice.value) }
        rule.onNodeWithTag("onboarding_workspace_use").performScrollTo().assertIsEnabled()
    }

    @Test fun projectOverflowExportsTheExactDisposableProjectFilesAction() {
        val name = "ui-agent-local"
        render {
            ProjectsScreen(
                projects = (0 until 18).map { Project("fixture-$it", File("/unused/fixture-$it"), 1L, 1L) } +
                    Project(name, File("/unused/$name"), 1L, 1L),
                activeName = name,
                runtimeLine = "Ready",
                onCreate = {}, onOpen = {}, onBack = null,
                githubConnected = true,
                githubRepos = listOf(GithubRepos.Repo("a", "mkl745/a", "main", false)),
            )
        }
        rule.onNodeWithTag("project_name_input").performTextInput("scroll-draft")
        rule.onNodeWithTag("github_toggle").performScrollTo().performClick()
        rule.onNodeWithTag("github_repo_dropdown").performScrollTo().performClick()
        rule.onNodeWithTag("github_repo_mkl745__a").performClick()
        rule.onNodeWithTag("project_list").performScrollToNode(hasTestTag("project_menu_$name"))
        rule.onNodeWithTag("project_menu_$name").performClick()
        platformId("project_files_$name", clickable = true)
        rule.onNodeWithTag("project_files_$name").performClick()
        rule.onNodeWithTag("project_list").performScrollToIndex(0)
        rule.onNodeWithTag("project_name_input").assertTextContains("scroll-draft")
        rule.onNodeWithTag("github_toggle").performScrollTo().assertIsOn()
        rule.onNodeWithTag("github_repo_dropdown").performScrollTo().assertTextContains("a")
    }

    @Test fun repositoryPopupExportsExactOwnerAndNameWithoutExposingAnyToken() {
        render {
            ProjectsScreen(
                projects = emptyList(), activeName = "", runtimeLine = "Ready",
                onCreate = {}, onOpen = {}, onBack = null,
                githubConnected = true,
                githubRepos = listOf(GithubRepos.Repo("a", "mkl745/a", "main", false)),
            )
        }
        rule.onNodeWithTag("github_toggle").performClick()
        rule.onNodeWithTag("github_repo_dropdown").performClick()
        platformId("github_repo_mkl745__a")
    }

    @Test fun sheetAndInlineSourceOptionsExportTheirStablePlatformIds() {
        val name = "ui-agent-local"
        val root = "/unused/$name"
        val fontScale = mutableStateOf(1f)
        render {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale.value)) {
                WorktreeDialog(
                    projectName = name,
                    entries = listOf(WorktreeApi.Entry(root, null), WorktreeApi.Entry("/unused/worktrees/$name/wt-abcd1234", null)),
                    notice = "", progress = "", busy = false, forceFolder = "", noCommits = false, problem = "",
                    rootDirectory = root, activeDirectory = root,
                    refs = ProjectGit.Refs(listOf(ProjectGit.Source(WorktreeSources.MAIN_ID, "main", "main", emptyList()))),
                    onOpenPulls = {}, onDetails = {}, onCreate = {}, onChatHere = {}, onRemove = { error("Cancel removed a worktree") },
                    onConfirmForce = {}, onDismissForce = {}, onRefresh = {}, onDismiss = {},
                )
            }
        }
        for (scale in listOf(1f, 1.8f)) {
            rule.runOnIdle { fontScale.value = scale }
            rule.waitForIdle()
            val context: Context = ApplicationProvider.getApplicationContext()
            writeScreenshot(File(context.filesDir, "screenshots/worktrees"), "header-$scale.png") {
                rule.onNodeWithTag("worktrees_sheet").captureToImage()
            }
            for (tag in listOf("worktree_title", "worktree_project_$name")) {
                val layouts = mutableListOf<TextLayoutResult>()
                rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val layout = layouts.single()
                val metrics = ("$tag scale=$scale size=${layout.size} paragraph=${layout.multiParagraph.width}x${layout.multiParagraph.height} " +
                    "widthOverflow=${layout.didOverflowWidth} heightOverflow=${layout.didOverflowHeight} ellipsized=${layout.isLineEllipsized(0)} " +
                    "constraints=${layout.layoutInput.constraints}")
                println("Worktrees header: $metrics")
                org.junit.Assert.assertEquals("Heading must stay on one complete line: $metrics", 1, layout.lineCount)
                org.junit.Assert.assertFalse("Heading must not clip or ellipsize: $metrics", layout.hasVisualOverflow)
            }
            val title = rule.onNodeWithTag("worktree_title").fetchSemanticsNode().boundsInRoot
            val project = rule.onNodeWithTag("worktree_project_$name").fetchSemanticsNode().boundsInRoot
            val buttons = listOf("worktree_add", "worktree_pulls", "worktree_refresh", "worktree_close").map { tag ->
                rule.onNodeWithTag(tag).assertIsDisplayed().assertHasClickAction().fetchSemanticsNode().boundsInRoot
            }
            buttons.forEach { bounds ->
                org.junit.Assert.assertFalse("Toolbar overlaps the heading at $scale", bounds.overlaps(title) || bounds.overlaps(project))
            }
            for (i in buttons.indices) for (j in i + 1 until buttons.size) {
                org.junit.Assert.assertFalse("Toolbar targets overlap at $scale", buttons[i].overlaps(buttons[j]))
            }
        }
        rule.runOnIdle { fontScale.value = 1f }
        platformId("worktree_project_$name")
        platformId("worktree_add")
        rule.onNodeWithTag("worktree_add").performClick()
        rule.onNodeWithTag("worktree_branch_pick").performClick()
        platformId("worktree_branch_pick_option_main")
        rule.onNodeWithTag("worktree_branch_pick_option_main").performClick()
        rule.onNodeWithTag("worktree_add").performClick()
        rule.onNodeWithTag("worktree_chat_1").assertHasClickAction()
        platformId("worktree_chat_1")
        rule.onNodeWithTag("worktree_chat_1").performTouchInput { longClick() }
        platformId("worktree_details_1")
        platformId("worktree_delete_1")
        rule.onNodeWithTag("worktree_delete_1").performClick()
        platformId("worktree_delete_cancel")
        rule.onNodeWithTag("worktree_delete_cancel").performClick()
        rule.onNodeWithTag("worktree_chat_1").assertHasClickAction()
    }
}
