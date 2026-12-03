package ai.opencode.android.speech

/**
 * Which voices the Voice Options page shows (2026-12-01, owner: three male and three female voices are enough).
 *
 * The engine does not report a voice's gender, but its name often does (Google's voices read like
 * "en-us-x-sfg#female_1-local"). A voice whose name says nothing is never called male or female. When the
 * engine labels too few voices, the rest of the cast is filled from the unlabelled ones, so the page is never empty.
 */
object VoiceCast {
    enum class Gender { Male, Female }

    /** The voice on the page: the engine voice and its gender, when the name tells it. */
    data class Pick<T>(val voice: T, val gender: Gender?)

    /** How many voices of each gender the page aims for. */
    const val PER_GENDER = 3

    /** "female" is checked first, because it contains "male". */
    fun genderOf(voiceName: String): Gender? {
        val name = voiceName.lowercase()
        return when {
            name.contains("female") -> Gender.Female
            name.contains("male") -> Gender.Male
            else -> null
        }
    }

    /**
     * The cast in display order: male voices, then female voices, then any fill. The input order (offline voices
     * first) is kept inside each group.
     */
    /**
     * 2026-12-03 (owner, item 9): the pitch of the voice at [index] in the cast. The engine's own voices can share one
     * sound, so each card also carries a distinct pitch; six cards get six different pitches.
     */
    fun pitchFor(index: Int): Float = PITCHES[index.mod(PITCHES.size)]

    private val PITCHES = floatArrayOf(1.0f, 0.8f, 1.2f, 0.9f, 1.12f, 0.72f)

    fun <T> pick(voices: List<T>, nameOf: (T) -> String): List<Pick<T>> {
        val males = voices.filter { genderOf(nameOf(it)) == Gender.Male }.take(PER_GENDER)
        val females = voices.filter { genderOf(nameOf(it)) == Gender.Female }.take(PER_GENDER)
        val fillCount = (PER_GENDER * 2 - males.size - females.size).coerceAtLeast(0)
        val fill = voices.filter { genderOf(nameOf(it)) == null }.take(fillCount)
        return males.map { Pick(it, Gender.Male) } +
            females.map { Pick(it, Gender.Female) } +
            fill.map { Pick(it, null) }
    }
}
