package ai.opencode.android.speech

import ai.opencode.android.client.Transcript

/**
 * What Read Aloud speaks (2026-11-30, owner). Only the reply's own words: reasoning, tool calls and
 * synthetic text the app or the agent added to a message are never read. This file has no Android
 * imports, so the rules are unit-tested on the JVM.
 */
object SpokenText {

    /** The user-facing text of a reply, marked up text turned into plain words. */
    fun fromParts(parts: List<Transcript.Part>): String =
        plain(parts.filter { it.type == "text" && !it.synthetic }.joinToString("\n") { it.text })

    /**
     * Reads the words, not the markdown around them. Links keep their label, and fenced code blocks
     * are skipped (speaking code is not useful), so a reply with code reads its explanation.
     */
    fun plain(text: String): String {
        var s = text
        s = s.replace(Regex("```[\\s\\S]*?```"), " ")
        s = s.replace(Regex("!?\\[([^\\]]*)\\]\\([^)]*\\)"), "\$1")
        s = s.replace(Regex("[*_#`>|~]"), " ")
        return s.replace(Regex("\\s+"), " ").trim()
    }
}

/** Names and sample sentences for the voices on the Voice Options page (2026-11-30, owner: creative names). */
object VoiceNames {
    private val names = listOf(
        "Amber", "Harbor", "Nova", "Willow", "Ember", "Atlas",
        "Cedar", "Lumen", "Quill", "Tide", "Sable", "Juniper",
    )

    /** One name per voice; past the list the names repeat with a number, so every square has its own. */
    fun nameFor(index: Int): String {
        val base = names[index % names.size]
        val round = index / names.size
        return if (round == 0) base else "$base ${round + 1}"
    }

    /** A short sentence unique to the name, so each voice speaks something different when tapped. */
    fun sentenceFor(name: String): String {
        val base = name.substringBefore(' ')
        val index = names.indexOf(base).coerceAtLeast(0)
        return SENTENCES[index % SENTENCES.size].replace("{name}", base)
    }

    private val SENTENCES = listOf(
        "Hello, I am {name}. This is how a reply will sound in my voice.",
        "{name} here. Let me read the next answer while you rest your eyes.",
        "Good to meet you. I am {name}, and I will keep the pace steady.",
        "Hi there, this is {name}. Long replies are easy to follow by ear.",
        "Greetings from {name}. Tap any voice to hear how it sounds.",
        "{name} speaking. Every word stays clear, even at a quick pace.",
        "Hello again. My name is {name}, and this is a short sample.",
        "This is {name}. Pick me if you like a calm, even tone.",
        "Hey, {name} here. I can read replies while you do something else.",
        "I am {name}. Here is a short line, so you can compare the voices.",
        "{name} at your service. Listen closely and see how I sound.",
        "Welcome, I am {name}. Thank you for choosing a voice for your replies.",
    )
}
