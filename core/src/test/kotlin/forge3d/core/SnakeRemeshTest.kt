package forge3d.core

import kotlin.test.*
import org.junit.Test

class SnakeRemeshTest {
    @Test fun snakeHookPullsTheSurface() {
        val m = Primitives.create("uv_sphere", mapOf("segments" to 32, "rings" to 16)); val top = m.p.maxByOrNull { it.y }!!
        val s = SculptStroke(m, "snake_hook", 0.5, 1.0); s.move(top); s.move(top + Vec3(0.0, 1.0, 0.0))
        assertTrue(m.p.maxOf { it.y } > top.y + 0.5); assertEquals(true, MeshCheck.inspect(m)["manifold"])
    }
    @Test fun remeshModifierKeepsBaseMesh() {
        val ed = Editor(); val o = ed.addPrimitive("cube", emptyMap<String, Any?>(), null, null)
        val r = ToolDispatcher(ed).call("add_modifier", mapOf("object_id" to o.id, "type" to "remesh"))
        assertEquals(true, r["ok"], r.toString()); assertTrue(Modifiers.evaluate(o, ed.scene).f.size > 6); assertEquals(6, o.mesh.f.size)
    }
}
