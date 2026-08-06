package com.fullreader.app.tts

/**
 * Assigns named speakers to distinct "role" voice keys so recurring characters
 * keep one voice across the book, while one-off attribution (a walk-on name in
 * a single line) doesn't eat a role slot.
 *
 * A speaker is promoted to a persistent role only after [promoteThreshold]
 * dialogue characters (about one solid paragraph of speech). Below that they
 * keep their current role or fall back to the narrator's voice.
 */
class RoleTracker(private val maxRoles: Int = 4) {

    private val roles = HashMap<String, String>()          // speaker -> role key
    private val pending = HashMap<String, Int>()           // speaker -> char count
    private var freeSlot = 0

    /**
     * Returns the role key for [speaker] (or [NARRATOR] if speaker is null).
     * [chars] is the length of this line's quoted text, accumulated toward the
     * promotion threshold.
     */
    fun roleFor(speaker: String?, chars: Int): String {
        if (speaker == null) return NARRATOR
        roles[speaker]?.let { return it }

        val acc = (pending[speaker] ?: 0) + chars
        pending[speaker] = acc
        if (acc >= promoteThreshold && freeSlot < maxRoles) {
            val key = "R$freeSlot"
            freeSlot++
            roles[speaker] = key
            return key
        }
        // Not promoted yet — a walk-on, or a lead who hasn't talked enough.
        return NARRATOR
    }

    /** Total number of distinct role keys assigned so far. */
    val roleCount: Int get() = freeSlot

    val promotedSpeakers: Map<String, String> get() = roles

    companion object {
        const val NARRATOR = "NARRATOR"

        /** Dialogue chars before a speaker gets a dedicated role voice. */
        const val promoteThreshold = 140
    }
}
