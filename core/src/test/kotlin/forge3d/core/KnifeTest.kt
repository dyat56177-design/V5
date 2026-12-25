package forge3d.core

import kotlin.test.*
import org.junit.Test

class KnifeTest {
    private val ed = Editor(); private val tools = ToolDispatcher(ed)
    private fun call(n: String, a: Map<String, Any?>) { val r = tools.call(n, a); assertEquals(true, r["ok"], "$n $r") }
    private fun cube() = ed.addPrimitive("cube", emptyMap<String, Any?>(), null, null).also { it.mesh = Primitives.cube(2.0, 2.0, 2.0) }
    private fun closed(m: Mesh, faces: Int) { assertEquals(faces, m.f.size); assertEquals(true, MeshCheck.inspect(m)["manifold"]) }
    @Test fun knifeFrontOrThrough() {
        for ((through, faces) in listOf(false to 7, true to 10)) {
            val c = cube(); call("knife_cut", mapOf("object_id" to c.id, "points" to listOf(listOf(0.0, -2.0, 2.0), listOf(0.0, 2.0, 2.0)), "view" to listOf(0.0, 0.0, -1.0), "through" to through))
            closed(ed.obj(c.id).mesh, faces)
        }
    }
    @Test fun extrusionDissolveAndMask() {
        val square = listOf(listOf(0.0, 0.0, 0.0), listOf(1.0, 0.0, 0.0), listOf(1.0, 0.0, 1.0), listOf(0.0, 0.0, 1.0))
        call("create_curve_extrusion", mapOf("points" to square, "offset" to listOf(0.0, 2.0, 0.0), "closed" to true))
        val e = ed.scene.objects.values.last().mesh; assertEquals(true, MeshCheck.inspect(e)["manifold"]); assertEquals(2.0, e.signedVolume(), 1e-9)
        val c = cube(); val f = c.mesh.f[0].v; FaceOps.connect(c.mesh, f[0], f[2])
        call("dissolve_geometry", mapOf("object_id" to c.id, "mode" to "edges", "edges" to listOf(listOf(f[0], f[2])))); closed(ed.obj(c.id).mesh, 6)
        val before = ed.obj(c.id).mesh.p.toList()
        call("sculpt_mask", mapOf("object_id" to c.id, "vertices" to before.indices.toList()))
        call("sculpt_brush", mapOf("object_id" to c.id, "points" to listOf(listOf(1.0, 1.0, 1.0)), "radius" to 2.0)); assertEquals(before, ed.obj(c.id).mesh.p.toList())
    }
}
