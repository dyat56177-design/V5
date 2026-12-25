package forge3d.core

import kotlin.test.*
import org.junit.Test

class ShapesTest {
    private fun volume(m: Mesh) = m.f.sumOf { f -> (1 until f.v.size - 1).sumOf { m.p[f.v[0]].dot(m.p[f.v[it]].cross(m.p[f.v[it + 1]])) } } / 6.0
    private fun solid(m: Mesh) { val r = MeshCheck.inspect(m); assertEquals(true, r["manifold"], r.toString()); assertEquals(0, r["degenerate_faces"]); assertTrue(volume(m) > 0); assertEquals(0, MeshCheck.selfIntersections(m)) }
    private fun cube() = Primitives.cube(2.0, 2.0, 2.0)
    @Test fun individual() { val m = cube(); Shapes.individual(m, (0 until 6).toSet(), 0.25, 0.3); solid(m); assertEquals(30, m.f.size) }
    @Test fun bridgeMakesATunnel() {
        val m = cube(); val top = m.f.indices.first { m.faceNormal(it).y > 0.9 }; val bottom = m.f.indices.first { m.faceNormal(it).y < -0.9 }
        Shapes.individual(m, setOf(top, bottom), 0.5, 0.0); Shapes.bridge(m, top, bottom); solid(m); assertEquals(6.0, volume(m), 1e-9)
    }
    @Test fun generators() { solid(Shapes.roundedBox(2.0, 1.0, 1.5, 0.15, 3)); solid(Shapes.arch(0.8, 1.2, 0.4, 12)) }
}
