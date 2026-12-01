package ai.opencode.android.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceCastTest {

    @Test
    fun a_name_that_says_female_is_female_even_though_it_contains_male() {
        assertEquals(VoiceCast.Gender.Female, VoiceCast.genderOf("en-us-x-sfg#female_1-local"))
        assertEquals(VoiceCast.Gender.Male, VoiceCast.genderOf("en-us-x-iom#male_2-local"))
        assertNull(VoiceCast.genderOf("en-gb-x-rjs-network"))
    }

    @Test
    fun the_cast_is_three_male_then_three_female() {
        val names = listOf(
            "a#female_1", "b#male_1", "c#female_2", "d#male_2", "e#female_3",
            "f#male_3", "g#male_4", "h#female_4",
        )
        val cast = VoiceCast.pick(names) { it }
        assertEquals(listOf("b#male_1", "d#male_2", "f#male_3", "a#female_1", "c#female_2", "e#female_3"), cast.map { it.voice })
        assertEquals(listOf(VoiceCast.Gender.Male, VoiceCast.Gender.Male, VoiceCast.Gender.Male), cast.take(3).map { it.gender })
    }

    @Test
    fun an_engine_that_names_no_gender_still_gets_a_full_page_without_labels() {
        val names = (1..10).map { "voice-$it" }
        val cast = VoiceCast.pick(names) { it }
        assertEquals(6, cast.size)
        assertEquals(names.take(6), cast.map { it.voice })
        assertEquals(true, cast.all { it.gender == null })
    }

    @Test
    fun a_short_gender_is_made_up_from_unlabelled_voices() {
        val names = listOf("x#male_1", "y", "z", "w")
        val cast = VoiceCast.pick(names) { it }
        assertEquals(listOf("x#male_1", "y", "z", "w"), cast.map { it.voice })
        assertEquals(listOf(VoiceCast.Gender.Male, null, null, null), cast.map { it.gender })
    }
}
