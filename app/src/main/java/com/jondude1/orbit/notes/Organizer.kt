package com.jondude1.orbit.notes

/** An idea from the rest of Orbit, as the organizer sees it. */
data class IdeaRef(val uid: String, val text: String)

/**
 * Files notes for the person so they never have to: a loose note joins the
 * topic it's most like, two loose notes about the same thing start a new
 * topic, topics Orbit named are named after what their notes keep mentioning,
 * and notes are linked to the ideas they talk about.
 *
 * Everything here is a pure function of what's on the device, so the Pixel
 * and the Tab reach the same answer: a topic Orbit starts takes its id from
 * its first note ("auto-" + that note's id), so the two devices never make
 * two copies of it.
 *
 * Orbit never undoes what the person did: a note they moved stays put, a
 * topic they named keeps its name, an idea they unlinked stays unlinked, and
 * a topic they removed isn't made again. Orbit never deletes a topic itself;
 * one whose notes have all moved away is simply not shown.
 */
object Organizer {
    /** How alike a note and a topic must be for the note to join it. */
    const val JOIN = 0.20

    /** How alike two loose notes must be to start a topic together. */
    const val PAIR = 0.30

    /** How alike a note and an idea must be to link them. */
    const val LINK = 0.30

    /** Orbit keeps refining a topic's name until it has this many notes, then leaves it be. */
    const val RENAME_UNTIL = 5

    const val AUTO_PREFIX = "auto-"

    data class Plan(
        /** Note to the topic it now belongs in. */
        val moves: Map<String, String> = emptyMap(),
        val newTopics: List<Topic> = emptyList(),
        /** Topic to its new name. */
        val renames: Map<String, String> = emptyMap(),
        /** Note to its full new list of linked ideas. */
        val links: Map<String, List<String>> = emptyMap(),
    ) {
        val isEmpty: Boolean
            get() = moves.isEmpty() && newTopics.isEmpty() && renames.isEmpty() && links.isEmpty()
    }

    fun plan(notes: List<Note>, topics: List<Topic>, ideas: List<IdeaRef>, now: Long): Plan {
        val live = notes.filter { it.live && it.text.isNotBlank() }.sortedWith(compareBy({ it.createdAt }, { it.uid }))
        val liveTopics = topics.filter { it.live }.associateBy { it.uid }
        val knownTopics = topics.map { it.uid }.toSet()
        val corpus = Corpus(live.map { it.text } + ideas.map { it.text })
        val vecs = live.associate { it.uid to corpus.vec(it.text).unit() }

        // Where each note stands now, as the plan changes it.
        val home = HashMap<String, String>()
        for (n in live) home[n.uid] = n.topicUid
        val members = HashMap<String, MutableList<String>>()
        fun refreshMembers() {
            members.clear()
            for (n in live) home[n.uid]?.takeIf { it.isNotBlank() }?.let { members.getOrPut(it) { mutableListOf() } += n.uid }
        }
        refreshMembers()

        val topicVec = HashMap<String, Vec>()
        fun rebuild(uid: String, name: String) {
            var v = corpus.vec(name).unit()
            for (m in members[uid].orEmpty()) v += vecs.getValue(m)
            topicVec[uid] = v
        }
        liveTopics.values.forEach { rebuild(it.uid, if (it.nameFrom == NameFrom.AUTO) "" else it.name) }

        val moves = LinkedHashMap<String, String>()
        val created = LinkedHashMap<String, Topic>()
        val loose = mutableListOf<Note>()

        for (n in live) {
            if (n.topicPinned) continue
            val t = n.topicUid
            // A topic that hasn't arrived from the other device yet: wait for it rather than re-filing.
            if (t.isNotBlank() && t !in knownTopics) continue
            if (t.isNotBlank() && (t in liveTopics || t in created)) continue
            val v = vecs.getValue(n.uid)
            if (v.norm == 0.0) continue
            val best = topicVec.entries.map { it.key to v.cosine(it.value) }.maxWithOrNull(compareBy({ it.second }, { it.first }))
            if (best != null && best.second >= JOIN) {
                place(n.uid, best.first, moves, home, members, topicVec, vecs)
                continue
            }
            val partner = loose.map { it to v.cosine(vecs.getValue(it.uid)) }
                .filter { it.second >= PAIR }
                .maxWithOrNull(compareBy({ it.second }, { it.first.uid }))?.first
            val uid = partner?.let { AUTO_PREFIX + it.uid }
            // A topic the person removed isn't made again.
            if (partner == null || uid == null || (uid in knownTopics && uid !in liveTopics)) {
                loose += n
                continue
            }
            if (uid !in liveTopics) {
                created[uid] = Topic(uid = uid, name = "", createdAt = now, updatedAt = now)
                topicVec[uid] = Vec.EMPTY
            }
            loose -= partner
            place(partner.uid, uid, moves, home, members, topicVec, vecs)
            place(n.uid, uid, moves, home, members, topicVec, vecs)
            // Earlier loose notes that fit the new topic join it too.
            for (other in loose.toList()) {
                if (vecs.getValue(other.uid).cosine(topicVec.getValue(uid)) >= JOIN) {
                    loose -= other
                    place(other.uid, uid, moves, home, members, topicVec, vecs)
                }
            }
        }

        // Names for the topics Orbit named, while they're young.
        val texts = live.associate { it.uid to it.text }
        val renames = LinkedHashMap<String, String>()
        val autoTopics = liveTopics.values.filter { it.nameFrom == NameFrom.AUTO }.map { it.uid to it.name } +
            created.values.map { it.uid to "" }
        for ((uid, old) in autoTopics) {
            val ids = members[uid].orEmpty()
            if (ids.isEmpty() || (ids.size > RENAME_UNTIL && old.isNotBlank())) continue
            val name = nameFor(ids.mapNotNull { texts[it] }, ids.map { vecs.getValue(it) }.fold(Vec.EMPTY, Vec::plus))
            if (name.isNotBlank() && name != old) renames[uid] = name
        }
        val newTopics = created.values.map { t -> t.copy(name = renames.remove(t.uid) ?: fallbackName(texts[t.uid.removePrefix(AUTO_PREFIX)])) }

        return Plan(moves, newTopics, renames, links(live, ideas, corpus, vecs))
    }

    private fun place(
        note: String, topic: String,
        moves: MutableMap<String, String>, home: MutableMap<String, String>,
        members: MutableMap<String, MutableList<String>>, topicVec: MutableMap<String, Vec>, vecs: Map<String, Vec>,
    ) {
        moves[note] = topic
        home[note] = topic
        members.getOrPut(topic) { mutableListOf() } += note
        topicVec[topic] = (topicVec[topic] ?: Vec.EMPTY) + vecs.getValue(note)
    }

    /** New links only: what the person linked or unlinked is kept as it is. */
    private fun links(live: List<Note>, ideas: List<IdeaRef>, corpus: Corpus, vecs: Map<String, Vec>): Map<String, List<String>> {
        if (ideas.isEmpty()) return emptyMap()
        val ideaVecs = ideas.filter { it.uid.isNotBlank() && it.text.isNotBlank() }.map { it.uid to corpus.vec(it.text).unit() }
        val out = LinkedHashMap<String, List<String>>()
        for (n in live) {
            val v = vecs.getValue(n.uid)
            if (v.norm == 0.0) continue
            val found = ideaVecs.asSequence()
                .filter { it.first !in n.unlinkedUids && it.first !in n.ideaUids }
                .map { it.first to v.cosine(it.second) }
                .filter { it.second >= LINK }
                .sortedWith(compareByDescending<Pair<String, Double>> { it.second }.thenBy { it.first })
                .take((2 - n.ideaUids.size).coerceAtLeast(0))
                .map { it.first }
                .toList()
            if (found.isNotEmpty()) out[n.uid] = n.ideaUids + found
        }
        return out
    }

    /** A short name from the words a topic's notes share most, e.g. "Solar & battery". */
    fun nameFor(texts: List<String>, v: Vec): String {
        val surface = Words.surfaceForms(texts)
        // Prefer words more than one note uses; a single note's quirks don't name a topic.
        val counts = HashMap<String, Int>()
        for (t in texts) for (k in Words.keys(t).toSet()) counts.merge(k, 1, Int::plus)
        val ranked = v.w.keys.sortedWith(
            compareByDescending<String> { counts[it] ?: 0 }.thenByDescending { v.w[it] ?: 0.0 }.thenBy { it },
        )
        val words = ranked.take(2).mapNotNull { surface[it] }
        if (words.isEmpty()) return ""
        val shared = ranked.take(2).count { (counts[it] ?: 0) > 1 }
        val chosen = if (shared == 1 && texts.size > 1) words.take(1) else words
        return chosen.joinToString(" & ").replaceFirstChar { it.titlecase() }
    }

    private fun fallbackName(text: String?): String =
        text?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()?.take(32)?.ifBlank { null } ?: "New topic"
}
