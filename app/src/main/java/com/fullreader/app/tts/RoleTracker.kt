package com.fullreader.app.tts

/**
 * Assigns named speakers to distinct "role" voice keys so recurring characters
 * keep one voice across the book, while one-off attribution (a walk-on name in
 * a single line) doesn't eat a role slot.
 *
 * A speaker is promoted to a persistent role once they have either spoken
 * [promoteThreshold] dialogue characters (about one solid paragraph of speech)
 * or been attributed [promoteLines] nonblank lines, so a recurring character
 * who only ever says short lines still earns a stable voice. Below that they
 * keep their current role or fall back to the narrator's voice.
 *
 * Also infers each promoted speaker's [Gender] from the pronouns/appellations
 * that show up in the narration around their lines, so the reading service
 * can auto-pick a male/female voice instead of always defaulting to one. A
 * single line of context is noisy (他/她 typos, quoted dialogue mentioning
 * other characters, …), so votes accumulate across the whole book rather
 * than being decided from one sighting.
 */
class RoleTracker(private val maxRoles: Int = 4) {

    private val roles = HashMap<String, String>()          // speaker -> role key
    private val pending = HashMap<String, Int>()           // speaker -> char count
    private val pendingLines = HashMap<String, Int>()      // speaker -> nonblank line count
    private val lineCounts = HashMap<String, Int>()        // speaker -> promoted-line count
    private val genderVotes = HashMap<String, IntArray>()  // speaker -> [femaleVotes, maleVotes]
    private var freeSlot = 0
    private val recentTurns = ArrayDeque<String>(3)
    private var inferredTurns = 0
    // Keep only one marker per cast member. Regenerating the same cue (e.g.
    // after a pause or mode switch) must never turn it into a repeat.
    private val firstCues = mutableMapOf<String, Pair<Int, Int>>()
    private var currentBook: String? = null
    private val analyzedTurns = linkedMapOf<Int, Turn>()

    internal data class Turn(
        val speaker: String?,
        val role: String,
        val recent: List<String>,
        val inferred: Int,
    )

    /** Rebuilding a paused paragraph is not another line of dialogue. Keep
     * nearby casting decisions and inference context without indexing a book. */
    internal fun resolveTurn(
        source: String,
        start: Int,
        line: DialogueSplitter.Segment,
        standalone: Boolean,
        narration: String,
    ): Turn {
        if (currentBook !== source) {
            currentBook = source
            analyzedTurns.clear()
        }
        analyzedTurns[start]?.let { turn ->
            recentTurns.clear()
            recentTurns.addAll(turn.recent)
            inferredTurns = turn.inferred
            return turn
        }
        val speaker = speakerForTurn(line.speaker, standalone)
        val role = roleFor(speaker, line.text.length, if (line.speaker != null) narration else "")
        val turn = Turn(speaker, role, recentTurns.toList(), inferredTurns)
        analyzedTurns[start] = turn
        if (analyzedTurns.size > 96) analyzedTurns.remove(analyzedTurns.keys.first())
        return turn
    }

    fun isRepeatCue(role: String, chapter: Int, start: Int): Boolean {
        val first = firstCues[role]
        if (first != null && first.first == chapter && first.second < start) return true
        firstCues[role] = chapter to start
        return false
    }

    fun endExchange() {
        recentTurns.clear()
        inferredTurns = 0
    }

    /** Infer at most two standalone replies after a named A–B–A exchange. */
    fun speakerForTurn(named: String?, standalone: Boolean): String? {
        val speaker = when {
            named != null -> { inferredTurns = 0; named }
            standalone && inferredTurns < 2 && recentTurns.size == 3 &&
                recentTurns[0] == recentTurns[2] && recentTurns[1] != recentTurns[2] -> {
                inferredTurns++
                recentTurns[1]
            }
            else -> { endExchange(); return null }
        }
        if (recentTurns.size == 3) recentTurns.removeFirst()
        recentTurns.addLast(speaker)
        return speaker
    }

    /**
     * Returns the role key for [speaker] (or [NARRATOR] if speaker is null).
     * [chars] is the length of this line's quoted text, accumulated toward the
     * promotion threshold. Lines with [chars] <= 0 are blank and don't count
     * toward the recurring-line promotion.
     */
    fun roleFor(speaker: String?, chars: Int): String = roleFor(speaker, chars, context = "")

    /**
     * Same as [roleFor], but also feeds [context] — the narration surrounding
     * this line — to gender inference for [speaker].
     */
    fun roleFor(speaker: String?, chars: Int, context: String): String {
        if (speaker == null || chars <= 0) return NARRATOR
        if (context.isNotEmpty()) voteGender(speaker, context)

        roles[speaker]?.let {
            lineCounts[it] = (lineCounts[it] ?: 0) + 1
            return it
        }

        if (freeSlot >= maxRoles) return NARRATOR
        val acc = (pending[speaker] ?: 0) + chars
        val lines = (pendingLines[speaker] ?: 0) + 1
        pending[speaker] = acc
        pendingLines[speaker] = lines
        if (acc >= promoteThreshold || lines >= promoteLines) {
            val key = "R$freeSlot"
            freeSlot++
            roles[speaker] = key
            // Earlier (still-narrated) lines by this speaker count too, plus this one.
            lineCounts[key] = lines
            pending.remove(speaker)
            pendingLines.remove(speaker)
            return key
        }
        // Not promoted yet — a walk-on, or a lead who hasn't talked enough.
        return NARRATOR
    }

    /** Total number of distinct role keys assigned so far. */
    val roleCount: Int get() = freeSlot

    val promotedSpeakers: Map<String, String> get() = roles

    /**
     * One [RoleBadge] per promoted speaker, ordered by role key (R0, R1, …),
     * for a "who's talking" summary in the UI.
     */
    val badges: List<RoleBadge>
        get() = roles.entries
            .sortedBy { it.value }
            .map { (speaker, key) ->
                RoleBadge(
                    roleKey = key,
                    speaker = speaker,
                    gender = genderOf(speaker),
                    lineCount = lineCounts[key] ?: 0,
                )
            }

    /**
     * Inferred gender for [speaker], from accumulated pronoun/appellation
     * votes across the book. [Gender.UNKNOWN] until any signal is seen.
     */
    fun genderOf(speaker: String?): Gender {
        if (speaker == null) return Gender.UNKNOWN
        val votes = genderVotes[speaker] ?: return Gender.UNKNOWN
        val (female, male) = votes[0] to votes[1]
        return when {
            female == 0 && male == 0 -> Gender.UNKNOWN
            female > male -> Gender.FEMALE
            male > female -> Gender.MALE
            else -> Gender.UNKNOWN
        }
    }

    /**
     * Scans [context] for gendered pronouns/appellations near [speaker]'s
     * name and adds votes for them. 她-family words are strong female
     * signals (worth [FEMALE_WEIGHT]); 他 is also Chinese's generic/unknown
     * pronoun (used for mixed groups, unknown-gender referents, animals…),
     * so it's a weaker male signal (worth [MALE_WEIGHT]) — otherwise a book
     * narrated mostly in 他 would mislabel every female lead.
     *
     * [context] is not required to contain [speaker]'s name: it is the very
     * narration that attributed this line to them, so it is about them by
     * construction, and the most useful lines are exactly the ones that use a
     * pronoun *instead of* the name (「她转过身来」). Requiring the name here
     * silently discarded that majority case. Occasional misattribution is
     * absorbed by tallying votes across the whole book instead of deciding
     * from a single sighting.
     */
    private fun voteGender(speaker: String, context: String) {
        var female = 0
        var male = 0
        for (word in femaleWords) if (context.contains(word)) female++
        for (word in maleWords) if (context.contains(word)) male++
        if (female == 0 && male == 0) return
        val votes = genderVotes.getOrPut(speaker) { IntArray(2) }
        votes[0] += female * FEMALE_WEIGHT
        votes[1] += male * MALE_WEIGHT
    }

    /** Speaker -> role key, for persisting across app restarts / sessions. */
    fun snapshot(): Map<String, String> = HashMap(roles)

    /** Cast recurring speakers in the upcoming scene before their first audible line. */
    fun prepareScene(text: String, from: Int) {
        if (freeSlot >= maxRoles || from !in text.indices) return
        val scout = RoleTracker(maxRoles)
        scout.restore(snapshot())
        val scene = text.substring(from, minOf(text.length, from + 8_000))
        for (paragraph in scene.lineSequence()) {
            for (line in DialogueSplitter.split(paragraph)) {
                if (line.isDialogue) scout.roleFor(line.speaker, line.text.length)
            }
            if (scout.roleCount >= maxRoles) break
        }
        restore(scout.snapshot())
    }

    /**
     * Restores speaker -> role key assignments (e.g. resuming playback
     * mid-book) so recurring speakers keep the same voice they had last
     * time instead of being re-numbered from R0. [freeSlot] is advanced
     * past the highest restored role index so new speakers don't collide
     * with restored ones.
     */
    fun restore(map: Map<String, String>) {
        roles.clear()
        roles.putAll(map.filterValues { key -> key.removePrefix("R").toIntOrNull() in 0 until maxRoles })
        var maxIndex = -1
        for (key in roles.values) {
            key.removePrefix("R").toIntOrNull()?.let { if (it > maxIndex) maxIndex = it }
        }
        freeSlot = maxIndex + 1
    }

    companion object {
        const val NARRATOR = "NARRATOR"

        /** Dialogue chars before a speaker gets a dedicated role voice. */
        const val promoteThreshold = 140

        /** Nonblank attributed lines before a speaker gets a role, however short. */
        const val promoteLines = 2

        private const val FEMALE_WEIGHT = 2
        private const val MALE_WEIGHT = 1

        private val femaleWords = listOf(
            "她", "姑娘", "女人", "小姐", "妹妹", "姐姐", "母亲", "妈妈", "夫人", "女子", "少女", "娘",
        )
        private val maleWords = listOf(
            "他", "少年", "男人", "公子", "先生", "弟弟", "哥哥", "父亲", "爸爸", "男子", "汉子", "大爷",
        )
    }
}
