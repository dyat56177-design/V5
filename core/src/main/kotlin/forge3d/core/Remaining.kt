package forge3d.core

import kotlin.math.*

object Remaining {
    private fun face(m: Mesh, v: IntArray) { m.f.add(Face(v, Array(v.size) { Vec2(0.0, 0.0) }, 0)) }
    /** Opposite edges across quads, walking both ways. */
    fun edgeRing(m: Mesh, start: Long): Set<Long> {
        val by = MeshEdit.edgeFaces(m); val ring = linkedSetOf(start); val queue = arrayListOf(start); var h = 0
        while (h < queue.size) {
            val key = queue[h++]
            for (i in by[key].orEmpty()) { val v = m.f[i].v; if (v.size != 4) continue
                for (k in 0..3) if (MeshEdit.key(v[k], v[(k + 1) % 4]) == key) { val o = MeshEdit.key(v[(k + 2) % 4], v[(k + 3) % 4]); if (ring.add(o)) queue.add(o) } }
        }
        return ring
    }
    /** Cuts off one corner; needs a vertex fully surrounded by faces. */
    fun bevelVertex(m: Mesh, v: Int, width: Double) {
        val around = m.f.indices.filter { v in m.f[it].v }
        if (around.size < 3 || width <= 0) throw ToolError("Pick a corner with at least three faces and a positive width.")
        val points = HashMap<Int, Int>()
        fun on(n: Int) = points.getOrPut(n) { val d = m.p[n] - m.p[v]; if (width >= d.length() / 2) throw ToolError("Width is too large for this corner."); m.p.add(m.p[v] + d.normalized() * width); m.p.size - 1 }
        val next = HashMap<Int, Int>()
        for (i in around) {
            val f = m.f[i]; val k = f.v.indexOf(v); val n = f.v.size
            val a = on(f.v[(k + n - 1) % n]); val b = on(f.v[(k + 1) % n]); next[b] = a
            val ids = f.v.toMutableList(); val uv = f.uv.toMutableList()
            ids[k] = a; ids.add(k + 1, b); uv.add(k + 1, uv[k])
            m.f[i] = Face(ids.toIntArray(), uv.toTypedArray(), f.mat)
        }
        val loop = arrayListOf(next.keys.first())
        while (loop.size <= next.size) { val n = next[loop.last()] ?: throw ToolError("The vertex is on an open border."); if (n == loop[0]) break; loop.add(n) }
        if (loop.size != next.size) throw ToolError("The vertex is on an open border.")
        face(m, loop.toIntArray()); m.removeUnused()
    }
    /** Revolves edges around a local axis. */
    fun spin(m: Mesh, edges: Set<Long>, axis: Int, degrees: Double, steps: Int) {
        val pairs = m.f.flatMap { f -> f.v.indices.map { f.v[it] to f.v[(it + 1) % f.v.size] } }.filter { (a, b) -> MeshEdit.key(a, b) in edges }.distinctBy { (a, b) -> MeshEdit.key(a, b) }
        if (pairs.isEmpty()) throw ToolError("Select edges to spin.")
        val n = steps.coerceIn(3, 128); val rows = HashMap<Int, IntArray>()
        fun row(v: Int) = rows.getOrPut(v) { IntArray(n + 1) { s -> if (s == 0) v else {
            val t = Math.toRadians(degrees) * s / n; val q = m.p[v]; val c = cos(t); val d = sin(t)
            m.p.add(when (axis) { 0 -> Vec3(q.x, q.y * c - q.z * d, q.y * d + q.z * c); 1 -> Vec3(q.x * c + q.z * d, q.y, q.z * c - q.x * d); else -> Vec3(q.x * c - q.y * d, q.x * d + q.y * c, q.z) }); m.p.size - 1 } } }
        for ((a, b) in pairs) { val x = row(a); val y = row(b); for (s in 0 until n) face(m, intArrayOf(y[s], x[s], x[s + 1], y[s + 1])) }
        m.mergeByDistance(1e-6)
    }
    /** A square strut along each edge. Struts are separate closed solids that overlap at the joints. */
    fun skin(src: Mesh, radius: Double): Mesh {
        if (radius <= 0) throw ToolError("Radius must be positive.")
        val m = Mesh()
        for ((a, b) in src.f.flatMap { f -> f.v.indices.map { f.v[it] to f.v[(it + 1) % f.v.size] } }.distinctBy { (a, b) -> MeshEdit.key(a, b) }) {
            val d = (src.p[b] - src.p[a]).normalized()
            val u = d.cross(if (abs(d.y) < 0.9) Vec3(0.0, 1.0, 0.0) else Vec3(1.0, 0.0, 0.0)).normalized(); val w = d.cross(u)
            val base = m.p.size
            for (c in listOf(src.p[a] - d * radius, src.p[b] + d * radius)) for (q in listOf(u + w, w - u, u * -1.0 - w, u - w)) m.p.add(c + q * radius)
            for (k in 0..3) { val j = (k + 1) % 4; face(m, intArrayOf(base + k, base + j, base + 4 + j, base + 4 + k)) }
            face(m, intArrayOf(base + 3, base + 2, base + 1, base)); face(m, intArrayOf(base + 4, base + 5, base + 6, base + 7))
        }
        return m
    }
    private fun onSegment(p: Vec3, a: Vec3, b: Vec3): Vec3 { val d = b - a; return a.lerp(b, ((p - a).dot(d) / d.dot(d)).coerceIn(0.0, 1.0)) }
    /** Closest point on the edges, or on the surface, of a triangle list given in one space. */
    fun closest(p: Vec3, points: List<Vec3>, faces: List<Face>, surface: Boolean): Vec3 {
        val found = ArrayList<Vec3>()
        for (f in faces) {
            for (k in f.v.indices) found.add(onSegment(p, points[f.v[k]], points[f.v[(k + 1) % f.v.size]]))
            if (surface) for (k in 1 until f.v.size - 1) {
                val a = points[f.v[0]]; val b = points[f.v[k]]; val c = points[f.v[k + 1]]
                val n = (b - a).cross(c - a); if (n.length() < 1e-12) continue
                val u = n.normalized(); val q = p - u * (p - a).dot(u)
                if (listOf(a to b, b to c, c to a).all { (s, t) -> (t - s).cross(q - s).dot(n) >= 0 }) found.add(q)
            }
        }
        return found.minByOrNull { (it - p).length() } ?: throw ToolError("The target has no faces.")
    }
}
