package forge3d.core

import kotlin.math.abs
import kotlin.test.*
import org.junit.Test

class CutTest {
    private fun volume(m: Mesh) = m.f.sumOf { f -> (1 until f.v.size - 1).sumOf { m.p[f.v[0]].dot(m.p[f.v[it]].cross(m.p[f.v[it + 1]])) } } / 6.0
    private fun solid(m: Mesh, v: Double? = null) { val r = MeshCheck.inspect(m); assertEquals(true, r["manifold"], r.toString()); if (v == null) assertTrue(volume(m) > 0) else assertTrue(abs(volume(m) - v) < 1e-6, "${volume(m)}") }
    private fun cube(ed: Editor) = ed.addPrimitive("cube", emptyMap<String, Any?>(), null, null).also { it.mesh = Primitives.cube(2.0, 2.0, 2.0) }
    @Test fun sliceMakesTwoSolids() { val ed = Editor(); val a = cube(ed); val b = ed.slice(a.id, Vec3.ZERO, Vec3(1.0, 0.0, 0.0)); solid(a.mesh, 4.0); solid(b.mesh, 4.0); ed.undo(); assertEquals(1, ed.scene.objects.size) }
    @Test fun section() { val ed = Editor(); val s = ed.crossSection(cube(ed).id, Vec3.ZERO, Vec3(0.0, 1.0, 0.0)); assertEquals(1, s.mesh.f.size) }
    @Test fun radialCutKeepsVolume() { val ed = Editor(); val a = cube(ed); ed.radialCut(a.id, 1, 4); solid(a.mesh, 8.0) }
    @Test fun radialArray() { assertEquals(24, Generators.radialArray(Primitives.cube(1.0, 1.0, 1.0), 4, 1).f.size) }
    @Test fun gear() { solid(Generators.gear(12, 1.0, 0.2, 0.25, 0.3)) }
    @Test fun sliceHollowGear() {
        val ed = Editor(); val a = ed.addPrimitive("cube", emptyMap<String, Any?>(), null, null); a.mesh = Generators.gear(12, 1.0, 0.2, 0.4, 0.6)
        val whole = volume(a.mesh); val b = ed.slice(a.id, Vec3.ZERO, Vec3(0.0, 1.0, 0.0))
        for (m in listOf(a.mesh, b.mesh)) { solid(m, whole / 2); assertEquals(0, MeshCheck.inspect(m)["degenerate_faces"]) }
    }
}
