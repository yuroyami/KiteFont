package io.github.yuroyami.kitefont

/**
 * The substitution half of OpenType shaping: the `GSUB` table (OpenType 1.9, "GSUB: Glyph
 * Substitution Table").
 *
 * [substitute] runs a sequence of glyphs through the lookups of the features a shaper asks
 * for, the way HarfBuzz runs them: the script and language of the text pick a language
 * system, each stage of features applies its lookups in LookupList order, and a lookup flag
 * skips the glyphs its GDEF class excludes. Every lookup type reads: single (1),
 * multiple (2), alternate (3), ligature (4), context (5), chained context (6), extension (7)
 * and reverse chained context (8). A context lookup applies its nested lookups at the glyphs
 * it matched.
 *
 * [single] and [ligatures] read one feature on its own, for a caller that wants one glyph.
 */
@KiteFontEngineApi
public class OpenTypeGsub private constructor(
    private val planner: LayoutPlanner,
    private val lookups: List<Lookup?>,
    private val gdef: Gdef,
) {
    /** A ligature rule: [rest] are the 2nd..nth component glyph ids, [lig] the result. */
    public class LigRule internal constructor(public val rest: IntArray, public val lig: Int)

    /** The single-substitution glyph for [gid] under [feature], or null. */
    public fun single(feature: String, gid: Int): Int? {
        for (lookup in lookupsOf(feature)) {
            for (st in lookup.subtables) if (st is SingleSubst) st.substitute(gid)?.let { return it }
        }
        return null
    }

    /** Ligature rules whose first component is [firstGid] under [feature], longest first. */
    public fun ligatures(feature: String, firstGid: Int): List<LigRule>? {
        val out = ArrayList<LigRule>()
        for (lookup in lookupsOf(feature)) {
            for (st in lookup.subtables) if (st is LigatureSubst) st.rulesFor(firstGid)?.let { out.addAll(it) }
        }
        return out.takeIf { it.isNotEmpty() }?.sortedByDescending { it.rest.size }
    }

    public val hasArabicJoining: Boolean
        get() = planner.hasFeature { it == "init" || it == "medi" || it == "fina" }

    /** True when the table has a script record tagged [tag], such as `arab` or `dev2`. */
    public fun hasScript(tag: String): Boolean = planner.hasScript(tag)

    /** True when a text of [script] and [language] can take the feature [tag]. */
    internal fun hasFeature(tag: String, script: String, language: String?): Boolean = planner.featuresOf(script, language).any { it.tag == tag }

    /** The tag of the feature that a text of [script] and [language] always takes, or null. */
    internal fun requiredFeature(script: String, language: String?): String? = planner.requiredOf(script, language)?.tag

    /** The lookups of every feature record tagged [tag], whatever its script, in LookupList order. */
    private fun lookupsOf(tag: String): List<Lookup> = planner.lookupsOf(tag).mapNotNull { lookups.getOrNull(it) }

    /**
     * Substitutes [glyphs] in place. [script] and [language] are OpenType tags, such as
     * `arab` and `URD `; a script the font lacks falls back to `DFLT`, `dflt` and `latn`, and
     * a language it lacks falls back to the default language system. Each list of [stages]
     * applies before the next, its lookups in LookupList order.
     *
     * A feature in [positional] applies only to the glyphs whose [GsubGlyph.features] name
     * it, as the joining forms of Arabic do. Every other feature applies to every glyph. A
     * lookup whose features are all in [perSyllable] matches only inside the
     * [GsubGlyph.syllable] of the glyph it starts at, as HarfBuzz constrains the features of an
     * Indic syllable.
     *
     * The feature that a font requires for a language reaches every glyph. It applies in the stage that has its tag, or else
     * in the first one.
     *
     * Matching passes over a [GsubGlyph.ignorable] glyph that does not match, as HarfBuzz
     * does, with two exceptions for the joiners. Inside the input, a ZWNJ never passes, and a
     * ZWJ does not pass for a lookup that a feature in [manualZwj] references. Before or after
     * the input, a ZWJ always passes, and a ZWNJ passes unless a feature in [manualZwnj]
     * references the lookup.
     */
    public fun substitute(
        glyphs: MutableList<GsubGlyph>,
        script: String,
        language: String?,
        stages: List<List<String>>,
        positional: Set<String> = emptySet(),
        perSyllable: Set<String> = emptySet(),
        manualZwj: Set<String> = emptySet(),
        manualZwnj: Set<String> = emptySet(),
        budget: Budget = Budget(glyphs.size),
    ): Unit = substitute(glyphs, script, language, stages, positional, perSyllable, manualZwj, manualZwnj, budget, required = true)

    /** The other [substitute]. Without [required], a required feature whose tag is in none of [stages] does not apply. */
    internal fun substitute(
        glyphs: MutableList<GsubGlyph>, script: String, language: String?, stages: List<List<String>>, positional: Set<String>,
        perSyllable: Set<String>, manualZwj: Set<String>, manualZwnj: Set<String>, budget: Budget, required: Boolean,
    ) {
        for (step in plans.getOrMake(PlanKey(script, language, stages, required)) { plan(script, language, stages, required) }.orEmpty()) {
            val tags = step.tags
            val global = tags.any { it !in positional }
            val applies: (GsubGlyph) -> Boolean =
                if (global) { _ -> true } else { g -> g.features.any { it in tags } }
            Applier(glyphs, applies, tags.all { it in perSyllable }, tags.none { it in manualZwj }, tags.none { it in manualZwnj }, budget).run(step.lookup)
        }
    }

    private data class PlanKey(val script: String, val language: String?, val stages: List<List<String>>, val required: Boolean)

    /** A lookup and the features of its stage that ask for it. */
    private class Step(val lookup: Lookup, val tags: Set<String>)

    private val plans = BoundedCache<PlanKey, List<Step>>()

    /** The lookups of [stages] in the order they run. */
    private fun plan(script: String, language: String?, stages: List<List<String>>, anyRequired: Boolean): List<Step> {
        val active = planner.optionalOf(script, language).associateBy { it.tag }
        val required = planner.requiredOf(script, language)
        val requiredStage = if (required == null) -1 else stages.indexOfFirst { required.tag in it }.let { if (it < 0 && anyRequired) 0 else it }
        return stages.withIndex().flatMap { (k, stage) ->
            // lookup index -> the features of this stage that reference it
            val tags = HashMap<Int, MutableSet<String>>()
            for (tag in stage) for (li in active[tag]?.lookups ?: continue) tags.getOrPut(li) { HashSet() } += tag
            if (k == requiredStage) for (li in required!!.lookups) tags.getOrPut(li) { HashSet() } += REQUIRED
            tags.keys.sorted().mapNotNull { li -> lookups.getOrNull(li)?.let { Step(it, tags.getValue(li)) } }
        }
    }

    /**
     * True when a lookup of [feature] for [script] would substitute exactly [gids], as
     * HarfBuzz's Indic shaper asks the font whether a consonant takes a below-base form. With
     * [zeroContext], a chained rule counts only when it needs no glyphs before or after its
     * input; without it, the rule counts whatever glyphs it needs around the input.
     */
    public fun wouldSubstitute(feature: String, script: String, language: String?, gids: IntArray, zeroContext: Boolean = true): Boolean =
        wouldSubstitute(feature, script, language, gids, zeroContext, Budget(gids.size))

    internal fun wouldSubstitute(feature: String, script: String, language: String?, gids: IntArray, zeroContext: Boolean, budget: Budget): Boolean {
        if (gids.isEmpty()) return false
        val indices = planner.featuresOf(script, language).filter { it.tag == feature }.flatMap { it.lookups.asList() }.distinct()
        for (li in indices) {
            val lookup = lookups.getOrNull(li) ?: continue
            for (st in lookup.subtables) {
                budget.work -= 1 + rulesFor(st, gids[0])
                if (budget.work < 0) return false
                if (wouldApply(st, gids, zeroContext)) return true
            }
        }
        return false
    }

    /** How many rules [st] can try at the glyph [gid]. */
    private fun rulesFor(st: Subtable, gid: Int): Int = when (st) {
        is LigatureSubst -> st.rulesFor(gid)?.size
        is ContextSubst.Glyphs -> st.ruleSets.getOrNull(st.coverage.indexOf(gid))?.size
        is ContextSubst.Classes -> st.ruleSets.getOrNull(st.classes.classOf(gid))?.size
        is ChainSubst.Glyphs -> st.ruleSets.getOrNull(st.coverage.indexOf(gid))?.size
        is ChainSubst.Classes -> st.ruleSets.getOrNull(st.input.classOf(gid))?.size
        else -> 0
    } ?: 0

    /**
     * The form of [gid] that the feature `locl` gives a text of [script] and [language], both OpenType tags, for a
     * glyph that is shaped on its own, such as an ideograph. Null when the font has no rules of its own for that
     * language, or none that changes the glyph into one other glyph.
     */
    public fun localForm(gid: Int, script: String, language: String): Int? {
        if (!planner.hasLanguage(script, language)) return null
        val glyphs = mutableListOf(GsubGlyph(gid, 0))
        substitute(glyphs, script, language, LOCAL_FORMS, emptySet(), emptySet(), emptySet(), emptySet(), Budget(1), required = false)
        return glyphs.singleOrNull()?.gid?.takeIf { it != gid }
    }

    private fun wouldApply(st: Subtable, gids: IntArray, zeroContext: Boolean): Boolean {
        val first = gids[0]
        val rest = gids.copyOfRange(1, gids.size)
        return when (st) {
            is SingleSubst -> gids.size == 1 && st.substitute(first) != null
            is MultipleSubst -> gids.size == 1 && st.sequence(first) != null
            is AlternateSubst -> gids.size == 1 && st.alternates(first) != null
            is LigatureSubst -> st.rulesFor(first)?.any { it.rest.contentEquals(rest) } == true
            is ContextSubst.Glyphs -> st.coverage.indexOf(first).let { i -> i >= 0 && st.ruleSets.getOrNull(i)?.any { it.input.contentEquals(rest) } == true }
            is ContextSubst.Classes -> st.coverage.indexOf(first) >= 0 &&
                st.ruleSets.getOrNull(st.classes.classOf(first))?.any { r -> r.input.size == rest.size && r.input.indices.all { r.input[it] == st.classes.classOf(rest[it]) } } == true
            is ContextSubst.Coverages -> st.coverages.size == gids.size && gids.indices.all { st.coverages[it].indexOf(gids[it]) >= 0 }
            is ChainSubst.Glyphs -> st.coverage.indexOf(first).let { i ->
                i >= 0 && st.ruleSets.getOrNull(i)?.any { (!zeroContext || it.backtrack.isEmpty() && it.lookahead.isEmpty()) && it.input.contentEquals(rest) } == true
            }
            is ChainSubst.Classes -> st.coverage.indexOf(first) >= 0 &&
                st.ruleSets.getOrNull(st.input.classOf(first))?.any { r ->
                    (!zeroContext || r.backtrack.isEmpty() && r.lookahead.isEmpty()) &&
                        r.input.size == rest.size && r.input.indices.all { r.input[it] == st.input.classOf(rest[it]) }
                } == true
            is ChainSubst.Coverages -> (!zeroContext || st.backtrack.isEmpty() && st.lookahead.isEmpty()) && st.input.size == gids.size &&
                gids.indices.all { st.input[it].indexOf(gids[it]) >= 0 }
            is ReverseChainSubst -> gids.size == 1 && st.coverage.indexOf(first) >= 0
        }
    }

    /* ─── Applying lookups ─────────────────────────────────────────────────── */

    /**
     * What the glyphs of one run may spend, as HarfBuzz limits a buffer with HB_BUFFER_MAX_OPS_FACTOR
     * and HB_BUFFER_MAX_LEN_FACTOR. All [substitute] calls of a run share one. Once spent, nothing more
     * applies.
     */
    public class Budget(length: Int) {
        internal var ops: Long = maxOf(length.toLong() * 1024, 16_384L)

        /** For the work of looking for matches. */
        internal var work: Long = maxOf(length.toLong() * 16_384, 1_048_576L)
        internal val maxLength: Int = maxOf(length.toLong() * 64, 16_384L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

        /** The last ligature id, so that every ligature of the run has its own. */
        internal var ligatures: Int = 0
    }

    /**
     * One pass of lookups over [glyphs], where [applies] tells which glyphs the features of the
     * pass reach. [autoZwj] and [autoZwnj] say whether matching passes over a joiner, as
     * HarfBuzz's auto_zwj and auto_zwnj do.
     */
    private inner class Applier(
        val glyphs: MutableList<GsubGlyph>,
        val applies: (GsubGlyph) -> Boolean,
        val perSyllable: Boolean = false,
        val autoZwj: Boolean = true,
        val autoZwnj: Boolean = true,
        private val budget: Budget = Budget(glyphs.size),
    ) {
        /** How deep nested lookups go, as HarfBuzz limits them. */
        private var nesting = 0

        fun run(lookup: Lookup) {
            if (lookup.type == 8) {
                // A reverse chained lookup runs from the end, and only substitutes in place.
                var i = glyphs.size - 1
                while (i >= 0 && budget.work >= 0) {
                    val g = glyphs[i]
                    if (applies(g) && !skipped(g, lookup)) {
                        for (st in lookup.subtables) if (st is ReverseChainSubst && applyReverse(st, lookup, i)) break
                    }
                    i--
                }
                return
            }
            var i = 0
            while (i < glyphs.size && budget.work >= 0) {
                val g = glyphs[i]
                if (!applies(g) || skipped(g, lookup)) { i++; continue }
                val next = applyAt(lookup, i)
                i = if (next < 0) i + 1 else next
            }
        }

        /** Applies the first subtable of [lookup] that matches at [i]; the index to go on from, or -1. */
        fun applyAt(lookup: Lookup, i: Int): Int {
            if (budget.ops < 0) return -1
            for (st in lookup.subtables) {
                if (--budget.work < 0) return -1
                val next = when (st) {
                    is SingleSubst -> st.substitute(glyphs[i].gid)?.let { replace(i, it); i + 1 } ?: -1
                    is MultipleSubst -> applyMultiple(st, i)
                    is AlternateSubst -> st.alternates(glyphs[i].gid)?.firstOrNull()?.let { replace(i, it); i + 1 } ?: -1
                    is LigatureSubst -> applyLigature(st, lookup, i)
                    is ContextSubst -> applyContext(st, lookup, i)
                    is ChainSubst -> applyChain(st, lookup, i)
                    is ReverseChainSubst -> -1
                }
                if (next >= 0) { budget.ops--; return next }
            }
            return -1
        }

        private fun replace(i: Int, gid: Int) {
            glyphs[i].gid = gid
            glyphs[i].substituted = true
        }

        /** One glyph in a sequence is a single substitution, as HarfBuzz treats it; more are multiplied. */
        private fun applyMultiple(st: MultipleSubst, i: Int): Int {
            val seq = st.sequence(glyphs[i].gid) ?: return -1
            if (seq.size == 1) { replace(i, seq[0]); return i + 1 }
            if (glyphs.size + seq.size - 1 > budget.maxLength) return -1
            val source = glyphs.removeAt(i)
            for ((k, gid) in seq.withIndex()) {
                // Each part counts as a component, unless the glyph is attached to a ligature.
                glyphs.add(i + k, source.copy(gid).also {
                    it.substituted = true
                    it.multiplied = true
                    if (source.ligId == 0) { it.ligComp = k; it.ligBase = false }
                })
            }
            return i + seq.size
        }

        private fun applyLigature(st: LigatureSubst, lookup: Lookup, i: Int): Int {
            val rules = st.rulesFor(glyphs[i].gid) ?: return -1
            for (rule in rules) {
                if (--budget.work < 0) return -1
                val positions = matchInput(lookup, i, rule.rest.size + 1) { k, g -> g.gid == rule.rest[k - 1] } ?: continue
                ligate(lookup, positions, rule.lig)
                return i + 1
            }
            return -1
        }

        /**
         * Replaces the glyphs at [positions] with [lig], which takes their clusters and the marks
         * between them. As HarfBuzz's ligate_input does, the marks between the components attach
         * to the component before them, and the marks that followed a component ligature move to
         * the matching component of the new one. A base with marks, or marks alone, form no new
         * ligature in this sense.
         */
        private fun ligate(lookup: Lookup, positions: IntArray, lig: Int) {
            val first = glyphs[positions[0]]
            val last = positions.last()
            val rest = (1 until positions.size).map { glyphs[positions[it]] }
            val baseLigature = glyphClass(first) == BASE && rest.all { glyphClass(it) == MARK }
            val markLigature = glyphClass(first) == MARK && rest.all { glyphClass(it) == MARK }
            val isLigature = !baseLigature && !markLigature
            val ligId = if (isLigature) ++budget.ligatures else 0
            var lastLigId = first.ligId
            var lastComponents = componentCount(first)
            var componentsSoFar = lastComponents
            val total = positions.sumOf { componentCount(glyphs[it]) }
            val lastCluster = glyphs[last].cluster
            if (isLigature) { first.ligId = ligId; first.ligBase = true; first.ligComponents = total }
            // Marks the lookup skipped between the components stay, after the ligature, in its cluster.
            for (p in positions[0]..last) glyphs[p].cluster = first.cluster
            // So do the other glyphs of the last character, when the font had split it.
            if (lastCluster != first.cluster) {
                var p = last + 1
                while (p < glyphs.size && glyphs[p].cluster == lastCluster) glyphs[p++].cluster = first.cluster
            }
            for (k in 1 until positions.size) {
                for (p in positions[k - 1] + 1 until positions[k]) {
                    if (!isLigature) continue
                    val mark = glyphs[p]
                    val thisComponent = mark.component.takeIf { it != 0 } ?: lastComponents
                    mark.ligId = ligId
                    mark.ligBase = false
                    mark.ligComp = componentsSoFar - lastComponents + minOf(thisComponent, lastComponents)
                }
                val component = glyphs[positions[k]]
                lastLigId = component.ligId
                lastComponents = componentCount(component)
                componentsSoFar += lastComponents
            }
            if (!markLigature && lastLigId != 0) {
                var p = last + 1
                while (p < glyphs.size && glyphs[p].ligId == lastLigId) {
                    val thisComponent = glyphs[p].component
                    if (thisComponent == 0) break
                    glyphs[p].ligId = ligId
                    glyphs[p].ligComp = componentsSoFar - lastComponents + minOf(thisComponent, lastComponents)
                    p++
                }
            }
            first.gid = lig
            first.components = positions.size
            first.ligated = true
            first.multiplied = false
            first.substituted = true
            for (k in positions.size - 1 downTo 1) glyphs.removeAt(positions[k])
        }

        /** How many components [g] stands for: those of a ligature of class ligature, or 1, as HarfBuzz's get_lig_num_comps counts them. */
        private fun componentCount(g: GsubGlyph): Int = if (g.ligBase && glyphClass(g) == LIGATURE) g.ligComponents else 1

        private fun applyContext(st: ContextSubst, lookup: Lookup, i: Int): Int {
            val gid = glyphs[i].gid
            when (st) {
                is ContextSubst.Glyphs -> {
                    val index = st.coverage.indexOf(gid).takeIf { it >= 0 } ?: return -1
                    for (rule in st.ruleSets.getOrNull(index) ?: return -1) {
                        if (--budget.work < 0) return -1
                        val positions = matchInput(lookup, i, rule.input.size + 1) { k, g -> g.gid == rule.input[k - 1] } ?: continue
                        return applyRecords(positions, rule.records)
                    }
                }
                is ContextSubst.Classes -> {
                    if (st.coverage.indexOf(gid) < 0) return -1
                    for (rule in st.ruleSets.getOrNull(st.classes.classOf(gid)) ?: return -1) {
                        if (--budget.work < 0) return -1
                        val positions = matchInput(lookup, i, rule.input.size + 1) { k, g -> st.classes.classOf(g.gid) == rule.input[k - 1] } ?: continue
                        return applyRecords(positions, rule.records)
                    }
                }
                is ContextSubst.Coverages -> {
                    if (st.coverages.isEmpty() || st.coverages[0].indexOf(gid) < 0) return -1
                    val positions = matchInput(lookup, i, st.coverages.size) { k, g -> st.coverages[k].indexOf(g.gid) >= 0 } ?: return -1
                    return applyRecords(positions, st.records)
                }
            }
            return -1
        }

        private fun applyChain(st: ChainSubst, lookup: Lookup, i: Int): Int {
            val gid = glyphs[i].gid
            when (st) {
                is ChainSubst.Glyphs -> {
                    val index = st.coverage.indexOf(gid).takeIf { it >= 0 } ?: return -1
                    for (rule in st.ruleSets.getOrNull(index) ?: return -1) {
                        if (--budget.work < 0) return -1
                        val positions = matchInput(lookup, i, rule.input.size + 1) { k, g -> g.gid == rule.input[k - 1] } ?: continue
                        if (!matchBacktrack(lookup, i, rule.backtrack.size) { k, g -> g.gid == rule.backtrack[k] }) continue
                        if (!matchLookahead(lookup, positions.last(), rule.lookahead.size) { k, g -> g.gid == rule.lookahead[k] }) continue
                        return applyRecords(positions, rule.records)
                    }
                }
                is ChainSubst.Classes -> {
                    if (st.coverage.indexOf(gid) < 0) return -1
                    for (rule in st.ruleSets.getOrNull(st.input.classOf(gid)) ?: return -1) {
                        if (--budget.work < 0) return -1
                        val positions = matchInput(lookup, i, rule.input.size + 1) { k, g -> st.input.classOf(g.gid) == rule.input[k - 1] } ?: continue
                        if (!matchBacktrack(lookup, i, rule.backtrack.size) { k, g -> st.backtrack.classOf(g.gid) == rule.backtrack[k] }) continue
                        if (!matchLookahead(lookup, positions.last(), rule.lookahead.size) { k, g -> st.lookahead.classOf(g.gid) == rule.lookahead[k] }) continue
                        return applyRecords(positions, rule.records)
                    }
                }
                is ChainSubst.Coverages -> {
                    if (st.input.isEmpty() || st.input[0].indexOf(gid) < 0) return -1
                    val positions = matchInput(lookup, i, st.input.size) { k, g -> st.input[k].indexOf(g.gid) >= 0 } ?: return -1
                    if (!matchBacktrack(lookup, i, st.backtrack.size) { k, g -> st.backtrack[k].indexOf(g.gid) >= 0 }) return -1
                    if (!matchLookahead(lookup, positions.last(), st.lookahead.size) { k, g -> st.lookahead[k].indexOf(g.gid) >= 0 }) return -1
                    return applyRecords(positions, st.records)
                }
            }
            return -1
        }

        private fun applyReverse(st: ReverseChainSubst, lookup: Lookup, i: Int): Boolean {
            val index = st.coverage.indexOf(glyphs[i].gid).takeIf { it >= 0 } ?: return false
            if (!matchBacktrack(lookup, i, st.backtrack.size) { k, g -> st.backtrack[k].indexOf(g.gid) >= 0 }) return false
            if (!matchLookahead(lookup, i, st.lookahead.size) { k, g -> st.lookahead[k].indexOf(g.gid) >= 0 }) return false
            replace(i, st.substitutes.getOrNull(index) ?: return false)
            return true
        }

        /**
         * The positions of [count] input glyphs from [start], when [match] accepts glyphs 1 and
         * on; null when they do not match. Input glyphs carry the feature of the lookup, as
         * HarfBuzz's mask check asks.
         */
        private inline fun matchInput(lookup: Lookup, start: Int, count: Int, match: (Int, GsubGlyph) -> Boolean): IntArray? {
            if (count > glyphs.size - start) return null
            val positions = IntArray(count)
            positions[0] = start
            var p = start
            val syllable = glyphs[start].syllable
            val firstLigId = glyphs[start].ligId
            val firstComponent = glyphs[start].component
            var baseMaySkip: Boolean? = null
            for (k in 1 until count) {
                p = seek(lookup, p, 1, syllable, context = false) { g -> applies(g) && match(k, g) } ?: return null
                val g = glyphs[p]
                // HarfBuzz forms nothing across marks attached to different ligature components.
                if (firstLigId != 0 && firstComponent != 0) {
                    if (g.ligId != firstLigId || g.component != firstComponent) {
                        // Unless the ligature they are attached to is one the lookup skips.
                        val skips = baseMaySkip ?: ligatureBaseSkipped(lookup, start, firstLigId).also { baseMaySkip = it }
                        if (!skips) return null
                    }
                } else if (g.ligId != 0 && g.component != 0 && g.ligId != firstLigId) {
                    return null
                }
                positions[k] = p
            }
            return positions
        }

        /** True when the lookup skips the ligature before [start] that the marks of [ligId] are attached to. */
        private fun ligatureBaseSkipped(lookup: Lookup, start: Int, ligId: Int): Boolean {
            var j = start
            while (j > 0 && glyphs[j - 1].ligId == ligId) {
                if (glyphs[j - 1].component == 0) return skipped(glyphs[j - 1], lookup)
                j--
            }
            return false
        }

        private inline fun matchBacktrack(lookup: Lookup, start: Int, count: Int, match: (Int, GsubGlyph) -> Boolean): Boolean {
            var p = start
            val syllable = glyphs[start].syllable
            for (k in 0 until count) p = seek(lookup, p, -1, syllable, context = true) { g -> match(k, g) } ?: return false
            return true
        }

        private inline fun matchLookahead(lookup: Lookup, end: Int, count: Int, match: (Int, GsubGlyph) -> Boolean): Boolean {
            var p = end
            val syllable = glyphs[end].syllable
            for (k in 0 until count) p = seek(lookup, p, 1, syllable, context = true) { g -> match(k, g) } ?: return false
            return true
        }

        /**
         * The next glyph from [from] in the direction of [step] that [matches], as HarfBuzz's
         * skipping iterator finds it: the lookup flag skips a glyph, and a default ignorable
         * that does not match is passed over. Null when a glyph that cannot be passed over does
         * not match. A per-syllable lookup matches only glyphs of [syllable].
         */
        private inline fun seek(lookup: Lookup, from: Int, step: Int, syllable: Int, context: Boolean, matches: (GsubGlyph) -> Boolean): Int? {
            var p = from + step
            while (p in glyphs.indices) {
                budget.work--
                val g = glyphs[p]
                if (!skipped(g, lookup)) {
                    val sameSyllable = !perSyllable || syllable == 0 || g.syllable == syllable
                    if (sameSyllable && matches(g)) return p
                    if (!passable(g, context)) return null
                }
                p += step
            }
            return null
        }

        /** True for a default ignorable that matching may pass over, HarfBuzz's SKIP_MAYBE. */
        private fun passable(g: GsubGlyph, context: Boolean): Boolean = !g.substituted && when (g.ignorable) {
            null -> false
            GsubGlyph.Ignorable.ZWNJ -> context && autoZwnj
            GsubGlyph.Ignorable.ZWJ -> context || autoZwj
            GsubGlyph.Ignorable.OTHER -> true
        }

        /**
         * Applies the nested lookups of [records] at the matched [positions], and returns the
         * index after the last matched glyph. A nested lookup that changes the number of glyphs
         * shifts the positions after it, as HarfBuzz's apply_lookup does.
         */
        private fun applyRecords(positions: IntArray, records: List<Record>): Int {
            val matched = positions.toMutableList()
            var end = matched.last() + 1
            if (nesting >= MAX_NESTING) return end
            nesting++
            try {
                for (record in records) {
                    val idx = record.sequenceIndex
                    if (idx >= matched.size) continue
                    val at = matched[idx]
                    if (at >= glyphs.size) continue
                    val nested = lookups.getOrNull(record.lookupIndex) ?: continue
                    if (--budget.ops < 0) break
                    val before = glyphs.size
                    if (applyNested(nested, at) < 0) continue
                    var delta = glyphs.size - before
                    if (delta == 0) continue
                    end += delta
                    if (end < at) { delta += at - end; end = at }
                    var next = idx + 1
                    if (delta < 0) {
                        delta = maxOf(delta, next - matched.size)
                        next -= delta
                    }
                    // Shift the positions after the nested lookup by the change in length.
                    if (delta > 0) {
                        repeat(delta) { k -> matched.add(idx + 1 + k, 0) }
                        for (j in idx + 1..idx + delta) matched[j] = matched[j - 1] + 1
                        for (j in idx + delta + 1 until matched.size) matched[j] += delta
                    } else if (delta < 0) {
                        repeat(-delta) { if (idx + 1 < matched.size) matched.removeAt(idx + 1) }
                        for (j in idx + 1 until matched.size) matched[j] += delta
                    }
                }
            } finally {
                nesting--
            }
            return end.coerceIn(0, glyphs.size)
        }

        /** A nested lookup applies once, at [at], whatever the lookup flags say about that glyph. */
        private fun applyNested(lookup: Lookup, at: Int): Int {
            if (lookup.type == 8) {
                for (st in lookup.subtables) if (st is ReverseChainSubst && applyReverse(st, lookup, at)) return at + 1
                return -1
            }
            return applyAt(lookup, at)
        }

        /** True when the flag of [lookup] makes it pass over [g] (OpenType 1.9, "Lookup Table"). */
        fun skipped(g: GsubGlyph, lookup: Lookup): Boolean = gdef.skips(g, lookup.flag, lookup.markSet)

        private fun glyphClass(g: GsubGlyph): Int = gdef.classOf(g)
    }

    /* ─── The parsed table ─────────────────────────────────────────────────── */

    private class Lookup(val type: Int, val flag: Int, val markSet: Int, val subtables: List<Subtable>)
    private class Record(val sequenceIndex: Int, val lookupIndex: Int)
    private class SeqRule(val input: IntArray, val records: List<Record>)
    private class ChainRule(val backtrack: IntArray, val input: IntArray, val lookahead: IntArray, val records: List<Record>)

    private sealed class Subtable

    private class SingleSubst(val coverage: Coverage, val delta: Int, val substitutes: IntArray?) : Subtable() {
        fun substitute(gid: Int): Int? {
            val i = coverage.indexOf(gid).takeIf { it >= 0 } ?: return null
            return substitutes?.getOrNull(i) ?: if (substitutes == null) (gid + delta) and 0xFFFF else null
        }
    }

    private class MultipleSubst(val coverage: Coverage, val sequences: Array<IntArray>) : Subtable() {
        fun sequence(gid: Int): IntArray? = coverage.indexOf(gid).takeIf { it >= 0 }?.let { sequences.getOrNull(it) }
    }

    private class AlternateSubst(val coverage: Coverage, val sets: Array<IntArray>) : Subtable() {
        fun alternates(gid: Int): IntArray? = coverage.indexOf(gid).takeIf { it >= 0 }?.let { sets.getOrNull(it) }
    }

    private class LigatureSubst(val coverage: Coverage, val sets: Array<List<LigRule>>) : Subtable() {
        /** The rules of [first] in the order of the font, which is the order of preference. */
        fun rulesFor(first: Int): List<LigRule>? = coverage.indexOf(first).takeIf { it >= 0 }?.let { sets.getOrNull(it) }
    }

    private sealed class ContextSubst : Subtable() {
        class Glyphs(val coverage: Coverage, val ruleSets: Array<List<SeqRule>>) : ContextSubst()
        class Classes(val coverage: Coverage, val classes: ClassDef, val ruleSets: Array<List<SeqRule>>) : ContextSubst()
        class Coverages(val coverages: List<Coverage>, val records: List<Record>) : ContextSubst()
    }

    private sealed class ChainSubst : Subtable() {
        class Glyphs(val coverage: Coverage, val ruleSets: Array<List<ChainRule>>) : ChainSubst()
        class Classes(
            val coverage: Coverage, val backtrack: ClassDef, val input: ClassDef, val lookahead: ClassDef,
            val ruleSets: Array<List<ChainRule>>,
        ) : ChainSubst()
        class Coverages(val backtrack: List<Coverage>, val input: List<Coverage>, val lookahead: List<Coverage>, val records: List<Record>) : ChainSubst()
    }

    private class ReverseChainSubst(
        val coverage: Coverage, val backtrack: List<Coverage>, val lookahead: List<Coverage>, val substitutes: IntArray,
    ) : Subtable()

    public companion object {
        /**
         * A table with no scripts, features or lookups, for a font without GSUB. A shaper still
         * reorders and normalizes its text, as HarfBuzz does for such a font.
         */
        public val EMPTY: OpenTypeGsub = OpenTypeGsub(LayoutPlanner.EMPTY, emptyList(), Gdef.NONE)

        private val LOCAL_FORMS = listOf(listOf("locl"))

        /** Stands for the required feature among the tags of a step. No set of positional features has it, so it reaches every glyph. */
        private const val REQUIRED = ""

        private const val BASE = Gdef.BASE
        private const val LIGATURE = Gdef.LIGATURE
        private const val MARK = Gdef.MARK

        /** Nested lookups go no deeper, as HarfBuzz's HB_MAX_NESTING_LEVEL. */
        private const val MAX_NESTING = 64

        /** The GSUB table [gsub] with the glyph classes of [gdef], or null when [gsub] cannot be read. */
        public fun from(gsub: ByteArray?, gdef: Gdef = Gdef.NONE): OpenTypeGsub? {
            gsub ?: return null
            return orNull { Parser(LayoutReader(gsub)).table(gdef) }
        }

        /**
         * A table made of rules and not of bytes, for every script and language: each feature of [singles] with the glyphs that
         * it replaces, and then [ligatures] under `rlig`, a lookup for each entry, by first glyph and with a lookup flag.
         */
        internal fun of(singles: List<Pair<String, Map<Int, Int>>>, ligatures: List<Pair<Map<Int, List<LigRule>>, Int>>, gdef: Gdef): OpenTypeGsub {
            fun coverage(glyphs: IntArray) = Coverage(glyphs, glyphs, IntArray(glyphs.size) { it })
            val lookups = singles.map { (_, rules) ->
                val glyphs = rules.keys.toIntArray().apply { sort() }
                Lookup(1, Gdef.IGNORE_MARKS, 0, listOf(SingleSubst(coverage(glyphs), 0, IntArray(glyphs.size) { rules.getValue(glyphs[it]) })))
            } + ligatures.map { (rules, flag) ->
                val glyphs = rules.keys.toIntArray().apply { sort() }
                Lookup(4, flag, 0, listOf(LigatureSubst(coverage(glyphs), Array(glyphs.size) { rules.getValue(glyphs[it]) })))
            }
            val features = singles.mapIndexed { k, (tag, _) -> LayoutPlanner.Feature(tag, intArrayOf(k)) } +
                LayoutPlanner.Feature("rlig", IntArray(ligatures.size) { singles.size + it })
            val system = LayoutPlanner.LangSys(-1, IntArray(features.size) { it })
            return OpenTypeGsub(LayoutPlanner(mapOf("DFLT" to LayoutPlanner.Script(system, emptyMap())), features), lookups, gdef)
        }

        /** Reads the lists of one GSUB table; a subtable it cannot read is left out, not the table. */
        private class Parser(private val reader: LayoutReader) {
            private val shared = LayoutShared(reader)

            /** The subtables read before, by offset, since lookups can share them. */
            private val subtables = HashMap<Int, Subtable?>()

            fun table(gdef: Gdef): OpenTypeGsub? {
                val r = reader.at(4)
                val scriptList = r.u16()
                val featureList = r.u16()
                val lookups = lookupList(r.u16())
                if (lookups.all { it == null }) return null
                return OpenTypeGsub(LayoutPlanner.read(reader, scriptList, featureList), lookups, gdef)
            }

            private fun coverages(r: LayoutReader, off: Int, n: Int): List<Coverage> = r.u16s(n).map { shared.coverage(off + it) }

            private fun lookupList(off: Int): List<Lookup?> {
                val r = reader.at(off)
                val offsets = r.u16s(r.count())
                return offsets.map { orNull { lookup(off + it) } }
            }

            private fun lookup(off: Int): Lookup {
                val r = reader.at(off)
                val type = r.u16()
                val flag = r.u16()
                val subOffsets = r.u16s(r.count())
                val markSet = if (flag and Gdef.USE_MARK_FILTERING_SET != 0) r.u16() else 0
                val read = ArrayList<Subtable>()
                var resolved = type
                for (offset in subOffsets) {
                    val so = off + offset
                    var subOff = so
                    var effType = type
                    if (type == 7) {
                        // Extension: the real type and a 32-bit offset from the extension subtable.
                        val er = reader.at(so)
                        er.u16()
                        effType = er.u16()
                        subOff = so + er.offset32()
                        resolved = effType
                    }
                    subtables.getOrPut(subOff * 8 + effType % 8) { orNull { subtable(effType, subOff) } }?.let { read += it }
                }
                return Lookup(if (resolved == 7) 0 else resolved, flag, markSet, read)
            }

            private fun subtable(type: Int, off: Int): Subtable? {
                val r = reader.at(off)
                val format = r.u16()
                return when (type) {
                    1 -> {
                        val cov = shared.coverage(off + r.u16())
                        when (format) {
                            1 -> SingleSubst(cov, r.s16(), null)
                            2 -> SingleSubst(cov, 0, r.u16s(r.count()))
                            else -> null
                        }
                    }
                    2, 3 -> {
                        val cov = shared.coverage(off + r.u16())
                        val sequences = HashMap<Int, IntArray>()
                        val sets = r.u16s(r.count()).map { offset ->
                            sequences.getOrPut(offset) { val sr = reader.at(off + offset); sr.u16s(sr.count()) }
                        }.toTypedArray()
                        if (type == 2) MultipleSubst(cov, sets) else AlternateSubst(cov, sets)
                    }
                    4 -> {
                        val cov = shared.coverage(off + r.u16())
                        val read = HashMap<Int, List<LigRule>>()
                        LigatureSubst(cov, r.u16s(r.count()).map { offset -> read.getOrPut(offset) {
                            val setBase = off + offset
                            val sr = reader.at(setBase)
                            sr.u16s(sr.count()).map { setBase + it }.map { lo ->
                                val lr = reader.at(lo)
                                val lig = lr.u16()
                                LigRule(lr.u16s(lr.count(minus = 1)), lig)
                            }
                        } }.toTypedArray())
                    }
                    5 -> context(format, off)
                    6 -> chain(format, off)
                    8 -> {
                        val cov = shared.coverage(off + r.u16())
                        val back = coverages(r, off, r.count())
                        val ahead = coverages(r, off, r.count())
                        ReverseChainSubst(cov, back, ahead, r.u16s(r.count()))
                    }
                    else -> null
                }
            }

            private fun records(r: LayoutReader, count: Int): List<Record> = List(r.checked(count, 4)) { Record(r.u16(), r.u16()) }

            private fun context(format: Int, off: Int): Subtable? {
                val r = reader.at(off + 2)
                return when (format) {
                    1, 2 -> {
                        val cov = shared.coverage(off + r.u16())
                        val classes = if (format == 2) shared.classDef(off, r.u16()) else null
                        val read = HashMap<Int, List<SeqRule>>()
                        val sets = r.u16s(r.count()).map { offset -> read.getOrPut(offset) {
                            if (offset == 0) return@getOrPut emptyList()
                            val setBase = off + offset
                            val sr = reader.at(setBase)
                            sr.u16s(sr.count()).map { setBase + it }.map { ro ->
                                val rr = reader.at(ro)
                                val glyphCount = rr.u16()
                                val recordCount = rr.u16()
                                val input = rr.u16s((glyphCount - 1).coerceAtLeast(0))
                                SeqRule(input, records(rr, recordCount))
                            }
                        } }.toTypedArray()
                        if (classes != null) ContextSubst.Classes(cov, classes, sets) else ContextSubst.Glyphs(cov, sets)
                    }
                    3 -> {
                        val glyphCount = r.u16()
                        val recordCount = r.u16()
                        val coverages = coverages(r, off, glyphCount)
                        ContextSubst.Coverages(coverages, records(r, recordCount))
                    }
                    else -> null
                }
            }

            private fun chain(format: Int, off: Int): Subtable? {
                val r = reader.at(off + 2)
                return when (format) {
                    1, 2 -> {
                        val cov = shared.coverage(off + r.u16())
                        val classDefs = if (format == 2) List(3) { shared.classDef(off, r.u16()) } else null
                        val read = HashMap<Int, List<ChainRule>>()
                        val sets = r.u16s(r.count()).map { offset -> read.getOrPut(offset) {
                            if (offset == 0) return@getOrPut emptyList()
                            val setBase = off + offset
                            val sr = reader.at(setBase)
                            sr.u16s(sr.count()).map { setBase + it }.map { ro ->
                                val rr = reader.at(ro)
                                val backtrack = rr.u16s(rr.count())
                                val input = rr.u16s(rr.count(minus = 1))
                                val lookahead = rr.u16s(rr.count())
                                ChainRule(backtrack, input, lookahead, records(rr, rr.u16()))
                            }
                        } }.toTypedArray()
                        if (classDefs != null) ChainSubst.Classes(cov, classDefs[0], classDefs[1], classDefs[2], sets)
                        else ChainSubst.Glyphs(cov, sets)
                    }
                    3 -> {
                        val back = coverages(r, off, r.count())
                        val input = coverages(r, off, r.count())
                        val ahead = coverages(r, off, r.count())
                        ChainSubst.Coverages(back, input, ahead, records(r, r.u16()))
                    }
                    else -> null
                }
            }
        }
    }
}

/** The GSUB table of a font for one run of text: its [language] and one [budget] go with every call. */
internal class GsubRun(private val table: OpenTypeGsub, private val language: String?, length: Int, private val ligatures: Boolean = true) {
    val budget = OpenTypeGsub.Budget(length)

    /** The features that the shaper of the run asks for, in all its [substitute] calls. */
    var features: Set<String> = emptySet()
    private var started = false

    fun hasScript(tag: String): Boolean = table.hasScript(tag)

    fun hasFeature(tag: String, script: String): Boolean = table.hasFeature(tag, script, language)

    /** [OpenTypeGsub.substitute] in the language of the run. */
    fun substitute(
        glyphs: MutableList<GsubGlyph>, script: String, stages: List<List<String>>, positional: Set<String> = emptySet(),
        perSyllable: Set<String> = emptySet(), manualZwj: Set<String> = emptySet(), manualZwnj: Set<String> = emptySet(),
    ) {
        // A required feature that the shaper does not ask for applies once, in the first stage of all.
        val required = !started && table.requiredFeature(script, language).let { it !in features || !ligatures && (it == "liga" || it == "clig") }
        started = true
        table.substitute(glyphs, script, language, stages, positional, perSyllable, manualZwj, manualZwnj, budget, required)
    }

    /** [OpenTypeGsub.wouldSubstitute] in the language of the run. */
    fun wouldSubstitute(feature: String, script: String, gids: IntArray, zeroContext: Boolean = true): Boolean =
        table.wouldSubstitute(feature, script, language, gids, zeroContext, budget)
}

/**
 * One glyph of a run that [OpenTypeGsub.substitute] reshapes.
 *
 * @property gid The glyph id.
 * @property cluster The index of the first character this glyph stands for. A ligature takes
 *   the cluster of its first component, and so do the marks between its components; the
 *   glyphs of a multiple substitution keep the cluster of the glyph they replace.
 * @property features The features that reach this glyph besides the global ones, such as the
 *   joining form of an Arabic letter.
 * @property isMark True for a combining mark. A lookup flag reads it when the font has no
 *   GDEF glyph classes of its own.
 * @property ignorable The kind of default ignorable character this glyph stands for, which a
 *   lookup may pass over, or null for any other glyph. CGJ, the Mongolian free variation
 *   selectors and the tag characters stay null, because HarfBuzz does not pass over them in GSUB.
 */
@KiteFontEngineApi
public class GsubGlyph(
    public var gid: Int,
    public var cluster: Int,
    public var features: Set<String> = emptySet(),
    public val isMark: Boolean = false,
    public val ignorable: Ignorable? = null,
) {
    /** The default ignorable characters a lookup may pass over, as HarfBuzz tells them apart. */
    public enum class Ignorable { ZWJ, ZWNJ, OTHER }

    /** The syllable of the glyph, which a per-syllable lookup does not match across. */
    public var syllable: Int = 0

    /** Free for the shaper: the category and position an Indic shaper keeps with each glyph. */
    public var shaperData: Int = 0

    /** How many glyphs a ligature joined into this one, 1 for any other glyph. */
    public var components: Int = 1
        internal set

    /**
     * True once any substitution replaced this glyph. A lookup no longer passes over it. A
     * shaper may clear it, as HarfBuzz clears it between the stages of its Universal Shaping
     * Engine to see what the next stage substitutes.
     */
    public var substituted: Boolean = false

    /**
     * The ligature component this glyph belongs to, as HarfBuzz's lig_comp counts it: for a mark
     * a ligature passed over, the component of the ligature it attaches to; for a part of a
     * multiple substitution, its index among the parts; 0 for a ligature and any other glyph.
     */
    public val component: Int get() = if (ligBase) 0 else ligComp

    /** The ligature this glyph is, or attaches to, as HarfBuzz's lig_id numbers them; 0 for none. */
    internal var ligId: Int = 0
    internal var ligComp: Int = 0
    internal var ligBase: Boolean = false
    internal var ligComponents: Int = 1

    /** True once a ligature substitution produced this glyph. A shaper may clear it. */
    public var ligated: Boolean = false

    /** True when a multiple substitution produced this glyph and no ligature has joined it since. A shaper may clear it. */
    public var multiplied: Boolean = false

    /**
     * True for a glyph a shaper inserted, such as a dotted circle. Until a substitution replaces
     * it, it has no glyph class, so no lookup flag passes over it, as in HarfBuzz.
     */
    public var inserted: Boolean = false

    /** The space character that this glyph of the ASCII space draws because the font has no glyph for it, or 0. */
    public var space: Int = 0

    /**
     * Makes this glyph a ligature of [components] letters, for a ligature that the caller made and not [OpenTypeGsub.substitute].
     * [id] is a positive number that no other ligature of the run has.
     */
    public fun setLigature(id: Int, components: Int) {
        require(id > 0 && components > 0) { "ligature $id of $components components" }
        ligId = id
        ligBase = true
        ligComp = 0
        ligComponents = components
        this.components = components
        ligated = true
        multiplied = false
    }

    /**
     * Puts this mark on letter [component] of the ligature [id], see [setLigature]. The first letter is 1.
     * [OpenTypeGpos.position] puts a mark without a letter on the last one.
     */
    public fun setLigatureComponent(id: Int, component: Int) {
        require(id > 0 && component > 0) { "component $component of ligature $id" }
        ligId = id
        ligBase = false
        ligComp = component
    }

    internal fun copy(gid: Int): GsubGlyph = GsubGlyph(gid, cluster, features, isMark, ignorable).also {
        it.components = components
        it.ligId = ligId
        it.ligComp = ligComp
        it.ligBase = ligBase
        it.ligComponents = ligComponents
        it.substituted = substituted
        it.ligated = ligated
        it.multiplied = multiplied
        it.inserted = inserted
        it.space = space
        it.syllable = syllable
        it.shaperData = shaperData
    }
}
