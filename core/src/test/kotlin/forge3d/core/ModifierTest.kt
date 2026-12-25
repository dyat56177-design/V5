package forge3d.core

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

class ModifierTest {
    private fun eval(mesh: Mesh, type: String): Mesh {
        val ed = Editor(); val o = ed.addPrimitive("cube", emptyMap<String, Any?>(), null, null); o.mesh = mesh
        val r = ToolDispatcher(ed).call("add_modifier", mapOf("object_id" to o.id, "type" to type))
        assertEquals(true, r["ok"], r.toString())
        return Modifiers.evaluate(o, ed.scene)
    }
    private fun cube() = Primitives.cube(2.0, 2.0, 2.0)
    @Test fun triangulate() { val m = eval(cube(), "triangulate"); assertEquals(12, m.f.size); assertEquals(true, MeshCheck.inspect(m)["manifold"]) }
    @Test fun wireframeIsClosed() { val m = eval(cube(), "wireframe"); val r = MeshCheck.inspect(m); assertTrue(m.f.size > 24 && r["manifold"] == true, r.toString()) }
    @Test fun screwRevolvesACurve() {
        val line = Mesh(mutableListOf(Vec3(1.0, 0.0, 0.0), Vec3(1.0, 1.0, 0.0)))
        assertEquals(32, eval(line, "screw").f.size)
    }
}
