package com.jondude1.orbit.notes

import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Turns text into the words that carry its meaning, so notes about the same
 * thing can be found even when they're phrased differently ("batteries",
 * "battery"). Plain English only; no model, works offline.
 */
object Words {
    private val splitter = Regex("[^\\p{L}\\p{N}]+")

    /** Common words that say nothing about what a note is about. */
    val stop: Set<String> = """
        a about above after again against all almost also although always am among an and another any anyone
        anything anyway are aren around as at away back be became because become been before being below
        between both but by can cannot cant could couldnt did didnt do does doesnt doing done dont down
        during each either else enough even ever every everything few for from further get gets getting
        got gotta had hadnt has hasnt have havent having he her here hers herself him himself his how however
        i id if ill im in into is isnt it its itself ive just keep kind kinda know last least less let lets
        like likely little lot lots made make makes making many may maybe me might mine more most much must
        my myself need needs never new next no nor not nothing now of off often oh ok okay on once one only
        or other others our ours ourselves out over own pretty probably put quite rather really right said
        same say says see seem seems shall she should shouldnt since so some something somehow sometimes
        soon still stuff such sure take than that thats the their theirs them themselves then there theres
        these they theyre thing things think this those though thought through thru to today together tomorrow
        too toward try trying under until up upon us use used using very want wants was wasnt way we well
        went were werent what whatever when where whether which while who whole whom whose why will with
        without wont would wouldnt yeah yes yet you youll your youre yours yourself
        week weeks day days time times year years good great better best bad nice cool idea ideas note notes
        remember forget call buy order check look find fix start finish thinking gonna wanna
    """.trim().split(Regex("\\s+")).toSet()

    /** Lowercase words with apostrophes dropped ("don't" -> "dont"). */
    fun raw(text: String): List<String> =
        text.lowercase().replace("'", "").replace("’", "").split(splitter).filter { it.isNotEmpty() }

    /** The meaning-carrying words of [text], each cut to its root. */
    fun keys(text: String): List<String> =
        raw(text).filter { it.length >= 3 && it !in stop && !it.all(Char::isDigit) }.map(::stem)

    /** A light English stemmer: enough to treat "batteries", "battery" and "wiring", "wire" as the same. */
    fun stem(w: String): String {
        var s = w
        when {
            s.length > 4 && s.endsWith("ies") -> s = s.dropLast(3) + "y"
            s.length > 4 && s.endsWith("sses") -> s = s.dropLast(2)
            s.length > 3 && s.endsWith("s") && !s.endsWith("ss") && !s.endsWith("us") && !s.endsWith("is") -> s = s.dropLast(1)
        }
        when {
            s.length > 5 && s.endsWith("ing") -> s = undouble(s.dropLast(3))
            s.length > 4 && s.endsWith("ed") -> s = undouble(s.dropLast(2))
        }
        if (s.length > 4 && s.endsWith("e")) s = s.dropLast(1)
        return s
    }

    private fun undouble(s: String): String =
        if (s.length > 3 && s[s.length - 1] == s[s.length - 2] && s.last() !in "lsz") s.dropLast(1) else s

    /** For each root, the plain word people used most often, so names read naturally. */
    fun surfaceForms(texts: Collection<String>): Map<String, String> {
        val counts = HashMap<String, HashMap<String, Int>>()
        for (t in texts) for (w in raw(t)) {
            if (w.length < 3 || w in stop || w.all(Char::isDigit)) continue
            counts.getOrPut(stem(w)) { HashMap() }.merge(w, 1, Int::plus)
        }
        return counts.mapValues { (_, words) ->
            words.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.length }.thenBy { it.key }).first().key
        }
    }
}

/** A weighted bag of words: how strongly each root speaks for a piece of text. */
class Vec(val w: Map<String, Double>) {
    val norm: Double = sqrt(w.values.sumOf { it * it })

    fun cosine(o: Vec): Double {
        if (norm == 0.0 || o.norm == 0.0) return 0.0
        val (small, big) = if (w.size <= o.w.size) w to o.w else o.w to w
        var dot = 0.0
        for ((k, v) in small) big[k]?.let { dot += v * it }
        return dot / (norm * o.norm)
    }

    /** Scaled to length 1, so a long note doesn't outweigh a short one when added up. */
    fun unit(): Vec = if (norm == 0.0) this else Vec(w.mapValues { it.value / norm })

    operator fun plus(o: Vec): Vec {
        val out = HashMap(w)
        for ((k, v) in o.w) out.merge(k, v, Double::plus)
        return Vec(out)
    }

    fun top(n: Int): List<String> =
        w.entries.sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key }).take(n).map { it.key }

    companion object {
        val EMPTY = Vec(emptyMap())
    }
}

/**
 * Weighs words by how rare they are across everything written: "battery" says
 * more about a note than "house" when every other note mentions the house.
 */
class Corpus(texts: Collection<String>) {
    private val docs = texts.size.coerceAtLeast(1)
    private val df: Map<String, Int> = HashMap<String, Int>().apply {
        for (t in texts) for (k in Words.keys(t).toSet()) merge(k, 1, Int::plus)
    }

    fun idf(key: String): Double = ln(1.0 + docs.toDouble() / (1 + (df[key] ?: 0)))

    fun vec(text: String): Vec {
        val tf = HashMap<String, Double>()
        for (k in Words.keys(text)) tf.merge(k, 1.0, Double::plus)
        // Repeating a word helps a little, not linearly.
        return Vec(tf.mapValues { (k, n) -> (1.0 + ln(n)) * idf(k) })
    }
}
