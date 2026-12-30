package ai.opencode.android.ui

import ai.opencode.android.ui.onboarding.PermissionOnboardingScreen
import ai.opencode.android.ui.settings.PermissionToolRow
import ai.opencode.android.ui.theme.OpenCodeTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Deterministic rendering/interaction gates. No provider, network or permission-policy writes. */
@RunWith(AndroidJUnit4::class)
class PermissionChoicesTest {
    @get:Rule val rule = createComposeRule()

    private fun shot(name: String) {
        val context: Context = ApplicationProvider.getApplicationContext()
        assertTrue(writeScreenshot(File(context.filesDir, "screenshots/permissions"), name) {
            rule.onRoot().captureToImage()
        } > 1000)
    }

    private fun assertDenyIsRed(key: String) {
        val pixels = rule.onNodeWithTag("policy_${key}_deny").captureToImage().toPixelMap()
        val density = ApplicationProvider.getApplicationContext<Context>().resources.displayMetrics.density
        // Sample the filled circle away from its white cross and anti-aliased edge.
        val fill = pixels[(12 * density).toInt(), (24 * density).toInt()]
        assertTrue("Deny must be red, not a dynamic pastel: $fill",
            fill.red > 0.75f && fill.green < 0.35f && fill.blue < 0.35f)
    }

    @Test fun settingsChoicesHaveAccessibleNamesAndAnimateTheSelectedLabel() {
        val selected = mutableStateOf("ask")
        val calls = mutableListOf<String>()
        rule.setContent {
            OpenCodeTheme {
                Box(Modifier.width(280.dp)) {
                    PermissionToolRow("Shell commands", selected.value, onPolicy = { _, _ -> error("Wrong callback") },
                        onBashPolicy = { calls += it; selected.value = it }, key = "bash")
                }
            }
        }
        rule.onNodeWithTag("policy_bash_ask").assertIsSelected()
        for ((value, label) in listOf("ask" to "Ask", "allow" to "Allow", "deny" to "Deny")) {
            rule.onNodeWithTag("policy_bash_$value").assertContentDescriptionEquals("Shell commands: $label")
        }
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("policy_bash_deny").performClick()
        rule.mainClock.advanceTimeBy(64)
        val during = rule.onNodeWithTag("policy_bash_deny").fetchSemanticsNode().boundsInRoot.width
        rule.mainClock.advanceTimeBy(400)
        val after = rule.onNodeWithTag("policy_bash_deny").fetchSemanticsNode().boundsInRoot.width
        assertTrue("Selected label must expand, not jump: $during -> $after", after > during)
        rule.onNodeWithTag("policy_bash_deny").assertIsSelected()
        assertEquals(listOf("deny"), calls)
        rule.mainClock.autoAdvance = true
        assertDenyIsRed("bash")
        shot("settings-deny.png")
        rule.onNodeWithTag("policy_bash_allow").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("policy_bash_allow").assertIsSelected()
        assertEquals(listOf("deny", "allow"), calls)
        shot("settings-allow.png")
    }

    @Test fun pendingChoicesCannotSubmitAnotherPolicyWrite() {
        rule.setContent {
            OpenCodeTheme {
                PermissionToolRow("Edit files", "ask", pending = true,
                    onPolicy = { _, _ -> error("Pending choice was submitted") },
                    onBashPolicy = { error("Wrong callback") }, key = "edit")
            }
        }
        for (value in listOf("ask", "allow", "deny")) {
            rule.onNodeWithTag("policy_edit_$value").assertIsNotEnabled()
        }
        rule.onNodeWithTag("policy_edit_ask").assertIsSelected()
    }

    @Test fun compactLargeTextRetainsWholeControlsAndTouchTargetsInBothThemes() {
        val dark = mutableStateOf(true)
        val selected = mutableStateOf("allow")
        rule.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, 1.8f)) {
                OpenCodeTheme(darkTheme = dark.value) {
                    Box(Modifier.width(260.dp)) {
                        PermissionToolRow("Work outside the project folder", selected.value,
                            onPolicy = { _, value -> selected.value = value }, onBashPolicy = {}, key = "external_directory")
                    }
                }
            }
        }
        for (isDark in listOf(true, false)) {
            rule.runOnIdle { dark.value = isDark; selected.value = "allow" }
            rule.waitForIdle()
            val boxes = listOf("ask", "allow", "deny").map {
                rule.onNodeWithTag("policy_external_directory_$it").fetchSemanticsNode().boundsInRoot
            }
            val density = ApplicationProvider.getApplicationContext<Context>().resources.displayMetrics.density
            boxes.forEach { assertTrue("Target smaller than 48dp: $it", it.width >= 47.5f * density && it.height >= 47.5f * density) }
            for (i in boxes.indices) for (j in i + 1 until boxes.size) {
                assertTrue("Permission targets overlap", !boxes[i].overlaps(boxes[j]))
            }
            rule.onNodeWithTag("policy_external_directory_allow").assertIsSelected()
            rule.onNodeWithTag("policy_external_directory_deny").performClick()
            rule.waitForIdle()
            rule.onNodeWithTag("policy_external_directory_deny").assertIsSelected()
            assertDenyIsRed("external_directory")
            shot("large-text-${if (isDark) "dark" else "light"}.png")
        }
    }

    @Test fun onboardingUsesTheSameChoicesAndPreservesPolicyCallbacks() {
        val policy = mutableStateOf(mapOf("bash" to "ask"))
        rule.setContent {
            OpenCodeTheme {
                PermissionOnboardingScreen(policy.value,
                    onPolicy = { key, value -> policy.value = policy.value + (key to value) },
                    onBashPolicy = { policy.value = policy.value + ("bash" to it) }, onNext = {})
            }
        }
        rule.onNodeWithTag("policy_bash_ask").assertIsSelected()
        rule.onNodeWithTag("policy_bash_deny").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("policy_bash_deny").assertIsSelected()
        assertEquals("deny", policy.value["bash"])
        assertDenyIsRed("bash")
        shot("onboarding-deny.png")
    }
}
