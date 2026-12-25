package forge3d.core

import kotlin.test.*
import org.junit.Test

class AssemblyTest {
    private val ed = Editor(); private val tools = ToolDispatcher(ed)
    private fun call(n: String, a: Map<String, Any?> = emptyMap()) { val r = tools.call(n, a); assertEquals(true, r["ok"], "$n $r") }
    private fun volume(m: Mesh) = m.f.sumOf { f -> (1 until f.v.size - 1).sumOf { m.p[f.v[0]].dot(m.p[f.v[it]].cross(m.p[f.v[it + 1]])) } }
    @Test fun generators() {
        call("create_rock"); call("create_tree"); call("create_terrain")
        for (m in listOf(LowPoly.rock(3, 1.0, 0.5), LowPoly.tree(3, 2.0, 7).first)) { assertEquals(true, MeshCheck.inspect(m)["manifold"]); assertTrue(volume(m) > 0) }
        assertEquals(288, LowPoly.terrain(1, 10.0, 12, 1.0).f.size)
    }
    @Test fun patternsMirrorAndPaint() {
        val o = ed.addPrimitive("cube", emptyMap<String, Any?>(), null, null); o.transform.position = Vec3(3.0, 0.0, 0.0)
        call("linear_pattern", mapOf("object_id" to o.id, "count" to 2, "step" to listOf(0.0, 3.0, 0.0)))
        call("circle_pattern", mapOf("object_id" to o.id, "count" to 4)); assertEquals(6, ed.scene.objects.size)
        val c = ed.mirrorCopy(o.id, 0); assertEquals(-3.0, c.transform.position.x, 1e-9); assertTrue(volume(c.mesh) > 0)
        ed.undo(); assertEquals(6, ed.scene.objects.size)
        call("paint_faces", mapOf("object_id" to o.id, "color" to "#ff0000", "faces" to listOf(0)))
    }
}
