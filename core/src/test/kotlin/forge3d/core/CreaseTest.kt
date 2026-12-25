package forge3d.core

import kotlin.test.*
import org.junit.Test

class CreaseTest {
    private val ed = Editor(); private val tools = ToolDispatcher(ed)
    private fun cube() = ed.addPrimitive("cube", emptyMap<String, Any?>(), null, null).also { it.mesh = Primitives.cube(2.0, 2.0, 2.0) }
    @Test fun creasedCubeKeepsItsShape() {
        val o = cube(); val all = o.mesh.f.flatMap { f -> f.v.indices.map { MeshEdit.key(f.v[it], f.v[(it + 1) % f.v.size]) } }.toSet()
        assertTrue(MeshOps.subdivide(o.mesh, 2).signedVolume() < 6.0)
        ed.markCrease(o.id, all, false)
        assertEquals(8.0, MeshOps.subdivide(o.mesh, 2, true, ed.obj(o.id).creases).signedVolume(), 1e-9)
    }
    @Test fun millimetres() {
        val o = cube(); assertEquals(true, tools.call("set_dimensions", mapOf("object_id" to o.id, "x" to 500.0, "unit" to "mm"))["ok"])
        val r = tools.call("measure", mapOf("object_id" to o.id, "unit" to "mm")); assertEquals(500.0, (r["world_size"] as List<*>)[0] as Double, 1e-6)
    }
}
