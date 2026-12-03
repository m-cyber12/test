package ai.opencode.android.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 2026-12-02 (owner, item 9): the arithmetic behind the capsule's flight from the chat into the input. The layer
 * itself is Compose and is checked on the device; these tests pin the numbers it uses.
 */
class PromptFlightMathTest {

    @Test
    fun the_capsule_is_fully_opaque_until_the_fade_starts() {
        assertEquals(1f, PromptFlightMath.fade(0f), 0.0001f)
        assertEquals(1f, PromptFlightMath.fade(0.5f), 0.0001f)
        assertEquals(1f, PromptFlightMath.fade(PromptFlightMath.FADE_FROM), 0.0001f)
    }

    @Test
    fun the_capsule_is_gone_when_it_lands() {
        assertEquals(0f, PromptFlightMath.fade(1f), 0.0001f)
    }

    @Test
    fun the_fade_is_linear_between_its_start_and_the_landing() {
        val midway = (PromptFlightMath.FADE_FROM + 1f) / 2f
        assertEquals(0.5f, PromptFlightMath.fade(midway), 0.0001f)
    }

    @Test
    fun progress_outside_zero_to_one_is_clamped() {
        assertEquals(1f, PromptFlightMath.fade(-1f), 0.0001f)
        assertEquals(0f, PromptFlightMath.fade(2f), 0.0001f)
        assertEquals(10f, PromptFlightMath.lerp(10f, 50f, -3f), 0.0001f)
        assertEquals(50f, PromptFlightMath.lerp(10f, 50f, 3f), 0.0001f)
    }

    @Test
    fun lerp_runs_from_the_start_value_to_the_target_value() {
        assertEquals(100f, PromptFlightMath.lerp(100f, 300f, 0f), 0.0001f)
        assertEquals(200f, PromptFlightMath.lerp(100f, 300f, 0.5f), 0.0001f)
        assertEquals(300f, PromptFlightMath.lerp(100f, 300f, 1f), 0.0001f)
    }

    @Test
    fun the_flight_lasts_a_short_fixed_time() {
        assertEquals(460, PromptFlightMath.DURATION_MS)
    }
}
