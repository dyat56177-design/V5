package forge3d.core

import kotlin.math.abs
import kotlin.test.*
import org.junit.Test

class UnfoldTest {
    private fun area(f: Face) = abs(f.uv.indices.sumOf { val a = f.uv[it]; val b = f.uv[(it + 1) % f.uv.size]; a.u * b.v - b.u * a.v }) / 2
    private fun check(m: Mesh, islands: Int) {
        assertEquals(islands, Uv.islands(m).size)
        assertTrue(m.f.all { f -> f.uv.all { it.u in -1e-9..1.000001 && it.v in -1e-9..1.000001 } })
        assertTrue(m.f.all { abs(area(it) - area(m.f[0])) < 1e-9 && area(it) > 0.001 })
    }
    @Test fun cubeNet() { val m = Primitives.cube(2.0, 2.0, 2.0); Uv.unfold(m, emptySet()); check(m, 1) }
    @Test fun sharpAngleSplitsFaces() { val m = Primitives.cube(2.0, 2.0, 2.0); Uv.unfold(m, emptySet(), 45.0); check(m, 6) }
}
