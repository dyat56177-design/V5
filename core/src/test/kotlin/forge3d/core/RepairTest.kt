package forge3d.core

import kotlin.test.*
import org.junit.Test

class RepairTest {
    private fun cube() = Primitives.cube(2.0, 2.0, 2.0)
    @Test fun findsSelfIntersection() {
        assertEquals(0, MeshCheck.selfIntersections(cube()))
        val a = cube(); val b = cube(); val n = a.p.size
        a.p.addAll(b.p.map { it + Vec3(0.7, 0.6, 0.5) }); b.f.forEach { f -> a.f.add(Face(IntArray(f.v.size) { n + f.v[it] }, f.uv.copyOf(), 0)) }
        assertTrue(MeshCheck.selfIntersections(a) > 0)
    }
    @Test fun splitDetachesOneFace() { val m = cube(); val f = m.f[0].v
        assertEquals(4, FaceOps.edgeSplit(m, f.indices.map { MeshEdit.key(f[it], f[(it + 1) % 4]) }.toSet())); assertEquals(8, MeshCheck.inspect(m)["open_edges"]) }
    @Test fun offsetAndSimilar() {
        val m = cube(); FaceOps.offset(m, setOf(0), 0.5); assertEquals(true, MeshCheck.inspect(m)["manifold"])
        assertEquals(setOf(0), FaceOps.adjust(cube(), setOf(0), "similar_normal")); assertEquals(6, FaceOps.adjust(cube(), setOf(0), "similar_area").size)
    }
}
