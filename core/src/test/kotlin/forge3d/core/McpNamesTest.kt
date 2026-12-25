package forge3d.core

import kotlin.test.*
import org.junit.Test

class McpNamesTest {
    private val ed = Editor(); private val tools = ToolDispatcher(ed)
    private fun call(n: String, a: Map<String, Any?>): Map<String, Any?> { val r = tools.call(n, a); assertEquals(true, r["ok"], "$n $r"); return r }
    private fun cube(x: Double) = ed.addPrimitive("cube", emptyMap<String, Any?>(), null, null).also { it.mesh = Primitives.cube(2.0, 2.0, 2.0); it.transform.position = Vec3(x, 0.0, 0.0) }
    @Test fun previewThenDifference() {
        val a = cube(0.0); val b = cube(1.0); val args = mapOf("object_id" to a.id, "operand_id" to b.id)
        assertEquals(4.0, call("boolean_preview", args)["volume"] as Double, 1e-6); assertEquals(6, ed.obj(a.id).mesh.f.size)
        call("boolean_difference", args); assertEquals(4.0, Math.abs(ed.obj(a.id).mesh.signedVolume()), 1e-6)
    }
    @Test fun modifiersSculptAndAliases() {
        val a = cube(0.0); val o = mapOf("object_id" to a.id)
        call("add_modifier", o + ("type" to "triangulate")); val m = ed.obj(a.id).modifiers[0].id
        call("configure_modifier", o + ("modifier_id" to m) + ("enabled" to false)); assertFalse(ed.obj(a.id).modifiers[0].enabled)
        call("reorder_modifier", o + ("modifier_id" to m)); call("remove_modifier", o + ("modifier_id" to m)); assertTrue(ed.obj(a.id).modifiers.isEmpty())
        val before = ed.obj(a.id).mesh.p.toList()
        call("sculpt_brush", o + ("points" to listOf(listOf(1.0, 1.0, 1.0))) + ("radius" to 1.0)); assertNotEquals(before, ed.obj(a.id).mesh.p.toList())
        call("validate_mesh", o); call("get_topology_report", o)
    }
}
