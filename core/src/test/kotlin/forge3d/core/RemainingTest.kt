package forge3d.core

import kotlin.test.*
import org.junit.Test

class RemainingTest {
    private fun cube() = Primitives.cube(2.0, 2.0, 2.0)
    private fun closed(m: Mesh) { val r = MeshCheck.inspect(m); assertEquals(true, r["manifold"], r.toString()) }
    @Test fun ringAndCorner() {
        val m = cube(); val f = m.f[0].v; assertEquals(4, Remaining.edgeRing(m, MeshEdit.key(f[0], f[1])).size)
        Remaining.bevelVertex(m, 0, 0.3); closed(m); assertEquals(7, m.f.size); assertEquals(10, m.p.size)
    }
    @Test fun spinAndSkin() {
        val m = cube(); val f = m.f[0].v; Remaining.spin(m, setOf(MeshEdit.key(f[0], f[1])), 1, 90.0, 4); assertEquals(10, m.f.size)
        val s = Remaining.skin(cube(), 0.1); closed(s); assertEquals(72, s.f.size); assertTrue(s.signedVolume() > 0)
    }
    @Test fun profileCutAndSurfaceSnap() {
        val ed = Editor(); val a = ed.addPrimitive("cube", emptyMap<String, Any?>(), null, null); a.mesh = cube()
        ed.profileCut(a.id, listOf(Vec3(-0.5, -2.0, -0.5), Vec3(0.5, -2.0, -0.5), Vec3(0.0, -2.0, 0.5)), Vec3(0.0, 4.0, 0.0))
        closed(a.mesh); assertEquals(7.0, a.mesh.signedVolume(), 1e-4)
        assertEquals(Vec3(0.0, 1.0, 0.0), Remaining.closest(Vec3(0.0, 3.0, 0.0), cube().p, cube().f, true))
    }
}
