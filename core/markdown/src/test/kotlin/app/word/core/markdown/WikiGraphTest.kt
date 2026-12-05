package app.word.core.markdown

import app.word.core.markdown.WikiGraph.EdgeKind
import app.word.core.markdown.WikiGraph.Kind
import app.word.core.markdown.WikiTest.bookNames
import app.word.core.markdown.WikiTest.note
import app.word.core.markdown.WikiTest.parser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class WikiGraphTest {
    private val notes = listOf(
        note("a", "Alpha", "[[Beta]] [[Topic X]] #t1 [[John 3:16]]", updated = 4),
        note("b", "Beta", "[[Gamma]] #t1", updated = 3),
        note("c", "Gamma", "[[Delta]]", updated = 2),
        note("d", "Delta", "end", updated = 1),
        note("o", "Orphan", "alone", updated = 0),
    )
    private val index = WikiIndex.build(notes, parser)
    private fun graph(books: Boolean = false, orphans: Boolean = false) =
        WikiGraph.build(index, { bookNames[it] ?: "?" }, books, orphans)

    @Test fun nodesAndEdgesOfAllKinds() {
        val g = graph()
        assertEquals(setOf("n:a", "n:b", "n:c", "n:d", "t:topic x", "g:t1"), g.nodes.map { it.id }.toSet())
        assertEquals(Kind.TOPIC, g.nodes.first { it.id == "t:topic x" }.kind)
        assertEquals("#t1", g.nodes.first { it.kind == Kind.TAG }.label)
        assertEquals(3, g.edges.count { it.kind == EdgeKind.LINK && g.nodes[it.a].kind == Kind.NOTE && g.nodes[it.b].kind == Kind.NOTE })
        assertEquals(2, g.edges.count { it.kind == EdgeKind.TAG })
        assertTrue(g.edges.none { it.kind == EdgeKind.VERSE })
    }

    @Test fun orphansAreOptional() {
        assertFalse(graph().nodes.any { it.id == "n:o" })
        assertTrue(graph(orphans = true).nodes.any { it.id == "n:o" })
    }

    @Test fun bookNodesGroupVerseLinksBehindAToggle() {
        val g = graph(books = true)
        val book = g.nodes.single { it.kind == Kind.BOOK }
        assertEquals("John", book.label); assertEquals("43", book.ref)
        assertEquals(1, g.edges.count { it.kind == EdgeKind.VERSE })
        assertTrue(graph().nodes.none { it.kind == Kind.BOOK })
    }

    @Test fun degreeCountsEdges() {
        val g = graph()
        assertEquals(3, g.nodes.first { it.id == "n:a" }.degree) // Beta, topic, tag
    }

    @Test fun edgesAreNotDuplicatedWhenLinkedBothWays() {
        val i = WikiIndex.build(listOf(note("a", "A", "[[B]] [[B]]"), note("b", "B", "[[A]]")), parser)
        val g = WikiGraph.build(i, { "?" })
        assertEquals(1, g.edges.size)
    }

    @Test fun localGraphDepthOneAndTwo() {
        val g = graph()
        assertEquals(setOf("n:b", "n:a", "n:c", "g:t1"), g.local("n:b", 1).nodes.map { it.id }.toSet())
        assertEquals(setOf("n:a", "n:b", "n:c", "n:d", "t:topic x", "g:t1"), g.local("n:b", 2).nodes.map { it.id }.toSet())
        val l = g.local("n:d", 1)
        assertEquals(setOf("n:d", "n:c"), l.nodes.map { it.id }.toSet())
        assertEquals(1, l.edges.size)
        assertTrue(l.edges.all { it.a in l.nodes.indices && it.b in l.nodes.indices })
        assertEquals(1, l.nodes.first { it.id == "n:d" }.degree)
    }

    @Test fun localGraphOfUnknownNodeIsEmpty() {
        assertTrue(graph().local("n:zzz", 2).nodes.isEmpty())
    }

    @Test fun neighbours() {
        val g = graph()
        val b = g.indexOf("n:b")
        assertEquals(setOf("n:a", "n:c", "g:t1"), g.neighbours(b).map { g.nodes[it].id }.toSet())
    }

    // ----- layout ----------------------------------------------------------------------------------------------

    private fun chain(n: Int) = (0 until n - 1).map { WikiGraph.Edge(it, it + 1, EdgeKind.LINK) }

    @Test fun layoutSettlesWithinItsIterationCap() {
        val l = ForceLayout(100, chain(100), maxIterations = 300)
        var steps = 0
        while (!l.settled) { l.step(); steps++ }
        assertTrue(steps <= 300)
        l.step() // a settled layout stays put
        assertEquals(steps, l.iteration)
    }

    @Test fun layoutStaysFinite() {
        val edges = (0 until 200).map { WikiGraph.Edge(it, (it * 7 + 3) % 200, EdgeKind.LINK) }.filter { it.a != it.b }
        val l = ForceLayout(200, edges)
        l.settle()
        for (i in 0 until 200) { assertTrue(l.x[i].isFinite()); assertTrue(l.y[i].isFinite()) }
    }

    @Test fun connectedNodesEndUpNearTheRestLength() {
        val l = ForceLayout(2, listOf(WikiGraph.Edge(0, 1, EdgeKind.LINK)), spacing = 70f)
        l.settle()
        val d = hypot(l.x[0] - l.x[1], l.y[0] - l.y[1])
        assertTrue("distance $d", d in 40f..140f)
    }

    @Test fun unconnectedNodesDoNotOverlap() {
        val l = ForceLayout(30, emptyList())
        l.settle()
        var min = Float.MAX_VALUE
        for (i in 0 until 30) for (j in i + 1 until 30) min = minOf(min, hypot(l.x[i] - l.x[j], l.y[i] - l.y[j]))
        assertTrue("closest pair $min", min > 10f)
    }

    @Test fun layoutIsDeterministic() {
        val a = ForceLayout(60, chain(60)).also { it.settle() }
        val b = ForceLayout(60, chain(60)).also { it.settle() }
        assertTrue(a.x.contentEquals(b.x)); assertTrue(a.y.contentEquals(b.y))
    }

    @Test fun coincidentNodesSeparate() {
        val l = ForceLayout(2, emptyList())
        l.x[0] = 5f; l.y[0] = 5f; l.x[1] = 5f; l.y[1] = 5f
        l.settle()
        assertTrue(hypot(l.x[0] - l.x[1], l.y[0] - l.y[1]) > 1f)
    }

    @Test fun fewHundredNodesLayOutFast() {
        val n = 500
        val edges = (1 until n).map { WikiGraph.Edge(it, (it * 31) % it, EdgeKind.LINK) }
        val l = ForceLayout(n, edges)
        val t = System.nanoTime()
        l.settle()
        val ms = (System.nanoTime() - t) / 1_000_000
        assertTrue("took $ms ms", ms < 5_000)
    }

    @Test fun emptyAndSingleNodeLayouts() {
        ForceLayout(0, emptyList()).settle()
        val one = ForceLayout(1, emptyList()).also { it.settle() }
        assertTrue(one.x[0].isFinite())
    }
}
