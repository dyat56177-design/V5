package forge3d.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

class BooleanTest {
    private fun volume(m: Mesh) = m.f.sumOf { f -> (1 until f.v.size - 1).sumOf { m.p[f.v[0]].dot(m.p[f.v[it]].cross(m.p[f.v[it + 1]])) } } / 6.0
    private val hole = 0.5 * 32 * 0.4 * 0.4 * sin(2 * PI / 32)
    private fun drill(height: Double, y: Double): Mesh {
        val c = Primitives.cylinder(0.4, height, 32)
        for (i in c.p.indices) c.p[i] = c.p[i] + Vec3(0.0, y, 0.0)
        return Csg.boolean(Primitives.cube(2.0, 2.0, 2.0), c, "difference")
    }
    private fun verify(m: Mesh, expected: Double) {
        val r = MeshCheck.inspect(m)
        assertTrue(r["manifold"] == true, r.toString())
        assertEquals(0, r["degenerate_faces"], r.toString())
        assertTrue(abs(volume(m) - expected) < 1e-4, "volume ${volume(m)} expected $expected")
    }
    @Test fun throughHole() = verify(drill(3.0, 0.0), 8.0 - hole * 2.0)
    @Test fun blindHole() = verify(drill(1.0, 1.0), 8.0 - hole * 0.5)
    private fun corner(op: String): Mesh {
        val b = Primitives.cube(2.0, 2.0, 2.0)
        for (i in b.p.indices) b.p[i] = b.p[i] + Vec3(1.0, 1.0, 1.0)
        return Csg.boolean(Primitives.cube(2.0, 2.0, 2.0), b, "difference".takeIf { op == it } ?: op)
    }
    @Test fun cornerUnion() = verify(corner("union"), 15.0)
    @Test fun cornerIntersect() = verify(corner("intersect"), 1.0)
    private fun add(ed: Editor, m: Mesh) = ed.addPrimitive("cube", emptyMap<String, Any?>(), null, null).also { it.mesh = m }
    @Test fun batchHolesAndUndo() {
        val ed = Editor(); val slab = add(ed, Primitives.cube(4.0, 0.5, 4.0))
        val ids = listOf(-1.2 to -1.2, -1.2 to 1.2, 1.2 to -1.2, 1.2 to 1.2).map { (x, z) ->
            val c = Primitives.cylinder(0.4, 1.0, 32); for (i in c.p.indices) c.p[i] = c.p[i] + Vec3(x, 0.0, z); add(ed, c).id }
        val r = ToolDispatcher(ed).call("boolean_batch", mapOf("object_id" to slab.id, "operand_ids" to ids))
        assertEquals(true, r["ok"], r.toString())
        verify(ed.obj(slab.id).mesh, 8.0 - 4 * hole * 0.5)
        ed.undo(); assertEquals(6, ed.obj(slab.id).mesh.f.size); ed.obj(ids[3])
    }
    @Test fun failedBooleanLeavesSceneUnchanged() {
        val ed = Editor(); val a = add(ed, Primitives.cube(2.0, 2.0, 2.0))
        val far = Primitives.cube(1.0, 1.0, 1.0); for (i in far.p.indices) far.p[i] = far.p[i] + Vec3(5.0, 0.0, 0.0)
        val b = add(ed, far)
        val r = ToolDispatcher(ed).call("boolean_mesh", mapOf("object_id" to a.id, "operand_id" to b.id, "operation" to "intersect"))
        assertEquals(false, r["ok"]); assertEquals(6, ed.obj(a.id).mesh.f.size); ed.obj(b.id)
    }
}
