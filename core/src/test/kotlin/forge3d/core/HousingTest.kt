package forge3d.core

import kotlin.test.*
import org.junit.Test

class HousingTest {
    private val ed = Editor(); private val tools = ToolDispatcher(ed)
    private fun add(m: Mesh) = ed.addPrimitive("cube", emptyMap<String, Any?>(), null, null).also { it.mesh = m }
    private fun at(m: Mesh, x: Double, y: Double, z: Double) = add(m.also { for (i in it.p.indices) it.p[i] = it.p[i] + Vec3(x, y, z) }).id
    private fun call(name: String, args: Map<String, Any?>) { val r = tools.call(name, args); assertEquals(true, r["ok"], "$name $r") }

    @Test fun mechanicalHousing() {
        val body = add(Primitives.cube(4.0, 1.0, 3.0)).id
        val cutters = listOf(-1.6 to -1.1, -1.6 to 1.1, 1.6 to -1.1, 1.6 to 1.1).map { (x, z) -> at(Primitives.cylinder(0.2, 2.0, 24), x, 0.0, z) } +
            at(Primitives.cube(2.0, 0.6, 1.4), 0.0, 0.5, 0.0)
        call("boolean_batch", mapOf("object_id" to body, "operand_ids" to cutters))
        fun check(step: String) { val r = MeshCheck.inspect(ed.obj(body).mesh); assertEquals(true, r["manifold"], "$step $r"); assertEquals(0, MeshCheck.selfIntersections(ed.obj(body).mesh), step) }
        check("boolean")
        call("bevel_mesh", mapOf("object_id" to body, "width" to 0.02, "segments" to 1))
        check("bevel after boolean")
        call("create_material", mapOf("name" to "Steel", "base_color" to "#8a9099", "metallic" to 1.0, "roughness" to 0.35, "assign_to" to body))
    }
}
