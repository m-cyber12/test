package ai.opencode.android.ui

import ai.opencode.android.client.WorktreeApi
import ai.opencode.android.projects.ProjectGit
import ai.opencode.android.projects.PullGit
import ai.opencode.android.projects.WorktreeSources
import ai.opencode.android.ui.projects.WorktreeCommitDiff
import ai.opencode.android.ui.projects.WorktreeDetail
import ai.opencode.android.ui.projects.WorktreeDetailsDialog
import ai.opencode.android.ui.projects.WorktreesSheet
import ai.opencode.android.ui.theme.ChatTheme
import ai.opencode.android.ui.theme.OpenCodeTheme
import android.content.Context
import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Reproductions of the actual two-project UX findings; no Git/network or destructive callbacks. */
@RunWith(AndroidJUnit4::class)
class WorktreesUxRegressionTest {
    @get:Rule val rule = createComposeRule()
    private val root = "/unused/ui-agent-local"
    private val linked = "/unused/worktrees/ui-agent-local/wt-abcd1234"
    private val commits = (0 until 8).map { ProjectGit.Commit("%040x".format(it + 1), "Fixture $it", it + 1) }
    private val sources = (0 until 10).map { index ->
        ProjectGit.Source(if (index == 0) WorktreeSources.MAIN_ID else "source-$index", "branch-$index", "main", commits)
    }

    @Composable
    private fun Fixture(github: Boolean = false, onDetails: (String) -> Unit = {}) {
        Box(Modifier.width(320.dp).height(640.dp)) {
            WorktreesSheet(
                projectName = if (github) "ui-agent-github" else "ui-agent-local",
                entries = listOf(WorktreeApi.Entry(root, null), WorktreeApi.Entry(linked, null)),
                activeDirectory = root, rootDirectory = root,
                refs = ProjectGit.Refs(sources), busy = false, noCommits = false, problem = "",
                githubProject = github,
                onCreate = { error("Rendering test must not create") },
                onChatHere = { error("A menu tap must not open Chat") },
                onRemove = { error("Rendering/Cancel test must not remove") },
                onOpenPulls = {}, onDetails = onDetails, onRefresh = {}, onClose = {},
            )
        }
    }

    /** Unclipped node size, not an already-clipped accessibility rectangle that could hide the regression. */
    private fun bounds(tag: String): Rect {
        val node = rule.onNodeWithTag(tag).fetchSemanticsNode()
        val at = node.positionInRoot
        return Rect(at.x, at.y, at.x + node.size.width, at.y + node.size.height)
    }

    private fun assertInside(inner: String, outer: String) {
        val child = bounds(inner)
        val parent = bounds(outer)
        assertTrue("$inner must be fully inside $outer: child=$child parent=$parent",
            child.left >= parent.left - 1 && child.top >= parent.top - 1 &&
                child.right <= parent.right + 1 && child.bottom <= parent.bottom + 1)
    }

    private fun assertPlatformId(tag: String) {
        fun contains(node: AccessibilityNodeInfo?): Boolean = node != null &&
            (node.viewIdResourceName?.substringAfterLast('/') == tag ||
                (0 until node.childCount).any { contains(node.getChild(it)) })
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val info = automation.serviceInfo
        val flags = info.flags
        try {
            info.flags = flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
            automation.serviceInfo = info
            rule.waitUntil(timeoutMillis = 5_000) { contains(automation.rootInActiveWindow) }
        } finally {
            info.flags = flags
            automation.serviceInfo = info
        }
    }

    private fun shot() {
        val context: Context = ApplicationProvider.getApplicationContext()
        writeScreenshot(File(context.filesDir, "screenshots/worktrees"), "ux-regression.png") {
            rule.onNodeWithTag("worktrees_sheet").captureToImage()
        }
    }

    @Test fun compactLargeTextMenusScrollWithoutClippingOrHidingThePrimaryAction() {
        val github = mutableStateOf(false)
        val scale = mutableStateOf(1f)
        rule.setContent { OpenCodeTheme(textScale = scale.value) { Fixture(github.value) } }
        for (fontScale in listOf(1f, 1.8f)) for (isGithub in listOf(false, true)) {
            rule.runOnIdle { github.value = isGithub; scale.value = fontScale }
            rule.onNodeWithTag("worktree_add").performClick()
            if (fontScale == 1f) {
                // The real review caught the collapsed Commit field clipping even at normal text.
                assertInside("worktree_branch_pick", "worktree_form_scroll")
                assertInside("worktree_commit_pick", "worktree_form_scroll")
            }
            rule.onNodeWithTag("worktree_branch_pick").performScrollTo().performClick()
            rule.onNodeWithTag("worktree_commit_pick").assertDoesNotExist() // Explicit source-selection view, no half-field.
            rule.waitForIdle()
            shot() // Save the open/settled picker BEFORE assertions, including on failure.
            rule.onNodeWithTag("worktree_create").assertIsDisplayed()
            assertInside("worktree_create", "worktree_new_section")
            assertTrue("Create must be outside the fields' scrolling/clipping viewport",
                bounds("worktree_form_scroll").bottom <= bounds("worktree_create").top)
            val density = ApplicationProvider.getApplicationContext<Context>().resources.displayMetrics.density
            val fields = bounds("worktree_form_scroll")
            assertTrue("The fields must retain at least one whole 52dp control (github=$isGithub): fields=$fields card=${bounds("worktree_new_section")} create=${bounds("worktree_create")}",
                fields.height >= 52 * density - 1)
            rule.onNodeWithTag("worktree_branch_pick").performScrollTo()
            assertInside("worktree_branch_pick", "worktree_form_scroll")
            rule.onNodeWithText("Scroll for more options ↕").assertIsDisplayed()
            rule.onNodeWithTag("worktree_branch_pick_option_source-9").performScrollTo().performClick()
            rule.onNodeWithTag("worktree_branch_pick").assertTextContains("branch-9")
            rule.onNodeWithTag("worktree_commit_pick").performScrollTo().performClick()
            rule.onNodeWithTag("worktree_branch_pick").assertDoesNotExist() // Commit selection owns the viewport in turn.
            rule.onNodeWithTag("worktree_commit_pick_option_${commits.last().id}").performScrollTo().performClick()
            rule.onNodeWithTag("worktree_branch_pick").assertExists()
            rule.onNodeWithTag("worktree_commit_pick").assertExists()
            rule.waitForIdle()
            shot()
            assertInside("worktree_create", "worktree_new_section")
            val layouts = mutableListOf<TextLayoutResult>()
            rule.onNodeWithText("Create worktree", useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            val metrics = ("github=$isGithub scale=$fontScale size=${layout.size} paragraph=${layout.multiParagraph.width}x${layout.multiParagraph.height} " +
                "widthOverflow=${layout.didOverflowWidth} heightOverflow=${layout.didOverflowHeight} " +
                "ellipsized=${layout.isLineEllipsized(0)} constraints=${layout.layoutInput.constraints}")
            assertFalse("Large-text CTA must grow/wrap without overflowing: $metrics", layout.hasVisualOverflow)
            rule.onNodeWithTag("worktree_add").performClick()
        }
    }

    @Test fun enabledGoldControlsHaveReadableForegroundsAndFortyEightDpTargetsInBothThemes() {
        val dark = mutableStateOf(true)
        var gold = Color.Unspecified
        var deep = Color.Unspecified
        var foreground = Color.Unspecified
        rule.setContent {
            OpenCodeTheme(darkTheme = dark.value) {
                gold = ChatTheme.chat.goldBright
                deep = ChatTheme.chat.goldDeep
                foreground = ChatTheme.chat.onGold
                Fixture()
            }
        }
        rule.onNodeWithTag("worktree_add").performClick()
        rule.onNodeWithTag("worktree_branch_pick").performScrollTo().performClick()
        rule.onNodeWithTag("worktree_branch_pick_option_main").performScrollTo().performClick()
        val density = ApplicationProvider.getApplicationContext<Context>().resources.displayMetrics.density
        for (isDark in listOf(true, false)) {
            rule.runOnIdle { dark.value = isDark }
            rule.waitForIdle()
            shot()
            val layouts = mutableListOf<TextLayoutResult>()
            rule.onNodeWithText("Create worktree", useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val actual = layouts.single().layoutInput.style.color
            fun contrast(a: Color, b: Color): Float = (max(a.luminance(), b.luminance()) + 0.05f) / (min(a.luminance(), b.luminance()) + 0.05f)
            assertTrue("CTA text must contrast with BOTH gold endpoints (dark=$isDark, text=$actual, gold=$gold/$deep)",
                contrast(actual, gold) >= 4.5f && contrast(actual, deep) >= 4.5f)
            rule.onNodeWithTag("worktree_actions_0").performScrollTo()
            val pixels = rule.onNodeWithTag("worktree_icon_0", useUnmergedTree = true).captureToImage().toPixelMap()
            assertTrue("Active icon must use its paired theme foreground, not fixed dark ink (dark=$isDark)",
                (0 until pixels.height).any { y -> (0 until pixels.width).any { x ->
                    val color = pixels[x, y]
                    abs(color.red - foreground.red) < 0.02f && abs(color.green - foreground.green) < 0.02f &&
                        abs(color.blue - foreground.blue) < 0.02f
                } })
            for (tag in listOf("worktree_add", "worktree_pulls", "worktree_refresh", "worktree_close", "worktree_actions_0")) {
                val box = bounds(tag)
                assertTrue("$tag needs a non-overlapping 48dp target: $box", box.width >= 48 * density - 1 && box.height >= 48 * density - 1)
            }
        }
    }

    @Test fun visibleMenusExposeMainDetailsButOnlyLinkedDeleteAndCancelNeverRemoves() {
        val opened = mutableListOf<String>()
        rule.setContent { OpenCodeTheme { Fixture(onDetails = { opened += it }) } }
        rule.onNodeWithTag("worktree_state_0", useUnmergedTree = true).assertTextContains("Main · Active")
        rule.onNodeWithTag("worktree_actions_0").assertHasClickAction().performClick()
        rule.onNodeWithTag("worktree_delete_0").assertDoesNotExist()
        assertPlatformId("worktree_details_0")
        rule.onNodeWithTag("worktree_details_0").performClick()
        rule.runOnIdle { assertEquals(listOf(root), opened) }
        rule.onNodeWithTag("worktree_actions_1").performScrollTo().performClick()
        rule.onNodeWithTag("worktree_delete_1").performClick()
        rule.onNodeWithTag("worktree_delete_cancel").performClick()
        rule.onNodeWithTag("worktree_chat_1").assertIsDisplayed()
    }

    @Test fun actualCommitPatchAndBackNavigationAreDistinctFromEmptyDetails() {
        val sha = "a".repeat(40)
        val patch = mutableStateOf<WorktreeCommitDiff?>(null)
        val dark = mutableStateOf(true)
        var expectedAdded = Color.Unspecified
        var expectedRemoved = Color.Unspecified
        val detail = WorktreeDetail(root, "main", listOf(PullGit.Commit(sha, "Known fixture", "UI test", 1L)), "")
        rule.setContent {
            OpenCodeTheme(darkTheme = dark.value) {
                expectedAdded = ChatTheme.code.diffAdded
                expectedRemoved = ChatTheme.code.diffRemoved
                WorktreeDetailsDialog(detail = detail, commit = patch.value,
                    onCommit = { patch.value = WorktreeCommitDiff(root, it,
                        "diff --git a/README.md b/README.md\n--- a/README.md\n+++ b/README.md\n@@ -1 +1 @@\n-old\n+new\n") },
                    onDismiss = { error("Back within a patch must not dismiss Details") })
            }
        }
        rule.onNodeWithTag("worktree_details_diff").assertDoesNotExist()
        rule.onNodeWithTag("worktree_details_commits").performClick()
        rule.onNodeWithTag("worktree_detail_commit_${sha.take(7)}").performScrollTo().performClick()
        rule.onNodeWithTag("worktree_details_diff").assertIsDisplayed()
        assertPlatformId("worktree_details_diff")
        // A one-file patch must still identify its file and commit, not just show anonymous +/- lines.
        rule.onNodeWithTag("diff_file_README.md").assertIsDisplayed().assertTextContains("README.md")
        rule.onNodeWithText("Known fixture").assertIsDisplayed()
        for (isDark in listOf(true, false)) {
            rule.runOnIdle { dark.value = isDark }
            rule.waitForIdle()
            for ((line, expected) in listOf("+new" to expectedAdded, "-old" to expectedRemoved)) {
                val layouts = mutableListOf<TextLayoutResult>()
                rule.onNodeWithText(line).assertIsDisplayed()
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                assertEquals("Diff text must use its readable theme role (dark=$isDark)", expected, layouts.single().layoutInput.style.color)
            }
        }
        rule.onNodeWithTag("worktree_details_back").performClick()
        rule.onNodeWithTag("worktree_details_commits").assertIsDisplayed()
    }
}
