package app.word.core.markdown

import app.word.core.markdown.WikiIndex.Target

/**
 * The wiki as a graph for the graph view: notes, topics and tags are nodes, links / tag membership / verse
 * references are edges. Built from a [WikiIndex]; pure Kotlin so it can be tested without a screen.
 */
class WikiGraph(val nodes: List<Node>, val edges: List<Edge>) {
    enum class Kind { NOTE, TOPIC, TAG, BOOK }
    enum class EdgeKind { LINK, TAG, VERSE }

    /** [ref] is what the node stands for: a note id, topic key, tag key or book id. */
    data class Node(val id: String, val kind: Kind, val label: String, val ref: String, val degree: Int)

    /** An undirected edge between node indices [a] and [b]. */
    data class Edge(val a: Int, val b: Int, val kind: EdgeKind)

    private val adjacency: Array<IntArray> by lazy {
        val lists = Array(nodes.size) { ArrayList<Int>() }
        for (e in edges) { lists[e.a] += e.b; lists[e.b] += e.a }
        Array(nodes.size) { lists[it].toIntArray() }
    }

    fun neighbours(node: Int): IntArray = adjacency[node]

    fun indexOf(id: String): Int = nodes.indexOfFirst { it.id == id }

    /** The graph within [depth] hops of [centerId] (1 or 2 in the UI); empty when the node does not exist. */
    fun local(centerId: String, depth: Int): WikiGraph {
        val start = indexOf(centerId)
        if (start < 0) return WikiGraph(emptyList(), emptyList())
        val dist = HashMap<Int, Int>().apply { put(start, 0) }
        var frontier = listOf(start)
        for (d in 1..depth) {
            val next = ArrayList<Int>()
            for (n in frontier) for (m in neighbours(n)) if (dist.putIfAbsent(m, d) == null) next += m
            frontier = next
        }
        val keep = dist.keys.sorted()
        val remap = keep.withIndex().associate { (new, old) -> old to new }
        val kept = edges.filter { it.a in remap && it.b in remap }.map { Edge(remap.getValue(it.a), remap.getValue(it.b), it.kind) }
        val degree = IntArray(keep.size).also { d -> kept.forEach { d[it.a]++; d[it.b]++ } }
        return WikiGraph(keep.mapIndexed { i, old -> nodes[old].copy(degree = degree[i]) }, kept)
    }

    companion object {
        /**
         * [includeBooks] adds one node per Bible book that notes link verses in; [includeOrphans] keeps notes
         * (and tags) that connect to nothing.
         */
        fun build(
            index: WikiIndex,
            bookName: (Int) -> String,
            includeBooks: Boolean = false,
            includeOrphans: Boolean = false,
        ): WikiGraph {
            val ids = LinkedHashMap<String, Int>()
            val kinds = ArrayList<Kind>()
            val labels = ArrayList<String>()
            val refs = ArrayList<String>()
            fun node(id: String, kind: Kind, label: String, ref: String): Int = ids.getOrPut(id) {
                kinds += kind; labels += label; refs += ref
                ids.size
            }
            val seen = HashSet<Triple<Int, Int, EdgeKind>>()
            val edges = ArrayList<Edge>()
            fun edge(a: Int, b: Int, kind: EdgeKind) {
                if (a == b) return
                if (seen.add(Triple(minOf(a, b), maxOf(a, b), kind))) edges += Edge(a, b, kind)
            }

            val noteNode = HashMap<String, Int>()
            fun noteIndex(id: String): Int = noteNode.getOrPut(id) {
                val n = index.note(id)!!
                node("n:$id", Kind.NOTE, noteLabel(n), id)
            }
            for (n in index.notes) {
                val from = noteIndex(n.id)
                for (o in index.outgoing(n.id)) when (val t = o.target) {
                    is Target.Note -> edge(from, noteIndex(t.id), EdgeKind.LINK)
                    is Target.Topic -> edge(from, node("t:${t.key}", Kind.TOPIC, index.topic(t.key)?.name ?: t.key, t.key), EdgeKind.LINK)
                    is Target.Verse -> {}
                    is Target.Book -> {}
                }
                for (tag in index.tagsOf(n.id)) {
                    edge(from, node("g:${WikiSyntax.key(tag)}", Kind.TAG, "#$tag", WikiSyntax.key(tag)), EdgeKind.TAG)
                }
                if (includeBooks) for (book in index.booksOf(n.id)) {
                    edge(from, node("b:$book", Kind.BOOK, bookName(book), book.toString()), EdgeKind.VERSE)
                }
            }
            val degree = IntArray(ids.size).also { d -> edges.forEach { d[it.a]++; d[it.b]++ } }
            val idList = ids.keys.toList()
            val all = List(idList.size) { Node(idList[it], kinds[it], labels[it], refs[it], degree[it]) }
            if (includeOrphans) return WikiGraph(all, edges)
            val keep = all.indices.filter { degree[it] > 0 }
            val remap = keep.withIndex().associate { (new, old) -> old to new }
            return WikiGraph(keep.map { all[it] }, edges.map { Edge(remap.getValue(it.a), remap.getValue(it.b), it.kind) })
        }

        private fun noteLabel(n: WikiNote): String {
            val t = n.title.trim()
            if (t.isNotEmpty()) return t
            val first = n.body.lineSequence().map { it.trim().trimStart('#', ' ') }.firstOrNull { it.isNotEmpty() }
            return first?.take(24) ?: "Untitled"
        }
    }
}

/**
 * Force-directed layout that runs a step at a time. Nodes repel (only those within a cut-off, found through a
 * spatial grid so a few hundred nodes stay cheap), edges pull toward a rest length, a weak gravity keeps components
 * together, and the whole thing cools until [settled] or [maxIterations]. Starts from a deterministic spiral, so the
 * same graph always lays out the same way.
 */
class ForceLayout(
    private val count: Int,
    private val edges: List<WikiGraph.Edge>,
    val maxIterations: Int = 300,
    private val spacing: Float = 70f,
) {
    val x = FloatArray(count)
    val y = FloatArray(count)
    private val vx = FloatArray(count)
    private val vy = FloatArray(count)
    private val fx = FloatArray(count)
    private val fy = FloatArray(count)
    private val grid = HashMap<Long, ArrayList<Int>>()
    private var alpha = 1f

    var iteration = 0
        private set

    val settled: Boolean get() = iteration >= maxIterations || alpha < MIN_ALPHA

    init {
        for (i in 0 until count) {
            val angle = i * GOLDEN_ANGLE
            val r = spacing * 0.8f * kotlin.math.sqrt(i + 1f)
            x[i] = kotlin.math.cos(angle) * r
            y[i] = kotlin.math.sin(angle) * r
        }
    }

    /** Runs one iteration; does nothing once [settled]. */
    fun step() {
        if (settled) return
        fx.fill(0f); fy.fill(0f)
        repel()
        for (e in edges) {
            val dx = x[e.b] - x[e.a]
            val dy = y[e.b] - y[e.a]
            val d = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(0.01f)
            val pull = (d - spacing) * SPRING / d
            fx[e.a] += dx * pull; fy[e.a] += dy * pull
            fx[e.b] -= dx * pull; fy[e.b] -= dy * pull
        }
        val maxMove = spacing * 0.4f
        for (i in 0 until count) {
            fx[i] -= x[i] * GRAVITY
            fy[i] -= y[i] * GRAVITY
            vx[i] = ((vx[i] + fx[i]) * DAMPING).coerceIn(-maxMove, maxMove)
            vy[i] = ((vy[i] + fy[i]) * DAMPING).coerceIn(-maxMove, maxMove)
            x[i] += vx[i] * alpha
            y[i] += vy[i] * alpha
        }
        alpha *= COOLING
        iteration++
    }

    /** Runs to rest (at most [maxIterations] steps). */
    fun settle() {
        while (!settled) step()
    }

    private fun repel() {
        val cutoff = spacing * 3f
        grid.values.forEach { it.clear() }
        for (i in 0 until count) grid.getOrPut(cell(x[i], y[i], cutoff)) { ArrayList() } += i
        for (i in 0 until count) {
            val cx = kotlin.math.floor(x[i] / cutoff).toInt()
            val cy = kotlin.math.floor(y[i] / cutoff).toInt()
            for (gx in cx - 1..cx + 1) for (gy in cy - 1..cy + 1) {
                val bucket = grid[key(gx, gy)] ?: continue
                for (j in bucket) {
                    if (j <= i) continue
                    var dx = x[i] - x[j]
                    var dy = y[i] - y[j]
                    var d2 = dx * dx + dy * dy
                    if (d2 > cutoff * cutoff) continue
                    if (d2 < 0.01f) { dx = (i - j) * 0.1f; dy = 0.1f; d2 = dx * dx + dy * dy }
                    val d = kotlin.math.sqrt(d2)
                    val push = spacing * spacing * REPULSION / d2
                    fx[i] += dx / d * push; fy[i] += dy / d * push
                    fx[j] -= dx / d * push; fy[j] -= dy / d * push
                }
            }
        }
    }

    private fun cell(px: Float, py: Float, size: Float) = key(kotlin.math.floor(px / size).toInt(), kotlin.math.floor(py / size).toInt())
    private fun key(cx: Int, cy: Int): Long = (cx.toLong() shl 32) xor (cy.toLong() and 0xffffffffL)

    private companion object {
        const val GOLDEN_ANGLE = 2.3999632f
        const val MIN_ALPHA = 0.02f
        const val COOLING = 0.985f
        const val DAMPING = 0.6f
        const val SPRING = 0.12f
        const val GRAVITY = 0.01f
        const val REPULSION = 0.25f
    }
}
