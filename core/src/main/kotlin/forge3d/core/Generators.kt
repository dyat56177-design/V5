package forge3d.core

import kotlin.math.*

object Generators {
    private fun uv0(n: Int) = Array(n) { Vec2(0.0, 0.0) }
    private fun Mesh.face(vararg v: Int) { f.add(Face(v, uv0(v.size), 0)) }
    private fun rot(q: Vec3, axis: Int, a: Double): Vec3 { val c = cos(a); val s = sin(a); return when (axis) {
        0 -> Vec3(q.x, q.y * c - q.z * s, q.y * s + q.z * c)
        1 -> Vec3(q.x * c + q.z * s, q.y, q.z * c - q.x * s)
        else -> Vec3(q.x * c - q.y * s, q.x * s + q.y * c, q.z) } }

    fun radialArray(m: Mesh, count: Int, axis: Int): Mesh {
        val out = Mesh()
        for (i in 0 until count) {
            val base = out.p.size
            for (q in m.p) out.p.add(rot(q, axis, 2 * PI * i / count))
            for (f in m.f) out.f.add(Face(IntArray(f.v.size) { base + f.v[it] }, f.uv.copyOf(), f.mat))
        }
        return out
    }

    /** Spur-style gear (straight flanks, not involute) with a centre bore, axis Y. */
    fun gear(teeth: Int, radius: Double, depth: Double, bore: Double, height: Double): Mesh {
        if (bore <= 0 || bore >= radius - depth || depth <= 0 || height <= 0) throw ToolError("Need 0 < bore < radius - tooth_depth, with positive sizes.")
        val m = Mesh(); val n = teeth * 4
        for (i in 0 until n) {
            val a = 2 * PI * i / n; val r = if (i % 4 < 2) radius else radius - depth
            for ((rr, y) in listOf(r to height / 2, r to -height / 2, bore to height / 2, bore to -height / 2)) m.p.add(Vec3(rr * cos(a), y, -rr * sin(a)))
        }
        for (i in 0 until n) {
            val a = i * 4; val b = (i + 1) % n * 4
            m.face(a + 2, a, b, b + 2); m.face(a + 1, a + 3, b + 3, b + 1)
            m.face(a, a + 1, b + 1, b); m.face(a + 3, a + 2, b + 2, b + 3)
        }
        return m
    }
}
