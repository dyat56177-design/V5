package forge3d.core

import kotlin.test.assertEquals
import org.junit.Test

class FaceOpsTest {
    private fun cube() = Primitives.cube(2.0, 2.0, 2.0)
    private fun closed(m: Mesh, faces: Int) { assertEquals(faces, m.f.size); assertEquals(true, MeshCheck.inspect(m)["manifold"]) }
    @Test fun poke() { val m = cube(); FaceOps.poke(m, setOf(0)); closed(m, 9) }
    @Test fun fill() { val m = cube(); m.f.removeAt(0); assertEquals(1, FaceOps.fillHoles(m)); closed(m, 6) }
    @Test fun connect() { val m = cube(); FaceOps.connect(m, m.f[0].v[0], m.f[0].v[2]); closed(m, 7) }
    @Test fun duplicate() { val m = cube(); FaceOps.duplicate(m, setOf(0)); assertEquals(7, m.f.size); assertEquals(12, m.p.size) }
    @Test fun selection() { val m = cube(); assertEquals(5, FaceOps.adjust(m, setOf(0), "grow").size); assertEquals(5, FaceOps.adjust(m, setOf(0), "invert").size); assertEquals(0, FaceOps.adjust(m, setOf(0), "shrink").size) }
}
