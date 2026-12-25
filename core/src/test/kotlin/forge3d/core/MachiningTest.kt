package forge3d.core

import kotlin.math.abs
import kotlin.test.*
import org.junit.Test

class MachiningTest {
    private fun volume(m: Mesh) = m.f.sumOf { f -> (1 until f.v.size - 1).sumOf { m.p[f.v[0]].dot(m.p[f.v[it]].cross(m.p[f.v[it + 1]])) } } / 6.0
    private fun good(m: Mesh) { val r = MeshCheck.inspect(m); assertEquals(true, r["manifold"], r.toString()); assertEquals(0, MeshCheck.selfIntersections(m, 500000), "triangles ${m.triangleCount()}"); println("TRIANGLES ${m.triangleCount()}") }
    @Test fun chamferedPocketVolume() {
        val m = Machining.cut(Primitives.cube(4.0, 1.0, 3.0), Machining.rectangle(2.0, 1.4), 0.0, 0.0, 0.3, 0.05, 1); good(m)
        assertTrue(abs(volume(m) - (12.0 - 2.0 * 1.4 * 0.3 - 3.4 * 0.0025 - 4 * 0.000125 / 3)) < 1e-6, "${volume(m)}")
    }
    @Test fun roundedHousingThroughTheTools() {
        val ed = Editor(); val tools = ToolDispatcher(ed)
        val o = ed.addPrimitive("cube", emptyMap<String, Any?>(), null, null); o.mesh = Primitives.cube(4.0, 1.0, 3.0)
        for ((x, z) in listOf(-1.6 to -1.1, -1.6 to 1.1, 1.6 to -1.1, 1.6 to 1.1)) {
            val r = tools.call("drill_hole", mapOf("object_id" to o.id, "x" to x, "z" to z, "radius" to 0.15, "bevel" to 0.05, "bevel_segments" to 4)); assertEquals(true, r["ok"], r.toString()) }
        val r = tools.call("cut_pocket", mapOf("object_id" to o.id, "width" to 2.0, "length" to 1.4, "depth" to 0.3, "bevel" to 0.06, "bevel_segments" to 4)); assertEquals(true, r["ok"], r.toString())
        good(ed.obj(o.id).mesh)
        assertEquals(false, tools.call("optimize_mesh", mapOf("object_id" to o.id))["ok"])
        good(ed.obj(o.id).mesh)
    }
    @Test fun flatRegionsStayLight() {
        val m = Machining.cut(Primitives.cube(4.0, 1.0, 3.0), Machining.circle(0.4, 32), 0.0, 0.0, 0.0, 0.0, 1)
        Simplify.coplanar(m); good(m); assertTrue(m.triangleCount() <= 300, "triangles ${m.triangleCount()}")
    }
    @Test fun holeCircleIsOneUndoStep() {
        val ed = Editor(); val o = ed.addPrimitive("cube", emptyMap<String, Any?>(), null, null); o.mesh = Primitives.cube(4.0, 0.5, 4.0)
        ed.holeCircle(o.id, 6, 1.4, 0.2, 0.0, 0.0, 0.0, 0.03, 1); good(ed.obj(o.id).mesh)
        ed.undo(); assertEquals(6, ed.obj(o.id).mesh.f.size)
    }
}
