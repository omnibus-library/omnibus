package com.omnibus.omnibus.feature.bookdetail.highlights

import com.omnibus.omnibus.data.highlights.Highlight
import com.omnibus.omnibus.data.highlights.HighlightColor
import java.util.Collections
import java.util.WeakHashMap

/** What a search looks in. */
enum class SearchScope { Both, Passages, Notes }

/** How the All list is ordered. */
enum class HighlightSort { Book, Newest, Oldest, Color, Notes }

/**
 * What the tab shows of the book's highlights.
 *
 * @property color Keeps only this colour; null keeps every colour.
 * @property query An empty or blank query keeps every highlight and ignores [scope].
 */
data class HighlightFilter(
    val color: HighlightColor?,
    val scope: SearchScope,
    val query: String,
    val hasNote: Boolean = false,
)

private const val SPACE = "[\\s\\p{Z}]+"
private val SPACES = Regex(SPACE)

/** What a reader never sees of a note's Markdown: a `||spoiler||`, a link's address (its label stays), an autolink. */
private val HIDDEN_IN_NOTE = Regex("""\|\|.*?\|\||\[([^\]]*)]\([^)]*\)|<https?://[^>\s]*>""", RegexOption.DOT_MATCHES_ALL)

/** A note as the reader sees it, with where each of its characters sits in the raw Markdown. */
private class VisibleNote(val text: String, val rawIndex: IntArray)

private fun visibleNote(note: String): VisibleNote {
    val text = StringBuilder()
    val raw = ArrayList<Int>()
    fun keep(range: IntRange) {
        for (i in range) {
            text.append(note[i])
            raw += i
        }
    }
    var cursor = 0
    for (hidden in HIDDEN_IN_NOTE.findAll(note)) {
        keep(cursor until hidden.range.first)
        hidden.groups[1]?.let { keep(it.range) }
        cursor = hidden.range.last + 1
    }
    keep(cursor until note.length)
    return VisibleNote(text.toString(), raw.toIntArray())
}

private val noteTexts = Collections.synchronizedMap(WeakHashMap<Highlight, String>())

/** The text of [highlight]'s note that a search may match, kept so typing doesn't strip every note again. */
private fun noteSearchText(highlight: Highlight): String =
    noteTexts.getOrPut(highlight) { visibleNote(highlight.note.orEmpty()).text }

private fun Highlight.hasNote() = !note.isNullOrBlank()

/** [query] as one case-insensitive pattern whose words match across any run of whitespace; null when it has no words. */
private fun queryRegex(query: String): Regex? {
    val words = query.trim().split(SPACES).filter { it.isNotEmpty() }
    if (words.isEmpty()) return null
    return Regex(words.joinToString(SPACE) { Regex.escape(it) }, RegexOption.IGNORE_CASE)
}

private fun matches(highlight: Highlight, query: Regex, scope: SearchScope): Boolean =
    (scope != SearchScope.Notes && highlight.text?.let(query::containsMatchIn) == true) ||
        (scope != SearchScope.Passages && query.containsMatchIn(noteSearchText(highlight)))

/** The highlights that pass the colour, has-a-note and search filters, in the order given. */
internal fun filterHighlights(list: List<Highlight>, filter: HighlightFilter): List<Highlight> {
    val query = queryRegex(filter.query)
    return list.filter { highlight ->
        (filter.color == null || highlight.color == filter.color) &&
            (!filter.hasNote || highlight.hasNote()) &&
            (query == null || matches(highlight, query, filter.scope))
    }
}

/** The ranges of [query] in [text], ignoring case and spanning whitespace runs; none for a blank query. */
internal fun matchRanges(text: String, query: String): List<IntRange> =
    queryRegex(query)?.findAll(text)?.map { it.range }?.toList().orEmpty()

/** A highlight with its CFI read once, so sorting doesn't parse it on every comparison. */
private class Placed(val highlight: Highlight) {
    val steps: List<Int>? = highlight.location?.let(::cfiDocSteps)
}

/**
 * The ranges of [query] in the raw Markdown [note], for the matches in what the reader sees: a spoiler's text and a
 * link's address are never marked, and a match that spans one is split into the runs on either side.
 */
internal fun noteMatchRanges(note: String, query: String): List<IntRange> {
    val visible = visibleNote(note)
    return matchRanges(visible.text, query).flatMap { match ->
        val runs = mutableListOf<IntRange>()
        var start = visible.rawIndex[match.first]
        var previous = start
        for (i in match.first + 1..match.last) {
            val raw = visible.rawIndex[i]
            if (raw != previous + 1) {
                runs += start..previous
                start = raw
            }
            previous = raw
        }
        runs.add(start..previous)
        runs
    }
}

/** Spine document first (none last); within one, where the range starts, an unreadable position after the readable ones. */
private fun byPlace(a: Placed, b: Placed): Int {
    if (a.highlight.spineIndex != b.highlight.spineIndex) {
        val first = a.highlight.spineIndex ?: return 1
        val second = b.highlight.spineIndex ?: return -1
        return first.compareTo(second)
    }
    val at = a.steps
    val bt = b.steps
    if (at == null || bt == null) return if (at == bt) 0 else if (at == null) 1 else -1
    val aFirst = notAfter(at, bt)
    return if (aFirst == notAfter(bt, at)) 0 else if (aFirst) -1 else 1
}

private val oldestFirst = compareBy<Placed>({ it.highlight.createdAtMillis ?: 0L }, { it.highlight.id })

private val bookOrder = Comparator<Placed>(::byPlace).then(oldestFirst)

/** A sorted copy of [list]; [list] itself is left as it was. */
internal fun sortHighlights(list: List<Highlight>, sort: HighlightSort): List<Highlight> = list.map(::Placed).sortedWith(
    when (sort) {
        HighlightSort.Book -> bookOrder
        HighlightSort.Oldest -> oldestFirst
        HighlightSort.Newest -> oldestFirst.reversed()
        HighlightSort.Color -> compareBy<Placed> { it.highlight.color.ordinal }.then(bookOrder)
        HighlightSort.Notes -> compareBy<Placed> { if (it.highlight.hasNote()) 0 else 1 }.then(bookOrder)
    },
).map { it.highlight }
