package forge3d.core

import kotlin.test.*
import org.junit.Test

class PrecisionTest {
    private val ed = Editor()
    private fun cube() = ed.addPrimitive("cube", emptyMap<String, Any?>(), null, null).also { it.mesh = Primitives.cube(2.0, 2.0, 2.0) }
    @Test fun dimensionsAndMeasure() {
        val o = cube(); ed.setDimensions(o.id, 4.0, null, 1.0); val m = ed.measure(o.id)
        assertEquals(listOf(4.0, 2.0, 1.0), m["world_size"]); assertEquals(8.0, m["volume"] as Double, 1e-9); assertEquals(28.0, m["surface_area"] as Double, 1e-9)
    }
    @Test fun snapping() {
        val o = cube(); o.transform.position = Vec3(1.1, 0.0, 0.0); o.transform.rotation = Vec3(0.0, 44.0, 0.0)
        ed.snapTransform(o.id, 0.5, 45.0); assertEquals(Vec3(1.0, 0.0, 0.0), o.transform.position); assertEquals(Vec3(0.0, 45.0, 0.0), o.transform.rotation)
    }
    @Test fun vertexSnapAndFloor() {
        val a = cube(); val b = cube(); b.transform.position = Vec3(5.0, 3.0, 0.0)
        ed.snapVertex(a.id, 0, b.id, 0); assertEquals(0.0, ed.distance(a.id, 0, b.id, 0), 1e-9)
        ed.dropToFloor(a.id); assertEquals(1.0, a.transform.position.y, 1e-9)
    }
}
