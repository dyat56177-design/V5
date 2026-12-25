package forge3d.core

import kotlin.test.*
import org.junit.Test

class SeamTest {
    private val ed = Editor()
    private fun cube() = ed.addPrimitive("cube", emptyMap<String, Any?>(), null, null).also { it.mesh = Primitives.cube(2.0, 2.0, 2.0) }
    @Test fun seamsAreSavedUsedAndUndone() {
        val id = cube().id; val f = ed.obj(id).mesh.f[0].v
        ed.markSeam(id, (0 until 4).map { MeshEdit.key(f[it], f[(it + 1) % 4]) }.toSet(), false)
        assertEquals(2, ed.unfoldUv(id, emptySet(), 180.0))
        ed.undo(); assertEquals(4, ed.seamEdges(ed.obj(id)).size)
        ed.undo(); assertEquals(0, ed.seamEdges(ed.obj(id)).size)
    }
    @Test fun failedBooleanModifierReportsWhy() {
        val a = cube(); val b = cube(); b.transform.position = Vec3(5.0, 0.0, 0.0)
        ToolDispatcher(ed).call("add_modifier", mapOf("object_id" to a.id, "type" to "boolean", "params" to mapOf("operand" to b.id, "operation" to "intersect")))
        Modifiers.evaluate(a, ed.scene); assertNotNull(a.modifiers[0].error)
    }
}
