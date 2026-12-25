package forge3d.core

import kotlin.test.*
import org.junit.Test

class SnapNearestTest {
    @Test fun snapsToVertexAndFace() {
        val ed = Editor()
        fun cube(x: Double, y: Double) = ed.addPrimitive("cube", emptyMap<String, Any?>(), null, null).also { it.mesh = Primitives.cube(2.0, 2.0, 2.0); it.transform.position = Vec3(x, y, 0.0) }
        cube(0.0, 0.0); val b = cube(2.5, 0.0)
        ed.snapNearest(b.id, "vertex"); assertEquals(Vec3(2.0, 0.0, 0.0), ed.obj(b.id).transform.position)
        ed.obj(b.id).transform.position = Vec3(0.3, 2.4, 0.2); ed.snapNearest(b.id, "face"); assertEquals(2.0, ed.obj(b.id).transform.position.y, 1e-9)
    }
}
