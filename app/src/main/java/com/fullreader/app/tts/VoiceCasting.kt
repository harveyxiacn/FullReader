package com.fullreader.app.tts

/**
 * Pure-Kotlin same-language voice casting: picks a TTS voice for each promoted
 * role badge from the voices that share the narrator's language/dialect.
 */
object VoiceCasting {
    /** Auditioned parts for the bundled original story only. [assign] ignores
     * unavailable, shared, reserved, network and wrong-language suggestions. */
    fun rainSceneCast(badges: List<RoleBadge>): Map<String, String> = buildMap {
        for (badge in badges) {
            when (badge.speaker) {
                "林晚" -> put(badge.roleKey, "cmn-cn-x-ssa-local")
                "陆川" -> put(badge.roleKey, "cmn-cn-x-cce-local")
            }
        }
    }

    private val engineCode = Regex("[a-z]{2,3}-[a-z]{2}-x-[a-z0-9-]+", RegexOption.IGNORE_CASE)

    /** Give opaque platform ids short, repeatable names while keeping the
     * actual ids for playback and retaining readable vendor-provided names. */
    fun labelVoices(voices: List<TtsVoice>): List<TtsVoice> {
        val numbers = mutableMapOf<Pair<String, Boolean>, Int>()
        return voices.map { voice ->
            if (!engineCode.matches(voice.name)) return@map voice
            val key = TtsVoice.localeLabel(voice.locale) to voice.isNetwork
            val number = (numbers[key] ?: 0) + 1
            numbers[key] = number
            voice.copy(name = "音色 $number")
        }
    }

    /**
     * True if [locale] names a language this casting can reason about
     * (BCP-47 / Android style: zh-CN, zh-Hans-CN, zh_HK, cmn, yue, en-US …).
     * Reusable as a list filter: `voices.filter { VoiceCasting.supports(it.locale) }`.
     */
    fun supports(locale: String): Boolean = parse(locale) != null

    fun narrator(language: String, available: List<TtsVoice>, defaultId: String?): TtsVoice? {
        val target = parse(language) ?: return available.firstOrNull { it.id == defaultId }
        return available.asSequence()
            .filter { !it.isNetwork && parse(it.locale)?.group == target.group }
            .minWithOrNull(compareBy<TtsVoice>(
                { parse(it.locale)?.region != target.region },
                { it.id != defaultId },
                { -qualityRank(it.quality) },
                { it.id },
            ))
    }

    /**
     * Returns roleKey -> voice id for every distinct role key in [badges].
     *
     * - Only voices in the narrator's language group are candidates. Chinese is
     *   split by dialect: Mandarin (zh-CN/SG/TW, zh-Hans/Hant, cmn) vs Cantonese
     *   (yue, zh-HK, zh-MO, zh-yue); other languages match by language code.
     * - The narrator's own voice and [reserved] (hand-picked) ids are never
     *   given out as an "independent" voice.
     * - Per role: matching gender > unknown-gender voice > narrator voice (if
     *   its gender doesn't contradict the role) > opposite-gender voice >
     *   narrator voice. Within a tier: offline > same region as the narrator >
     *   higher quality > id.
     * - Roles with a known gender are cast first so UNKNOWN roles can't take
     *   the only matching voice. Output depends only on the inputs' content,
     *   not on list order. Voices run out -> the narrator's voice is reused.
     */
    fun assign(
        badges: List<RoleBadge>,
        narrator: TtsVoice,
        available: List<TtsVoice>,
        reserved: Set<String>,
        previous: Map<String, String> = emptyMap(),
    ): Map<String, String> {
        val roles = badges.distinctBy { it.roleKey }.sortedWith(ROLE_ORDER)
        if (roles.isEmpty()) return emptyMap()

        val nar = parse(narrator.locale)
        val pool: List<TtsVoice> = if (nar == null) emptyList() else available
            .filter { !it.isNetwork && it.id.isNotBlank() && it.id != narrator.id && it.id !in reserved }
            .distinctBy { it.id }
            .mapNotNull { v -> parse(v.locale)?.takeIf { it.group == nar.group }?.let { v to it } }
            .sortedWith(
                compareBy<Pair<TtsVoice, Loc>>(
                    { it.first.isNetwork },
                    { it.second.region != nar.region },
                    { -qualityRank(it.first.quality) },
                    { it.first.id },
                )
            )
            .map { it.first }

        val used = HashSet<String>()
        val narGender = narrator.genderEnum
        val result = HashMap<String, String>()
        // A later gender hint or a newly promoted speaker must not change a
        // familiar voice mid-scene. Manual choices and locale changes still win.
        for (role in roles) {
            val id = previous[role.roleKey] ?: continue
            if (pool.any { it.id == id } && used.add(id)) result[role.roleKey] = id
        }

        fun take(pred: (Gender) -> Boolean): String? =
            pool.firstOrNull { it.id !in used && pred(it.genderEnum) }?.also { used += it.id }?.id

        fun cast(gender: Gender): String {
            if (gender == Gender.UNKNOWN) return take { true } ?: narrator.id
            take { it == gender }?.let { return it }
            take { it == Gender.UNKNOWN }?.let { return it }
            val narratorContradicts = narGender != Gender.UNKNOWN && narGender != gender
            if (!narratorContradicts) return narrator.id
            return take { true } ?: narrator.id
        }

        // Known genders first (in role-key order), then unknowns.
        for (b in roles.filter { it.gender != Gender.UNKNOWN } + roles.filter { it.gender == Gender.UNKNOWN }) {
            result.getOrPut(b.roleKey) { cast(b.gender) }
        }
        return LinkedHashMap<String, String>().also { out -> roles.forEach { out[it.roleKey] = result.getValue(it.roleKey) } }
    }

    // --- internals ---------------------------------------------------------

    private class Loc(val group: String, val region: String)

    private val ROLE_ORDER = compareBy<RoleBadge>(
        { Regex("""R(\d+)""").matchEntire(it.roleKey)?.groupValues?.get(1)?.toIntOrNull() ?: Int.MAX_VALUE },
        { it.roleKey },
    )

    private fun qualityRank(q: String): Int = when (q) {
        "very_high" -> 3
        "high" -> 2
        "normal" -> 1
        "low" -> 0
        else -> 1
    }

    private fun parse(raw: String): Loc? {
        val tokens = raw.trim().lowercase().replace('_', '-').split('-')
            .map { it.trim('#') }.filter { it.isNotEmpty() }
        val lang = tokens.firstOrNull() ?: return null
        if (lang.length !in 2..3 || !lang.all { it in 'a'..'z' }) return null
        val rest = tokens.drop(1)
        var region = rest.firstOrNull {
            (it.length == 2 && it.all { c -> c in 'a'..'z' }) || (it.length == 3 && it.all { c -> c in '0'..'9' })
        }?.uppercase().orEmpty()

        val group = when {
            lang == "yue" -> "yue"
            lang == "cmn" -> "cmn"
            lang == "zh" -> if ("yue" in rest || region == "HK" || region == "MO") "yue" else "cmn"
            else -> lang
        }
        if (region.isEmpty()) {
            region = when (group) {
                "yue" -> "HK"
                "cmn" -> if ("hant" in rest) "TW" else "CN"
                else -> ""
            }
        }
        return Loc(group, region)
    }
}
