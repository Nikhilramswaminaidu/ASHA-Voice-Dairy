package com.asha.voicediary.voice

/** Joins the text of back-to-back recognizer sessions (Google stops after each pause; we restart). */
object TranscriptJoiner {
    private val space = Regex("\\s+")

    /** Trims, collapses spaces, and drops a word repeated across the boundary ("BP 150" + "150 by 100"). */
    fun join(soFar: String, next: String): String {
        val a = soFar.trim().split(space).filter { it.isNotEmpty() }
        val b = next.trim().split(space).filter { it.isNotEmpty() }
        val skip = if (a.isNotEmpty() && b.isNotEmpty() && a.last().equals(b.first(), ignoreCase = true)) 1 else 0
        return (a + b.drop(skip)).joinToString(" ")
    }
}
